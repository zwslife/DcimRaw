package com.dcimgallery.raw.core.coil

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.drawable.BitmapDrawable
import android.media.MediaMetadataRetriever
import android.media.ThumbnailUtils
import android.net.Uri
import android.os.Build
import android.os.CancellationSignal
import android.util.Size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.platform.LocalContext
import coil.ImageLoader
import coil.annotation.ExperimentalCoilApi
import coil.decode.DataSource
import coil.disk.DiskCache
import coil.fetch.DrawableResult
import coil.fetch.Fetcher
import coil.memory.MemoryCache
import coil.request.CachePolicy
import coil.request.ImageRequest
import coil.request.Options
import coil.size.Precision
import coil.size.Scale
import com.dcimgallery.raw.core.cr3.Cr3Parser
import com.dcimgallery.raw.GalleryApp
import com.dcimgallery.raw.core.frame.PhotoFrameExif
import com.dcimgallery.raw.core.frame.hasEffect
import com.dcimgallery.raw.core.media.readScaledVideoFrame
import com.dcimgallery.raw.core.raw.PhotoFileType
import com.dcimgallery.raw.core.raw.PhotoFormatProbe
import com.dcimgallery.raw.core.tone.hasVisibleChanges
import com.dcimgallery.raw.core.tone.render
import com.dcimgallery.raw.data.db.PhotoEntity
import com.dcimgallery.raw.data.db.isVideo
import java.io.IOException
import kotlin.coroutines.resumeWithException
import kotlin.math.roundToInt
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.sync.withPermit

internal fun PhotoEntity.hasRawName() = displayName.endsWith(".cr3", ignoreCase = true)

internal data class GalleryThumbnail(
    val photo: PhotoEntity,
    val edge: Int,
    val square: Boolean = true,
    val renderEdits: Boolean = false,
    val revision: Long = 0,
) {
    val cacheKey = when {
        photo.isVideo -> keyFor(2)
        // Rebuild edited thumbnails that may include the retired LUTs.
        renderEdits -> keyFor(if (revision == 0L) 3 else 4) + "|$revision"
        revision != 0L -> keyFor(1) + "|$revision"
        else -> keyFor(1)
    }
    val memoryKey = MemoryCache.Key(cacheKey)

    private fun keyFor(version: Int) =
        "${if (square) "grid" else "filmstrip"}:v$version:${photo.uri}|${photo.sizeBytes}|${photo.lastModified}|$edge"

    fun request(context: Context, placeholder: GalleryThumbnail = this) = ImageRequest.Builder(context)
        .data(this)
        .size(edge)
        .scale(if (square) Scale.FILL else Scale.FIT)
        .allowHardware(false)
        .precision(Precision.INEXACT)
        .memoryCacheKey(cacheKey)
        .placeholderMemoryCacheKey(placeholder.cacheKey)
        .crossfade(false)
        .build()

    companion object {
        private val sizes = intArrayOf(128, 192, 256, 320, 384, 512, 640, 768)

        fun bucket(pixels: Int) = sizes.firstOrNull { it >= pixels } ?: sizes.last()

        @OptIn(ExperimentalCoilApi::class)
        fun removeFrom(cache: DiskCache, photo: PhotoEntity, revision: Long) {
            fun remove(thumbnail: GalleryThumbnail) {
                cache.remove(thumbnail.cacheKey)
                if (photo.isVideo) cache.remove(thumbnail.keyFor(1))
            }
            sizes.forEach { edge ->
                remove(GalleryThumbnail(photo, edge))
                if (!photo.isVideo) remove(GalleryThumbnail(photo, edge, renderEdits = true, revision = revision))
            }
            remove(photo.galleryThumbnail(256, 0))
            if (photo.isVideo) {
                remove(photo.videoPoster())
            } else {
                sizes.forEach { remove(photo.galleryThumbnail(it, revision)) }
                remove(GalleryThumbnail(photo, 256, square = false, revision = revision))
            }
        }
    }
}

internal fun PhotoEntity.galleryThumbnail(edge: Int, revision: Long) =
    GalleryThumbnail(this, edge, square = false, renderEdits = true, revision = revision)
internal fun PhotoEntity.videoPoster() = GalleryThumbnail(this, edge = 768, square = false)

private const val QuickThumbnailEdge = 128

internal fun GalleryThumbnail.quickThumbnail(): GalleryThumbnail =
    if (edge <= QuickThumbnailEdge) this else copy(edge = QuickThumbnailEdge)

