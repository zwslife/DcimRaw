package com.dcimgallery.raw.core.raw

import android.app.RecoverableSecurityException
import android.content.ContentUris
import android.content.Context
import android.content.IntentSender
import android.graphics.Bitmap
import android.media.MediaScannerConnection
import android.net.Uri
import android.os.Build
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.system.ErrnoException
import android.system.Os
import android.system.OsConstants
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.io.FileNotFoundException
import java.io.InputStream
import java.io.RandomAccessFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

internal sealed interface PhotoOverwriteResult {
    data class Updated(val bitmap: Bitmap) : PhotoOverwriteResult
    data class CopyRequired(val notice: String = "修图版已另存到系统相册") : PhotoOverwriteResult
    data class NeedsChoice(val reason: String) : PhotoOverwriteResult
}

internal class PhotoOverwrite(private val context: Context) {
    private val resolver = context.contentResolver

    suspend fun save(
        uri: Uri,
        authorize: suspend (IntentSender) -> Boolean,
        onSaved: () -> Unit,
        render: (File, Bitmap.CompressFormat, File) -> Bitmap,
    ): PhotoOverwriteResult {
        val header = checkNotNull(resolver.openInputStream(uri)) { "无法读取原图" }.use(::readHeader)
        if (PhotoFileType.fromHeader(header) == PhotoFileType.CR3) return PhotoOverwriteResult.CopyRequired()
        val mediaUri = mediaItemUri(uri)
        if (mediaUri == null && isReadOnlyDocument(uri)) return PhotoOverwriteResult.CopyRequired()
        val format = formatOf(header)
            ?: return PhotoOverwriteResult.CopyRequired("此格式无法写回，修图版已另存到系统相册")
        val descriptor = openWritable(uri, mediaUri, authorize)
            ?: return PhotoOverwriteResult.NeedsChoice("未能获得原图的写入权限")

        val edited = descriptor.use {
            val fd = descriptor.fileDescriptor
            val original = try {
                val stat = Os.fstat(fd)
                if (!OsConstants.S_ISREG(stat.st_mode)) return@use null
                Os.lseek(fd, 0, OsConstants.SEEK_SET)
                stat
            } catch (_: ErrnoException) {
                return@use null
            }
            val backup = File.createTempFile("original-", ".bak", context.filesDir)
            var keepBackup = false
            try {
                ParcelFileDescriptor.AutoCloseInputStream(ParcelFileDescriptor.dup(fd)).use { input ->
                    backup.outputStream().use { input.copyTo(it) }
                }
                if (!canReplace(backup, format)) {
                    return PhotoOverwriteResult.CopyRequired("原图含附加内容或编码不受支持，修图版已另存到系统相册")
                }
                val staged = File.createTempFile("edited-", ".image", context.cacheDir)
                try {
                    val bitmap = render(backup, format, staged)
                    // No truncation takes place until the complete replacement has been encoded.
                    try {
                        withContext(NonCancellable) {
                            val current = Os.fstat(fd)
                            check(current.st_size == original.st_size && current.st_mtime == original.st_mtime &&
                                current.st_ctime == original.st_ctime) { "原图已被其他应用修改，请重新打开后编辑" }
                            try {
                                replace(descriptor, staged)
                            } catch (writeError: Exception) {
                                try {
                                    replace(descriptor, backup)
                                } catch (_: Exception) {
                                    keepBackup = true
                                    throw IllegalStateException("写回原图失败，备份已保存在应用内", writeError)
                                }
                                throw writeError
                            }
                            onSaved()
                        }
                        bitmap
                    } catch (failure: Exception) {
                        bitmap.recycle()
                        throw failure
                    }
                } finally {
                    staged.delete()
                }
            } finally {
                if (!keepBackup) backup.delete()
            }
        }
        if (edited == null) return PhotoOverwriteResult.CopyRequired("原位置无法写回，修图版已另存到系统相册")
        notifyMediaChanged(mediaUri ?: uri, uri)
        return PhotoOverwriteResult.Updated(edited)
    }

    private fun mediaItemUri(uri: Uri): Uri? {
        val media = when {
            uri.authority == MediaStore.AUTHORITY -> uri
            Build.VERSION.SDK_INT >= 29 && DocumentsContract.isDocumentUri(context, uri) ->
                runCatching { MediaStore.getMediaUri(context, uri) }.getOrNull() ?: return null
            else -> return null
        }
        if (Build.VERSION.SDK_INT < 29) return media
        return runCatching {
            val volume = resolver.query(media, arrayOf(MediaStore.MediaColumns.VOLUME_NAME), null, null, null)
                ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
                ?: return@runCatching media
            ContentUris.withAppendedId(MediaStore.Images.Media.getContentUri(volume), ContentUris.parseId(media))
        }.getOrDefault(media)
    }

