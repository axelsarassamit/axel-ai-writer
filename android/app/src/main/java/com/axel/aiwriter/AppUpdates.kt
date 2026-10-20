package com.axel.aiwriter

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** No GitHub credentials are embedded in the application. */
object AppUpdates {
    private const val RELEASES = "https://github.com/axelsarassamit/axel-ai-writer/releases/latest"
    private const val API = "https://api.github.com/repos/axelsarassamit/axel-ai-writer/releases/latest"
    @Volatile private var checking = false

    fun check(activity: Activity) {
        if (checking) return
        checking = true
        Toast.makeText(activity, "Checking for updates…", Toast.LENGTH_SHORT).show()
        Thread {
            var connection: HttpURLConnection? = null
            try {
                connection = URL(API).openConnection() as HttpURLConnection
                connection.connectTimeout = 15000
                connection.readTimeout = 15000
                connection.setRequestProperty("Accept", "application/vnd.github+json")
                connection.setRequestProperty("User-Agent", "Axel-AI-Writer")
                val code = connection.responseCode
                if (code == 404 || code == 401 || code == 403) {
                    activity.runOnUiThread {
                        if (!activity.isFinishing && !activity.isDestroyed) {
                            AlertDialog.Builder(activity)
                                .setTitle("Check private releases")
                                .setMessage("This repository requires GitHub sign-in. Open the latest release in your browser, then download its APK and tap Update. Your installed version is ${installedVersion(activity)}.")
                                .setPositiveButton("Open releases") { _, _ -> open(activity, RELEASES) }
                                .setNegativeButton("Cancel", null).show()
                        }
                    }
                } else {
                    kotlin.check(code in 200..299) { "Update server returned $code. Try again later." }
                    val release = connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
                    val latest = release.getString("tag_name").removePrefix("v")
                    val installed = installedVersion(activity)
                    val newer = compareVersions(latest, installed) > 0
                    activity.runOnUiThread {
                        if (!activity.isFinishing && !activity.isDestroyed) {
                            val dialog = AlertDialog.Builder(activity)
                                .setTitle(if (newer) "Update available: $latest" else "You're up to date")
                                .setMessage(if (newer) "Installed: $installed\nDownload the signed APK from the release page and choose Update. Your settings are kept." else "Installed: $installed\nLatest release: $latest")
                                .setNegativeButton("Close", null)
                            if (newer) dialog.setPositiveButton("Download update") { _, _ -> open(activity, RELEASES) }
                            dialog.show()
                        }
                    }
                }
            } catch (error: Exception) {
                activity.runOnUiThread {
                    if (!activity.isFinishing && !activity.isDestroyed) {
                        AlertDialog.Builder(activity).setTitle("Couldn't check for updates")
                            .setMessage("Check your connection and try again. You can also open the release page.")
                            .setPositiveButton("Open releases") { _, _ -> open(activity, RELEASES) }
                            .setNegativeButton("Close", null).show()
                    }
                }
            } finally {
                connection?.disconnect()
                checking = false
            }
        }.start()
    }

    private fun installedVersion(activity: Activity) = activity.packageManager
        .getPackageInfo(activity.packageName, 0).versionName ?: "0.0.0"

    internal fun compareVersions(left: String, right: String): Int {
        val a = left.split('.').map { it.toIntOrNull() ?: 0 }
        val b = right.split('.').map { it.toIntOrNull() ?: 0 }
        for (i in 0 until maxOf(a.size, b.size)) {
            val difference = (a.getOrElse(i) { 0 }).compareTo(b.getOrElse(i) { 0 })
            if (difference != 0) return difference
        }
        return 0
    }

    private fun open(activity: Activity, url: String) {
        runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure { Toast.makeText(activity, "Install a browser to open releases.", Toast.LENGTH_LONG).show() }
    }
}
