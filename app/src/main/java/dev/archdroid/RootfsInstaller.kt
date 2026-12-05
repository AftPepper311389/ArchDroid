package dev.archdroid

import android.content.Context
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.nio.file.attribute.PosixFilePermission

object RootfsInstaller {
    data class Result(val installed: Boolean, val message: String)

    fun isInstalled(context: Context): Boolean =
        File(context.filesDir, "arch-rootfs/.archdroid-installed").isFile

    suspend fun install(context: Context, progress: (String, Int) -> Unit): Result =
        withContext(Dispatchers.IO) {
            val root = File(context.filesDir, "arch-rootfs")
            val marker = File(root, ".archdroid-installed")
            if (marker.isFile) return@withContext Result(true, "Arch rootfs already installed")
            val staging = File(context.filesDir, "arch-rootfs.installing")
            staging.deleteRecursively()
            if (!staging.mkdirs()) return@withContext Result(false, "Cannot create private install directory")
            try {
                val asset = context.assets.open("archlinuxarm-aarch64-latest.tar.gz")
                val total = context.assets.open("rootfs.sha256").bufferedReader().use { it.readLine()?.substringBefore(" ") }
                val digest = java.security.MessageDigest.getInstance("SHA-256")
                var entries = 0
                asset.use { raw ->
                    DigestInputStream(BufferedInputStream(raw, 256 * 1024), digest).use { checked ->
                        GzipCompressorInputStream(checked, true).use { gzip ->
                            TarArchiveInputStream(gzip).use { tar ->
                                while (true) {
                                    val entry = tar.nextEntry ?: break
                                    val relative = entry.name.trimStart('/')
                                    val targetPath = staging.toPath().resolve(relative).normalize()
                                    if (!targetPath.startsWith(staging.toPath())) continue
                                    if (entry.isSymbolicLink) {
                                        val parent = targetPath.parent ?: continue
                                        Files.createDirectories(parent)
                                        val rawLink = entry.linkName
                                        val linkPath = if (rawLink.startsWith("/")) {
                                            Paths.get(rawLink.removePrefix("/"))
                                        } else parent.relativize(parent.resolve(rawLink).normalize())
                                        val resolved = if (rawLink.startsWith("/")) staging.toPath().resolve(linkPath).normalize()
                                                       else parent.resolve(rawLink).normalize()
                                        if (!resolved.startsWith(staging.toPath())) continue
                                        Files.deleteIfExists(targetPath)
                                        val linkTarget = if (rawLink.startsWith("/")) parent.relativize(resolved) else Paths.get(rawLink)
                                        Files.createSymbolicLink(targetPath, linkTarget)
                                    } else if (entry.isDirectory) {
                                        Files.createDirectories(targetPath)
                                    } else if (entry.isFile) {
                                        Files.createDirectories(targetPath.parent)
                                        FileOutputStream(targetPath.toFile()).use { out ->
                                            val buffer = ByteArray(128 * 1024)
                                            var remaining = entry.size
                                            while (remaining > 0) {
                                                val count = tar.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                                                if (count < 0) error("Unexpected end of archive at ${entry.name}")
                                                out.write(buffer, 0, count)
                                                remaining -= count
                                            }
                                        }
                                        try {
                                            val permissions = mutableSetOf<PosixFilePermission>()
                                            val mode = entry.mode
                                            if (mode and 0x100 != 0) permissions.add(PosixFilePermission.OWNER_READ)
                                            if (mode and 0x80 != 0) permissions.add(PosixFilePermission.OWNER_WRITE)
                                            if (mode and 0x40 != 0) permissions.add(PosixFilePermission.OWNER_EXECUTE)
                                            if (mode and 0x20 != 0) permissions.add(PosixFilePermission.GROUP_READ)
                                            if (mode and 0x8 != 0) permissions.add(PosixFilePermission.GROUP_EXECUTE)
                                            if (mode and 0x4 != 0) permissions.add(PosixFilePermission.OTHERS_READ)
                                            if (mode and 0x1 != 0) permissions.add(PosixFilePermission.OTHERS_EXECUTE)
                                            Files.setPosixFilePermissions(targetPath, permissions)
                                        } catch (_: Exception) { }
                                    } else if (entry.isLink) {
                                        val linkTarget = staging.toPath().resolve(entry.linkName).normalize()
                                        if (linkTarget.startsWith(staging.toPath())) {
                                            Files.createDirectories(targetPath.parent)
                                            try { Files.createLink(targetPath, linkTarget) } catch (_: Exception) { }
                                        }
                                    }
                                    entries++
                                    if (entries % 300 == 0) progress("Extracting: ${entry.name}", (entries % 9000) * 100 / 9000)
                                }
                            }
                        }
                    }
                }
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                if (total != null && !actual.equals(total, true)) error("Rootfs SHA-256 mismatch")
                File(staging, ".archdroid-installed").writeText("sha256=$actual\n")
                if (root.exists()) root.deleteRecursively()
                if (!staging.renameTo(root)) error("Could not finalize rootfs installation")
                progress("Arch rootfs installed", 100)
                Result(true, "Arch Linux ARM rootfs installed and checksum verified")
            } catch (t: Throwable) {
                staging.deleteRecursively()
                Result(false, "Rootfs installation failed: ${t.message ?: t.javaClass.simpleName}")
            }
        }

    private class DigestInputStream(input: java.io.InputStream, private val digest: java.security.MessageDigest) :
        java.io.FilterInputStream(input) {
        override fun read(): Int {
            val value = super.read()
            if (value >= 0) digest.update(value.toByte())
            return value
        }
        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            val count = super.read(buffer, offset, length)
            if (count > 0) digest.update(buffer, offset, count)
            return count
        }
    }
}
