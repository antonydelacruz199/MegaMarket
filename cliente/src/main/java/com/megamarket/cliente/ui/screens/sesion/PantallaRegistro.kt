package com.megamarket.cliente.ui.screens.sesion

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.megamarket.cliente.R
import com.megamarket.cliente.ui.components.LogoMegaMarket
import com.megamarket.cliente.ui.theme.Espaciado
import com.megamarket.cliente.ui.theme.MegaContenedorPrimario
import com.megamarket.cliente.ui.theme.MegaFondo
import com.megamarket.cliente.viewmodel.SesionViewModel

@Composable
fun PantallaRegistro(
    viewModel: SesionViewModel,
    alVolver: () -> Unit,
    alIrAVerificacion: () -> Unit
) {
    val estado by viewModel.estado.collectAsStateWithLifecycle()
    var nombre by rememberSaveable { mutableStateOf("") }
    var correo by rememberSaveable { mutableStateOf("") }
    var clave by rememberSaveable { mutableStateOf("") }
    var confirmacion by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(estado.registroEnviado) {
        if (estado.registroEnviado) {
            viewModel.limpiarNavegacionRegistro()
            alIrAVerificacion()
        }
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    colors = listOf(MegaContenedorPrimario, MegaFondo)
                )
            )
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Espaciado.xl, vertical = Espaciado.xxl),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            LogoMegaMarket(tamano = 72.dp)
            Spacer(modifier = Modifier.height(Espaciado.md))
            Text(
                text = stringResource(R.string.crear_cuenta),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = "Crea tu cuenta con correo. Te enviaremos un enlace de verificación antes de activarla.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = Espaciado.sm)
            )
            Spacer(modifier = Modifier.height(Espaciado.xl))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Column(modifier = Modifier.padding(Espaciado.xl)) {
                    CampoTexto(
                        valor = nombre,
                        alCambiar = { nombre = it; viewModel.limpiarMensajes() },
                        etiqueta = stringResource(R.string.nombre_completo),
                        habilitado = !estado.cargando,
                        error = estado.error != null
                    )
                    Spacer(modifier = Modifier.height(Espaciado.md))
                    CampoTexto(
                        valor = correo,
                        alCambiar = { correo = it; viewModel.limpiarMensajes() },
                        etiqueta = stringResource(R.string.correo_electronico),
                        habilitado = !estado.cargando,
                        error = estado.error != null,
                        teclado = KeyboardType.Email
                    )
                    Spacer(modifier = Modifier.height(Espaciado.md))
                    CampoTexto(
                        valor = clave,
                        alCambiar = { clave = it; viewModel.limpiarMensajes() },
                        etiqueta = stringResource(R.string.contrasena),
                        habilitado = !estado.cargando,
                        error = estado.error != null,
                        esContrasena = true
                    )
                    Spacer(modifier = Modifier.height(Espaciado.md))
                    CampoTexto(
                        valor = confirmacion,
                        alCambiar = { confirmacion = it; viewModel.limpiarMensajes() },
                        etiqueta = stringResource(R.string.confirmar_contrasena),
                        habilitado = !estado.cargando,
                        error = estado.error != null,
                        esContrasena = true
                    )
                    if (estado.error != null) {
                        Spacer(modifier = Modifier.height(Espaciado.sm))
                        Text(
                            text = estado.error.orEmpty(),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Spacer(modifier = Modifier.height(Espaciado.lg))
                    Button(
                        onClick = {
                            viewModel.registrarConCorreo(nombre, correo, clave, confirmacion)
                        },
                        enabled = !estado.cargando,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(52.dp),
                        shape = MaterialTheme.shapes.small,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary
                        )
                    ) {
                        if (estado.cargando) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(22.dp),
                                strokeWidth = 2.dp,
                                color = MaterialTheme.colorScheme.onPrimary
                            )
                        } else {
                            Text(
                                text = stringResource(R.string.registrarme),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(Espaciado.sm))
                    TextButton(
                        onClick = alVolver,
                        enabled = !estado.cargando,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.volver_inicio_sesion))
                    }
                }
            }
        }
    }
}

@Composable
internal fun CampoTexto(
    valor: String,
    alCambiar: (String) -> Unit,
    etiqueta: String,
    habilitado: Boolean,
    error: Boolean,
    teclado: KeyboardType = KeyboardType.Text,
    esContrasena: Boolean = false
) {
    OutlinedTextField(
        value = valor,
        onValueChange = alCambiar,
        modifier = Modifier.fillMaxWidth(),
        label = { Text(etiqueta) },
        singleLine = true,
        enabled = habilitado,
        shape = MaterialTheme.shapes.small,
        keyboardOptions = KeyboardOptions(keyboardType = teclado),
        visualTransformation = if (esContrasena) {
            PasswordVisualTransformation()
        } else {
            VisualTransformation.None
        },
        isError = error,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = MaterialTheme.colorScheme.primary,
            cursorColor = MaterialTheme.colorScheme.primary
        )
    )
}
