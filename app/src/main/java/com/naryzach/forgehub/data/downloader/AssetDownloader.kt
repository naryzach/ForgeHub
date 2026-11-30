package com.naryzach.forgehub.data.downloader

import android.app.DownloadManager
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.widget.Toast
import com.naryzach.forgehub.data.model.ReleaseAsset

object AssetDownloader {

    fun downloadAsset(
        context: Context,
        asset: ReleaseAsset,
        repoName: String,
        token: String = "",
        serverUrl: String = ""
    ): Long {
        try {
            val downloadUri = Uri.parse(asset.browserDownloadUrl)
            val request = DownloadManager.Request(downloadUri).apply {
                setTitle(asset.name)
                setDescription("Downloading $repoName release asset")
                setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, asset.name)
                setAllowedOverMetered(true)
                setAllowedOverRoaming(true)

                // The access token goes only to the server it belongs to, never to some other host a link points at.
                val downloadHost = downloadUri.host
                val serverHost = runCatching { Uri.parse(serverUrl).host }.getOrNull()
                if (token.isNotBlank() && downloadHost != null && downloadHost.equals(serverHost, ignoreCase = true)) {
                    addRequestHeader("Authorization", "token $token")
                }
            }

            val manager = context.getSystemService(Context.DOWNLOAD_SERVICE) as? DownloadManager
            if (manager != null) {
                val id = manager.enqueue(request)
                Toast.makeText(context, "Download started: ${asset.name}", Toast.LENGTH_SHORT).show()
                return id
            } else {
                Toast.makeText(context, "Download manager not available", Toast.LENGTH_SHORT).show()
            }
        } catch (e: Exception) {
            Toast.makeText(context, "Error downloading: ${e.localizedMessage}", Toast.LENGTH_LONG).show()
        }
        return -1L
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes <= 0) return "0 B"
        val units = arrayOf("B", "KB", "MB", "GB")
        var size = bytes.toDouble()
        var unitIndex = 0
        while (size >= 1024 && unitIndex < units.lastIndex) {
            size /= 1024
            unitIndex++
        }
        return String.format("%.1f %s", size, units[unitIndex])
    }
}
