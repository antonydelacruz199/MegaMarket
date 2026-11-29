package com.megamarket.cliente.data.repository

import android.os.Build
import android.util.Log
import com.megamarket.cliente.BuildConfig
import com.megamarket.cliente.data.auth.AuthSocialCliente
import com.megamarket.cliente.data.connectivity.ObservadorConexion
import com.megamarket.cliente.data.local.Cliente
import com.megamarket.cliente.data.local.SesionLocalStore
import com.megamarket.cliente.data.local.dao.ClienteDao
import com.megamarket.cliente.data.mapper.toModel
import com.megamarket.cliente.data.remote.ApiService
import com.megamarket.cliente.data.remote.LoginFirebaseRequest
import com.megamarket.cliente.data.remote.LoginRequest
import com.megamarket.cliente.data.remote.LoginResponse
import com.megamarket.modelo.ClaveAcceso
import com.megamarket.modelo.RolUsuario
import com.megamarket.modelo.Usuario
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import kotlinx.coroutines.CancellationException
import org.json.JSONObject

class SesionRepository(
    private val clienteDao: ClienteDao,
    private val sesionLocal: SesionLocalStore,
    private val api: ApiService,
    private val catalogoRemoto: CatalogoRemotoRepository,
    private val observadorConexion: ObservadorConexion,
    private val authSocial: AuthSocialCliente? = null,
    private val programarSincronizacion: () -> Unit = {}
) {
    private val _usuario = MutableStateFlow<Usuario?>(null)
    val usuario: StateFlow<Usuario?> = _usuario.asStateFlow()

    suspend fun iniciarSesion(nombreUsuario: String, clave: String): ResultadoInicioSesion =
        withContext(Dispatchers.IO) {
            sesionLocal.owner.value = 0L
            val usuarioTrim = nombreUsuario.trim()
            if (usuarioTrim.isBlank() || clave.isBlank()) {
                return@withContext ResultadoInicioSesion.Error("Completa usuario y contraseña")
            }

            val urlLogin = "${BuildConfig.MEGAMARKET_API_BASE_URL.trimEnd('/')}/api/auth/login"
            Log.i(TAG, "Login remoto: POST $urlLogin")

            try {
                val respuesta = api.login(
                    LoginRequest(
                        usuario = usuarioTrim,
                        clave = clave,
                        deviceName = nombreDispositivo()
                    )
                )
                val codigo = respuesta.code()
                Log.i(TAG, "Login remoto HTTP: $codigo")
                when (codigo) {
                    200 -> {
                        val cuerpo = respuesta.body()
                            ?: return@withContext ResultadoInicioSesion.Error("Respuesta de login inválida")
                        completarSesionRemota(
                            cuerpo = cuerpo,
                            claveLocal = clave,
                            social = false
                        )
                    }
                    400 -> ResultadoInicioSesion.Error("Datos de inicio de sesión inválidos.")
                    401 -> ResultadoInicioSesion.Error("Usuario o contraseña incorrectos.")
                    403 -> ResultadoInicioSesion.Error(
                        "No tienes permiso para acceder a esta aplicación."
                    )
                    404 -> {
                        Log.w(TAG, "Login remoto 404 en $urlLogin")
                        ResultadoInicioSesion.Error(
                            "No se encontró la API de MegaMarket (HTTP 404). Revise MEGAMARKET_API_BASE_URL y que el backend escuche ese puerto."
                        )
                    }
                    in 500..599 -> ResultadoInicioSesion.Error(
                        "El servidor de MegaMarket no está disponible temporalmente."
                    )
                    else -> ResultadoInicioSesion.Error(
                        "No se pudo iniciar sesión ($codigo)"
                    )
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: IOException) {
                Log.w(TAG, "Login remoto excepción: ${error.javaClass.simpleName}")
                manejarFalloDeRed(usuarioTrim, clave, error)
            } catch (error: Exception) {
                Log.w(TAG, "Login remoto excepción: ${error.javaClass.simpleName}")
                ResultadoInicioSesion.Error("No se pudo iniciar sesión")
            }
        }

    /**
     * Intercambia un Firebase ID Token por el JWT de MegaMarket.
     * Requiere red; no simula autenticación Firebase offline.
     */
    suspend fun iniciarSesionFirebase(idToken: String): ResultadoInicioSesion =
        withContext(Dispatchers.IO) {
            sesionLocal.owner.value = 0L
            val token = idToken.trim()
            if (token.isEmpty()) {
                return@withContext ResultadoInicioSesion.Error("Token de Firebase no disponible.")
            }
            if (!observadorConexion.hayInternet()) {
                return@withContext ResultadoInicioSesion.Error(
                    "Se requiere conexión a Internet para continuar con Firebase."
                )
            }

            val url = "${BuildConfig.MEGAMARKET_API_BASE_URL.trimEnd('/')}/api/auth/firebase"
            Log.i(TAG, "Login Firebase: POST $url")

            try {
                val respuesta = api.loginFirebase(LoginFirebaseRequest(idToken = token))
                val codigo = respuesta.code()
                Log.i(TAG, "Login Firebase HTTP: $codigo")
                when (codigo) {
                    200 -> {
                        val cuerpo = respuesta.body()
                            ?: return@withContext ResultadoInicioSesion.Error("Respuesta de login inválida")
                        completarSesionRemota(
                            cuerpo = cuerpo,
                            claveLocal = null,
                            social = true
                        )
                    }
                    400 -> ResultadoInicioSesion.Error(
                        mensajeErrorApi(respuesta.errorBody()?.string())
                            ?: "No se pudo completar el registro. Verifica tu correo e inténtalo de nuevo."
                    )
                    401 -> ResultadoInicioSesion.Error(
                        mensajeErrorApi(respuesta.errorBody()?.string())
                            ?: "La autenticación de Firebase no es válida."
                    )
                    403 -> ResultadoInicioSesion.Error(
                        mensajeErrorApi(respuesta.errorBody()?.string())
                            ?: "No tienes permiso para acceder a esta aplicación."
                    )
                    409 -> ResultadoInicioSesion.Error(
                        mensajeErrorApi(respuesta.errorBody()?.string())
                            ?: "Ya existe una cuenta MegaMarket con este correo. Inicia sesión con tu usuario tradicional; no se vinculan cuentas automáticamente."
                    )
                    404 -> ResultadoInicioSesion.Error(
                        "No se encontró la API de MegaMarket (HTTP 404)."
                    )
                    in 500..599 -> ResultadoInicioSesion.Error(
                        "El servidor de MegaMarket no está disponible temporalmente."
                    )
                    else -> ResultadoInicioSesion.Error("No se pudo iniciar sesión ($codigo)")
                }
            } catch (error: CancellationException) {
                throw error
            } catch (error: IOException) {
                Log.w(TAG, "Login Firebase red: ${error.javaClass.simpleName}")
                ResultadoInicioSesion.Error(
                    if (error is UnknownHostException) {
                        "Se requiere conexión a Internet para continuar con Firebase."
                    } else {
                        "No se pudo conectar con el servidor de MegaMarket."
                    }
                )
            } catch (_: Exception) {
                ResultadoInicioSesion.Error("No se pudo iniciar sesión con Firebase.")
            }
        }

    private suspend fun completarSesionRemota(
        cuerpo: LoginResponse,
        claveLocal: String?,
        social: Boolean
    ): ResultadoInicioSesion {
        val remoto = cuerpo.usuario
        if (!remoto.rol.equals(RolUsuario.CLIENTE.name, ignoreCase = true)) {
            return ResultadoInicioSesion.Error(
                "No tienes permiso para acceder a esta aplicación."
            )
        }
        sesionLocal.guardarSesionRemota(
            accessToken = cuerpo.accessToken,
            usuarioRemotoId = remoto.id,
            usuario = remoto.usuario,
            rol = remoto.rol,
            expiresAt = cuerpo.expiresAt,
            autenticacionSocial = social
        )
        val local = if (social || claveLocal.isNullOrBlank()) {
            guardarPerfilLocalSocial(
                nombre = remoto.nombre,
                usuario = remoto.usuario,
                correo = remoto.correo,
                remoteId = remoto.id
            )
        } else {
            guardarPerfilLocal(
                nombre = remoto.nombre,
                usuario = remoto.usuario,
                correo = remoto.correo,
                clave = claveLocal,
                remoteId = remoto.id
            )
        }
        sesionLocal.activar(local.id, remoto.id)
        val descarga = catalogoRemoto.descargarYGuardarCatalogo()
        if (descarga is ResultadoDescargaCatalogo.Error &&
            !catalogoRemoto.hayCatalogoLocal()
        ) {
            return ResultadoInicioSesion.Error(
                "Error de configuración inicial: ${descarga.mensaje}"
            )
        }
        return local.toModel().also {
            _usuario.value = it
            programarSincronizacion()
        }.let { ResultadoInicioSesion.Exito(it) }
    }

    private suspend fun manejarFalloDeRed(
        usuarioTrim: String,
        clave: String,
        error: IOException
    ): ResultadoInicioSesion {
        if (sesionLocal.autenticacionRemotaPrevia) {
            return intentarOffline(usuarioTrim, clave)
        }
        val hayRed = observadorConexion.hayInternet()
        val sinHost = error is UnknownHostException
        val falloServidor = error is ConnectException ||
            error is SocketTimeoutException ||
            (hayRed && !sinHost)
        return if (falloServidor) {
            ResultadoInicioSesion.Error("No se pudo conectar con el servidor de MegaMarket.")
        } else {
            ResultadoInicioSesion.Error(
                "Se requiere conexión a Internet para realizar la configuración inicial."
            )
        }
    }

    private suspend fun intentarOffline(usuarioTrim: String, clave: String): ResultadoInicioSesion {
        val cuenta = clienteDao.buscarPorUsuario(usuarioTrim)
            ?: return ResultadoInicioSesion.Error(
                "Se requiere conexión a Internet para realizar la configuración inicial."
            )
        val hash = cuenta.claveHash
        if (hash.isNullOrBlank()) {
            // Perfil social: no hay contraseña local ni se simula Firebase offline.
            return ResultadoInicioSesion.Error(
                "Esta cuenta usa Firebase (Google, GitHub o correo). Se requiere conexión a Internet."
            )
        }
        if (!ClaveAcceso.coincide(clave, hash)) {
            return ResultadoInicioSesion.Error("Usuario o contraseña incorrectos.")
        }
        if (!sesionLocal.rol.equals(RolUsuario.CLIENTE.name, ignoreCase = true) &&
            sesionLocal.rol != null
        ) {
            return ResultadoInicioSesion.Error(
                "No tienes permiso para acceder a esta aplicación."
            )
        }
        if (!catalogoRemoto.hayCatalogoLocal() && !observadorConexion.hayInternet()) {
            return ResultadoInicioSesion.Error(
                "Se requiere conexión a Internet para realizar la configuración inicial."
            )
        }
        sesionLocal.activar(cuenta.id, cuenta.remoteId)
        sesionLocal.accessToken = sesionLocal.tokenGuardado(cuenta.remoteId)
        return cuenta.toModel().also { _usuario.value = it; programarSincronizacion() }
            .let { ResultadoInicioSesion.Exito(it) }
    }

    private suspend fun guardarPerfilLocal(
        nombre: String,
        usuario: String,
        correo: String,
        clave: String,
        remoteId: String
    ): Cliente {
        val hash = ClaveAcceso.generar(clave)
        val existente = clienteDao.buscarPorUsuario(usuario)
        return if (existente == null) {
            val id = clienteDao.insertar(
                Cliente(
                    nombre = nombre,
                    usuario = usuario,
                    correo = correo,
                    remoteId = remoteId,
                    claveHash = hash
                )
            )
            clienteDao.buscarPorUsuario(usuario)
                ?: Cliente(
                    id = id,
                    nombre = nombre,
                    usuario = usuario,
                    correo = correo,
                    remoteId = remoteId,
                    claveHash = hash
                )
        } else {
            val actualizado = existente.copy(
                nombre = nombre,
                correo = correo,
                remoteId = remoteId,
                claveHash = hash
            )
            clienteDao.actualizarCliente(actualizado)
            actualizado
        }
    }

    private suspend fun guardarPerfilLocalSocial(
        nombre: String,
        usuario: String,
        correo: String,
        remoteId: String
    ): Cliente {
        val existente = clienteDao.buscarPorUsuario(usuario)
        return if (existente == null) {
            val id = clienteDao.insertar(
                Cliente(
                    nombre = nombre,
                    usuario = usuario,
                    correo = correo,
                    remoteId = remoteId,
                    claveHash = null
                )
            )
            clienteDao.buscarPorUsuario(usuario)
                ?: Cliente(
                    id = id,
                    nombre = nombre,
                    usuario = usuario,
                    correo = correo,
                    remoteId = remoteId,
                    claveHash = null
                )
        } else {
            // Conserva hash tradicional si ya existía; no inventa uno nuevo.
            val actualizado = existente.copy(
                nombre = nombre,
                correo = correo,
                remoteId = remoteId
            )
            clienteDao.actualizarCliente(actualizado)
            actualizado
        }
    }

    suspend fun cerrarSesion() {
        sesionLocal.owner.value = 0L
        _usuario.value = null
        sesionLocal.limpiarToken()
        sesionLocal.autenticacionSocial = false
        authSocial?.cerrarSesionFirebase()
    }

    private fun nombreDispositivo(): String =
        listOfNotNull(Build.MANUFACTURER, Build.MODEL)
            .joinToString(" ")
            .ifBlank { "Android" }

    private fun mensajeErrorApi(cuerpo: String?): String? {
        if (cuerpo.isNullOrBlank()) return null
        return try {
            JSONObject(cuerpo).optString("error").takeIf { it.isNotBlank() }
        } catch (_: Exception) {
            null
        }
    }

    companion object {
        private const val TAG = "MegaMarketSesion"
    }
}

sealed class ResultadoInicioSesion {
    data class Exito(val usuario: Usuario) : ResultadoInicioSesion()
    data class Error(val mensaje: String) : ResultadoInicioSesion()
}
