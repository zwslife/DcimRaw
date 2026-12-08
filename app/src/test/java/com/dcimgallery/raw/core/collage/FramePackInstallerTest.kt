package com.dcimgallery.raw.core.collage

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class FramePackInstallerTest {

    private fun buildZip(entries: Map<String, ByteArray>): ByteArray {
        val baos = ByteArrayOutputStream()
        ZipOutputStream(baos).use { zos ->
            entries.forEach { (name, bytes) ->
                zos.putNextEntry(ZipEntry(name))
                zos.write(bytes)
                zos.closeEntry()
            }
        }
        return baos.toByteArray()
    }

    private fun sampleManifest(packId: String = "custom-cny", includeSticker: Boolean = true): String = """
        {
          "schemaVersion": 1,
          "packId": "$packId",
          "packName": "新春定制包",
          "packVersion": 1,
          "minEngineVersion": 1,
          "frames": [
            {
              "id": "red-gold",
              "name": "定制红金",
              "category": "festival",
              "background": { "type": "solid", "color": "#9B131A" },
              "ornaments": ${if (includeSticker) """[{ "type": "sticker", "anchor": "top_left", "assetPath": "ornaments/lantern.png" }]""" else "[]"}
            }
          ]
        }
    """.trimIndent()

    @Test
    fun installsValidExternalZipAndUninstallsCleanly() {
        val dir = Files.createTempDirectory("frame-packs-test").toFile()
        try {
            val installer = FramePackInstaller(dir)
            val zip = buildZip(
                mapOf(
                    "wrapper/manifest.json" to sampleManifest().toByteArray(Charsets.UTF_8),
                    "wrapper/ornaments/lantern.png" to byteArrayOf(1, 2, 3, 4),
                ),
            )
            val result = installer.installZip(ByteArrayInputStream(zip))
            assertTrue("Expected install success: ${result.exceptionOrNull()}", result.isSuccess)
            val installed = result.getOrThrow()
            assertEquals("custom-cny", installed.packId)
            assertEquals(1, installed.frames.size)
            assertTrue(File(dir, "custom-cny/manifest.json").isFile)
            assertTrue(File(dir, "custom-cny/ornaments/lantern.png").isFile)

            assertFalse(installer.uninstall("builtin-default"))
            assertTrue(installer.uninstall("custom-cny"))
            assertFalse(File(dir, "custom-cny").exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun rejectsZipSlipPathTraversal() {
        val dir = Files.createTempDirectory("frame-packs-zipslip").toFile()
        try {
            val installer = FramePackInstaller(dir)
            val maliciousZip = buildZip(
                mapOf(
                    "../evil.txt" to "pwn".toByteArray(),
                    "manifest.json" to sampleManifest(includeSticker = false).toByteArray(),
                ),
            )
            val result = installer.installZip(ByteArrayInputStream(maliciousZip))
            assertTrue(result.isFailure)
            assertFalse(File(dir.parentFile, "evil.txt").exists())
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun rejectsMissingReferencedAssetAndBuiltinOverwrite() {
        val dir = Files.createTempDirectory("frame-packs-invalid").toFile()
        try {
            val installer = FramePackInstaller(dir)
            val missingAssetZip = buildZip(
                mapOf("manifest.json" to sampleManifest(includeSticker = true).toByteArray()),
            )
            assertTrue(installer.installZip(ByteArrayInputStream(missingAssetZip)).isFailure)

            val overwriteBuiltin = buildZip(
                mapOf("manifest.json" to sampleManifest(packId = "builtin-default", includeSticker = false).toByteArray()),
            )
            assertTrue(installer.installZip(ByteArrayInputStream(overwriteBuiltin)).isFailure)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun rejectsPackExceedingSizeLimit() {
        val dir = Files.createTempDirectory("frame-packs-limit").toFile()
        try {
            val installer = FramePackInstaller(dir, maxExtractedBytes = 1024L)
            val bigZip = buildZip(
                mapOf(
                    "manifest.json" to sampleManifest(includeSticker = false).toByteArray(),
                    "textures/big.bin" to ByteArray(4096) { 7 },
                ),
            )
            assertTrue(installer.installZip(ByteArrayInputStream(bigZip)).isFailure)
        } finally {
            dir.deleteRecursively()
        }
    }
}
