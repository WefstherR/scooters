package cl.recibos.app.data.sync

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
import com.google.android.gms.tasks.Task
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/** Entrega permisos temporales para usar Google en nombre del usuario. */
interface GoogleTokens {
    suspend fun token(account: String): String

    /** Descarta un permiso que Google rechazó, para pedir uno nuevo. */
    suspend fun invalidate(token: String)
}

/**
 * Inicio de sesión con las cuentas de Google del teléfono. Pide solo `drive.file`: la app ve
 * únicamente los archivos que ella misma creó, no el resto del Drive.
 */
class GoogleAccess(private val context: Context) : GoogleTokens {

    private val client get() = Identity.getAuthorizationClient(context)

    sealed interface SignIn {
        data class Granted(val token: String) : SignIn
        /** Hay que mostrar la pantalla de Google para elegir la cuenta y aceptar. */
        data class NeedsUser(val intent: PendingIntent) : SignIn
    }

    suspend fun signIn(): SignIn {
        val result = explain { client.authorize(request().setPrompt(AuthorizationRequest.Prompt.SELECT_ACCOUNT).build()).await() }
        val intent = result.pendingIntent
        return if (result.hasResolution() && intent != null) SignIn.NeedsUser(intent) else SignIn.Granted(tokenOf(result))
    }

    /** Lee la respuesta de la pantalla de Google. */
    suspend fun finish(data: Intent?): String {
        if (data == null) throw SyncException("No se completó el inicio de sesión con Google.")
        return explain { tokenOf(client.getAuthorizationResultFromIntent(data)) }
    }

    override suspend fun token(account: String): String {
        val request = request().setAccount(Account(account, "com.google")).build()
        val result = explain { client.authorize(request).await() }
        if (result.hasResolution()) throw SyncException("Google pide que vuelvas a entrar con tu cuenta.")
        return tokenOf(result)
    }

    override suspend fun invalidate(token: String) {
        explain { client.clearToken(ClearTokenRequest.builder().setToken(token).build()).await() }
    }

    private fun request() = AuthorizationRequest.builder().setRequestedScopes(listOf(Scope(SCOPE)))

    private fun tokenOf(result: AuthorizationResult): String {
        if (SCOPE !in result.grantedScopes) throw SyncException("Falta aceptar el permiso para guardar la hoja en tu Drive.")
        return result.accessToken ?: throw SyncException("Google no entregó el permiso. Intenta conectar otra vez.")
    }

    private suspend fun <T> explain(block: suspend () -> T): T = try {
        block()
    } catch (e: ApiException) {
        throw when (e.statusCode) {
            CommonStatusCodes.NETWORK_ERROR, CommonStatusCodes.TIMEOUT, CommonStatusCodes.INTERNAL_ERROR ->
                SyncException("Sin conexión con Google. Se reintentará solo.", retryable = true)
            CommonStatusCodes.CANCELED -> SyncException("No se completó el inicio de sesión con Google.")
            CommonStatusCodes.DEVELOPER_ERROR -> SyncException(
                "Google no reconoce la app. Revisa en Google Cloud que el cliente Android tenga el paquete " +
                    "${context.packageName} y la huella SHA-1 correcta.",
            )
            else -> SyncException("Google respondió con el error ${e.statusCode}: ${e.message}")
        }
    }

    private suspend fun <T> Task<T>.await(): T = suspendCancellableCoroutine { continuation ->
        addOnCompleteListener { task ->
            val error = task.exception
            when {
                error != null -> continuation.resumeWithException(error)
                task.isCanceled -> continuation.cancel()
                else -> continuation.resume(task.result)
            }
        }
    }

    private companion object {
        const val SCOPE = "https://www.googleapis.com/auth/drive.file"
    }
}
