package com.hos.app.core.backup

import android.app.PendingIntent
import android.content.Context

/**
 * F-Droid build: Google Drive backup needs Play Services, so it is left out. Same API as the play flavor's Drive;
 * Settings hides the Drive section because DRIVE_WEB_CLIENT_ID is blank, so none of these are reached.
 */
object Drive {
    const val FILE_NAME = "hos-backup.json"

    class NeedsConsent(val intent: PendingIntent) : Exception("Google Drive needs your permission")
    class HttpError(val code: Int, message: String) : Exception(message)

    private fun unavailable(): Nothing = throw UnsupportedOperationException("Google Drive backup isn't in this build")

    suspend fun signIn(activity: Context, webClientId: String): String? = unavailable()
    suspend fun signOut(context: Context) {}
    suspend fun token(context: Context, email: String): String = unavailable()
    suspend fun findFile(token: String): String? = unavailable()
    suspend fun upload(token: String, fileId: String?, bytes: ByteArray): String = unavailable()
    suspend fun download(token: String, fileId: String): ByteArray = unavailable()
}
