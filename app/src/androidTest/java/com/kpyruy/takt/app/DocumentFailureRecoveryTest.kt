package com.kpyruy.takt.app

import android.content.ContentResolver
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ProviderInfo
import android.database.Cursor
import android.database.MatrixCursor
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.provider.DocumentsContract
import android.provider.DocumentsContract.Document
import android.provider.DocumentsProvider
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.kpyruy.takt.core.database.TaktDatabase
import com.kpyruy.takt.core.data.*
import com.kpyruy.takt.core.model.UiKey
import java.io.File
import java.io.FileNotFoundException
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test

/** Public document-store calls against a scratch provider and independent Room fixture. */
class DocumentFailureRecoveryTest {
    private val old = payload("old")
    private val next = payload("new")
    private val replacement = payload("third")

    @Test fun rejectedMirrorWriteKeepsTheLocalApplyAndAllowsRetryAfterReopen() = runBlocking {
        fixture(next) { f ->
            val store = f.store()
            val selection = store.readBackupForReview().select(setOf(BackupSection.SUBJECTS))
            f.provider.rejectMainWrite = true

            assertEquals(DocumentSyncStatus.MIRROR_PENDING, store.importSelectedFromDocuments(selection))
            assertEquals(DocumentSyncStatus.MIRROR_PENDING, store.status.value)
            val phone = f.backup.exportJson()
            assertEquals(setOf("old", "new"), ids(phone))
            assertEquals(next, f.main.readText())
            assertEquals(next, f.previous.readText())
            assertEquals(1, f.applyCalls)

            val reopened = f.store()
            reopened.resume()
            assertEquals(DocumentSyncStatus.MIRROR_PENDING, reopened.status.value)
            f.provider.rejectMainWrite = false
            assertEquals(DocumentSyncStatus.READY, reopened.retryBackupMirror())
            assertEquals(phone, f.main.readText())
            assertEquals(next, f.previous.readText())
            assertEquals(1, f.applyCalls)
        }
    }

    @Test fun failedReadbackIsConfirmedByRetryWithoutAnotherWrite() = runBlocking {
        fixture(next) { f ->
            val store = f.store()
            val selection = store.readBackupForReview().select(setOf(BackupSection.SUBJECTS))
            f.provider.rejectReadbackOnce = true

            assertEquals(DocumentSyncStatus.MIRROR_PENDING, store.importSelectedFromDocuments(selection))
            val phone = f.backup.exportJson()
            assertEquals(setOf("old", "new"), ids(phone))
            assertEquals(phone, f.main.readText())
            assertEquals(next, f.previous.readText())
            assertEquals(1, f.provider.mainWrites)

            assertEquals(DocumentSyncStatus.READY, store.retryBackupMirror())
            assertEquals(1, f.applyCalls)
            assertEquals(1, f.provider.mainWrites)
            assertEquals(next, f.previous.readText())
        }
    }

    @Test fun truncatedMirrorCanBeRetriedFromTheVerifiedPreviousCopy() = runBlocking {
        fixture(next) { f ->
            val store = f.store()
            val selection = store.readBackupForReview().select(setOf(BackupSection.SUBJECTS))
            f.provider.truncateMainOnce = true

            assertEquals(DocumentSyncStatus.MIRROR_PENDING, store.importSelectedFromDocuments(selection))
            val phone = f.backup.exportJson()
            assertEquals("{truncated", f.main.readText())
            assertEquals(next, f.previous.readText())

            assertEquals(DocumentSyncStatus.READY, store.retryBackupMirror())
            assertEquals(phone, f.main.readText())
            assertEquals(next, f.previous.readText())
            assertEquals(1, f.applyCalls)
        }
    }

    @Test fun jsonRestoreRetryNeverOverwritesANewerPhoneEdit() = runBlocking {
        fixture(old) { f ->
            val store = f.store()
            val selection = prepareBackupRestoreReview(f.backup.exportJson(), next)
                .select(setOf(BackupSection.SUBJECTS))
            f.provider.rejectMainWrite = true

            assertEquals(DocumentSyncStatus.MIRROR_PENDING, store.importSelectedFromFile(selection))
            assertEquals(setOf("old", "new"), ids(f.backup.exportJson()))
            assertEquals(old, f.main.readText())
            assertEquals(old, f.previous.readText())

            f.backup.importJson(replacement)
            f.provider.rejectMainWrite = false
            assertEquals(DocumentSyncStatus.CONFLICT, store.retryBackupMirror())
            assertEquals(setOf("third"), ids(f.backup.exportJson()))
            assertEquals(old, f.main.readText())
            assertEquals(old, f.previous.readText())
            assertEquals(1, f.applyCalls)
            assertEquals(0, f.provider.mainWrites)
        }
    }

