package com.dcimgallery.raw.core.media

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.provider.DocumentsContract
import android.provider.MediaStore
import android.util.AtomicFile
import android.webkit.MimeTypeMap
import com.dcimgallery.raw.data.db.PhotoEntity
import com.dcimgallery.raw.data.db.isVideo
import com.dcimgallery.raw.data.scan.TrashedPhoto
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import org.json.JSONObject

/** Recycle bin for providers that cannot move media to the Android system trash. */
internal class PrivatePhotoTrash(context: Context) {
    private val root = File(context.filesDir, "recently-deleted")
    private val resolver = context.contentResolver

    data class Backup(val directory: File, val source: Uri) {
        fun finish(removed: Boolean, sourceIntact: Boolean) {
            try {
                if (removed) File(directory, "ready").createNewFile()
                else if (sourceIntact) directory.deleteRecursively()
            } finally {
                transfers.remove(directory.name)
            }
        }
    }

    fun stage(photo: PhotoEntity): Backup {
        val source = Uri.parse(photo.uri)
        val (target, volume) = originalLocation(photo, source)
        val directory = File(root, UUID.randomUUID().toString())
        transfers.add(directory.name)
        try {
            check(directory.mkdirs()) { "无法建立回收站文件夹" }
            val payload = File(directory, "original")
            val length = FileOutputStream(payload).use { out ->
                val copied = checkNotNull(resolver.openInputStream(source)) { "无法读取原文件" }.use { it.copyTo(out) }
                out.fd.sync()
                copied
            }
            check(length > 0 && (photo.sizeBytes <= 0 || photo.sizeBytes == length)) { "未能完整保留原文件" }
            val extension = photo.displayName.substringAfterLast('.', "").lowercase(Locale.ROOT)
            val mime = photo.videoMimeType ?: resolver.getType(source)?.takeUnless { it == "application/octet-stream" }
                ?: MimeTypeMap.getSingleton().getMimeTypeFromExtension(extension)
                ?: if (extension == "cr3") "image/x-canon-cr3" else "application/octet-stream"
            writeNote(directory, JSONObject()
                .put("source", photo.uri).put("name", photo.displayName).put("mime", mime)
                .put("video", photo.isVideo).put("album", photo.source)
                .put("location", target).put("takenAt", photo.takenAt).put("capture", photo.captureTimeMillis ?: 0L)
                .put("volume", volume)
                .put("expires", System.currentTimeMillis() + TimeUnit.DAYS.toMillis(30)))
            return Backup(directory, source)
        } catch (error: Exception) {
            directory.deleteRecursively()
            transfers.remove(directory.name)
            throw error
        }
    }

    fun entries(): List<TrashedPhoto> = root.listFiles().orEmpty().mapNotNull { directory ->
        if (directory.name in transfers) return@mapNotNull null
        val note = note(directory) ?: return@mapNotNull null
        val expires = note.getLong("expires")
        if (expires <= System.currentTimeMillis()) {
            directory.deleteRecursively()
            return@mapNotNull null
        }
        val source = note.getString("source")
        if (!File(directory, "ready").isFile && !isGone(Uri.parse(source))) return@mapNotNull null
        val payload = File(directory, "original")
        if (!payload.isFile) return@mapNotNull null
        val photo = PhotoEntity(Uri.fromFile(payload).toString(), note.getString("name"), payload.length(), payload.lastModified(),
            note.getLong("takenAt"), "", note.getString("album"),
            videoMimeType = note.getString("mime").takeIf { note.getBoolean("video") })
        TrashedPhoto(photo, expires, privateId = directory.name, originalUri = source)
    }

