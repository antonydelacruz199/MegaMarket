package com.megamarket.cliente.viewmodel

import android.app.Activity
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.megamarket.cliente.data.auth.AuthSocialCliente
import com.megamarket.cliente.data.auth.ResultadoAccionCorreo
import com.megamarket.cliente.data.auth.ResultadoAuthSocial
import com.megamarket.cliente.data.auth.ResultadoRegistroCorreo
import com.megamarket.cliente.data.repository.ResultadoInicioSesion
import com.megamarket.cliente.data.repository.SesionRepository
import com.megamarket.cliente.state.SesionUiState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

class SesionViewModel(
    private val sesionRepository: SesionRepository,
    private val authSocial: AuthSocialCliente
) : ViewModel() {

    private val _estado = MutableStateFlow(SesionUiState(usuario = sesionRepository.usuario.value))
    val estado: StateFlow<SesionUiState> = _estado.asStateFlow()

    fun limpiarNavegacionRegistro() {
        // Conserva correoPendienteVerificacion para la pantalla de verificación.
        _estado.update { it.copy(registroEnviado = false) }
    }

    fun limpiarMensajes() {
        _estado.update { it.copy(error = null, mensajeInfo = null) }
    }

    /**
     * Login tradicional (usuario Neon) o Firebase correo si el campo parece un email.
     */
    fun iniciarSesion(nombreUsuario: String, clave: String) {
        if (nombreUsuario.isBlank() || clave.isBlank()) {
            _estado.update {
                it.copy(error = "Completa usuario y contraseña", usuario = null, mensajeInfo = null)
            }
            return
        }
        if (_estado.value.cargando) return
        val trim = nombreUsuario.trim()
        if (pareceCorreo(trim)) {
            iniciarSesionCorreoFirebase(trim, clave)
            return
        }
        viewModelScope.launch {
            _estado.update {
                it.copy(
                    cargando = true,
                    error = null,
                    mensajeInfo = null,
                    correoPendienteVerificacion = null,
                    registroEnviado = false
                )
            }
            val resultado = try {
                sesionRepository.iniciarSesion(trim, clave)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _estado.update { it.copy(cargando = false, error = "No se pudo iniciar sesión") }
                return@launch
            }
            aplicarResultado(resultado)
        }
    }

    fun iniciarSesionCorreoFirebase(correo: String, clave: String) {
        if (_estado.value.cargando) return
        viewModelScope.launch {
            _estado.update {
                it.copy(
                    cargando = true,
                    error = null,
                    mensajeInfo = null,
                    registroEnviado = false
                )
            }
            when (val auth = authSocial.iniciarConCorreo(correo, clave)) {
                is ResultadoAuthSocial.Cancelado -> {
                    _estado.update { it.copy(cargando = false) }
                }
                is ResultadoAuthSocial.Error -> {
                    _estado.update {
                        it.copy(cargando = false, error = auth.mensaje, usuario = null)
                    }
                }
                is ResultadoAuthSocial.PendienteVerificacion -> {
                    _estado.update {
                        it.copy(
                            cargando = false,
                            error = null,
                            correoPendienteVerificacion = auth.correo,
                            registroEnviado = true
                        )
                    }
                }
                is ResultadoAuthSocial.Exito -> intercambiarTokenFirebase(auth.idToken)
            }
        }
    }

    fun registrarConCorreo(
        nombreCompleto: String,
        correo: String,
        clave: String,
        confirmacion: String
    ) {
        if (_estado.value.cargando) return
        if (clave != confirmacion) {
            _estado.update {
                it.copy(error = "Las contraseñas no coinciden", mensajeInfo = null)
            }
            return
        }
        viewModelScope.launch {
            _estado.update {
                it.copy(
                    cargando = true,
                    error = null,
                    mensajeInfo = null,
                    registroEnviado = false,
                    correoPendienteVerificacion = null
                )
            }
            when (val resultado = authSocial.registrarConCorreo(nombreCompleto, correo, clave)) {
                is ResultadoRegistroCorreo.Error -> {
                    _estado.update {
                        it.copy(cargando = false, error = resultado.mensaje)
                    }
                }
                is ResultadoRegistroCorreo.PendienteVerificacion -> {
                    _estado.update {
                        it.copy(
                            cargando = false,
                            error = null,
                            mensajeInfo = "Te enviamos un correo de verificación.",
                            correoPendienteVerificacion = resultado.correo,
                            registroEnviado = true
                        )
                    }
                }
            }
        }
    }

    fun reenviarVerificacion() {
        if (_estado.value.cargando) return
        viewModelScope.launch {
            _estado.update { it.copy(cargando = true, error = null, mensajeInfo = null) }
            when (val resultado = authSocial.reenviarCorreoVerificacion()) {
                is ResultadoAccionCorreo.Enviado -> {
                    _estado.update {
                        it.copy(
                            cargando = false,
                            mensajeInfo = "Correo de verificación reenviado."
                        )
                    }
                }
                is ResultadoAccionCorreo.YaVerificado -> {
                    // Liberar cargando antes: la comprobación retorna si sigue true.
                    _estado.update { it.copy(cargando = false) }
                    comprobarVerificacion()
                }
                is ResultadoAccionCorreo.Error -> {
                    _estado.update {
                        it.copy(cargando = false, error = resultado.mensaje)
                    }
                }
            }
        }
    }

    fun comprobarVerificacion() {
        if (_estado.value.cargando) return
        viewModelScope.launch {
            _estado.update { it.copy(cargando = true, error = null, mensajeInfo = null) }
            when (val auth = authSocial.comprobarVerificacionCorreo()) {
                is ResultadoAuthSocial.Exito -> intercambiarTokenFirebase(auth.idToken)
                is ResultadoAuthSocial.PendienteVerificacion -> {
                    _estado.update {
                        it.copy(
                            cargando = false,
                            error = "Aún no confirmamos la verificación. Revisa tu bandeja o spam.",
                            correoPendienteVerificacion = auth.correo.ifBlank {
                                it.correoPendienteVerificacion
                            }
                        )
                    }
                }
                is ResultadoAuthSocial.Error -> {
                    _estado.update {
                        it.copy(cargando = false, error = auth.mensaje)
                    }
                }
                is ResultadoAuthSocial.Cancelado -> {
                    _estado.update { it.copy(cargando = false) }
                }
            }
        }
    }

    fun enviarRestablecimiento(correo: String) {
        if (_estado.value.cargando) return
        viewModelScope.launch {
            _estado.update { it.copy(cargando = true, error = null, mensajeInfo = null) }
            when (val resultado = authSocial.enviarRestablecimientoContrasena(correo)) {
                is ResultadoAccionCorreo.Enviado -> {
                    _estado.update {
                        it.copy(
                            cargando = false,
                            mensajeInfo = "Si el correo existe en Firebase, recibirás instrucciones para restablecer la contraseña."
                        )
                    }
                }
                is ResultadoAccionCorreo.YaVerificado -> {
                    _estado.update { it.copy(cargando = false) }
                }
                is ResultadoAccionCorreo.Error -> {
                    _estado.update {
                        it.copy(cargando = false, error = resultado.mensaje)
                    }
                }
            }
        }
    }

    fun iniciarSesionGoogle(context: Context) {
        if (_estado.value.cargando) return
        viewModelScope.launch {
            _estado.update {
                it.copy(cargando = true, error = null, mensajeInfo = null, registroEnviado = false)
            }
            when (val social = authSocial.iniciarConGoogle(context)) {
                is ResultadoAuthSocial.Cancelado -> {
                    _estado.update { it.copy(cargando = false, error = null) }
                }
                is ResultadoAuthSocial.Error -> {
                    _estado.update {
                        it.copy(cargando = false, error = social.mensaje, usuario = null)
                    }
                }
                is ResultadoAuthSocial.PendienteVerificacion -> {
                    _estado.update {
                        it.copy(
                            cargando = false,
                            correoPendienteVerificacion = social.correo,
                            registroEnviado = true
                        )
                    }
                }
                is ResultadoAuthSocial.Exito -> intercambiarTokenFirebase(social.idToken)
            }
        }
    }

    fun iniciarSesionGitHub(activity: Activity) {
        if (_estado.value.cargando) return
        viewModelScope.launch {
            _estado.update {
                it.copy(cargando = true, error = null, mensajeInfo = null, registroEnviado = false)
            }
            when (val social = authSocial.iniciarConGitHub(activity)) {
                is ResultadoAuthSocial.Cancelado -> {
                    _estado.update { it.copy(cargando = false, error = null) }
                }
                is ResultadoAuthSocial.Error -> {
                    _estado.update {
                        it.copy(cargando = false, error = social.mensaje, usuario = null)
                    }
                }
                is ResultadoAuthSocial.PendienteVerificacion -> {
                    _estado.update {
                        it.copy(
                            cargando = false,
                            correoPendienteVerificacion = social.correo,
                            registroEnviado = true
                        )
                    }
                }
                is ResultadoAuthSocial.Exito -> intercambiarTokenFirebase(social.idToken)
            }
        }
    }

    fun cerrarSesion() {
        viewModelScope.launch {
            sesionRepository.cerrarSesion()
            _estado.value = SesionUiState()
        }
    }

    private suspend fun intercambiarTokenFirebase(idToken: String) {
        val resultado = try {
            sesionRepository.iniciarSesionFirebase(idToken)
        } catch (error: CancellationException) {
            throw error
        } catch (_: Exception) {
            _estado.update {
                it.copy(cargando = false, error = "No se pudo iniciar sesión con Firebase")
            }
            return
        }
        aplicarResultado(resultado)
    }

    private fun aplicarResultado(resultado: ResultadoInicioSesion) {
        _estado.update {
            when (resultado) {
                is ResultadoInicioSesion.Exito ->
                    it.copy(
                        cargando = false,
                        error = null,
                        mensajeInfo = null,
                        usuario = resultado.usuario,
                        correoPendienteVerificacion = null,
                        registroEnviado = false
                    )
                is ResultadoInicioSesion.Error ->
                    it.copy(cargando = false, error = resultado.mensaje, usuario = null)
            }
        }
    }

    private fun pareceCorreo(valor: String): Boolean =
        valor.contains('@') && valor.substringAfter('@').contains('.')
}
