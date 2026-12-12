package com.appforge.studio.terminal

import android.content.Context
import android.os.ParcelFileDescriptor
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.LocalTextSelectionColors
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.text.selection.TextSelectionColors
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
// APPFORGE_V3_BEGIN:IMPORT
import androidx.compose.runtime.rememberUpdatedState
// APPFORGE_V3_END:IMPORT
import androidx.compose.runtime.setValue
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.appforge.studio.security.SecureAccountStore
import java.security.MessageDigest
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.util.UUID
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

private const val TERMINAL_IME_GEOMETRY_SETTLE_MS =
    160L

private const val OWNER_ACCOUNT_EMAIL_SHA256 =
    "1249d3064d7f482d584f75caf93ea01649f13e4a26d183c4729d2fae5d205589"

private fun normalizedIdentityDigest(
    value: String
): String {
    val clean =
        value
            .trim()
            .lowercase()

    if (clean.isBlank()) {
        return ""
    }

    return MessageDigest
        .getInstance("SHA-256")
        .digest(
            clean.toByteArray(
                Charsets.UTF_8
            )
        )
        .joinToString("") {
            "%02x".format(it)
        }
}

private fun ownerTerminalShortcutsEnabled(
    accountEmail: String
): Boolean =
    normalizedIdentityDigest(
        accountEmail
    ) ==
        OWNER_ACCOUNT_EMAIL_SHA256

internal data class LocalPtyTerminalState(
    val id: String,
    val title: String,
    val workspacePath: String,
    val running: Boolean,
    val starting: Boolean,
    val exitCode: Int?,
    val rows: Int,
    val columns: Int,
    val lastActivatedAt: Long,
    val restored: Boolean,
    val outputRevision: Long,
    val snapshot: AnsiTerminalSnapshot
)

internal data class LocalPtyWorkingDirectoryState(
    val workspacePath: String,
    val workingDirectoryPath: String
)

internal object LocalPtySessionRegistry {
    private data class Record(
        val id: String,
        val title: String,
        val workspace: File,
        var workingDirectory: File,
        val session: LocalInteractivePtySession,
        // APPFORGE_V3_BEGIN:RECORD
        val copyCapture: TerminalPtyCopyCapture =
            TerminalPtyCopyCapture(session.copyProtocolToken),
        // APPFORGE_V3_END:RECORD
        val buffer: AnsiTerminalBuffer,
        var running: Boolean,
        var starting: Boolean,
        var exitCode: Int?,
        var rows: Int,
        var columns: Int,
        var lastActivatedAt: Long,
        var restored: Boolean,
        var outputRevision: Long,
        var pendingOutputChars: Long
    )

    // APPFORGE_V3_BEGIN:REGISTRY_STATE
    private val autoCopyObservers =
        HashMap<String, Pair<Any, (TerminalPtyCopyEvent) -> Unit>>()
    // APPFORGE_V3_END:REGISTRY_STATE
    private val lock = Any()

    /*
     * Lightweight state separated from terminal snapshots.
     * TerminalWorkspaceScreen observes only actual cwd changes,
     * never every PTY output frame.
     */
    private val mutableActiveWorkingDirectory =
        MutableStateFlow<LocalPtyWorkingDirectoryState?>(
            null
        )

    val activeWorkingDirectory:
        StateFlow<LocalPtyWorkingDirectoryState?> =
        mutableActiveWorkingDirectory
            .asStateFlow()

    /*
     * PTY output can arrive in many small chunks during paste/build output.
     * Publishing a full terminal snapshot for every chunk makes Compose
     * rebuild scrollback repeatedly. Coalesce output into short UI frames.
     */
    private val outputPublishScope =
        CoroutineScope(
            SupervisorJob() +
                Dispatchers.Default
        )

    private data class PublishedSnapshot(
        val outputRevision: Long,
        val rows: Int,
        val columns: Int,
        val snapshot: AnsiTerminalSnapshot
    )

    private val pendingOutputPublishes =
        HashSet<String>()

    /*
     * Phase 1:
     * Unchanged PTY sessions reuse their last rendered snapshot.
     * This avoids rebuilding up to 20,000 history lines for every
     * session whenever only one terminal receives output.
     */
    private val publishedSnapshots =
        HashMap<String, PublishedSnapshot>()

    private var activeSessionId:
        String? = null

    private val records =
        LinkedHashMap<String, Record>()
    private val mutableStates =
        MutableStateFlow<List<LocalPtyTerminalState>>(
            emptyList()
        )

    val states:
        StateFlow<List<LocalPtyTerminalState>> =
        mutableStates.asStateFlow()

    @Volatile
    private var initialized = false

    private lateinit var appContext: Context

    fun initialize(context: Context) {
        if (initialized) {
            return
        }

        synchronized(lock) {
            if (initialized) {
                return
            }

            appContext =
                context.applicationContext

            TerminalGitCredentialBridge
                .clearStale(
                    appContext
                )

            restoreLocked()
            initialized = true
            publishLocked()
        }
    }

    fun matching(workspace: File):
        List<LocalPtyTerminalState> {
        val path =
            workspace.canonicalFile.absolutePath

        return states.value
            .filter {
                it.workspacePath == path
            }
    }

    fun ensureSession(
        context: Context,
        workspace: File
    ): String {
        initialize(context)

        val safeWorkspace =
            workspace.canonicalFile

        synchronized(lock) {
            records.values
                .firstOrNull {
                    it.workspace ==
                        safeWorkspace
                }
                ?.let {
                    return it.id
                }
        }

        return createSession(
            context = context,
            workspace = safeWorkspace
        )
    }

    // APPFORGE_V3_BEGIN:REGISTRY_API
    fun observeAutoCopyResult(
        sessionId: String,
        callback: (TerminalPtyCopyEvent) -> Unit
    ): AutoCloseable {
        val token = Any()
        synchronized(lock) {
            if (records.containsKey(sessionId)) {
                records[sessionId]?.copyCapture?.reset()
                autoCopyObservers[sessionId] = token to callback
            }
        }
        return AutoCloseable {
            synchronized(lock) {
                if (autoCopyObservers[sessionId]?.first === token) autoCopyObservers.remove(sessionId)
            }
        }
    }

    fun isAutoCopyResultCurrent(event: TerminalPtyCopyEvent): Boolean =
        synchronized(lock) {
            activeSessionId == event.sessionId &&
                records[event.sessionId]?.let { record ->
                    record.running && record.copyCapture.latestSequence == event.sequence
                } == true
        }

    // APPFORGE_V3_END:REGISTRY_API
    fun createSession(
        context: Context,
        workspace: File,
        title: String? = null
    ): String {
        initialize(context)

        val safeWorkspace =
            workspace.canonicalFile

        require(
            safeWorkspace.isDirectory &&
                safeWorkspace.canRead()
        ) {
            "PTY çalışma alanı geçersiz."
        }

        synchronized(lock) {
            check(
                records.values.count {
                    it.workspace ==
                        safeWorkspace
                } < MAX_LOCAL_PTY_SESSIONS
            ) {
                "En fazla $MAX_LOCAL_PTY_SESSIONS PTY oturumu açılabilir."
            }

            val id =
                UUID.randomUUID()
                    .toString()

            val index =
                nextTerminalIndexLocked(
                    safeWorkspace
                )

            records[id] =
                Record(
                    id = id,
                    title =
                        title
                            ?.trim()
                            ?.take(40)
                            ?.takeIf {
                                it.isNotBlank()
                            }
                            ?: "Terminal $index",
                    workspace =
                        safeWorkspace,
                    workingDirectory =
                        safeWorkspace,
                    session =
                        LocalInteractivePtySession(
                            appContext
                        ),
                    buffer =
                        AnsiTerminalBuffer(
                            initialRows = 24,
                            initialColumns = 80
                        ),
                    running = false,
                    starting = false,
                    exitCode = null,
                    rows = 24,
                    columns = 80,
                    lastActivatedAt =
                        System.currentTimeMillis(),
                    restored = false,
                    outputRevision = 0L,
                    pendingOutputChars = 0L
                )

            persistLocked()
            publishLocked()
            return id
        }
    }

    suspend fun ensureStarted(
        context: Context,
        workspace: File
    ): String {
        /*
         * Registry restore reads persisted PTY snapshots and filesystem
         * metadata. Never perform that work on the Compose/UI dispatcher.
         */
        val id =
            withContext(
                Dispatchers.IO
            ) {
                ensureSession(
                    context,
                    workspace
                )
            }

        val shouldStart =
            synchronized(lock) {
                records[id]
                    ?.let {
                        !it.running &&
                            !it.starting
                    }
                    ?: false
            }

        if (shouldStart) {
            start(id)
        }

        withContext(
            Dispatchers.IO
        ) {
            markActivated(id)
        }

        return id
    }

    suspend fun start(id: String) {
        val record =
            synchronized(lock) {
                val current =
                    records[id]
                        ?: error(
                            "PTY oturumu bulunamadı."
                        )

                check(
                    !current.running &&
                        !current.starting
                ) {
                    "PTY oturumu zaten çalışıyor."
                }

                // APPFORGE_V3_BEGIN:RESET
                current.copyCapture.reset()
                // APPFORGE_V3_END:RESET
                current.starting = true
                current.exitCode = null
                if (!current.restored) {
                    /*
                     * Restart is one logical reset. Keep the AppForge ANSI
                     * buffer and native Termux mirror in sync.
                     */
                    TermuxTerminalMirrorRegistry
                        .reset(id)

                    current.buffer.reset()
                } else {
                    current.buffer.feed(
                        "\n[AppForge] PTY geri yüklendi • yeni shell başlatılıyor.\n"
                    )
                }
                current.outputRevision += 1L
                publishLocked()
                current
            }

        try {
            record.session.start(
                workspace =
                    record.workingDirectory
                        .takeIf {
                            it.isDirectory &&
                                it.canRead()
                        }
                        ?: record.workspace,
                rows = record.rows,
                columns = record.columns,
                onOutput = { chunk ->
                    val safeChunk =
                        TerminalSecretMasker.redact(
                            chunk
                        )

                    // APPFORGE_V3_BEGIN:OUTPUT_EVENT_LOCAL
                    var copyEvents: List<TerminalPtyCopyEvent> = emptyList()
                    var copyObserver: ((TerminalPtyCopyEvent) -> Unit)? = null
                    // APPFORGE_V3_END:OUTPUT_EVENT_LOCAL
                    var shouldMirrorOutput =
                        false

                    synchronized(lock) {
                        val current =
                            records[id]
                                ?: return@synchronized

                        current.buffer.feed(
                            safeChunk
                        )
                        // APPFORGE_V3_BEGIN:OUTPUT_PARSE
                        // Parse OSC before display redaction modifies the marker.
                        // Redact the completed text before sending to the UI.
                        copyObserver = autoCopyObservers[id]?.second
                        // No auto-copy parsing cost when the opt-in is OFF.
                        if (copyObserver != null) {
                            copyEvents = current.copyCapture.feed(chunk).map { completed ->
                                TerminalPtyCopyEvent(
                                    id, completed.sequence,
                                    TerminalSecretMasker.redact(completed.output),
                                    completed.exitCode, completed.reason
                                )
                            }
                        }
                        // APPFORGE_V3_END:OUTPUT_PARSE
                        current.outputRevision += 1L

                        current.pendingOutputChars =
                            TerminalOutputBackpressure
                                .accumulatePendingChars(
                                    current =
                                        current.pendingOutputChars,
                                    additional =
                                        chunk.length
                                )

                        current.session
                            .currentWorkingDirectory()
                            ?.takeIf {
                                it.isDirectory &&
                                    it.canRead()
                            }
                            ?.let { cwd ->
                                if (
                                    current.workingDirectory !=
                                        cwd
                                ) {
                                    current.workingDirectory =
                                        cwd

                                    if (
                                        id ==
                                            activeSessionId
                                    ) {
                                        publishActiveWorkingDirectoryLocked(
                                            current
                                        )
                                    }
                                }
                            }

                        scheduleOutputPublishLocked(
                            id
                        )

                        shouldMirrorOutput =
                            true
                    }

                    if (shouldMirrorOutput) {
                        TermuxTerminalMirrorRegistry
                            .publish(
                                sessionId =
                                    id,
                                text =
                                    safeChunk
                            )
                    }
                    // APPFORGE_V3_BEGIN:NOTIFY
                    copyEvents.forEach { event -> runCatching { copyObserver?.invoke(event) } }
                    // APPFORGE_V3_END:NOTIFY
                },
                onExit = { exitCode ->
                    synchronized(lock) {
                        records[id]?.let {
                            it.running = false
                            it.starting = false
                            it.exitCode =
                                exitCode
                            it.restored = false
                            persistLocked()
                            publishLocked()
                        }
                    }
                }
            )

            synchronized(lock) {
                records[id]?.let {
                    it.starting = false
                    it.running =
                        it.exitCode == null
                    it.restored = false
                    persistLocked()
                    publishLocked()
                }
            }
        } catch (error: Throwable) {
            synchronized(lock) {
                records[id]?.let {
                    it.running = false
                    it.starting = false
                    publishLocked()
                }
            }
            throw error
        }
    }

    suspend fun write(
        id: String,
        text: String
    ) {
        val session =
            synchronized(lock) {
                records[id]
                    ?.takeIf {
                        it.running
                    }
                    ?.session
            }
                ?: return

        // APPFORGE_V3_BEGIN:INTERRUPTION
        if (text.contains('\u0003')) {
            synchronized(lock) { records[id]?.copyCapture?.cancel() }
        }
        // APPFORGE_V3_END:INTERRUPTION
        if (
            text.isEmpty()
        ) {
            return
        }

        val startedAtNanos =
            System.nanoTime()

        try {
            /*
             * Large terminal pastes are streamed to the PTY in bounded
             * chunks instead of one huge write.
             *
             * This keeps long code/script pastes stable while preserving
             * byte order, newlines and bracketed-paste framing.
             */
            for (
                chunk in
                localPtyInputWriteChunks(
                    text
                )
            ) {
                session.write(
                    chunk
                )
            }
        } finally {
            TerminalPerformanceMetrics
                .recordInputWrite(
                    System.nanoTime() -
                        startedAtNanos
                )
        }
    }

    suspend fun sendControlC(id: String) {
        write(id, "\u0003")
    }

