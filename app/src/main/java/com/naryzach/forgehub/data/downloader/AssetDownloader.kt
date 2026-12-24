package com.naryzach.forgehub.data.downloader

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.widget.Toast
import java.util.Locale

object AssetDownloader {

    /** @param token goes along as a header. It must belong to the server of this address. */
    fun download(context: Context, url: String, fileName: String, repoName: String, token: String?) {
        val name = safeFileName(fileName)
        val message = try {
            val request = DownloadManager.Request(Uri.parse(url))
                .setTitle(name)
                .setDescription(repoName)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
            if (token != null) request.addRequestHeader("Authorization", "token $token")
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                request.setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, name)
            } else {
                // The shared folder needs a permission there. The Downloads app lists the file either way.
                request.setDestinationInExternalFilesDir(context, Environment.DIRECTORY_DOWNLOADS, name)
            }
            context.getSystemService(DownloadManager::class.java).enqueue(request)
            "Downloading $name"
        } catch (e: RuntimeException) {
            "The download cannot start: ${e.localizedMessage ?: "Android's download service refused it"}"
        }
        Toast.makeText(context, message, Toast.LENGTH_LONG).show()
    }

    /** A branch can be called "feature/x", and a server can send any name. */
    fun safeFileName(name: String): String =
        name.map { if (it in "/\\:*?\"<>|" || it.isISOControl()) '-' else it }.joinToString("").trim().trimStart('.').ifEmpty { "download" }

    fun formatFileSize(bytes: Long): String {
        if (bytes < 1024) return "${bytes.coerceAtLeast(0)} B"
        val units = listOf("KB", "MB", "GB", "TB")
        var size = bytes / 1024.0
        var unit = 0
        while (size >= 1024 && unit < units.lastIndex) {
            size /= 1024
            unit++
        }
        return String.format(Locale.getDefault(), "%.1f %s", size, units[unit])
    }
}
