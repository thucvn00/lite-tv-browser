package com.litetv.browser.ui

import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import androidx.recyclerview.widget.RecyclerView
import com.litetv.browser.R
import com.litetv.browser.browser.SearchSuggestion
import com.litetv.browser.databinding.ItemSuggestionBinding

class SuggestionAdapter(
    private val onSelect: (SearchSuggestion) -> Unit
) : RecyclerView.Adapter<SuggestionAdapter.ViewHolder>() {

    private var items: List<SearchSuggestion> = emptyList()

    inner class ViewHolder(val binding: ItemSuggestionBinding) : RecyclerView.ViewHolder(binding.root)

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): ViewHolder {
        val binding = ItemSuggestionBinding.inflate(
            LayoutInflater.from(parent.context),
            parent,
            false
        )
        return ViewHolder(binding)
    }

    override fun onBindViewHolder(holder: ViewHolder, position: Int) {
        val item = items[position]
        val b = holder.binding
        b.tvSuggestText.text = item.text
        if (!item.subtitle.isNullOrBlank()) {
            b.tvSuggestSubtitle.text = item.subtitle
            b.tvSuggestSubtitle.visibility = View.VISIBLE
        } else {
            b.tvSuggestSubtitle.visibility = View.GONE
        }
        b.ivSuggestIcon.setImageResource(
            if (item.isHistory) R.drawable.ic_history else R.drawable.ic_search
        )
        b.root.setOnClickListener { onSelect(item) }
    }

    override fun getItemCount(): Int = items.size

    fun updateData(newItems: List<SearchSuggestion>) {
        items = newItems
        notifyDataSetChanged()
    }
}
