package com.kit.filemanager.ui

/**
 * 主活动向文件面板暴露的路由能力：
 * - [registerFragment]：面板在创建后登记自身，便于顶栏菜单把操作路由到「当前激活面板」。
 * - [getActiveFragment]：取当前正在显示的面板 Fragment（供搜索/新建/刷新/同步等顶栏操作调用）。
 * - [getFragment]：按面板名取指定 Fragment（供双窗口同路径时同步刷新）。
 */
interface MainRouter {
    fun registerFragment(panel: String, fragment: FileListFragment)
    fun getActiveFragment(): FileListFragment?
    fun getFragment(panel: String): FileListFragment?
}