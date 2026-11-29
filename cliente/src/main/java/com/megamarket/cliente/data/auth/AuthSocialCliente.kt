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
import com.google.firebase.auth.FirebaseAuthException
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.auth.GoogleAuthProvider
import com.google.firebase.auth.OAuthProvider
import com.google.firebase.auth.UserProfileChangeRequest
import com.megamarket.cliente.BuildConfig
import kotlinx.coroutines.tasks.await
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Autenticación Firebase (Google, GitHub, correo/contraseña).
 * Nunca concede acceso a MegaMarket por sí sola: el ID Token debe validarse en la API
 * y, para correo/contraseña, solo tras verificación del email.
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
            obtenerIdToken(user)
        } catch (_: GetCredentialCancellationException) {
            ResultadoAuthSocial.Cancelado
        } catch (_: NoCredentialException) {
            ResultadoAuthSocial.Error("No hay cuentas de Google disponibles en este dispositivo.")
        } catch (error: GetCredentialException) {
            ResultadoAuthSocial.Error(mensajeErrorGoogle(error))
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
            obtenerIdToken(user)
        } catch (error: Exception) {
            val mensaje = error.message.orEmpty()
            when {
                mensaje.contains("cancel", ignoreCase = true) ||
                    mensaje.contains("A8:", ignoreCase = true) ||
                    mensaje.contains("12501") -> ResultadoAuthSocial.Cancelado
                mensaje.contains("ERROR_WEB_CONTEXT_CANCELED", ignoreCase = true) ||
                    mensaje.contains("web_context_canceled", ignoreCase = true) ->
                    ResultadoAuthSocial.Cancelado
                else -> ResultadoAuthSocial.Error(
                    mensajeErrorFirebase(error, "No se pudo continuar con GitHub.")
                )
            }
        } finally {
            githubEnCurso.set(false)
        }
    }

    /**
     * Crea la cuenta en Firebase, envía el correo de verificación y no activa MegaMarket.
     * La contraseña permanece solo en Firebase; no se almacena en Neon ni en Room.
     */
    suspend fun registrarConCorreo(
        nombreCompleto: String,
        correo: String,
        clave: String
    ): ResultadoRegistroCorreo {
        val nombre = nombreCompleto.trim()
        val email = correo.trim()
        if (nombre.isBlank()) {
            return ResultadoRegistroCorreo.Error("Ingresa tu nombre completo.")
        }
        if (!correoValido(email)) {
            return ResultadoRegistroCorreo.Error("Ingresa un correo electrónico válido.")
        }
        if (clave.length < 6) {
            return ResultadoRegistroCorreo.Error("La contraseña debe tener al menos 6 caracteres.")
        }
        return try {
            val authResult = firebaseAuth.createUserWithEmailAndPassword(email, clave).await()
            val user = authResult.user
                ?: return ResultadoRegistroCorreo.Error("Firebase no creó el usuario.")
            try {
                user.updateProfile(
                    UserProfileChangeRequest.Builder()
                        .setDisplayName(nombre)
                        .build()
                ).await()
            } catch (_: Exception) {
                // El nombre es opcional para Neon (usa el correo si falta).
            }
            user.sendEmailVerification().await()
            ResultadoRegistroCorreo.PendienteVerificacion(email)
        } catch (error: Exception) {
            ResultadoRegistroCorreo.Error(
                mensajeErrorFirebase(error, "No se pudo crear la cuenta.")
            )
        }
    }

    /**
     * Inicia sesión con correo/contraseña de Firebase.
     * Si el correo aún no está verificado, no entrega ID Token para MegaMarket.
     */
    suspend fun iniciarConCorreo(correo: String, clave: String): ResultadoAuthSocial {
        val email = correo.trim()
        if (!correoValido(email)) {
            return ResultadoAuthSocial.Error("Ingresa un correo electrónico válido.")
        }
        if (clave.isBlank()) {
            return ResultadoAuthSocial.Error("Ingresa tu contraseña.")
        }
        return try {
            val authResult = firebaseAuth.signInWithEmailAndPassword(email, clave).await()
            val user = authResult.user
                ?: return ResultadoAuthSocial.Error("Firebase no devolvió un usuario.")
            user.reload().await()
            if (!user.isEmailVerified) {
                return ResultadoAuthSocial.PendienteVerificacion(user.email ?: email)
            }
            obtenerIdToken(user, forzarActualizacion = true)
        } catch (error: Exception) {
            ResultadoAuthSocial.Error(
                mensajeErrorFirebase(error, "No se pudo iniciar sesión con el correo.")
            )
        }
    }

    suspend fun reenviarCorreoVerificacion(): ResultadoAccionCorreo {
        val user = firebaseAuth.currentUser
            ?: return ResultadoAccionCorreo.Error("No hay una cuenta pendiente de verificación.")
        return try {
            user.reload().await()
            if (user.isEmailVerified) {
                return ResultadoAccionCorreo.YaVerificado
            }
            user.sendEmailVerification().await()
            ResultadoAccionCorreo.Enviado
        } catch (error: Exception) {
            ResultadoAccionCorreo.Error(
                mensajeErrorFirebase(error, "No se pudo reenviar el correo de verificación.")
            )
        }
    }

    suspend fun comprobarVerificacionCorreo(): ResultadoAuthSocial {
        val user = firebaseAuth.currentUser
            ?: return ResultadoAuthSocial.Error(
                "No hay sesión de Firebase. Inicia sesión con tu correo para continuar."
            )
        return try {
            user.reload().await()
            if (!user.isEmailVerified) {
                return ResultadoAuthSocial.PendienteVerificacion(user.email.orEmpty())
            }
            obtenerIdToken(user, forzarActualizacion = true)
        } catch (error: Exception) {
            ResultadoAuthSocial.Error(
                mensajeErrorFirebase(error, "No se pudo comprobar la verificación.")
            )
        }
    }

    suspend fun enviarRestablecimientoContrasena(correo: String): ResultadoAccionCorreo {
        val email = correo.trim()
        if (!correoValido(email)) {
            return ResultadoAccionCorreo.Error("Ingresa un correo electrónico válido.")
        }
        return try {
            firebaseAuth.sendPasswordResetEmail(email).await()
            ResultadoAccionCorreo.Enviado
        } catch (error: Exception) {
            ResultadoAccionCorreo.Error(
                mensajeErrorFirebase(error, "No se pudo enviar el correo de restablecimiento.")
            )
        }
    }

    fun correoUsuarioActual(): String? =
        firebaseAuth.currentUser?.email?.takeIf { it.isNotBlank() }

    fun cerrarSesionFirebase() {
        try {
            firebaseAuth.signOut()
        } catch (_: Exception) {
            // El cierre local de MegaMarket no debe fallar por Firebase.
        }
    }

    private suspend fun obtenerIdToken(
        user: FirebaseUser,
        forzarActualizacion: Boolean = false
    ): ResultadoAuthSocial {
        val idToken = user.getIdToken(forzarActualizacion).await().token
            ?: return ResultadoAuthSocial.Error("No se pudo obtener el token de Firebase.")
        return ResultadoAuthSocial.Exito(idToken)
    }

    private fun correoValido(correo: String): Boolean =
        correo.isNotBlank() && correo.contains('@') && correo.substringAfter('@').contains('.')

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

    private fun mensajeErrorFirebase(error: Throwable, respaldo: String): String {
        val codigo = (error as? FirebaseAuthException)?.errorCode.orEmpty()
        return when (codigo) {
            "ERROR_EMAIL_ALREADY_IN_USE" ->
                "Ya existe una cuenta Firebase con este correo."
            "ERROR_INVALID_EMAIL" ->
                "El correo electrónico no es válido."
            "ERROR_WEAK_PASSWORD" ->
                "La contraseña es demasiado débil. Usa al menos 6 caracteres."
            "ERROR_WRONG_PASSWORD", "ERROR_INVALID_CREDENTIAL", "ERROR_USER_NOT_FOUND" ->
                "Correo o contraseña incorrectos."
            "ERROR_USER_DISABLED" ->
                "Esta cuenta de Firebase está deshabilitada."
            "ERROR_TOO_MANY_REQUESTS" ->
                "Demasiados intentos. Espera un momento e inténtalo de nuevo."
            "ERROR_NETWORK_REQUEST_FAILED" ->
                "Se requiere conexión a Internet."
            else -> error.message
                ?.takeIf { it.isNotBlank() && !it.contains("INTERNAL", ignoreCase = true) }
                ?: respaldo
        }
    }
}

sealed class ResultadoAuthSocial {
    data class Exito(val idToken: String) : ResultadoAuthSocial()
    data object Cancelado : ResultadoAuthSocial()
    data class Error(val mensaje: String) : ResultadoAuthSocial()
    data class PendienteVerificacion(val correo: String) : ResultadoAuthSocial()
}

sealed class ResultadoRegistroCorreo {
    data class PendienteVerificacion(val correo: String) : ResultadoRegistroCorreo()
    data class Error(val mensaje: String) : ResultadoRegistroCorreo()
}

sealed class ResultadoAccionCorreo {
    data object Enviado : ResultadoAccionCorreo()
    data object YaVerificado : ResultadoAccionCorreo()
    data class Error(val mensaje: String) : ResultadoAccionCorreo()
}
