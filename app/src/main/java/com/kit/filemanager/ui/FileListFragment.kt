package com.kit.filemanager.ui

import android.graphics.Color
import android.graphics.drawable.ColorDrawable
import android.os.Bundle
import android.os.Environment
import android.view.Gravity
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.webkit.MimeTypeMap
import android.widget.EditText
import android.widget.GridLayout
import android.widget.ImageView
import android.widget.PopupWindow
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.core.content.FileProvider
import androidx.fragment.app.Fragment
import androidx.fragment.app.activityViewModels
import androidx.fragment.app.viewModels
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.LinearLayoutManager
import com.kit.filemanager.R
import com.kit.filemanager.databinding.FragmentFileListBinding
import com.kit.filemanager.model.FileItem
import com.kit.filemanager.model.FileType
import com.kit.filemanager.util.FileUtils
import com.kit.filemanager.util.StoragePermission
import com.kit.filemanager.viewmodel.FileListViewModel
import com.kit.filemanager.viewmodel.PanelsViewModel
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import java.io.File

/**
 * 单个文件面板（左右双窗口中的一页）。负责展示一个目录、处理点击/长按选择，
 */
class FileListFragment : Fragment() {

    private var _binding: FragmentFileListBinding? = null
    private val binding get() = _binding!!

    private val viewModel: FileListViewModel by viewModels()
    private val panelsViewModel: PanelsViewModel by activityViewModels()

    private lateinit var adapter: FileListAdapter

    private var actionsPopup: PopupWindow? = null

    private val panel: String by lazy { requireArguments().getString(ARG_PANEL, "left") ?: "left" }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View {
        _binding = FragmentFileListBinding.inflate(inflater, container, false)
        return binding.root
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        adapter = FileListAdapter(::onItemClick, ::onItemLongClick, ::onSwipeToggle)
        binding.recyclerView.layoutManager = LinearLayoutManager(requireContext())
        binding.recyclerView.adapter = adapter
        // ---- UI 滑动流畅优化 ----
        // 1) 固定列表尺寸：避免每次测量布局，滚动不再触发重新测量
        binding.recyclerView.setHasFixedSize(true)
        // 2) 提高 ViewHolder 缓存（默认 2 → 20）：快速往返滚动时直接复用，减少 bind 次数
        binding.recyclerView.setItemViewCacheSize(20)
        // 3) 左右双面板共享同一个 ViewHolder 回收池：一侧滚出的 item 直接给另一侧复用
        binding.recyclerView.setRecycledViewPool(SHARED_POOL)
        // 4) 列表增删动画用利落时长（默认支持打断，快速滑动/删除不拖沓）
        binding.recyclerView.itemAnimator?.apply {
            addDuration = 150L
            removeDuration = 150L
            moveDuration = 200L
            changeDuration = 150L
        }
        // 在哪一侧面板上触摸/滑动，就激活哪一侧（顶栏地址栏随之显示该侧路径）。
        binding.recyclerView.setOnTouchListener { _, _ -> panelsViewModel.setActive(panel); false }

        if (viewModel.currentPath.value.isEmpty()) {
            viewModel.load(initialPath())
        }

        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.files.collect { files ->
                adapter.submitList(files)
                binding.emptyView.visibility =
                    if (files.isEmpty()) View.VISIBLE else View.GONE
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            viewModel.selection.collect { sel ->
                adapter.setSelected(sel)
                // 选中集合从空变为非空时，不弹浮层（由长按触发）；清空时也不主动关
            }
        }
        viewLifecycleOwner.lifecycleScope.launch {
            // 把本面板路径上报给共享状态，供主活动顶栏显示「当前面板路径」。
            viewModel.currentPath.collect { panelsViewModel.setPath(panel, it) }
        }
        // 观察跨面板跳转请求（同步 / 书签 / 一步式操作后刷新对面），命中本面板时执行。
        viewLifecycleOwner.lifecycleScope.launch {
            panelsViewModel.pendingNav.collect { nav ->
                if (nav?.first == panel) {
                    viewModel.load(nav.second)
                    panelsViewModel.consumeNav()
                }
            }
        }
        // 权限授予后全局刷新令牌（跳过初始值）。
        viewLifecycleOwner.lifecycleScope.launch {
            panelsViewModel.reloadToken.drop(1).collect { reloadCurrent() }
        }

        // 向主活动登记自身，便于顶栏菜单把操作路由到「当前激活面板」。
        (requireActivity() as? MainRouter)?.registerFragment(panel, this)
    }

