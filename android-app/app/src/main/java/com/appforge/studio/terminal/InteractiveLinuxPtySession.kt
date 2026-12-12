package com.appforge.studio.terminal

import android.content.Context
import android.os.ParcelFileDescriptor
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStreamReader
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class InteractiveLinuxPtySession(
    context: Context
) : AutoCloseable {
    private val appContext =
        context.applicationContext

    private val packagedEngine =
        PackagedLinuxEngine(
            appContext
        )

    private val scope =
        CoroutineScope(
            SupervisorJob() +
                Dispatchers.IO
        )

    private val running =
        AtomicBoolean(false)

    @Volatile
    private var process: AppForgePtyProcess? =
        null

    private val startupGate = PtyStartupGate()
    // Separate ownership/descriptor transition from slow preparation and IO.
    private val lifecycleLock = Any()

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

    val isRunning: Boolean
        get() = running.get()

    @OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
    suspend fun start(
        rootfs: File,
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
            withContext(
                Dispatchers.IO
            ) {
                val launcher =
                    packagedEngine
                        .requireLauncher()

                val arguments =
                    ProrootPinnedRuntime
                        .buildInteractiveShellArguments(
                            rootfs = rootfs,
                            workspace = workspace
                        )

                val runtimeTemp =
                    File(
                        rootfs.parentFile
                            ?: rootfs,
                        "proroot-tmp"
                    ).apply {
                        mkdirs()
                    }.canonicalFile

                val spawned =
                    AppForgePtyBridge.spawn(
                        executable =
                            launcher.absolutePath,
                        arguments =
                            arguments,
                        environment =
                            mapOf(
                                "PROROOT_TMP_DIR" to
                                    runtimeTemp.absolutePath,
                                "HOME" to "/root",
                                "TERM" to
                                    "xterm-256color",
                                "COLORTERM" to
                                    "truecolor",
                                "LANG" to
                                    "C.UTF-8",
                                "PATH" to
                                    "/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin"
                            ),
                        workingDirectory =
                            appContext.filesDir
                                .canonicalPath,
                        rows = rows,
                        columns = columns
                    )

                pending=spawned
                synchronized(lifecycleLock) {
                startupGate.requireHandoff()
                process = spawned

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
                                    CharArray(
                                        2_048
                                    )

                                while (
                                    running.get() && process===spawned
                                ) {
                                    val count =
                                        reader.read(
                                            buffer
                                        )

                                    if (count < 0) {
                                        break
                                    }

                                    if (count > 0) {
                                        onOutput(
                                            String(
                                                buffer,
                                                0,
                                                count
                                            )
                                        )
                                    }
                                }
                            }
                        }.onFailure {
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

    suspend fun write(
        text: String
    ) {
        if (
            text.isEmpty() ||
            !running.get()
        ) {
            return
        }

        withContext(
            Dispatchers.IO
        ) {
            synchronized(this@InteractiveLinuxPtySession) {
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

    suspend fun sendControlC() {
        write("\u0003")
    }

    suspend fun resize(
        rows: Int,
        columns: Int
    ): Boolean =
        withContext(
            Dispatchers.IO
        ) {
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
            scope.cancel()
        }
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

        process = null
    }
}
