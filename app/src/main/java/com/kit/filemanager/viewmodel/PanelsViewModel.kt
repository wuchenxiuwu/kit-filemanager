package com.kit.filemanager.viewmodel

import androidx.lifecycle.ViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * Activity 级共享状态：同时承载左、右两个面板的「当前路径」「激活面板」「跨面板跳转请求」
 * 以及权限授予后的全局刷新令牌。
 */
class PanelsViewModel : ViewModel() {

    private val _paths = MutableStateFlow<Map<String, String>>(mapOf("left" to "", "right" to ""))
    val paths: StateFlow<Map<String, String>> = _paths.asStateFlow()

    private val _active = MutableStateFlow("left")
    val active: StateFlow<String> = _active.asStateFlow()

    /** 请求让某面板跳转到某路径（同步 / 书签跳转 / 一步式操作后刷新对面）。 */
    private val _pendingNav = MutableStateFlow<Pair<String, String>?>(null)
    val pendingNav: StateFlow<Pair<String, String>?> = _pendingNav.asStateFlow()

    /** 存储权限授予后自增，通知所有面板重新加载当前目录。 */
    private val _reloadToken = MutableStateFlow(0)
    val reloadToken: StateFlow<Int> = _reloadToken.asStateFlow()

    fun setPath(panel: String, path: String) {
        val m = _paths.value.toMutableMap()
        m[panel] = path
        _paths.value = m
    }

    fun getPath(panel: String): String = _paths.value[panel] ?: ""

    fun setActive(panel: String) {
        _active.value = panel
    }

    fun requestNavigate(panel: String, path: String) {
        _pendingNav.value = panel to path
    }

    fun consumeNav(): Pair<String, String>? {
        val p = _pendingNav.value
        _pendingNav.value = null
        return p
    }

    fun triggerReload() {
        _reloadToken.value += 1
    }
}