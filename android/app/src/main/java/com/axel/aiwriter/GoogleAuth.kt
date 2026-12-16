package com.axel.aiwriter

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import org.json.JSONObject
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.URL
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

class DriveAuthException(message: String = "Your Google Drive session expired. Please sign in again.") :
    IllegalStateException(message)

object GoogleAuth {
    private const val GOOGLE_AUTH_URL = "https://accounts.google.com/o/oauth2/v2/auth"
    private const val GOOGLE_TOKEN_URL = "https://oauth2.googleapis.com/token"
    private const val GOOGLE_USERINFO_URL = "https://www.googleapis.com/oauth2/v3/userinfo"

    private const val SLOT_TOKENS = "google_tokens_v1"
    private const val SLOT_CUSTOM_OAUTH = "google_custom_oauth_v1"
    private const val PREFS_BRIDGE = "axel_google_auth_bridge"
    private const val PREFS_OAUTH_META = "axel_google_oauth_meta"
    private const val KEY_BRIDGE_STATE = "bridge_state"
    private const val KEY_BRIDGE_EXPIRES = "bridge_expires_at"
    private const val KEY_PENDING_PKCE = "pending_pkce_exchange_v1"
    private const val KEY_LAST_BUILD_CLIENT_ID = "last_build_client_id"

    private val activeLoopbackServer = AtomicReference<LoopbackCallbackServer?>(null)
    private val pendingExchange = AtomicReference<PendingPkceExchange?>(null)
    private val activeCallback = AtomicReference<((SignInResult) -> Unit)?>(null)
    private val exchangeRunning = AtomicBoolean(false)
    private val secureRandom = SecureRandom()

    private fun postToMain(block: () -> Unit) {
        Handler(Looper.getMainLooper()).post(block)
    }

    private fun sanitizeCred(raw: String): String = raw.replace(Regex("[\\s\"']+"), "")

    private fun syncBundledOAuthRotation(context: Context) {
        val buildId = sanitizeCred(BuildConfig.GOOGLE_DESKTOP_CLIENT_ID)
        if (buildId.isBlank()) return
        val appContext = context.applicationContext
        val metaPrefs = appContext.getSharedPreferences(PREFS_OAUTH_META, Context.MODE_PRIVATE)
        val prev = sanitizeCred(metaPrefs.getString(KEY_LAST_BUILD_CLIENT_ID, "").orEmpty())
        if (prev != buildId) {
            metaPrefs.edit().putString(KEY_LAST_BUILD_CLIENT_ID, buildId).apply()
            SecureKeyStore.clearSecret(appContext, SLOT_CUSTOM_OAUTH)
            val tokens = readTokens(appContext)
            if (tokens != null && tokens.clientId != buildId && tokens.clientId != "web-studio-bridge") {
                SecureKeyStore.clearSecret(appContext, SLOT_TOKENS)
            }
        }
    }

    data class OAuthConfig(
        val clientId: String,
        val clientSecret: String,
        val source: String // "custom", "build", "none"
    ) {
        val isConfigured: Boolean get() = clientId.isNotBlank()
    }

    data class StoredTokens(
        val accessToken: String,
        val refreshToken: String,
        val expiresAtMs: Long,
        val email: String,
        val clientId: String,
        val clientSecret: String
    ) {
        fun toJson(): String = JSONObject()
            .put("accessToken", accessToken)
            .put("refreshToken", refreshToken)
            .put("expiresAtMs", expiresAtMs)
            .put("email", email)
            .put("clientId", clientId)
            .put("clientSecret", clientSecret)
            .toString()

        companion object {
            fun fromJson(raw: String): StoredTokens? = runCatching {
                val obj = JSONObject(raw)
                val access = obj.optString("accessToken", "").trim()
                if (access.isBlank()) return@runCatching null
                StoredTokens(
                    accessToken = access,
                    refreshToken = obj.optString("refreshToken", "").trim(),
                    expiresAtMs = obj.optLong("expiresAtMs", 0L),
                    email = obj.optString("email", "Connected Google account").trim(),
                    clientId = sanitizeCred(obj.optString("clientId", "")),
                    clientSecret = sanitizeCred(obj.optString("clientSecret", ""))
                )
            }.getOrNull()
        }
    }

