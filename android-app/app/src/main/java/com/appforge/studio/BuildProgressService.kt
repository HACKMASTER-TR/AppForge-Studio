package com.appforge.studio

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.appforge.studio.build.BuildApiClient
import com.appforge.studio.build.DeviceBuildEngine
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONArray

internal data class ActiveBuildReference(
    val buildId: String,
    val serverUrl: String,
    val apiKey: String,
    val appName: String,
    val projectKey: String?,
    val startedAtMs: Long?
)

/**
 * Normal build ve 5 Build Testi'ni uygulama arka plandayken
 * foreground service olarak izler.
 */
class BuildProgressService : Service() {

    private val serviceScope =
        CoroutineScope(
            SupervisorJob() +
                Dispatchers.IO
        )

    private var monitorJob: Job? =
        null

    /*
     * BUILD_TERMINAL_NOTIFICATION_PERSIST_V1_1
     *
     * Terminal build result becomes a normal tappable notification and
     * must survive Service teardown.
     */
    private var preserveTerminalNotificationOnDestroy =
        false

    override fun onStartCommand(
        intent: Intent?,
        flags: Int,
        startId: Int
    ): Int {

        /* FOREGROUND_NOTIFICATION_IMMEDIATE_V1
         * Active build tracking is foreground from the moment the user
         * starts the build. App visibility must not delay the FGS.
         */

        val prefs =
            getSharedPreferences(
                PREFS,
                Context.MODE_PRIVATE
            )

        val mode =
            intent
                ?.getStringExtra(
                    EXTRA_MODE
                )
                ?: prefs.getString(
                    EXTRA_MODE,
                    MODE_SINGLE
                )
                ?: MODE_SINGLE

        val serverUrl =
            intent
                ?.getStringExtra(
                    EXTRA_SERVER_URL
                )
                ?: prefs.getString(
                    EXTRA_SERVER_URL,
                    ""
                )
                .orEmpty()

        val apiKey =
            intent
                ?.getStringExtra(
                    EXTRA_API_KEY
                )
                ?: prefs.getString(
                    EXTRA_API_KEY,
                    ""
                )
                .orEmpty()

        val appName =
            intent
                ?.getStringExtra(
                    EXTRA_APP_NAME
                )
                ?: prefs.getString(
                    EXTRA_APP_NAME,
                    "AppForge uygulaması"
                )
                .orEmpty()

        if (serverUrl.isBlank()) {
            stopSelf(startId)
            return START_NOT_STICKY
        }

        createChannel()

        if (mode == MODE_BATCH) {
            startBuildForeground(
                notification(
                    appName =
                        "AppForge Studio",
                    text =
                        "5 Build Testi arka planda hazırlanıyor",
                    progress = 0,
                    ongoing = true,
                    buildId = null,
                    serverUrl = serverUrl
                )
            )
        } else {
            val buildId =
                intent
                    ?.getStringExtra(
                        EXTRA_BUILD_ID
                    )
                    ?: prefs.getString(
                        EXTRA_BUILD_ID,
                        null
                    )
                    ?: run {
                        stopSelf(startId)
                        return START_NOT_STICKY
                    }

            val initialSnapshot = DeviceBuildEngine.snapshot(buildId)
            val initialProgress = initialSnapshot?.let {
                AppForgeBuildProgress.visible(it.status, it.progress)
            } ?: 0

            startBuildForeground(
                notification(
                    appName = appName,
                    text = if (initialSnapshot != null) {
                        "Derleme devam ediyor • %$initialProgress"
                    } else {
                        "Derleme arka planda hazırlanıyor"
                    },
                    progress = initialProgress,
                    ongoing = true,
                    buildId = buildId,
                    serverUrl = serverUrl
                )
            )
        }

        // A pending FGS launch must satisfy Android's startForeground contract
        // even if the host resumed before delivery. Then release the tracker.
        if (mode == MODE_SINGLE && hostVisible) {
            preserveTerminalNotificationOnDestroy = false
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf(startId)
            return START_NOT_STICKY
        }

        monitorJob?.cancel()

        monitorJob =
            serviceScope.launch {

                val client =
                    BuildApiClient(
                        this@BuildProgressService,
                        serverUrl,
                        apiKey
                    )

                if (mode == MODE_BATCH) {
                    monitorBatch(
                        client = client,
                        startId = startId,
                        serverUrl = serverUrl
                    )
                } else {
                    val buildId =
                        prefs.getString(
                            EXTRA_BUILD_ID,
                            null
                        )
                            ?: return@launch

                    monitorSingle(
                        client = client,
                        startId = startId,
                        appName = appName,
                        buildId = buildId,
                        serverUrl = serverUrl
                    )
                }
            }

        /*
         * Sistem servisi bellek baskısı nedeniyle kapatırsa
         * SharedPreferences'taki aktif build bilgisiyle
         * yeniden başlatabilsin.
         */
        return START_STICKY
    }

