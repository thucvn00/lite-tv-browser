package com.litetv.browser.data

data class Bookmark(
    val title: String,
    val url: String,
    val accentColor: Int = 0xFF2563EB.toInt()
)