    @Test fun retryNeverReplacesANewerExternalCopy() = runBlocking {
        fixture(next) { f ->
            val store = f.store()
            val selection = store.readBackupForReview().select(setOf(BackupSection.SUBJECTS))
            f.provider.rejectMainWrite = true
            assertEquals(DocumentSyncStatus.MIRROR_PENDING, store.importSelectedFromDocuments(selection))
            val phone = f.backup.exportJson()

            f.main.writeText(replacement)
            f.provider.rejectMainWrite = false
            assertEquals(DocumentSyncStatus.CONFLICT, store.retryBackupMirror())
            assertEquals(phone, f.backup.exportJson())
            assertEquals(replacement, f.main.readText())
            assertEquals(next, f.previous.readText())
            assertEquals(1, f.applyCalls)
            assertEquals(0, f.provider.mainWrites)
        }
    }

    @Test fun corruptMainFallsBackWithoutImportingOrOverwritingLocalDatabase() = runBlocking {
        fixture("{truncated") { f ->
            f.previous.writeText(next)
            val phone = f.backup.exportJson()

            assertEquals("new", f.store().readBackupForReview().sourceSummary.courses.single().id)
            assertEquals(phone, f.backup.exportJson())
            assertEquals("{truncated", f.main.readText())
            assertEquals(0, f.applyCalls)
        }
    }

    @Test fun replacedDocumentsBackupLeavesPhoneAndFileUntouched() = runBlocking {
        fixture(next) { f ->
            val store = f.store()
            val phone = f.backup.exportJson()
            val selection = store.readBackupForReview().select(setOf(BackupSection.SUBJECTS))
            f.previous.writeText(next)
            f.main.writeText(replacement)

            val failure = runCatching { store.importSelectedFromDocuments(selection) }.exceptionOrNull()

            assertEquals(UiKey.TEXT_THE_COPY_IN_DOCUMENTS_TAKT_HAS_CHANGED_REVIEW_THE_DIFFERENCES_AGAIN, failure?.message)
            assertEquals(phone, f.backup.exportJson())
            assertEquals(replacement, f.main.readText())
            assertEquals(next, f.previous.readText())
            assertEquals(0, f.applyCalls)
        }
    }

    @Test fun missingTreeGrantDisconnectsWithoutDownloadFallbackOrLocalDataLoss() = runBlocking {
        fixture(old) { f ->
            val store = f.store()
            val before = f.backup.exportJson()
            f.granted = false
            store.resume()
            assertFalse(store.isConnected)
            assertEquals(DocumentSyncStatus.DISCONNECTED, store.status.value)
            assertTrue(runCatching { store.saveCurrentToDocuments() }.isFailure)
            val selection = prepareBackupRestoreReview(before, next).select(setOf(BackupSection.SUBJECTS))
            assertEquals(UiKey.TEXT_CONNECT_DOCUMENTS_TAKT_IN_SETTINGS_FIRST,
                runCatching { store.importSelectedFromFile(selection) }.exceptionOrNull()?.message)
            assertEquals(before, f.backup.exportJson())
            assertEquals(0, f.applyCalls)
        }
    }

    private fun ids(raw: String) = BackupPayloadCodec.decode(raw).courses.mapTo(mutableSetOf()) { it.id }
}

internal suspend fun withDocumentReviewFixture(
    test: suspend (RoomBackupRepository, TaktDocumentStore) -> Unit,
) {
    val source = BackupPayloadCodec.decode(payload("new")).copy(
        settings = BackupSettings(semesterPeriods = listOf(BackupSemesterPeriod(1, studyStart = "2030-09-01", studyEnd = "2030-12-01"))),
    )
    fixture(BackupPayloadCodec.encode(source)) { f ->
        val store = f.store()
        store.resume()
        check(store.status.value == DocumentSyncStatus.CONFLICT)
        test(f.backup, store)
    }
}

private fun payload(id: String) = BackupPayloadCodec.encode(BackupPayload(courses = listOf(
    BackupCourse(id, id.uppercase(), id, 5, 1, "enrolled", "COMPULSORY"),
)))

private suspend fun fixture(initialFile: String, test: suspend (Fixture) -> Unit) {
    val app = ApplicationProvider.getApplicationContext<Context>()
    val prefix = "document-fault-${UUID.randomUUID()}"
    val root = File(app.cacheDir, prefix).apply { mkdirs() }
    val provider = FaultDocumentsProvider(root).apply {
        attachInfo(app, ProviderInfo().apply {
            authority = prefix
            exported = true
            grantUriPermissions = true
            readPermission = android.Manifest.permission.MANAGE_DOCUMENTS
            writePermission = android.Manifest.permission.MANAGE_DOCUMENTS
        })
    }
    val localResolver = ContentResolver.wrap(provider)
    val context = object : ContextWrapper(app) {
        override fun getApplicationContext(): Context = this
        override fun getContentResolver() = localResolver
        override fun getSharedPreferences(name: String, mode: Int) = app.getSharedPreferences("$prefix-$name", mode)
    }
    val db = Room.inMemoryDatabaseBuilder(context, TaktDatabase::class.java).build()
    try {
        val settings = SharedPreferencesAppSettingsRepository(context)
        val backup = RoomBackupRepository(db, settings)
        backup.importJson(payload("old"))
        val uri = DocumentsContract.buildTreeDocumentUri(prefix, FaultDocumentsProvider.ROOT)
        context.getSharedPreferences("takt_documents", 0).edit().putString("tree_uri", uri.toString()).commit()
        val fixture = Fixture(context, db, settings, backup, root, provider, uri)
        fixture.main.writeText(initialFile)
        test(fixture)
    } finally {
        db.close()
        root.deleteRecursively()
        for (name in listOf("takt_documents", "takt_settings")) context.getSharedPreferences(name, 0).edit().clear().commit()
    }
}