    private suspend fun monitorSingle(
        client: BuildApiClient,
        startId: Int,
        appName: String,
        buildId: String,
        serverUrl: String
    ) {
        var lastVisibleProgress = DeviceBuildEngine.snapshot(buildId)?.let {
            AppForgeBuildProgress.visible(it.status, it.progress)
        } ?: 0

        while (true) {
            try {
                val status = client.getBuild(buildId)
                val normalized = status.status.trim().lowercase()
                val active = normalized !in TERMINAL_STATES
                val visibleProgress =
                    AppForgeBuildProgress.visible(status.status, status.progress)
                lastVisibleProgress = visibleProgress

                val text = if (active) {
                    "Derleme devam ediyor • %$visibleProgress"
                } else {
                    when (normalized) {
                        "success" -> "Derleme hazır. Çıktıyı AppForge Studio'dan indirebilirsin."
                        "cancelled", "canceled" -> "Derleme iptal edildi • %$visibleProgress"
                        else -> "Derleme tamamlanamadı • %$visibleProgress • ayrıntılar için AppForge Studio'yu aç."
                    }
                }

                if (active) showNotification(
                    appName = appName,
                    text = text,
                    progress = visibleProgress,
                    ongoing = true,
                    buildId = buildId,
                    serverUrl = serverUrl
                )

                if (!active) {
                    /*
                     * BUILD_TERMINAL_NOTIFICATION_PERSIST_V1_1
                     * showNotification() has already converted the active
                     * progress entry into a terminal result notification.
                     */
                    preserveTerminalNotificationOnDestroy = false
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    getSystemService(NotificationManager::class.java).cancel(NOTIFICATION_ID)

                    stopSelf(
                        startId
                    )

                    return
                }
            } catch (error: Throwable) {
                if (error is kotlinx.coroutines.CancellationException) throw error
                showNotification(
                    appName = appName,
                    text = "Derleme cihazda devam ediyor • %$lastVisibleProgress • durum yeniden okunacak",
                    progress = lastVisibleProgress,
                    ongoing = true,
                    buildId = buildId,
                    serverUrl = serverUrl
                )
            }
            delay(1_000L)
        }
    }