internal fun GalleryThumbnail.preferQuick(memory: MemoryCache?): GalleryThumbnail =
    if (memory?.get(memoryKey) != null) this else quickThumbnail()

@Composable
internal fun galleryPhotoRevision(uri: String): Long {
    val app = LocalContext.current.applicationContext as GalleryApp
    val revisions by app.photoEdits.thumbnailRevisions.collectAsState()
    return revisions[uri] ?: 0
}

/** Grid-sized assets use a separate cache from the full-screen camera previews. */
@OptIn(ExperimentalCoilApi::class)
internal class GalleryThumbnailFetcher private constructor(
    private val context: Context,
    private val model: GalleryThumbnail,
    private val loader: ImageLoader,
    private val cache: DiskCache,
    private val writes: ThumbnailDiskWrites,
) : Fetcher {
    private val photo = model.photo
    private val uri = Uri.parse(photo.uri)
    private val raw = Cr3Image(uri, photo.sizeBytes, photo.lastModified)

    override suspend fun fetch(): DrawableResult {
        val key = model.cacheKey
        val lock = locks[(key.hashCode() and Int.MAX_VALUE) % locks.size]
        return lock.withLock {
            loader.memoryCache?.get(model.memoryKey)?.bitmap?.let { return@withLock result(it, DataSource.MEMORY) }
            readCached()?.let { return@withLock rememberResult(it) }
            decodeSlots.withPermit {
                val app = context.applicationContext as GalleryApp
                val edits = if (model.renderEdits && !photo.isVideo) {
                    app.photoEdits.load(photo.uri)?.takeIf { it.hasVisibleChanges }
                } else null
                if (Build.VERSION.SDK_INT >= 29 && photo.source == "local" &&
                    !photo.isVideo && !photo.hasRawName() && edits == null && model.revision == 0L) {
                    readSystemThumbnail()?.let { return@withPermit rememberThumbnail(it) }
                }
                val bitmap = (if (photo.isVideo) videoFrame() else decodeFallback(fit = edits != null))
                    ?: throw IOException("无法读取媒体缩略图")
                currentCoroutineContext().ensureActive()
                val frameExif = if (edits?.frame.hasEffect == true) {
                    PhotoFrameExif.readForPhoto(
                        context = context,
                        uriString = photo.uri,
                        isCr3 = photo.hasRawName(),
                        takenAt = photo.takenAt,
                        sizeBytes = photo.sizeBytes,
                        lastModified = photo.lastModified,
                    )
                } else null
                val edited = edits?.render(bitmap, app.cubeLuts, app.photoFrameAssets, frameExif) ?: bitmap
                val thumbnail = if (model.square) square(edited) else fit(edited)
                if (edited !== bitmap && edited !== thumbnail) edited.recycle()
                writes.enqueue(cache, key, thumbnail)
                rememberResult(thumbnail)
            }
        }
    }

    private fun videoFrame(): Bitmap? {
        val retriever = MediaMetadataRetriever()
        return try {
            retriever.setDataSource(context, uri)
            retriever.readScaledVideoFrame(0, MediaMetadataRetriever.OPTION_CLOSEST, model.edge)
        } catch (_: RuntimeException) {
            null
        } finally {
            runCatching { retriever.release() }
        }
    }

    @androidx.annotation.RequiresApi(29)
    private suspend fun readSystemThumbnail(): Bitmap? = try {
        suspendCancellableCoroutine { continuation ->
            val signal = CancellationSignal()
            continuation.invokeOnCancellation { signal.cancel() }
            try {
                val size = Size(model.edge, model.edge)
                continuation.resumeWith(Result.success(context.contentResolver.loadThumbnail(uri, size, signal)))
            } catch (error: Exception) {
                continuation.resumeWithException(error)
            }
        }
    } catch (_: IOException) {
        null
    } catch (_: SecurityException) {
        null
    } catch (_: UnsupportedOperationException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private suspend fun decodeFallback(fit: Boolean): Bitmap? {
        val edge = if (fit) (model.edge * 2).coerceAtMost(1024) else model.edge
        if (photo.hasRawName()) {
            val preview = rawSource(edge)
            decode(preview, edge, fit)?.let { return it }
            if (preview is ByteArray) decode(raw, edge, fit)?.let { return it }
            return if (preview != uri) decode(uri, edge, fit) else null
        }
        decode(uri, edge, fit)?.let { return it }
        // Files whose extension hides a CR3 still get a thumbnail.
        val type = PhotoFormatProbe.read(context, photo.uri, photo.sizeBytes, photo.lastModified)
        if (type != PhotoFileType.CR3) return null
        val preview = rawSource(edge)
        return decode(preview, edge, fit) ?: if (preview is ByteArray) decode(raw, edge, fit) else null
    }

    private fun rawSource(edge: Int): Any {
        val fullPreview = PreviewCache.fileFor(raw.cacheKey)
        if (fullPreview.isFile && fullPreview.length() > 0) return fullPreview
        return try {
            context.contentResolver.openFileDescriptor(uri, "r")?.use { descriptor ->
                val parser = Cr3Parser.open(descriptor)
                if (parser.isStandaloneJpeg()) uri else parser.readGridPreview(edge) ?: raw
            } ?: raw
        } catch (_: IOException) {
            raw
        } catch (_: SecurityException) {
            raw
        }
    }

    private suspend fun decode(source: Any, edge: Int, fit: Boolean): Bitmap? {
        val request = ImageRequest.Builder(context)
            .data(source)
            .size(edge)
            .scale(if (model.square && !fit) Scale.FILL else Scale.FIT)
            .precision(Precision.EXACT)
            .allowHardware(false)
            .memoryCachePolicy(CachePolicy.DISABLED)
            .diskCachePolicy(CachePolicy.DISABLED)
            .build()
        return (loader.execute(request).drawable as? BitmapDrawable)?.bitmap
    }

    private fun result(bitmap: Bitmap, source: DataSource) =
        DrawableResult(BitmapDrawable(context.resources, bitmap), isSampled = true, dataSource = source)

    private fun rememberResult(bitmap: Bitmap): DrawableResult {
        GalleryThumbnailBounds.remember(bitmap)
        loader.memoryCache?.set(model.memoryKey, MemoryCache.Value(bitmap))
        return result(bitmap, DataSource.DISK)
    }

    private fun rememberThumbnail(bitmap: Bitmap): DrawableResult {
        val thumbnail = if (model.square) square(bitmap) else fit(bitmap)
        if (thumbnail !== bitmap) bitmap.recycle()
        return rememberResult(thumbnail)
    }

    private fun square(bitmap: Bitmap): Bitmap =
        ThumbnailUtils.extractThumbnail(bitmap, model.edge, model.edge)
            ?: throw IOException("无法生成照片缩略图")

    private fun fit(bitmap: Bitmap): Bitmap {
        val scale = model.edge.toFloat() / maxOf(bitmap.width, bitmap.height)
        if (scale >= 1f) return bitmap
        return Bitmap.createScaledBitmap(bitmap, (bitmap.width * scale).roundToInt().coerceAtLeast(1),
            (bitmap.height * scale).roundToInt().coerceAtLeast(1), true)
    }

    private fun readCached(): Bitmap? = try {
        cache.openSnapshot(model.cacheKey)?.use { BitmapFactory.decodeFile(it.data.toString()) }
    } catch (_: IOException) {
        null
    }

    class Factory(private val context: Context, private val cache: () -> DiskCache) : Fetcher.Factory<GalleryThumbnail> {
        private val writes = ThumbnailDiskWrites()

        override fun create(data: GalleryThumbnail, options: Options, imageLoader: ImageLoader): Fetcher =
            GalleryThumbnailFetcher(context, data, imageLoader, cache(), writes)
    }

    private companion object {
        val locks = Array(64) { Mutex() }
        val decodeSlots = Semaphore(4)
    }
}

@OptIn(ExperimentalCoilApi::class)
private class ThumbnailDiskWrites {
    private data class Pending(val editor: DiskCache.Editor, val bitmap: Bitmap)
    private val pending = Channel<Pending>(8)
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    init {
        scope.launch {
            for ((editor, bitmap) in pending) {
                try {
                    val format = if (bitmap.hasAlpha()) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
                    if (editor.data.toFile().outputStream().use { bitmap.compress(format, 86, it) }) {
                        editor.metadata.toFile().writeText("1")
                        editor.commit()
                    } else editor.abort()
                } catch (_: IOException) {
                    editor.abort()
                }
            }
        }
    }

    fun enqueue(cache: DiskCache, key: String, bitmap: Bitmap) {
        val editor = try { cache.openEditor(key) } catch (_: IOException) { null } ?: return
        if (pending.trySend(Pending(editor, bitmap)).isFailure) editor.abort()
    }
}
