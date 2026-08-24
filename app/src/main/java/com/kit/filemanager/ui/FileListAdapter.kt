package com.kit.filemanager.ui

import android.content.Context
import android.view.GestureDetector
import android.view.LayoutInflater
import android.view.MotionEvent
import android.view.ViewGroup
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.ListAdapter
import androidx.recyclerview.widget.RecyclerView
import com.kit.filemanager.R
import com.kit.filemanager.databinding.ItemFileBinding
import com.kit.filemanager.model.FileItem
import com.kit.filemanager.model.FileType
import com.kit.filemanager.util.FileUtils
import kotlin.math.abs

/**
 * 文件列表适配器。选中态通过 [setSelected] 整体刷新。
 */
class FileListAdapter(
    private val onItemClick: (FileItem) -> Unit,
    private val onItemLongClick: (FileItem) -> Unit,
    private val onSwipeToggle: (FileItem) -> Unit
) : ListAdapter<FileItem, FileListAdapter.VH>(DIFF) {

    private var selected = emptySet<String>()

    fun setSelected(set: Set<String>) {
        selected = set
        notifyDataSetChanged()
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): VH {
        val binding = ItemFileBinding.inflate(LayoutInflater.from(parent.context), parent, false)
        return VH(binding)
    }

    override fun onBindViewHolder(holder: VH, position: Int) {
        val item = getItem(position)
        holder.bind(item, selected.contains(item.path))
    }

    private fun iconFor(item: FileItem): Int = when (FileUtils.getType(item.file)) {
        FileType.DIRECTORY -> R.drawable.ic_folder
        FileType.IMAGE -> R.drawable.ic_image
        FileType.AUDIO -> R.drawable.ic_audio
        FileType.VIDEO -> R.drawable.ic_video
        FileType.APK -> R.drawable.ic_apk
        FileType.TEXT -> R.drawable.ic_text
        FileType.ARCHIVE -> R.drawable.ic_archive
        FileType.OTHER -> R.drawable.ic_file
    }

    inner class VH(val binding: ItemFileBinding) : RecyclerView.ViewHolder(binding.root) {

        /** 水平滑动检测 */
        private val swipeDetector: GestureDetector
        private var swipeTriggered = false

        init {
            val context = binding.root.context
            val threshold = (32 * context.resources.displayMetrics.density).toInt() // ~32dp

            swipeDetector = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
                override fun onScroll(
                    e1: MotionEvent?,
                    e2: MotionEvent,
                    distanceX: Float,
                    distanceY: Float
                ): Boolean {
                    if (swipeTriggered) return false
                    val startX = e1?.x ?: e2.x
                    val startY = e1?.y ?: e2.y
                    val dx = e2.x - startX
                    val dy = e2.y - startY
                    // 水平位移为主且超过阈值 → 视为打标滑动（不消费，垂直滚动照常）
                    if (abs(dx) > threshold && abs(dx) > abs(dy) * 1.5f) {
                        swipeTriggered = true
                        val pos = bindingAdapterPosition
                        if (pos != RecyclerView.NO_POSITION) {
                            onSwipeToggle(getItem(pos))
                        }
                        return true
                    }
                    return false
                }
            })

            binding.root.setOnTouchListener { _, event ->
                when (event.actionMasked) {
                    MotionEvent.ACTION_DOWN -> swipeTriggered = false
                    else -> {}
                }
                swipeDetector.onTouchEvent(event)
                false // 不消费事件，垂直滚动照常工作
            }

            binding.root.setOnClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) onItemClick(getItem(pos))
            }
            binding.root.setOnLongClickListener {
                val pos = bindingAdapterPosition
                if (pos != RecyclerView.NO_POSITION) onItemLongClick(getItem(pos))
                true
            }
        }

        fun bind(item: FileItem, isSel: Boolean) {
            binding.name.text = item.name
            binding.sub.text = if (item.isDirectory) "文件夹" else FileUtils.formatSize(item.size)
            binding.icon.setImageResource(iconFor(item))
            binding.root.isActivated = isSel
            val color = if (isSel) {
                ContextCompat.getColor(binding.root.context, R.color.selected_bg)
            } else {
                ContextCompat.getColor(binding.root.context, android.R.color.transparent)
            }
            binding.root.setBackgroundColor(color)
        }
    }

    companion object {
        private val DIFF = object : DiffUtil.ItemCallback<FileItem>() {
            override fun areItemsTheSame(a: FileItem, b: FileItem): Boolean = a.path == b.path
            override fun areContentsTheSame(a: FileItem, b: FileItem): Boolean = a == b
        }
    }
}