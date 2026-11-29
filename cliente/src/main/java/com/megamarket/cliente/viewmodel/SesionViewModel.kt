package com.megamarket.cliente.viewmodel

import android.app.Activity
import android.content.Context
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.megamarket.cliente.data.auth.AuthSocialCliente
import com.megamarket.cliente.data.auth.ResultadoAuthSocial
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

    fun iniciarSesion(nombreUsuario: String, clave: String) {
        if (nombreUsuario.isBlank() || clave.isBlank()) {
            _estado.update { it.copy(error = "Completa usuario y contraseña", usuario = null) }
            return
        }
        if (_estado.value.cargando) return
        viewModelScope.launch {
            _estado.update { it.copy(cargando = true, error = null) }
            val resultado = try {
                sesionRepository.iniciarSesion(nombreUsuario, clave)
            } catch (error: CancellationException) {
                throw error
            } catch (_: Exception) {
                _estado.update { it.copy(cargando = false, error = "No se pudo iniciar sesión") }
                return@launch
            }
            aplicarResultado(resultado)
        }
    }

    fun iniciarSesionGoogle(context: Context) {
        if (_estado.value.cargando) return
        viewModelScope.launch {
            _estado.update { it.copy(cargando = true, error = null) }
            when (val social = authSocial.iniciarConGoogle(context)) {
                is ResultadoAuthSocial.Cancelado -> {
                    _estado.update { it.copy(cargando = false, error = null) }
                }
                is ResultadoAuthSocial.Error -> {
                    _estado.update { it.copy(cargando = false, error = social.mensaje, usuario = null) }
                }
                is ResultadoAuthSocial.Exito -> {
                    val resultado = try {
                        sesionRepository.iniciarSesionFirebase(social.idToken)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        _estado.update {
                            it.copy(cargando = false, error = "No se pudo iniciar sesión con Google")
                        }
                        return@launch
                    }
                    aplicarResultado(resultado)
                }
            }
        }
    }

    fun iniciarSesionGitHub(activity: Activity) {
        if (_estado.value.cargando) return
        viewModelScope.launch {
            _estado.update { it.copy(cargando = true, error = null) }
            when (val social = authSocial.iniciarConGitHub(activity)) {
                is ResultadoAuthSocial.Cancelado -> {
                    _estado.update { it.copy(cargando = false, error = null) }
                }
                is ResultadoAuthSocial.Error -> {
                    _estado.update { it.copy(cargando = false, error = social.mensaje, usuario = null) }
                }
                is ResultadoAuthSocial.Exito -> {
                    val resultado = try {
                        sesionRepository.iniciarSesionFirebase(social.idToken)
                    } catch (error: CancellationException) {
                        throw error
                    } catch (_: Exception) {
                        _estado.update {
                            it.copy(cargando = false, error = "No se pudo iniciar sesión con GitHub")
                        }
                        return@launch
                    }
                    aplicarResultado(resultado)
                }
            }
        }
    }

    fun cerrarSesion() {
        viewModelScope.launch {
            sesionRepository.cerrarSesion()
            _estado.value = SesionUiState()
        }
    }

    private fun aplicarResultado(resultado: ResultadoInicioSesion) {
        _estado.update {
            when (resultado) {
                is ResultadoInicioSesion.Exito ->
                    it.copy(cargando = false, error = null, usuario = resultado.usuario)
                is ResultadoInicioSesion.Error ->
                    it.copy(cargando = false, error = resultado.mensaje, usuario = null)
            }
        }
    }
}
