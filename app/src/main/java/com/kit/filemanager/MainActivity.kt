package com.kit.filemanager

import android.content.ClipboardManager
import android.content.Context
import android.os.Bundle
import android.os.Environment
import android.view.View
import android.widget.EditText
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.ActionBarDrawerToggle
import androidx.core.view.GravityCompat
import androidx.lifecycle.lifecycleScope
import com.kit.filemanager.databinding.ActivityMainBinding
import com.kit.filemanager.ui.FileListFragment
import com.kit.filemanager.ui.MainRouter
import com.kit.filemanager.util.StoragePermission
import com.kit.filemanager.viewmodel.PanelsViewModel
import java.lang.ref.WeakReference
import kotlinx.coroutines.flow.collect
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * 主活动
 */
class MainActivity : AppCompatActivity(), MainRouter {

    private lateinit var binding: ActivityMainBinding
    private val panelsViewModel: PanelsViewModel by viewModels()

    private val fragments = mutableMapOf<String, WeakReference<FileListFragment>>()

    private val permissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {
        // 系统原生权限弹窗（允许/不允许）点完后，刷新面板即可
        panelsViewModel.triggerReload()
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityMainBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.topToolbar)
        supportActionBar?.title = "" // 路径改用顶栏内的小字滚动视图，避免默认大标题

        val toggle = ActionBarDrawerToggle(
            this, binding.drawerLayout, binding.topToolbar,
            R.string.app_name, R.string.app_name
        )
        binding.drawerLayout.addDrawerListener(toggle)
        toggle.syncState()
        if (savedInstanceState == null) {
            supportFragmentManager.beginTransaction()
                .add(R.id.panelLeft, FileListFragment.newInstance("left"), "left")
                .add(R.id.panelRight, FileListFragment.newInstance("right"), "right")
                .commit()
        }

        setupTopbarTitle()

        binding.navView.setNavigationItemSelectedListener { item ->
            val path = pathForItem(item.itemId)
            if (path != null) {
                panelsViewModel.requestNavigate(panelsViewModel.active.value, path)
                binding.drawerLayout.closeDrawer(GravityCompat.START)
                true
            } else {
                false
            }
        }

        if (!StoragePermission.hasAccess(this)) {
            StoragePermission.requestAccess(permissionLauncher)
        }

        setupBackNavigation()
    }

    /**
     * 返回键行为：
     * 1) 抽屉打开时，先收起抽屉；
     * 2) 否则当前激活面板逐级回退到上层目录；
     * 3) 已处于最顶层目录时，再按一次才退出到系统桌面。
     */
    private fun setupBackNavigation() {
        onBackPressedDispatcher.addCallback(this, object : androidx.activity.OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                // 抽屉优先收起
                if (binding.drawerLayout.isDrawerOpen(GravityCompat.START)) {
                    binding.drawerLayout.closeDrawer(GravityCompat.START)
                    return
                }
                // 逐级回退目录
                val active = panelsViewModel.active.value
                val current = panelsViewModel.getPath(active)
                val parent = if (current.isNotEmpty()) java.io.File(current).parent else null
                if (parent != null && parent != current) {
                    panelsViewModel.requestNavigate(active, parent)
                    return
                }
                // 已在根目录：交还给系统（退出应用）
                finish()
            }
        })
    }

    private fun setupTopbarTitle() {
        lifecycleScope.launch {
            combine(panelsViewModel.active, panelsViewModel.paths) { a, p ->
                (p[a] ?: "").ifEmpty { getString(R.string.app_name) }
            }.collect { path ->
                binding.pathText.text = path
                // 路径较长时滚动到末尾，确保当前目录可见而非被截断
                binding.pathText.post {
                    binding.pathScroll.scrollTo(binding.pathText.width, 0)
                }
            }
        }
        binding.pathText.setOnClickListener { showPathJumpDialog() }
    }

    /**
     * 路径跳转对话框：标题"跳转"+ 路径输入框（预填当前激活面板路径）
     * + 三个文本按钮（粘贴 / 取消 / 确定）。确定后跳转到输入路径。
     */
    private fun showPathJumpDialog() {
        val current = panelsViewModel.paths.value[panelsViewModel.active.value] ?: ""
        val view = layoutInflater.inflate(R.layout.dialog_path_jump, null)
        val input = view.findViewById<EditText>(R.id.pathInput)
        input.setText(current)
        input.setSelection(current.length)
        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.dialog_path_jump_title)
            .setView(view)
            .create()
        view.findViewById<View>(R.id.btnPaste).setOnClickListener {
            // 从系统剪贴板读取并填入（不关闭对话框，方便继续编辑）
            val clip = (getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager)
                ?.primaryClip?.getItemAt(0)?.text?.toString().orEmpty()
            if (clip.isNotEmpty()) {
                input.setText(clip)
                input.setSelection(clip.length)
            }
        }
        view.findViewById<View>(R.id.btnCancel).setOnClickListener { dialog.dismiss() }
        view.findViewById<View>(R.id.btnOk).setOnClickListener {
            val target = input.text.toString().trim()
            if (target.isNotEmpty()) {
                panelsViewModel.requestNavigate(panelsViewModel.active.value, target)
                dialog.dismiss()
            }
        }
        dialog.show()
    }

    override fun onResume() {
        super.onResume()
        // 从权限弹窗返回时刷新面板
        panelsViewModel.triggerReload()
    }

    private fun pathForItem(id: Int): String? = when (id) {
        R.id.nav_internal ->
            Environment.getExternalStorageDirectory().absolutePath
        R.id.nav_download ->
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS).absolutePath
        R.id.nav_dcim ->
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DCIM).absolutePath
        R.id.nav_pictures ->
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES).absolutePath
        R.id.nav_music ->
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC).absolutePath
        R.id.nav_movies ->
            Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES).absolutePath
        R.id.nav_root -> "/"
        else -> null
    }

    // ----------------------------------------------------------------- 顶栏菜单路由到当前激活面板

    override fun onCreateOptionsMenu(menu: android.view.Menu?): Boolean {
        menuInflater.inflate(R.menu.main_toolbar_menu, menu)
        return true
    }

    override fun onOptionsItemSelected(item: android.view.MenuItem): Boolean {
        val frag = getActiveFragment()
        return when (item.itemId) {
            R.id.action_overflow_new_folder -> { frag?.showNewFolder(); true }
            R.id.action_overflow_refresh -> { frag?.reloadCurrent(); true }
            R.id.action_sync -> { frag?.sync(); true }
            R.id.action_overflow_select_all -> { frag?.selectAll(); true }
            else -> super.onOptionsItemSelected(item)
        }
    }

    // ----------------------------------------------------------------- MainRouter

    override fun registerFragment(panel: String, fragment: FileListFragment) {
        fragments[panel] = WeakReference(fragment)
    }

    override fun getActiveFragment(): FileListFragment? =
        fragments[panelsViewModel.active.value]?.get()

    override fun getFragment(panel: String): FileListFragment? =
        fragments[panel]?.get()
}