    data class AuthStatus(
        val connected: Boolean,
        val email: String?,
        val viaWebBridge: Boolean,
        val oauthConfigured: Boolean,
        val oauthPreview: String?,
        val oauthSource: String
    )

    data class SignInResult(
        val ok: Boolean,
        val email: String? = null,
        val error: String? = null
    )

    fun effectiveOAuthConfig(context: Context): OAuthConfig {
        syncBundledOAuthRotation(context)
        val customRaw = SecureKeyStore.readSecret(context, SLOT_CUSTOM_OAUTH)
        if (customRaw.isNotBlank()) {
            val custom = runCatching {
                val obj = JSONObject(customRaw)
                OAuthConfig(
                    clientId = sanitizeCred(obj.optString("clientId", "")),
                    clientSecret = sanitizeCred(obj.optString("clientSecret", "")),
                    source = "custom"
                )
            }.getOrNull()
            if (custom != null && custom.clientId.isNotBlank()) return custom
        }

        val buildId = sanitizeCred(BuildConfig.GOOGLE_DESKTOP_CLIENT_ID)
        val buildSecret = sanitizeCred(BuildConfig.GOOGLE_DESKTOP_CLIENT_SECRET)
        if (buildId.isNotBlank()) {
            return OAuthConfig(buildId, buildSecret, "build")
        }
        return OAuthConfig("", "", "none")
    }

    fun saveCustomOAuthConfig(context: Context, clientId: String, clientSecret: String) {
        val cleanId = sanitizeCred(clientId)
        require(cleanId.contains(".apps.googleusercontent.com")) {
            "Enter a valid Google OAuth Client ID (ending in .apps.googleusercontent.com)."
        }
        val payload = JSONObject()
            .put("clientId", cleanId)
            .put("clientSecret", sanitizeCred(clientSecret))
            .toString()
        check(SecureKeyStore.writeSecret(context, SLOT_CUSTOM_OAUTH, payload)) {
            "Android Keystore encryption failed."
        }
    }

    fun clearCustomOAuthConfig(context: Context) {
        SecureKeyStore.clearSecret(context, SLOT_CUSTOM_OAUTH)
    }

    fun status(context: Context): AuthStatus {
        val tokens = readTokens(context)
        val cfg = effectiveOAuthConfig(context)
        val preview = if (cfg.clientId.length > 10) {
            "${cfg.clientId.take(6)}••••${cfg.clientId.takeLast(8)}"
        } else {
            cfg.clientId.ifBlank { null }
        }
        return AuthStatus(
            connected = tokens != null,
            email = tokens?.email,
            viaWebBridge = tokens?.clientId == "web-studio-bridge",
            oauthConfigured = cfg.isConfigured,
            oauthPreview = preview,
            oauthSource = cfg.source
        )
    }

    fun signOut(context: Context) {
        SecureKeyStore.clearSecret(context, SLOT_TOKENS)
        context.getSharedPreferences(PREFS_BRIDGE, Context.MODE_PRIVATE).edit().clear().apply()
        closeActiveLoopback()
    }

    fun readTokens(context: Context): StoredTokens? {
        val raw = SecureKeyStore.readSecret(context, SLOT_TOKENS)
        if (raw.isBlank()) return null
        return StoredTokens.fromJson(raw)
    }

