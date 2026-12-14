package com.sinjunyoung.omega.backup

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.util.Base64
import com.sinjunyoung.omega.BuildConfig
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.security.SecureRandom

class BackupAuthException(message: String) : IOException(message)

object GoogleAuth {
    const val REDIRECT_URI = "com.sinjunyoung.omega:/oauth2redirect"
    private const val SCOPE = "https://www.googleapis.com/auth/drive.file"
    private const val TOKEN_URL = "https://oauth2.googleapis.com/token"
    private const val AUTH_URL = "https://accounts.google.com/o/oauth2/v2/auth"
    private const val PREFS = "omega_google"
    private const val KEY_REFRESH = "refresh_token"
    private const val SIGN_IN_TIMEOUT_MS = 5 * 60 * 1000L
    private const val EXPIRY_MARGIN_MS = 60_000L

    private var accessToken: String? = null
    private var expiresAt = 0L
    private var verifier: String? = null
    private var pending: CompletableDeferred<Uri?>? = null

    val configured: Boolean get() = BuildConfig.GOOGLE_CLIENT_ID.isNotEmpty()

    fun signedIn(context: Context): Boolean = refreshToken(context) != null

    fun signOut(context: Context) {
        accessToken = null
        expiresAt = 0L
        prefs(context).edit().remove(KEY_REFRESH).apply()
    }

    suspend fun token(context: Context): String {
        if (!configured) {
            throw BackupAuthException("not configured")
        }
        val cached = accessToken
        if (cached != null && System.currentTimeMillis() < expiresAt - EXPIRY_MARGIN_MS) {
            return cached
        }
        refreshToken(context)?.let { refresh ->
            val refreshed = withContext(Dispatchers.IO) {
                runCatching { request(mapOf("refresh_token" to refresh, "grant_type" to "refresh_token")) }.getOrNull()
            }
            if (refreshed != null) {
                return store(context, refreshed)
            }
        }
        return signIn(context)
    }

    fun onRedirect(uri: Uri) {
        pending?.complete(uri)
    }

    private suspend fun signIn(context: Context): String {
        val codeVerifier = randomVerifier()
        verifier = codeVerifier
        val deferred = CompletableDeferred<Uri?>()
        pending?.complete(null)
        pending = deferred
        val url = buildString {
            append(AUTH_URL)
            append("?client_id=").append(encode(BuildConfig.GOOGLE_CLIENT_ID))
            append("&redirect_uri=").append(encode(REDIRECT_URI))
            append("&response_type=code")
            append("&scope=").append(encode(SCOPE))
            append("&code_challenge=").append(challenge(codeVerifier))
            append("&code_challenge_method=S256")
            append("&access_type=offline")
            append("&prompt=consent")
        }
        context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        val redirect = withTimeoutOrNull(SIGN_IN_TIMEOUT_MS) { deferred.await() }
        if (pending === deferred) {
            pending = null
        }
        val code = redirect?.getQueryParameter("code") ?: throw BackupAuthException(redirect?.getQueryParameter("error") ?: "cancelled")
        val response = withContext(Dispatchers.IO) {
            request(
                mapOf(
                    "code" to code,
                    "code_verifier" to codeVerifier,
                    "redirect_uri" to REDIRECT_URI,
                    "grant_type" to "authorization_code",
                ),
            )
        }
        return store(context, response)
    }

    private fun store(context: Context, response: JSONObject): String {
        val token = response.optString("access_token").takeIf { it.isNotEmpty() } ?: throw BackupAuthException("no access token")
        accessToken = token
        expiresAt = System.currentTimeMillis() + response.optLong("expires_in", 3600L) * 1000L
        response.optString("refresh_token").takeIf { it.isNotEmpty() }?.let {
            prefs(context).edit().putString(KEY_REFRESH, it).apply()
        }
        return token
    }

    private fun request(parameters: Map<String, String>): JSONObject {
        val body = (parameters + ("client_id" to BuildConfig.GOOGLE_CLIENT_ID))
            .entries
            .joinToString("&") { "${encode(it.key)}=${encode(it.value)}" }
            .toByteArray()
        val connection = URL(TOKEN_URL).openConnection() as HttpURLConnection
        try {
            connection.requestMethod = "POST"
            connection.doOutput = true
            connection.connectTimeout = 15_000
            connection.readTimeout = 30_000
            connection.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            connection.outputStream.use { it.write(body) }
            val code = connection.responseCode
            val text = (if (code in 200..299) connection.inputStream else connection.errorStream)?.bufferedReader()?.use { it.readText() }.orEmpty()
            if (code !in 200..299) {
                throw BackupAuthException("token HTTP $code $text")
            }
            return JSONObject(text)
        } finally {
            connection.disconnect()
        }
    }

    private fun refreshToken(context: Context): String? = prefs(context).getString(KEY_REFRESH, null)

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    private fun randomVerifier(): String = base64Url(ByteArray(32).also { SecureRandom().nextBytes(it) })

    private fun challenge(value: String): String = base64Url(MessageDigest.getInstance("SHA-256").digest(value.toByteArray(Charsets.US_ASCII)))

    private fun base64Url(bytes: ByteArray): String = Base64.encodeToString(bytes, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP)

    private fun encode(value: String): String = URLEncoder.encode(value, "UTF-8")
}