    private fun isReadOnlyDocument(uri: Uri): Boolean {
        if (!DocumentsContract.isDocumentUri(context, uri)) return false
        val flags = runCatching {
            resolver.query(uri, arrayOf(DocumentsContract.Document.COLUMN_FLAGS), null, null, null)?.use {
                if (it.moveToFirst() && !it.isNull(0)) it.getInt(0) else null
            }
        }.getOrNull()
        return flags != null && flags and DocumentsContract.Document.FLAG_SUPPORTS_WRITE == 0
    }

    private suspend fun openWritable(
        uri: Uri, mediaUri: Uri?, authorize: suspend (IntentSender) -> Boolean,
    ): ParcelFileDescriptor? {
        val candidates = if (uri.authority == MediaStore.AUTHORITY) listOfNotNull(mediaUri, uri).distinct()
            else listOfNotNull(uri, mediaUri).distinct()
        var recoverable: IntentSender? = null
        fun open(): ParcelFileDescriptor? = candidates.firstNotNullOfOrNull { target ->
            try {
                resolver.openFileDescriptor(target, "rw")
            } catch (denied: SecurityException) {
                if (Build.VERSION.SDK_INT == 29 && denied is RecoverableSecurityException) {
                    recoverable = denied.userAction.actionIntent.intentSender
                }
                null
            } catch (_: FileNotFoundException) {
                null
            } catch (_: UnsupportedOperationException) {
                null
            }
        }
        open()?.let { return it }
        // Some providers report a denied open as FileNotFoundException, even for readable items.
        val sender = if (Build.VERSION.SDK_INT >= 30 && mediaUri != null) {
            candidates.filter { it.authority == MediaStore.AUTHORITY }.firstNotNullOfOrNull { target ->
                runCatching { MediaStore.createWriteRequest(resolver, listOf(target)).intentSender }.getOrNull()
            }
        } else recoverable
        return if (sender != null && authorize(sender)) open() else null
    }

    private fun notifyMediaChanged(indexedUri: Uri, originalUri: Uri) {
        runCatching {
            resolver.notifyChange(originalUri, null)
            if (indexedUri != originalUri) resolver.notifyChange(indexedUri, null)
            if (indexedUri.authority != MediaStore.AUTHORITY) return@runCatching
            val path = resolver.query(indexedUri, arrayOf(MediaStore.MediaColumns.DATA), null, null, null)
                ?.use { cursor -> if (cursor.moveToFirst()) cursor.getString(0) else null }
            if (path != null) {
                MediaScannerConnection.scanFile(context, arrayOf(path), null) { _, _ ->
                    runCatching { resolver.notifyChange(indexedUri, null) }
                }
            }
        }
    }

    private fun readHeader(input: InputStream): ByteArray {
        val bytes = ByteArray(12)
        var size = 0
        while (size < bytes.size) {
            val read = input.read(bytes, size, bytes.size - size)
            if (read <= 0) break
            size += read
        }
        return bytes.copyOf(size)
    }

    @Suppress("DEPRECATION")
    private fun formatOf(header: ByteArray): Bitmap.CompressFormat? = when {
        PhotoFileType.fromHeader(header) == PhotoFileType.JPEG -> Bitmap.CompressFormat.JPEG
        header.size >= 8 && header[0] == 0x89.toByte() && String(header, 1, 7, Charsets.ISO_8859_1) == "PNG\r\n\u001a\n" ->
            Bitmap.CompressFormat.PNG
        header.size >= 12 && String(header, 0, 4, Charsets.US_ASCII) == "RIFF" &&
            String(header, 8, 4, Charsets.US_ASCII) == "WEBP" ->
            if (Build.VERSION.SDK_INT >= 30) Bitmap.CompressFormat.WEBP_LOSSLESS else Bitmap.CompressFormat.WEBP
        else -> null
    }

    private fun replace(descriptor: ParcelFileDescriptor, replacement: File) {
        val fd = descriptor.fileDescriptor
        Os.lseek(fd, 0, OsConstants.SEEK_SET)
        ParcelFileDescriptor.AutoCloseOutputStream(ParcelFileDescriptor.dup(fd)).use { out ->
            replacement.inputStream().use { it.copyTo(out) }
            Os.ftruncate(fd, replacement.length())
            fd.sync()
        }
    }

