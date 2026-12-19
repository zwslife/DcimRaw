package com.dcimgallery.raw

import android.app.Application
import android.content.IntentSender
import android.database.ContentObserver
import android.graphics.Bitmap
import android.net.Uri
import android.os.Build
import android.os.Process
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import android.provider.MediaStore
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.dcimgallery.raw.core.coil.GalleryThumbnail
import com.dcimgallery.raw.core.coil.PreviewCache
import com.dcimgallery.raw.core.raw.DecodedCache
import com.dcimgallery.raw.core.raw.PhotoOverwriteResult
import com.dcimgallery.raw.core.collage.CollageExporter
import com.dcimgallery.raw.core.frame.PhotoFrameExif
import com.dcimgallery.raw.core.frame.PhotoFrameCatalog
import com.dcimgallery.raw.core.frame.PhotoFrameSelection
import com.dcimgallery.raw.core.frame.hasEffect as hasFrameEffect
import com.dcimgallery.raw.core.raw.RawDecodeRepository
import com.dcimgallery.raw.core.raw.RawDecoder
import com.dcimgallery.raw.core.saf.SafManager
import com.dcimgallery.raw.core.tone.ToneParams
import com.dcimgallery.raw.core.tone.TonePreviewScheduler
import com.dcimgallery.raw.core.tone.DefaultFilterStrength
import com.dcimgallery.raw.core.tone.FilterCatalog
import com.dcimgallery.raw.core.tone.FilterSelection
import com.dcimgallery.raw.core.tone.MaskLayer
import com.dcimgallery.raw.core.tone.MaskRenderCache
import com.dcimgallery.raw.core.tone.render
import com.dcimgallery.raw.core.tone.PhotoEdits
import com.dcimgallery.raw.core.tone.hasColorChanges
import com.dcimgallery.raw.core.tone.hasEffect
import com.dcimgallery.raw.core.tone.hasVisibleChanges
import com.dcimgallery.raw.core.tone.PhotoEditClipboard
import com.dcimgallery.raw.data.db.PhotoEntity
import com.dcimgallery.raw.data.repo.PhotoRepository
import com.dcimgallery.raw.core.media.PhotoDeletion
import com.dcimgallery.raw.core.media.usesSystemTrash
import com.dcimgallery.raw.core.media.LocalMediaAccess
import com.dcimgallery.raw.core.media.canReadPhotoLocation
import com.dcimgallery.raw.core.media.localMediaAccess
import com.dcimgallery.raw.core.media.nextPreviewAfterDeletion
import com.dcimgallery.raw.data.db.isVideo
import com.dcimgallery.raw.data.scan.AlbumFilter
import com.dcimgallery.raw.data.scan.GalleryAlbums
import com.dcimgallery.raw.data.scan.GalleryTimelineState
import com.dcimgallery.raw.data.scan.PhotoCitySource
import com.dcimgallery.raw.data.scan.TimelineFilter
import com.dcimgallery.raw.data.scan.TrashedPhoto
import com.dcimgallery.raw.data.scan.buildGalleryTimeline
import com.dcimgallery.raw.data.scan.filterTimelineDayPhotos
import com.dcimgallery.raw.data.scan.galleryAlbums
import com.dcimgallery.raw.data.scan.cityAlbumCards
import com.dcimgallery.raw.data.scan.contents
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.collectLatest
import com.dcimgallery.raw.core.geometry.PhotoGeometry
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withTimeoutOrNull

data class DeleteAuthorization(val id: Long, val sender: IntentSender, val launched: Boolean = false)
internal data class PreviewDeletionLanding(val removedUri: String, val targetUri: String, val fromEnd: Boolean)
internal data class RecentlyDeletedState(
    val items: List<TrashedPhoto> = emptyList(),
    val loading: Boolean = true,
    val failed: Boolean = false,
)
internal class AlbumDraft(val source: String) {
    var name by mutableStateOf("")
    var picking by mutableStateOf(false)
    var favoritesOnly by mutableStateOf(false)
    val uris = mutableStateListOf<String>()
    var saving by mutableStateOf(false)
    var error by mutableStateOf<String?>(null)
}

internal class GallerySelection(val album: AlbumFilter? = null)