    fun restore(id: String): Uri {
        check(UUID.fromString(id).toString() == id)
        val directory = File(root, id)
        val note = checkNotNull(note(directory)) { "最近删除中的文件不存在" }
        check(note.getLong("expires") > System.currentTimeMillis()) { "该项目已过期" }
        val payload = File(directory, "original")
        val prior = note.optString("restoring").takeIf(String::isNotEmpty)?.let(Uri::parse)
        val destination = prior ?: createDestination(note).also {
            try {
                writeNote(directory, note.put("restoring", it.toString()))
            } catch (error: Exception) {
                discardDestination(note, it)
                throw error
            }
        }
        try {
            val output = checkNotNull(resolver.openFileDescriptor(destination, "rwt")) { "无法恢复到原位置" }
            android.os.ParcelFileDescriptor.AutoCloseOutputStream(output).use { out ->
                payload.inputStream().use { it.copyTo(out) }
                out.fd.sync()
            }
            if (note.getString("album") == "local" && Build.VERSION.SDK_INT >= 29) {
                check(resolver.update(destination, ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) },
                    null, null) > 0) { "无法重新发布照片或视频" }
            }
        } catch (error: Exception) {
            if (discardDestination(note, destination)) writeNote(directory, note.apply { remove("restoring") })
            throw error
        }
        directory.deleteRecursively()
        return destination
    }

    fun purge(id: String) {
        check(UUID.fromString(id).toString() == id && id !in transfers)
        val directory = File(root, id)
        val payload = File(directory, "original")
        if (payload.exists()) check(payload.delete()) { "无法彻底删除回收站文件" }
        directory.deleteRecursively()
    }

    fun isGone(uri: Uri): Boolean = try {
        resolver.query(uri, null, null, null, null)?.use { !it.moveToFirst() } ?: false
    } catch (_: FileNotFoundException) {
        true
    } catch (_: Exception) {
        false
    }

    fun isPresent(uri: Uri): Boolean = runCatching {
        resolver.query(uri, null, null, null, null)?.use { it.moveToFirst() } == true
    }.getOrDefault(false)

    private fun originalLocation(photo: PhotoEntity, uri: Uri): Pair<String, String> {
        if (photo.source != "local") return checkNotNull(photo.parentDocumentUri) { "原目录暂不可读取" } to ""
        val modern = Build.VERSION.SDK_INT >= 29
        val columns = if (modern) arrayOf(MediaStore.MediaColumns.RELATIVE_PATH, MediaStore.MediaColumns.VOLUME_NAME)
            else arrayOf(MediaStore.MediaColumns.DATA)
        return checkNotNull(resolver.query(uri, columns, null, null, null)?.use {
            if (!it.moveToFirst()) null else it.getString(0)?.let { path ->
                path to (if (modern) it.getString(1) ?: MediaStore.VOLUME_EXTERNAL_PRIMARY else "external")
            }
        }) { "找不到原位置" }
    }

    private fun createDestination(note: JSONObject): Uri {
        val name = note.getString("name")
        val mime = note.getString("mime")
        val location = note.getString("location")
        if (note.getString("album") != "local") {
            val parent = Uri.parse(location)
            return checkNotNull(DocumentsContract.createDocument(resolver, parent, mime, name)) { "原目录暂不可写入" }
        }
        val video = note.getBoolean("video")
        val volume = note.getString("volume").let {
            if (Build.VERSION.SDK_INT >= 29 && (it.isBlank() || it == MediaStore.VOLUME_EXTERNAL)) MediaStore.VOLUME_EXTERNAL_PRIMARY else it
        }
        val collection = if (video) MediaStore.Video.Media.getContentUri(volume) else MediaStore.Images.Media.getContentUri(volume)
        if (Build.VERSION.SDK_INT < 29) check(!File(location).exists()) { "原位置已有同名文件" }
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, name)
            put(MediaStore.MediaColumns.MIME_TYPE, mime)
            val capture = note.getLong("capture")
            if (capture > 0) put(MediaStore.MediaColumns.DATE_TAKEN, capture)
            if (Build.VERSION.SDK_INT >= 29) {
                put(MediaStore.MediaColumns.RELATIVE_PATH, location)
                put(MediaStore.MediaColumns.IS_PENDING, 1)
            } else put(MediaStore.MediaColumns.DATA, location)
        }
        return checkNotNull(resolver.insert(collection, values)) { "无法恢复到系统相册" }
    }

    private fun discardDestination(note: JSONObject, uri: Uri): Boolean = runCatching {
        if (note.getString("album") == "local") resolver.delete(uri, null, null) > 0
        else DocumentsContract.deleteDocument(resolver, uri)
    }.getOrDefault(false) || isGone(uri)

    private fun note(directory: File): JSONObject? = runCatching {
        JSONObject(AtomicFile(File(directory, "entry.json")).readFully().decodeToString())
    }.getOrNull()

    private fun writeNote(directory: File, note: JSONObject) {
        val atomic = AtomicFile(File(directory, "entry.json"))
        val output = atomic.startWrite()
        try {
            output.write(note.toString().encodeToByteArray())
            atomic.finishWrite(output)
        } catch (error: Exception) {
            atomic.failWrite(output)
            throw error
        }
    }

    private companion object {
        val transfers = ConcurrentHashMap.newKeySet<String>()
    }
}
