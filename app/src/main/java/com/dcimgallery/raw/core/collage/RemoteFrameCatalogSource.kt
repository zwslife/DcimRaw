package com.dcimgallery.raw.core.collage

import java.io.File

data class RemoteFramePackEntry(
    val packId: String,
    val packName: String,
    val description: String,
    val category: FrameCategory,
    val packVersion: Int,
    val downloadUrl: String,
    val sha256: String,
    val sizeBytes: Long,
    val previewThumbnailUrl: String? = null,
)

data class RemoteFrameCatalog(
    val catalogVersion: Int,
    val packs: List<RemoteFramePackEntry>,
)

sealed interface RemoteCatalogState {
    data class Placeholder(val message: String) : RemoteCatalogState
    data object Loading : RemoteCatalogState
    data class Ready(val catalog: RemoteFrameCatalog) : RemoteCatalogState
    data class Error(val message: String) : RemoteCatalogState
}

/**
 * Pluggable transport abstraction for fetching and downloading server-hosted frame packs.
 * Remote network pulling is currently stubbed via [PlaceholderRemoteFrameCatalogSource];
 * swap in an HTTP implementation pointing to your catalog endpoint without changing UI or installer code.
 */
interface RemoteFrameCatalogSource {
    val isConfigured: Boolean

    suspend fun fetchCatalog(): Result<RemoteFrameCatalog>

    suspend fun downloadPack(
        entry: RemoteFramePackEntry,
        targetFile: File,
        onProgress: (Float) -> Unit = {},
    ): Result<File>
}

class PlaceholderRemoteFrameCatalogSource : RemoteFrameCatalogSource {
    override val isConfigured: Boolean = false

    override suspend fun fetchCatalog(): Result<RemoteFrameCatalog> =
        Result.failure(UnsupportedOperationException("在线相框库服务暂未接入，敬请期待；当前可直接导入本地 .zip 相框包"))

    override suspend fun downloadPack(
        entry: RemoteFramePackEntry,
        targetFile: File,
        onProgress: (Float) -> Unit,
    ): Result<File> =
        Result.failure(UnsupportedOperationException("在线相框下载功能暂未接入"))
}
