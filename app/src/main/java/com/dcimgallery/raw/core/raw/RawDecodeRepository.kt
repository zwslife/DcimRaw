package com.dcimgallery.raw.core.raw

import android.content.ContentValues
import android.content.IntentSender
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import androidx.exifinterface.media.ExifInterface
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import android.util.LruCache
import androidx.core.content.FileProvider
import com.dcimgallery.raw.GalleryApp
import com.dcimgallery.raw.core.frame.PhotoFrameExif
import com.dcimgallery.raw.core.frame.hasEffect
import com.dcimgallery.raw.core.tone.PhotoEdits
import com.dcimgallery.raw.core.tone.render
import com.dcimgallery.raw.core.cr3.Cr3Parser
import com.dcimgallery.raw.core.cr3.extractFullJpegPreview
import com.dcimgallery.raw.data.db.PhotoEntity
import java.io.File
import java.io.InputStream
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * RAW 完整解码调度。
 *
 * 三层缓存：内存 LruCache(2 张) → 磁盘 JPEG q95（DecodedCache）→ LibRaw 全解码。
 * 解码串行执行（单张内存峰值 ~170MB，避免并发 OOM）。
 */
class RawDecodeRepository(private val app: GalleryApp) {

    private val decodeMutex = Mutex()

    /** 最近解码结果（全尺寸约 96MB/张，manifest 已开 largeHeap） */
    private val memCache = object : LruCache<String, Bitmap>(2) {
        override fun sizeOf(key: String, value: Bitmap): Int = 1
    }

    /** 大图页后台解码（静默失败：失败时保持显示内嵌预览）。 */
    suspend fun decode(uriString: String): Bitmap? {
        memCache.get(uriString)?.let { return it }
        return withContext(Dispatchers.IO) {
            decodeMutex.withLock {
                memCache.get(uriString)?.let { return@withLock it }
                val file = DecodedCache.fileFor(uriString)
                val type = runCatching { readFileType(uriString) }.getOrNull()
                // Ordinary images are decoded from their original bytes, preserving
                // transparency and avoiding a second lossy JPEG cache conversion.
                val bitmap = if ((type == PhotoFileType.CR3 || type == null) && file.exists() && file.length() > 0) {
                    BitmapFactory.decodeFile(file.absolutePath)
                } else {
                    runCatching { decodeOnce(uriString, type == PhotoFileType.CR3) }.getOrNull()
                        ?.also { if (type == PhotoFileType.CR3) DecodedCache.storeJpeg(file, it) }
                }
                bitmap?.let { memCache.put(uriString, it) }
                bitmap
            }
        }
    }

    private fun readFileType(uriString: String): PhotoFileType {
        val uri = Uri.parse(uriString)
        return app.contentResolver.openInputStream(uri)?.use { input ->
            val header = ByteArray(12)
            var count = 0
            while (count < header.size) {
                val n = input.read(header, count, header.size - count)
                if (n <= 0) break
                count += n
            }
            PhotoFileType.fromHeader(header.copyOf(count))
        } ?: throw RuntimeException("无法读取图片")
    }

    private fun decodeOnce(uriString: String, isCr3: Boolean): Bitmap {
        val uri = Uri.parse(uriString)
        if (!isCr3) {
            return decodeStill { app.contentResolver.openInputStream(uri) }
        }
        val pfd = app.contentResolver.openFileDescriptor(Uri.parse(uriString), "r")
            ?: throw RuntimeException("无法打开文件描述符")
        pfd.use {
            val fd = it.detachFd() // 所有权移交 native（桥接层负责关闭）
            return RawDecoder.decodeFd(fd, false)
                ?: throw RuntimeException("RAW 解码返回空")
        }
    }

    private fun decodeStill(open: () -> InputStream?): Bitmap {
        val decoded = open()?.use { input ->
            BitmapFactory.decodeStream(input, null, BitmapFactory.Options().apply {
                inPreferredConfig = Bitmap.Config.ARGB_8888
                inPreferredColorSpace = android.graphics.ColorSpace.get(android.graphics.ColorSpace.Named.SRGB)
            })
        } ?: error("图片格式无法解码")
        val matrix = runCatching {
            open()?.use { input ->
                val exif = ExifInterface(input)
                Matrix().apply {
                    if (exif.isFlipped) postScale(-1f, 1f)
                    postRotate(exif.rotationDegrees.toFloat())
                }
            }
        }.getOrNull()
        if (matrix == null || matrix.isIdentity) return decoded
        return Bitmap.createBitmap(decoded, 0, 0, decoded.width, decoded.height, matrix, true)
            .also { corrected -> if (corrected !== decoded) decoded.recycle() }
    }

    internal suspend fun overwritePhoto(
        photo: PhotoEntity, edits: PhotoEdits, authorize: suspend (IntentSender) -> Boolean,
    ): PhotoOverwriteResult = withContext(Dispatchers.IO) {
        val frameExif = if (edits.frame.hasEffect) {
            PhotoFrameExif.readForPhoto(
                context = app,
                uriString = photo.uri,
                takenAt = photo.takenAt,
                sizeBytes = photo.sizeBytes,
                lastModified = photo.lastModified,
            )
        } else null
        val result = PhotoOverwrite(app).save(Uri.parse(photo.uri), authorize,
            onSaved = { app.photoEdits.clearAfterOverwrite(photo.uri) }) { original, format, staged ->
            val source = decodeStill(original::inputStream)
            var frame = source
            var encoded = false
            try {
                frame = edits.render(source, app.cubeLuts, app.photoFrameAssets, frameExif)
                check(staged.outputStream().buffered().use { frame.compress(format, 96, it) }) {
                    "无法编码编辑后的照片"
                }
                PhotoOverwrite.preserveExif(original, staged, frame.width, frame.height)
                encoded = true
                frame
            } finally {
                if (frame !== source || !encoded) source.recycle()
                if (frame !== source && !encoded) frame.recycle()
            }
        }
        if (result is PhotoOverwriteResult.Updated) {
            decodeMutex.withLock { memCache.put(photo.uri, result.bitmap) }
        }
        result
    }