    suspend fun resize(
        id: String,
        rows: Int,
        columns: Int
    ) {
        val safeRows =
            rows.coerceIn(8, 80)
        val safeColumns =
            columns.coerceIn(20, 240)

        val session =
            synchronized(lock) {
                val current =
                    records[id]
                        ?: return

                if (
                    current.rows ==
                        safeRows &&
                    current.columns ==
                        safeColumns
                ) {
                    return
                }

                current.rows =
                    safeRows
                current.columns =
                    safeColumns
                current.buffer.resize(
                    safeRows,
                    safeColumns
                )
                persistLocked()
                publishLocked()

                current.session
                    .takeIf {
                        current.running
                    }
            }

        session?.resize(
            safeRows,
            safeColumns
        )
    }

    private fun publishActiveWorkingDirectoryLocked(
        record: Record?
    ) {
        val next =
            record?.let {
                LocalPtyWorkingDirectoryState(
                    workspacePath =
                        it.workspace.absolutePath,
                    workingDirectoryPath =
                        it.workingDirectory.absolutePath
                )
            }

        if (
            mutableActiveWorkingDirectory.value !=
                next
        ) {
            mutableActiveWorkingDirectory.value =
                next
        }
    }

    fun markActivated(id: String) {
        synchronized(lock) {
            activeSessionId =
                id

            records[id]?.let {
                it.lastActivatedAt =
                    System.currentTimeMillis()

                it.session
                    .currentWorkingDirectory()
                    ?.takeIf { cwd ->
                        cwd.isDirectory &&
                            cwd.canRead()
                    }
                    ?.let { cwd ->
                        it.workingDirectory =
                            cwd
                    }

                publishActiveWorkingDirectoryLocked(
                    it
                )

                persistLocked()
                publishLocked()
            }
        }
    }

    fun terminate(id: String) {
        synchronized(lock) {
            records[id]
                ?.session
                ?.terminate()
        }
    }

    fun closeSession(id: String) {
        val removed =
            synchronized(lock) {
                val current =
                    records.remove(id)

                // APPFORGE_V3_BEGIN:SESSION_REMOVE
                autoCopyObservers.remove(id)
                // APPFORGE_V3_END:SESSION_REMOVE
                pendingOutputPublishes
                    .remove(id)

                publishedSnapshots
                    .remove(id)

                if (
                    activeSessionId ==
                        id
                ) {
                    activeSessionId =
                        null

                    mutableActiveWorkingDirectory.value =
                        null
                }

                persistLocked()
                publishLocked()

                current
            }

        removed?.session?.close()

        TermuxTerminalMirrorControllerRegistry
            .release(id)
    }

    fun closeAllForAccountSwitch() {
        if (!initialized) {
            return
        }

        val removed =
            synchronized(lock) {
                /*
                 * accountScope() hâlâ ÇIKILAN AppForge
                 * hesabını gösterirken oturumları kaydet.
                 */
                records.values
                    .forEach { record ->
                        record.session
                            .currentWorkingDirectory()
                            ?.takeIf {
                                it.isDirectory &&
                                    it.canRead()
                            }
                            ?.let {
                                record.workingDirectory =
                                    it
                            }
                    }

                persistLocked()

                val snapshot =
                    records.values
                        .toList()

                /*
                 * Yeni hesap RAM'de eski hesabın
                 * oturumlarını kesinlikle göremez.
                 */
                records.clear()

                pendingOutputPublishes
                    .clear()

                publishedSnapshots
                    .clear()

                activeSessionId =
                    null

                mutableActiveWorkingDirectory.value =
                    null

                publishLocked()

                snapshot
            }

        /*
         * Canlı shell işlemi ve geçici Git credential
         * lease'i hesaplar arasında taşınmaz.
         */
        removed.forEach {
            it.session.close()

            TermuxTerminalMirrorControllerRegistry
                .release(
                    it.id
                )
        }

        TerminalGitCredentialBridge
            .clearStale(
                appContext
            )
    }

    fun reloadForActiveAccount(
        context: Context
    ) {
        /*
         * Terminal daha önce hiç açılmadıysa initialize()
         * doğrudan yeni aktif hesabın kasasını yükler.
         */
        if (!initialized) {
            initialize(
                context
            )
            return
        }

        val removed =
            synchronized(lock) {
                val snapshot =
                    records.values
                        .toList()

                records.clear()

                pendingOutputPublishes
                    .clear()

                publishedSnapshots
                    .clear()

                activeSessionId =
                    null

                mutableActiveWorkingDirectory.value =
                    null

                /*
                 * SecureAccountStore artık yeni AppForge
                 * hesabının namespace'ini kullanıyor.
                 */
                restoreLocked()

                publishLocked()

                snapshot
            }

        /*
         * Savunma amaçlı: beklenmedik çalışan eski
         * process kaldıysa kapat.
         */
        removed.forEach {
            it.session.close()

            TermuxTerminalMirrorControllerRegistry
                .release(
                    it.id
                )
        }

        TerminalGitCredentialBridge
            .clearStale(
                appContext
            )
    }

    suspend fun sendCommand(
        context: Context,
        workspace: File,
        command: String
    ) {
        val id =
            ensureStarted(
                context,
                workspace
            )

        write(
            id,
            command
                .trimEnd('\r', '\n') +
                "\r"
        )
    }

    fun clearBuffer(id: String) {
        synchronized(lock) {
            records[id]?.let { record ->
                record.buffer.clear()
                record.outputRevision += 1L
                persistLocked()
                publishLocked()
            }
        }
    }

    fun persistNow() {
        if (!initialized) return

        synchronized(lock) {
            records.values.forEach { record ->
                record.session
                    .currentWorkingDirectory()
                    ?.takeIf {
                        it.isDirectory && it.canRead()
                    }
                    ?.let {
                        record.workingDirectory = it
                    }
            }
            persistLocked()
        }
    }

    private fun restoreLocked() {
        val raw =
            SecureAccountStore
                .loadTerminalSessionState(
                    appContext
                )
                ?: migrateLegacyTerminalState()
                ?: return

        val array =
            runCatching { JSONArray(raw) }
                .getOrNull()
                ?: return

        for (index in 0 until minOf(array.length(), MAX_LOCAL_PTY_SESSIONS)) {
            val item =
                array.optJSONObject(index)
                    ?: continue

            val id =
                item.optString("id")
                    .takeIf {
                        runCatching { UUID.fromString(it) }.isSuccess
                    }
                    ?: continue

            val workspace =
                runCatching {
                    File(item.optString("workspace"))
                        .canonicalFile
                }.getOrNull()
                    ?.takeIf {
                        it.isDirectory && it.canRead()
                    }
                    ?: continue

            val cwd =
                runCatching {
                    File(item.optString("cwd", workspace.absolutePath))
                        .canonicalFile
                }.getOrNull()
                    ?.takeIf {
                        it.isDirectory && it.canRead()
                    }
                    ?: workspace

            val rows =
                item.optInt("rows", 24)
                    .coerceIn(8, 80)
            val columns =
                item.optInt("columns", 80)
                    .coerceIn(20, 240)
            val buffer =
                AnsiTerminalBuffer(
                    initialRows = rows,
                    initialColumns = columns
                )

            item.optString("snapshot")
                .takeIf { it.isNotBlank() }
                ?.takeLast(
                    MAX_PERSISTED_SNAPSHOT_CHARS
                )
                ?.let { persistedSnapshot ->
                    /*
                     * Persisted snapshots are plain text and therefore use LF.
                     *
                     * A real PTY normally emits CRLF for terminal line breaks.
                     * Feeding LF alone advances the row but preserves the
                     * current column, making restored lines appear diagonally.
                     *
                     * Normalize only persisted plain text here. Live PTY bytes
                     * continue through the normal ANSI parser unchanged.
                     */
                    buffer.feed(
                        persistedSnapshot
                            .replace(
                                "\r\n",
                                "\n"
                            )
                            .replace(
                                "\r",
                                "\n"
                            )
                            .replace(
                                "\n",
                                "\r\n"
                            )
                    )
                }

            records[id] =
                Record(
                    id = id,
                    title =
                        item.optString("title", "Terminal 1")
                            .trim()
                            .take(40)
                            .ifBlank { "Terminal 1" },
                    workspace = workspace,
                    workingDirectory = cwd,
                    session =
                        LocalInteractivePtySession(appContext),
                    buffer = buffer,
                    running = false,
                    starting = false,
                    exitCode = null,
                    rows = rows,
                    columns = columns,
                    lastActivatedAt =
                        item.optLong("lastActive", 0L)
                            .coerceAtLeast(0L),
                    restored = true,
                    outputRevision = 1L,
                    pendingOutputChars = 0L
                )
        }
    }

    private fun persistLocked() {
        if (!::appContext.isInitialized) return

        val array = JSONArray()
        records.values
            .take(MAX_LOCAL_PTY_SESSIONS)
            .forEach { record ->
                val snapshot =
                    record.buffer
                        .snapshot()
                        .plainText()
                        .takeLast(MAX_PERSISTED_SNAPSHOT_CHARS)

                array.put(
                    JSONObject()
                        .put("id", record.id)
                        .put("title", record.title)
                        .put("workspace", record.workspace.absolutePath)
                        .put("cwd", record.workingDirectory.absolutePath)
                        .put("rows", record.rows)
                        .put("columns", record.columns)
                        .put("lastActive", record.lastActivatedAt)
                        .put("snapshot", snapshot)
                )
            }

        SecureAccountStore
            .saveTerminalSessionState(
                appContext,
                array.toString()
            )
    }

    private fun migrateLegacyTerminalState():
        String? {

        val legacyPrefs =
            appContext
                .getSharedPreferences(
                    PREFS_NAME,
                    Context.MODE_PRIVATE
                )

        val legacy =
            legacyPrefs
                .getString(
                    KEY_SESSIONS,
                    null
                )
                ?.trim()
                ?.takeIf {
                    it.isNotBlank() &&
                        it != "[]"
                }

        /*
         * Boş/eski preference anahtarını da kaldır.
         */
        if (legacy == null) {
            legacyPrefs
                .edit()
                .remove(
                    KEY_SESSIONS
                )
                .apply()

            return null
        }

        SecureAccountStore
            .saveTerminalSessionState(
                appContext,
                legacy
            )

        /*
         * Şifreli yazım başarıyla tamamlandıktan sonra
         * plaintext kopyayı cihazdan kaldır.
         */
        legacyPrefs
            .edit()
            .remove(
                KEY_SESSIONS
            )
            .apply()

        return legacy
    }

    private fun nextTerminalIndexLocked(
        workspace: File
    ): Int {
        val used =
            records.values
                .filter { it.workspace == workspace }
                .mapNotNull { record ->
                    Regex("^Terminal (\\d+)$")
                        .matchEntire(record.title)
                        ?.groupValues
                        ?.getOrNull(1)
                        ?.toIntOrNull()
                }
                .toSet()

        /*
         * Reuse the lowest available terminal number.
         *
         * Example:
         * Terminal 1 closed while Terminal 2 exists -> next = Terminal 1.
         * All sessions closed -> next = Terminal 1.
         */
        return (1..MAX_LOCAL_PTY_SESSIONS)
            .firstOrNull {
                it !in used
            }
            ?: (
                (used.maxOrNull() ?: 0) +
                    1
                )
    }

    private fun scheduleOutputPublishLocked(
        id: String
    ) {
        if (
            !pendingOutputPublishes.add(
                id
            )
        ) {
            return
        }

        /*
         * Always start with the lowest latency allowed for the
         * session class. When the timer wakes, accumulated output
         * determines whether publication should be deferred a little
         * longer. No PTY data is removed or skipped.
         */
        val initialDelayMillis =
            if (
                id ==
                    activeSessionId
            ) {
                TerminalOutputBackpressure
                    .ACTIVE_NORMAL_DELAY_MS
            } else {
                TerminalOutputBackpressure
                    .BACKGROUND_NORMAL_DELAY_MS
            }

        outputPublishScope.launch {
            var elapsedDelayMillis =
                initialDelayMillis

            delay(
                initialDelayMillis
            )

            while (true) {
                val targetDelayMillis =
                    synchronized(lock) {
                        records[id]
                            ?.let { record ->
                                TerminalOutputBackpressure
                                    .targetPublishDelayMillis(
                                        active =
                                            id ==
                                                activeSessionId,
                                        pendingChars =
                                            record
                                                .pendingOutputChars
                                    )
                            }
                    }
                        ?: return@launch

                val remainingDelayMillis =
                    (
                        targetDelayMillis -
                            elapsedDelayMillis
                        )
                        .coerceAtLeast(0L)

                if (
                    remainingDelayMillis ==
                        0L
                ) {
                    break
                }

                delay(
                    remainingDelayMillis
                )

                elapsedDelayMillis +=
                    remainingDelayMillis
            }

            synchronized(lock) {
                pendingOutputPublishes
                    .remove(id)

                records[id]
                    ?.let { record ->
                        /*
                         * Reset only the pressure counter. Terminal
                         * content itself remains in AnsiTerminalBuffer.
                         */
                        record.pendingOutputChars =
                            0L

                        publishLocked()
                    }
            }
        }
    }


    private fun publishLocked() {
        val startedAtNanos =
            System.nanoTime()

        var snapshotBuildCount =
            0

        var snapshotReuseCount =
            0

        mutableStates.value =
            records.values
                .map { record ->
                    val cached =
                        publishedSnapshots[
                            record.id
                        ]

                    val snapshot =
                        if (
                            cached != null &&
                            cached.outputRevision ==
                                record.outputRevision &&
                            cached.rows ==
                                record.rows &&
                            cached.columns ==
                                record.columns
                        ) {
                            snapshotReuseCount +=
                                1

                            cached.snapshot
                        } else {
                            snapshotBuildCount +=
                                1

                            record.buffer
                                .snapshot(
                                    maxHistoryLines =
                                        MAX_RENDERED_PTY_HISTORY_LINES
                                )
                                .also { fresh ->
                                    publishedSnapshots[
                                        record.id
                                    ] =
                                        PublishedSnapshot(
                                            outputRevision =
                                                record.outputRevision,
                                            rows =
                                                record.rows,
                                            columns =
                                                record.columns,
                                            snapshot =
                                                fresh
                                        )
                                }
                        }

                    LocalPtyTerminalState(
                        id = record.id,
                        title = record.title,
                        workspacePath =
                            record.workspace.absolutePath,
                        running = record.running,
                        starting = record.starting,
                        exitCode = record.exitCode,
                        rows = record.rows,
                        columns = record.columns,
                        lastActivatedAt =
                            record.lastActivatedAt,
                        restored = record.restored,
                        outputRevision =
                            record.outputRevision,
                        snapshot = snapshot
                    )
                }

        TerminalPerformanceMetrics
            .recordPublish(
                snapshotBuildCount =
                    snapshotBuildCount,
                snapshotReuseCount =
                    snapshotReuseCount,
                durationNanos =
                    System.nanoTime() -
                        startedAtNanos
            )
    }

