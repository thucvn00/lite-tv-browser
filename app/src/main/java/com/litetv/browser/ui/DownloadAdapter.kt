package com.litetv.browser.ui

import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.litetv.browser.data.DownloadedFile
import com.litetv.browser.databinding.ItemDownloadBinding
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

class DownloadAdapter(
    private var items: MutableList<DownloadedFile>,
    private val onClick: (DownloadedFile) -> Unit,
    private val onDelete: (DownloadedFile) -> Unit
) : RecyclerView.Adapter<DownloadAdapter.ViewHolder>() {

    private val dateFormat = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault())

    inner class ViewHolder(val binding: ItemDownloadBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemDownloadBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = items[position]
        val b = holder.binding
        b.tvFileName.text = item.name
        b.tvFileMeta.text = "${formatSize(item.sizeBytes)} • ${dateFormat.format(Date(item.lastModified))}"

        b.root.setOnClickListener { onClick(item) }
        b.root.setOnLongClickListener {
            onDelete(item)
            true
        }
        b.root.setOnFocusChangeListener { v, hasFocus ->
            val scale = if (hasFocus) 1.03f else 1.0f
            v.animate().scaleX(scale).scaleY(scale).setDuration(110).start()
        }
    }

    override fun getItemCount(): Int = items.size

    fun updateData(newItems: List<DownloadedFile>) {
        items = newItems.toMutableList()
        notifyDataSetChanged()
    }

    private fun formatSize(bytes: Long): String {
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        return when {
            mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
            kb >= 1.0 -> String.format(Locale.US, "%.0f KB", kb)
            else -> "$bytes B"
        }
    }
}
