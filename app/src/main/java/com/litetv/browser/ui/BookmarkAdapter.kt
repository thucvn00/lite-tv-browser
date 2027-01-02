package com.litetv.browser.ui

import android.graphics.Color
import android.graphics.drawable.GradientDrawable
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.litetv.browser.R
import com.litetv.browser.data.Bookmark
import com.litetv.browser.databinding.ItemBookmarkBinding

class BookmarkAdapter(
    private var items: MutableList<Bookmark>,
    private val onClick: (Bookmark) -> Unit,
    private val onLongClick: (Bookmark) -> Unit,
    private val onAddClick: () -> Unit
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
        val b = holder.binding
        val isAddTile = position == items.size

        if (isAddTile) {
            b.cardSurface.setBackgroundResource(R.drawable.bg_add_tile)
            b.tvBookmarkIcon.visibility = View.GONE
            b.tvBookmarkBrand.text = "+"
            b.tvBookmarkBrand.textSize = 34f
            b.tvBookmarkBrand.setTextColor(Color.WHITE)
            b.tvBookmarkTitle.text = "Thêm trang web"

            b.root.setOnClickListener { onAddClick() }
            b.root.setOnLongClickListener(null)
        } else {
            val item = items[position]
            b.cardSurface.setBackgroundResource(R.drawable.bg_suggested_card)
            b.tvBookmarkIcon.visibility = View.VISIBLE
            b.tvBookmarkIcon.text = item.title.take(1).uppercase()
            b.tvBookmarkBrand.text = item.title
            b.tvBookmarkBrand.textSize = 16f
            b.tvBookmarkBrand.setTextColor(0xFF111827.toInt())
            b.tvBookmarkTitle.text = item.title

            val badge = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(item.accentColor)
            }
            b.tvBookmarkIcon.background = badge

            b.root.setOnClickListener { onClick(item) }
            b.root.setOnLongClickListener {
                onLongClick(item)
                true
            }
        }

        b.root.setOnFocusChangeListener { v, hasFocus ->
            b.cardSurface.isSelected = hasFocus
            val scale = if (hasFocus) 1.06f else 1.0f
            v.animate().scaleX(scale).scaleY(scale).setDuration(120).start()
            v.elevation = if (hasFocus) 12f else 2f
        }
    }

    override fun getItemCount(): Int = items.size + 1

    fun updateData(newItems: List<Bookmark>) {
        items = newItems.toMutableList()
        notifyDataSetChanged()
    }
}
