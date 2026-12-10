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
                                .setNegativeButton("Cancel", null)
                                .show()
                        }
                    }
                } else {
                    kotlin.check(code in 200..299) { "Update server returned $code. Try again later." }
                    val release = connection.inputStream.bufferedReader().use { JSONObject(it.readText()) }
                    val latest = release.getString("tag_name").removePrefix("v")
                    val installed = installedVersion(activity)
                    val newer = compareVersions(latest, installed) > 0
                    val releaseNotes = release.optString("body", "").trim()
                        .take(360)
                        .let { if (it.length == 360) "$it…" else it }
                    val apkUrl = findApkDownloadUrl(release) ?: RELEASES

                    activity.runOnUiThread {
                        if (!activity.isFinishing && !activity.isDestroyed) {
                            val message = if (newer) {
                                buildString {
                                    append("Installed: $installed\nLatest: $latest")
                                    if (releaseNotes.isNotBlank()) {
                                        append("\n\nWhat's new:\n$releaseNotes")
                                    }
                                    append("\n\nDownload the signed APK and choose Update. Your settings and trained voices are kept.")
                                }
                            } else {
                                "Installed: $installed\nLatest release: $latest"
                            }

                            val dialog = AlertDialog.Builder(activity)
                                .setTitle(if (newer) "Update available: $latest" else "You're up to date")
                                .setMessage(message)
                                .setNegativeButton("Close", null)
                            if (newer) {
                                dialog.setPositiveButton("Download APK") { _, _ -> open(activity, apkUrl) }
                                if (apkUrl != RELEASES) {
                                    dialog.setNeutralButton("Release page") { _, _ -> open(activity, RELEASES) }
                                }
                            }
                            dialog.show()
                        }
                    }
                }
            } catch (_: Exception) {
                activity.runOnUiThread {
                    if (!activity.isFinishing && !activity.isDestroyed) {
                        AlertDialog.Builder(activity)
                            .setTitle("Couldn't check for updates")
                            .setMessage("Check your connection and try again. You can also open the release page.")
                            .setPositiveButton("Open releases") { _, _ -> open(activity, RELEASES) }
                            .setNegativeButton("Close", null)
                            .show()
                    }
                }
            } finally {
                runCatching { connection?.disconnect() }
                checking = false
            }
        }.start()
    }

    private fun findApkDownloadUrl(release: JSONObject): String? {
        val assets = release.optJSONArray("assets") ?: return null
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name", "")
            val url = asset.optString("browser_download_url", "")
            if (name.endsWith(".apk", ignoreCase = true) && url.isNotBlank()) {
                return url
            }
        }
        return null
    }

    private fun installedVersion(activity: Activity) = activity.appVersionName()

    internal fun compareVersions(left: String, right: String): Int {
        val (leftNums, leftPre) = parseVersionParts(left)
        val (rightNums, rightPre) = parseVersionParts(right)
        for (i in 0 until maxOf(leftNums.size, rightNums.size)) {
            val difference = leftNums.getOrElse(i) { 0 }.compareTo(rightNums.getOrElse(i) { 0 })
            if (difference != 0) return difference
        }
        return when {
            leftPre.isEmpty() && rightPre.isNotEmpty() -> 1
            leftPre.isNotEmpty() && rightPre.isEmpty() -> -1
            else -> leftPre.compareTo(rightPre)
        }
    }

    private fun parseVersionParts(raw: String): Pair<List<Int>, String> {
        val cleaned = raw.trim().removePrefix("v").removePrefix("V").substringBefore('+')
        val core = cleaned.substringBefore('-')
        val pre = if ('-' in cleaned) cleaned.substringAfter('-').lowercase() else ""
        val numbers = core.split('.').map { it.toIntOrNull() ?: 0 }
        return numbers to pre
    }

    private fun open(activity: Activity, url: String) {
        runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }
            .onFailure { Toast.makeText(activity, "Install a browser to open releases.", Toast.LENGTH_LONG).show() }
    }
}
