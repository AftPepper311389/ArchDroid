package dev.archdroid

import android.content.Context
import android.os.StatFs
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.commons.compress.archivers.tar.TarArchiveEntry
import org.apache.commons.compress.archivers.tar.TarArchiveInputStream
import org.apache.commons.compress.compressors.gzip.GzipCompressorInputStream
import java.io.BufferedInputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.PosixFilePermission
import java.security.MessageDigest

/**
 * Extracts the official Arch ARM tarball in app-private storage.
 *
 * Android apps cannot mknod device files. This installer intentionally skips
 * device nodes/FIFOs; PRoot binds the host /dev at runtime. No storage permission
 * is required for filesDir.
 */
object RootfsInstaller {
    private const val TAG = "ArchDroid.Rootfs"
    private const val ARCHIVE = "archlinuxarm-aarch64-latest.tar.gz"
    private const val CHECKSUM = "rootfs.sha256"

    data class Result(val installed: Boolean, val message: String)

    fun isInstalled(context: Context): Boolean {
        val root = File(context.filesDir, "arch-rootfs")
        return File(root, ".archdroid-installed").isFile &&
            File(root, "bin").exists() && File(root, "usr").exists()
    }

    suspend fun install(context: Context, progress: (String, Int) -> Unit): Result =
        withContext(Dispatchers.IO) {
            val root = File(context.filesDir, "arch-rootfs")
            val staging = File(context.filesDir, "arch-rootfs.installing")
            fun report(message: String, percent: Int = -1) {
                Log.i(TAG, message)
                runCatching { progress(message, percent) }
            }
            try {
                if (isInstalled(context)) {
                    report("[INFO] Existing Arch rootfs marker and directories verified")
                    return@withContext Result(true, "Arch rootfs already installed")
                }

                val assetNames = context.assets.list("")?.toSet().orEmpty()
                report("[INFO] filesDir=${context.filesDir.absolutePath}")
                report("[INFO] assets root contains archive=${ARCHIVE in assetNames}; checksum=${CHECKSUM in assetNames}")
                if (ARCHIVE !in assetNames) error("APK asset missing: $ARCHIVE (check app/src/main/assets and CI packaging)")
                if (CHECKSUM !in assetNames) error("APK asset missing: $CHECKSUM")

                val stat = StatFs(context.filesDir.absolutePath)
                val free = stat.availableBytes
                report("[INFO] Available private storage: $free bytes")
                staging.deleteRecursively()
                if (!staging.mkdirs()) error("Cannot create staging directory: ${staging.absolutePath}")
                report("[INFO] Staging directory: ${staging.absolutePath}")

                val expected = context.assets.open(CHECKSUM).bufferedReader().use { it.readLine()?.trim()?.split(Regex("\\s+"))?.firstOrNull() }
                    ?: error("Checksum file is empty")
                if (!expected.matches(Regex("[0-9a-fA-F]{64}"))) error("Invalid SHA-256 in $CHECKSUM")

                // Pass 1: hash the complete compressed asset, including the gzip trailer.
                report("[INFO] Verifying bundled archive SHA-256")
                val digest = MessageDigest.getInstance("SHA-256")
                var archiveBytes = 0L
                context.assets.open(ARCHIVE).use { input ->
                    BufferedInputStream(input, 1024 * 1024).use { buffered ->
                        val buffer = ByteArray(1024 * 1024)
                        while (true) {
                            val n = buffered.read(buffer)
                            if (n < 0) break
                            digest.update(buffer, 0, n)
                            archiveBytes += n
                        }
                    }
                }
                val actual = digest.digest().joinToString("") { "%02x".format(it) }
                report("[INFO] Archive bytes=$archiveBytes SHA-256=$actual")
                if (!actual.equals(expected, ignoreCase = true)) {
                    error("SHA-256 mismatch: expected=$expected actual=$actual")
                }

                // Pass 2: extract regular files, directories, symlinks and hardlinks.
                // Device nodes/FIFOs cannot be created by an unprivileged Android app.
                val hardLinks = mutableListOf<Pair<Path, Path>>()
                var entries = 0
                var regularFiles = 0
                var skippedSpecial = 0
                report("[INFO] Starting tar extraction (device nodes/FIFOs are skipped; PRoot binds host /dev)")
                context.assets.open(ARCHIVE).use { raw ->
                    GzipCompressorInputStream(BufferedInputStream(raw, 1024 * 1024), true).use { gzip ->
                        TarArchiveInputStream(gzip).use { tar ->
                            while (true) {
                                val entry = tar.nextTarEntry ?: break
                                val name = entry.name.removePrefix("./").trimStart('/')
                                if (name.isBlank()) continue
                                val target = safeResolve(staging.toPath(), name)
                                when {
                                    entry.isDirectory -> Files.createDirectories(target)
                                    entry.isSymbolicLink -> createSafeSymlink(staging.toPath(), target, entry.linkName)
                                    entry.isLink -> {
                                        val link = safeResolve(staging.toPath(), entry.linkName.removePrefix("./").trimStart('/'))
                                        Files.createDirectories(target.parent)
                                        hardLinks += target to link
                                    }
                                    entry.isFile -> {
                                        Files.createDirectories(target.parent)
                                        FileOutputStream(target.toFile()).use { out ->
                                            val buffer = ByteArray(256 * 1024)
                                            var remaining = entry.size
                                            while (remaining > 0) {
                                                val n = tar.read(buffer, 0, minOf(buffer.size.toLong(), remaining).toInt())
                                                if (n < 0) error("Unexpected EOF while extracting ${entry.name}; remaining=$remaining")
                                                out.write(buffer, 0, n)
                                                remaining -= n
                                            }
                                        }
                                        applyMode(target, entry.mode)
                                        regularFiles++
                                    }
                                    else -> {
                                        // Character/block devices and FIFOs are supplied by bind-mounted /dev.
                                        skippedSpecial++
                                        report("[WARN] Skipping unsupported special tar entry: ${entry.name} type=${entry.linkFlag}")
                                    }
                                }
                                entries++
                                if (entries % 500 == 0) {
                                    val percent = if (entries < 9000) (entries * 100 / 9000).coerceIn(1, 95) else 95
                                    report("[INFO] Extracted entries=$entries files=$regularFiles skippedSpecial=$skippedSpecial last=${entry.name}", percent)
                                }
                            }
                        }
                    }
                }

                // Resolve hardlinks after all regular targets exist (some archives link forward).
                hardLinks.forEach { (link, target) ->
                    if (!Files.exists(target)) {
                        report("[WARN] Hardlink target missing; skipped: $link -> $target")
                    } else {
                        Files.createDirectories(link.parent)
                        Files.deleteIfExists(link)
                        try { Files.createLink(link, target) }
                        catch (t: Throwable) { report("[WARN] Hardlink fallback copy: ${t.message}"); Files.copy(target, link) }
                    }
                }

                if (!File(staging, "bin").exists() || !File(staging, "usr").exists()) {
                    error("Extraction finished but expected rootfs directories (bin/, usr/) are missing")
                }
                File(staging, ".archdroid-installed").writeText("sha256=$actual\nentries=$entries\n")
                if (root.exists() && !root.deleteRecursively()) error("Could not remove incomplete previous rootfs")
                if (!staging.renameTo(root)) error("Could not atomically finalize rootfs: ${staging.absolutePath}")
                report("[INFO] Extraction complete: entries=$entries files=$regularFiles skippedSpecial=$skippedSpecial", 100)
                Result(true, "Arch Linux ARM rootfs installed; SHA-256 verified")
            } catch (t: Throwable) {
                Log.e(TAG, "Rootfs installation failed", t)
                staging.deleteRecursively()
                val detail = "${t.javaClass.simpleName}: ${t.message ?: "no message"}"
                report("[ERROR] Rootfs installation failed: $detail")
                Result(false, detail)
            }
        }

