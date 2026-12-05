package dev.archdroid

import java.io.BufferedReader
import java.io.BufferedWriter
import java.io.InputStreamReader
import java.io.OutputStreamWriter
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class ShellSession(private val workingDirectory: String) {
    private val executor = Executors.newSingleThreadExecutor()
    private val alive = AtomicBoolean(true)
    private var process: Process? = null
    private var writer: BufferedWriter? = null
    private val _output = MutableStateFlow("ArchDroid Android shell\n")
    val output = _output.asStateFlow()

    init { startShell() }

    @Synchronized
    private fun startShell() {
        if (!alive.get()) return
        try {
            val shell = ProcessBuilder("/system/bin/sh")
                .directory(java.io.File(workingDirectory))
                .redirectErrorStream(true)
                .apply {
                    environment()["HOME"] = workingDirectory
                    environment()["TERM"] = "xterm-256color"
                    environment()["PATH"] = "/system/bin:/system/xbin"
                }
                .start()
            process = shell
            writer = BufferedWriter(OutputStreamWriter(shell.outputStream))
            executor.execute {
                try {
                    InputStreamReader(shell.inputStream).use { reader ->
                        val buffer = CharArray(4096)
                        while (alive.get()) {
                            val count = reader.read(buffer, 0, buffer.size)
                            if (count < 0) break
                            if (count > 0) append(String(buffer, 0, count))
                        }
                    }
                } catch (t: Throwable) {
                    if (alive.get()) append("[shell output error: ${t.message}]\n")
                }
                if (alive.get()) append("[shell process exited]\n")
            }
        } catch (t: Throwable) {
            append("[unable to start Android shell: ${t.message}]\n")
        }
    }

    @Synchronized
    fun execute(command: String) {
        if (command.isBlank() || !alive.get()) return
        append("$ $command\n")
        try {
            writer?.apply {
                write(command)
                newLine()
                flush()
            } ?: append("[shell is not available]\n")
        } catch (t: Throwable) {
            append("[command write failed: ${t.message}]\n")
        }
    }

    @Synchronized
    fun sendControl(value: String) {
        if (!alive.get()) return
        try {
            writer?.apply { write(value); flush() }
        } catch (_: Throwable) { }
    }

    @Synchronized
    fun interrupt() {
        process?.destroy()
        append("^C\n[Android shell interrupted]\n")
        startShell()
    }

    private fun append(value: String) {
        _output.value = (_output.value + value).takeLast(120_000)
    }

    @Synchronized
    fun close() {
        if (!alive.compareAndSet(true, false)) return
        try { writer?.close() } catch (_: Throwable) { }
        process?.destroy()
        executor.shutdownNow()
    }
}
