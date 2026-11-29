package com.megamarket.cliente.data.repository

import com.megamarket.cliente.data.remote.ApiClient
import com.megamarket.cliente.data.remote.LoginFirebaseRequest
import com.sun.net.httpserver.HttpServer
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File
import java.net.InetSocketAddress

/**
 * Pruebas automatizadas del puente Firebase → API MegaMarket.
 * El OAuth real de Google/GitHub requiere emulador/dispositivo (prueba manual).
 */
class SesionFirebaseRepositoryTest {

    @Test
    fun interceptorNoAdjuntaBearerEnLoginFirebase() = runBlocking {
        val server = HttpServer.create(InetSocketAddress("127.0.0.1", 0), 0)
        var authorization: String? = "sentinel"
        server.createContext("/api/auth/firebase") { exchange ->
            authorization = exchange.requestHeaders.getFirst("Authorization")
            exchange.requestBody.close()
            val bytes =
                """{"accessToken":"jwt","tokenType":"Bearer","expiresAt":null,"usuario":{"id":"1","nombre":"A","usuario":"a","correo":"a@b.com","rol":"CLIENTE","version":1}}"""
                    .toByteArray()
            exchange.sendResponseHeaders(200, bytes.size.toLong())
            exchange.responseBody.use { it.write(bytes) }
        }
        server.start()
        try {
            val api = ApiClient(
                baseUrl = "http://127.0.0.1:${server.address.port}/",
                tokenProvider = { "token-activo" },
                ownerProvider = { "uuid" },
                tokenForOwner = { "token-activo" }
            ).crear()
            val respuesta = api.loginFirebase(LoginFirebaseRequest("firebase-id-token"))
            assertTrue(respuesta.isSuccessful)
            assertNull(authorization)
        } finally {
            server.stop(0)
        }
    }

    @Test
    fun sesionRepositoryContieneFlujoSocialSinHashNiOfflineFirebase() {
        val archivo = File("src/main/java/com/megamarket/cliente/data/repository/SesionRepository.kt")
        assertTrue(archivo.exists())
        val fuente = archivo.readText(Charsets.UTF_8)
        assertTrue(fuente.contains("iniciarSesionFirebase"))
        assertTrue(fuente.contains("guardarPerfilLocalSocial"))
        assertTrue(fuente.contains("claveHash = null"))
        assertTrue(fuente.contains("Se requiere conexión a Internet para continuar con Google o GitHub"))
        assertTrue(fuente.contains("cerrarSesionFirebase"))
        assertFalse(fuente.contains("ClaveAcceso.generar(\"social\")"))
        assertFalse(fuente.contains("ClaveAcceso.generar(\"firebase\")"))
    }

    @Test
    fun authSocialUsaCredentialManagerYGitHubOAuth() {
        val archivo = File("src/main/java/com/megamarket/cliente/data/auth/AuthSocialCliente.kt")
        assertTrue(archivo.exists())
        val fuente = archivo.readText(Charsets.UTF_8)
        assertTrue(fuente.contains("GetGoogleIdOption"))
        assertTrue(fuente.contains("OAuthProvider.newBuilder(\"github.com\")"))
        assertTrue(fuente.contains("user:email"))
        assertTrue(fuente.contains("pendingAuthResult"))
        assertTrue(fuente.contains("ResultadoAuthSocial.Cancelado"))
    }

    @Test
    fun pantallaSesionExponeGoogleYGitHub() {
        val archivo = File("src/main/java/com/megamarket/cliente/ui/screens/sesion/PantallaSesion.kt")
        assertTrue(archivo.exists())
        val fuente = archivo.readText(Charsets.UTF_8)
        assertTrue(fuente.contains("continuar_con_google"))
        assertTrue(fuente.contains("continuar_con_github"))
        assertTrue(fuente.contains("o_continua_con"))
        assertFalse(fuente.contains("Facebook"))
    }
}
