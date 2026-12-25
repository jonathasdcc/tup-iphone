package com.noop.cloud

import android.accounts.Account
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Tasks
import java.util.concurrent.ExecutionException
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** The person's permission to keep the copy in their own Google Drive. Google holds the account; Tup never sees a password. */
object DriveAuth {
    /** Only files Tup itself creates. */
    /** Google only lets anyone sign in after the app is published there. Until then the sign-in is not offered. */
    const val OPEN = false
    const val SCOPE = "https://www.googleapis.com/auth/drive.file"

    /** Either the key to use now, or Google's own screen to choose the account and allow. */
    class Answer(val token: String?, val ask: PendingIntent?)

    /** Blocking: call off the main thread. [email] keeps to the account chosen before. */
    fun request(context: Context, email: String?): Answer {
        val request = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(SCOPE)))
            .apply { if (email != null) setAccount(Account(email, "com.google")) }.build()
        val got = waitFor { Identity.getAuthorizationClient(context.applicationContext).authorize(request) }
        return if (got.hasResolution()) Answer(null, got.pendingIntent) else Answer(tokenIn(got), null)
    }

    /** What Google's screen answered. Closed by the person or by Google, it stops with CLOSED: the two look the same from here. */
    fun fromScreen(context: Context, data: Intent?): String {
        if (data == null) throw CopyStop(CopyProblem.CLOSED)
        return try {
            tokenIn(Identity.getAuthorizationClient(context.applicationContext).getAuthorizationResultFromIntent(data))
        } catch (e: ApiException) {
            throw if (e.statusCode == CommonStatusCodes.CANCELED && !notSetUp(e)) CopyStop(CopyProblem.CLOSED) else stop(e)
        }
    }

    /** The key with nobody at the screen; stops with SIGN_IN when Google wants to ask again. */
    fun silently(context: Context, email: String?): String = request(context, email).token ?: throw CopyStop(CopyProblem.SIGN_IN)

    /** Google hands back a remembered key even after it stopped working: forget it, so the next one is new. */
    fun forget(context: Context, token: String) {
        runCatching { waitFor { Identity.getAuthorizationClient(context.applicationContext).clearToken(ClearTokenRequest.builder().setToken(token).build()) } }
    }

    // The person can untick the permission on Google's screen and still press Continue.
    private fun tokenIn(r: AuthorizationResult): String =
        r.accessToken?.takeIf { r.grantedScopes.any { it == SCOPE } } ?: throw CopyStop(CopyProblem.SIGN_IN, "permission not given")

    private fun <T> waitFor(task: () -> com.google.android.gms.tasks.Task<T>): T = try {
        Tasks.await(task(), 30, TimeUnit.SECONDS)
    } catch (e: ExecutionException) {
        throw (e.cause as? ApiException)?.let(::stop) ?: CopyStop(CopyProblem.SERVER, e.message)
    } catch (e: TimeoutException) { throw CopyStop(CopyProblem.OFFLINE, "Google did not answer") }

    // 28444 is Google's "the developer has not registered this app".
    private fun notSetUp(e: ApiException) = e.statusCode == CommonStatusCodes.DEVELOPER_ERROR || "28444" in e.message.orEmpty()

    private fun stop(e: ApiException) = CopyStop(
        when {
            notSetUp(e) || e.statusCode == CommonStatusCodes.API_NOT_CONNECTED -> CopyProblem.NOT_READY
            e.statusCode == CommonStatusCodes.NETWORK_ERROR || e.statusCode == CommonStatusCodes.TIMEOUT -> CopyProblem.OFFLINE
            e.statusCode == CommonStatusCodes.SIGN_IN_REQUIRED || e.statusCode == CommonStatusCodes.INVALID_ACCOUNT -> CopyProblem.SIGN_IN
            else -> CopyProblem.SERVER
        },
        e.message,
    )
}