    private fun safeResolve(root: Path, relative: String): Path {
        val target = root.resolve(relative).normalize()
        require(target.startsWith(root.normalize())) { "Archive path escapes staging directory: $relative" }
        return target
    }

    private fun createSafeSymlink(root: Path, target: Path, rawLink: String) {
        Files.createDirectories(target.parent)
        val linkPath = java.nio.file.Paths.get(rawLink)
        val resolved = if (linkPath.isAbsolute) {
            safeResolve(root, rawLink.removePrefix("/"))
        } else {
            target.parent.resolve(linkPath).normalize().also {
                require(it.startsWith(root.normalize())) { "Symlink escapes staging directory: $target -> $rawLink" }
            }
        }
        val storedLink = target.parent.relativize(resolved)
        Files.deleteIfExists(target)
        Files.createSymbolicLink(target, storedLink)
    }

    private fun applyMode(path: Path, mode: Int) {
        val perms = mutableSetOf<PosixFilePermission>()
        if (mode and 0x100 != 0) perms += PosixFilePermission.OWNER_READ
        if (mode and 0x80 != 0) perms += PosixFilePermission.OWNER_WRITE
        if (mode and 0x40 != 0) perms += PosixFilePermission.OWNER_EXECUTE
        if (mode and 0x20 != 0) perms += PosixFilePermission.GROUP_READ
        if (mode and 0x10 != 0) perms += PosixFilePermission.GROUP_WRITE
        if (mode and 0x8 != 0) perms += PosixFilePermission.GROUP_EXECUTE
        if (mode and 0x4 != 0) perms += PosixFilePermission.OTHERS_READ
        if (mode and 0x2 != 0) perms += PosixFilePermission.OTHERS_WRITE
        if (mode and 0x1 != 0) perms += PosixFilePermission.OTHERS_EXECUTE
        runCatching { Files.setPosixFilePermissions(path, perms) }
            .onFailure { Log.w(TAG, "Could not apply mode on $path: ${it.message}") }
    }
}
