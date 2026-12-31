package com.litetv.browser.ui

import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.litetv.browser.data.Bookmark
import com.litetv.browser.databinding.ItemBookmarkBinding

class BookmarkAdapter(
    private var items: MutableList<Bookmark>,
    private val onClick: (Bookmark) -> Unit,
    private val onLongClick: (Bookmark) -> Unit
) : RecyclerView.Adapter<BookmarkAdapter.ViewHolder>() {

    inner class ViewHolder(val binding: ItemBookmarkBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemBookmarkBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = items[position]
        val b = holder.binding
        b.tvBookmarkTitle.text = item.title
        b.tvBookmarkUrl.text = item.url.removePrefix("https://").removePrefix("http://").removeSuffix("/")
        b.tvBookmarkIcon.text = item.title.take(1).uppercase()

        val circle = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(item.accentColor)
        }
        b.tvBookmarkIcon.background = circle

        b.root.setOnClickListener { onClick(item) }
        b.root.setOnLongClickListener {
            onLongClick(item)
            true
        }
        b.root.setOnFocusChangeListener { v, hasFocus ->
            val scale = if (hasFocus) 1.07f else 1.0f
            v.animate().scaleX(scale).scaleY(scale).setDuration(120).start()
            v.elevation = if (hasFocus) 12f else 2f
        }
    }

    override fun getItemCount(): Int = items.size

    fun updateData(newItems: List<Bookmark>) {
        items = newItems.toMutableList()
        notifyDataSetChanged()
    }
}