    fun getValidAccessToken(context: Context): String {
        val stored = readTokens(context)
            ?: throw DriveAuthException("Sign in with Google first to sync with Google Drive.")

        val now = System.currentTimeMillis()
        if (stored.accessToken.isNotBlank() && stored.expiresAtMs > now + 120_000L) {
            return stored.accessToken
        }

        if (stored.refreshToken.isBlank() || stored.clientId == "web-studio-bridge") {
            signOut(context)
            throw DriveAuthException("Your Web Studio Google session expired. Sign in again to keep syncing.")
        }

        val cfg = effectiveOAuthConfig(context)
        val secret = stored.clientSecret.ifBlank {
            if (stored.clientId == cfg.clientId) cfg.clientSecret else ""
        }
        val form = mutableMapOf(
            "client_id" to stored.clientId,
            "refresh_token" to stored.refreshToken,
            "grant_type" to "refresh_token"
        )
        if (secret.isNotBlank()) form["client_secret"] = secret

        val tokenResp = postForm(GOOGLE_TOKEN_URL, form)
        val newAccess = tokenResp.optString("access_token", "").trim()
        if (newAccess.isBlank()) {
            val detail = tokenResp.optString("error_description", tokenResp.optString("error", ""))
            signOut(context)
            throw DriveAuthException(
                detail.ifBlank { "Google session expired. Please sign in again." }
            )
        }
        val expiresIn = tokenResp.optLong("expires_in", 3500L)
        val updated = stored.copy(
            accessToken = newAccess,
            expiresAtMs = System.currentTimeMillis() + expiresIn * 1000L
        )
        SecureKeyStore.writeSecret(context, SLOT_TOKENS, updated.toJson())
        return newAccess
    }

    internal data class LoopbackCapture(
        val code: String? = null,
        val error: String? = null,
        val stateError: Boolean = false
    )

    internal class LoopbackCallbackServer(
        private val expectedState: String,
        private val onCaptured: (LoopbackCapture) -> Unit
    ) {
        private val server = ServerSocket(0, 16, InetAddress.getByName("127.0.0.1")).apply {
            soTimeout = 180_000
        }
        val port: Int = server.localPort
        private val handled = AtomicBoolean(false)
        private val closed = AtomicBoolean(false)

        init {
            Thread {
                try {
                    while (!closed.get() && !handled.get() && !server.isClosed) {
                        val socket = try {
                            server.accept()
                        } catch (_: SocketTimeoutException) {
                            if (!closed.get() && handled.compareAndSet(false, true)) {
                                onCaptured(LoopbackCapture(error = "Google sign-in timed out."))
                            }
                            break
                        } catch (_: Exception) {
                            break
                        }
                        Thread {
                            handleConnection(socket)
                        }.apply {
                            isDaemon = true
                            name = "axel-oauth-conn"
                            start()
                        }
                    }
                } finally {
                    close()
                }
            }.apply {
                isDaemon = true
                name = "axel-oauth-accept"
                start()
            }
        }

        private fun handleConnection(sock: Socket) {
            runCatching {
                sock.use { s ->
                    s.soTimeout = 5_000
                    val reader = BufferedReader(InputStreamReader(s.getInputStream(), Charsets.UTF_8))
                    val requestLine = try {
                        reader.readLine()
                    } catch (_: SocketTimeoutException) {
                        return
                    }
                    if (requestLine.isNullOrBlank()) return
                    while (true) {
                        val headerLine = try {
                            reader.readLine()
                        } catch (_: SocketTimeoutException) {
                            break
                        } ?: break
                        if (headerLine.isEmpty()) break
                    }

                    val pathAndQuery = requestLine.split(" ").getOrNull(1).orEmpty()
                    if (!pathAndQuery.startsWith("/oauth/callback")) {
                        writeHttpHtml(s, 404, renderHtml("Not found", "Return to Axel AI Writer.", false))
                        return
                    }

                    val query = pathAndQuery.substringAfter("?", "")
                    val params = parseFormEncoded(query)
                    val returnedState = params["state"].orEmpty()
                    val oauthError = params["error"].orEmpty()
                    val code = params["code"].orEmpty()

                    if (oauthError.isNotBlank()) {
                        if (handled.compareAndSet(false, true)) {
                            writeHttpHtml(
                                s,
                                200,
                                renderHtml(
                                    "Sign-in cancelled",
                                    "Returning to Axel AI Writer…",
                                    ok = false,
                                    redirectApp = true
                                )
                            )
                            onCaptured(LoopbackCapture(error = "Google sign-in cancelled ($oauthError)."))
                            scheduleClose()
                        } else {
                            writeHttpHtml(s, 200, renderHtml("Returning to Axel AI Writer…", "Already handled.", false, redirectApp = true))
                        }
                        return
                    }

                    if (code.isBlank() || returnedState != expectedState) {
                        if (handled.compareAndSet(false, true)) {
                            writeHttpHtml(
                                s,
                                400,
                                renderHtml(
                                    "Security check failed",
                                    "OAuth state mismatch. Return to Axel AI Writer and try again.",
                                    ok = false,
                                    redirectApp = true
                                )
                            )
                            onCaptured(LoopbackCapture(stateError = true, error = "OAuth state validation failed."))
                            scheduleClose()
                        } else {
                            writeHttpHtml(s, 400, renderHtml("Security check failed", "Already handled.", false, redirectApp = true))
                        }
                        return
                    }

                    if (handled.compareAndSet(false, true)) {
                        writeHttpHtml(
                            s,
                            200,
                            renderHtml(
                                "Returning to Axel AI Writer…",
                                "Google sign-in received. Finishing connection inside Axel AI Writer…",
                                ok = true,
                                redirectApp = true
                            )
                        )
                        onCaptured(LoopbackCapture(code = code))
                        scheduleClose()
                    } else {
                        writeHttpHtml(
                            s,
                            200,
                            renderHtml(
                                "Returning to Axel AI Writer…",
                                "Google sign-in received.",
                                ok = true,
                                redirectApp = true
                            )
                        )
                    }
                }
            }
        }

        private fun scheduleClose() {
            Thread {
                runCatching { Thread.sleep(400) }
                close()
            }.apply {
                isDaemon = true
                name = "axel-oauth-close"
                start()
            }
        }

        fun close() {
            if (closed.compareAndSet(false, true)) {
                runCatching { server.close() }
            }
        }
    }