    private fun canReplace(file: File, format: Bitmap.CompressFormat): Boolean = RandomAccessFile(file, "r").use { data ->
        if (data.length() < 16) return@use false
        when (format) {
            Bitmap.CompressFormat.JPEG -> {
                if (data.readUnsignedShort() != 0xffd8) return@use false
                if (!endsWithJpegImage(data)) return@use false
                // A multi-picture JPEG can contain an HDR gain map or a second exposure.
                data.seek(2)
                while (data.filePointer + 4 < data.length() && data.readUnsignedByte() == 0xff) {
                    var marker = data.readUnsignedByte()
                    while (marker == 0xff && data.filePointer < data.length()) marker = data.readUnsignedByte()
                    if (marker == 0xda) return@use true
                    val length = data.readUnsignedShort()
                    if (length < 2 || data.filePointer + length - 2 > data.length()) return@use false
                    val next = data.filePointer + length - 2
                    if (marker == 0xe2 && length >= 6 && data.readInt() == 0x4d504600) return@use false
                    data.seek(next)
                }
                false
            }
            Bitmap.CompressFormat.PNG -> {
                if (data.readLong() != 0x89504e470d0a1a0aUL.toLong()) return@use false
                while (data.filePointer + 12 <= data.length()) {
                    val length = data.readInt()
                    val type = data.readInt()
                    if (length < 0 || data.filePointer + length + 4 > data.length()) return@use false
                    if (type == 0x6163544c) return@use false // acTL, animated PNG
                    if (type == 0x49444154) return@use true // IDAT
                    data.seek(data.filePointer + length + 4)
                }
                false
            }
            else -> {
                if (data.readInt() != 0x52494646) return@use false // RIFF
                data.skipBytes(4)
                if (data.readInt() != 0x57454250) return@use false // WEBP
                val chunk = data.readInt()
                if (chunk == 0x56503858 && data.length() >= 21) { // VP8X
                    data.skipBytes(4)
                    data.readUnsignedByte() and 0x02 == 0
                } else chunk == 0x56503820 || chunk == 0x5650384c // VP8, VP8L
            }
        }
    }

    /** Some cameras align their JPEG files with zero or FF bytes after the end marker. */
    private fun endsWithJpegImage(data: RandomAccessFile): Boolean {
        val buffer = ByteArray(4096)
        var end = data.length()
        while (end > 2) {
            val start = (end - buffer.size).coerceAtLeast(2)
            val count = (end - start).toInt()
            data.seek(start)
            data.readFully(buffer, 0, count)
            for (i in count - 1 downTo 0) {
                val byte = buffer[i].toInt() and 255
                if (byte == 0 || byte == 0xff) continue
                if (byte != 0xd9) return false
                data.seek(start + i - 1)
                return data.readUnsignedByte() == 0xff
            }
            end = start
        }
        return false
    }

    companion object {
        fun preserveExif(original: File, staged: File, width: Int, height: Int) {
            val from = ExifInterface(original)
            if (preservedTags.none { from.getAttribute(it) != null }) return
            val to = ExifInterface(staged)
            preservedTags.forEach { tag -> from.getAttribute(tag)?.let { to.setAttribute(tag, it) } }
            to.setAttribute(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL.toString())
            to.setAttribute(ExifInterface.TAG_PIXEL_X_DIMENSION, width.toString())
            to.setAttribute(ExifInterface.TAG_PIXEL_Y_DIMENSION, height.toString())
            to.saveAttributes()
        }

        private val preservedTags = listOf(
            ExifInterface.TAG_DATETIME, ExifInterface.TAG_DATETIME_ORIGINAL, ExifInterface.TAG_DATETIME_DIGITIZED,
            ExifInterface.TAG_OFFSET_TIME, ExifInterface.TAG_OFFSET_TIME_ORIGINAL, ExifInterface.TAG_OFFSET_TIME_DIGITIZED,
            ExifInterface.TAG_SUBSEC_TIME, ExifInterface.TAG_SUBSEC_TIME_ORIGINAL, ExifInterface.TAG_SUBSEC_TIME_DIGITIZED,
            ExifInterface.TAG_GPS_LATITUDE, ExifInterface.TAG_GPS_LATITUDE_REF,
            ExifInterface.TAG_GPS_LONGITUDE, ExifInterface.TAG_GPS_LONGITUDE_REF,
            ExifInterface.TAG_GPS_ALTITUDE, ExifInterface.TAG_GPS_ALTITUDE_REF,
            ExifInterface.TAG_GPS_DATESTAMP, ExifInterface.TAG_GPS_TIMESTAMP,
            ExifInterface.TAG_MAKE, ExifInterface.TAG_MODEL, ExifInterface.TAG_LENS_MODEL,
            ExifInterface.TAG_FOCAL_LENGTH, ExifInterface.TAG_F_NUMBER, ExifInterface.TAG_EXPOSURE_TIME,
            ExifInterface.TAG_PHOTOGRAPHIC_SENSITIVITY, ExifInterface.TAG_FLASH,
            ExifInterface.TAG_ARTIST, ExifInterface.TAG_COPYRIGHT,
        )
    }
}
