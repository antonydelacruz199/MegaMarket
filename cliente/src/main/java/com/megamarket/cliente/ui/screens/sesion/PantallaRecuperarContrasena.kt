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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
fun PantallaRecuperarContrasena(
    viewModel: SesionViewModel,
    alVolver: () -> Unit
) {
    val estado by viewModel.estado.collectAsStateWithLifecycle()
    var correo by rememberSaveable { mutableStateOf("") }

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
                text = stringResource(R.string.olvide_contrasena),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = "Te enviaremos un enlace de Firebase para restablecer la contraseña de tu cuenta de correo.",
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
                        valor = correo,
                        alCambiar = { correo = it; viewModel.limpiarMensajes() },
                        etiqueta = stringResource(R.string.correo_electronico),
                        habilitado = !estado.cargando,
                        error = estado.error != null,
                        teclado = KeyboardType.Email
                    )
                    if (estado.error != null) {
                        Spacer(modifier = Modifier.height(Espaciado.sm))
                        Text(
                            text = estado.error.orEmpty(),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    if (estado.mensajeInfo != null) {
                        Spacer(modifier = Modifier.height(Espaciado.sm))
                        Text(
                            text = estado.mensajeInfo.orEmpty(),
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                    Spacer(modifier = Modifier.height(Espaciado.lg))
                    Button(
                        onClick = { viewModel.enviarRestablecimiento(correo) },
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
                            Text(stringResource(R.string.enviar_restablecimiento))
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