private class Fixture(
    private val context: Context,
    private val database: TaktDatabase,
    private val settings: AppSettingsRepository,
    val backup: RoomBackupRepository,
    directory: File,
    val provider: FaultDocumentsProvider,
    private val uri: android.net.Uri,
) {
    val main = File(directory, "data.json")
    val previous = File(directory, "data.previous.json")
    var granted = true
    var applyCalls = 0
        private set
    private val counted = object : BackupRepository by backup {
        override suspend fun importSelection(selection: BackupRestoreSelection) {
            applyCalls++
            backup.importSelection(selection)
        }
    }

    fun store() = TaktDocumentStore(context, database, counted, settings,
        hasPersistedGrant = { granted && it == uri })
}

private class FaultDocumentsProvider(private val directory: File) : DocumentsProvider() {
    var rejectMainWrite = false
    var rejectReadbackOnce = false
    var truncateMainOnce = false
    var mainWrites = 0
        private set
    private var failNextMainRead = false

    override fun onCreate() = true
    override fun queryRoots(projection: Array<out String>?): Cursor = MatrixCursor(projection ?: emptyArray())
    override fun isChildDocument(parentDocumentId: String, documentId: String) =
        parentDocumentId == ROOT && documentId in FILES

    override fun queryDocument(documentId: String, projection: Array<out String>?): Cursor =
        rows(projection).apply {
            if (documentId == ROOT || documentId in FILES && File(directory, documentId).exists()) {
                addDocument(documentId)
            }
        }

    override fun queryChildDocuments(parentDocumentId: String, projection: Array<out String>?, sortOrder: String?): Cursor =
        rows(projection).apply {
            check(parentDocumentId == ROOT)
            FILES.filter { File(directory, it).exists() }.forEach { addDocument(it) }
        }

    override fun createDocument(parentDocumentId: String, mimeType: String, displayName: String): String {
        check(parentDocumentId == ROOT && displayName in FILES)
        check(File(directory, displayName).createNewFile())
        return displayName
    }

    override fun openDocument(documentId: String, mode: String, signal: CancellationSignal?): ParcelFileDescriptor {
        if (documentId !in FILES) throw FileNotFoundException(documentId)
        val file = File(directory, documentId)
        if (documentId == MAIN) {
            if (mode.contains('w')) {
                if (rejectMainWrite) throw FileNotFoundException("Injected write failure")
                mainWrites++
                if (truncateMainOnce) {
                    truncateMainOnce = false
                    file.writeText("{truncated")
                    throw FileNotFoundException("Injected interrupted write")
                }
                if (rejectReadbackOnce) {
                    rejectReadbackOnce = false
                    failNextMainRead = true
                }
            } else if (failNextMainRead) {
                failNextMainRead = false
                throw FileNotFoundException("Injected readback failure")
            }
        }
        return ParcelFileDescriptor.open(file, ParcelFileDescriptor.parseMode(mode))
    }

    private fun rows(projection: Array<out String>?) = MatrixCursor(projection ?: COLUMNS)

    private fun MatrixCursor.addDocument(id: String) {
        addRow(columnNames.map { column ->
            when (column) {
                Document.COLUMN_DOCUMENT_ID -> id
                Document.COLUMN_DISPLAY_NAME -> if (id == ROOT) "Takt" else id
                Document.COLUMN_MIME_TYPE -> if (id == ROOT) Document.MIME_TYPE_DIR else "application/json"
                Document.COLUMN_FLAGS -> if (id == ROOT) Document.FLAG_DIR_SUPPORTS_CREATE else Document.FLAG_SUPPORTS_WRITE
                Document.COLUMN_SIZE -> if (id == ROOT) null else File(directory, id).length()
                else -> null
            }
        })
    }

    companion object {
        const val ROOT = "qa-root"
        private const val MAIN = "data.json"
        private val FILES = listOf(MAIN, "data.previous.json")
        private val COLUMNS = arrayOf(Document.COLUMN_DOCUMENT_ID, Document.COLUMN_DISPLAY_NAME,
            Document.COLUMN_MIME_TYPE, Document.COLUMN_FLAGS, Document.COLUMN_SIZE)
    }
}
