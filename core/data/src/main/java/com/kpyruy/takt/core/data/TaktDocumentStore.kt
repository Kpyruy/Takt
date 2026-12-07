package com.kpyruy.takt.core.data

import com.kpyruy.takt.core.model.UiKey
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import androidx.documentfile.provider.DocumentFile
import com.kpyruy.takt.core.database.TaktDatabase
import java.security.MessageDigest
import java.util.UUID
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.merge
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

enum class DocumentSyncStatus { DISCONNECTED, READY, CONFLICT, ERROR, MIRROR_PENDING }

private const val PENDING_MIRROR_SOURCE = "pending_mirror_source"
private const val PENDING_MIRROR_LOCAL = "pending_mirror_local"

/** A user-granted Documents tree containing Takt/data.json and lazy subject folders. */
class TaktDocumentStore(
    private val context: Context,
    private val database: TaktDatabase,
    private val backupRepository: BackupRepository,
    private val settingsRepository: AppSettingsRepository,
    private val hasPersistedGrant: (Uri) -> Boolean = { uri ->
        context.contentResolver.persistedUriPermissions.any { it.uri == uri && it.isReadPermission && it.isWritePermission }
    },
) {
    private val preferences = context.getSharedPreferences("takt_documents", Context.MODE_PRIVATE)
    private val mutex = Mutex()
    private val _status = MutableStateFlow(DocumentSyncStatus.DISCONNECTED)
    val status: StateFlow<DocumentSyncStatus> = _status
    private val _unmigratedMaterials = MutableStateFlow(0)
    val unmigratedMaterials: StateFlow<Int> = _unmigratedMaterials
    private val resolver get() = context.contentResolver

    val isConnected: Boolean
        get() = preferences.getString("tree_uri", null)?.let { hasPersistedGrant(Uri.parse(it)) } ?: false

    suspend fun connect(treeUri: Uri): DocumentSyncStatus = mutex.withLock {
        withContext(Dispatchers.IO) {
            resolver.takePersistableUriPermission(
                treeUri,
                Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
            )
            val selected = DocumentFile.fromTreeUri(context, treeUri) ?: error(UiKey.TEXT_FOLDER_NOT_FOUND)
            require(selected.name == "Documents" || selected.name == "Takt") {
                UiKey.TEXT_CHOOSE_THE_DOCUMENTS_OR_DOCUMENTS_TAKT_FOLDER
            }
            val root = if (selected.name == "Takt") selected
                else selected.findFile("Takt") ?: selected.createDirectory("Takt")
            requireNotNull(root) { UiKey.TEXT_COULD_NOT_CREATE_DOCUMENTS_TAKT }
            require(root.isDirectory) { UiKey.TEXT_TAKT_MUST_BE_A_FOLDER }
            val uri = treeUri.toString()
            if (preferences.getString("tree_uri", null) != uri) {
                preferences.edit().putString("tree_uri", uri)
                    .remove("last_hash").remove(PENDING_MIRROR_SOURCE).remove(PENDING_MIRROR_LOCAL).apply()
            }
            if (hasPendingMirror()) return@withContext recoverMirror(root, allowWrite = false)
            val backups = readBackups(root)
            val remote = backups.best
            val local = exportBackup()
            when {
                remote == null -> {
                    require(!backups.exists) { UiKey.TEXT_THE_DATA_COPY_IS_DAMAGED_THE_FILE_WAS_NOT_OVERWRITTEN }
                    writeBackup(root, local, backups)
                }
                sameDocumentBackupData(remote.payload, local.payload) -> {
                    if (remote.payload.version < BackupPayload.CURRENT_VERSION || backups.main?.copy == null) {
                        writeBackup(root, local, backups)
                    } else rememberHash(remote.raw)
                }
                local.payload.hasNoUserContent() -> {
                    backupRepository.importJson(remote.raw)
                    if (remote.payload.version < BackupPayload.CURRENT_VERSION || backups.main?.copy == null) {
                        writeBackup(root, exportBackup(), backups)
                    } else rememberHash(remote.raw)
                }
                else -> {
                    _status.value = DocumentSyncStatus.CONFLICT
                    return@withContext DocumentSyncStatus.CONFLICT
                }
            }
            if (migrateLegacyMaterials()) writeBackup(root, exportBackup())
            _status.value = DocumentSyncStatus.READY
            DocumentSyncStatus.READY
        }
    }

    suspend fun resume() = mutex.withLock {
        withContext(Dispatchers.IO) {
            val root = rootOrNull()
            if (root == null) {
                _status.value = DocumentSyncStatus.DISCONNECTED
                return@withContext
            }
            if (hasPendingMirror()) {
                recoverMirror(root, allowWrite = false)
                return@withContext
            }
            val backups = readBackups(root)
            val remote = backups.best
            if (remote == null && backups.exists) {
                _status.value = DocumentSyncStatus.ERROR
            } else if (remote != null && preferences.getString("last_hash", null) != hash(remote.raw)) {
                if (sameDocumentBackupData(remote.payload, exportBackup().payload)) {
                    rememberHash(remote.raw)
                    _status.value = DocumentSyncStatus.READY
                } else _status.value = DocumentSyncStatus.CONFLICT
            } else {
                _status.value = DocumentSyncStatus.READY
            }
            if (_status.value == DocumentSyncStatus.READY && migrateLegacyMaterials()) {
                writeBackup(root, exportBackup())
            }
        }
    }

    suspend fun restoreFromDocuments() = mutex.withLock {
        withContext(Dispatchers.IO) {
            val root = requireRoot()
            val remote = readBackups(root).best ?: error(UiKey.TEXT_THERE_IS_NO_DATA_IN_DOCUMENTS_TAKT)
            backupRepository.importJson(remote.raw)
            rememberHash(remote.raw)
            if (migrateLegacyMaterials()) writeBackup(root, exportBackup())
            _status.value = DocumentSyncStatus.READY
        }
    }

    /** Read a stable candidate without changing local data or acknowledging a conflict. */
    suspend fun readBackupForReview(): BackupRestoreReview {
        val (local, source) = mutex.withLock {
            withContext(Dispatchers.IO) {
                val source = readBackups(requireRoot()).best ?: error(UiKey.TEXT_THERE_IS_NO_DATA_IN_DOCUMENTS_TAKT)
                exportBackup().payload to source.payload
            }
        }
        return withContext(Dispatchers.Default) { BackupRestoreReview(local, source) }
    }

    suspend fun importSelectedFromDocuments(selection: BackupRestoreSelection): DocumentSyncStatus = mutex.withLock {
        withContext(Dispatchers.IO) {
            val root = requireRoot()
            val current = readBackups(root)
            val source = current.best ?: error(UiKey.TEXT_THERE_IS_NO_DATA_IN_DOCUMENTS_TAKT)
            check(source.payload == selection.review.incoming) {
                UiKey.TEXT_THE_COPY_IN_DOCUMENTS_TAKT_HAS_CHANGED_REVIEW_THE_DIFFERENCES_AGAIN
            }
            applyAndMirror(root, current, selection)
        }
    }

    suspend fun importSelectedFromFile(selection: BackupRestoreSelection): DocumentSyncStatus = mutex.withLock {
        withContext(Dispatchers.IO) {
            val root = requireRoot()
            applyAndMirror(root, readBackups(root), selection)
        }
    }

    private suspend fun applyAndMirror(
        root: DocumentFile,
        before: DocumentBackups,
        selection: BackupRestoreSelection,
    ): DocumentSyncStatus {
        val baseline = before.fingerprint(root)
        backupRepository.importSelection(selection)
        return mirrorAttempt {
            check(preferences.edit().putString(PENDING_MIRROR_SOURCE, baseline)
                .putString(PENDING_MIRROR_LOCAL, "").commit())
            val local = exportBackup()
            if (!BackupMerger.sameRestoreResult(local.payload, selection.result)) return@mirrorAttempt DocumentSyncStatus.CONFLICT
            val localHash = hash(local.raw)
            check(preferences.edit().putString(PENDING_MIRROR_LOCAL, localHash).commit())
            val remote = readBackups(root, before)
            completeMirror(root, remote, local, baseline, allowWrite = true)
        }
    }

    suspend fun retryBackupMirror(): DocumentSyncStatus = mutex.withLock {
        withContext(Dispatchers.IO) {
            if (!hasPendingMirror()) return@withContext _status.value
            val root = rootOrNull() ?: return@withContext DocumentSyncStatus.DISCONNECTED.also { _status.value = it }
            recoverMirror(root, allowWrite = true)
        }
    }

    private fun hasPendingMirror() = preferences.contains(PENDING_MIRROR_LOCAL)

    private suspend fun recoverMirror(root: DocumentFile, allowWrite: Boolean): DocumentSyncStatus = mirrorAttempt {
        val local = exportBackup()
        if (hash(local.raw) != preferences.getString(PENDING_MIRROR_LOCAL, null)) {
            DocumentSyncStatus.CONFLICT
        } else {
            completeMirror(root, readBackups(root), local, preferences.getString(PENDING_MIRROR_SOURCE, null), allowWrite)
        }
    }

    private suspend fun completeMirror(
        root: DocumentFile, remote: DocumentBackups, local: BackupCopy, baseline: String?, allowWrite: Boolean,
    ): DocumentSyncStatus {
        if (baseline != null && !baseline.startsWith("${root.uri}\n")) return DocumentSyncStatus.CONFLICT
        val main = remote.main?.copy
        if (main != null && sameDocumentBackupData(main.payload, local.payload)) {
            rememberHash(main.raw)
            return DocumentSyncStatus.READY
        }
        val current = remote.fingerprint(root) ?: return DocumentSyncStatus.MIRROR_PENDING
        if (current != baseline) return DocumentSyncStatus.CONFLICT
        if (!allowWrite) return DocumentSyncStatus.MIRROR_PENDING
        writeBackup(root, local, remote)
        return DocumentSyncStatus.READY
    }

    private suspend fun mirrorAttempt(action: suspend () -> DocumentSyncStatus): DocumentSyncStatus {
        return try {
            action().also { _status.value = it }
        } catch (cancelled: CancellationException) {
            _status.value = DocumentSyncStatus.MIRROR_PENDING
            throw cancelled
        } catch (_: Exception) {
            DocumentSyncStatus.MIRROR_PENDING.also { _status.value = it }
        }
    }

    suspend fun saveCurrentToDocuments() = mutex.withLock {
        withContext(Dispatchers.IO) {
            migrateLegacyMaterials()
            writeBackup(requireRoot(), exportBackup())
            _status.value = DocumentSyncStatus.READY
        }
    }

    @OptIn(FlowPreview::class)
    fun startAutoSync(scope: CoroutineScope) {
        scope.launch(Dispatchers.IO) {
            runCatching { resume() }.onFailure {
                if (it is CancellationException) throw it
                _status.value = DocumentSyncStatus.ERROR
            }
            val tables = arrayOf(
                "courses", "schedule_rules", "schedule_one_off", "schedule_exceptions",
                "lesson_absences", "grade_items", "grade_scales", "grade_overrides",
                "study_tasks", "course_notes", "exam_info", "exam_materials",
            )
            merge(
                database.invalidationTracker.createFlow(*tables, emitInitialState = false).map { Unit },
                settingsRepository.settings.map { Unit },
                backupRepository.changes,
            ).debounce(350).collect {
                runCatching { syncIfChanged() }.onFailure {
                    if (it is CancellationException) throw it
                    _status.value = DocumentSyncStatus.ERROR
                }
            }
        }
    }

    private suspend fun syncIfChanged() = mutex.withLock {
        if (_status.value != DocumentSyncStatus.READY) return@withLock
        withContext(Dispatchers.IO) {
            val root = rootOrNull() ?: run {
                _status.value = DocumentSyncStatus.DISCONNECTED
                return@withContext
            }
            val localBeforeMigration = exportBackup()
            val backups = readBackups(root)
            val remote = backups.best
            val known = preferences.getString("last_hash", null)
            if (remote == null && backups.exists) {
                _status.value = DocumentSyncStatus.ERROR
                return@withContext
            }
            if (remote != null && hash(remote.raw) != known) {
                if (sameDocumentBackupData(remote.payload, localBeforeMigration.payload)) rememberHash(remote.raw)
                else {
                    _status.value = DocumentSyncStatus.CONFLICT
                    return@withContext
                }
            }
            val local = if (migrateLegacyMaterials()) exportBackup() else localBeforeMigration
            if (backups.main?.copy == null || !sameDocumentBackupData(backups.main.copy.payload, local.payload)) {
                writeBackup(root, local, backups)
            }
        }
    }

    suspend fun copyMaterial(courseCode: String, source: Uri): String = withContext(Dispatchers.IO) {
        val root = requireRoot()
        val folderName = safeCourseCode(courseCode)
        val folder = root.findFile(folderName) ?: root.createDirectory(folderName)
            ?: error(UiKey.TEXT_COULD_NOT_CREATE_THE_COURSE_FOLDER)
        val displayName = sourceName(source)
        val fileName = UUID.randomUUID().toString().take(8) + "-" + safeFileName(displayName)
        val mime = resolver.getType(source) ?: "application/octet-stream"
        val target = folder.createFile(mime, fileName) ?: error(UiKey.TEXT_COULD_NOT_CREATE_THE_FILE)
        try {
            resolver.openInputStream(source).use { input ->
                requireNotNull(input) { UiKey.TEXT_COULD_NOT_READ_THE_FILE }
                resolver.openOutputStream(target.uri, "wt").use { output ->
                    requireNotNull(output) { UiKey.TEXT_COULD_NOT_WRITE_THE_FILE }
                    input.copyTo(output)
                }
            }
        } catch (error: Throwable) {
            target.delete()
            throw error
        }
        TaktMaterialReference.encode(folderName, target.name ?: fileName)
    }

    /** Store an explicit UIS download beside this course's existing materials. */
    suspend fun saveDownloadedDocument(courseCode: String, source: java.io.File, name: String, mime: String): Uri = mutex.withLock {
        withContext(Dispatchers.IO) {
            recoverDownloadedDocument()
            val root = requireRoot()
            val code = CourseDocumentPaths.courseFolder(courseCode)
            val folder = root.findFile(code) ?: root.createDirectory(code) ?: error(UiKey.TEXT_COULD_NOT_CREATE_THE_COURSE_FOLDER)
            writeDownloadedDocument(folder, source, name, mime)
        }
    }

    /** A private undo file protects replacement without creating public name-suffixed copies. */
    private suspend fun writeDownloadedDocument(folder: DocumentFile, source: java.io.File, name: String, mime: String): Uri {
            val cleanName = CourseDocumentPaths.fileName(name)
            val previous = folder.findFile(cleanName) ?: folder.listFiles().firstOrNull { CourseDocumentLocalNames.matches(it.name.orEmpty(), cleanName) }
            require(previous == null || previous.isFile) { UiKey.TEXT_COULD_NOT_CREATE_THE_FILE }
            val target = previous ?: folder.createFile(mime, cleanName) ?: error(UiKey.TEXT_COULD_NOT_CREATE_THE_FILE)
            if (previous != null) {
                resolver.openInputStream(previous.uri).use { input ->
                    requireNotNull(input) { UiKey.TEXT_COULD_NOT_READ_THE_FILE }
                    downloadUndo.outputStream().use { output -> copyCancellable(input, output); output.fd.sync() }
                }
                check(preferences.edit().putString("download_undo_uri", previous.uri.toString()).commit())
            }
            try {
                source.inputStream().use { input -> resolver.openOutputStream(target.uri, "wt").use { output ->
                    copyCancellable(input, requireNotNull(output))
                } }
                check(documentDigest(target.uri).contentEquals(source.inputStream().use(::streamDigest))) { UiKey.TEXT_COULD_NOT_WRITE_THE_FILE }
                check(preferences.edit().remove("download_undo_uri").commit())
                downloadUndo.delete()
                return target.uri
            } catch (failure: Throwable) {
                if (previous == null) target.delete()
                else withContext(kotlinx.coroutines.NonCancellable) {
                    try { recoverDownloadedDocument() } catch (restoreFailure: Exception) { failure.addSuppressed(restoreFailure) }
                }
                throw failure
            }
    }

    private val downloadUndo get() = java.io.File(context.filesDir, "course-document-undo.bin")
    private fun streamDigest(input: java.io.InputStream): ByteArray {
        val digest = MessageDigest.getInstance("SHA-256")
        val buffer = ByteArray(32 * 1024)
        while (true) { val count = input.read(buffer); if (count < 0) break; digest.update(buffer, 0, count) }
        return digest.digest()
    }
    private fun documentDigest(uri: Uri) = resolver.openInputStream(uri).use {
        streamDigest(requireNotNull(it) { UiKey.TEXT_COULD_NOT_READ_THE_FILE })
    }
    private fun recoverDownloadedDocument() {
        val raw = preferences.getString("download_undo_uri", null)
        if (raw == null) { downloadUndo.delete(); return }
        check(downloadUndo.isFile) { UiKey.TEXT_COULD_NOT_READ_THE_FILE }
        val uri = Uri.parse(raw)
        val expected = downloadUndo.inputStream().use(::streamDigest)
        if (!runCatching { documentDigest(uri).contentEquals(expected) }.getOrDefault(false)) {
            downloadUndo.inputStream().use { input -> resolver.openOutputStream(uri, "wt").use { output ->
                input.copyTo(requireNotNull(output) { UiKey.TEXT_COULD_NOT_WRITE_THE_FILE })
            } }
            check(documentDigest(uri).contentEquals(expected)) { UiKey.TEXT_COULD_NOT_WRITE_THE_FILE }
        }
        check(preferences.edit().remove("download_undo_uri").commit())
        downloadUndo.delete()
    }

    /** Recover only a known file name inside the user-selected course folder; never creates a folder. */
    suspend fun findDownloadedDocument(courseCode: String, names: List<String>): Uri? = mutex.withLock { withContext(Dispatchers.IO) {
        val raw = preferences.getString("tree_uri", null) ?: return@withContext null
        if (!isConnected) return@withContext null
        recoverDownloadedDocument()
        val selected = DocumentFile.fromTreeUri(context, Uri.parse(raw)) ?: return@withContext null
        val root = if (selected.name == "Takt") selected else selected.findFile("Takt") ?: return@withContext null
        val folder = root.findFile(CourseDocumentPaths.courseFolder(courseCode)) ?: return@withContext null
        names.distinct().firstNotNullOfOrNull { name ->
            name.takeIf { it.length in 1..512 && it == java.io.File(it).name && !it.contains('\\') && it !in setOf(".","..") && !it.any(Char::isISOControl) }
                ?.let { valid -> folder.findFile(valid) ?: folder.listFiles().firstOrNull { CourseDocumentLocalNames.matches(it.name.orEmpty(), valid) } }
                ?.takeIf { it.isFile }?.uri
        }
    } }

    suspend fun downloadedDocuments(courseCode: String): List<LocalCourseDocument> = mutex.withLock { withContext(Dispatchers.IO) {
        val raw = preferences.getString("tree_uri", null) ?: return@withContext emptyList()
        if (!isConnected) return@withContext emptyList()
        recoverDownloadedDocument()
        val selected = DocumentFile.fromTreeUri(context, Uri.parse(raw)) ?: return@withContext emptyList()
        val root = if (selected.name == "Takt") selected else selected.findFile("Takt") ?: return@withContext emptyList()
        root.findFile(CourseDocumentPaths.courseFolder(courseCode))?.listFiles().orEmpty().filter { it.isFile }
            .map { LocalCourseDocument(it.uri, it.name ?: "", it.type ?: "application/octet-stream") }
            .filter { it.fileName.isNotBlank() }.sortedBy { it.fileName }
    } }

    suspend fun removeDownloadedDocument(uri: Uri) = withContext(Dispatchers.IO) {
        // Callers only supply a previously indexed URI after publishing its replacement.
        runCatching { android.provider.DocumentsContract.deleteDocument(resolver, uri) }.getOrDefault(false)
    }

    suspend fun resolve(uri: String): Uri? = withContext(Dispatchers.IO) {
        if (!uri.startsWith("takt://")) return@withContext runCatching { Uri.parse(uri) }.getOrNull()
        val path = TaktMaterialReference.decode(uri) ?: return@withContext null
        rootOrNull()?.findFile(path.folderName)?.findFile(path.fileName)?.uri
    }

    fun displayName(uri: String): String =
        if (uri.startsWith("takt://")) TaktMaterialReference.decode(uri)?.fileName.orEmpty().substringAfter('-')
        else Uri.parse(uri).lastPathSegment.orEmpty().substringAfterLast('/')

    suspend fun sourceDisplayName(uri: Uri): String = withContext(Dispatchers.IO) { sourceName(uri) }
    suspend fun sourceMimeType(uri: Uri): String = withContext(Dispatchers.IO) {
        resolver.getType(uri) ?: "application/octet-stream"
    }

    private fun rootOrNull(): DocumentFile? {
        val raw = preferences.getString("tree_uri", null) ?: return null
        val uri = Uri.parse(raw)
        if (!isConnected) return null
        val selected = DocumentFile.fromTreeUri(context, uri) ?: return null
        return if (selected.name == "Takt") selected else selected.findFile("Takt") ?: selected.createDirectory("Takt")
    }

    private fun requireRoot() = rootOrNull() ?: error(UiKey.TEXT_CONNECT_DOCUMENTS_TAKT_IN_SETTINGS_FIRST)

    private data class BackupCopy(val raw: String, val payload: BackupPayload)
    private data class BackupFile(val file: DocumentFile, val raw: String?, val copy: BackupCopy?)
    private data class DocumentBackups(val main: BackupFile?, val fallback: BackupFile?) {
        val best get() = main?.copy ?: fallback?.copy
        val exists get() = main != null || fallback != null
    }

    private suspend fun exportBackup(): BackupCopy {
        val raw = backupRepository.exportJson()
        return BackupCopy(raw, BackupPayloadCodec.decode(raw))
    }

    private fun readBackups(root: DocumentFile, reuse: DocumentBackups? = null): DocumentBackups {
        val children = root.listFiles()
        fun read(name: String, loaded: BackupFile?): BackupFile? {
            val file = children.firstOrNull { it.name == name } ?: return null
            val raw = try {
                readRaw(file)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            }
            val copy = if (raw == loaded?.raw) loaded?.copy
                else raw?.let { runCatching { BackupCopy(it, BackupPayloadCodec.decode(it)) }.getOrNull() }
            return BackupFile(file, raw, copy)
        }
        val main = read("data.json", reuse?.main)
        return DocumentBackups(main, if (main?.copy == null) read("data.previous.json", reuse?.fallback) else null)
    }

    private fun DocumentBackups.fingerprint(root: DocumentFile): String? {
        if (main != null && main.raw == null) return null
        val bestHash = best?.let { hash(it.raw) } ?: if (exists) return null else ""
        return "${root.uri}\n$bestHash"
    }

    private suspend fun writeBackup(root: DocumentFile, copy: BackupCopy, current: DocumentBackups = readBackups(root)) {
        check(current.main == null || current.main.raw != null) { UiKey.TEXT_COULD_NOT_READ_DATA_JSON }
        currentCoroutineContext().ensureActive()
        val oldMain = current.main?.copy
        if (oldMain != null) {
            val previous = root.findFile("data.previous.json") ?: root.createFile("application/json", "data.previous.json")
                ?: error(UiKey.TEXT_COULD_NOT_CREATE_A_PREVIOUS_COPY)
            resolver.openOutputStream(previous.uri, "wt")?.bufferedWriter()?.use { it.write(oldMain.raw) }
                ?: error(UiKey.TEXT_COULD_NOT_CREATE_A_PREVIOUS_COPY)
            require(readRaw(previous) == oldMain.raw) {
                UiKey.TEXT_COULD_NOT_VERIFY_DATA_JSON_AFTER_WRITING
            }
        }
        currentCoroutineContext().ensureActive()
        val target = current.main?.let {
            check(readRaw(it.file) == it.raw) { UiKey.TEXT_THE_COPY_IN_DOCUMENTS_TAKT_HAS_CHANGED_REVIEW_THE_DIFFERENCES_AGAIN }
            it.file
        } ?: run {
            check(root.findFile("data.json") == null) { UiKey.TEXT_THE_COPY_IN_DOCUMENTS_TAKT_HAS_CHANGED_REVIEW_THE_DIFFERENCES_AGAIN }
            root.createFile("application/json", "data.json") ?: error(UiKey.TEXT_COULD_NOT_CREATE_DATA_JSON)
        }
        resolver.openOutputStream(target.uri, "wt")?.bufferedWriter()?.use { it.write(copy.raw) }
            ?: error(UiKey.TEXT_COULD_NOT_WRITE_DATA_JSON)
        require(readRaw(target) == copy.raw) {
            UiKey.TEXT_COULD_NOT_VERIFY_DATA_JSON_AFTER_WRITING
        }
        rememberHash(copy.raw)
    }

    private fun readRaw(file: DocumentFile): String? =
        resolver.openInputStream(file.uri)?.bufferedReader()?.use { it.readText() }

    private fun rememberHash(raw: String) {
        preferences.edit().putString("last_hash", hash(raw))
            .remove(PENDING_MIRROR_SOURCE).remove(PENDING_MIRROR_LOCAL).apply()
    }
    private fun hash(raw: String) = MessageDigest.getInstance("SHA-256")
        .digest(raw.toByteArray()).joinToString("") { "%02x".format(it) }

    /** Convert older persisted document URIs while their original grant still exists. */
    private suspend fun migrateLegacyMaterials(): Boolean {
        val courses = database.courseDao().getAllSnapshot().associate { it.id to it.code }
        var changed = false
        var unavailable = 0
        for (material in database.examDao().getMaterialsSnapshot()) {
            val original = Uri.parse(material.uri)
            if (original.scheme != "content" && original.scheme != "file") continue
            val code = courses[material.courseId]
            val copied = code?.let { runCatching { copyMaterial(it, original) }.getOrNull() }
            if (copied == null) unavailable++
            else {
                database.examDao().upsertMaterial(material.copy(uri = copied))
                changed = true
            }
        }
        _unmigratedMaterials.value = unavailable
        return changed
    }

    private fun sourceName(uri: Uri): String {
        resolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) return cursor.getString(0) ?: "material"
        }
        return uri.lastPathSegment ?: "material"
    }

    private fun safeCourseCode(code: String): String = code.replace(Regex("[^A-Za-z0-9_-]"), "_").take(60)
    private fun safeFileName(name: String): String =
        name.filterNot { it == '/' || it == '\\' || it.isISOControl() }.take(100).ifBlank { "material" }
}

internal fun BackupPayload.hasNoUserContent(): Boolean =
    courses.isEmpty() && scheduleRules.isEmpty() && oneOffEvents.isEmpty() &&
        lessonAbsences.isEmpty() && scheduleExceptions.isEmpty() && gradeItems.isEmpty() &&
        gradeScales.isEmpty() && gradeOverrides.isEmpty() && studyTasks.isEmpty() &&
        courseNotes.isEmpty() && examInfo.isEmpty() && examMaterials.isEmpty() &&
        (studentHub == null || studentHub.studies.isEmpty() && studentHub.identity == null && studentHub.displayName.isBlank())
