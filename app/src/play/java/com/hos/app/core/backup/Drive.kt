package com.hos.app.core.backup

import android.accounts.Account
import android.app.PendingIntent
import android.content.Context
import android.util.Base64
import androidx.credentials.ClearCredentialStateRequest
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.libraries.identity.googleid.GetSignInWithGoogleOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.UUID
import kotlin.coroutines.resume
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * Optional Google Drive backup, ported from dhikr's drivesync. Two steps, as there: Credential Manager signs the
 * person in (who they are), then the Identity Authorization API grants a `drive.file` token (only files this app
 * created, never the rest of their Drive). No token is cached: once consent is given, authorize() hands back a
 * fresh token without any UI, so background backups work too.
 */
object Drive {
    private const val SCOPE = "https://www.googleapis.com/auth/drive.file"
    private const val FILES = "https://www.googleapis.com/drive/v3/files"
    private const val UPLOAD = "https://www.googleapis.com/upload/drive/v3/files"
    const val FILE_NAME = "hos-backup.json"

    /** First use of the Drive scope needs a consent screen; launch [intent] from the activity, then retry. */
    class NeedsConsent(val intent: PendingIntent) : Exception("Google Drive needs your permission")

    /** A failed Drive call; [code] -1 = no connection. */
    class HttpError(val code: Int, message: String) : Exception(message)

    /** Shows the Google account picker; returns the chosen account's email, or null when the person backed out. */
    suspend fun signIn(activity: Context, webClientId: String): String? {
        val option = GetSignInWithGoogleOption.Builder(webClientId).setNonce(UUID.randomUUID().toString()).build()
        val response = try {
            CredentialManager.create(activity).getCredential(activity, GetCredentialRequest.Builder().addCredentialOption(option).build())
        } catch (e: GetCredentialCancellationException) {
            return null
        }
        val cred = response.credential
        require(cred is CustomCredential && cred.type == GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL) { "Unexpected sign-in result" }
        val id = GoogleIdTokenCredential.createFrom(cred.data)
        return emailFromIdToken(id.idToken) ?: id.displayName ?: "Google account"
    }

    suspend fun signOut(context: Context) {
        runCatching { CredentialManager.create(context).clearCredentialState(ClearCredentialStateRequest()) }
    }

    /** A `drive.file` access token for [email]. Throws [NeedsConsent] when the person must approve first. */
    suspend fun token(context: Context, email: String): String {
        val request = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(SCOPE)))
            // Pin to the signed-in account so a phone with several Google accounts can't authorize another one.
            .apply { if ("@" in email) setAccount(Account(email, "com.google")) }.build()
        val result = suspendCancellableCoroutine<Result<AuthorizationResult>> { cont ->
            Identity.getAuthorizationClient(context).authorize(request)
                .addOnSuccessListener { cont.resume(Result.success(it)) }
                .addOnFailureListener { cont.resume(Result.failure(it)) }
                // Plain failure, not a coroutine cancellation, so callers don't get stuck "working".
                .addOnCanceledListener { cont.resume(Result.failure(IOException("Google Drive permission was cancelled"))) }
        }.getOrThrow()
        if (result.hasResolution()) throw NeedsConsent(requireNotNull(result.pendingIntent) { "Google Drive needs your permission" })
        return result.accessToken ?: error("Google gave no Drive access")
    }

    /** Id of this app's backup file on Drive, or null when there is none. */
    suspend fun findFile(token: String): String? {
        val q = URLEncoder.encode("name='$FILE_NAME' and trashed=false", "UTF-8")
        val body = call("GET", "$FILES?q=$q&spaces=drive&orderBy=modifiedTime%20desc&fields=files(id)", token).decodeToString()
        val files = JSONObject(body).optJSONArray("files") ?: return null
        return if (files.length() == 0) null else files.getJSONObject(0).getString("id")
    }

    /** Creates the backup file, or replaces its content when [fileId] is given. Returns the file id. */
    suspend fun upload(token: String, fileId: String?, bytes: ByteArray): String {
        if (fileId != null) {
            call("PATCH", "$UPLOAD/$fileId?uploadType=media", token, bytes, "application/octet-stream")
            return fileId
        }
        val boundary = "hos_${UUID.randomUUID()}"
        val head = "--$boundary\r\nContent-Type: application/json; charset=UTF-8\r\n\r\n" +
            JSONObject().put("name", FILE_NAME).put("mimeType", "application/octet-stream") +
            "\r\n--$boundary\r\nContent-Type: application/octet-stream\r\n\r\n"
        val body = head.toByteArray() + bytes + "\r\n--$boundary--".toByteArray()
        val reply = call("POST", "$UPLOAD?uploadType=multipart&fields=id", token, body, "multipart/related; boundary=$boundary")
        return JSONObject(reply.decodeToString()).getString("id")
    }

    suspend fun download(token: String, fileId: String): ByteArray = call("GET", "$FILES/$fileId?alt=media", token)

    private suspend fun call(method: String, url: String, token: String, body: ByteArray? = null, type: String? = null): ByteArray =
        withContext(Dispatchers.IO) {
            val conn = URL(url).openConnection() as HttpURLConnection
            try {
                conn.requestMethod = method
                conn.connectTimeout = 15_000
                conn.readTimeout = 60_000
                conn.setRequestProperty("Authorization", "Bearer $token")
                type?.let { conn.setRequestProperty("Content-Type", it) }
                if (body != null) { conn.doOutput = true; conn.outputStream.use { it.write(body) } }
                val code = conn.responseCode
                val bytes = (if (code in 200..299) conn.inputStream else conn.errorStream)?.use { it.readBytes() } ?: ByteArray(0)
                if (code !in 200..299) throw HttpError(code, message(code))
                bytes
            } catch (e: IOException) {
                throw HttpError(-1, "No internet connection")
            } finally {
                conn.disconnect()
            }
        }

    internal fun message(code: Int) = when (code) {
        401, 403 -> "Google Drive access expired. Sign in again."
        404 -> "Backup file not found on Google Drive"
        in 500..599 -> "Google Drive had a problem. Try again later."
        else -> "Google Drive error $code"
    }

    /** The email claim of the ID token, for display only (Google verifies the real access separately). */
    private fun emailFromIdToken(idToken: String): String? = runCatching {
        val payload = idToken.split(".")[1]
        JSONObject(String(Base64.decode(payload, Base64.URL_SAFE or Base64.NO_PADDING or Base64.NO_WRAP))).optString("email").ifBlank { null }
    }.getOrNull()
}
