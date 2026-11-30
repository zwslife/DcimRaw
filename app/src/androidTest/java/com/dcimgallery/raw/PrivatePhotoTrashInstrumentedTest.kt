package com.dcimgallery.raw

import android.content.ContentProvider
import android.content.ContentResolver
import android.content.ContentValues
import android.content.ContextWrapper
import android.database.Cursor
import android.database.MatrixCursor
import android.net.Uri
import android.os.Bundle
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.SdkSuppress
import androidx.test.platform.app.InstrumentationRegistry
import com.dcimgallery.raw.core.media.PhotoDeletion
import com.dcimgallery.raw.core.media.PrivatePhotoTrash
import com.dcimgallery.raw.data.db.PhotoEntity
import java.io.File
import java.io.FileNotFoundException
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
@SdkSuppress(minSdkVersion = 29)
class PrivatePhotoTrashInstrumentedTest {
    @Test fun authorizedDirectoryTrashCanRestoreOrPurgeTheBackup() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val sandbox = File(app.cacheDir, "trash-test-${System.nanoTime()}").apply { mkdirs() }
        val provided = File(sandbox, "provided.jpg")
        val bytes = ByteArray(8_192) { (it % 251).toByte() }
        provided.writeBytes(bytes)
        val provider = DocumentFixture(provided)
        val resolver = ContentResolver.wrap(provider)
        val context = object : ContextWrapper(app) {
            override fun getFilesDir() = sandbox
            override fun getContentResolver() = resolver
        }
        val photo = PhotoEntity(provider.original.toString(), "fixture.jpg", bytes.size.toLong(), 0, 0,
            "folder", "external", parentDocumentUri = provider.parent.toString())
        val trash = PrivatePhotoTrash(context)
        val deletion = PhotoDeletion(context)
        try {
            val failed = deletion.delete(listOf(photo.copy(sizeBytes = 1)), { error("SAF does not use MediaStore consent") }) {}
            assertTrue(photo.uri in failed.failed)
            assertArrayEquals(bytes, provided.readBytes())
            assertTrue(trash.entries().isEmpty())

            val removed = deletion.delete(listOf(photo), { error("SAF does not use MediaStore consent") }) {}
            assertEquals(setOf(photo.uri), removed.deleted)
            assertFalse(provided.exists())
            val entry = trash.entries().single()
            assertEquals(photo.uri, entry.originalUri)
            assertEquals("fixture.jpg", entry.photo.displayName)

            provider.denyCreate = true
            assertTrue(runCatching { trash.restore(checkNotNull(entry.privateId)) }.isFailure)
            assertEquals(entry.privateId, trash.entries().single().privateId)

            provider.denyCreate = false
            assertEquals(provider.restored, trash.restore(checkNotNull(entry.privateId)))
            assertArrayEquals(bytes, provided.readBytes())
            assertTrue(trash.entries().isEmpty())

            deletion.delete(listOf(photo), { error("SAF does not use MediaStore consent") }) {}
            val backup = trash.entries().single()
            // The provider may reuse the original URI for a new file at the same path.
            val replacement = byteArrayOf(31, 63, 127)
            provided.writeBytes(replacement)
            val purged = deletion.changeTrash(listOf(backup), restore = false,
                authorize = { error("Private trash does not use MediaStore consent") }) { changed, _ ->
                assertEquals(listOf(backup), changed)
            }
            assertEquals(setOf(backup.photo.uri), purged.deleted)
            assertFalse(File(Uri.parse(backup.photo.uri).path!!).exists())
            assertArrayEquals(replacement, provided.readBytes())
            assertTrue(trash.entries().isEmpty())
        } finally {
            sandbox.deleteRecursively()
        }
    }

    private class DocumentFixture(private val file: File) : ContentProvider() {
        val parent: Uri = Uri.parse("content://ruotu.trash.fixture/tree/folder/document/folder")
        val original: Uri = Uri.parse("content://ruotu.trash.fixture/tree/folder/document/original")
        val restored: Uri = Uri.parse("content://ruotu.trash.fixture/tree/folder/document/restored")
        var denyCreate = false

        override fun onCreate() = true
        override fun getType(uri: Uri) = "image/jpeg"
        override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
            selectionArgs: Array<out String>?, sortOrder: String?): Cursor =
            MatrixCursor(arrayOf(DocumentsContract.Document.COLUMN_DOCUMENT_ID)).apply {
                if (file.exists()) addRow(arrayOf(uri.lastPathSegment))
            }
        override fun insert(uri: Uri, values: ContentValues?): Uri? = null
        override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?) = 0
        override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?) = 0
        override fun openFile(uri: Uri, mode: String): ParcelFileDescriptor =
            ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode))

        override fun call(method: String, arg: String?, extras: Bundle?): Bundle? = when (method) {
            "android:deleteDocument" -> {
                check(file.delete())
                Bundle()
            }
            "android:createDocument" -> {
                if (denyCreate) throw FileNotFoundException("test directory unavailable")
                check(file.createNewFile())
                Bundle().apply { putParcelable("uri", restored) }
            }
            else -> super.call(method, arg, extras)
        }
    }
}