internal data class GalleryContent(
    val selection: GallerySelection = GallerySelection(),
    val photos: List<PhotoEntity> = emptyList(),
    val loadingAlbum: Boolean = false,
) {
    val album get() = selection.album
}
data class EditWriteAuthorization(val id: Long, val sender: IntentSender, val launched: Boolean = false)

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val galleryApp = app as GalleryApp
    private val repository = PhotoRepository(galleryApp)
    private val _gallerySource = MutableStateFlow<String?>(null)
    val gallerySource: StateFlow<String?> = _gallerySource

    fun selectGallerySource(source: String) {
        if (_gallerySource.value == source || _deleting.value) return
        closePager()
        cancelSelection()
        _timelineFilter.value = TimelineFilter()
        _galleryContent.value = GalleryContent()
        _gallerySource.value = source
        rescan()
    }

    private val _selecting = MutableStateFlow(false)
    val selecting: StateFlow<Boolean> = _selecting
    private val _selectedUris = MutableStateFlow<Set<String>>(emptySet())
    val selectedUris: StateFlow<Set<String>> = _selectedUris
    private val _deleting = MutableStateFlow(false)
    val deleting: StateFlow<Boolean> = _deleting
    private val _deleteAuthorization = MutableStateFlow<DeleteAuthorization?>(null)
    val deleteAuthorization: StateFlow<DeleteAuthorization?> = _deleteAuthorization
    private var deleteConsent: CompletableDeferred<Boolean>? = null
    private var consentId = 0L
    private var currentPhotoUri: String? = null
    private var settledPhotoUri: String? = null
    private var previewForward = true
    private val _previewDeletionLanding = MutableStateFlow<PreviewDeletionLanding?>(null)
    internal val previewDeletionLanding = _previewDeletionLanding.asStateFlow()

    private val mediaAccess = MutableStateFlow(LocalMediaAccess())
    internal val localMediaPermissions = mediaAccess.asStateFlow()
    private val _galleryContent = MutableStateFlow(GalleryContent())
    internal val galleryContent = _galleryContent.asStateFlow()
    private val visiblePhotos get() = _galleryContent.value.photos
    internal val favoriteUris = repository.favorites.map { it.toSet() }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    private val sourcePhotos =
        combine(repository.photos, _gallerySource, mediaAccess) { list, source, access ->
            val active = source ?: if (access.any) "local" else "external"
            list.filter { item ->
                item.source == active &&
                    (active != "local" || if (item.isVideo) access.videos else access.photos)
            }
        }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _treeUri = MutableStateFlow(SafManager.persistedUri(app))
    private val albumSource get() = if (usesLocalSource) "local" else _treeUri.value.toString()
    private val savedAlbums = combine(_gallerySource, mediaAccess, _treeUri) { source, access, tree ->
        if (source == "local" || (source == null && access.any)) "local" else tree.toString()
    }.distinctUntilChanged().flatMapLatest(repository::savedAlbums)

    private val originalPhotoLocation = MutableStateFlow(false)
    private val selectedPhotosSynced = MutableStateFlow(false)
    private val citySources = combine(mediaAccess, originalPhotoLocation, selectedPhotosSynced, _treeUri) { access, granted, synced, tree ->
        buildList {
            if (granted && access.photos && (access.allPhotos || synced)) add(PhotoCitySource("local"))
            if (tree != null) add(PhotoCitySource("external", "${tree.toString().trimEnd('/')}/document/"))
        }
    }.distinctUntilChanged()
    private val activeCitySource = combine(_gallerySource, mediaAccess, citySources) { source, access, sources ->
        val active = source ?: if (access.any) "local" else "external"
        sources.firstOrNull { it.source == active }
    }.distinctUntilChanged()
    private val indexingCitySource = MutableStateFlow<PhotoCitySource?>(null)
    private val cityCovers = activeCitySource.flatMapLatest { source ->
        if (source == null) flowOf(emptyList()) else repository.cityCovers(source)
    }
    private val photoCityMap = activeCitySource.flatMapLatest { source ->
        if (source == null) flowOf(emptyMap())
        else repository.photoCities(source).map { rows -> rows.associate { it.uri to it.city } }
    }.flowOn(Dispatchers.Default)
    private val loadingCities = combine(activeCitySource, indexingCitySource) { source, indexing ->
        source != null && source == indexing
    }
    private val _timelineFilter = MutableStateFlow(TimelineFilter())
    internal val timeline = combine(sourcePhotos, photoCityMap, _timelineFilter, loadingCities) { photos, cities, filter, loading ->
        buildGalleryTimeline(photos, cities, filter, loadingCities = loading)
    }.flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.Eagerly, GalleryTimelineState())

    // Publishing built-in cards before Room returns would anchor the grid to “全部”
    // and scroll past the user's albums on first open.
    private val basicAlbums = combine(sourcePhotos, favoriteUris, savedAlbums, ::galleryAlbums)
    internal val albums = combine(basicAlbums, cityCovers, loadingCities) { basic, covers, loading ->
        basic.copy(locations = cityAlbumCards(covers), loadingLocations = loading)
    }
        .flowOn(Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000),
            GalleryAlbums(emptyList(), emptyList()))

    private suspend fun maintainCityIndex() {
        citySources.collectLatest { sources ->
            if (sources.isEmpty()) return@collectLatest
            repository.observePhotoChanges().conflate().collect {
                for (source in sources) {
                    try {
                        repository.indexCities(source) { indexingCitySource.value = source }
                    } catch (cancelled: CancellationException) {
                        throw cancelled
                    } catch (_: Exception) {
                        // A failed pass leaves existing results usable and can retry on a later sync.
                    } finally {
                        indexingCitySource.value = null
                    }
                }
            }
        }
    }

    internal var albumDraft by mutableStateOf<AlbumDraft?>(null)
        private set
    internal var createdAlbum by mutableStateOf<Long?>(null)
        private set

    internal fun beginAlbum() {
        if (albumDraft == null) albumDraft = AlbumDraft(albumSource)
    }

    internal fun cancelAlbum() {
        if (albumDraft?.saving != true) albumDraft = null
    }

    internal fun albumShown() { createdAlbum = null }

    internal fun saveAlbum() {
        val draft = albumDraft ?: return
        if (draft.saving || draft.uris.isEmpty() || draft.name.isBlank()) return
        draft.saving = true
        viewModelScope.launch {
            try {
                val uris = draft.uris.toList()
                val available = withContext(Dispatchers.Default) {
                    sourcePhotos.value.filterNot { it.isVideo }.mapTo(HashSet()) { it.uri }
                }
                if (draft.source != albumSource || !available.containsAll(uris)) {
                    draft.uris.retainAll(available)
                    draft.error = "部分照片已不可用，请重新选择"
                    return@launch
                }
                createdAlbum = repository.createAlbum(draft.source, draft.name.trim(), uris)
                albumDraft = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: android.database.sqlite.SQLiteConstraintException) {
                draft.error = "已有同名相册，请换个名称"
                draft.picking = false
            } catch (_: Exception) {
                draft.error = "创建失败，请重试"
            } finally {
                draft.saving = false
            }
        }
    }

    internal fun selectAlbum(filter: AlbumFilter?) {
        if (_galleryContent.value.album == filter || _deleting.value) return
        closePager()
        cancelSelection()
        _galleryContent.value = GalleryContent(GallerySelection(filter), loadingAlbum = filter != null)
    }

    internal fun setTimelineYear(year: Int?) {
        val base = timeline.value.filter
        _timelineFilter.value = base.copy(year = year)
    }

    internal fun setTimelineCity(city: String?) {
        val base = timeline.value.filter
        val next = if (city != null && base.city == city) null else city
        _timelineFilter.value = base.copy(city = next)
    }

    internal fun resetTimelineFilters() {
        _timelineFilter.value = TimelineFilter()
    }

    internal fun openTimelinePhoto(filter: AlbumFilter.TimelineDay, photos: List<PhotoEntity>, uri: String) {
        if (_deleting.value || photos.none { it.uri == uri }) return
        cancelSelection()
        _galleryContent.value = GalleryContent(GallerySelection(filter), photos = photos, loadingAlbum = false)
        openPhoto(uri)
    }

    internal fun updateFavorite(uri: String, addOnly: Boolean = false) {
        if (_deleting.value) return
        viewModelScope.launch {
            try {
                repository.updateFavorite(uri, addOnly)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                toast.value = "无法更新收藏"
            }
        }
    }

    private suspend fun observeGalleryContent() {
        val selection = galleryContent.map { it.selection }.distinctUntilChanged()
        selection.flatMapLatest { request ->
            val filter = request.album
            val photos = when (filter) {
                is AlbumFilter.City -> activeCitySource.flatMapLatest { source ->
                    if (source == null) flowOf(emptyList()) else repository.cityPhotos(source, filter.title)
                }
                is AlbumFilter.TimelineDay -> combine(sourcePhotos, photoCityMap) { list, cities ->
                    filterTimelineDayPhotos(list, cities, filter.date, filter.cityFilter)
                }
                else -> combine(sourcePhotos, favoriteUris) { list, favorites ->
                    filter?.contents(list, favorites) ?: list
                }
            }
            photos.map { GalleryContent(request, it) }
        }.flowOn(Dispatchers.Default).conflate().collect { content ->
            // Filtering runs off the main thread. A completed result can arrive after navigation.
            if (content.selection === _galleryContent.value.selection) {
                val list = content.photos
                if (_selectedUris.value.isNotEmpty()) {
                    val visible = list.mapTo(HashSet()) { it.uri }
                    _selectedUris.update { it.intersect(visible) }
                }
                val viewed = currentPhotoUri
                if (selectedIndex.value >= 0 && viewed != null && list.none { it.uri == viewed }) {
                    selectedIndex.value = -1; currentPhotoUri = null; onPagerPageChanged(null)
                }
                _galleryContent.value = content
            }
        }
    }

    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning

    private val _scanFound = MutableStateFlow(0)
    val scanFound: StateFlow<Int> = _scanFound
    private var scanJob: Job? = null
    private var scanSource: Pair<Uri?, Boolean>? = null
    private var scanGeneration = 0
    private val _recentlyDeleted = MutableStateFlow(RecentlyDeletedState())
    internal val recentlyDeleted = _recentlyDeleted.asStateFlow()
    private var recentlyDeletedVisible = false
    private var trashScan: Job? = null

    internal fun setRecentlyDeletedVisible(visible: Boolean) {
        if (recentlyDeletedVisible == visible) return
        recentlyDeletedVisible = visible
        if (visible) refreshRecentlyDeleted() else trashScan?.cancel()
    }

    internal fun refreshRecentlyDeleted() = refreshRecentlyDeleted(delayMillis = 0)

    private fun refreshRecentlyDeleted(delayMillis: Long) {
        if (!recentlyDeletedVisible) return
        trashScan?.cancel()
        _recentlyDeleted.update { it.copy(loading = true, failed = false) }
        trashScan = viewModelScope.launch {
            try {
                if (delayMillis > 0) delay(delayMillis)
                deleting.first { !it }
                var items = repository.recentlyDeleted()
                // Confirm a sudden empty result before replacing the last successful list.
                if (items.isEmpty() && _recentlyDeleted.value.items.isNotEmpty()) {
                    delay(250)
                    items = repository.recentlyDeleted()
                }
                _recentlyDeleted.value = RecentlyDeletedState(items = items, loading = false)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                _recentlyDeleted.update { it.copy(loading = false, failed = true) }
            }
        }
    }

    internal fun restorePhotos(items: List<TrashedPhoto>) = changeRecentlyDeleted(items, restore = true)

    internal fun purgePhotos(items: List<TrashedPhoto>) = changeRecentlyDeleted(items, restore = false)

    private fun changeRecentlyDeleted(items: List<TrashedPhoto>, restore: Boolean) {
        if (_deleting.value) return
        val requested = items.mapTo(HashSet()) { it.photo.uri }
        val targets = _recentlyDeleted.value.items.filter { it.photo.uri in requested }
        if (targets.isEmpty()) return
        _deleting.value = true
        refreshRecentlyDeleted()
        viewModelScope.launch {
            val completed = HashSet<String>()
            var restoredFromDirectory = false
            val action = if (restore) "恢复" else "彻底删除"
            try {
                val report = PhotoDeletion(getApplication()).changeTrash(targets, restore, ::authorizeDeletion) { changed, destinations ->
                    completed += changed.map { it.photo.uri }
                    repository.clearSystemTrashTracking(changed, purged = !restore)
                    if (restore) {
                        restoredFromDirectory = restoredFromDirectory || changed.any { it.photo.source != "local" }
                        for (item in changed) {
                            val uri = destinations.getValue(item.photo.uri)
                            if (uri != item.originalUri) {
                                repository.transferPhotoReferences(item.originalUri, uri)
                                withContext(Dispatchers.IO) {
                                    editStore.load(item.originalUri)?.let { editStore.save(uri, it) }
                                }
                            }
                        }
                    } else {
                        clearDeletedPhotoCaches(changed.map { it.photo })
                        withContext(Dispatchers.IO) {
                            changed.filter { it.privateId == null }.forEach { editStore.delete(it.originalUri) }
                        }
                    }
                }
                toast.value = when {
                    report.cancelled && completed.isEmpty() -> "已取消$action"
                    report.cancelled -> "已$action ${completed.size} 项，已取消后续操作"
                    report.failed.isNotEmpty() -> "已$action ${completed.size} 项，${report.failed.size} 项未能处理"
                    else -> "已$action ${completed.size} 项"
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                toast.value = "${action}未完成，请稍后重试"
            } finally {
                _recentlyDeleted.update { state -> state.copy(items = state.items.filterNot { it.photo.uri in completed }) }
                _deleting.value = false
                requestLocalSync()
                if (restoredFromDirectory) requestExternalSync()
            }
        }
    }

    /** 已授权的外接盘目录树（可能暂时未挂载） */
    val treeUri: StateFlow<Uri?> = _treeUri

    private val _directoryError = MutableStateFlow<String?>(null)
    val directoryError = _directoryError.asStateFlow()
    private val usesLocalSource get() = _gallerySource.value?.let { it == "local" } ?: mediaAccess.value.any

    /** 全屏查看的照片下标，-1 表示未打开 */
    val selectedIndex = MutableStateFlow(-1)

    // ---- RAW 完整解码 ----

    private val rawRepository = RawDecodeRepository(galleryApp)

    /** uri → 完整解码 Bitmap（只保留最近几张，防止内存膨胀） */
    private val _decodedMap = MutableStateFlow<Map<String, Bitmap>>(emptyMap())
    val decodedMap: StateFlow<Map<String, Bitmap>> = _decodedMap

    /** Preview and editing share the same in-flight decode. */
    private val decodeJobs = mutableMapOf<String, Job>()

    /** 每张照片的调色参数（与蒙版一同自动保存） */
    private val _toneParams = MutableStateFlow<Map<String, ToneParams>>(emptyMap())
    val toneParams: StateFlow<Map<String, ToneParams>> = _toneParams

    private val _masks = MutableStateFlow<Map<String, List<MaskLayer>>>(emptyMap())
    val masks: StateFlow<Map<String, List<MaskLayer>>> = _masks
    private val _geometry = MutableStateFlow<Map<String, PhotoGeometry>>(emptyMap())
    val geometry: StateFlow<Map<String, PhotoGeometry>> = _geometry
    private val _filters = MutableStateFlow<Map<String, FilterSelection?>>(emptyMap())
    val filters = _filters.asStateFlow()
    private val _frames = MutableStateFlow<Map<String, PhotoFrameSelection?>>(emptyMap())
    val frames = _frames.asStateFlow()
    private val editStore = galleryApp.photoEdits
    private val _editWriteAuthorization = MutableStateFlow<EditWriteAuthorization?>(null)
    val editWriteAuthorization = _editWriteAuthorization.asStateFlow()
    private var editWriteConsent: CompletableDeferred<Boolean>? = null
    private val _editCopyReason = MutableStateFlow<String?>(null)
    val editCopyReason = _editCopyReason.asStateFlow()
    private val loadedEdits = mutableSetOf<String>()
    private val _loadedEditUris = MutableStateFlow<Set<String>>(emptySet())
    val loadedEditUris = _loadedEditUris.asStateFlow()
    private val loadingEdits = mutableMapOf<String, Job>()
    private val pendingSaves = mutableMapOf<String, Job>()
    private val editSaveMutex = Mutex()
    private var editBaseline: Pair<String, PhotoEdits>? = null
    private val _editingUri = MutableStateFlow<String?>(null)
    val editingUri: StateFlow<String?> = _editingUri
    private val _editBusy = MutableStateFlow(false)
    val editBusy: StateFlow<Boolean> = _editBusy

    private val undoEdits = ArrayDeque<PhotoEdits>()
    private val redoEdits = ArrayDeque<PhotoEdits>()
    private val filterStrengths = mutableMapOf<String, Int>()
    // The session keeps recipes even after clearing or undoing the last selected filter/frame.
    private val editorUsedFilter: Boolean get() = filterStrengths.isNotEmpty()
    private var editorUsedFrame = false
    private var continuousEdit = false
    private var recordedGesture = false
    private val _editHistory = MutableStateFlow(false to false)
    val editHistory: StateFlow<Pair<Boolean, Boolean>> = _editHistory

    fun editingGesture(active: Boolean) {
        val wasActive = continuousEdit
        continuousEdit = active
        recordedGesture = false
        if (wasActive && !active) {
            editBaseline?.first?.let { uri ->
                if (editSnapshot(uri).hasColorChanges && toneFull.value?.first != uri) {
                    scheduleFullDisplayRefine(uri, delayMillis = 60L)
                }
            }
        }
    }

    private fun publishEditHistory() {
        _editHistory.value = undoEdits.isNotEmpty() to redoEdits.isNotEmpty()
    }

    private fun clearEditHistory() {
        undoEdits.clear()
        redoEdits.clear()
        filterStrengths.clear()
        editorUsedFrame = false
        editingGesture(false)
        publishEditHistory()
    }

    private fun recordEdit(uri: String) {
        if (editBaseline?.first != uri || (continuousEdit && recordedGesture)) return
        if (undoEdits.size == 50) undoEdits.removeFirst()
        undoEdits.addLast(editSnapshot(uri))
        redoEdits.clear()
        recordedGesture = continuousEdit
        publishEditHistory()
    }

    fun stepEditHistory(redo: Boolean) {
        val uri = editBaseline?.first ?: return
        if (_editBusy.value) return
        val from = if (redo) redoEdits else undoEdits
        val to = if (redo) undoEdits else redoEdits
        val snapshot = from.removeLastOrNull() ?: return
        to.addLast(editSnapshot(uri))
        editingGesture(false)
        _geometry.update { it + (uri to snapshot.geometry) }
        _frames.update { it + (uri to snapshot.frame) }
        replaceColorEdits(uri, snapshot)
        publishEditHistory()
    }

    /** Drafts are rendered in memory; only the editor's Done action writes them to disk. */
    fun beginEditing(uri: String): Job? {
        if (_editBusy.value || editBaseline != null || visiblePhotos.none { it.uri == uri && !it.isVideo }) return null
        _editBusy.value = true
        return viewModelScope.launch {
            try {
                decodePhoto(uri)?.join()
                if (selectedIndex.value < 0 || currentPhotoUri != uri) return@launch
                if (!_decodedMap.value.containsKey(uri)) {
                    toast.value = "无法读取原图，暂时无法编辑"
                    return@launch
                }
                loadEdits(uri)?.join()
                pendingSaves[uri]?.join()
                editSaveMutex.withLock {
                    val index = visiblePhotos.indexOfFirst { it.uri == uri }
                    if (index < 0 || selectedIndex.value < 0 || currentPhotoUri != uri) return@withLock
                    clearEditHistory()
                    val snapshot = editSnapshot(uri)
                    editBaseline = uri to snapshot
                    rememberFilterStrength(snapshot.filter)
                    editorUsedFrame = snapshot.frame.hasFrameEffect
                    selectedIndex.value = index
                    _editingUri.value = uri
                }
            } finally { _editBusy.value = false }
        }
    }

    fun dismissEditCopyChoice() { _editCopyReason.value = null }

    fun confirmEditCopy() {
        if (_editCopyReason.value == null) return
        dismissEditCopyChoice()
        finishEditing(save = true, saveCopy = true)
    }

    fun finishEditing(save: Boolean, saveCopy: Boolean = false): Job? {
        val (uri, baseline) = editBaseline ?: return null
        if (_editBusy.value || _editCopyReason.value != null) return null
        _editBusy.value = true
        return viewModelScope.launch {
            try {
                if (save) {
                    val photo = visiblePhotos.firstOrNull { it.uri == uri } ?: error("找不到原图")
                    if (!commitEditorPhoto(photo, editSnapshot(uri), baseline, saveCopy)) return@launch
                }
                if (!save || saveCopy) {
                    toneMutex.withLock {
                        _toneParams.update { it + (uri to baseline.tone) }
                        _masks.update { it + (uri to baseline.masks) }
                        _geometry.update { it + (uri to baseline.geometry) }
                        _filters.update { it + (uri to baseline.filter) }
                        _frames.update { it + (uri to baseline.frame) }
                        if (toneFull.value?.first == uri) toneFull.value = null
                        if (tonePreview.value?.first == uri) tonePreview.value = null
                        if (baseline.hasColorChanges) {
                            withContext(Dispatchers.Default) { renderTonePreviewLocked(uri) }
                        }
                    }
                }
                visiblePhotos.indexOfFirst { it.uri == uri }.takeIf { it >= 0 }?.let { selectedIndex.value = it }
                editBaseline = null
                clearEditHistory()
                _editingUri.value = null
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                toast.value = "编辑保存失败：${error.message}"
            } finally { _editBusy.value = false }
        }
    }

    fun needsEditorSaveChoice(): Boolean = !editorUsedFilter && !editorUsedFrame &&
        editBaseline?.let { (uri, _) -> editSnapshot(uri).hasVisibleChanges } == true

    private suspend fun commitEditorPhoto(
        photo: PhotoEntity, snapshot: PhotoEdits, baseline: PhotoEdits, saveCopy: Boolean,
    ): Boolean {
        val uri = photo.uri
        editSaveMutex.withLock {
            // Commit the session's non-destructive recipe (filters / photo frames).
            if (!saveCopy && (editorUsedFilter || editorUsedFrame || snapshot.frame.hasFrameEffect)) {
                withContext(Dispatchers.IO) { editStore.save(uri, snapshot) }
                renderToneFullDisplay(photo)
                return true
            }
            if (!snapshot.hasVisibleChanges) {
                withContext(Dispatchers.IO) { editStore.save(uri, snapshot) }
                return true
            }

            if (saveCopy) {
                withContext(Dispatchers.IO + NonCancellable) { rawRepository.saveEditedCopy(photo, snapshot) }
                toast.value = "修图版已另存到系统相册"
                requestLocalSync()
                return true
            }
            val result = rawRepository.overwritePhoto(photo, snapshot, ::authorizeEditWrite)
            if (result is PhotoOverwriteResult.NeedsChoice) {
                _editCopyReason.value = result.reason
                return false
            }
            if (result is PhotoOverwriteResult.CopyRequired) {
                withContext(Dispatchers.IO + NonCancellable) {
                    val copyUri = editStore.publishedCopy(uri)?.takeIf { snapshot == baseline }
                    val published = copyUri != null && runCatching {
                        galleryApp.contentResolver.openFileDescriptor(Uri.parse(copyUri), "r")?.use { true } == true
                    }.getOrDefault(false)
                    if (!published) {
                        val copy = rawRepository.saveEditedCopy(photo, snapshot)
                        editStore.save(uri, snapshot)
                        editStore.markPublishedCopy(uri, copy.toString())
                    }
                }
                renderToneFullDisplay(photo)
                toast.value = result.notice
            } else if (result is PhotoOverwriteResult.Updated) {
                toneMutex.withLock {
                    if (toneHandleUri == uri) destroyToneEngineLocked()
                    if (toneFull.value?.first == uri) toneFull.value = null
                    if (tonePreview.value?.first == uri) tonePreview.value = null
                    _decodedMap.update { it + (uri to result.bitmap) }
                    _toneParams.update { it - uri }
                    _masks.update { it - uri }
                    _geometry.update { it - uri }
                    _filters.update { it - uri }
                    _frames.update { it - uri }
                }
                toast.value = "原图已更新"
            }
        }
        requestLocalSync()
        requestExternalSync()
        return true
    }

    private suspend fun authorizeEditWrite(sender: IntentSender): Boolean = withContext(Dispatchers.Main.immediate) {
        val response = CompletableDeferred<Boolean>()
        editWriteConsent = response
        _editWriteAuthorization.value = EditWriteAuthorization(++consentId, sender)
        try {
            response.await()
        } finally {
            editWriteConsent = null
            _editWriteAuthorization.value = null
        }
    }

    fun markEditWriteLaunched(id: Long) {
        _editWriteAuthorization.update { if (it?.id == id) it.copy(launched = true) else it }
    }

    fun onEditWriteResult(granted: Boolean) { editWriteConsent?.complete(granted) }

    private fun editSnapshot(uri: String) = PhotoEdits(_toneParams.value[uri] ?: ToneParams(),
        _masks.value[uri].orEmpty(), _geometry.value[uri] ?: PhotoGeometry(), _filters.value[uri],
        _frames.value[uri])
    private val editClipboard = PhotoEditClipboard()
    val canPasteEdits = MutableStateFlow(false)

    fun copyEdits(uri: String) {
        viewModelScope.launch {
            loadEdits(uri)?.join()
            editClipboard.copy(editSnapshot(uri))
            canPasteEdits.value = editClipboard.hasValue
            toast.value = "已复制调色参数（含滤镜与蒙版）"
        }
    }

    fun pasteEdits(uri: String) {
        val edits = editClipboard.paste() ?: return
        applyEdits(uri, edits)
        toast.value = "已粘贴调色参数（含滤镜与蒙版）"
    }

    fun resetEdits(uri: String) {
        applyEdits(uri, PhotoEdits())
        toast.value = "已复位全部调色、滤镜及蒙版"
    }

    fun resetEditorEdits() {
        val uri = editBaseline?.first ?: return
        if (_editBusy.value || editSnapshot(uri) == PhotoEdits()) return
        recordEdit(uri)
        _geometry.update { it + (uri to PhotoGeometry()) }
        _frames.update { it + (uri to null) }
        replaceColorEdits(uri, PhotoEdits())
    }

    private fun applyEdits(uri: String, edits: PhotoEdits) {
        if (_editBusy.value) return
        val previous = editSnapshot(uri)
        if (previous.tone == edits.tone && previous.masks == edits.masks &&
            previous.filter == edits.filter && previous.frame == edits.frame) return
        recordEdit(uri)
        if (edits.frame.hasFrameEffect) editorUsedFrame = true
        _frames.update { it + (uri to edits.frame) }
        replaceColorEdits(uri, edits)
        saveEdits(uri)
    }

    private fun replaceColorEdits(uri: String, edits: PhotoEdits) {
        _toneParams.update { it + (uri to edits.tone) }
        _masks.update { it + (uri to edits.masks) }
        _filters.update { it + (uri to edits.filter) }
        if (editBaseline?.first == uri) rememberFilterStrength(edits.filter)
        if (toneFull.value?.first == uri) toneFull.value = null
        if (tonePreview.value?.first == uri) tonePreview.value = null
        if (edits.hasColorChanges) {
            renderTonePreview(uri)
            scheduleFullDisplayRefine(uri)
        } else {
            fullRefineJob?.cancel()
        }
    }

    fun selectFilter(uri: String, id: String?) {
        if (_editBusy.value || editBaseline?.first != uri) return
        if (id != null && FilterCatalog[id] == null) return
        setFilter(uri, id?.let { FilterSelection(it, filterStrengths[it] ?: DefaultFilterStrength) })
    }

    fun setFilterStrength(uri: String, id: String, strength: Int) {
        if (_editBusy.value || editBaseline?.first != uri || _filters.value[uri]?.id != id) return
        setFilter(uri, FilterSelection(id, strength.coerceIn(0, 100)))
    }

    private fun setFilter(uri: String, selection: FilterSelection?) {
        if (_filters.value[uri] == selection) return
        recordEdit(uri)
        rememberFilterStrength(selection)
        _filters.update { it + (uri to selection) }
        if (toneFull.value?.first == uri) toneFull.value = null
        if (!editSnapshot(uri).hasColorChanges) {
            fullRefineJob?.cancel()
            if (tonePreview.value?.first == uri) tonePreview.value = null
        } else {
            renderTonePreview(uri)
            scheduleFullDisplayRefine(uri, delayMillis = 120L)
        }
    }

    private fun rememberFilterStrength(selection: FilterSelection?) {
        if (selection != null && FilterCatalog[selection.id] != null) {
            filterStrengths[selection.id] = selection.strength
        }
    }

    fun setMasks(uri: String, layers: List<MaskLayer>) {
        if (_editBusy.value || _masks.value[uri].orEmpty() == layers) return
        recordEdit(uri)
        _masks.update { it + (uri to layers) }
        if (toneFull.value?.first == uri) toneFull.value = null
        if (!editSnapshot(uri).hasColorChanges) {
            fullRefineJob?.cancel()
            if (tonePreview.value?.first == uri) tonePreview.value = null
        } else {
            renderTonePreview(uri)
            scheduleFullDisplayRefine(uri)
        }
        saveEdits(uri)
    }

    fun setGeometry(uri: String, geometry: PhotoGeometry) {
        if (_editBusy.value || (_geometry.value[uri] ?: PhotoGeometry()) == geometry.normalized()) return
        recordEdit(uri)
        _geometry.update { it + (uri to geometry.normalized()) }
        saveEdits(uri)
    }

    fun setPhotoFrame(uri: String, selection: PhotoFrameSelection?) {
        if (_editBusy.value) return
        val normalized = selection?.takeIf { PhotoFrameCatalog[it.id] != null }?.normalized()
        if (_frames.value[uri] == normalized) return
        recordEdit(uri)
        editorUsedFrame = true
        _frames.update { it + (uri to normalized) }
        saveEdits(uri)
    }

    private fun saveEdits(uri: String, debounceMillis: Long = 250) {
        if (editBaseline?.first == uri) return
        pendingSaves.remove(uri)?.cancel()
        pendingSaves[uri] = viewModelScope.launch {
            delay(debounceMillis)
            loadingEdits[uri]?.join()
            if (editBaseline?.first == uri) return@launch
            withContext(Dispatchers.IO + NonCancellable) {
                editSaveMutex.withLock {
                    val snapshot = editSnapshot(uri)
                    runCatching { editStore.save(uri, snapshot) }
                        .onFailure { toast.value = "编辑保存失败：${it.message}" }
                }
            }
        }
    }

    private fun loadEdits(uri: String): Job? {
        if (!loadedEdits.add(uri)) return loadingEdits[uri]
        return viewModelScope.launch {
            try {
                val saved = withContext(Dispatchers.IO) { editStore.load(uri) }
                if (saved != null) {
                    // 加载期间用户已开始操作时，保留当前编辑。
                    _toneParams.update { if (uri in it) it else it + (uri to saved.tone) }
                    _masks.update { if (uri in it) it else it + (uri to saved.masks) }
                    _geometry.update { if (uri in it) it else it + (uri to saved.geometry) }
                    _filters.update { if (uri in it) it else it + (uri to saved.filter) }
                    _frames.update { if (uri in it) it else it + (uri to saved.frame) }
                    if (editSnapshot(uri).hasColorChanges && (currentPhotoUri == uri || _editingUri.value == uri)) {
                        if (_decodedMap.value.containsKey(uri)) {
                            visiblePhotos.firstOrNull { it.uri == uri }?.let(::ensureToneEngine)
                            scheduleFullDisplayRefine(uri, delayMillis = 0L)
                        } else {
                            renderTonePreview(uri)
                        }
                    }
                }
            } finally {
                _loadedEditUris.update { it + uri }
            }
        }.also { loadingEdits[uri] = it }
    }

    /** 离开编辑页或应用进入后台时立即落盘，取消等待中的防抖。 */
    fun persistEdits() {
        (_toneParams.value.keys + _masks.value.keys + _geometry.value.keys + _filters.value.keys + _frames.value.keys)
            .forEach { saveEdits(it, 0) }
    }

    /** 导出进行中 */
    private val _exporting = MutableStateFlow(false)
    val exporting: StateFlow<Boolean> = _exporting

    /** 一次性提示消息 */
    val toast = MutableStateFlow<String?>(null)

    private var mediaSyncJob: Job? = null
    private var externalSyncJob: Job? = null
    private var mediaObserverRegistered = false
    private val mediaObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            requestLocalSync()
            refreshRecentlyDeleted(delayMillis = 350)
        }
    }
    private val externalObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
        override fun onChange(selfChange: Boolean) {
            requestExternalSync()
        }
    }

    init {
        checkMediaPermission()
        viewModelScope.launch { observeGalleryContent() }
        viewModelScope.launch { maintainCityIndex() }
        registerMediaObserver()
        observeExternal()
        rescan()
    }

    fun onForeground() {
        checkMediaPermission()
        registerMediaObserver()
        if (_deleting.value) return
        refreshRecentlyDeleted()
        requestLocalSync()
        if (!usesLocalSource) requestExternalSync()
    }

    private fun requestLocalSync() {
        if (!mediaAccess.value.any) return
        mediaSyncJob?.cancel()
        mediaSyncJob = viewModelScope.launch {
            delay(350)
            if (_deleting.value) return@launch
            try {
                syncLocal()
                // The same file may also be visible through an authorized directory URI.
                if (_treeUri.value != null) requestExternalSync()
            }
            catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { /* Keep existing rows if the provider is temporarily unavailable. */ }
        }
    }

    private fun registerMediaObserver() {
        if (mediaObserverRegistered) return
        runCatching {
            val resolver = getApplication<GalleryApp>().contentResolver
            resolver.registerContentObserver(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, mediaObserver)
            resolver.registerContentObserver(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, true, mediaObserver)
            mediaObserverRegistered = true
        }
    }

    private fun requestExternalSync() {
        if (_treeUri.value == null || usesLocalSource) return
        externalSyncJob?.cancel()
        externalSyncJob = viewModelScope.launch {
            delay(500)
            scanJob?.join()
            if (!_deleting.value && !usesLocalSource) rescan()
        }
    }

    private fun observeExternal() {
        val resolver = getApplication<GalleryApp>().contentResolver
        resolver.unregisterContentObserver(externalObserver)
        _treeUri.value?.authority?.let { authority ->
            runCatching { resolver.registerContentObserver(Uri.parse("content://$authority"), true, externalObserver) }
        }
    }

    fun enterSelection(uri: String? = null) {
        if (_deleting.value) return
        if (uri != null) _selectedUris.update { it + uri }
        _selecting.value = true
    }
    fun toggleSelection(uri: String) {
        if (!_deleting.value) _selectedUris.update { if (uri in it) it - uri else it + uri }
    }
    fun setSelectedPhotos(uris: Set<String>) {
        if (!_deleting.value) {
            _selecting.value = true
            val visible = visiblePhotos.mapTo(HashSet()) { it.uri }
            _selectedUris.value = uris.filterTo(LinkedHashSet()) { it in visible }
        }
    }
    fun selectAllPhotos() { if (!_deleting.value) _selectedUris.value = visiblePhotos.mapTo(LinkedHashSet()) { it.uri } }
    fun cancelSelection() {
        if (_deleting.value) return
        _selecting.value = false; _selectedUris.value = emptySet()
    }

    fun checkMediaPermission() {
        val access = localMediaAccess(galleryApp)
        if (access != mediaAccess.value) selectedPhotosSynced.value = false
        mediaAccess.value = access
        originalPhotoLocation.value = canReadPhotoLocation(galleryApp)
    }

    private suspend fun syncLocal(onProgress: (Int) -> Unit = {}) {
        repository.syncLocal(onProgress)
        selectedPhotosSynced.value = true
    }

    fun onMediaPermissionResult() {
        checkMediaPermission()
        if (mediaAccess.value.any) {
            selectGallerySource("local")
            registerMediaObserver()
            rescan()
        }
    }

    fun onTreeGranted(uri: Uri) {
        if (_deleting.value) return
        try {
            SafManager.persist(getApplication(), uri)
        } catch (_: SecurityException) {
            toast.value = "无法获得目录授权，请重新选择目录。"
            return
        }
        _treeUri.value = uri
        _directoryError.value = null
        observeExternal()
        selectGallerySource("external")
        rescan()
    }

    fun forgetDirectory() {
        if (_deleting.value) return
        SafManager.clear(getApplication())
        _treeUri.value = null
        _directoryError.value = null
        observeExternal()
        selectGallerySource("local")
    }

    fun rescan() {
        if (_deleting.value) return
        val local = usesLocalSource
        val tree = _treeUri.value.takeUnless { local }
        val includeLocal = local && mediaAccess.value.any
        if (tree == null && !includeLocal) {
            ++scanGeneration
            scanJob?.cancel()
            _scanning.value = false
            return
        }
        val source = tree to includeLocal
        if (_scanning.value && scanSource == source) return
        val previousScan = scanJob
        previousScan?.cancel()
        scanSource = source
        val generation = ++scanGeneration
        _scanning.value = true
        scanJob = viewModelScope.launch {
            _scanFound.value = 0
            try {
                previousScan?.join()
                val onProgress = { found: Int ->
                    if (scanGeneration == generation) _scanFound.value = found
                }
                if (tree == null) syncLocal(onProgress)
                else {
                    repository.syncDirectory(tree, onProgress)
                    if (scanGeneration == generation) _directoryError.value = null
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (error: Exception) {
                if (scanGeneration != generation) return@launch
                if (tree == null) toast.value = "本机图库刷新未完成，已保留现有列表。"
                else {
                    val authorized = withContext(Dispatchers.IO) {
                        galleryApp.contentResolver.persistedUriPermissions.any { it.uri == tree && it.isReadPermission }
                    }
                    if (scanGeneration == generation) _directoryError.value =
                        if (!authorized || error is SecurityException) "目录授权已失效，请重新授权。"
                        else "授权目录暂不可读取，请确认存储设备已连接。"
                }
            } finally {
                if (scanGeneration == generation) _scanning.value = false
            }
        }
    }

    fun openPhoto(uri: String) {
        val index = visiblePhotos.indexOfFirst { it.uri == uri }
        if (index < 0) return
        val photo = visiblePhotos[index]
        currentPhotoUri = uri
        settledPhotoUri = uri
        previewForward = true
        _previewDeletionLanding.value = null
        if (!photo.isVideo) {
            loadEdits(uri)
            decodePhoto(uri)
        }
        selectedIndex.value = index
    }

    fun closePager() {
        persistEdits()
        selectedIndex.value = -1
        currentPhotoUri = null
        settledPhotoUri = null
        _previewDeletionLanding.value = null
    }

    /** All photo sources use the same decoded bitmap and editing pipeline. */
    fun ensureDecoded(photo: PhotoEntity) {
        if (!photo.isVideo) decodePhoto(photo.uri)
    }

    // Read the original through the pager's decoder and CR3 cache. Keep this
    // cancellable and local to the ticket instead of scheduling a pager job
    // for every transient card or replacing the pager's active editing state.
    private val ticketDecode = Mutex()

    internal suspend fun ticketOriginal(photo: PhotoEntity, displayEdge: Int): Bitmap? {
        if (photo.isVideo) return null
        val uri = photo.uri
        val edits = if (uri in _loadedEditUris.value) editSnapshot(uri)
            else withContext(Dispatchers.IO) { editStore.load(uri) }
        return ticketDecode.withLock {
            val original = _decodedMap.value[uri] ?: rawRepository.decode(uri) ?: return@withLock null
            withContext(Dispatchers.Default) {
                // Bound the GPU upload, not the source decode. The repository owns
                // the full bitmap and may reuse it immediately on pinch-out.
                val scale = minOf(1f, displayEdge.toFloat() / maxOf(original.width, original.height))
                val source = if (scale == 1f) original else Bitmap.createScaledBitmap(original,
                    (original.width * scale).toInt().coerceAtLeast(1),
                    (original.height * scale).toInt().coerceAtLeast(1), true)
                ensureActive()
                val rendered = if (edits != null && edits.hasVisibleChanges) {
                    val exif = if (edits.frame.hasFrameEffect) withContext(Dispatchers.IO) {
                        PhotoFrameExif.readForPhoto(galleryApp, uri, takenAt = photo.takenAt,
                            sizeBytes = photo.sizeBytes, lastModified = photo.lastModified)
                    } else null
                    edits.render(source, galleryApp.cubeLuts, galleryApp.photoFrameAssets, exif)
                } else source
                ensureActive()
                rendered.prepareToDraw()
                rendered
            }
        }
    }

    private fun decodePhoto(uri: String): Job? {
        loadEdits(uri)
        if (_decodedMap.value.containsKey(uri)) {
            if (editSnapshot(uri).hasColorChanges && (currentPhotoUri == uri || _editingUri.value == uri) &&
                toneFull.value?.first != uri) {
                visiblePhotos.firstOrNull { it.uri == uri }?.let(::ensureToneEngine)
                scheduleFullDisplayRefine(uri, delayMillis = 0L)
            }
            return null
        }
        return decodeJobs[uri] ?: viewModelScope.launch(start = CoroutineStart.LAZY) {
            try {
                val bitmap = rawRepository.decode(uri)
                if (bitmap != null) {
                    _decodedMap.update { old ->
                        (old + (uri to bitmap)).entries.toList().takeLast(3)
                            .associate { it.key to it.value }
                    }
                    if (editSnapshot(uri).hasColorChanges && (currentPhotoUri == uri || _editingUri.value == uri)) {
                        visiblePhotos.firstOrNull { it.uri == uri }?.let(::ensureToneEngine)
                        scheduleFullDisplayRefine(uri, delayMillis = 0L)
                    }
                }
            } finally {
                decodeJobs.remove(uri)
            }
        }.also { job ->
            decodeJobs[uri] = job
            job.start()
        }
    }

    /** 更新某张照片的调色参数（全尺寸定稿随之失效，待重新渲染）。 */
    fun setTone(uri: String, params: ToneParams) {
        if (_editBusy.value || (_toneParams.value[uri] ?: ToneParams()) == params) return
        recordEdit(uri)
        _toneParams.update { it + (uri to params) }
        if (toneFull.value?.first == uri) toneFull.value = null
        if (!editSnapshot(uri).hasColorChanges) {
            fullRefineJob?.cancel()
            if (tonePreview.value?.first == uri) tonePreview.value = null
        } else {
            renderTonePreview(uri)
            scheduleFullDisplayRefine(uri)
        }
        saveEdits(uri)
    }

    // ---- 调色渲染引擎（native） ----

    private val toneMutex = Mutex()
    private val toneFullMutex = Mutex()
    private var fullRefineJob: Job? = null
    private val previewMasks = MaskRenderCache()
    private val fullMasks = MaskRenderCache()
    private var toneHandle = 0L
    private var toneHandleUri: String? = null
    private var previewWidth = 0
    private var previewHeight = 0
    private data class PreviewBase(val tone: ToneParams, val masks: List<MaskLayer>, val frame: Bitmap)
    private var previewBase: PreviewBase? = null
    private val _filterPreviewSource = MutableStateFlow<Pair<String, Bitmap>?>(null)
    internal val filterPreviewSource = _filterPreviewSource.asStateFlow()

    /** uri → 滑杆实时预览小图 */
    val tonePreview = MutableStateFlow<Pair<String, Bitmap>?>(null)

    /** uri → 面板关闭后的全尺寸定稿图 */
    val toneFull = MutableStateFlow<Pair<String, Bitmap>?>(null)

    // 单个渲染循环：一帧进行中只保留最新请求，避免为触摸事件创建/取消协程。
    private val previewScheduler = TonePreviewScheduler(viewModelScope) { uri ->
        toneMutex.withLock { renderTonePreviewLocked(uri) }
    }

    /** 打开调色面板（或照片已有调色）时调用：为当前照片准备预览会话。 */
    fun ensureToneEngine(photo: PhotoEntity) {
        if (toneHandleUri == photo.uri && toneHandle != 0L) return
        val bitmap = _decodedMap.value[photo.uri] ?: return
        viewModelScope.launch(Dispatchers.Default) {
            toneMutex.withLock {
                if (toneHandleUri == photo.uri && toneHandle != 0L) return@withLock
                destroyToneEngineLocked()
                val handle = RawDecoder.createToneSession(bitmap, 1024)
                if (handle != 0L) {
                    toneHandle = handle
                    toneHandleUri = photo.uri
                    val dims = RawDecoder.tonePreviewSize(handle)
                    if (dims.size == 2 && dims[0] > 0 && dims[1] > 0) {
                        previewWidth = dims[0]
                        previewHeight = dims[1]
                        renderTonePreviewLocked(photo.uri)
                        if (editSnapshot(photo.uri).hasColorChanges && toneFull.value?.first != photo.uri) {
                            scheduleFullDisplayRefine(photo.uri, delayMillis = 100L)
                        }
                    }
                }
            }
        }
    }

    /** 滑杆拖动：重渲预览小图。 */
    fun renderTonePreview(uri: String) {
        previewScheduler.request(uri)
    }

    private fun renderTonePreviewLocked(uri: String) {
        val handle = toneHandle
        if (handle == 0L || previewWidth <= 0 || previewHeight <= 0 || toneHandleUri != uri) return
        val edits = editSnapshot(uri)
        val base = previewBase?.takeIf { it.tone == edits.tone && it.masks == edits.masks }?.frame ?: run {
            val data = edits.tone.toRenderData()
            val frame = Bitmap.createBitmap(previewWidth, previewHeight, Bitmap.Config.ARGB_8888)
            if (!RawDecoder.renderTonePreview(handle, data.matrix, data.lut, data.hsl, data.effects, frame) ||
                !previewMasks.apply(frame, edits.masks, handle)) {
                frame.recycle()
                return
            }
            // Thumbnails and strength changes both reuse the global and masked adjustments.
            previewBase = PreviewBase(edits.tone, edits.masks, frame)
            _filterPreviewSource.value = uri to frame
            frame
        }
        if (!edits.hasColorChanges) {
            // Never publish the 1024px preview buffer when color/filter edits are neutral;
            // editor and viewer must fall back directly to full-resolution decoded bitmap.
            if (tonePreview.value?.first == uri) tonePreview.value = null
            return
        }
        val filter = edits.filter
        if (!filter.hasEffect) {
            tonePreview.value = uri to base
            return
        }
        val frame = base.copy(Bitmap.Config.ARGB_8888, true) ?: return
        if (galleryApp.cubeLuts.apply(frame, filter)) tonePreview.value = uri to frame
        else frame.recycle()
    }

    /** 滑杆/滤镜操作停顿后自动在后台补渲全尺寸高清图，确保编辑页与预览页放大细节清晰。 */
    private fun scheduleFullDisplayRefine(uri: String, delayMillis: Long = 180L) {
        fullRefineJob?.cancel()
        if (continuousEdit) return
        if (!editSnapshot(uri).hasColorChanges) {
            if (toneFull.value?.first == uri) toneFull.value = null
            return
        }
        fullRefineJob = viewModelScope.launch {
            delay(delayMillis)
            if (continuousEdit) return@launch
            if (editBaseline?.first != uri && currentPhotoUri != uri && toneHandleUri != uri) return@launch
            renderToneFullDisplayByUri(uri, saveOnDisk = editBaseline?.first != uri)
        }
    }

    /** 调色面板关闭：全尺寸定稿渲染（大图恢复全画质）。 */
    fun renderToneFullDisplay(photo: PhotoEntity) {
        fullRefineJob?.cancel()
        renderToneFullDisplayByUri(photo.uri, saveOnDisk = true)
    }

    private fun renderToneFullDisplayByUri(uri: String, saveOnDisk: Boolean) {
        if (saveOnDisk) saveEdits(uri, 0)
        val edits = editSnapshot(uri)
        if (!edits.hasColorChanges) {
            if (toneFull.value?.first == uri) toneFull.value = null
            return
        }
        val src = _decodedMap.value[uri] ?: return
        val onlyFilter = edits.tone.isNeutral && edits.masks.none { it.enabled && !it.tone.isNeutral }
        viewModelScope.launch(Dispatchers.Default) {
            // 全尺寸渲染只读 src，不占用预览会话锁，避免重新打开面板时被阻塞。
            toneFullMutex.withLock {
                // 独立串行，避免多次完成操作同时分配多张全尺寸图片。
                val stillActive = toneHandleUri == uri || _editingUri.value == uri || currentPhotoUri == uri
                if (editSnapshot(uri) != edits || !stillActive || toneFull.value?.first == uri) return@withLock
                val dst = if (onlyFilter) {
                    src.copy(Bitmap.Config.ARGB_8888, true) ?: return@withLock
                } else {
                    Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
                }
                var published = false
                try {
                    val rendered = withContext(Dispatchers.IO) {
                        val threadId = Process.myTid()
                        val previousPriority = Process.getThreadPriority(threadId)
                        try {
                            // 全尺寸补帧让出 CPU；拨盘实时预览保持正常优先级。
                            Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                            if (onlyFilter) {
                                galleryApp.cubeLuts.apply(dst, edits.filter)
                            } else {
                                val data = edits.tone.toRenderData()
                                RawDecoder.renderToneFull(src, data.matrix, data.lut, data.hsl, data.effects, dst) &&
                                    fullMasks.apply(dst, edits.masks) && galleryApp.cubeLuts.apply(dst, edits.filter)
                            }
                        } finally {
                            Process.setThreadPriority(previousPriority)
                        }
                    }
                    if (rendered) {
                        withContext(Dispatchers.Main.immediate) {
                            val activeNow = toneHandleUri == uri || _editingUri.value == uri || currentPhotoUri == uri
                            if (editSnapshot(uri) == edits && activeNow) {
                                toneFull.value = uri to dst
                                published = true
                            }
                        }
                    }
                } finally {
                    if (!published) dst.recycle()
                }
            }
        }
    }

    /** 翻页：释放上一张的调色会话。 */
    fun onPagerPageChanged(uri: String?) {
        if (uri != null && selectedIndex.value < 0) return
        if (uri != null && _deleting.value && currentPhotoUri != uri) return
        updatePreviewPhoto(uri)
    }

    fun onPagerPageSettled(uri: String) {
        if (_deleting.value || selectedIndex.value < 0 || settledPhotoUri == uri) return
        val items = visiblePhotos
        val previous = items.indexOfFirst { it.uri == settledPhotoUri }
        val position = items.indexOfFirst { it.uri == uri }
        if (position < 0) return
        if (previous >= 0) previewForward = position > previous
        settledPhotoUri = uri
    }

    private fun updatePreviewPhoto(uri: String?) {
        currentPhotoUri = uri
        if (toneHandleUri != null && toneHandleUri != uri) {
            viewModelScope.launch(Dispatchers.Default) {
                toneMutex.withLock {
                    if (toneHandleUri != uri) {
                        destroyToneEngineLocked()
                        tonePreview.value = null
                        toneFull.value = null
                    }
                }
            }
        }
    }

    private fun destroyToneEngineLocked() {
        if (toneHandle != 0L) RawDecoder.destroyToneSession(toneHandle)
        toneHandle = 0L
        toneHandleUri = null
        previewWidth = 0
        previewHeight = 0
        previewBase = null
        _filterPreviewSource.value = null
        previewMasks.clear()
    }

    /** 导出当前照片 JPEG 到系统相册（应用当前调色参数）。 */
    fun exportEmbeddedJpeg(photo: PhotoEntity) {
        if (_exporting.value) return
        viewModelScope.launch {
            _exporting.value = true
            try {
                val reason = rawRepository.exportEmbeddedJpeg(photo.uri, photo.displayName)
                toast.value = reason?.let { "导出失败：$it" } ?: "内嵌 JPEG 已导出到相册（未应用调色）"
            } finally { _exporting.value = false }
        }
    }

    internal fun createCollageExporter(): CollageExporter =
        CollageExporter(galleryApp, rawRepository, galleryApp.collageFrames)

    internal suspend fun loadPhotoEditsForCollage(uri: String): PhotoEdits {
        loadEdits(uri)?.join()
        return editSnapshot(uri)
    }

    fun export(photo: PhotoEntity) {
        if (_exporting.value) return
        viewModelScope.launch {
            _exporting.value = true
            try {
                loadEdits(photo.uri)?.join()
                saveEdits(photo.uri, 0)
                pendingSaves[photo.uri]?.join()
                val reason = rawRepository.exportJpeg(photo.uri, photo.displayName, editSnapshot(photo.uri))
                toast.value = reason?.let { "导出失败：$it" } ?: "已导出到系统相册（Pictures/CR3相册）"
            } finally {
                _exporting.value = false
            }
        }
    }

    suspend fun prepareSharedPhoto(photo: PhotoEntity): Uri? {
        if (_exporting.value || _deleting.value) return null
        if (photo.isVideo) return Uri.parse(photo.uri)
        _exporting.value = true
        try {
            loadEdits(photo.uri)?.join()
            return rawRepository.prepareSharedJpeg(photo.uri, photo.displayName, editSnapshot(photo.uri))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            toast.value = "分享失败：${e.message ?: "无法生成 JPEG"}"
            return null
        } finally {
            _exporting.value = false
        }
    }

    internal fun addFavorites(uris: List<String>) {
        viewModelScope.launch {
            try {
                repository.addFavorites(uris)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                toast.value = "无法更新收藏"
            }
        }
    }

    /** Called after confirmation or an intentional swipe in the preview's quick-delete mode. */
    fun deletePhotos(
        requested: List<PhotoEntity>,
        onRejected: (() -> Unit)? = null,
        onQuickRemoval: (suspend (String?, Boolean) -> Unit)? = null,
    ) {
        if (_deleting.value || requested.isEmpty()) {
            onRejected?.invoke()
            return
        }
        val targets = requested.distinctBy { it.uri }
        val viewed = currentPhotoUri?.takeIf { uri -> targets.any { it.uri == uri } }
        val previewOrder = if (viewed != null) visiblePhotos.map { it.uri } else emptyList()
        val forward = previewForward
        _deleting.value = true
        refreshRecentlyDeleted()
        viewModelScope.launch {
            var removed = false
            var requestedSystemConsent = false
            try {
                scanJob?.cancelAndJoin()
                mediaSyncJob?.cancelAndJoin()
                externalSyncJob?.cancelAndJoin()
                _scanning.value = false
                val report = PhotoDeletion(getApplication()).delete(targets, { sender ->
                    requestedSystemConsent = true
                    authorizeDeletion(sender)
                }) { deleted ->
                    var closePreview = false
                    // Select the replacement before Room publishes the removal, so the viewer
                    // never briefly lands on the other side or closes on a missing current URI.
                    if (viewed != null && viewed in deleted && currentPhotoUri == viewed) {
                        val target = nextPreviewAfterDeletion(previewOrder, viewed, deleted, forward)
                        if (onQuickRemoval != null) {
                            try {
                                withTimeoutOrNull(1_250) { onQuickRemoval(target, requestedSystemConsent) }
                            } catch (_: CancellationException) {
                                currentCoroutineContext().ensureActive()
                            } catch (_: Exception) {
                                // A preview failure must not interrupt indexing a confirmed removal.
                            }
                        }
                        updatePreviewPhoto(target)
                        settledPhotoUri = target
                        _previewDeletionLanding.value = target?.takeIf { onQuickRemoval == null }?.let {
                            PreviewDeletionLanding(viewed, it, previewOrder.indexOf(it) > previewOrder.indexOf(viewed))
                        }
                        if (target == null) closePreview = true
                        else selectedIndex.value = previewOrder.asSequence()
                            .takeWhile { it != target }.count { it !in deleted }
                    }
                    val systemTrash = targets.filter { it.uri in deleted && it.usesSystemTrash() }.mapTo(HashSet()) { it.uri }
                    repository.remove(deleted, systemTrash)
                    removed = true
                    if (closePreview) selectedIndex.value = -1
                    _selectedUris.update { it - deleted }
                    clearDeletedPhotoCaches(targets.filter { it.uri in deleted })
                }
                if (_selectedUris.value.isEmpty()) _selecting.value = false
                val unit = if (targets.any { it.isVideo }) "项" else "张"
                toast.value = when {
                    report.cancelled && report.deleted.isEmpty() -> "已取消删除"
                    report.cancelled -> "已删除 ${report.deleted.size} $unit，已取消后续删除"
                    report.failed.isNotEmpty() -> "已删除 ${report.deleted.size} $unit，${report.failed.size} ${unit}未能删除，请检查删除授权或目录写入权限"
                    else -> "已删除 ${report.deleted.size} $unit"
                }
            } catch (cancelled: CancellationException) { throw cancelled }
            catch (_: Exception) { toast.value = "删除未完成，请刷新列表后重试" }
            finally {
                _deleteAuthorization.value = null; deleteConsent = null
                _deleting.value = false
                if (!removed) onRejected?.invoke()
                requestLocalSync()
            }
        }
    }

    private suspend fun clearDeletedPhotoCaches(photos: List<PhotoEntity>) {
        for (photo in photos) {
            decodeJobs[photo.uri]?.cancelAndJoin()
            pendingSaves.remove(photo.uri)?.cancelAndJoin()
            loadingEdits.remove(photo.uri)?.cancelAndJoin()
            loadedEdits.remove(photo.uri)
        }
        withContext(Dispatchers.IO) {
            for (photo in photos) {
                val revision = editStore.thumbnailRevisions.value[photo.uri] ?: 0
                runCatching {
                    PreviewCache.fileFor(photo.uri).delete()
                    PreviewCache.fileFor(com.dcimgallery.raw.core.coil.Cr3Image(Uri.parse(photo.uri),
                        photo.sizeBytes, photo.lastModified).cacheKey).delete()
                    DecodedCache.fileFor(photo.uri).delete()
                }
                runCatching { GalleryThumbnail.removeFrom(galleryApp.galleryThumbnails, photo, revision) }
            }
        }
        val deleted = photos.mapTo(HashSet()) { it.uri }
        _decodedMap.update { it - deleted }
        _toneParams.update { it - deleted }
        _masks.update { it - deleted }
        _geometry.update { it - deleted }
        if (tonePreview.value?.first in deleted) tonePreview.value = null
        if (toneFull.value?.first in deleted) toneFull.value = null
    }

    private suspend fun authorizeDeletion(sender: IntentSender): Boolean {
        val response = CompletableDeferred<Boolean>()
        deleteConsent = response
        _deleteAuthorization.value = DeleteAuthorization(++consentId, sender)
        return try { response.await() } finally {
            if (deleteConsent === response) { deleteConsent = null; _deleteAuthorization.value = null }
        }
    }

    fun markDeleteAuthorizationLaunched(id: Long) {
        _deleteAuthorization.update { if (it?.id == id) it.copy(launched = true) else it }
    }
    fun onDeleteAuthorizationResult(granted: Boolean) { deleteConsent?.complete(granted) }

    override fun onCleared() {
        val resolver = getApplication<GalleryApp>().contentResolver
        resolver.unregisterContentObserver(mediaObserver)
        resolver.unregisterContentObserver(externalObserver)
        deleteConsent?.cancel()
        editWriteConsent?.cancel()
        super.onCleared()
    }

    fun toastShown() {
        toast.value = null
    }
}