    private suspend fun monitorBatch(
        client: BuildApiClient,
        startId: Int,
        serverUrl: String
    ) {
        while (true) {

            val prefs =
                getSharedPreferences(
                    PREFS,
                    Context.MODE_PRIVATE
                )

            val total =
                prefs.getInt(
                    EXTRA_BATCH_TOTAL,
                    5
                )
                    .coerceAtLeast(
                        1
                    )

            val ids =
                readBatchIds(
                    prefs.getString(
                        EXTRA_BATCH_IDS,
                        "[]"
                    )
                )

            /*
             * #4/#5 henüz istemci tarafındaki 3 paralel
             * slot kapısından geçmemiş olabilir.
             */
            if (ids.isEmpty()) {
                showNotification(
                    appName =
                        "AppForge Studio",
                    text =
                        "5 Build Testi • build'ler hazırlanıyor",
                    progress = 0,
                    ongoing = true,
                    buildId = null,
                    serverUrl = serverUrl
                )

                delay(
                    2_000L
                )

                continue
            }

            var success =
                0

            var failed =
                0

            var progressSum =
                0

            var networkProblem =
                false

            for (buildId in ids) {
                try {
                    val status =
                        client.getBuild(
                            buildId
                        )

                    val normalized =
                        status.status
                            .trim()
                            .lowercase()

                    progressSum +=
                        if (
                            normalized ==
                            "success"
                        ) {
                            100
                        } else {
                            AppForgeBuildProgress.visible(
                                status.status,
                                status.progress
                            )
                        }

                    when (normalized) {
                        "success" ->
                            success += 1

                        "failed",
                        "cancelled",
                        "canceled" ->
                            failed += 1
                    }
                } catch (_: Throwable) {
                    networkProblem =
                        true
                }
            }

            val finished =
                success +
                    failed

            val submitted =
                ids.size
                    .coerceAtMost(
                        total
                    )

            val averageProgress =
                (
                    progressSum /
                        total
                )
                    .coerceIn(
                        0,
                        100
                    )

            val allFinished =
                submitted >=
                    total &&
                    finished >=
                    total

            if (allFinished) {
                val text =
                    if (
                        success ==
                        total
                    ) {
                        "$success/$total build başarılı."
                    } else {
                        "$success/$total build başarılı • $failed başarısız."
                    }

                showNotification(
                    appName =
                        "5 Build Testi",
                    text = text,
                    progress = 100,
                    ongoing = false,
                    buildId =
                        ids.firstOrNull(),
                    serverUrl = serverUrl
                )

                preserveTerminalNotificationOnDestroy =
                    true

                clear(
                    this@BuildProgressService
                )

                stopForeground(
                    STOP_FOREGROUND_DETACH
                )

                stopSelf(
                    startId
                )

                return
            }

            val text =
                when {
                    networkProblem ->
                        "5 Build Testi • $finished/$total tamamlandı • bağlantı yeniden deneniyor"

                    submitted <
                        total ->
                        "5 Build Testi • $finished/$total tamamlandı • $submitted/$total gönderildi"

                    else ->
                        "5 Build Testi • $finished/$total tamamlandı"
                }

            showNotification(
                appName =
                    "AppForge Studio",
                text = text,
                progress =
                    averageProgress,
                ongoing = true,
                buildId =
                    ids.firstOrNull(),
                serverUrl = serverUrl
            )

            delay(
                3_000L
            )
        }
    }

    /*
     * APPFORGE_FGS_POLICY_ALIGNMENT_V2
     *
     * Android 15+ limits dataSync foreground service time.
     * Stop immediately when the platform reports the timeout.
     * Persisted build identity is deliberately kept so the UI can
     * reconcile the real DeviceBuildEngine state when reopened.
     */
    override fun onTimeout(
        startId: Int,
        fgsType: Int
    ) {
        monitorJob?.cancel()

        preserveTerminalNotificationOnDestroy =
            false

        runCatching {
            stopForeground(
                STOP_FOREGROUND_REMOVE
            )
        }

        getSystemService(
            NotificationManager::class.java
        )
            .cancel(
                NOTIFICATION_ID
            )

        serviceScope.cancel()

        stopSelf(
            startId
        )
    }

    override fun onDestroy() {
        monitorJob?.cancel()

        /*
         * BUILD_TERMINAL_NOTIFICATION_PERSIST_V1_1
         *
         * Normal Service teardown removes an active progress notification.
         * A proven terminal result is detached and deliberately preserved
         * so the user can tap it after the build has completed.
         */
        if (
            preserveTerminalNotificationOnDestroy
        ) {
            runCatching {
                stopForeground(
                    Service.STOP_FOREGROUND_DETACH
                )
            }
        } else {
            runCatching {
                stopForeground(
                    Service.STOP_FOREGROUND_REMOVE
                )
            }

            getSystemService(
                NotificationManager::class.java
            )
                .cancel(
                    NOTIFICATION_ID
                )
        }

        serviceScope.cancel()

        super.onDestroy()
    }

    override fun onBind(
        intent: Intent?
    ): IBinder? =
        null

    private fun startBuildForeground(
        notification: android.app.Notification
    ) {
        ServiceCompat.startForeground(
            this,
            NOTIFICATION_ID,
            notification,
            ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC
        )
    }