    private data class PendingPkceExchange(
        val code: String,
        val verifier: String,
        val redirectUri: String,
        val clientId: String,
        val clientSecret: String,
        val createdAtMs: Long
    ) {
        fun toJson(): String = JSONObject()
            .put("code", code)
            .put("verifier", verifier)
            .put("redirectUri", redirectUri)
            .put("clientId", clientId)
            .put("clientSecret", clientSecret)
            .put("createdAtMs", createdAtMs)
            .toString()

        companion object {
            fun fromJson(raw: String): PendingPkceExchange? = runCatching {
                val obj = JSONObject(raw)
                val code = obj.optString("code", "").trim()
                val verifier = obj.optString("verifier", "").trim()
                val redirectUri = obj.optString("redirectUri", "").trim()
                val clientId = sanitizeCred(obj.optString("clientId", ""))
                val clientSecret = sanitizeCred(obj.optString("clientSecret", ""))
                val createdAtMs = obj.optLong("createdAtMs", 0L)
                if (code.isBlank() || verifier.isBlank() || redirectUri.isBlank() || clientId.isBlank()) {
                    return@runCatching null
                }
                PendingPkceExchange(code, verifier, redirectUri, clientId, clientSecret, createdAtMs)
            }.getOrNull()
        }
    }

    private fun savePendingExchange(context: Context, pending: PendingPkceExchange) {
        pendingExchange.set(pending)
        context.applicationContext
            .getSharedPreferences(PREFS_BRIDGE, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_PENDING_PKCE, pending.toJson())
            .apply()
    }

