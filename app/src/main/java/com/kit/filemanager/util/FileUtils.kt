package com.kit.filemanager.util

import com.kit.filemanager.model.FileItem
import com.kit.filemanager.model.FileType
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * 文件相关的工具方法：格式化、类型判断、列表排序以及复制/移动/删除/重命名。
 */
object FileUtils {

    private val sizeUnits = arrayOf("B", "KB", "MB", "GB", "TB", "PB")

    /** 把字节数格式化为人类可读字符串，例如 1.50 MB。 */
    fun formatSize(bytes: Long): String {
        if (bytes <= 0) return "0 B"
        val digitGroups = (Math.log10(bytes.toDouble()) / Math.log10(1024.0)).toInt()
        val idx = digitGroups.coerceIn(sizeUnits.indices)
        val value = bytes / Math.pow(1024.0, idx.toDouble())
        return if (idx == 0) "$bytes B" else "%.2f %s".format(Locale.US, value, sizeUnits[idx])
    }

    /** 目录大小汇总（递归），用于显示文件夹信息。 */
    fun directorySize(dir: File): Long {
        if (!dir.isDirectory) return dir.length()
        return dir.listFiles()?.fold(0L) { acc, f -> acc + directorySize(f) } ?: 0L
    }

    /** 把时间戳格式化为 yyyy-MM-dd HH:mm。 */
    fun formatDate(timeMillis: Long): String {
        if (timeMillis <= 0) return "-"
        val sdf = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.getDefault())
        return sdf.format(Date(timeMillis))
    }

    /** 根据文件判断类型，用于图标与排序。 */
    fun getType(file: File): FileType {
        if (file.isDirectory) return FileType.DIRECTORY
        val ext = file.name.substringAfterLast('.', "").lowercase()
        return when (ext) {
            "jpg", "jpeg", "png", "gif", "bmp", "webp", "heic", "svg" -> FileType.IMAGE
            "mp3", "wav", "ogg", "flac", "m4a", "aac" -> FileType.AUDIO
            "mp4", "mkv", "avi", "mov", "webm", "3gp" -> FileType.VIDEO
            "apk" -> FileType.APK
            "txt", "md", "log", "json", "xml", "csv", "html", "htm", "css", "js", "kt", "java", "py" -> FileType.TEXT
            "zip", "rar", "7z", "tar", "gz", "bz2" -> FileType.ARCHIVE
            else -> FileType.OTHER
        }
    }

    /**
     * 列出目录内容并按「文件夹优先、再按名称（不区分大小写）」排序。
     * 若目录不可读或为空，返回空列表。
     */
    fun listSorted(dir: File): List<FileItem> {
        val files = dir.listFiles() ?: return emptyList()
        return files
            .map { FileItem.fromFile(it) }
            .sortedWith(compareBy({ !it.isDirectory }, { it.name.lowercase() }))
    }

    /**
     * 在 [destDir] 下生成一个不与已存在文件冲突的名称。
     * 例如 copy.txt 已存在时返回 copy(1).txt。
     */
    private fun uniqueName(destDir: File, wanted: String): String {
        val target = File(destDir, wanted)
        if (!target.exists()) return wanted
        val dot = wanted.lastIndexOf('.')
        val base = if (dot > 0) wanted.substring(0, dot) else wanted
        val ext = if (dot > 0) wanted.substring(dot) else ""
        var i = 1
        while (File(destDir, "$base($i)$ext").exists()) i++
        return "$base($i)$ext"
    }

    /** 复制单个文件/目录到 [destDir]。返回目标文件，失败返回 null。 */
    fun copyTo(src: File, destDir: File): File? {
        if (!destDir.isDirectory) return null
        val newName = uniqueName(destDir, src.name)
        val dest = File(destDir, newName)
        return try {
            if (src.isDirectory) {
                dest.mkdirs()
                src.listFiles()?.forEach { copyTo(it, dest) }
                dest
            } else {
                FileInputStream(src).use { input ->
                    FileOutputStream(dest).use { output ->
                        input.copyTo(output)
                    }
                }
                dest
            }
        } catch (e: Exception) {
            null
        }
    }

    /** 移动文件：优先 renameTo，失败则复制后删除源。 */
    fun moveTo(src: File, destDir: File): Boolean {
        if (!destDir.isDirectory) return false
        val newName = uniqueName(destDir, src.name)
        val dest = File(destDir, newName)
        return try {
            if (src.renameTo(dest)) {
                true
            } else {
                copyTo(src, destDir) != null && deleteRecursive(src)
            }
        } catch (e: Exception) {
            false
        }
    }

    /**
     * 递归删除文件或目录（内部使用 [File.deleteRecursively]，迭代实现，不会栈溢出）。
     */
    fun deleteRecursive(file: File): Boolean {
        if (!file.exists()) return true
        return try {
            file.deleteRecursively()
        } catch (e: Exception) {
            false
        }
    }

    /** 在 [parent] 中新建名为 [name] 的目录。 */
    fun createDirectory(parent: File, name: String): Boolean {
        val dir = File(parent, name)
        return if (dir.exists()) false else dir.mkdirs()
    }

    /** 重命名文件/目录。 */
    fun rename(file: File, newName: String): Boolean {
        if (newName.isBlank() || newName == file.name) return false
        val dest = File(file.parentFile, newName)
        if (dest.exists()) return false
        return file.renameTo(dest)
    }
}