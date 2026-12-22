package com.siso.browser

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/** Thao tác tệp cho cửa sổ Tệp của SISO OS. Mọi đường dẫn phải nằm trong bộ nhớ trong. Không bao giờ ghi đè. */
object FsOps {
    private const val TRASH = ".SisoTrash"

    private fun safe(root: File, p: String): File {
        val f = File(p).canonicalFile
        if (!f.path.startsWith(root.path + "/")) throw IOException("Không được thao tác ở đường dẫn này")
        return f
    }
    private fun dirOf(root: File, p: String): File = if (File(p).canonicalFile == root) root else safe(root, p)
    private fun name(n: String): String {
        if (n.isBlank() || n.contains('/') || n == "." || n == ".." || n.length > 200) throw IOException("Tên không hợp lệ")
        return n
    }
    private fun unique(dir: File, n: String): File {
        var f = File(dir, n)
        val dot = n.lastIndexOf('.')
        val base = if (dot > 0) n.substring(0, dot) else n
        val ext = if (dot > 0) n.substring(dot) else ""
        var i = 2
        while (f.exists()) f = File(dir, "$base ($i)$ext").also { i++ }
        return f
    }
    private fun copy(src: File, dst: File) {
        if (src.isDirectory) {
            if (!dst.mkdirs()) throw IOException("Không tạo được ${dst.name}")
            val kids = src.listFiles() ?: throw IOException("Không đọc được ${src.name}")
            for (c in kids) if (c.canonicalFile.parentFile == src.canonicalFile) copy(c, File(dst, c.name))
        } else src.copyTo(dst)
    }
    private fun remove(f: File) {
        // liên kết tượng trưng: chỉ xóa liên kết, không đi vào trong
        val link = f.parentFile?.let { File(it.canonicalFile, f.name) }?.let { it.canonicalFile != it.absoluteFile } ?: false
        if (f.isDirectory && !link) f.listFiles()?.forEach { remove(it) }
        if (!f.delete() && f.exists()) throw IOException("Không xóa được ${f.name}")
    }
    private fun move(src: File, dst: File) {
        if (src.renameTo(dst)) return
        copy(src, dst); remove(src)
    }
    private fun paths(a: JSONObject, root: File): List<File> {
        val l = a.getJSONArray("paths")
        return (0 until l.length()).map { safe(root, l.getString(it)) }
    }
    private fun zip(z: ZipOutputStream, f: File, n: String, skip: File) {
        if (f == skip) return
        if (f.isDirectory) {
            z.putNextEntry(ZipEntry("$n/")); z.closeEntry()
            f.listFiles()?.forEach { if (it.canonicalFile.parentFile == f) zip(z, it, "$n/${it.name}", skip) }
        } else {
            z.putNextEntry(ZipEntry(n)); f.inputStream().use { it.copyTo(z) }; z.closeEntry()
        }
    }
    private fun index(root: File) = File(root, "$TRASH/index.json")
    private fun readIndex(root: File): JSONObject = try { JSONObject(index(root).readText()) } catch (e: Exception) { JSONObject() }

    fun run(root: File, op: String, a: JSONObject): JSONObject {
        val r = JSONObject()
        when (op) {
            "mkdir" -> { if (!unique(dirOf(root, a.getString("dir")), name(a.getString("name"))).mkdirs()) throw IOException("Không tạo được thư mục") }
            "mkfile" -> { if (!unique(dirOf(root, a.getString("dir")), name(a.getString("name"))).createNewFile()) throw IOException("Không tạo được tệp") }
            "rename" -> {
                val f = safe(root, a.getString("path"))
                val t = File(f.parentFile, name(a.getString("name")))
                if (t.path != f.path) {
                    if (t.exists() && !t.name.equals(f.name, true)) throw IOException("Tên đã tồn tại")
                    if (!f.renameTo(t)) throw IOException("Không đổi tên được")
                }
            }
            "copy", "move" -> {
                val to = dirOf(root, a.getString("dir"))
                for (f in paths(a, root)) {
                    if (to.path == f.path || to.path.startsWith(f.path + "/")) throw IOException("Không thể đặt thư mục vào chính nó")
                    if (op == "move") { if (f.parentFile != to) move(f, unique(to, f.name)) } else copy(f, unique(to, f.name))
                }
            }
            "trash" -> {
                val bin = File(root, TRASH).apply { mkdirs() }
                val idx = readIndex(root)
                for (f in paths(a, root)) {
                    if (f == bin || bin.path.startsWith(f.path + "/")) continue
                    val t = unique(bin, f.name)
                    val from = f.path
                    move(f, t)
                    idx.put(t.name, from)
                    index(root).writeText(idx.toString())
                }
            }
            "delete" -> paths(a, root).forEach { remove(it) }
            "restore" -> {
                val idx = readIndex(root)
                for (f in paths(a, root)) {
                    val old = safe(root, idx.optString(f.name, File(root, "Download/${f.name}").path))
                    val parent = old.parentFile!!.apply { mkdirs() }
                    move(f, unique(parent, old.name))
                    idx.remove(f.name)
                }
                index(root).writeText(idx.toString())
            }
            "trashdir" -> r.put("path", File(root, TRASH).apply { mkdirs() }.path)
            "zip" -> {
                val to = dirOf(root, a.getString("dir"))
                val out = unique(to, name(a.getString("name")))
                ZipOutputStream(out.outputStream().buffered()).use { z -> paths(a, root).forEach { zip(z, it, it.name, out) } }
            }
            "unzip" -> {
                val f = safe(root, a.getString("path"))
                val out = unique(f.parentFile!!, f.nameWithoutExtension).canonicalFile
                out.mkdirs()
                ZipInputStream(f.inputStream().buffered()).use { z ->
                    while (true) {
                        val e = z.nextEntry ?: break
                        val t = File(out, e.name).canonicalFile
                        if (!t.path.startsWith(out.path + "/")) continue
                        if (e.isDirectory) t.mkdirs() else { t.parentFile?.mkdirs(); t.outputStream().use { z.copyTo(it) } }
                    }
                }
            }
            "search" -> {
                val base = dirOf(root, a.getString("dir"))
                val q = a.getString("q").lowercase()
                val res = JSONArray()
                base.walkTopDown().onEnter { it == base || (!it.name.startsWith(".") && it.canonicalFile == it) }
                    .filter { it != base && it.name.lowercase().contains(q) }.take(500).forEach { f ->
                        res.put(JSONObject().put("n", f.name).put("p", f.path).put("d", f.isDirectory)
                            .put("s", if (f.isFile) f.length() else 0L).put("t", f.lastModified()))
                    }
                r.put("items", res)
            }
            else -> throw IOException("Lệnh không hỗ trợ")
        }
        return r
    }
}