    private fun readPendingExchange(context: Context): PendingPkceExchange? {
        val now = System.currentTimeMillis()
        val inMem = pendingExchange.get()
        if (inMem != null && now - inMem.createdAtMs <= 5 * 60_000L) {
            return inMem
        }
        val prefs = context.applicationContext.getSharedPreferences(PREFS_BRIDGE, Context.MODE_PRIVATE)
        val raw = prefs.getString(KEY_PENDING_PKCE, "").orEmpty()
        if (raw.isBlank()) {
            pendingExchange.set(null)
            return null
        }
        val parsed = PendingPkceExchange.fromJson(raw)
        if (parsed == null || now - parsed.createdAtMs > 5 * 60_000L) {
            clearPendingExchange(context)
            return null
        }
        pendingExchange.set(parsed)
        return parsed
    }

    private fun clearPendingExchange(context: Context) {
        pendingExchange.set(null)
        context.applicationContext
            .getSharedPreferences(PREFS_BRIDGE, Context.MODE_PRIVATE)
            .edit()
            .remove(KEY_PENDING_PKCE)
            .apply()
    }

    fun isSignInInProgress(): Boolean =
        activeLoopbackServer.get() != null || exchangeRunning.get()

    fun hasPendingPkceExchange(context: Context): Boolean =
        readPendingExchange(context) != null

    fun cancelPendingPkceSignIn(context: Context) {
        closeActiveLoopback()
        clearPendingExchange(context)
        activeCallback.set(null)
    }

    fun completePendingPkceExchange(
        context: Context,
        onComplete: ((SignInResult) -> Unit)? = null
    ) {
        val appContext = context.applicationContext
        if (onComplete != null) {
            activeCallback.set(onComplete)
        }
        if (!exchangeRunning.compareAndSet(false, true)) {
            return
        }

        Thread {
            try {
                val pending = readPendingExchange(appContext)
                if (pending == null) {
                    exchangeRunning.set(false)
                    return@Thread
                }

                val form = mutableMapOf(
                    "client_id" to pending.clientId,
                    "code" to pending.code,
                    "code_verifier" to pending.verifier,
                    "grant_type" to "authorization_code",
                    "redirect_uri" to pending.redirectUri
                )
                if (pending.clientSecret.isNotBlank()) {
                    form["client_secret"] = pending.clientSecret
                }

                val tokenJson = try {
                    postForm(GOOGLE_TOKEN_URL, form)
                } catch (err: Exception) {
                    val ageMs = System.currentTimeMillis() - pending.createdAtMs
                    if (ageMs < 60_000L && onComplete == null) {
                        // Likely transient background network restriction while Chrome closes; allow foreground retry
                        return@Thread
                    }
                    clearPendingExchange(appContext)
                    val cb = activeCallback.getAndSet(null)
                    val msg = err.message ?: "Google token exchange failed."
                    postToMain { cb?.invoke(SignInResult(ok = false, error = msg)) }
                    return@Thread
                }

                val access = tokenJson.optString("access_token", "").trim()
                if (access.isBlank()) {
                    clearPendingExchange(appContext)
                    val detail = tokenJson.optString(
                        "error_description",
                        tokenJson.optString("error", "Token exchange failed.")
                    )
                    val cb = activeCallback.getAndSet(null)
                    postToMain { cb?.invoke(SignInResult(ok = false, error = detail)) }
                    return@Thread
                }

                val refresh = tokenJson.optString("refresh_token", "").trim()
                val expiresIn = tokenJson.optLong("expires_in", 3500L)
                val email = fetchUserEmail(access)
                val stored = StoredTokens(
                    accessToken = access,
                    refreshToken = refresh,
                    expiresAtMs = System.currentTimeMillis() + expiresIn * 1000L,
                    email = email,
                    clientId = pending.clientId,
                    clientSecret = pending.clientSecret
                )
                SecureKeyStore.writeSecret(appContext, SLOT_TOKENS, stored.toJson())
                clearPendingExchange(appContext)
                val cb = activeCallback.getAndSet(null)
                postToMain { cb?.invoke(SignInResult(ok = true, email = email)) }
            } finally {
                exchangeRunning.set(false)
            }
        }.apply {
            isDaemon = true
            name = "axel-oauth-exchange"
            start()
        }
    }

