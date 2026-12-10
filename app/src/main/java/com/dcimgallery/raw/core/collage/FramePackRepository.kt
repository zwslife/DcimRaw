package com.dcimgallery.raw.core.collage

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.LruCache
import java.io.File
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext

/**
 * Unified repository combining built-in asset frames and dynamically installed local/remote packs.
 * Provides live reactive updates when external `.zip` packs are imported or uninstalled.
 */
class FramePackRepository(
    private val context: Context,
    val remoteCatalogSource: RemoteFrameCatalogSource = PlaceholderRemoteFrameCatalogSource(),
) {
    private val externalRoot: File = File(context.filesDir, "collage/frames")
    private val installer = FramePackInstaller(externalRoot)

    private val _packs = MutableStateFlow<List<InstalledFramePack>>(emptyList())
    val packs: StateFlow<List<InstalledFramePack>> = _packs.asStateFlow()

    private val _remoteState = MutableStateFlow<RemoteCatalogState>(
        RemoteCatalogState.Placeholder("在线相框库即将上线，后续接入服务端地址后可一键下载更多节日、杂志与联名相框包"),
    )
    val remoteState: StateFlow<RemoteCatalogState> = _remoteState.asStateFlow()

    private val assetBitmapCache = object : LruCache<String, Bitmap>(24) {
        override fun sizeOf(key: String, value: Bitmap): Int = 1
    }

    suspend fun reload() {
        val loaded = withContext(Dispatchers.IO) {
            buildList {
                loadBuiltinPack()?.let(::add)
                addAll(loadExternalPacks())
            }
        }
        _packs.value = loaded
    }

    suspend fun importLocalZip(uri: Uri): Result<InstalledFramePack> = withContext(Dispatchers.IO) {
        val stream = runCatching { context.contentResolver.openInputStream(uri) }.getOrNull()
            ?: return@withContext Result.failure(IllegalStateException("无法读取所选相框包文件"))
        val result = stream.use { installer.installZip(it, FramePackSource.EXTERNAL_LOCAL) }
        if (result.isSuccess) {
            evictCacheForPack(result.getOrThrow().packId)
            val refreshed = buildList {
                loadBuiltinPack()?.let(::add)
                addAll(loadExternalPacks())
            }
            _packs.value = refreshed
        }
        result
    }

    suspend fun uninstallExternalPack(packId: String): Boolean = withContext(Dispatchers.IO) {
        val removed = installer.uninstall(packId)
        if (removed) {
            evictCacheForPack(packId)
            val refreshed = buildList {
                loadBuiltinPack()?.let(::add)
                addAll(loadExternalPacks())
            }
            _packs.value = refreshed
        }
        removed
    }

    suspend fun refreshRemoteCatalog() {
        if (!remoteCatalogSource.isConfigured) {
            _remoteState.value = RemoteCatalogState.Placeholder(
                "在线相框库暂为占位模式（尚未配置服务端地址），当前可通过下方按钮导入本地 .zip 相框包",
            )
            return
        }
        _remoteState.value = RemoteCatalogState.Loading
        val result = withContext(Dispatchers.IO) { remoteCatalogSource.fetchCatalog() }
        _remoteState.value = result.fold(
            onSuccess = { RemoteCatalogState.Ready(it) },
            onFailure = { RemoteCatalogState.Error(it.message ?: "无法获取在线相框目录") },
        )
    }

    /** Resolves an asset bitmap declared in a pack's manifest (from assets or local filesDir). */
    fun loadAssetBitmap(packId: String, relativePath: String?): Bitmap? {
        if (relativePath.isNullOrBlank()) return null
        val key = "$packId/$relativePath"
        assetBitmapCache.get(key)?.takeIf { !it.isRecycled }?.let { return it }

        val pack = _packs.value.firstOrNull { it.packId == packId } ?: return null
        val decoded = runCatching {
            when (pack.source) {
                FramePackSource.BUILTIN -> {
                    context.assets.open("${pack.rootPath}/$relativePath").use { input ->
                        BitmapFactory.decodeStream(input)
                    }
                }
                FramePackSource.EXTERNAL_LOCAL, FramePackSource.REMOTE_CACHE -> {
                    val file = File(pack.rootPath, relativePath)
                    if (file.isFile) BitmapFactory.decodeFile(file.absolutePath) else null
                }
            }
        }.getOrNull()
        if (decoded != null) assetBitmapCache.put(key, decoded)
        return decoded
    }

    private fun evictCacheForPack(packId: String) {
        val prefix = "$packId/"
        assetBitmapCache.snapshot().keys.filter { it.startsWith(prefix) }.forEach {
            assetBitmapCache.remove(it)
        }
    }

    private fun loadBuiltinPack(): InstalledFramePack? = runCatching {
        val root = "collage/frames/builtin"
        val json = context.assets.open("$root/manifest.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        CollageFrameManifestParser.parse(json, FramePackSource.BUILTIN, root)
    }.getOrNull()

    private fun loadExternalPacks(): List<InstalledFramePack> {
        if (!externalRoot.isDirectory) return emptyList()
        return externalRoot.listFiles()
            ?.filter { it.isDirectory && !it.name.startsWith(".") }
            ?.sortedBy { it.name }
            ?.mapNotNull { dir ->
                val manifest = File(dir, "manifest.json")
                if (!manifest.isFile) return@mapNotNull null
                runCatching {
                    CollageFrameManifestParser.parse(
                        manifest.readText(Charsets.UTF_8),
                        FramePackSource.EXTERNAL_LOCAL,
                        dir.absolutePath,
                    )
                }.getOrNull()
            }
            .orEmpty()
    }
}