    /*
     * Future Test Lab / diagnostic UI can query this without touching
     * the PTY or Compose state.
     */
    internal fun performanceSnapshot():
        TerminalPerformanceSnapshot =
        TerminalPerformanceMetrics
            .snapshot()


    private const val MAX_LOCAL_PTY_SESSIONS = 6


    private const val MAX_RENDERED_PTY_HISTORY_LINES =
        5_000
    /*
     * Output publication cadence is controlled by
     * TerminalOutputBackpressure.
     */

    private const val MAX_PERSISTED_SNAPSHOT_CHARS = 12_288
    private const val PREFS_NAME = "appforge_local_pty_sessions"
    private const val KEY_SESSIONS = "session_descriptors_v2"
}

private class LocalInteractivePtySession(
    context: Context
) : AutoCloseable {
    private val appContext =
        context.applicationContext

    private val scope =
        CoroutineScope(
            SupervisorJob() +
                Dispatchers.IO
        )

    private val running =
        AtomicBoolean(false)

    /*
     * True only while this session owns the native PTY process and
     * its input/output/control descriptors. AtomicBoolean makes
     * cleanup idempotent when close() races with the waiter.
     */
    private val resourcesTracked =
        AtomicBoolean(false)

    @Volatile
    private var process: AppForgePtyProcess? =
        null

    private val startupGate = PtyStartupGate()
    // Separate ownership/descriptor transition from slow preparation and IO.
    private val lifecycleLock = Any()

    @Volatile
    private var linuxMode =
        false

    private val workingDirectoryTracker =
        TerminalWorkingDirectoryTracker()
    // APPFORGE_V3_BEGIN:TOKEN
    val copyProtocolToken: String = UUID.randomUUID().toString().replace("-", "")
    // APPFORGE_V3_END:TOKEN

    @Volatile
    private var linuxRootfs:
        File? = null

    @Volatile
    private var linuxWorkspace:
        File? = null

    @Volatile
    private var trackedLinuxWorkingDirectory:
        File? = null

    private var gitCredentialLease:
        TerminalGitCredentialLease? =
        null

    private var inputDescriptor:
        ParcelFileDescriptor? =
        null

    private var outputDescriptor:
        ParcelFileDescriptor? =
        null

    private var controlDescriptor:
        ParcelFileDescriptor? =
        null

    private var inputStream:
        FileInputStream? =
        null

    private var outputStream:
        FileOutputStream? =
        null

    private var readerJob: Job? =
        null

    private var waiterJob: Job? =
        null

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    suspend fun start(
        workspace: File,
        rows: Int,
        columns: Int,
        onOutput: (String) -> Unit,
        onExit: (Int) -> Unit
    ) {
        synchronized(lifecycleLock) {
            check(!running.get()){"PTY already running"}
            startupGate.begin()
            check(running.compareAndSet(false,true))
        }

        var pending:AppForgePtyProcess?=null
        var adopted=0
        var handedOff=false
        try {
            withContext(Dispatchers.IO) {
                val runtimeManager =
                    AndroidLinuxRuntimeManager(
                        appContext
                    )

                val runtimeStatus =
                    runtimeManager.inspect(
                        LinuxDistribution.UBUNTU
                    )

                val linuxRootfs =
                    if (runtimeStatus.ready) {
                        runtimeManager
                            .requireReadyRootfs(
                                LinuxDistribution.UBUNTU
                            )
                    } else {
                        null
                    }

                /*
                 * SECURITY:
                 * Logged-in accounts must never fall back to the shared
                 * Android host shell. A new account waits for its own
                 * isolated Linux rootfs instead.
                 */
                if (
                    SecureAccountStore
                        .loadSession(
                            appContext
                        ) != null &&
                    linuxRootfs == null
                ) {
                    error(
                        "Hesaba özel Linux terminal ortamı henüz hazır değil."
                    )
                }

                val spawned =
                    if (linuxRootfs != null) {
                        linuxMode = true

                        this@LocalInteractivePtySession
                            .linuxRootfs =
                            linuxRootfs.canonicalFile

                        linuxWorkspace =
                            workspace.canonicalFile

                        trackedLinuxWorkingDirectory =
                            workspace.canonicalFile

                        workingDirectoryTracker.reset()

                        TerminalStandaloneDeveloperBootstrap
                            .install(
                                appContext,
                                linuxRootfs
                            )

                        closeGitCredentialLease()

                        val credentialLease =
                            TerminalGitCredentialBridge
                                .prepare(
                                    appContext
                                )

                        gitCredentialLease =
                            credentialLease

                        val launcher =
                            PackagedLinuxEngine(
                                appContext
                            ).requireLauncher()

                        val runtimeTemp =
                            File(
                                linuxRootfs.parentFile
                                    ?: linuxRootfs,
                                "proroot-tmp"
                            ).apply {
                                mkdirs()
                            }

                        val environment =
                            mutableMapOf(
                                "PROROOT_TMP_DIR" to
                                    runtimeTemp.absolutePath,
                                "HOME" to "/root",
                                "PROMPT_COMMAND" to
                                    APPFORGE_CWD_PROMPT_COMMAND,
                                "TERM" to
                                    "xterm-256color",
                                "COLORTERM" to
                                    "truecolor",
                                "LANG" to
                                    "C.UTF-8",
                                "PATH" to
                                    "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
                            ).apply {
                                if (
                                    credentialLease !=
                                        null
                                ) {
                                    put(
                                        "GIT_ASKPASS",
                                        APPFORGE_GIT_ASKPASS_GUEST_PATH
                                    )
                                    put(
                                        "GIT_TERMINAL_PROMPT",
                                        "0"
                                    )

                                    /*
                                     * Never persist plaintext Git credentials
                                     * through a configured credential helper.
                                     * The AppForge Keystore-backed bridge owns
                                     * this PTY session's temporary credential.
                                     */
                                    put(
                                        "GIT_CONFIG_COUNT",
                                        "1"
                                    )
                                    put(
                                        "GIT_CONFIG_KEY_0",
                                        "credential.helper"
                                    )
                                    put(
                                        "GIT_CONFIG_VALUE_0",
                                        ""
                                    )
                                }
                            }

                        // APPFORGE_V3_BEGIN:BASH_HOOK
                        // Only Bash interprets PS0 and PROMPT_COMMAND. Non-Bash skips auto-copy.
                        environment["PS0"] =
                            "\\e]777;afcopy-begin=$copyProtocolToken\\a"
                        environment["PROMPT_COMMAND"] =
                            "__af_exit=\$?; if [ -n \"\$(jobs -pr)\" ]; then __af_exit=bg; fi; " +
                                "printf '\\033]777;afcopy-end=$copyProtocolToken;%s\\007' " +
                                "\"\$__af_exit\"; " + APPFORGE_CWD_PROMPT_COMMAND

                        // APPFORGE_V3_END:BASH_HOOK
                        AppForgePtyBridge.spawn(
                            executable =
                                launcher.absolutePath,
                            arguments =
                                ProrootPinnedRuntime
                                    .buildInteractiveShellArguments(
                                        rootfs =
                                            linuxRootfs,
                                        workspace =
                                            workspace,
                                        githubCredentialFile =
                                            credentialLease
                                                ?.credentialFile
                                    ),
                            environment =
                                environment,
                            workingDirectory =
                                appContext.filesDir
                                    .canonicalPath,
                            rows = rows,
                            columns = columns
                        )
                    } else {
                        linuxMode = false
                        this@LocalInteractivePtySession
                            .linuxRootfs =
                            null
                        this@LocalInteractivePtySession
                            .linuxWorkspace =
                            null
                        this@LocalInteractivePtySession
                            .trackedLinuxWorkingDirectory =
                            null
                        workingDirectoryTracker.reset()

                        closeGitCredentialLease()

                        val tmp =
                            File(
                                appContext.filesDir,
                                "terminal/pty-tmp"
                            ).apply {
                                mkdirs()
                            }

                        AppForgePtyBridge.spawn(
                            executable =
                                "/system/bin/sh",
                            arguments =
                                listOf("-i"),
                            environment =
                                mapOf(
                                    "HOME" to
                                        workspace.absolutePath,
                                    "TMPDIR" to
                                        tmp.absolutePath,
                                    "PATH" to
                                        "/system/bin:/system/xbin:/product/bin:/vendor/bin",
                                    "TERM" to
                                        "xterm-256color",
                                    "COLORTERM" to
                                        "truecolor",
                                    "LANG" to
                                        "C.UTF-8",
                                    "PS1" to
                                        "\$ "
                                ),
                            workingDirectory =
                                workspace.absolutePath,
                            rows = rows,
                            columns = columns
                        )
                    }

                pending=spawned
                synchronized(lifecycleLock) {
                startupGate.requireHandoff()
                process = spawned

                if (
                    resourcesTracked
                        .compareAndSet(
                            false,
                            true
                        )
                ) {
                    TerminalPerformanceMetrics
                        .onPtySpawned()
                }

                inputDescriptor =
                    ParcelFileDescriptor
                        .adoptFd(
                            spawned.inputFd
                        )
                adopted=1

                outputDescriptor =
                    ParcelFileDescriptor
                        .adoptFd(
                            spawned.outputFd
                        )
                adopted=2

                controlDescriptor =
                    ParcelFileDescriptor
                        .adoptFd(
                            spawned.controlFd
                        )
                adopted=3

                inputStream =
                    ParcelFileDescriptor
                        .AutoCloseInputStream(
                            requireNotNull(
                                inputDescriptor
                            )
                        )
                inputDescriptor = null

                outputStream =
                    ParcelFileDescriptor
                        .AutoCloseOutputStream(
                            requireNotNull(
                                outputDescriptor
                            )
                        )
                outputDescriptor = null

                val input =
                    requireNotNull(
                        inputStream
                    )

                readerJob =
                    scope.launch {
                        runCatching {
                            InputStreamReader(
                                input,
                                Charsets.UTF_8
                            ).use { reader ->
                                val buffer =
                                    CharArray(8_192)

                                while (running.get() && process===spawned) {
                                    val count =
                                        reader.read(buffer)

                                    if (count < 0) break

                                    if (count > 0) {
                                        val chunk =
                                            String(
                                                buffer,
                                                0,
                                                count
                                            )

                                        if (linuxMode) {
                                            workingDirectoryTracker
                                                .feed(
                                                    chunk
                                                )
                                                ?.let { guestPath ->
                                                    val rootfs =
                                                        linuxRootfs

                                                    val mountedWorkspace =
                                                        linuxWorkspace

                                                    if (
                                                        rootfs != null &&
                                                        mountedWorkspace !=
                                                            null
                                                    ) {
                                                        TerminalWorkingDirectoryResolver
                                                            .resolveLinuxGuestDirectory(
                                                                rootfs =
                                                                    rootfs,
                                                                workspace =
                                                                    mountedWorkspace,
                                                                guestPath =
                                                                    guestPath
                                                            )
                                                            ?.let { resolved ->
                                                                trackedLinuxWorkingDirectory =
                                                                    resolved
                                                            }
                                                    }
                                                }
                                        }

                                        /*
                                         * The ANSI buffer already consumes OSC
                                         * sequences invisibly, so this marker does
                                         * not appear in terminal output.
                                         */
                                        onOutput(
                                            chunk
                                        )
                                    }
                                }
                            }
                        }.onFailure {
                            /*
                             * close() first marks the session inactive, so descriptor-close
                             * errors during normal shutdown are ignored. An unexpected reader
                             * failure while active terminates the PTY and lets waiterJob own
                             * the final cleanup/onExit path.
                             */
                            if (running.get() && process===spawned) {
                                AppForgePtyBridge.terminate(spawned)
                            }
                        }
                    }

                waiterJob =
                    scope.launch(start=kotlinx.coroutines.CoroutineStart.ATOMIC) {
                        val exitCode =
                            AppForgePtyBridge
                                .waitFor(
                                    spawned
                                )

                        val shouldNotifyExit=synchronized(lifecycleLock) {
                            if(process!==spawned)false
                            else {
                                val notify=running.getAndSet(false)
                                closeDescriptors()
                                closeGitCredentialLease()
                                notify
                            }
                        }
                        if (shouldNotifyExit) {
                            onExit(exitCode)
                        }
                    }
                handedOff=true
                startupGate.handoff()
                }
            }
        } catch (error: Throwable) {
            synchronized(lifecycleLock){
                if(!handedOff){
                    pending?.let{AppForgePtyBridge.abortStartup(it,adopted)}
                    running.set(false)
                    closeDescriptors()
                    closeGitCredentialLease()
                }else if(process===pending){
                    // The waiter owns final reaping even if withContext
                    // delivers cancellation after successful handoff.
                    pending?.let{AppForgePtyBridge.terminate(it)}
                }
            }
            throw error
        } finally {
            synchronized(lifecycleLock){startupGate.finish()}
        }
    }

    suspend fun write(text: String) {
        if (
            text.isEmpty() ||
            !running.get()
        ) {
            return
        }

        withContext(Dispatchers.IO) {
            synchronized(this@LocalInteractivePtySession) {
                val stream =
                    outputStream
                        ?: return@synchronized

                stream.write(
                    text.toByteArray(
                        Charsets.UTF_8
                    )
                )
                stream.flush()
            }
        }
    }

    suspend fun resize(
        rows: Int,
        columns: Int
    ): Boolean =
        withContext(Dispatchers.IO) {
            synchronized(lifecycleLock){
                val descriptor =
                    controlDescriptor
                        ?: return@synchronized false

                AppForgePtyBridge.resize(
                    controlFd = descriptor.fd,
                    rows = rows,
                    columns = columns
                )
            }
        }

    fun currentWorkingDirectory(): File? {
        if (linuxMode) {
            return trackedLinuxWorkingDirectory
        }

        val pid = process?.processId
            ?: return null

        return runCatching {
            File("/proc/$pid/cwd")
                .canonicalFile
        }.getOrNull()
    }

    fun terminate() {
        synchronized(lifecycleLock){
            startupGate.requestStop()
            process?.let{AppForgePtyBridge.terminate(it)}
        }
    }

    override fun close() {
        synchronized(lifecycleLock){
            startupGate.close()
            if (running.getAndSet(false)) {
                terminate()
            }

            readerJob?.cancel()
            // Never cancel the sole native reaper before it starts.
            readerJob = null
            waiterJob = null

            closeDescriptors()
            closeGitCredentialLease()
            scope.cancel()
        }
    }

    @Synchronized
    private fun closeGitCredentialLease() {
        runCatching {
            gitCredentialLease
                ?.close()
        }

        gitCredentialLease =
            null
    }

    @Synchronized
    private fun closeDescriptors() {
        runCatching {
            inputStream?.close()
        }
        inputStream = null

        runCatching {
            outputStream?.close()
        }
        outputStream = null

        runCatching {
            inputDescriptor?.close()
        }
        inputDescriptor = null

        runCatching {
            outputDescriptor?.close()
        }
        outputDescriptor = null

        runCatching {
            controlDescriptor?.close()
        }
        controlDescriptor = null

        if (
            resourcesTracked
                .getAndSet(false)
        ) {
            TerminalPerformanceMetrics
                .onPtyResourcesReleased()
        }

        process = null
        linuxMode = false
        linuxRootfs = null
        linuxWorkspace = null
        trackedLinuxWorkingDirectory =
            null
        workingDirectoryTracker.reset()
    }
}

