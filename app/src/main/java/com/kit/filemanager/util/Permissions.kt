package com.kit.filemanager.util

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Environment
import androidx.activity.result.ActivityResultLauncher
import androidx.core.content.ContextCompat
import java.io.File

/**
 * 存储权限处理
 */
object StoragePermission {

    private val READ = Manifest.permission.READ_EXTERNAL_STORAGE
    private val WRITE = Manifest.permission.WRITE_EXTERNAL_STORAGE
    private val MANAGE = Manifest.permission.MANAGE_EXTERNAL_STORAGE

    /** 当前是否已具备访问外部存储的能力。 */
    fun hasAccess(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
            Environment.isExternalStorageManager() || probeWriteAccess()
        } else {
            ContextCompat.checkSelfPermission(context, READ) == PackageManager.PERMISSION_GRANTED
        }
    }

    /**
     * 在共享存储根目录实际写入并删除一个临时文件，验证真实读写删除能力。
     * 能写能删 = 删除/重命名等 File API 操作必然可用。
     */
    private fun probeWriteAccess(): Boolean {
        return try {
            val probe = File(
                Environment.getExternalStorageDirectory(),
                ".fm_probe_" + System.currentTimeMillis()
            )
            val created = probe.createNewFile()
            val deleted = if (created) probe.delete() else false
            created && deleted
        } catch (e: Exception) {
            false
        }
    }

    /** 直接调用系统原生权限申请（应用内系统权限对话框，MT Manager 同款）。 */
    fun requestAccess(launcher: ActivityResultLauncher<Array<String>>) {
        launcher.launch(arrayOf(READ, WRITE, MANAGE))
    }
}