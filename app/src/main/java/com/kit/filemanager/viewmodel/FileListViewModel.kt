package com.kit.filemanager.viewmodel

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.kit.filemanager.model.FileItem
import com.kit.filemanager.util.FileUtils
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 单个文件面板的视图模型
 */
class FileListViewModel : ViewModel() {

    private val _currentPath = MutableStateFlow("")
    val currentPath: StateFlow<String> = _currentPath.asStateFlow()

    private val _files = MutableStateFlow<List<FileItem>>(emptyList())
    val files: StateFlow<List<FileItem>> = _files.asStateFlow()

    private val _selection = MutableStateFlow<Set<String>>(emptySet())
    val selection: StateFlow<Set<String>> = _selection.asStateFlow()

    /** 加载并展示指定目录。切换目录时清除选中标记*/
    fun load(path: String) {
        _currentPath.value = path
        _selection.value = emptySet()
        reload()
    }

    /** 重新读取当前目录内容（后台线程执行，避免大目录卡顿主线程）。 */
    fun reload() {
        val dir = File(_currentPath.value)
        viewModelScope.launch(Dispatchers.IO) {
            val list = if (dir.exists() && dir.isDirectory && dir.canRead()) {
                FileUtils.listSorted(dir)
            } else {
                emptyList()
            }
            _files.value = list
        }
    }

    fun toggleSelection(path: String) {
        val set = _selection.value.toMutableSet()
        if (set.contains(path)) set.remove(path) else set.add(path)
        _selection.value = set
    }

    fun clearSelection() {
        _selection.value = emptySet()
    }

    fun selectAll() {
        _selection.value = _files.value.map { it.path }.toSet()
    }

    fun deletePaths(paths: Set<String>, onDone: (Int) -> Unit) {
        viewModelScope.launch {
            val ok = withContext(Dispatchers.IO) {
                var n = 0
                paths.forEach { if (FileUtils.deleteRecursive(File(it))) n++ }
                n
            }
            _selection.value = emptySet()
            reload()
            onDone(ok)
        }
    }

    /** 重命名当前选中的单个条目。 */
    fun renameSelected(newName: String): Boolean {
        val path = _selection.value.firstOrNull() ?: return false
        val ok = FileUtils.rename(File(path), newName)
        if (ok) {
            _selection.value = emptySet()
            reload()
        }
        return ok
    }

    /** 在当前目录下新建文件夹。 */
    fun createFolder(name: String): Boolean {
        val ok = FileUtils.createDirectory(File(_currentPath.value), name)
        if (ok) reload()
        return ok
    }
}