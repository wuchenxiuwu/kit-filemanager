package com.kit.filemanager.model

import java.io.File

/**
 * 文件列表中的单个条目。包装 [File] 并缓存常用属性，避免每次刷新都重新读取。
 */
data class FileItem(
    val file: File,
    val name: String,
    val isDirectory: Boolean,
    val size: Long,
    val lastModified: Long,
    val canRead: Boolean,
    val canWrite: Boolean
) {
    val path: String
        get() = file.absolutePath

    val extension: String
        get() = if (isDirectory) "" else name.substringAfterLast('.', "").lowercase()

    val isHidden: Boolean
        get() = name.startsWith('.')

    companion object {
        fun fromFile(file: File): FileItem = FileItem(
            file = file,
            name = file.name,
            isDirectory = file.isDirectory,
            size = if (file.isDirectory) 0L else file.length(),
            lastModified = file.lastModified(),
            canRead = file.canRead(),
            canWrite = file.canWrite()
        )
    }
}