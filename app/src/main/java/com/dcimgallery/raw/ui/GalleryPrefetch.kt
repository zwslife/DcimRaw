package com.dcimgallery.raw.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.platform.LocalContext
import coil.imageLoader
import com.dcimgallery.raw.GalleryApp
import com.dcimgallery.raw.data.db.PhotoEntity
import com.dcimgallery.raw.core.coil.galleryThumbnail
import com.dcimgallery.raw.core.coil.preferQuick
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit

@Composable
internal fun PrefetchGalleryThumbnails(
    items: List<PhotoEntity>, edge: Int, ahead: Int, behind: Int,
    readWindow: () -> IntRange,
) {
    val context = LocalContext.current
    val loader = context.imageLoader
    val revisions = (context.applicationContext as GalleryApp).photoEdits.thumbnailRevisions
    val visibleWindow by rememberUpdatedState(readWindow)
    LaunchedEffect(items, edge, loader, ahead, behind) {
        val jobs = mutableMapOf<Int, Job>()
        val slots = Semaphore(2)
        var previous = -1
        var forward = true
        snapshotFlow { visibleWindow() }.collect { visible ->
            if (visible.isEmpty()) {
                jobs.values.forEach { it.cancel() }
                jobs.clear()
                return@collect
            }
            if (visible.first != previous) forward = visible.first > previous
            previous = visible.first
            val before = (visible.first - 1 downTo 0).asSequence()
            val after = (visible.last + 1 until items.size).asSequence()
            val near = if (forward) after.take(ahead) + before.take(behind) else before.take(ahead) + after.take(behind)
            val wanted = near.toSet()
            jobs.entries.removeAll { (index, job) ->
                val nearby = index in wanted || index in visible
                if (!nearby) job.cancel()
                !nearby || job.isCompleted
            }
            for (index in wanted) {
                if (index in jobs) continue
                val photo = items.getOrNull(index) ?: continue
                val thumbnail = photo.galleryThumbnail(edge, revisions.value[photo.uri] ?: 0)
                    .preferQuick(loader.memoryCache)
                if (loader.memoryCache?.get(thumbnail.memoryKey) != null) continue
                jobs[index] = launch {
                    slots.withPermit {
                        if (loader.memoryCache?.get(thumbnail.memoryKey) == null) {
                            loader.execute(thumbnail.request(context))
                        }
                    }
                }
            }
        }
    }
}
