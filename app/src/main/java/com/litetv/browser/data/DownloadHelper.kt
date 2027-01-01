package com.litetv.browser.data

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.webkit.CookieManager
import android.webkit.URLUtil
import java.io.File

data class DownloadedFile(
    val name: String,
    val path: String,
    val sizeBytes: Long,
    val lastModified: Long
)

class DownloadHelper(private val context: Context) {

    fun enqueueDownload(url: String, userAgent: String, contentDisposition: String?, mimeType: String?): String? {
        return try {
            val fileName = URLUtil.guessFileName(url, contentDisposition, mimeType)
            val request = DownloadManager.Request(Uri.parse(url)).apply {
                setTitle(fileName)
                setDescription("Đang tải xuống bằng LiteTV Browser")
                setMimeType(mimeType)
                addRequestHeader("User-Agent", userAgent)
                val cookies = CookieManager.getInstance().getCookie(url)
                if (!cookies.isNullOrEmpty()) {
                    addRequestHeader("Cookie", cookies)
                }
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, fileName)
            }
            val dm = context.getSystemService(Context.DOWNLOAD_SERVICE) as DownloadManager
            dm.enqueue(request)
            fileName
        } catch (_: Exception) {
            null
        }
    }

    fun getDownloadedFiles(): MutableList<DownloadedFile> {
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: return mutableListOf()
        val files = dir.listFiles() ?: return mutableListOf()
        return files
            .filter { it.isFile }
            .sortedByDescending { it.lastModified() }
            .map {
                DownloadedFile(
                    name = it.name,
                    path = it.absolutePath,
                    sizeBytes = it.length(),
                    lastModified = it.lastModified()
                )
            }
            .toMutableList()
    }

    fun deleteFile(path: String): Boolean = try {
        File(path).delete()
    } catch (_: Exception) {
        false
    }
}