    fun startPkceLoopbackSignIn(
        activity: Activity,
        includeGmail: Boolean = true,
        onComplete: (SignInResult) -> Unit
    ) {
        val appContext = activity.applicationContext
        val cfg = effectiveOAuthConfig(appContext)
        if (!cfg.isConfigured) {
            activity.runOnUiThread {
                onComplete(
                    SignInResult(
                        ok = false,
                        error = "No Google Desktop OAuth Client ID is configured. Use Quick Connect via Web Studio or add a Client ID below."
                    )
                )
            }
            return
        }

        cancelPendingPkceSignIn(appContext)
        activeCallback.set(onComplete)

        val verifierBytes = ByteArray(32).also { secureRandom.nextBytes(it) }
        val verifier = Base64.getUrlEncoder().withoutPadding().encodeToString(verifierBytes)
        val challengeHash = MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray(Charsets.US_ASCII))
        val challenge = Base64.getUrlEncoder().withoutPadding().encodeToString(challengeHash)
        val stateBytes = ByteArray(24).also { secureRandom.nextBytes(it) }
        val expectedState = Base64.getUrlEncoder().withoutPadding().encodeToString(stateBytes)

        val scopes = mutableListOf(
            "openid",
            "email",
            "https://www.googleapis.com/auth/drive.file"
        )
        if (includeGmail) {
            scopes.add("https://www.googleapis.com/auth/gmail.readonly")
        }

        var redirectUri = ""
        val loopbackServer = try {
            LoopbackCallbackServer(expectedState) { capture ->
                activeLoopbackServer.set(null)
                if (capture.code != null) {
                    savePendingExchange(
                        appContext,
                        PendingPkceExchange(
                            code = capture.code,
                            verifier = verifier,
                            redirectUri = redirectUri,
                            clientId = cfg.clientId,
                            clientSecret = cfg.clientSecret,
                            createdAtMs = System.currentTimeMillis()
                        )
                    )
                    completePendingPkceExchange(appContext, null)
                } else {
                    clearPendingExchange(appContext)
                    val cb = activeCallback.getAndSet(null)
                    val errMsg = capture.error ?: "Google sign-in failed."
                    postToMain { cb?.invoke(SignInResult(ok = false, error = errMsg)) }
                }
            }
        } catch (err: Exception) {
            val cb = activeCallback.getAndSet(null)
            postToMain {
                cb?.invoke(SignInResult(ok = false, error = err.message ?: "Could not start local OAuth listener."))
            }
            return
        }

        activeLoopbackServer.set(loopbackServer)
        redirectUri = "http://127.0.0.1:${loopbackServer.port}/oauth/callback"

        val authUri = Uri.parse(GOOGLE_AUTH_URL).buildUpon()
            .appendQueryParameter("client_id", cfg.clientId)
            .appendQueryParameter("redirect_uri", redirectUri)
            .appendQueryParameter("response_type", "code")
            .appendQueryParameter("scope", scopes.joinToString(" "))
            .appendQueryParameter("code_challenge", challenge)
            .appendQueryParameter("code_challenge_method", "S256")
            .appendQueryParameter("state", expectedState)
            .appendQueryParameter("access_type", "offline")
            .appendQueryParameter("prompt", "consent")
            .build()

