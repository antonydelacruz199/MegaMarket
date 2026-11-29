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
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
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
fun PantallaVerificarCorreo(
    viewModel: SesionViewModel,
    alVolver: () -> Unit
) {
    val estado by viewModel.estado.collectAsStateWithLifecycle()
    val correo = estado.correoPendienteVerificacion
        ?.takeIf { it.isNotBlank() }
        ?: "tu correo"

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
                text = stringResource(R.string.verificar_correo_titulo),
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(modifier = Modifier.height(Espaciado.xl))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Column(
                    modifier = Modifier.padding(Espaciado.xl),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text(
                        text = "Enviamos un enlace a $correo. Ábrelo para activar tu cuenta MegaMarket.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Text(
                        text = "Hasta verificar el correo no se crea tu sesión ni tu usuario en Neon.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                        modifier = Modifier.padding(top = Espaciado.sm)
                    )
                    if (estado.mensajeInfo != null) {
                        Spacer(modifier = Modifier.height(Espaciado.md))
                        Text(
                            text = estado.mensajeInfo.orEmpty(),
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.bodySmall,
                            textAlign = TextAlign.Center
                        )
                    }
                    if (estado.error != null) {
                        Spacer(modifier = Modifier.height(Espaciado.md))
                        Text(
                            text = estado.error.orEmpty(),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            textAlign = TextAlign.Center
                        )
                    }
                    Spacer(modifier = Modifier.height(Espaciado.lg))
                    Button(
                        onClick = { viewModel.comprobarVerificacion() },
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
                            Text(stringResource(R.string.ya_verifique))
                        }
                    }
                    Spacer(modifier = Modifier.height(Espaciado.sm))
                    OutlinedButton(
                        onClick = { viewModel.reenviarVerificacion() },
                        enabled = !estado.cargando,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = MaterialTheme.shapes.small
                    ) {
                        Text(stringResource(R.string.reenviar_verificacion))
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