@Suppress("UNUSED_PARAMETER")
@Composable
internal fun LocalPtyTerminalPanel(
    sessions: List<TerminalSessionState>,
    activeSession: TerminalSessionState,
    workspaceRoot: File,
    accountEmail: String,
    onSelectSession: (String) -> Unit,
    onNewSession: () -> Unit,
    onCloseSession: (String) -> Unit,
    onRunCommand: (String) -> Unit,
    onCancel: () -> Unit,
    onHistoryIndex: (Int) -> Unit,
    // APPFORGE_V3_BEGIN:UI_PARAM
    ptyAutoCopyEnabled: Boolean = false,
    onPtyAutoCopyCompleted: (TerminalPtyCopyEvent) -> Unit = {},
    // APPFORGE_V3_END:UI_PARAM
    onCopyContextInvalidated: () -> Unit = {}
) {
    val context =
        LocalContext.current

    val scope =
        rememberCoroutineScope()

    val ownerQuickActionsEnabled =
        remember(
            accountEmail
        ) {
            ownerTerminalShortcutsEnabled(
                accountEmail
            )
        }

    val allStates by
        LocalPtySessionRegistry.states
            .collectAsState()

    var activePtyId by
        remember(
            workspaceRoot.absolutePath
        ) {
            mutableStateOf<String?>(null)
        }

    var message by
        remember(
            workspaceRoot.absolutePath
        ) {
            mutableStateOf<String?>(null)
        }

    var creatingPtySession by
        remember(
            workspaceRoot.absolutePath
        ) {
            mutableStateOf(false)
        }

    val initialUxPreferences =
        remember(context.applicationContext) {
            TerminalUxPreferences.load(
                context.applicationContext
            )
        }

    var terminalFontSizeSp by
        remember(workspaceRoot.absolutePath) {
            mutableStateOf(
                initialUxPreferences.fontSizeSp
            )
        }

    val environmentState by
        TerminalDevelopmentEnvironmentCoordinator
            .state
            .collectAsState()

    LaunchedEffect(
        context.applicationContext,
        workspaceRoot.absolutePath
    ) {
        TerminalDevelopmentEnvironmentCoordinator
            .ensure(
                context.applicationContext,
                workspaceRoot
            )
    }

    LaunchedEffect(
        environmentState.phase,
        workspaceRoot.absolutePath,
        accountEmail
    ) {
        if (
            environmentState.phase ==
                TerminalEnvironmentPhase.READY
        ) {
            runCatching {
                LocalPtySessionRegistry
                    .ensureStarted(
                        context.applicationContext,
                        workspaceRoot
                    )
            }.onSuccess {
                onCopyContextInvalidated()
                if (
                    activePtyId == null
                ) {
                    activePtyId = it
                }
                message = null
            }.onFailure {
                message =
                    "Terminal başlatılamadı. Tekrar deneyin."
            }
        }
    }

    LaunchedEffect(
        terminalFontSizeSp
    ) {
        delay(
            FONT_PERSIST_DEBOUNCE_MS
        )

        TerminalUxPreferences
            .saveFontSize(
                context.applicationContext,
                terminalFontSizeSp
            )
    }

    if (
        environmentState.phase !=
            TerminalEnvironmentPhase.READY
    ) {
        TermuxEnvironmentGate(
            state = environmentState,
            onRetry = {
                TerminalDevelopmentEnvironmentCoordinator
                    .retry(
                        context.applicationContext,
                        workspaceRoot
                    )
            }
        )
        return
    }

    val workspacePath =
        remember(
            workspaceRoot.absolutePath
        ) {
            workspaceRoot
                .canonicalFile
                .absolutePath
        }

    val ptySessions =
        allStates
            .filter {
                it.workspacePath ==
                    workspacePath
            }

    LaunchedEffect(
        ptySessions.map {
            it.id
        }
    ) {
        if (
            activePtyId == null ||
            ptySessions.none {
                it.id == activePtyId
            }
        ) {
            onCopyContextInvalidated()
            activePtyId =
                ptySessions
                    .firstOrNull()
                    ?.id
        }
    }

    val active =
        ptySessions
            .firstOrNull {
                it.id == activePtyId
            }
    // APPFORGE_V3_BEGIN:UI_OBSERVER

    val currentAutoCopyCallback by rememberUpdatedState(onPtyAutoCopyCompleted)
    androidx.compose.runtime.DisposableEffect(activePtyId, workspacePath, ptyAutoCopyEnabled) {
        val subscription = activePtyId?.takeIf { ptyAutoCopyEnabled }?.let { id ->
            LocalPtySessionRegistry.observeAutoCopyResult(id) { event ->
                scope.launch(Dispatchers.Main.immediate) {
                    currentAutoCopyCallback(event)
                }
            }
        }
        onDispose { subscription?.close() }
    }
    // APPFORGE_V3_END:UI_OBSERVER

    var terminalCopyMode by
        remember(activePtyId) {
            mutableStateOf(false)
        }

    /*
     * Accessory keys bypass the hidden IME field and write directly
     * to the PTY. Track those writes so stale composition/paste state
     * can be cleared before the next interactive prompt input.
     */
    var directInputRevision by
        remember(activePtyId) {
            mutableStateOf(0L)
        }

    /*
     * Keep PTY scroll padding independent from the keyboard. The outer terminal
     * column consumes only the bottom IME inset instead. This supports devices
     * where the keyboard overlays the app while avoiding the old manual
     * full-IME translation of the accessory row.
     */
    val accessoryReservePx =
        0

    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .windowInsetsPadding(
                    WindowInsets.ime.only(
                        WindowInsetsSides.Bottom
                    )
                )
                .padding(10.dp),
        verticalArrangement =
            Arrangement.spacedBy(8.dp)
    ) {
        Row(
            modifier =
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(
                        rememberScrollState()
                    ),
            horizontalArrangement =
                Arrangement.spacedBy(6.dp),
            verticalAlignment =
                Alignment.CenterVertically
        ) {
            ptySessions.forEach { session ->
                val selected =
                    session.id ==
                        activePtyId

                val closeThisSession: () -> Unit = {
                    val closing =
                        session.id

                    LocalPtySessionRegistry
                        .closeSession(
                            closing
                        )

                    if (
                        activePtyId ==
                            closing
                    ) {
                        onCopyContextInvalidated()
                        activePtyId =
                            ptySessions
                                .firstOrNull {
                                    it.id != closing
                                }
                                ?.id
                    }
                }

                if (selected) {
                    Button(
                        onClick = {
                            onCopyContextInvalidated()
                            activePtyId =
                                session.id
                            LocalPtySessionRegistry
                                .markActivated(
                                    session.id
                                )
                        }
                    ) {
                        Row(
                            verticalAlignment =
                                Alignment.CenterVertically
                        ) {
                            Text(
                                session.title,
                                fontSize = 12.sp
                            )

                            Text(
                                "×",
                                modifier =
                                    Modifier
                                        .padding(start = 4.dp)
                                        .clickable {
                                            closeThisSession()
                                        }
                                        .padding(
                                            horizontal = 8.dp,
                                            vertical = 6.dp
                                        ),
                                fontSize = 18.sp,
                                fontWeight =
                                    FontWeight.Black
                            )
                        }
                    }
                } else {
                    OutlinedButton(
                        onClick = {
                            onCopyContextInvalidated()
                            activePtyId =
                                session.id
                            LocalPtySessionRegistry
                                .markActivated(
                                    session.id
                                )
                        }
                    ) {
                        Row(
                            verticalAlignment =
                                Alignment.CenterVertically
                        ) {
                            Text(
                                session.title,
                                fontSize = 12.sp
                            )

                            Text(
                                "×",
                                modifier =
                                    Modifier
                                        .padding(start = 4.dp)
                                        .clickable {
                                            closeThisSession()
                                        }
                                        .padding(
                                            horizontal = 8.dp,
                                            vertical = 6.dp
                                        ),
                                fontSize = 18.sp,
                                fontWeight =
                                    FontWeight.Black
                            )
                        }
                    }
                }
            }

            OutlinedButton(
                enabled =
                    !creatingPtySession,
                onClick = {
                    scope.launch {
                        creatingPtySession =
                            true

                        var createdId:
                            String? = null

                        try {
                            /*
                             * Session persistence and filesystem work
                             * must not block the Compose/UI dispatcher.
                             */
                            val id =
                                withContext(
                                    Dispatchers.IO
                                ) {
                                    LocalPtySessionRegistry
                                        .createSession(
                                            context =
                                                context.applicationContext,
                                            workspace =
                                                workspaceRoot
                                        )
                                }

                            createdId = id

                            /*
                             * Select the tab immediately. PTY startup can
                             * continue after the new session is visible.
                             */
                            onCopyContextInvalidated()
                            activePtyId = id
                            message = null

                            withContext(
                                Dispatchers.IO
                            ) {
                                LocalPtySessionRegistry
                                    .markActivated(id)
                            }

                            LocalPtySessionRegistry
                                .start(id)
                        } catch (
                            error: Throwable
                        ) {
                            val failedId =
                                createdId

                            if (
                                failedId != null
                            ) {
                                withContext(
                                    Dispatchers.IO
                                ) {
                                    runCatching {
                                        LocalPtySessionRegistry
                                            .closeSession(
                                                failedId
                                            )
                                    }
                                }

                                if (
                                    activePtyId ==
                                        failedId
                                ) {
                                    activePtyId =
                                        ptySessions
                                            .firstOrNull()
                                            ?.id
                                }
                            }

                            message =
                                error.message
                                    ?: "Yeni PTY oturumu açılamadı."
                        } finally {
                            creatingPtySession =
                                false
                        }
                    }
                }
            ) {
                Text(
                    if (
                        creatingPtySession
                    ) {
                        "Açılıyor…"
                    } else {
                        "+ Oturum"
                    },
                    fontSize = 11.sp
                )
            }
        }

        message?.let {
            Text(
                TerminalSecretMasker
                    .redact(it),
                color =
                    TerminalWarning,
                fontSize = 9.sp
            )
        }

        if (active == null) {
            Box(
                modifier =
                    Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .background(
                            Color(0xFF030609),
                            RoundedCornerShape(16.dp)
                        )
            ) {
                Text(
                    "Gerçek PTY hazırlanıyor…",
                    color =
                        TerminalMuted,
                    modifier =
                        Modifier.padding(12.dp),
                    fontFamily =
                        FontFamily.Monospace,
                    fontSize = 11.sp
                )
            }
        } else {
            LocalPtySurface(
                state = active,
                fontSizeSp = terminalFontSizeSp,
                copyMode =
                    terminalCopyMode,
                onFontSizeSpChange = { next ->
                    terminalFontSizeSp =
                        next.coerceIn(
                            8f,
                            18f
                        )
                },
                bottomContentPaddingPx =
                    accessoryReservePx,
                directInputRevision =
                    directInputRevision,
                modifier =
                    Modifier.weight(1f)
            )
        }

        active?.let { state ->
            fun dispatchDirectPtyInput(
                text: String
            ) {
                directInputRevision +=
                    1L

                scope.launch {
                    LocalPtySessionRegistry
                        .write(
                            state.id,
                            text
                        )
                }
            }

            if (state.running) {
                Row(
                    modifier =
                        Modifier
                            .fillMaxWidth()
                            /*
                             * Do not translate by WindowInsets.ime here.
                             * The resized parent already owns keyboard-safe
                             * positioning on the real device.
                             */
                            .horizontalScroll(
                                rememberScrollState()
                            ),
                    horizontalArrangement =
                        Arrangement.spacedBy(4.dp),
                    verticalAlignment =
                        Alignment.CenterVertically
                ) {
                    PtyKey(
                        if (terminalCopyMode) {
                            "YAZ"
                        } else {
                            "KOPYA"
                        },
                        true
                    ) {
                        terminalCopyMode =
                            !terminalCopyMode
                    }

                    if (
                        ownerQuickActionsEnabled
                    ) {
                        PtyKey(
                            "APK",
                            true
                        ) {
                            scope.launch {
                                LocalPtySessionRegistry
                                    .write(
                                        state.id,
                                        "appforge-apk\r"
                                    )
                            }
                        }

                        PtyKey(
                            "DASH",
                            true
                        ) {
                            scope.launch {
                                LocalPtySessionRegistry
                                    .write(
                                        state.id,
                                        "cd /root/AppForge-Studio && " +
                                            "APPFORGE_ADMIN_SESSION=1 " +
                                            "./scripts/appforge dashboard\r"
                                    )
                            }
                        }

                        PtyKey(
                            "SUBMIT",
                            true
                        ) {
                            scope.launch {
                                LocalPtySessionRegistry
                                    .write(
                                        state.id,
                                        "cd /root/AppForge-Studio && " +
                                            "APPFORGE_ADMIN_SESSION=1 " +
                                            "./scripts/appforge submit\r"
                                    )
                            }
                        }

                        PtyKey(
                            "STATUS",
                            true
                        ) {
                            scope.launch {
                                LocalPtySessionRegistry
                                    .write(
                                        state.id,
                                        "cd /root/AppForge-Studio && " +
                                            "APPFORGE_ADMIN_SESSION=1 " +
                                            "./scripts/appforge status\r"
                                    )
                            }
                        }

                        PtyKey(
                            "PREFLIGHT",
                            true
                        ) {
                            scope.launch {
                                LocalPtySessionRegistry
                                    .write(
                                        state.id,
                                        "cd /root/AppForge-Studio && " +
                                            "APPFORGE_ADMIN_SESSION=1 " +
                                            "./scripts/appforge preflight\\r"
                                    )
                            }
                        }

                        PtyKey(
                            "CI",
                            true
                        ) {
                            scope.launch {
                                LocalPtySessionRegistry
                                    .write(
                                        state.id,
                                        "cd /root/AppForge-Studio && " +
                                            "APPFORGE_ADMIN_SESSION=1 " +
                                            "./scripts/appforge ci\r"
                                    )
                            }
                        }

                        PtyKey(
                            "REPORT",
                            true
                        ) {
                            scope.launch {
                                LocalPtySessionRegistry
                                    .write(
                                        state.id,
                                        "cd /root/AppForge-Studio && " +
                                            "APPFORGE_ADMIN_SESSION=1 " +
                                            "./scripts/appforge report\r"
                                    )
                            }
                        }

                        PtyKey(
                            "PERF",
                            true
                        ) {
                            message =
                                LocalPtySessionRegistry
                                    .performanceSnapshot()
                                    .compactSummary()
                        }
                    }

                    PtyKey("ESC", true) {
                        dispatchDirectPtyInput(
                            "\u001b"
                        )
                    }
                    PtyKey("TAB", true) {
                        dispatchDirectPtyInput(
                            "\t"
                        )
                    }
                    PtyKey("CTRL+C", true) {
                        dispatchDirectPtyInput(
                            "\u0003"
                        )
                    }
                    PtyKey("CTRL+L", true) {
                        dispatchDirectPtyInput(
                            "\u000c"
                        )
                    }
                    if (
                        ownerQuickActionsEnabled
                    ) {
                        PtyKey("CTRL+A", true) {
                            dispatchDirectPtyInput(
                                "\u0001"
                            )
                        }
                        PtyKey("CTRL+E", true) {
                            dispatchDirectPtyInput(
                                "\u0005"
                            )
                        }
                        PtyKey("CTRL+R", true) {
                            dispatchDirectPtyInput(
                                "\u0012"
                            )
                        }
                        PtyKey("CTRL+U", true) {
                            dispatchDirectPtyInput(
                                "\u0015"
                            )
                        }
                        PtyKey("CTRL+W", true) {
                            dispatchDirectPtyInput(
                                "\u0017"
                            )
                        }
                        PtyKey("⌫", true) {
                            dispatchDirectPtyInput(
                                "\u007f"
                            )
                        }

                        /*
                         * Direct raw prompt keys bypass Android IME composition.
                         * Useful for gh, ssh, package managers and other CLI
                         * confirmation prompts.
                         */
                        PtyKey("Y", true) {
                            dispatchDirectPtyInput(
                                localPtyPromptAnswer(
                                    'y'
                                )
                            )
                        }

                        PtyKey("N", true) {
                            dispatchDirectPtyInput(
                                localPtyPromptAnswer(
                                    'n'
                                )
                            )
                        }

                        PtyKey("↵", true) {
                            dispatchDirectPtyInput(
                                "\r"
                            )
                        }
                    }

                    PtyKey("←", true) {
                        dispatchDirectPtyInput(
                            "\u001b[D"
                        )
                    }
                    PtyKey("↑", true) {
                        dispatchDirectPtyInput(
                            "\u001b[A"
                        )
                    }
                    PtyKey("↓", true) {
                        dispatchDirectPtyInput(
                            "\u001b[B"
                        )
                    }
                    PtyKey("→", true) {
                        dispatchDirectPtyInput(
                            "\u001b[C"
                        )
                    }
                    if (
                        ownerQuickActionsEnabled
                    ) {
                        PtyKey("pwd", true) {
                            scope.launch {
                                LocalPtySessionRegistry.write(
                                    state.id,
                                    "pwd\r"
                                )
                            }
                        }
                        PtyKey("ls", true) {
                            scope.launch {
                                LocalPtySessionRegistry.write(
                                    state.id,
                                    "ls -la\r"
                                )
                            }
                        }
                        PtyKey("clear", true) {
                            LocalPtySessionRegistry
                                .clearBuffer(
                                    state.id
                                )
                            scope.launch {
                                LocalPtySessionRegistry.write(
                                    state.id,
                                    "\u000c"
                                )
                            }
                        }
                        PtyKey(
                            "A−",
                            terminalFontSizeSp > 8f
                        ) {
                            terminalFontSizeSp =
                                (terminalFontSizeSp - 1f)
                                    .coerceAtLeast(8f)
                        }
                        PtyKey(
                            "A+",
                            terminalFontSizeSp < 18f
                        ) {
                            terminalFontSizeSp =
                                (terminalFontSizeSp + 1f)
                                    .coerceAtMost(18f)
                        }
                        PtyKey("Tanıla", true) {
                            scope.launch {
                                LocalPtySessionRegistry.write(
                                    state.id,
                                    "printf '=== APPFORGE PTY SELF TEST ===\\n'; " +
                                        "printf 'TERM=%s\\n' \"\$TERM\"; stty size; pwd; " +
                                        "for c in sh curl unzip tar gzip sed awk grep find xargs git ssh python3 node npm java gradle clang cmake; do " +
                                        "command -v \"\$c\" >/dev/null 2>&1 && " +
                                        "printf '%-8s PASS\\n' \"\$c\" || " +
                                        "printf '%-8s MISS\\n' \"\$c\"; done\r"
                                )
                            }
                        }
                    }

                }
            } else {
                PtyKey(
                    "Yeniden Başlat",
                    !state.starting,
                    Modifier.fillMaxWidth()
                ) {
                    scope.launch {
                        runCatching {
                            LocalPtySessionRegistry
                                .start(
                                    state.id
                                )
                        }.onFailure {
                            message =
                                "Terminal yeniden başlatılamadı."
                        }
                    }
                }
            }
        }
    }
}


