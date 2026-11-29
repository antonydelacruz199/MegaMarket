package com.megamarket.cliente.data.auth

import android.app.Activity
import android.content.Context
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import androidx.credentials.exceptions.GetCredentialCancellationException
import androidx.credentials.exceptions.GetCredentialException
import androidx.credentials.exceptions.NoCredentialException
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
import com.google.android.libraries.identity.googleid.GoogleIdTokenParsingException
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.OAuthProvider
import com.megamarket.cliente.BuildConfig
import kotlinx.coroutines.tasks.await
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Autenticación social (Google / GitHub) vía Firebase Authentication.
 * Nunca concede acceso a MegaMarket por sí sola: el ID Token debe validarse en la API.
 */
class AuthSocialCliente(
    contexto: Context,
    private val firebaseAuth: FirebaseAuth = FirebaseAuth.getInstance(),
    private val credentialManager: CredentialManager = CredentialManager.create(contexto.applicationContext)
) {
    private val githubEnCurso = AtomicBoolean(false)

    suspend fun iniciarConGoogle(activityContext: Context): ResultadoAuthSocial {
        val webClientId = BuildConfig.MEGAMARKET_GOOGLE_WEB_CLIENT_ID.trim()
        if (webClientId.isEmpty()) {
            return ResultadoAuthSocial.Error(
                "Falta configurar MEGAMARKET_GOOGLE_WEB_CLIENT_ID (Client ID Web de Firebase) en local.properties."
            )
        }

        return try {
            val googleIdOption = GetGoogleIdOption.Builder()
                .setFilterByAuthorizedAccounts(false)
                .setServerClientId(webClientId)
                .setAutoSelectEnabled(false)
                .build()
            val request = GetCredentialRequest.Builder()
                .addCredentialOption(googleIdOption)
                .build()
            val result = credentialManager.getCredential(
                context = activityContext,
                request = request
            )
            val credential = result.credential
            if (credential !is CustomCredential ||
                credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
            ) {
                return ResultadoAuthSocial.Error("No se recibió una credencial de Google válida.")
            }
            val googleIdToken = try {
                GoogleIdTokenCredential.createFrom(credential.data).idToken
            } catch (_: GoogleIdTokenParsingException) {
                return ResultadoAuthSocial.Error("No se pudo interpretar la credencial de Google.")
            }
            val firebaseCredential = GoogleAuthProvider.getCredential(googleIdToken, null)
            val authResult = firebaseAuth.signInWithCredential(firebaseCredential).await()
            val user = authResult.user
                ?: return ResultadoAuthSocial.Error("Firebase no devolvió un usuario de Google.")
            val idToken = user.getIdToken(false).await().token
                ?: return ResultadoAuthSocial.Error("No se pudo obtener el token de Firebase.")
            ResultadoAuthSocial.Exito(idToken)
        } catch (_: GetCredentialCancellationException) {
            ResultadoAuthSocial.Cancelado
        } catch (_: NoCredentialException) {
            ResultadoAuthSocial.Error("No hay cuentas de Google disponibles en este dispositivo.")
        } catch (error: GetCredentialException) {
            ResultadoAuthSocial.Error(
                mensajeErrorGoogle(error)
            )
        } catch (error: Exception) {
            ResultadoAuthSocial.Error(
                error.message?.takeIf { it.isNotBlank() }
                    ?: "No se pudo continuar con Google."
            )
        }
    }

    suspend fun iniciarConGitHub(activity: Activity): ResultadoAuthSocial {
        if (!githubEnCurso.compareAndSet(false, true)) {
            return ResultadoAuthSocial.Error("Ya hay un inicio de sesión con GitHub en curso.")
        }
        return try {
            val pendiente = firebaseAuth.pendingAuthResult
            val authResult = if (pendiente != null) {
                pendiente.await()
            } else {
                val provider = OAuthProvider.newBuilder("github.com")
                    .setScopes(listOf("user:email"))
                    .build()
                firebaseAuth.startActivityForSignInWithProvider(activity, provider).await()
            }
            val user = authResult.user
                ?: return ResultadoAuthSocial.Error("Firebase no devolvió un usuario de GitHub.")
            val idToken = user.getIdToken(false).await().token
                ?: return ResultadoAuthSocial.Error("No se pudo obtener el token de Firebase.")
            ResultadoAuthSocial.Exito(idToken)
        } catch (error: Exception) {
            val mensaje = error.message.orEmpty()
            when {
                mensaje.contains("cancel", ignoreCase = true) ||
                    mensaje.contains("A8:", ignoreCase = true) ||
                    mensaje.contains("12501") -> ResultadoAuthSocial.Cancelado
                else -> ResultadoAuthSocial.Error(
                    mensaje.takeIf { it.isNotBlank() && !it.contains("INTERNAL") }
                        ?: "No se pudo continuar con GitHub."
                )
            }
        } finally {
            githubEnCurso.set(false)
        }
    }

    fun cerrarSesionFirebase() {
        try {
            firebaseAuth.signOut()
        } catch (_: Exception) {
            // El cierre local de MegaMarket no debe fallar por Firebase.
        }
    }

    private fun mensajeErrorGoogle(error: GetCredentialException): String {
        val detalle = error.message.orEmpty()
        return when {
            detalle.contains("16:", ignoreCase = true) ||
                detalle.contains("Cannot find a matching credential", ignoreCase = true) ->
                "No hay cuentas de Google disponibles en este dispositivo."
            detalle.contains("Play Services", ignoreCase = true) ->
                "Google Play Services no está disponible o necesita actualizarse."
            else -> "No se pudo continuar con Google."
        }
    }
}

sealed class ResultadoAuthSocial {
    data class Exito(val idToken: String) : ResultadoAuthSocial()
    data object Cancelado : ResultadoAuthSocial()
    data class Error(val mensaje: String) : ResultadoAuthSocial()
}
