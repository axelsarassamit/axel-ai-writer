package com.axel.aiwriter

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView
import android.widget.Toast
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest

/** No GitHub credentials are embedded in the application. */
object AppUpdates {
    private const val RELEASES = "https://github.com/axelsarassamit/axel-ai-writer/releases/latest"
    private const val API = "https://api.github.com/repos/axelsarassamit/axel-ai-writer/releases/latest"
    @Volatile private var checking = false
    @Volatile private var downloading = false

    fun check(activity: Activity) {
        if (checking || downloading) return
        checking = true
        Toast.makeText(activity, "Checking for updates…", Toast.LENGTH_SHORT).show()
        Thread {
            var connection: HttpURLConnection? = null
            try {
                connection = (URL(API).openConnection() as HttpURLConnection).apply {
                    connectTimeout = 15000
                    readTimeout = 15000
                    setRequestProperty("Accept", "application/vnd.github+json")
                    setRequestProperty("User-Agent", "Axel-AI-Writer")
                }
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
                    val apkUrl = findAssetUrl(release, ".apk")
                    val shaUrl = findAssetUrl(release, ".apk.sha256")

                    activity.runOnUiThread {
                        if (!activity.isFinishing && !activity.isDestroyed) {
                            val message = if (newer) {
                                buildString {
                                    append("Installed: $installed\nLatest: $latest")
                                    if (releaseNotes.isNotBlank()) {
                                        append("\n\nWhat's new:\n$releaseNotes")
                                    }
                                    append("\n\nDownload and install directly inside the app. Your settings and trained voices are kept.")
                                }
                            } else {
                                "Installed: $installed\nLatest release: $latest"
                            }

                            val dialog = AlertDialog.Builder(activity)
                                .setTitle(if (newer) "Update available: $latest" else "You're up to date")
                                .setMessage(message)
                                .setNegativeButton("Close", null)
                            if (newer) {
                                if (apkUrl != null) {
                                    dialog.setPositiveButton("Update now") { _, _ ->
                                        startInAppUpdate(activity, latest, apkUrl, shaUrl)
                                    }
                                    dialog.setNeutralButton("Release page") { _, _ -> open(activity, RELEASES) }
                                } else {
                                    dialog.setPositiveButton("Open releases") { _, _ -> open(activity, RELEASES) }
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

    private fun startInAppUpdate(
        activity: Activity,
        version: String,
        apkUrl: String,
        shaUrl: String?
    ) {
        if (!activity.packageManager.canRequestPackageInstalls()) {
            AlertDialog.Builder(activity)
                .setTitle("Allow app installs")
                .setMessage("To install updates directly inside Axel AI Writer, enable \"Install unknown apps\" for this app, then tap Update now again.")
                .setPositiveButton("Open settings") { _, _ ->
                    runCatching {
                        activity.startActivity(
                            Intent(
                                Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                                Uri.parse("package:${activity.packageName}")
                            )
                        )
                    }.onFailure {
                        open(activity, apkUrl)
                    }
                }
                .setNegativeButton("Download in browser") { _, _ -> open(activity, apkUrl) }
                .show()
            return
        }

        if (downloading) return
        downloading = true
        var cancelled = false

        val dp = { v: Int -> UiKit.dp(activity, v) }
        val statusText = TextView(activity).apply {
            text = "Connecting to GitHub…"
            textSize = 14f
            setTextColor(UiKit.TEXT_PRIMARY)
            setPadding(0, 0, 0, dp(10))
        }
        val progressBar = ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            isIndeterminate = true
        }
        val box = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(18), dp(22), dp(8))
            addView(statusText)
            addView(progressBar, LinearLayout.LayoutParams(-1, ViewGroup.LayoutParams.WRAP_CONTENT))
        }

        val progressDialog = AlertDialog.Builder(activity)
            .setTitle("Downloading v$version")
            .setView(box)
            .setCancelable(false)
            .setNegativeButton("Cancel") { _, _ -> cancelled = true }
            .create()
        progressDialog.show()

        Thread {
            val updatesDir = ApkFileProvider.updatesDir(activity)
            updatesDir.listFiles()?.forEach { old -> runCatching { old.delete() } }
            val targetApk = File(updatesDir, "axel-ai-writer-v$version.apk")
            val tempApk = File(updatesDir, "axel-ai-writer-v$version.apk.part")

            var conn: HttpURLConnection? = null
            try {
                conn = openFollowingRedirects(apkUrl)
                val code = conn.responseCode
                kotlin.check(code in 200..299) { "Download failed (HTTP $code)" }
                val totalBytes = conn.contentLengthLong
                val digest = MessageDigest.getInstance("SHA-256")
                var downloadedBytes = 0L

                conn.inputStream.use { input ->
                    FileOutputStream(tempApk).use { output ->
                        val buffer = ByteArray(16 * 1024)
                        while (true) {
                            if (cancelled) throw InterruptedException("Cancelled")
                            val read = input.read(buffer)
                            if (read <= 0) break
                            output.write(buffer, 0, read)
                            digest.update(buffer, 0, read)
                            downloadedBytes += read
                            activity.runOnUiThread {
                                if (progressDialog.isShowing) {
                                    if (totalBytes > 0) {
                                        val pct = ((downloadedBytes * 100) / totalBytes).toInt().coerceIn(0, 100)
                                        progressBar.isIndeterminate = false
                                        progressBar.progress = pct
                                        val mbDone = downloadedBytes / (1024.0 * 1024.0)
                                        val mbTotal = totalBytes / (1024.0 * 1024.0)
                                        statusText.text = String.format("Downloading… %d%% (%.2f / %.2f MB)", pct, mbDone, mbTotal)
                                    } else {
                                        val kbDone = downloadedBytes / 1024
                                        statusText.text = "Downloading… $kbDone KB"
                                    }
                                }
                            }
                        }
                    }
                }

                if (!shaUrl.isNullOrBlank()) {
                    activity.runOnUiThread {
                        if (progressDialog.isShowing) statusText.text = "Verifying SHA-256 checksum…"
                    }
                    val expected = fetchExpectedSha256(shaUrl)
                    if (expected != null) {
                        val actual = digest.digest().joinToString("") { "%02x".format(it) }
                        kotlin.check(actual.equals(expected, ignoreCase = true)) {
                            "SHA-256 mismatch. Download may be corrupted."
                        }
                    }
                }

                if (targetApk.exists()) targetApk.delete()
                kotlin.check(tempApk.renameTo(targetApk)) { "Could not prepare update package." }

                activity.runOnUiThread {
                    if (progressDialog.isShowing) progressDialog.dismiss()
                    if (!activity.isFinishing && !activity.isDestroyed) {
                        launchInstaller(activity, targetApk)
                    }
                }
            } catch (_: InterruptedException) {
                runCatching { tempApk.delete() }
                activity.runOnUiThread {
                    if (progressDialog.isShowing) progressDialog.dismiss()
                }
            } catch (err: Exception) {
                runCatching { tempApk.delete() }
                activity.runOnUiThread {
                    if (progressDialog.isShowing) progressDialog.dismiss()
                    if (!activity.isFinishing && !activity.isDestroyed) {
                        AlertDialog.Builder(activity)
                            .setTitle("Update download failed")
                            .setMessage(err.message ?: "Could not download the update.")
                            .setPositiveButton("Open in browser") { _, _ -> open(activity, apkUrl) }
                            .setNegativeButton("Close", null)
                            .show()
                    }
                }
            } finally {
                runCatching { conn?.disconnect() }
                downloading = false
            }
        }.start()
    }

    private fun openFollowingRedirects(startUrl: String): HttpURLConnection {
        var currentUrl = startUrl
        repeat(6) {
            val conn = (URL(currentUrl).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20000
                readTimeout = 30000
                instanceFollowRedirects = false
                setRequestProperty("User-Agent", "Axel-AI-Writer")
            }
            val code = conn.responseCode
            if (code in 300..399) {
                val location = conn.getHeaderField("Location")
                conn.disconnect()
                if (location.isNullOrBlank()) throw IllegalStateException("Redirect without location")
                currentUrl = URL(URL(currentUrl), location).toString()
            } else {
                return conn
            }
        }
        throw IllegalStateException("Too many redirects")
    }

    private fun fetchExpectedSha256(shaUrl: String): String? = runCatching {
        val conn = openFollowingRedirects(shaUrl)
        try {
            if (conn.responseCode !in 200..299) return@runCatching null
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            text.trim().split(Regex("\\s+")).firstOrNull()?.takeIf { it.length == 64 }
        } finally {
            conn.disconnect()
        }
    }.getOrNull()

    private fun launchInstaller(activity: Activity, apkFile: File) {
        runCatching {
            val apkUri = ApkFileProvider.uriFor(activity, apkFile)
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(apkUri, "application/vnd.android.package-archive")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            activity.startActivity(intent)
        }.onFailure { err ->
            Toast.makeText(activity, "Could not open installer: ${err.message}", Toast.LENGTH_LONG).show()
        }
    }

    private fun findAssetUrl(release: JSONObject, suffix: String): String? {
        val assets = release.optJSONArray("assets") ?: return null
        for (i in 0 until assets.length()) {
            val asset = assets.optJSONObject(i) ?: continue
            val name = asset.optString("name", "")
            val url = asset.optString("browser_download_url", "")
            if (name.endsWith(suffix, ignoreCase = true) && url.isNotBlank()) {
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