        activity.runOnUiThread {
            val customTabIntent = Intent(Intent.ACTION_VIEW, authUri).apply {
                val extras = Bundle().apply {
                    putBinder("android.support.customtabs.extra.SESSION", null)
                }
                putExtras(extras)
                putExtra("android.support.customtabs.extra.TOOLBAR_COLOR", 0xFF0F1726.toInt())
                putExtra("android.support.customtabs.extra.SHARE_STATE", 2)
            }
            val started = runCatching { activity.startActivity(customTabIntent) }.isSuccess ||
                runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, authUri)) }.isSuccess
            if (!started) {
                cancelPendingPkceSignIn(appContext)
                onComplete(SignInResult(ok = false, error = "No browser app found to open Google sign-in."))
            }
        }
    }

    fun startWebStudioBridgeSignIn(activity: Activity) {
        val stateBytes = ByteArray(24).also { secureRandom.nextBytes(it) }
        val state = Base64.getUrlEncoder().withoutPadding().encodeToString(stateBytes)
        val expiresAt = System.currentTimeMillis() + 5 * 60_000L
        activity.applicationContext
            .getSharedPreferences(PREFS_BRIDGE, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_BRIDGE_STATE, state)
            .putLong(KEY_BRIDGE_EXPIRES, expiresAt)
            .apply()

        val bridgeUrl = Uri.parse(Prefs.studioBridgeUrl(activity)).buildUpon()
            .appendQueryParameter("androidBridge", "1")
            .appendQueryParameter("bridgeState", state)
            .build()
        activity.safeOpenUrl(bridgeUrl.toString())
    }

    fun tryCompleteFromBridgeUri(context: Context, uri: Uri): SignInResult? {
        if (uri.scheme != "axel-writer" || uri.host != "auth-bridge") return null
        val appContext = context.applicationContext
        val prefs = appContext.getSharedPreferences(PREFS_BRIDGE, Context.MODE_PRIVATE)
        val expectedState = prefs.getString(KEY_BRIDGE_STATE, "").orEmpty()
        val expiresAt = prefs.getLong(KEY_BRIDGE_EXPIRES, 0L)
        prefs.edit().clear().apply()

        val rawParams = uri.encodedFragment?.takeIf { it.isNotBlank() } ?: uri.encodedQuery.orEmpty()
        val params = parseFormEncoded(rawParams)
        val returnedState = params["state"].orEmpty()
        val accessToken = params["accessToken"].orEmpty().trim()
        val email = params["email"].orEmpty().trim().ifBlank { "Connected Google account" }

        if (expectedState.isBlank() || returnedState != expectedState) {
            return SignInResult(ok = false, error = "Bridge sign-in state expired or mismatched. Try again.")
        }
        if (System.currentTimeMillis() > expiresAt) {
            return SignInResult(ok = false, error = "Web Studio sign-in request expired. Try again.")
        }
        if (accessToken.length < 20) {
            return SignInResult(ok = false, error = "Web Studio did not return an access token.")
        }

        val stored = StoredTokens(
            accessToken = accessToken,
            refreshToken = "",
            expiresAtMs = System.currentTimeMillis() + 3300_000L,
            email = email,
            clientId = "web-studio-bridge",
            clientSecret = ""
        )
        SecureKeyStore.writeSecret(appContext, SLOT_TOKENS, stored.toJson())
        return SignInResult(ok = true, email = email)
    }

    private fun closeActiveLoopback() {
        val prev = activeLoopbackServer.getAndSet(null) ?: return
        runCatching { prev.close() }
    }

    private fun fetchUserEmail(accessToken: String): String = runCatching {
        val conn = (URL(GOOGLE_USERINFO_URL).openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 10_000
            readTimeout = 10_000
            setRequestProperty("Authorization", "Bearer $accessToken")
        }
        try {
            if (conn.responseCode in 200..299) {
                val raw = conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
                JSONObject(raw).optString("email", "").trim().ifBlank { "Connected Google account" }
            } else {
                "Connected Google account"
            }
        } finally {
            conn.disconnect()
        }
    }.getOrDefault("Connected Google account")

    private fun postForm(endpoint: String, params: Map<String, String>): JSONObject {
        val encodedBody = params.entries.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
        val conn = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"
            connectTimeout = 15_000
            readTimeout = 15_000
            doOutput = true
            setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
        }
        return try {
            conn.outputStream.use { it.write(encodedBody.toByteArray(Charsets.UTF_8)) }
            val stream = if (conn.responseCode in 200..299) conn.inputStream else (conn.errorStream ?: conn.inputStream)
            val raw = stream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            runCatching { JSONObject(raw) }.getOrDefault(JSONObject())
        } finally {
            conn.disconnect()
        }
    }

    internal fun parseFormEncoded(raw: String): Map<String, String> {
        if (raw.isBlank()) return emptyMap()
        val out = linkedMapOf<String, String>()
        for (pair in raw.split("&")) {
            val eq = pair.indexOf('=')
            val key = if (eq >= 0) pair.substring(0, eq) else pair
            val valRaw = if (eq >= 0) pair.substring(eq + 1) else ""
            val decodedKey = runCatching { URLDecoder.decode(key, "UTF-8") }.getOrDefault(key)
            val decodedVal = runCatching { URLDecoder.decode(valRaw, "UTF-8") }.getOrDefault(valRaw)
            if (decodedKey.isNotBlank()) out[decodedKey] = decodedVal
        }
        return out
    }

    private fun writeHttpHtml(socket: Socket, code: Int, html: String) {
        val bodyBytes = html.toByteArray(Charsets.UTF_8)
        val statusText = when (code) {
            200 -> "OK"
            400 -> "Bad Request"
            404 -> "Not Found"
            else -> "Error"
        }
        val headers = buildString {
            append("HTTP/1.1 $code $statusText\r\n")
            append("Content-Type: text/html; charset=utf-8\r\n")
            append("Content-Length: ${bodyBytes.size}\r\n")
            append("Connection: close\r\n\r\n")
        }.toByteArray(Charsets.US_ASCII)
        socket.getOutputStream().apply {
            write(headers)
            write(bodyBytes)
            flush()
        }
    }

    private fun renderHtml(title: String, detail: String, ok: Boolean, redirectApp: Boolean = false): String {
        val accent = if (ok) "#3DDC97" else "#FF6B7A"
        fun esc(v: String) = v.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        val meta = if (redirectApp) {
            "<meta http-equiv=\"refresh\" content=\"0;url=axel-writer://oauth-callback\" />"
        } else ""
        val script = if (redirectApp) {
            "<script>setTimeout(function(){window.location.href=\"axel-writer://oauth-callback\";},80);</script>"
        } else ""
        val cta = if (redirectApp) {
            "<p style=\"margin-top:18px\"><a href=\"intent://oauth-callback#Intent;scheme=axel-writer;package=com.axel.aiwriter;end\" style=\"display:inline-block;padding:12px 22px;border-radius:99px;background:#5CDCE2;color:#08131A;font-weight:700;text-decoration:none\">Open Axel AI Writer</a></p>" +
                "<p style=\"margin-top:12px;font-size:12px\"><a href=\"axel-writer://oauth-callback\" style=\"color:#A5B8D0;text-decoration:underline\">Tap here if the app did not open automatically</a></p>"
        } else ""
        return """<!doctype html>
<html lang="en"><head><meta charset="utf-8" /><meta name="viewport" content="width=device-width,initial-scale=1"/>$meta
<title>Axel AI Writer — Google Sign-In</title>
<style>body{margin:0;font-family:system-ui,sans-serif;background:#070B12;color:#F5F8FC;display:flex;align-items:center;justify-content:center;min-height:100vh;padding:16px}.card{max-width:420px;padding:28px;border-radius:16px;background:#0F1726;border:1px solid #22334D;text-align:center}h1{margin:0 0 8px;font-size:20px;color:$accent}p{margin:0;font-size:14px;color:#A5B8D0;line-height:1.5}</style>
</head><body><div class="card"><h1>${esc(title)}</h1><p>${esc(detail)}</p>$cta</div>$script</body></html>"""
    }
}
