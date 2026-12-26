package app.relay.work

import android.accounts.Account
import android.content.Context
import android.content.Intent
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.AuthorizationResult
import com.google.android.gms.auth.api.identity.ClearTokenRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.auth.api.identity.RevokeAccessRequest
import com.google.android.gms.common.ConnectionResult
import com.google.android.gms.common.GoogleApiAvailabilityLight
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.google.android.gms.common.api.Scope
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.suspendCancellableCoroutine
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Google's own page asks the person; this app never sees a password. What it gets is a pass for the files that this app itself puts into the Drive, and for no other. */
fun googleGrant(c: Context): Grant = GoogleGrant(c.applicationContext)

private class GoogleGrant(private val c: Context) : Grant {
    private val folder = listOf(Scope("https://www.googleapis.com/auth/drive.file"))

    override val possible: Boolean get() = runCatching { GoogleApiAvailabilityLight.getInstance().isGooglePlayServicesAvailable(c) == ConnectionResult.SUCCESS }.getOrDefault(false)

    override suspend fun ask(choose: Boolean): Grant.Answer {
        val q = AuthorizationRequest.builder().setRequestedScopes(folder).apply { if (choose) setPrompt(AuthorizationRequest.Prompt.SELECT_ACCOUNT) }.build()
        return answer(Identity.getAuthorizationClient(c).authorize(q).await())
    }

    override fun read(said: Intent?): Grant.Answer = try { answer(Identity.getAuthorizationClient(c).getAuthorizationResultFromIntent(said ?: Intent())) } catch (x: ApiException) {
        if (x.statusCode == CommonStatusCodes.CANCELED) Grant.Answer.No else throw IOException("google ${x.statusCode}", x)
    }

    private fun answer(r: AuthorizationResult): Grant.Answer = when {
        r.hasResolution() -> r.pendingIntent?.let { Grant.Answer.Page(it.intentSender) } ?: Grant.Answer.No
        // A person can take the tick away on Google's page: then there is a pass, but not for the folder.
        r.accessToken != null && folder.all { it.scopeUri in r.grantedScopes } -> Grant.Answer.Pass(r.accessToken!!)
        else -> Grant.Answer.No
    }

    override suspend fun forget(pass: String) { runCatching { Identity.getAuthorizationClient(c).clearToken(ClearTokenRequest.builder().setToken(pass).build()).await() } }

    override suspend fun giveBack(mail: String) { Identity.getAuthorizationClient(c).revokeAccess(RevokeAccessRequest.builder().setAccount(Account(mail, "com.google")).setScopes(folder).build()).await() }

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { k ->
        addOnCompleteListener { t -> if (t.isSuccessful) k.resume(t.result) else if (t.isCanceled) k.cancel() else k.resumeWithException(IOException("google", t.exception)) }
    }
}
