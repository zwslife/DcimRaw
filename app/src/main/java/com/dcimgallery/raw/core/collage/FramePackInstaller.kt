package com.dcimgallery.raw.core.collage

import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.UUID
import java.util.zip.ZipInputStream

/**
 * Installs and uninstalls external or server-downloaded `.zip` frame packs safely into a local directory.
 * Enforces Zip-Slip path sanitization, uncompressed byte/entry limits, manifest schema validation,
 * and atomic swap into `<packsDir>/<packId>/`.
 */
class FramePackInstaller(
    private val packsDir: File,
    private val maxExtractedBytes: Long = 30L * 1024L * 1024L,
    private val maxEntryCount: Int = 120,
) {

    fun installZip(
        input: InputStream,
        source: FramePackSource = FramePackSource.EXTERNAL_LOCAL,
        expectedSha256: String? = null,
    ): Result<InstalledFramePack> = runCatching {
        if (!packsDir.exists()) check(packsDir.mkdirs()) { "无法创建相框包缓存目录" }
        val staging = File(packsDir, ".staging-${UUID.randomUUID()}")
        check(staging.mkdirs()) { "无法创建临时解压目录" }

        try {
            val digest = expectedSha256?.let { MessageDigest.getInstance("SHA-256") }
            val metered = if (digest != null) DigestInputStreamWrapper(input, digest) else input
            extractSafely(metered, staging)
            if (digest != null) {
                val actualHex = digest.digest().joinToString("") { "%02x".format(it) }
                require(actualHex.equals(expectedSha256!!.trim(), ignoreCase = true)) {
                    "相框包 SHA-256 校验失败"
                }
            }

            // Support zip either with manifest.json at root or wrapped in a single top-level folder.
            val packContentRoot = locateManifestRoot(staging)
                ?: throw IllegalArgumentException("相框包缺少 manifest.json")
            val manifestFile = File(packContentRoot, "manifest.json")
            val parsed = CollageFrameManifestParser.parse(
                jsonText = manifestFile.readText(Charsets.UTF_8),
                source = source,
                rootPath = "",
            )
            require(parsed.packId != "builtin-default") { "不能覆盖内置相框包标识" }

            // Verify every referenced asset exists within the pack root without escaping it.
            val canonicalRoot = packContentRoot.canonicalFile
            for (frame in parsed.frames) {
                for (asset in frame.referencedAssets()) {
                    val target = File(canonicalRoot, asset).canonicalFile
                    require(target.path.startsWith(canonicalRoot.path + File.separator)) {
                        "相框资源路径非法：$asset"
                    }
                    require(target.isFile) { "相框包缺少资源文件：$asset" }
                }
            }

            val finalDir = File(packsDir, parsed.packId)
            val backupDir = File(packsDir, ".backup-${parsed.packId}-${UUID.randomUUID()}")
            val hadExisting = finalDir.exists()
            if (hadExisting) {
                check(finalDir.renameTo(backupDir)) { "无法替换已安装的旧版本相框包" }
            }
            val moved = packContentRoot.renameTo(finalDir)
            if (!moved) {
                if (hadExisting && backupDir.exists()) backupDir.renameTo(finalDir)
                error("无法落盘相框包目录")
            }
            if (backupDir.exists()) backupDir.deleteRecursively()

            parsed.copy(rootPath = finalDir.absolutePath)
        } finally {
            if (staging.exists()) staging.deleteRecursively()
        }
    }

    fun uninstall(packId: String): Boolean {
        if (packId.isBlank() || packId == "builtin-default") return false
        val target = File(packsDir, packId)
        return target.exists() && target.deleteRecursively()
    }

    private fun extractSafely(input: InputStream, destDir: File) {
        val canonicalDest = destDir.canonicalFile
        var entryCount = 0
        var totalBytes = 0L
        val buffer = ByteArray(16 * 1024)

        ZipInputStream(input).use { zis ->
            while (true) {
                val entry = zis.nextEntry ?: break
                entryCount++
                require(entryCount <= maxEntryCount) { "相框包文件数量超出上限（最多 $maxEntryCount 个）" }

                val rawName = entry.name.replace('\\', '/')
                require(!rawName.startsWith("/") && !rawName.contains("..")) {
                    "相框包包含不安全路径：$rawName"
                }
                val outFile = File(canonicalDest, rawName).canonicalFile
                require(
                    outFile.path == canonicalDest.path ||
                        outFile.path.startsWith(canonicalDest.path + File.separator),
                ) {
                    "相框包包含非法越界路径：$rawName"
                }

                if (entry.isDirectory) {
                    outFile.mkdirs()
                } else {
                    outFile.parentFile?.mkdirs()
                    outFile.outputStream().buffered().use { out ->
                        while (true) {
                            val read = zis.read(buffer)
                            if (read <= 0) break
                            totalBytes += read
                            require(totalBytes <= maxExtractedBytes) {
                                "相框包解压体积超过上限（最大 ${maxExtractedBytes / (1024 * 1024)}MB）"
                            }
                            out.write(buffer, 0, read)
                        }
                    }
                }
                zis.closeEntry()
            }
        }
        require(entryCount > 0) { "相框压缩包为空" }
    }

    private fun locateManifestRoot(staging: File): File? {
        if (File(staging, "manifest.json").isFile) return staging
        val children = staging.listFiles()?.filterNot { it.name.startsWith("__MACOSX") || it.name.startsWith(".") }.orEmpty()
        if (children.size == 1 && children[0].isDirectory && File(children[0], "manifest.json").isFile) {
            return children[0]
        }
        return null
    }

    private class DigestInputStreamWrapper(
        private val delegate: InputStream,
        private val digest: MessageDigest,
    ) : InputStream() {
        override fun read(): Int {
            val b = delegate.read()
            if (b >= 0) digest.update(b.toByte())
            return b
        }

        override fun read(b: ByteArray, off: Int, len: Int): Int {
            val count = delegate.read(b, off, len)
            if (count > 0) digest.update(b, off, count)
            return count
        }
    }
}
