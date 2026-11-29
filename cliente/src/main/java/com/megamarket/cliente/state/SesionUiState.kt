package com.megamarket.cliente.state

import com.megamarket.modelo.Usuario

data class SesionUiState(
    val cargando: Boolean = false,
    val error: String? = null,
    val mensajeInfo: String? = null,
    val usuario: Usuario? = null,
    /** Tras registro o login con correo no verificado: navegar a verificación. */
    val correoPendienteVerificacion: String? = null,
    /** Tras crear cuenta Firebase: ir a la pantalla de verificación. */
    val registroEnviado: Boolean = false
)
