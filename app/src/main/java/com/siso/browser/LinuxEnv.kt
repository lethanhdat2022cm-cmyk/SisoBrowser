package com.siso.browser

import android.content.Context
import android.os.Build
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Linux thật cho Terminal: Alpine (musl) chạy bằng proot, không cần root.
 * - libproot.so được workflow build nhét vào jniLibs (chỉ nơi này Android 10+ mới cho chạy file thực thi).
 * - Alpine minirootfs được tải ở lần mở đầu tiên, giải nén vào filesDir/linux/rootfs.
 */
class LinuxEnv(private val ctx: Context) {
    val base = File(ctx.filesDir, "linux")
    val root = File(base, "rootfs")
    private val proot = File(ctx.applicationInfo.nativeLibraryDir, "libproot.so")

    private fun arch(): String? = when (Build.SUPPORTED_ABIS.firstOrNull()) {
        "arm64-v8a" -> "aarch64"
        "armeabi-v7a" -> "armv7"
        else -> null
    }

    fun supported() = arch() != null && proot.exists()
    fun installed() = File(root, "bin/busybox").exists() || File(root, "bin/sh").exists()

    private fun get(url: String): HttpURLConnection {
        val c = URL(url).openConnection() as HttpURLConnection
        c.connectTimeout = 20000; c.readTimeout = 30000
        c.setRequestProperty("User-Agent", "SisoBrowser")
        if (c.responseCode !in 200..299) throw RuntimeException("máy chủ trả về ${c.responseCode}")
        return c
    }

    /** Chạy trong luồng nền. Trả về null nếu thành công, ngược lại là thông báo lỗi. */
    fun install(log: (String) -> Unit): String? {
        val a = arch() ?: return "CPU này chưa được hỗ trợ"
        if (!proot.exists()) return "Bản build này chưa có proot (workflow chưa tải được libproot.so)"
        return try {
            val dir = "https://dl-cdn.alpinelinux.org/alpine/latest-stable/releases/$a/"
            log("Đang tìm bản Alpine mới nhất…\n")
            val yaml = get(dir + "latest-releases.yaml").inputStream.bufferedReader().use { it.readText() }
            val file = Regex("alpine-minirootfs-[0-9][0-9.]*-" + a + "\\.tar\\.gz").find(yaml)?.value
                ?: return "Không tìm thấy bản minirootfs trong danh sách phát hành"
            log("Tải $file …\n")
            val tmp = File(ctx.cacheDir, "alpine-rootfs.tar.gz")
            val c = get(dir + file)
            val total = c.contentLengthLong
            var done = 0L; var next = 1L shl 20
            c.inputStream.use { i -> tmp.outputStream().use { o ->
                val buf = ByteArray(64 * 1024)
                while (true) {
                    val n = i.read(buf); if (n < 0) break
                    o.write(buf, 0, n); done += n
                    if (done >= next) { next += 1L shl 20; log(if (total > 0) "  ${done * 100 / total}%\n" else "  ${done shr 20} MB\n") }
                }
            } }
            log("Giải nén…\n")
            wipe()
            root.mkdirs()
            val p = ProcessBuilder("/system/bin/sh", "-c", "tar -xzf '${tmp.absolutePath}' -C '${root.absolutePath}' 2>&1")
                .redirectErrorStream(true).start()
            val msg = p.inputStream.bufferedReader().use { it.readText() }
            p.waitFor()
            tmp.delete()
            if (!installed()) return "Giải nén thất bại: ${msg.take(300)}"
            File(root, "tmp").mkdirs(); File(root, "root").mkdirs()
            try { File(root, "etc/resolv.conf").writeText("nameserver 8.8.8.8\nnameserver 1.1.1.1\n") } catch (e: Exception) { }
            log("Xong. Alpine đã sẵn sàng.\n")
            null
        } catch (e: Exception) { "Lỗi: ${e.message ?: e.javaClass.simpleName}" }
    }

    /** Xóa toàn bộ rootfs (kể cả thư mục chỉ-đọc). */
    fun wipe() {
        try {
            ProcessBuilder("/system/bin/sh", "-c",
                "chmod -R u+rwx '${base.absolutePath}' 2>/dev/null; rm -rf '${base.absolutePath}'")
                .redirectErrorStream(true).start().also { it.inputStream.readBytes() }.waitFor()
        } catch (e: Exception) { }
        base.deleteRecursively()
    }

    private fun q(s: String) = "'" + s.replace("'", "'\\''") + "'"

    fun command(cmd: String, cwd: String): List<String> {
        val script = "cd " + q(cwd) + " 2>/dev/null || cd /root\n" + cmd + "\n__r=\$?\npwd > /tmp/.siso_cwd\nexit \$__r"
        return listOf(
            proot.absolutePath, "--kill-on-exit", "-0", "--link2symlink",
            "-r", root.absolutePath, "-b", "/dev", "-b", "/proc", "-b", "/sys", "-w", "/root",
            "/usr/bin/env", "-i",
            "HOME=/root", "USER=root", "TERM=xterm", "LANG=C.UTF-8",
            "PATH=/usr/local/sbin:/usr/local/bin:/usr/sbin:/usr/bin:/sbin:/bin",
            "/bin/sh", "-l", "-c", script
        )
    }

    fun env(): Map<String, String> = mapOf("PROOT_TMP_DIR" to ctx.cacheDir.absolutePath)

    fun readCwd(): String? = try { File(root, "tmp/.siso_cwd").readText().trim().takeIf { it.startsWith("/") } } catch (e: Exception) { null }

    /** Đường dẫn trong Linux -> tệp thật trên máy (để sửa bằng edit). Trả null nếu thoát khỏi rootfs. */
    fun hostFile(linuxPath: String, cwd: String): File? {
        val raw = if (linuxPath == "~") "/root" else if (linuxPath.startsWith("~/")) "/root" + linuxPath.substring(1)
                  else if (linuxPath.startsWith("/")) linuxPath else "$cwd/$linuxPath"
        val parts = ArrayList<String>()
        for (s in raw.split('/')) { when (s) { "", "." -> {}; ".." -> if (parts.isNotEmpty()) parts.removeAt(parts.size - 1); else -> parts.add(s) } }
        return File(root, parts.joinToString("/"))
    }
}