@Composable
private fun TermuxEnvironmentGate(
    state: TerminalEnvironmentState,
    onRetry: () -> Unit
) {
    Column(
        modifier =
            Modifier
                .fillMaxSize()
                .padding(10.dp),
        verticalArrangement =
            Arrangement.spacedBy(10.dp)
    ) {
        Box(
            modifier =
                Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .background(
                        Color(0xFF030609),
                        RoundedCornerShape(16.dp)
                    )
                    .padding(18.dp),
            contentAlignment =
                Alignment.Center
        ) {
            Column(
                modifier =
                    Modifier.fillMaxWidth(),
                horizontalAlignment =
                    Alignment.CenterHorizontally,
                verticalArrangement =
                    Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    "AppForge Terminal",
                    color = TerminalText,
                    fontFamily =
                        FontFamily.Monospace,
                    fontWeight =
                        FontWeight.Black,
                    fontSize = 16.sp
                )

                Text(
                    state.detail,
                    color =
                        if (
                            state.phase ==
                                TerminalEnvironmentPhase.ERROR
                        ) {
                            TerminalWarning
                        } else {
                            TerminalSecondary
                        },
                    fontSize = 11.sp
                )

                if (
                    state.phase ==
                        TerminalEnvironmentPhase.IDLE ||
                    state.phase ==
                        TerminalEnvironmentPhase.PREPARING
                ) {
                    LinearProgressIndicator(
                        modifier =
                            Modifier.fillMaxWidth()
                    )

                    state.percent?.let { percent ->
                        Text(
                            "%$percent",
                            color =
                                TerminalPrimary,
                            fontFamily =
                                FontFamily.Monospace,
                            fontSize = 10.sp
                        )
                    }
                }

                if (
                    state.phase ==
                        TerminalEnvironmentPhase.ERROR
                ) {
                    Button(
                        onClick = onRetry
                    ) {
                        Text("Tekrar Dene")
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalPtySurface(
    state: LocalPtyTerminalState,
    fontSizeSp: Float,
    copyMode: Boolean,
    onFontSizeSpChange: (Float) -> Unit,
    bottomContentPaddingPx: Int = 0,
    directInputRevision: Long = 0L,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()
    val density = LocalDensity.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val inputFocusRequester = remember(state.id) { FocusRequester() }
    val tapInteraction = remember(state.id) { MutableInteractionSource() }

    /*
     * IME open/close emits many AndroidView geometry callbacks on some
     * devices. Resizing the real PTY on every animation frame also persists
     * and republishes terminal state. Debounce that expensive path while the
     * visible Termux viewport remains responsive.
     */
    var pendingGeometryResize by
        remember(state.id) {
            mutableStateOf<Job?>(null)
        }

    /*
     * Activation V1:
     * Termux TerminalView owns normal-mode viewport/scrollback.
     * The previous Compose renderer remains below as a fallback path.
     */
    val useTermuxViewport =
        true
    /*
     * Virtualized terminal output:
     * only visible lines are composed while scrolling.
     */
    val outputListState =
        rememberLazyListState()

    val copyScrollState =
        rememberScrollState()

    /*
     * Copy mode must never compose the complete multi-thousand-line
     * terminal history as one selectable Text. Freeze a bounded window
     * around the user's current scroll position instead.
     */
    var copySnapshot by
        remember(state.id) {
            mutableStateOf<AnsiTerminalSnapshot?>(
                null
            )
        }

    var copyRangeLabel by
        remember(state.id) {
            mutableStateOf("")
        }

    var copySourceSnapshot by
        remember(state.id) {
            mutableStateOf<AnsiTerminalSnapshot?>(
                null
            )
        }

    var copyWindowStart by
        remember(state.id) {
            mutableStateOf(0)
        }

    fun updateCopyWindow(
        requestedStart: Int
    ) {
        val source =
            copySourceSnapshot
                ?: return

        val totalLines =
            source.lines.size

        if (totalLines <= 0) {
            copyWindowStart =
                0

            copySnapshot =
                source.copy(
                    lines =
                        emptyList(),
                    cursorLine =
                        0,
                    cursorVisible =
                        false
                )

            copyRangeLabel =
                "Kopya modu • terminal boş"

            return
        }

        val lastStart =
            (
                totalLines -
                    COPY_MODE_MAX_LINES
                )
                .coerceAtLeast(0)

        val start =
            requestedStart
                .coerceIn(
                    0,
                    lastStart
                )

        val end =
            (
                start +
                    COPY_MODE_MAX_LINES
                )
                .coerceAtMost(
                    totalLines
                )

        copyWindowStart =
            start

        val frozenLines =
            source.lines
                .subList(
                    start,
                    end
                )

        copySnapshot =
            source.copy(
                lines =
                    frozenLines,
                cursorLine =
                    -1,
                cursorVisible =
                    false
            )

        copyRangeLabel =
            "Kopya modu • satır " +
                "${start + 1}–$end / $totalLines"
    }

    var imeValue by
        remember(state.id) {
            mutableStateOf(
                TextFieldValue(
                    text =
                        LOCAL_PTY_IME_SENTINEL,
                    selection =
                        TextRange(
                            LOCAL_PTY_IME_SENTINEL.length
                        )
                )
            )
        }
    var pinchFontSizeSp by remember(state.id) { mutableStateOf(fontSizeSp) }
    var surfaceSize by remember(state.id) { mutableStateOf(IntSize.Zero) }

    /*
     * Clipboard paste is kept inside Bash/Readline's edit buffer
     * with terminal-standard bracketed-paste sequences.
     *
     * Keep the last pasted payload until explicit Enter so a
     * stale Gboard editor replay cannot submit the same block twice.
     */
    var pendingBracketedPaste by
        remember(state.id) {
            mutableStateOf<String?>(
                null
            )
        }

    /*
     * Toolbar Enter / Y / N / CTRL+C do not pass through
     * BasicTextField.onValueChange. Clear its shadow state explicitly,
     * otherwise a previous pasted command can leak into the next
     * interactive CLI prompt.
     */
    LaunchedEffect(
        directInputRevision
    ) {
        if (
            directInputRevision <=
                0L
        ) {
            return@LaunchedEffect
        }

        pendingBracketedPaste =
            null

        imeValue =
            TextFieldValue(
                text =
                    LOCAL_PTY_IME_SENTINEL,
                selection =
                    TextRange(
                        LOCAL_PTY_IME_SENTINEL.length
                    )
            )
    }

    var lastAutoFollowLineCount by
        remember(state.id) {
            mutableStateOf(0)
        }

    var autoFollowInitialized by
        remember(state.id) {
            mutableStateOf(false)
        }

    LaunchedEffect(fontSizeSp) {
        pinchFontSizeSp = fontSizeSp
    }

    var copyModeWasActive by
        remember(state.id) {
            mutableStateOf(false)
        }

    LaunchedEffect(copyMode) {
        if (copyMode) {
            copyModeWasActive =
                true

            keyboardController?.hide()

            /*
             * Freeze the complete source snapshot by reference at copy-mode
             * entry. Only COPY_MODE_MAX_LINES are rendered/selectable at
             * any moment.
             */
            copySnapshot =
                null

            copySourceSnapshot =
                state.snapshot

            val totalLines =
                state.snapshot
                    .lines
                    .size

            if (totalLines <= 0) {
                updateCopyWindow(
                    0
                )
            } else {
                val anchor =
                    outputListState
                        .firstVisibleItemIndex
                        .coerceIn(
                            0,
                            totalLines - 1
                        )

                val lastStart =
                    (
                        totalLines -
                            COPY_MODE_MAX_LINES
                        )
                        .coerceAtLeast(0)

                val initialStart =
                    (
                        anchor -
                            COPY_MODE_CONTEXT_BEFORE_LINES
                        )
                        .coerceAtLeast(0)
                        .coerceAtMost(
                            lastStart
                        )

                updateCopyWindow(
                    initialStart
                )
            }

            copyScrollState
                .scrollTo(0)
        } else {
            copySourceSnapshot =
                null

            copyWindowStart =
                0

            copySnapshot =
                null

            copyRangeLabel =
                ""

            if (copyModeWasActive) {
                copyModeWasActive =
                    false

                delay(32L)

                inputFocusRequester
                    .requestFocus()

                keyboardController
                    ?.show()
            }
        }
    }

    val fontSize = fontSizeSp.sp
    val lineHeight = (fontSizeSp * 1.4f).sp
    val charWidthPx = with(density) { fontSize.toPx() * 0.72f }
    val lineHeightPx = with(density) { lineHeight.toPx() }

    val terminalRowHeight =
        with(density) {
            lineHeight.toDp()
        }

    val bottomContentPadding =
        12.dp +
            with(density) {
                bottomContentPaddingPx
                    .coerceAtLeast(0)
                    .toDp()
            }

    /*
     * Follow new PTY output without moving an already-visible prompt.
     *
     * Important:
     * - typing/echo must not reposition the viewport,
     * - IME open/close must not trigger an auto-scroll by itself,
     * - a user who scrolled into history must stay there,
     * - when new output really leaves the visible area, keep the final
     *   terminal row near the bottom instead of pinning it to the top.
     */
    /*
     * Character echo, Readline redraws and shortcut keys must never
     * reposition the terminal viewport.
     *
     * Follow structural line-count OR cursor-row changes.
     *
     * A shell may publish the next prompt by redrawing the existing final
     * row instead of appending another line. In that case lines.size stays
     * unchanged, but cursorLine advances/changes.
     *
     * Do NOT use outputRevision here: ordinary typing, Readline redraws and
     * shortcut keys change outputRevision and would reintroduce viewport
     * jumps while the user is typing.
     */
    var observedDirectInputRevision by
        remember(state.id) {
            mutableStateOf(
                directInputRevision
            )
        }

    var suppressNextCursorOnlyAutoFollow by
        remember(state.id) {
            mutableStateOf(false)
        }

    var autoFollowObservationInitialized by
        remember(state.id) {
            mutableStateOf(false)
        }

    var lastObservedAutoFollowLineCount by
        remember(state.id) {
            mutableStateOf(
                state.snapshot.lines.size
            )
        }

    var lastObservedAutoFollowCursorLine by
        remember(state.id) {
            mutableStateOf(
                state.snapshot.cursorLine
            )
        }

    LaunchedEffect(
        state.id,
        state.snapshot.lines.size,
        state.snapshot.cursorLine,
        directInputRevision
    ) {
        if (copyMode) {
            return@LaunchedEffect
        }

        val lineCount =
            state.snapshot.lines.size

        val cursorLine =
            state.snapshot.cursorLine

        val directInputChanged =
            directInputRevision !=
                observedDirectInputRevision

        if (directInputChanged) {
            observedDirectInputRevision =
                directInputRevision

            suppressNextCursorOnlyAutoFollow =
                true
        }

        val lineCountChanged =
            !autoFollowObservationInitialized ||
                lineCount !=
                    lastObservedAutoFollowLineCount

        val cursorLineChanged =
            !autoFollowObservationInitialized ||
                cursorLine !=
                    lastObservedAutoFollowCursorLine

        lastObservedAutoFollowLineCount =
            lineCount

        lastObservedAutoFollowCursorLine =
            cursorLine

        autoFollowObservationInitialized =
            true

        if (
            !lineCountChanged &&
            !cursorLineChanged
        ) {
            return@LaunchedEffect
        }

        if (
            !lineCountChanged &&
            cursorLineChanged &&
            suppressNextCursorOnlyAutoFollow
        ) {
            suppressNextCursorOnlyAutoFollow =
                false

            lastAutoFollowLineCount =
                lineCount

            autoFollowInitialized =
                true

            return@LaunchedEffect
        }

        if (lineCountChanged) {
            suppressNextCursorOnlyAutoFollow =
                false
        }

        delay(16L)

        val lastIndex =
            lineCount - 1

        if (lastIndex < 0) {
            lastAutoFollowLineCount = 0
            autoFollowInitialized = false
            return@LaunchedEffect
        }

        val layoutInfo =
            outputListState.layoutInfo

        val visibleItems =
            layoutInfo.visibleItemsInfo

        val visibleLastIndex =
            visibleItems
                .lastOrNull()
                ?.index
                ?: -1

        val previousLastIndex =
            (lastAutoFollowLineCount - 1)
                .coerceAtLeast(0)

        val wasNearBottom =
            !autoFollowInitialized ||
                visibleLastIndex < 0 ||
                visibleLastIndex >=
                    (
                        previousLastIndex -
                            AUTO_FOLLOW_MARGIN_LINES
                    ).coerceAtLeast(0)

        lastAutoFollowLineCount =
            lineCount

        autoFollowInitialized =
            true

        if (
            !wasNearBottom ||
            outputListState.isScrollInProgress
        ) {
            return@LaunchedEffect
        }

        val rowHeightPx =
            lineHeightPx
                .toInt()
                .coerceAtLeast(1)

        val viewportBottomPx =
            surfaceSize.height
                .takeIf {
                    it > 0
                }
                ?: layoutInfo.viewportEndOffset

        /*
         * Android keyboard overlays the terminal instead of resizing the
         * PTY. Treat the covered area as unavailable when deciding whether
         * the active line is already visible.
         */
        val effectiveBottomPx =
            (
                viewportBottomPx -
                    bottomContentPaddingPx.coerceAtLeast(0)
                )
                .coerceAtLeast(
                    rowHeightPx
                )

        val lastVisibleItem =
            visibleItems
                .firstOrNull {
                    it.index == lastIndex
                }

        val lastRowAlreadyVisible =
            lastVisibleItem
                ?.let {
                    it.offset + it.size <=
                        effectiveBottomPx
                }
                ?: false

        /*
         * Most important fix: ordinary typing changes outputRevision because
         * the shell echoes characters. If the prompt is already visible,
         * leave the viewport completely untouched.
         */
        if (lastRowAlreadyVisible) {
            return@LaunchedEffect
        }

        val targetTopPx =
            (
                effectiveBottomPx -
                    rowHeightPx
                )
                .coerceAtLeast(0)

        /*
         * Negative scrollOffset places the requested final row lower in the
         * viewport. The old scrollToItem(lastIndex) placed it at the top and
         * caused the visible "jump" on typing, Enter, paste and IME changes.
         */
        if (useTermuxViewport) {
            return@LaunchedEffect
        }

        outputListState.scrollToItem(
            index = lastIndex,
            scrollOffset = -targetTopPx
        )
    }


    /*
     * Keyboard-open visibility correction.
     *
     * Opening the IME increases bottomContentPaddingPx without changing
     * terminal output. LazyColumn correctly reserves the covered area,
     * but its existing scroll position does not automatically move.
     *
     * Correct only that transition:
     * - never react to ordinary typing/outputRevision,
     * - never steal copy mode,
     * - never pull a user out of scrollback,
     * - do nothing when the final row is already above the IME,
     * - do not force-scroll when the keyboard closes.
     */
    var previousBottomContentPaddingPx by
        remember(state.id) {
            mutableStateOf(
                bottomContentPaddingPx
                    .coerceAtLeast(0)
            )
        }

    LaunchedEffect(
        state.id,
        bottomContentPaddingPx
    ) {
        val previousPaddingPx =
            previousBottomContentPaddingPx

        val currentPaddingPx =
            bottomContentPaddingPx
                .coerceAtLeast(0)

        previousBottomContentPaddingPx =
            currentPaddingPx

        /*
         * Only keyboard/accessory reserve growth needs correction.
         * Closing the keyboard must not move the viewport.
         */
        if (
            currentPaddingPx <= previousPaddingPx ||
            copyMode ||
            outputListState.isScrollInProgress
        ) {
            return@LaunchedEffect
        }

        delay(16L)

        val lineCount =
            state.snapshot.lines.size

        val lastIndex =
            lineCount - 1

        if (lastIndex < 0) {
            return@LaunchedEffect
        }

        val layoutInfo =
            outputListState.layoutInfo

        val visibleItems =
            layoutInfo.visibleItemsInfo

        val visibleLastIndex =
            visibleItems
                .lastOrNull()
                ?.index
                ?: -1

        /*
         * Do not drag a user who intentionally scrolled into history
         * back to the prompt merely because the keyboard opened.
         */
        if (
            visibleLastIndex >= 0 &&
            visibleLastIndex <
                (
                    lastIndex -
                        AUTO_FOLLOW_MARGIN_LINES
                ).coerceAtLeast(0)
        ) {
            return@LaunchedEffect
        }

        val rowHeightPx =
            lineHeightPx
                .toInt()
                .coerceAtLeast(1)

        val viewportBottomPx =
            surfaceSize.height
                .takeIf {
                    it > 0
                }
                ?: layoutInfo.viewportEndOffset

        val effectiveBottomPx =
            (
                viewportBottomPx -
                    currentPaddingPx
            )
                .coerceAtLeast(
                    rowHeightPx
                )

        val lastVisibleItem =
            visibleItems
                .firstOrNull {
                    it.index == lastIndex
                }

        val lastRowAlreadyVisible =
            lastVisibleItem
                ?.let {
                    it.offset + it.size <=
                        effectiveBottomPx
                }
                ?: false

        if (lastRowAlreadyVisible) {
            return@LaunchedEffect
        }

        val targetTopPx =
            (
                effectiveBottomPx -
                    rowHeightPx
            )
                .coerceAtLeast(0)

        if (useTermuxViewport) {
            return@LaunchedEffect
        }

        outputListState.scrollToItem(
            index = lastIndex,
            scrollOffset = -targetTopPx
        )
    }

    LaunchedEffect(
        surfaceSize,
        fontSizeSp,
        state.id
    ) {
        /*
         * Termux TerminalView is the geometry authority in V1.3.
         * Do not let the old Compose font approximation resize the
         * AppForge PTY while the Termux viewport is active.
         */
        if (useTermuxViewport) {
            return@LaunchedEffect
        }

        if (
            surfaceSize.width <= 0 ||
            surfaceSize.height <= 0
        ) {
            return@LaunchedEffect
        }

        delay(
            RESIZE_DEBOUNCE_MS
        )

        val horizontalPaddingPx =
            with(density) {
                28.dp.toPx()
            }

        val verticalPaddingPx =
            with(density) {
                24.dp.toPx()
            }

        val availableWidthPx =
            (
                surfaceSize.width -
                    horizontalPaddingPx
                )
                .coerceAtLeast(
                    charWidthPx
                )

        val availableHeightPx =
            (
                surfaceSize.height -
                    verticalPaddingPx
                )
                .coerceAtLeast(
                    lineHeightPx
                )

        val columns =
            (availableWidthPx / charWidthPx)
                .toInt()
                .coerceIn(20, 240)

        val rows =
            (availableHeightPx / lineHeightPx)
                .toInt()
                .coerceIn(8, 80)

        LocalPtySessionRegistry.resize(
            state.id,
            rows,
            columns
        )
    }

    Box(
        modifier =
            modifier
                .fillMaxWidth()
                .heightIn(min = 220.dp)
                .background(
                    Color(0xFF030609),
                    RoundedCornerShape(16.dp)
                )
                .onSizeChanged { size ->
                    surfaceSize = size
                }
                .pointerInput(
                    state.id,
                    copyMode,
                    useTermuxViewport
                ) {
                    /*
                     * SelectionContainer owns all gestures in copy mode.
                     * Do not let pinch/tap handling steal long-press selection.
                     */
                    /*
                     * Native Termux TerminalView owns one-finger drag/fling
                     * while the Termux viewport is active.
                     *
                     * detectTransformGestures also consumes pan gestures even
                     * when this callback only uses zoom. Keeping it active
                     * above TerminalView makes normal scrollback feel like
                     * slow row-by-row movement.
                     *
                     * Preserve Compose pinch zoom only for the fallback
                     * renderer.
                     */
                    if (!copyMode && !useTermuxViewport) {
                        detectTransformGestures { _, _, zoom, _ ->
                            if (zoom != 1f) {
                                val next =
                                    (pinchFontSizeSp * zoom)
                                        .coerceIn(8f, 18f)
                                if (next != pinchFontSizeSp) {
                                    pinchFontSizeSp = next
                                    onFontSizeSpChange(next)
                                }
                            }
                        }
                    }
                }
                .clickable(
                    enabled = !copyMode,
                    interactionSource = tapInteraction,
                    indication = null
                ) {
                    if (!copyMode) {
                        inputFocusRequester
                            .requestFocus()

                        keyboardController
                            ?.show()
                    }
                }
    ) {
        /*
         * Persistent native viewport: copy mode is an overlay.
         * Never remove the Termux TerminalSession from composition just
         * because text selection is active.
         */
        if (useTermuxViewport) {
            /*
             * Termux owns the active viewport directly.
             *
             * Do not wrap TerminalView in LazyColumn. LazyColumn can
             * re-anchor its single child after Android lifecycle/layout
             * changes, which moves the visible terminal rows on resume
             * and can leave the live prompt below the viewport.
             *
             * Padding is applied to the AndroidView's measured area so
             * Termux itself receives the final usable terminal size.
             */
            TermuxTerminalMirrorHost(
            sessionId =
                state.id,
            onSingleTap = {
                inputFocusRequester
                    .requestFocus()

                keyboardController
                    ?.show()
            },
            onGeometryChanged = {
                    rows,
                    columns,
                ->
                if (
                    rows != state.rows ||
                    columns != state.columns
                ) {
                    pendingGeometryResize
                        ?.cancel()

                    pendingGeometryResize =
                        scope.launch {
                            delay(
                                TERMINAL_IME_GEOMETRY_SETTLE_MS
                            )

                            LocalPtySessionRegistry
                                .resize(
                                    state.id,
                                    rows,
                                    columns,
                                )
                        }
                }
            },
            modifier =
                Modifier
                    .fillMaxSize()
                    .alpha(
                        if (copyMode) 0f else 1f
                    )
                    /*
                     * Keep TerminalView measurement independent from IME.
                     * Keyboard occlusion must never resize/reflow the PTY.
                     */
                    .padding(
                        start = 16.dp,
                        top = 12.dp,
                        end = 12.dp,
                        bottom = 12.dp,
                    )
                    /*
                     * IME overlays the terminal. Move the already-measured
                     * viewport instead of changing rows/columns.
                     */
                    .offset {
                        IntOffset(
                            x = 0,
                            y =
                                -bottomContentPaddingPx
                                    .coerceAtLeast(0),
                        )
                    },
        )
        }

        if (copyMode) {
            /*
             * Selection is intentionally isolated from the normal terminal.
             *
             * Stage 11D freezes at most COPY_MODE_MAX_LINES around the
             * current viewport. This prevents SelectionContainer/Text from
             * laying out the complete 5000-line scrollback on the UI thread.
             */
            val frozenCopySnapshot =
                copySnapshot

            if (frozenCopySnapshot == null) {
                Box(
                    modifier =
                        Modifier.fillMaxSize(),
                    contentAlignment =
                        Alignment.Center
                ) {
                    Text(
                        "Kopya görünümü hazırlanıyor…",
                        color =
                            TerminalMuted,
                        fontFamily =
                            FontFamily.Monospace,
                        fontSize =
                            11.sp
                    )
                }
            } else {
                val selectableOutput =
                    remember(
                        frozenCopySnapshot
                    ) {
                        renderLocalPtyCopyText(
                            frozenCopySnapshot
                        )
                    }

                Column(
                    modifier =
                        Modifier.fillMaxSize()
                ) {
                    val copyTotalLines =
                        copySourceSnapshot
                            ?.lines
                            ?.size
                            ?: 0

                    Column(
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .padding(
                                    start = 12.dp,
                                    end = 8.dp,
                                    top = 6.dp,
                                    bottom = 2.dp
                                )
                    ) {
                        Text(
                            copyRangeLabel,
                            color =
                                TerminalSecondary,
                            fontFamily =
                                FontFamily.Monospace,
                            fontSize =
                                10.sp,
                            modifier =
                                Modifier.padding(
                                    start = 4.dp,
                                    end = 4.dp
                                )
                        )

                        if (
                            copyTotalLines >
                                COPY_MODE_MAX_LINES
                        ) {
                            Row(
                                modifier =
                                    Modifier.fillMaxWidth(),
                                horizontalArrangement =
                                    Arrangement.End,
                                verticalAlignment =
                                    Alignment.CenterVertically
                            ) {
                                TextButton(
                                    enabled =
                                        copyWindowStart > 0,
                                    onClick = {
                                        updateCopyWindow(
                                            (
                                                copyWindowStart -
                                                    COPY_MODE_MAX_LINES
                                                )
                                                .coerceAtLeast(0)
                                        )

                                        scope.launch {
                                            copyScrollState
                                                .scrollTo(0)
                                        }
                                    }
                                ) {
                                    Text(
                                        "← ÖNCEKİ 500",
                                        fontFamily =
                                            FontFamily.Monospace,
                                        fontSize =
                                            9.sp
                                    )
                                }

                                TextButton(
                                    enabled =
                                        copyWindowStart +
                                            COPY_MODE_MAX_LINES <
                                            copyTotalLines,
                                    onClick = {
                                        val lastStart =
                                            (
                                                copyTotalLines -
                                                    COPY_MODE_MAX_LINES
                                                )
                                                .coerceAtLeast(0)

                                        updateCopyWindow(
                                            (
                                                copyWindowStart +
                                                    COPY_MODE_MAX_LINES
                                                )
                                                .coerceAtMost(
                                                    lastStart
                                                )
                                        )

                                        scope.launch {
                                            copyScrollState
                                                .scrollTo(0)
                                        }
                                    }
                                ) {
                                    Text(
                                        "SONRAKİ 500 →",
                                        fontFamily =
                                            FontFamily.Monospace,
                                        fontSize =
                                            9.sp
                                    )
                                }
                            }
                        }
                    }

                    Box(
                        modifier =
                            Modifier
                                .weight(1f)
                                .fillMaxWidth()
                    ) {
                        CompositionLocalProvider(
                            LocalTextSelectionColors provides
                                TextSelectionColors(
                                    handleColor =
                                        TerminalPrimary,
                                    backgroundColor =
                                        TerminalPrimary
                                            .copy(
                                                alpha = 0.28f
                                            )
                                )
                        ) {
                            SelectionContainer {
                                Text(
                                    selectableOutput,
                                    color =
                                        TerminalText,
                                    fontFamily =
                                        FontFamily.Monospace,
                                    fontSize =
                                        fontSize,
                                    lineHeight =
                                        lineHeight,
                                    modifier =
                                        Modifier
                                            .fillMaxSize()
                                            .verticalScroll(
                                                copyScrollState
                                            )
                                            .padding(
                                                start = 16.dp,
                                                top = 8.dp,
                                                end = 12.dp,
                                                bottom = 12.dp
                                            )
                                )
                            }
                        }
                    }
                }
            }
        } else if (!useTermuxViewport) {
            /*
             * Legacy Compose terminal renderer.
             *
             * Kept as a fallback during Termux Activation rollout.
             */
            LazyColumn(
                state = outputListState,
                modifier =
                    Modifier.fillMaxSize(),
                contentPadding =
                    PaddingValues(
                        start = 16.dp,
                        top = 12.dp,
                        end = 12.dp,
                        bottom =
                            bottomContentPadding
                    )
            ) {
                items(
                    items =
                        state.snapshot.lines.indices
                            .toList(),
                    key = { lineIndex ->
                        lineIndex
                    }
                ) { lineIndex ->
                    val line =
                        state.snapshot.lines[
                            lineIndex
                        ]

                    val cursorColumnForLine =
                        if (
                            state.running &&
                            state.snapshot.cursorVisible &&
                            lineIndex ==
                                state.snapshot.cursorLine
                        ) {
                            state.snapshot.cursorColumn
                        } else {
                            -1
                        }

                    val renderedLine =
                        remember(
                            line,
                            cursorColumnForLine
                        ) {
                            renderLocalPtyLine(
                                snapshot =
                                    state.snapshot,
                                lineIndex =
                                    lineIndex,
                                showCursor =
                                    state.running
                            )
                        }

                    Text(
                        renderedLine,
                        color =
                            TerminalText,
                        fontFamily =
                            FontFamily.Monospace,
                        fontSize =
                            fontSize,
                        lineHeight =
                            lineHeight,
                        softWrap = false,
                        maxLines = 1,
                        modifier =
                            Modifier
                                .fillMaxWidth()
                                .height(
                                    terminalRowHeight
                                )
                    )
                }
            }
        }

        /* 1dp IME capture cannot steal long-press output selection. */
        CompositionLocalProvider(
            LocalTextSelectionColors provides
                TextSelectionColors(
                    handleColor = Color.Transparent,
                    backgroundColor = Color.Transparent
                )
        ) {
            BasicTextField(
                value = imeValue,
                onValueChange = { next ->
                    if (!state.running) {
                        imeValue =
                            TextFieldValue(
                                text =
                                    LOCAL_PTY_IME_SENTINEL,
                                selection =
                                    TextRange(
                                        LOCAL_PTY_IME_SENTINEL.length
                                    )
                            )
                        return@BasicTextField
                    }

                    val rawDelta =
                        localPtyImeDeltaWithSentinel(
                            previous =
                                imeValue.text,
                            next =
                                next.text
                        )

                    /*
                     * Never feed a clipboard block to the interactive
                     * shell as raw newlines.
                     *
                     * Bash/Readline bracketed-paste mode keeps pasted
                     * text in the current edit buffer. Only an explicit
                     * Enter submits it.
                     *
                     * Some Android keyboards replay the complete pasted
                     * editor value when Enter is pressed. The pending
                     * payload lets us recognize that replay and send only
                     * one real Enter instead of the entire script again.
                     */
                    val dispatch =
                        localPtyBracketedPasteDispatch(
                            delta =
                                rawDelta,
                            pendingPaste =
                                pendingBracketedPaste,
                            bracketedPasteEnabled =
                                state.snapshot
                                    .bracketedPasteEnabled,
                            imeComposing =
                                imeValue.composition != null ||
                                    next.composition != null
                        )

                    pendingBracketedPaste =
                        dispatch.pendingPaste

                    imeValue =
                        if (
                            dispatch.resetIme
                        ) {
                            TextFieldValue(
                                text =
                                    LOCAL_PTY_IME_SENTINEL,
                                selection =
                                    TextRange(
                                        LOCAL_PTY_IME_SENTINEL.length
                                    )
                            )
                        } else {
                            localPtyImeValue(
                                next
                            )
                        }

                    if (
                        dispatch.ptyText
                            .isNotEmpty()
                    ) {
                        scope.launch {
                            LocalPtySessionRegistry.write(
                                state.id,
                                dispatch.ptyText
                            )
                        }
                    }
                },
                enabled = state.running,
                keyboardOptions =
                    KeyboardOptions(
                        autoCorrectEnabled = false,
                        keyboardType =
                            KeyboardType.Text
                    ),
                textStyle =
                    TextStyle(
                        color = Color.Transparent,
                        fontSize = 1.sp
                    ),
                cursorBrush = SolidColor(Color.Transparent),
                modifier =
                    Modifier
                        .size(1.dp)
                        .alpha(0f)
                        .focusRequester(
                            inputFocusRequester
                        )
            )
        }
    }
}

private fun renderLocalPtyLine(
    snapshot: AnsiTerminalSnapshot,
    lineIndex: Int,
    showCursor: Boolean
): AnnotatedString {
    val line =
        snapshot.lines
            .getOrNull(
                lineIndex
            )
            ?: return AnnotatedString("")

    val cursorColumn =
        if (
            showCursor &&
            snapshot.cursorVisible &&
            lineIndex ==
                snapshot.cursorLine
        ) {
            snapshot.cursorColumn
                .coerceAtLeast(0)
        } else {
            -1
        }

    val lastContentColumn =
        line.indexOfLast {
            it.character != ' '
        }

    val lastColumn =
        maxOf(
            lastContentColumn,
            cursorColumn
        )

    if (lastColumn < 0) {
        return AnnotatedString("")
    }

    val builder =
        AnnotatedString.Builder()

    val run =
        StringBuilder()

    var runStyle:
        AnsiTerminalStyle? =
        null

    fun flushRun() {
        if (run.isEmpty()) {
            return
        }

        builder.pushStyle(
            localPtySpanStyle(
                runStyle
                    ?: AnsiTerminalStyle()
            )
        )

        builder.append(
            run.toString()
        )

        builder.pop()

        run.setLength(0)
    }

    for (column in 0..lastColumn) {
        if (column == cursorColumn) {
            flushRun()
            builder.append('▌')
        }

        if (column >= line.size) {
            continue
        }

        val cell =
            line[column]

        if (
            runStyle !=
                cell.style
        ) {
            flushRun()
            runStyle =
                cell.style
        }

        run.append(
            cell.character
        )
    }

    flushRun()

    return builder.toAnnotatedString()
}

private fun localPtySpanStyle(
    style: AnsiTerminalStyle
): SpanStyle {
    val defaultFg =
        TerminalText

    val defaultBg =
        Color(0xFF030609)

    val explicitFg =
        style.foregroundRgb
            ?.let(
                ::localAnsiColor
            )

    val explicitBg =
        style.backgroundRgb
            ?.let(
                ::localAnsiColor
            )

    val fg =
        if (style.inverse) {
            explicitBg
                ?: defaultBg
        } else {
            explicitFg
                ?: defaultFg
        }

    val bg =
        if (style.inverse) {
            explicitFg
                ?: defaultFg
        } else {
            explicitBg
        }

    return SpanStyle(
        color = fg,
        background =
            bg
                ?: Color.Unspecified,
        fontWeight =
            if (style.bold) {
                FontWeight.Bold
            } else {
                FontWeight.Normal
            },
        textDecoration =
            if (style.underline) {
                TextDecoration.Underline
            } else {
                TextDecoration.None
            }
    )
}

/*
 * Copy mode deliberately uses plain text.
 *
 * The normal terminal keeps ANSI styling line-by-line, but selectable copy
 * content must not create one SpanStyle per terminal cell. A few hundred
 * lines can otherwise produce tens of thousands of spans and block Compose's
 * UI thread while SelectionContainer measures the text.
 */
private fun renderLocalPtyCopyText(
    snapshot: AnsiTerminalSnapshot
): String =
    buildString {
        snapshot.lines.forEachIndexed { lineIndex, line ->
            val lastContentColumn =
                line.indexOfLast {
                    it.character != ' '
                }

            if (lastContentColumn >= 0) {
                for (
                    column in
                    0..lastContentColumn
                ) {
                    append(
                        line[column]
                            .character
                    )
                }
            }

            if (
                lineIndex <
                    snapshot.lines.lastIndex
            ) {
                append('\n')
            }
        }
    }

private fun renderLocalPtySnapshot(
    snapshot: AnsiTerminalSnapshot,
    showCursor: Boolean
): AnnotatedString =
    buildAnnotatedString {
        snapshot.lines.forEachIndexed { lineIndex, line ->
            val cursorColumn =
                if (
                    showCursor &&
                    snapshot.cursorVisible &&
                    lineIndex == snapshot.cursorLine
                ) {
                    snapshot.cursorColumn.coerceAtLeast(0)
                } else {
                    -1
                }

            val lastContentColumn =
                line.indexOfLast {
                    it.character != ' '
                }

            val lastColumn =
                maxOf(
                    lastContentColumn,
                    cursorColumn
                )

            if (lastColumn >= 0) {
                for (column in 0..lastColumn) {
                    if (column == cursorColumn) {
                        append('▌')
                    }

                    if (column < line.size) {
                        val cell = line[column]
                        val style = cell.style

                        val defaultFg = TerminalText
                        val defaultBg = Color(0xFF030609)
                        val explicitFg =
                            style.foregroundRgb
                                ?.let(::localAnsiColor)
                        val explicitBg =
                            style.backgroundRgb
                                ?.let(::localAnsiColor)

                        val fg =
                            if (style.inverse) {
                                explicitBg ?: defaultBg
                            } else {
                                explicitFg ?: defaultFg
                            }

                        val bg =
                            if (style.inverse) {
                                explicitFg ?: defaultFg
                            } else {
                                explicitBg
                            }

                        withStyle(
                            SpanStyle(
                                color = fg,
                                background =
                                    bg ?: Color.Unspecified,
                                fontWeight =
                                    if (style.bold) {
                                        FontWeight.Bold
                                    } else {
                                        FontWeight.Normal
                                    },
                                textDecoration =
                                    if (style.underline) {
                                        TextDecoration.Underline
                                    } else {
                                        TextDecoration.None
                                    }
                            )
                        ) {
                            append(cell.character)
                        }
                    }
                }
            }

            if (lineIndex < snapshot.lines.lastIndex) {
                append('\n')
            }
        }
    }

private fun localAnsiColor(rgb: Int): Color =
    Color(
        0xFF000000L or
            (rgb.toLong() and 0x00FFFFFFL)
    )

private fun localPtyImeDeltaWithSentinel(
    previous: String,
    next: String
): String {
    if (
        previous ==
            LOCAL_PTY_IME_SENTINEL &&
        next.isEmpty()
    ) {
        return "\u007f"
    }

    val previousPayload =
        previous.removePrefix(
            LOCAL_PTY_IME_SENTINEL
        )

    val nextPayload =
        next.removePrefix(
            LOCAL_PTY_IME_SENTINEL
        )

    if (
        nextPayload.lastOrNull()
            ?.isHighSurrogate() ==
            true
    ) {
        return ""
    }

    if (
        previousPayload.lastOrNull()
            ?.isHighSurrogate() ==
            true
    ) {
        val pending =
            previousPayload.last()

        if (
            nextPayload.length ==
                previousPayload.length + 1 &&
            nextPayload.startsWith(
                previousPayload
            ) &&
            nextPayload.lastOrNull()
                ?.isLowSurrogate() ==
                true
        ) {
            return buildString {
                append(pending)
                append(
                    nextPayload.last()
                )
            }
        }

        return localPtyImeDelta(
            previous =
                previousPayload.dropLast(1),
            next =
                nextPayload
                    .removeSuffix(
                        pending.toString()
                    )
        )
    }

    return localPtyImeDelta(
        previous = previousPayload,
        next = nextPayload
    )
}

internal data class LocalPtyImeDispatch(
    val ptyText: String,
    val pendingPaste: String?,
    val resetIme: Boolean
)

internal fun localPtyBracketedPasteDispatch(
    delta: String,
    pendingPaste: String?,
    bracketedPasteEnabled: Boolean,
    imeComposing: Boolean = false
): LocalPtyImeDispatch {
    val normalized =
        delta
            .replace(
                "\r\n",
                "\n"
            )
            .replace(
                '\r',
                '\n'
            )

    /*
     * A standalone Android IME Enter is a terminal submit key,
     * never clipboard content.
     *
     * This must be handled before bulk-paste detection because
     * normalized.contains('\n') would otherwise classify Enter
     * as a bracketed paste while Readline mode 2004 is enabled.
     *
     * Clearing pendingPaste also prevents a command pasted and
     * submitted with the accessory Enter key from contaminating
     * the following raw Y/N prompt.
     */
    if (
        normalized == "\n"
    ) {
        return LocalPtyImeDispatch(
            ptyText = "\r",
            pendingPaste = null,
            resetIme = true
        )
    }

    /*
     * Gboard can replay the whole previous editor value after
     * the hidden TextField has already been reset.
     *
     * Exact replay: ignore it.
     */
    if (
        pendingPaste != null &&
        normalized == pendingPaste
    ) {
        return LocalPtyImeDispatch(
            ptyText = "",
            pendingPaste = pendingPaste,
            resetIme = true
        )
    }

    /*
     * Most important replay case:
     *
     * paste:
     *   <entire script>
     *
     * Enter event reported by IME:
     *   <entire script> + newline
     *
     * Do NOT resend the script. Send only Enter.
     */
    if (
        pendingPaste != null &&
        normalized ==
            pendingPaste + "\n"
    ) {
        return LocalPtyImeDispatch(
            ptyText = "\r",
            pendingPaste = null,
            resetIme = true
        )
    }

    /*
     * Ordinary one-character editing after paste still goes
     * straight to Readline. Keep enough pending information to
     * recognize a later stale keyboard replay.
     */
    if (
        pendingPaste != null &&
        normalized.length == 1 &&
        normalized != "\n"
    ) {
        val updatedPending =
            if (
                normalized == "\u007f"
            ) {
                pendingPaste
                    .dropLast(1)
            } else {
                pendingPaste +
                    normalized
            }

        return LocalPtyImeDispatch(
            ptyText = normalized,
            pendingPaste =
                updatedPending,
            resetIme = false
        )
    }

    /*
     * A surrogate pair is one typed Unicode character, not a
     * multi-character clipboard paste.
     */
    val singleUnicodeCharacter =
        normalized.length == 2 &&
            normalized[0]
                .isHighSurrogate() &&
            normalized[1]
                .isLowSurrogate()

    /*
     * Gboard can deliver ordinary typed/composing text as a
     * multi-character delta (for example "ab").
     *
     * That is NOT clipboard paste. Wrapping such text with
     * ESC[200~/ESC[201~ leaks bracketed-paste markers into
     * interactive shells.
     *
     * Real clipboard paste normally has no active IME composition,
     * so preserve the existing bracketed-paste behavior there.
     */
    /*
     * Android IMEs can commit ordinary typed text as a multi-character
     * delta even when TextFieldValue.composition is already null.
     *
     * Therefore character count alone cannot identify clipboard paste.
     *
     * A single-line burst is safe to feed directly into Readline: it only
     * edits the current command and does not execute until Enter arrives.
     *
     * Multi-line input is the case that needs bracketed-paste protection,
     * because raw newlines could execute multiple commands immediately.
     */
    val bulkPaste =
        normalized.contains(
            '\n'
        )

    if (!bulkPaste) {
        return LocalPtyImeDispatch(
            ptyText = normalized,
            pendingPaste =
                pendingPaste,
            resetIme = false
        )
    }

    /*
     * Stage 11N already removes an accidental trailing submit
     * newline from a one-line clipboard payload. Multiline
     * payloads keep their internal line structure.
     */
    val pastePayload =
        localPtySuppressSingleLinePasteSubmit(
            normalized
        )

    if (pastePayload.isEmpty()) {
        return LocalPtyImeDispatch(
            ptyText = "",
            pendingPaste =
                pendingPaste,
            resetIme = true
        )
    }

    /*
     * A real terminal adds bracketed-paste delimiters only after
     * the foreground application enables DEC private mode 2004.
     *
     * Readline enables it at an editable shell prompt, but raw
     * prompts such as `read` or other interactive programs can
     * disable it. In that state the payload must be sent verbatim.
     */
    val ptyPasteText =
        if (bracketedPasteEnabled) {
            LOCAL_PTY_BRACKETED_PASTE_START +
                pastePayload +
                LOCAL_PTY_BRACKETED_PASTE_END
        } else {
            pastePayload
        }

    return LocalPtyImeDispatch(
        ptyText =
            ptyPasteText,
        pendingPaste =
            pastePayload,
        resetIme = true
    )
}

private fun localPtySuppressSingleLinePasteSubmit(
    delta: String
): String {
    /*
     * A normal keyboard Enter arrives as a one-character "\n".
     * Never suppress that.
     */
    if (delta.length <= 1) {
        return delta
    }

    /*
     * localPtyImeDelta() already normalizes CRLF/CR to LF,
     * but keeping this helper defensive makes its contract
     * explicit and safe if it is reused later.
     */
    val normalized =
        delta
            .replace(
                "\r\n",
                "\n"
            )
            .replace(
                '\r',
                '\n'
            )

    if (!normalized.endsWith('\n')) {
        return normalized
    }

    /*
     * Remove only the submit boundary of a one-line clipboard
     * payload. Examples:
     *
     *   "pwd\n"        -> "pwd"
     *   "git status\n" -> "git status"
     *
     * A multiline script stays untouched:
     *
     *   "echo a\necho b\n" -> unchanged
     */
    val withoutTrailingNewlines =
        normalized.trimEnd(
            '\n'
        )

    if (
        withoutTrailingNewlines.isBlank() ||
        withoutTrailingNewlines.contains(
            '\n'
        )
    ) {
        return normalized
    }

    return withoutTrailingNewlines
}

private fun localPtySeparateConsecutivePaste(
    previousPasteNeedsBoundary: Boolean,
    delta: String
): String {
    if (
        previousPasteNeedsBoundary &&
        delta.length > 1 &&
        delta.firstOrNull() != '\n' &&
        delta.firstOrNull() != '\r'
    ) {
        /*
         * A copied multiline shell block may not contain a final newline.
         * If another paste immediately follows, complete the pending line
         * first instead of producing strings such as "EOFcd".
         *
         * Normal single-character typing remains untouched.
         */
        return "\r" + delta
    }

    return delta
}

private fun localPtyLeavesOpenMultilinePaste(
    delta: String
): Boolean =
    (
        delta.contains('\n') ||
            delta.contains('\r')
    ) &&
        !delta.endsWith('\n') &&
        !delta.endsWith('\r')

private fun localPtyImeValue(
    next: TextFieldValue
): TextFieldValue {
    val shadow =
        localPtyImeShadow(
            next.text
        )

    /*
     * Gboard composition/selection state must survive normal edits.
     * Rebuilding a String-only field here can make Backspace replay
     * the current composing character instead of deleting it.
     */
    if (
        shadow ==
            next.text
    ) {
        return next
    }

    return TextFieldValue(
        text = shadow,
        selection =
            TextRange(
                shadow.length
            )
    )
}

private fun localPtyImeShadow(
    next: String
): String {
    val payload =
        next.removePrefix(
            LOCAL_PTY_IME_SENTINEL
        )

    return if (
        payload.contains('\n') ||
        payload.contains('\r') ||
        payload.length >
            MAX_LOCAL_PTY_IME_CHARS
    ) {
        LOCAL_PTY_IME_SENTINEL
    } else {
        LOCAL_PTY_IME_SENTINEL +
            payload
    }
}

private fun localPtyImeDelta(
    previous: String,
    next: String
): String {
    var prefix = 0

    val maxPrefix =
        minOf(
            previous.length,
            next.length
        )

    while (
        prefix < maxPrefix &&
        previous[prefix] ==
            next[prefix]
    ) {
        prefix += 1
    }

    if (
        prefix > 0 &&
        prefix < previous.length &&
        previous[prefix - 1].isHighSurrogate() &&
        previous[prefix].isLowSurrogate()
    ) {
        prefix -= 1
    }

    val removedText =
        previous.substring(prefix)

    val removed =
        removedText.codePointCount(
            0,
            removedText.length
        )

    return buildString {
        repeat(removed) {
            append('\u007f')
        }

        append(
            next.substring(prefix)
                .replace(
                    "\r\n",
                    "\n"
                )
                .replace(
                    '\r',
                    '\n'
                )
        )
    }
}

internal fun localPtyPromptAnswer(
    answer: Char
): String {
    val normalized =
        answer.lowercaseChar()

    require(
        normalized == 'y' ||
            normalized == 'n'
    ) {
        "Prompt cevabı yalnız Y veya N olabilir."
    }

    /*
     * Send answer and submit boundary in ONE PTY write.
     * This prevents coroutine/IME ordering races in interactive
     * line-based prompts such as GitHub CLI (Y/n).
     */
    return "$normalized\r"
}


@Composable
private fun PtyKey(
    label: String,
    enabled: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    OutlinedButton(
        enabled = enabled,
        onClick = onClick,
        modifier =
            modifier.heightIn(min = 48.dp),
        colors =
            ButtonDefaults.outlinedButtonColors(
                containerColor =
                    TerminalShortcutMatteGray,
                contentColor =
                    TerminalShortcutMatteText,
                disabledContainerColor =
                    TerminalShortcutMatteGrayDisabled,
                disabledContentColor =
                    TerminalShortcutMatteTextDisabled
            ),
        contentPadding =
            PaddingValues(
                horizontal = 3.dp,
                vertical = 4.dp
            )
    ) {
        Text(
            label,
            fontFamily =
                FontFamily.Monospace,
            fontWeight =
                FontWeight.Bold,
            fontSize =
                when (label) {
                    "⌫",
                    "↵",
                    "↑",
                    "↓",
                    "←",
                    "→" -> 18.sp

                    "ESC",
                    "TAB",
                    "pwd",
                    "ls",
                    "A−",
                    "A+" -> 14.sp

                    else -> 13.sp
                }
        )
    }
}

/*
 * Matte terminal shortcut palette.
 * These colors affect only PtyKey buttons.
 */
private val TerminalShortcutMatteGray =
    Color(0xFF4A4F55)

private val TerminalShortcutMatteGrayDisabled =
    Color(0xFF34383D)

private val TerminalShortcutMatteText =
    Color(0xFFF2F3F4)

private val TerminalShortcutMatteTextDisabled =
    Color(0xFF9DA2A8)

internal fun localPtyInputWriteChunks(
    text: String,
    maxChunkChars: Int =
        LOCAL_PTY_INPUT_WRITE_CHUNK_CHARS
): Sequence<String> {
    require(
        maxChunkChars >= 2
    )

    if (text.isEmpty()) {
        return emptySequence()
    }

    return sequence {
        var start = 0

        while (
            start < text.length
        ) {
            var end =
                minOf(
                    text.length,
                    start + maxChunkChars
                )

            /*
             * Never split an UTF-16 surrogate pair between two PTY
             * writes. Otherwise an emoji or supplementary Unicode
             * character could be corrupted at the chunk boundary.
             */
            if (
                end < text.length &&
                end > start &&
                text[end - 1]
                    .isHighSurrogate() &&
                text[end]
                    .isLowSurrogate()
            ) {
                end -= 1
            }

            if (
                end <= start
            ) {
                end =
                    minOf(
                        text.length,
                        start + maxChunkChars
                    )
            }

            yield(
                text.substring(
                    start,
                    end
                )
            )

            start = end
        }
    }
}


private const val LOCAL_PTY_INPUT_WRITE_CHUNK_CHARS =
    16_384

private const val LOCAL_PTY_VALIDATED_PASTE_LINES =
    20_000


private const val LOCAL_PTY_BRACKETED_PASTE_START =
    "\u001b[200~"

private const val LOCAL_PTY_BRACKETED_PASTE_END =
    "\u001b[201~"

private const val LOCAL_PTY_IME_SENTINEL =
    "\u2063"

private const val MAX_LOCAL_PTY_IME_CHARS =
    2_048

/*
 * SelectionContainer is intentionally bounded. Full history remains
 * available in normal virtualized terminal mode.
 */
private const val COPY_MODE_MAX_LINES =
    500

private const val COPY_MODE_CONTEXT_BEFORE_LINES =
    80

private const val AUTO_FOLLOW_MARGIN_LINES =
    2

private const val RESIZE_DEBOUNCE_MS =
    140L

private const val FONT_PERSIST_DEBOUNCE_MS =
    250L
