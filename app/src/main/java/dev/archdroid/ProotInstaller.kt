package dev.archdroid

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission

object ProotInstaller {
    data class Result(val installed: Boolean, val message: String)

    fun isInstalled(context: Context): Boolean =
        File(context.filesDir, "proot/root/bin/proot").canExecute() &&
            File(context.filesDir, "proot/.installed").isFile

    suspend fun install(context: Context): Result = withContext(Dispatchers.IO) {
        if (isInstalled(context)) return@withContext Result(true, "PRoot runtime already installed")
        val staging = File(context.filesDir, "proot.installing")
        staging.deleteRecursively()
        if (!staging.mkdirs()) return@withContext Result(false, "Cannot create PRoot staging directory")
        try {
            context.assets.open("proot-android-aarch64.tar.gz").use { raw ->
                GzipCompressorInputStream(BufferedInputStream(raw, 64 * 1024), true).use { gzip ->
                    TarArchiveInputStream(gzip).use { tar ->
                        while (true) {
                            val entry = tar.nextEntry ?: break
                            val name = entry.name.removePrefix("./").removePrefix("/")
                            if (!name.startsWith("root/")) continue
                            val relative = name.removePrefix("root/")
                            if (relative.isBlank()) continue
                            val base = staging.toPath().resolve("root").normalize()
                            val target = base.resolve(relative).normalize()
                            if (!target.startsWith(base)) error("Unsafe PRoot archive path: ${entry.name}")
                            if (entry.isDirectory) {
                                Files.createDirectories(target)
                            } else if (entry.isSymbolicLink) {
                                Files.createDirectories(target.parent)
                                val link = java.nio.file.Paths.get(entry.linkName)
                                val resolved = if (link.isAbsolute) base.resolve(link.toString().removePrefix("/")).normalize()
                                                else target.parent.resolve(link).normalize()
                                if (!resolved.startsWith(base)) error("Unsafe PRoot symlink: ${entry.name}")
                                Files.deleteIfExists(target)
                                Files.createSymbolicLink(target, if (link.isAbsolute) target.parent.relativize(resolved) else link)
                            } else if (entry.isFile) {
                                Files.createDirectories(target.parent)
                                FileOutputStream(target.toFile()).use { out ->
                                    val buffer = ByteArray(16 * 1024)
                                    var remaining = entry.size
                                    while (remaining > 0) {
                                        val n = tar.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                                        if (n < 0) error("Truncated PRoot archive at ${entry.name}")
                                        out.write(buffer, 0, n)
                                        remaining -= n
                                    }
                                }
                                if ((entry.mode and 0x49) != 0) {
                                    try {
                                        Files.setPosixFilePermissions(target, setOf(
                                            PosixFilePermission.OWNER_READ, PosixFilePermission.OWNER_WRITE,
                                            PosixFilePermission.OWNER_EXECUTE, PosixFilePermission.GROUP_READ,
                                            PosixFilePermission.GROUP_EXECUTE, PosixFilePermission.OTHERS_READ,
                                            PosixFilePermission.OTHERS_EXECUTE
                                        ))
                                    } catch (_: Exception) { target.toFile().setExecutable(true, true) }
                                }
                            }
                        }
                    }
                }
            }
            val proot = File(staging, "root/bin/proot")
            if (!proot.isFile) error("PRoot executable missing from bundled runtime")
            proot.setExecutable(true, true)
            File(staging, ".installed").writeText("source=green-green-avk/build-proot-android\nversion=0.15\n")
            val destination = File(context.filesDir, "proot")
            destination.deleteRecursively()
            if (!staging.renameTo(destination)) error("Could not finalize PRoot installation")
            Result(true, "PRoot runtime installed")
        } catch (t: Throwable) {
            staging.deleteRecursively()
            Result(false, "PRoot installation failed: ${t.message ?: t.javaClass.simpleName}")
        }
    }

    fun command(context: Context): List<String> {
        val rootfs = File(context.filesDir, "arch-rootfs").absolutePath
        val proot = File(context.filesDir, "proot/root/bin/proot").absolutePath
        return listOf(
            proot, "-r", rootfs, "-0",
            "-b", "/dev", "-b", "/proc", "-b", "/sys",
            "-b", "/system", "-b", "/storage",
            "--link2symlink", "-p", "-L", "--tcsetsf2tcsets",
            "-w", "/root", "/bin/bash", "--login"
        )
    }

    fun environment(context: Context): Map<String, String> {
        File(context.filesDir, "proot-tmp").mkdirs()
        return mapOf(
            "HOME" to "/root",
            "USER" to "root",
            "LOGNAME" to "root",
            "SHELL" to "/bin/bash",
            "PATH" to "/usr/local/sbin:/usr/local/bin:/usr/bin:/usr/sbin:/bin:/sbin",
            "TERM" to "xterm-256color",
            "PROOT_TMP_DIR" to File(context.filesDir, "proot-tmp").absolutePath
        )
    }
}