    override fun onDestroyView() {
        dismissActionsPopup()
        _binding = null
        super.onDestroyView()
    }

    // ----------------------------------------------------------------- 公共方法（供主活动顶栏调用）

    /** 权限授予后或手动刷新：重新读取当前目录。 */
    fun reloadCurrent() {
        if (viewModel.currentPath.value.isEmpty()) viewModel.load(initialPath())
        else viewModel.reload()
    }

    fun showNewFolder() {
        val input = EditText(requireContext()).apply { hint = getString(R.string.hint_new_folder) }
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.action_new_folder)
            .setView(input)
            .setPositiveButton(R.string.dialog_ok) { _, _ ->
                val name = input.text.toString().trim()
                if (name.isNotEmpty() && !viewModel.createFolder(name)) {
                    Toast.makeText(requireContext(), R.string.toast_folder_exists, Toast.LENGTH_SHORT).show()
                } else if (name.isNotEmpty()) {
                    refreshOppositeIfSamePath() // 新建成功：对面若同路径同步刷新
                }
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    fun sync() {
        val current = viewModel.currentPath.value
        // 边界保护：路径为空（尚未加载任何目录）时不发起跳转
        if (current.isEmpty()) return
        panelsViewModel.requestNavigate(otherPanel(), current)
    }

    /** 顶栏 ⋮ 菜单触发：选中当前目录全部文件。 */
    fun selectAll() {
        viewModel.selectAll()
    }

    // ----------------------------------------------------------------- 交互处理

    private fun onItemClick(item: FileItem) {
        panelsViewModel.setActive(panel)
        // 浮层打开中：单击切换该条目的选中状态（不进入目录/打开文件）。
        if (actionsPopup != null) {
            viewModel.toggleSelection(item.path)
            return
        }
        if (viewModel.selection.value.isNotEmpty()) {
            viewModel.toggleSelection(item.path)
            return
        }
        if (item.isDirectory) {
            viewModel.load(item.path)
        } else {
            openFile(item)
        }
    }

    /**
     * 条目左右滑动
     */
    private fun onSwipeToggle(item: FileItem) {
        panelsViewModel.setActive(panel)
        viewModel.toggleSelection(item.path)
    }

    private fun onItemLongClick(item: FileItem) {
        panelsViewModel.setActive(panel)
        // 总是把当前长按的条目加入选中；浮层已开则只更新选中不重弹。
        if (viewModel.selection.value.isEmpty()) {
            viewModel.toggleSelection(item.path) // 加入
        } else if (item.path !in viewModel.selection.value) {
            viewModel.toggleSelection(item.path) // 继续添加
        }
        showActionsPopup()
    }

    private fun openFile(item: FileItem) {
        val uri = FileProvider.getUriForFile(
            requireContext(),
            "${requireContext().packageName}.fileprovider",
            item.file
        )
        val mime = MimeTypeMap.getSingleton()
            .getMimeTypeFromExtension(item.extension) ?: "*/*"
        val intent = android.content.Intent(android.content.Intent.ACTION_VIEW, uri)
            .setType(mime)
            .addFlags(android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION)
        try {
            startActivity(intent)
        } catch (e: Exception) {
            Toast.makeText(requireContext(), R.string.toast_no_app, Toast.LENGTH_SHORT).show()
        }
    }

    private fun showActionsPopup() {
        val ctx = requireContext()
        val root = LayoutInflater.from(ctx).inflate(R.layout.popup_file_actions, null, false)
        val grid = root.findViewById<GridLayout>(R.id.popupGrid)
        root.findViewById<View>(R.id.popupClose).setOnClickListener {
            viewModel.clearSelection()
            dismissActionsPopup()
        }

        val selected = viewModel.selection.value
        val singleSel = selected.size == 1
        val firstFile = selected.firstOrNull()?.let { File(it) }
        val firstItem = firstFile?.let { FileItem.fromFile(it) }

        // 操作定义：(标签, 图标, 是否可点, 点击)
        val ops = buildList {
            add(Op(getString(R.string.popup_action_copy), R.drawable.ic_copy, true) {
                copyOrMove(isMove = false)
            })
            add(Op(getString(R.string.popup_action_move), R.drawable.ic_move, true) {
                copyOrMove(isMove = true)
            })
            add(Op(getString(R.string.popup_action_delete), R.drawable.ic_delete, true) {
                confirmDelete()
            })
            add(Op(getString(R.string.popup_action_rename), R.drawable.ic_rename, singleSel) {
                showRename()
            })
            add(Op(
                getString(R.string.popup_action_properties),
                R.drawable.ic_properties,
                singleSel
            ) { showProperties() })
            if (firstItem != null && !firstItem.isDirectory) {
                add(Op(getString(R.string.popup_action_open_with), R.drawable.ic_file, singleSel) {
                    firstItem.let { openFile(it) }
                })
            }
        }

        grid.removeAllViews()
        ops.forEach { op ->
            val item = LayoutInflater.from(ctx).inflate(R.layout.item_popup_action, grid, false)
            item.findViewById<ImageView>(R.id.actionIcon).setImageResource(op.icon)
            item.findViewById<TextView>(R.id.actionLabel).text = op.label
            item.isEnabled = op.enabled
            item.alpha = if (op.enabled) 1f else 0.4f
            if (op.enabled) item.setOnClickListener {
                op.onClick()
                dismissActionsPopup()
            }
            grid.addView(item)
        }

        val popup = PopupWindow(
            root,
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT,
            true
        )
        popup.setBackgroundDrawable(ColorDrawable(Color.TRANSPARENT))
        popup.isOutsideTouchable = true
        popup.isTouchable = true
        popup.animationStyle = R.style.PopupAnimation // 自定义缩放+淡入淡出，利落可打断
        popup.setOnDismissListener {
            actionsPopup = null
        }

        // 在锚点列表项下方居中显示；不足以容纳时改为屏幕底部。
        val anchorView = binding.recyclerView
        popup.showAtLocation(anchorView, Gravity.CENTER_HORIZONTAL or Gravity.TOP, 0, yOffsetForCenter(anchorView, root))
        actionsPopup = popup
    }

    private fun yOffsetForCenter(anchor: View, content: View): Int {
        val loc = IntArray(2).also(anchor::getLocationOnScreen)
        val anchorCenterY = loc[1] + anchor.height / 2
        val screenH = resources.displayMetrics.heightPixels
        val contentH = content.measuredHeight.takeIf { it > 0 }
            ?: (resources.displayMetrics.density * 320).toInt() // 估算高度
        val desired = (anchorCenterY - contentH / 2).coerceAtLeast(0)
        return if (desired + contentH > screenH) screenH - contentH else desired
    }

    private fun dismissActionsPopup() {
        actionsPopup?.dismiss()
        actionsPopup = null
    }

    // ----------------------------------------------------------------- 操作实现
    private fun copyOrMove(isMove: Boolean) {
        val destPath = panelsViewModel.getPath(otherPanel())
        val destDir = File(destPath)
        if (!destDir.isDirectory) return
        val files = viewModel.selection.value.map { File(it) }
        if (files.isEmpty()) return
        var ok = 0
        files.forEach { src ->
            val r = if (isMove) FileUtils.moveTo(src, destDir)
                    else FileUtils.copyTo(src, destDir) != null
            if (r) ok++
        }
        val msg = if (isMove) R.string.toast_moved else R.string.toast_copied
        Toast.makeText(
            requireContext(),
            if (ok > 0) getString(msg, ok) else getString(R.string.toast_op_fail),
            Toast.LENGTH_SHORT
        ).show()
        viewModel.clearSelection()
        if (ok > 0) {
            panelsViewModel.requestNavigate(otherPanel(), destPath) // 对面面板跳转/刷新以显示结果
            reloadCurrent() // 源面板（本面板）立即刷新，被移走/复制走的文件即时更新
        }
    }

    private fun confirmDelete() {
        val targets = viewModel.selection.value.toSet()
        if (targets.isEmpty()) {
            Toast.makeText(requireContext(), R.string.toast_nothing_selected, Toast.LENGTH_SHORT).show()
            return
        }
        AlertDialog.Builder(requireContext())
            .setTitle(getString(R.string.dialog_delete_confirm_title, targets.size))
            .setMessage(R.string.dialog_delete_confirm_msg)
            .setPositiveButton(R.string.dialog_ok) { _, _ ->
                // 删除在后台线程执行（ViewModel 内部），完成后主线程回调显示结果
                viewModel.deletePaths(targets) { deleted ->
                    if (deleted > 0) {
                        Toast.makeText(requireContext(), getString(R.string.toast_deleted, deleted), Toast.LENGTH_SHORT).show()
                        refreshOppositeIfSamePath() // 删除成功：对面若同路径同步刷新
                    } else if (!StoragePermission.hasAccess(requireContext())) {
                        Toast.makeText(requireContext(), R.string.toast_need_all_files_access, Toast.LENGTH_LONG).show()
                    } else {
                        Toast.makeText(requireContext(), getString(R.string.toast_deleted, 0), Toast.LENGTH_SHORT).show()
                    }
                }
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    /** 若对面面板也显示当前目录（双窗口同路径），触发其刷新，保证两侧内容一致。 */
    private fun refreshOppositeIfSamePath() {
        val cur = viewModel.currentPath.value
        if (cur.isEmpty()) return
        if (panelsViewModel.getPath(otherPanel()) == cur) {
            (requireActivity() as? MainRouter)?.getFragment(otherPanel())?.reloadCurrent()
        }
    }

    private fun showRename() {
        val path = viewModel.selection.value.firstOrNull() ?: return
        val file = File(path)
        val input = EditText(requireContext()).apply {
            setText(file.name)
            setSelection(file.name.length)
        }
        AlertDialog.Builder(requireContext())
            .setTitle(R.string.action_rename)
            .setView(input)
            .setPositiveButton(R.string.dialog_ok) { _, _ ->
                val newName = input.text.toString().trim()
                if (!viewModel.renameSelected(newName)) {
                    Toast.makeText(requireContext(), R.string.toast_rename_fail, Toast.LENGTH_SHORT).show()
                } else {
                    refreshOppositeIfSamePath() // 重命名成功：对面若同路径同步刷新
                }
            }
            .setNegativeButton(R.string.dialog_cancel, null)
            .show()
    }

    private fun showProperties() {
        val path = viewModel.selection.value.firstOrNull() ?: return
        val item = FileItem.fromFile(File(path))
        val view = layoutInflater.inflate(R.layout.dialog_properties, null)
        view.findViewById<TextView>(R.id.prop_name).text = getString(R.string.prop_name, item.name)
        view.findViewById<TextView>(R.id.prop_path).text = getString(R.string.prop_path, item.path)
        val size = if (item.isDirectory) {
            FileUtils.formatSize(FileUtils.directorySize(item.file))
        } else {
            FileUtils.formatSize(item.size)
        }
        view.findViewById<TextView>(R.id.prop_size).text = getString(R.string.prop_size, size)
        view.findViewById<TextView>(R.id.prop_modified).text =
            getString(R.string.prop_modified, FileUtils.formatDate(item.lastModified))

        val typeText = when (FileUtils.getType(item.file)) {
            FileType.DIRECTORY -> "文件夹"
            FileType.IMAGE -> "图片"
            FileType.AUDIO -> "音频"
            FileType.VIDEO -> "视频"
            FileType.APK -> "安装包"
            FileType.TEXT -> "文本"
            FileType.ARCHIVE -> "压缩包"
            FileType.OTHER -> "文件"
        }
        view.findViewById<TextView>(R.id.prop_type).text = getString(R.string.prop_type, typeText)

        val perms = buildString {
            if (item.file.canRead()) append("读 ")
            if (item.file.canWrite()) append("写 ")
            if (item.file.canExecute()) append("执行")
        }.ifBlank { "无" }
        view.findViewById<TextView>(R.id.prop_perms).text = getString(R.string.prop_perms, perms)

        AlertDialog.Builder(requireContext())
            .setTitle(R.string.properties_title)
            .setView(view)
            .setPositiveButton(R.string.dialog_ok, null)
            .show()
    }

    // ----------------------------------------------------------------- 工具

    private fun otherPanel(): String = if (panel == "left") "right" else "left"

    private fun initialPath(): String {
        return Environment.getExternalStorageDirectory().absolutePath
    }

    private data class Op(
        val label: String,
        val icon: Int,
        val enabled: Boolean,
        val onClick: () -> Unit
    )

    companion object {
        private const val ARG_PANEL = "panel"

        private val SHARED_POOL = androidx.recyclerview.widget.RecyclerView.RecycledViewPool()

        fun newInstance(panel: String): FileListFragment = FileListFragment().apply {
            arguments = Bundle().apply { putString(ARG_PANEL, panel) }
        }
    }
}