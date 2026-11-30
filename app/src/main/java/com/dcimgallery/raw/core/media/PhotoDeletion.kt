package com.dcimgallery.raw.core.media

import android.app.RecoverableSecurityException
import android.content.Context
import android.content.IntentSender
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.MediaStore
import com.dcimgallery.raw.data.db.PhotoEntity
import com.dcimgallery.raw.data.scan.TrashedPhoto
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException

internal fun PhotoEntity.usesSystemTrash(): Boolean = source == "local" && Build.VERSION.SDK_INT >= 30

/** Removes items from the active library, using the system trash where available. */
class PhotoDeletion(private val context: Context) {
    private val privateTrash = PrivatePhotoTrash(context)

    suspend fun delete(photos: List<PhotoEntity>, authorize: suspend (IntentSender) -> Boolean,
        onDeleted: suspend (Set<String>) -> Unit): DeleteReport {
        val byUri = photos.associateBy { it.uri }
        val plan = deletionPlan(photos.map { DeleteTarget(it.uri, it.usesSystemTrash()) })
        return executeDeletion(plan, execute = { batch ->
            try {
                if (batch.systemManaged && Build.VERSION.SDK_INT >= 30) {
                    val sender = withContext(Dispatchers.IO) {
                        MediaStore.createTrashRequest(context.contentResolver, batch.uris.map(Uri::parse), true).intentSender
                    }
                    if (!authorize(sender)) DeleteAttempt(emptySet(), cancelled = true)
                    else DeleteAttempt(withContext(Dispatchers.IO) {
                        batch.uris.filter { runCatching { isTrashed(it) }.getOrDefault(false) || isMissing(it) }.toSet()
                    })
                } else {
                    val photo = byUri.getValue(batch.uris.single())
                    val backup = withContext(Dispatchers.IO) { privateTrash.stage(photo) }
                    var removed = false
                    try {
                        try {
                            removed = withContext(Dispatchers.IO) { deleteDirect(photo, backup.source) }
                            DeleteAttempt(if (removed) setOf(photo.uri) else emptySet())
                        } catch (error: SecurityException) {
                            if (Build.VERSION.SDK_INT == 29 && photo.source == "local" && error is RecoverableSecurityException) {
                                if (!authorize(error.userAction.actionIntent.intentSender)) DeleteAttempt(emptySet(), cancelled = true)
                                else {
                                    removed = withContext(Dispatchers.IO) { deleteDirect(photo, backup.source) }
                                    DeleteAttempt(if (removed) setOf(photo.uri) else emptySet())
                                }
                            } else DeleteAttempt(emptySet())
                        }
                    } finally {
                        withContext(Dispatchers.IO + NonCancellable) {
                            val gone = removed || privateTrash.isGone(backup.source)
                            backup.finish(gone, sourceIntact = !gone && privateTrash.isPresent(backup.source))
                        }
                    }
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { DeleteAttempt(emptySet()) }
        }, onDeleted = onDeleted)
    }

    internal suspend fun changeTrash(
        items: List<TrashedPhoto>,
        restore: Boolean,
        authorize: suspend (IntentSender) -> Boolean,
        onChanged: suspend (List<TrashedPhoto>, Map<String, String>) -> Unit,
    ): DeleteReport {
        val byUri = items.associateBy { it.photo.uri }
        val restoredUris = mutableMapOf<String, String>()
        val plan = deletionPlan(items.map { DeleteTarget(it.photo.uri, it.privateId == null) })
        return executeDeletion(plan, execute = { batch ->
            try {
                if (batch.systemManaged) {
                    changeSystemTrash(batch.uris, restore, authorize)
                } else {
                    val uri = batch.uris.single()
                    val privateId = checkNotNull(byUri.getValue(uri).privateId)
                    withContext(Dispatchers.IO) {
                        if (restore) restoredUris[uri] = privateTrash.restore(privateId).toString()
                        else privateTrash.purge(privateId)
                    }
                    DeleteAttempt(setOf(uri))
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { DeleteAttempt(emptySet()) }
        }, onDeleted = { changed ->
            val destinations = if (restore) {
                changed.associateWith { restoredUris.remove(it) ?: byUri.getValue(it).originalUri }
            } else emptyMap()
            onChanged(changed.map(byUri::getValue), destinations)
        })
    }

    private suspend fun changeSystemTrash(
        requested: List<String>, restore: Boolean, authorize: suspend (IntentSender) -> Boolean,
    ): DeleteAttempt {
        if (Build.VERSION.SDK_INT < 30) return DeleteAttempt(emptySet())
        val eligible = withContext(Dispatchers.IO) {
            requested.map(Uri::parse).filter { mediaState(it) == MediaState.TRASHED }
        }
        if (eligible.isEmpty()) return DeleteAttempt(emptySet())
        val resolver = context.contentResolver
        val sender = withContext(Dispatchers.IO) {
            if (restore) MediaStore.createTrashRequest(resolver, eligible, false).intentSender
            else MediaStore.createDeleteRequest(resolver, eligible).intentSender
        }
        if (!authorize(sender)) return DeleteAttempt(emptySet(), cancelled = true)
        val expected = if (restore) MediaState.ACTIVE else MediaState.MISSING
        return DeleteAttempt(withContext(Dispatchers.IO) {
            eligible.filter { mediaState(it) == expected }.mapTo(HashSet(), Uri::toString)
        })
    }

    private enum class MediaState { ACTIVE, TRASHED, MISSING }

    private fun isTrashed(raw: String) = mediaState(Uri.parse(raw)) == MediaState.TRASHED

    private fun mediaState(uri: Uri): MediaState? = try {
        context.contentResolver.query(uri, arrayOf(MediaStore.MediaColumns.IS_TRASHED), Bundle().apply {
            putInt(MediaStore.QUERY_ARG_MATCH_TRASHED, MediaStore.MATCH_INCLUDE)
        }, null)?.use {
            when {
                !it.moveToFirst() -> MediaState.MISSING
                it.getInt(0) == 1 -> MediaState.TRASHED
                else -> MediaState.ACTIVE
            }
        }
    } catch (_: FileNotFoundException) {
        MediaState.MISSING
    } catch (_: SecurityException) {
        null
    } catch (_: IllegalArgumentException) {
        null
    }

    private fun deleteDirect(photo: PhotoEntity, uri: Uri): Boolean =
        if (photo.source == "local") context.contentResolver.delete(uri, null, null) > 0 || isMissing(photo.uri)
        else DocumentsContract.deleteDocument(context.contentResolver, uri) || isMissing(photo.uri)

    private fun isMissing(raw: String): Boolean = try {
        context.contentResolver.query(Uri.parse(raw), null, null, null, null)?.use { !it.moveToFirst() } ?: false
    } catch (_: FileNotFoundException) { true }
    catch (_: Exception) { false }
}