    /** Copy the camera's embedded JPEG bytes directly, preserving its metadata and compression. */
    suspend fun exportEmbeddedJpeg(uriString: String, displayName: String): String? = withContext(Dispatchers.IO) {
        val resolver = app.contentResolver
        var pending: Uri? = null
        try {
            val bytes = resolver.openFileDescriptor(Uri.parse(uriString), "r")?.use { pfd ->
                Cr3Parser.open(pfd).extractFullJpegPreview()
            } ?: return@withContext "RAW 中没有可导出的内嵌 JPEG，或原片无法读取"
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, displayName.substringBeforeLast('.') + "_embedded.jpg")
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/CR3相册")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val item = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: return@withContext "系统相册写入被拒绝"
            pending = item
            val out = resolver.openOutputStream(item) ?: throw IllegalStateException("无法写入相册文件")
            out.use { it.write(bytes) }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                val published = resolver.update(item, ContentValues().apply {
                    put(MediaStore.Images.Media.IS_PENDING, 0)
                }, null, null)
                check(published > 0) { "无法发布相册文件" }
            }
            pending = null
            null
        } catch (error: Exception) {
            error.message ?: "内嵌 JPEG 导出失败"
        } finally {
            pending?.let { runCatching { resolver.delete(it, null, null) } }
        }
    }

    /**
     * 导出当前照片为 JPEG 到系统相册（Pictures/CR3相册），应用当前调色参数。
     * 调色矩阵与预览 GPU 渲染共用同一份参数，所见即所得。
     * @return null 表示成功；否则为失败原因（用于界面提示）。
     */
    suspend fun exportJpeg(uriString: String, displayName: String, edits: PhotoEdits): String? =
        withContext(Dispatchers.IO) {
            try {
                publishJpeg(uriString, displayName.substringBeforeLast('.'), edits)
                null
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                e.message ?: "未知错误"
            }
        }

    internal suspend fun saveEditedCopy(photo: PhotoEntity, edits: PhotoEdits): Uri =
        withContext(Dispatchers.IO) {
            publishJpeg(photo.uri, photo.displayName.substringBeforeLast('.') + "_修图", edits,
                photo.takenAt.takeIf { it > 0 })
        }

    private suspend fun publishJpeg(uriString: String, name: String, edits: PhotoEdits, dateTaken: Long? = null): Uri {
        val resolver = app.contentResolver
        return withJpegBitmap(uriString, edits) { bitmap ->
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, "$name.jpg")
                put(MediaStore.Images.Media.MIME_TYPE, "image/jpeg")
                dateTaken?.let { put(MediaStore.Images.Media.DATE_TAKEN, it) }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/CR3相册")
                    put(MediaStore.Images.Media.IS_PENDING, 1)
                }
            }
            val item = checkNotNull(resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)) {
                "系统相册写入被拒绝"
            }
            var published = false
            try {
                check(resolver.openOutputStream(item)?.use { bitmap.compress(Bitmap.CompressFormat.JPEG, 92, it) } == true) {
                    "文件写入失败"
                }
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    val ready = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
                    check(resolver.update(item, ready, null, null) > 0) { "无法发布相册文件" }
                }
                published = true
                item
            } finally {
                if (!published) runCatching { resolver.delete(item, null, null) }
            }
        }
    }

    /** Stage an edited JPEG for a read-only, one-time system sharing intent. */
    suspend fun prepareSharedJpeg(uriString: String, displayName: String, edits: PhotoEdits): Uri =
        withContext(Dispatchers.IO) {
            val directory = File(app.cacheDir, "photo-shares")
            val cutoff = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
            directory.listFiles()?.filter { it.lastModified() < cutoff }?.forEach { it.deleteRecursively() }
            val staged = File(directory, UUID.randomUUID().toString())
            check(staged.mkdirs()) { "无法创建分享缓存" }
            try {
                val name = displayName.substringBeforeLast('.').replace('/', '_').replace('\\', '_')
                    .filterNot { it.isISOControl() }.take(55).trim('.').ifBlank { "Ruotu" }
                val file = File(staged, "$name.jpg")
                withJpegBitmap(uriString, edits) { outBitmap ->
                    check(file.outputStream().buffered().use { out ->
                        outBitmap.compress(Bitmap.CompressFormat.JPEG, 92, out)
                    }) { "文件写入失败" }
                }
                FileProvider.getUriForFile(app, "${app.packageName}.photo-share", file)
            } catch (e: Exception) {
                staged.deleteRecursively()
                throw e
            }
        }

    private suspend fun <T> withJpegBitmap(uriString: String, edits: PhotoEdits, write: (Bitmap) -> T): T {
        val source = checkNotNull(decode(uriString)) { "图片解码失败" }
        val frameExif = if (edits.frame.hasEffect) {
            PhotoFrameExif.readForPhoto(app, uriString)
        } else null
        val frame = edits.render(source, app.cubeLuts, app.photoFrameAssets, frameExif)
        try {
            return write(frame)
        } finally {
            if (frame !== source) frame.recycle()
        }
    }
}