    private fun createChannel() {
        getSystemService(
            NotificationManager::class.java
        ).createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                "AppForge derlemeleri",
                NotificationManager.IMPORTANCE_LOW
            )
        )
    }

    private fun showNotification(
        appName: String,
        text: String,
        progress: Int,
        ongoing: Boolean,
        buildId: String?,
        serverUrl: String
    ) {
        getSystemService(
            NotificationManager::class.java
        ).notify(
            NOTIFICATION_ID,
            notification(
                appName = appName,
                text = text,
                progress = progress,
                ongoing = ongoing,
                buildId = buildId,
                serverUrl = serverUrl
            )
        )
    }

    private fun notification(
        appName: String,
        text: String,
        progress: Int,
        ongoing: Boolean,
        buildId: String?,
        serverUrl: String
    ): android.app.Notification {

        val requestCode =
            buildId
                ?.hashCode()
                ?: NOTIFICATION_ID

        val contentIntent =
            PendingIntent.getActivity(
                this,
                requestCode,
                Intent(
                    this,
                    MainActivity::class.java
                ).apply {
                    putExtra(
                        "appforge_open_builds",
                        true
                    )

                    if (
                        !buildId.isNullOrBlank()
                    ) {
                        putExtra(
                            "appforge_build_id",
                            buildId
                        )
                    }

                    putExtra(
                        "appforge_build_server_url",
                        serverUrl
                    )

                    // ACTIVE_BUILD_NOTIFICATION_RETURN_V2
                    addFlags(
                        Intent.FLAG_ACTIVITY_REORDER_TO_FRONT or
                            Intent.FLAG_ACTIVITY_SINGLE_TOP
                    )
                },
                PendingIntent.FLAG_UPDATE_CURRENT or
                    PendingIntent.FLAG_IMMUTABLE
            )

        return NotificationCompat
            .Builder(
                this,
                CHANNEL_ID
            )
            .setSmallIcon(
                android.R.drawable.stat_sys_upload
            )
            .setContentTitle(
                if (
                    ongoing
                ) {
                    "$appName • %${progress.coerceIn(0, 100)}"
                } else {
                    appName
                }
            )
            .setContentText(
                text
            )
            .setContentIntent(
                contentIntent
            )
            .setOnlyAlertOnce(
                true
            )
            /* BUILD_NOTIFICATION_IMMEDIATE_DISPLAY_V21_4 */
            .setForegroundServiceBehavior(
                NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE
            )
            .setOngoing(
                ongoing
            )
            .setAutoCancel(
                !ongoing
            )
            .setProgress(
                100,
                progress.coerceIn(
                    0,
                    100
                ),
                progress <=
                    0 &&
                    ongoing
            )
            .build()
    }

    companion object {

        private const val CHANNEL_ID =
            "appforge_build_progress"

        private const val NOTIFICATION_ID =
            7412

        @Volatile private var hostVisible = false

        private const val PREFS =
            "appforge_background_build"

        private const val EXTRA_MODE =
            "mode"

        private const val MODE_SINGLE =
            "single"

        private const val MODE_BATCH =
            "batch"

        private const val EXTRA_BUILD_ID =
            "build_id"

        private const val EXTRA_SERVER_URL =
            "server_url"

        private const val EXTRA_API_KEY =
            "api_key"

        private const val EXTRA_APP_NAME =
            "app_name"

        private const val EXTRA_PROJECT_KEY =
            "project_key"

        private const val EXTRA_STARTED_AT_MS =
            "started_at_ms"

        private const val EXTRA_BATCH_IDS =
            "batch_ids"

        private const val EXTRA_BATCH_TOTAL =
            "batch_total"

        private val TERMINAL_STATES =
            setOf(
                "success",
                "failed",
                "cancelled",
                "canceled"
            )

        fun track(
            context: Context,
            buildId: String,
            serverUrl: String,
            apiKey: String,
            appName: String,
            projectKey: String,
            startedAtMs: Long
        ) {
            context
                .getSharedPreferences(
                    PREFS,
                    Context.MODE_PRIVATE
                )
                .edit()
                .putString(
                    EXTRA_MODE,
                    MODE_SINGLE
                )
                .putString(
                    EXTRA_BUILD_ID,
                    buildId
                )
                .putString(
                    EXTRA_SERVER_URL,
                    serverUrl
                )
                .putString(
                    EXTRA_API_KEY,
                    apiKey
                )
                .putString(
                    EXTRA_APP_NAME,
                    appName
                )
                .putString(
                    EXTRA_PROJECT_KEY,
                    projectKey
                )
                .putLong(
                    EXTRA_STARTED_AT_MS,
                    startedAtMs
                )
                .remove(
                    EXTRA_BATCH_IDS
                )
                .remove(
                    EXTRA_BATCH_TOTAL
                )
                .apply()

            // The visible Activity owns single-build polling; retain identity
            // for reentry and start foreground tracking only when it leaves.
            if (!hostVisible) startPending(context)
        }

        fun trackBatch(
            context: Context,
            serverUrl: String,
            apiKey: String,
            totalBuilds: Int = 5
        ) {
            context
                .getSharedPreferences(
                    PREFS,
                    Context.MODE_PRIVATE
                )
                .edit()
                .putString(
                    EXTRA_MODE,
                    MODE_BATCH
                )
                .putString(
                    EXTRA_SERVER_URL,
                    serverUrl
                )
                .putString(
                    EXTRA_API_KEY,
                    apiKey
                )
                .putString(
                    EXTRA_APP_NAME,
                    "5 Build Testi"
                )
                .putString(
                    EXTRA_BATCH_IDS,
                    "[]"
                )
                .putInt(
                    EXTRA_BATCH_TOTAL,
                    totalBuilds
                )
                .remove(
                    EXTRA_BUILD_ID
                )
                .remove(
                    EXTRA_PROJECT_KEY
                )
                .remove(
                    EXTRA_STARTED_AT_MS
                )
                .apply()

            /* FOREGROUND_NOTIFICATION_IMMEDIATE_V1 */
            startPending(context)
        }

        fun addBatchBuild(
            context: Context,
            buildId: String
        ) {
            if (
                buildId.isBlank()
            ) {
                return
            }

            val prefs =
                context.getSharedPreferences(
                    PREFS,
                    Context.MODE_PRIVATE
                )

            val ids =
                readBatchIds(
                    prefs.getString(
                        EXTRA_BATCH_IDS,
                        "[]"
                    )
                )
                    .toMutableList()

            if (
                buildId !in
                ids
            ) {
                ids.add(
                    buildId
                )
            }

            prefs
                .edit()
                .putString(
                    EXTRA_BATCH_IDS,
                    JSONArray(
                        ids
                    ).toString()
                )
                .apply()
        }

        internal fun activeSingleBuild(
            context: Context
        ): ActiveBuildReference? {
            val prefs =
                context.getSharedPreferences(
                    PREFS,
                    Context.MODE_PRIVATE
                )

            if (
                prefs.getString(
                    EXTRA_MODE,
                    null
                ) !=
                MODE_SINGLE
            ) {
                return null
            }

            val buildId =
                prefs.getString(
                    EXTRA_BUILD_ID,
                    null
                )
                    ?.takeIf {
                        it.isNotBlank()
                    }
                    ?: return null

            return ActiveBuildReference(
                buildId = buildId,
                serverUrl =
                    prefs.getString(
                        EXTRA_SERVER_URL,
                        ""
                    ).orEmpty(),
                apiKey =
                    prefs.getString(
                        EXTRA_API_KEY,
                        ""
                    ).orEmpty(),
                appName =
                    prefs.getString(
                        EXTRA_APP_NAME,
                        "AppForge uygulaması"
                    ).orEmpty(),
                projectKey =
                    prefs.getString(
                        EXTRA_PROJECT_KEY,
                        null
                    )
                        ?.takeIf {
                            it.isNotBlank()
                        },
                startedAtMs =
                    prefs.getLong(
                        EXTRA_STARTED_AT_MS,
                        0L
                    )
                        .takeIf {
                            it > 0L
                        }
            )
        }

        fun startPending(
            context: Context
        ) {
            /* FOREGROUND_NOTIFICATION_IMMEDIATE_V1
             * Foreground visibility no longer suppresses the build FGS.
             */

            val prefs =
                context.getSharedPreferences(
                    PREFS,
                    Context.MODE_PRIVATE
                )

            val mode =
                prefs.getString(
                    EXTRA_MODE,
                    null
                )
                    ?: return

            if (
                mode ==
                MODE_SINGLE &&
                prefs.getString(
                    EXTRA_BUILD_ID,
                    null
                ).isNullOrBlank()
            ) {
                return
            }

            if (mode == MODE_SINGLE && hostVisible) return
            if (mode == MODE_SINGLE) {
                val id = prefs.getString(EXTRA_BUILD_ID, null) ?: return
                val snapshot = DeviceBuildEngine.snapshot(id)
                if (snapshot?.status?.trim()?.lowercase() in TERMINAL_STATES) return
            }

            ContextCompat
                .startForegroundService(
                    context,
                    Intent(
                        context,
                        BuildProgressService::class.java
                    ).apply {
                        putExtra(
                            EXTRA_MODE,
                            mode
                        )

                        putExtra(
                            EXTRA_BUILD_ID,
                            prefs.getString(
                                EXTRA_BUILD_ID,
                                null
                            )
                        )

                        putExtra(
                            EXTRA_SERVER_URL,
                            prefs.getString(
                                EXTRA_SERVER_URL,
                                ""
                            )
                        )

                        putExtra(
                            EXTRA_API_KEY,
                            prefs.getString(
                                EXTRA_API_KEY,
                                ""
                            )
                        )

                        putExtra(
                            EXTRA_APP_NAME,
                            prefs.getString(
                                EXTRA_APP_NAME,
                                "AppForge uygulaması"
                            )
                        )
                    }
                )
        }

        /* FOREGROUND_NOTIFICATION_IMMEDIATE_V1
         * Visibility changes do not own the foreground-service lifecycle.
         * The build itself owns it.
         */
        fun onHostResumed(context: Context) {
            hostVisible = true
            val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            if (prefs.getString(EXTRA_MODE, null) != MODE_BATCH) {
                // Stopping the monitor does not cancel DeviceBuildEngine or erase
                // the saved build identity used to reconnect after recreation.
                stop(context)
            }
        }

        fun onHostPaused(context: Context) {
            hostVisible = false
            if (activeSingleBuild(context) != null) {
                // onPause is the visible-to-background handoff. If Android
                // rejects the service start, do not crash or cancel the build.
                runCatching { startPending(context) }
                    .onFailure { android.util.Log.w("AppForgeBuild", "Background tracker start failed", it) }
            }
        }

        fun stop(
            context: Context
        ) {
            context.stopService(
                Intent(context, BuildProgressService::class.java)
            )
            context.getSystemService(NotificationManager::class.java)
                .cancel(NOTIFICATION_ID)
        }

        /*
         * BUILD_TERMINAL_NOTIFICATION_ACK_V1_3
         *
         * Terminal result notifications survive Service teardown, then are
         * dismissed after the user taps the terminal result.
         */
        fun dismissTerminalResultNotification(
            context: Context
        ) {
            context
                .getSystemService(
                    NotificationManager::class.java
                )
                .cancel(
                    NOTIFICATION_ID
                )
        }

        internal fun clearIfMatches(context:Context,buildId:String) {
            if(activeSingleBuild(context)?.buildId==buildId) clear(context)
        }

        fun clear(
            context: Context
        ) {
            context
                .getSharedPreferences(
                    PREFS,
                    Context.MODE_PRIVATE
                )
                .edit()
                .clear()
                .apply()
        }

        private fun readBatchIds(
            raw: String?
        ): List<String> {
            return try {
                val array =
                    JSONArray(
                        raw ?: "[]"
                    )

                buildList {
                    for (
                        index in
                        0 until
                            array.length()
                    ) {
                        val id =
                            array
                                .optString(
                                    index
                                )
                                .trim()

                        if (
                            id.isNotBlank()
                        ) {
                            add(
                                id
                            )
                        }
                    }
                }
            } catch (_: Throwable) {
                emptyList()
            }
        }
    }
}
