package com.megamarket.cliente.ui.screens.sesion

import android.app.Activity
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Code
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.megamarket.cliente.BuildConfig
import com.megamarket.cliente.R
import com.megamarket.cliente.data.connectivity.MENSAJE_PERMISO_RED_LOCAL
import com.megamarket.cliente.data.connectivity.PERMISO_RED_LOCAL
import com.megamarket.cliente.data.connectivity.registrarEstadoPermisoRedLocal
import com.megamarket.cliente.data.connectivity.requierePermisoRedLocal
import com.megamarket.cliente.data.connectivity.tienePermisoRedLocal
import com.megamarket.cliente.ui.components.LogoMegaMarket
import com.megamarket.cliente.ui.theme.Espaciado
import com.megamarket.cliente.ui.theme.MegaContenedorPrimario
import com.megamarket.cliente.ui.theme.MegaFondo
import com.megamarket.cliente.viewmodel.SesionViewModel

private const val TAG = "MegaMarketSesion"

private enum class AccionSocialPendiente {
    GOOGLE,
    GITHUB
}

@Composable
fun PantallaSesion(
    viewModel: SesionViewModel,
    alCrearCuenta: () -> Unit = {},
    alRecuperarContrasena: () -> Unit = {},
    alIrAVerificacion: () -> Unit = {}
) {
    val contexto = LocalContext.current
    val actividad = contexto as? Activity
    val estado by viewModel.estado.collectAsStateWithLifecycle()
    var usuario by rememberSaveable { mutableStateOf("") }
    var clave by rememberSaveable { mutableStateOf("") }
    var errorPermiso by rememberSaveable { mutableStateOf<String?>(null) }
    var credencialesPendientes by remember { mutableStateOf<Pair<String, String>?>(null) }
    var socialPendiente by remember { mutableStateOf<AccionSocialPendiente?>(null) }
    val mensajeError = errorPermiso ?: estado.error

    LaunchedEffect(estado.registroEnviado) {
        if (estado.registroEnviado) {
            viewModel.limpiarNavegacionRegistro()
            alIrAVerificacion()
        }
    }

    val launcherPermiso = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { concedido ->
        registrarEstadoPermisoRedLocal(concedido)
        val pendientes = credencialesPendientes
        val social = socialPendiente
        credencialesPendientes = null
        socialPendiente = null
        if (!concedido) {
            errorPermiso = MENSAJE_PERMISO_RED_LOCAL
            return@rememberLauncherForActivityResult
        }
        errorPermiso = null
        when {
            pendientes != null -> {
                Log.i(TAG, "Permiso red local OK; continuando login")
                viewModel.iniciarSesion(pendientes.first, pendientes.second)
            }
            social == AccionSocialPendiente.GOOGLE -> viewModel.iniciarSesionGoogle(contexto)
            social == AccionSocialPendiente.GITHUB -> {
                if (actividad != null) {
                    viewModel.iniciarSesionGitHub(actividad)
                } else {
                    errorPermiso = "No se pudo abrir el inicio de sesión con GitHub."
                }
            }
        }
    }

    fun conPermisoRedSiHaceFalta(accion: () -> Unit, social: AccionSocialPendiente? = null) {
        val baseUrl = BuildConfig.MEGAMARKET_API_BASE_URL
        if (requierePermisoRedLocal(baseUrl) && !tienePermisoRedLocal(contexto)) {
            Log.i(TAG, "Solicitando ACCESS_LOCAL_NETWORK")
            if (social != null) {
                credencialesPendientes = null
            }
            socialPendiente = social
            launcherPermiso.launch(PERMISO_RED_LOCAL)
            return
        }
        errorPermiso = null
        accion()
    }

    fun intentarIngresar(nombreUsuario: String, claveAcceso: String) {
        Log.i(TAG, "Login: baseUrl=${BuildConfig.MEGAMARKET_API_BASE_URL}")
        socialPendiente = null
        credencialesPendientes = nombreUsuario to claveAcceso
        conPermisoRedSiHaceFalta(
            accion = {
                credencialesPendientes = null
                viewModel.iniciarSesion(nombreUsuario, claveAcceso)
            }
        )
    }

    fun intentarGoogle() {
        conPermisoRedSiHaceFalta(
            accion = { viewModel.iniciarSesionGoogle(contexto) },
            social = AccionSocialPendiente.GOOGLE
        )
    }

    fun intentarGitHub() {
        if (actividad == null) {
            errorPermiso = "No se pudo abrir el inicio de sesión con GitHub."
            return
        }
        conPermisoRedSiHaceFalta(
            accion = { viewModel.iniciarSesionGitHub(actividad) },
            social = AccionSocialPendiente.GITHUB
        )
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
            LogoMegaMarket(tamano = 88.dp)
            Spacer(modifier = Modifier.height(Espaciado.md))
            Text(
                text = "MegaMarket Express",
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary
            )
            Text(
                text = "Ingresa para comprar en tu barrio",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )
            Spacer(modifier = Modifier.height(Espaciado.xl))
            Card(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
            ) {
                Column(modifier = Modifier.padding(Espaciado.xl)) {
                    Text(
                        text = "Bienvenido",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        text = "Usa tu usuario tradicional o tu correo Firebase",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(top = Espaciado.xs, bottom = Espaciado.lg)
                    )
                    OutlinedTextField(
                        value = usuario,
                        onValueChange = {
                            usuario = it
                            errorPermiso = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.usuario)) },
                        singleLine = true,
                        enabled = !estado.cargando,
                        shape = MaterialTheme.shapes.small,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Text),
                        isError = mensajeError != null,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            cursorColor = MaterialTheme.colorScheme.primary
                        )
                    )
                    Spacer(modifier = Modifier.height(Espaciado.md))
                    OutlinedTextField(
                        value = clave,
                        onValueChange = {
                            clave = it
                            errorPermiso = null
                        },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text(stringResource(R.string.contrasena)) },
                        singleLine = true,
                        enabled = !estado.cargando,
                        shape = MaterialTheme.shapes.small,
                        visualTransformation = PasswordVisualTransformation(),
                        isError = mensajeError != null,
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = MaterialTheme.colorScheme.primary,
                            cursorColor = MaterialTheme.colorScheme.primary
                        )
                    )
                    if (mensajeError != null) {
                        Spacer(modifier = Modifier.height(Espaciado.sm))
                        Text(
                            text = mensajeError.orEmpty(),
                            color = MaterialTheme.colorScheme.error,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    Spacer(modifier = Modifier.height(Espaciado.lg))
                    Button(
                        onClick = { intentarIngresar(usuario, clave) },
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
                                text = stringResource(R.string.iniciar_sesion),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                    TextButton(
                        onClick = alRecuperarContrasena,
                        enabled = !estado.cargando,
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(stringResource(R.string.olvide_contrasena))
                    }
                    OutlinedButton(
                        onClick = alCrearCuenta,
                        enabled = !estado.cargando,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = MaterialTheme.shapes.small,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
                    ) {
                        Text(
                            text = stringResource(R.string.crear_cuenta),
                            style = MaterialTheme.typography.labelLarge
                        )
                    }

                    Spacer(modifier = Modifier.height(Espaciado.lg))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        HorizontalDivider(modifier = Modifier.weight(1f))
                        Text(
                            text = stringResource(R.string.o_continua_con),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(horizontal = Espaciado.sm)
                        )
                        HorizontalDivider(modifier = Modifier.weight(1f))
                    }
                    Spacer(modifier = Modifier.height(Espaciado.md))

                    OutlinedButton(
                        onClick = { intentarGoogle() },
                        enabled = !estado.cargando,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = MaterialTheme.shapes.small,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.onSurface
                        )
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            TextoMarcaGoogle()
                            Spacer(modifier = Modifier.width(Espaciado.sm))
                            Text(
                                text = stringResource(R.string.continuar_con_google),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                    Spacer(modifier = Modifier.height(Espaciado.sm))
                    OutlinedButton(
                        onClick = { intentarGitHub() },
                        enabled = !estado.cargando,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = MaterialTheme.shapes.small,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.onSurface
                        )
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = Icons.Filled.Code,
                                contentDescription = null,
                                modifier = Modifier.size(20.dp)
                            )
                            Spacer(modifier = Modifier.width(Espaciado.sm))
                            Text(
                                text = stringResource(R.string.continuar_con_github),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TextoMarcaGoogle() {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(text = "G", color = Color(0xFF4285F4), fontWeight = FontWeight.Bold)
        Text(text = "o", color = Color(0xFFEA4335), fontWeight = FontWeight.Bold)
        Text(text = "o", color = Color(0xFFFBBC05), fontWeight = FontWeight.Bold)
        Text(text = "g", color = Color(0xFF4285F4), fontWeight = FontWeight.Bold)
        Text(text = "l", color = Color(0xFF34A853), fontWeight = FontWeight.Bold)
        Text(text = "e", color = Color(0xFFEA4335), fontWeight = FontWeight.Bold)
    }
}
