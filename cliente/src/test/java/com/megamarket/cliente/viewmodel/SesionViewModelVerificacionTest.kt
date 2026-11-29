package com.megamarket.cliente.viewmodel

import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

/**
 * Regresión: si reenviarVerificacion recibe YaVerificado con cargando=true,
 * debe liberar el flag antes de invocar comprobarVerificacion; si no, la UI
 * queda bloqueada porque comprobarVerificacion retorna de inmediato.
 */
class SesionViewModelVerificacionTest {

    @Test
    fun reenviarVerificacionLiberaCargandoAntesDeComprobarCuandoYaVerificado() {
        val archivo = File("src/main/java/com/megamarket/cliente/viewmodel/SesionViewModel.kt")
        assertTrue(archivo.exists())
        val fuente = archivo.readText(Charsets.UTF_8)

        val inicio = fuente.indexOf("fun reenviarVerificacion()")
        assertTrue("No se encontró reenviarVerificacion()", inicio >= 0)
        val fin = fuente.indexOf("fun comprobarVerificacion()", inicio)
        assertTrue("No se encontró comprobarVerificacion() tras reenviar", fin > inicio)
        val bloque = fuente.substring(inicio, fin)

        assertTrue(bloque.contains("is ResultadoAccionCorreo.YaVerificado"))
        val yaVerificado = bloque.indexOf("is ResultadoAccionCorreo.YaVerificado")
        val rama = bloque.substring(yaVerificado)
        // Solo la invocación real (línea con llamada), no menciones en comentarios.
        val llamada = Regex("""(?m)^\s*comprobarVerificacion\(\)\s*$""").find(rama)
        assertTrue("YaVerificado debe invocar comprobarVerificacion()", llamada != null)
        val liberarCargando = rama.indexOf("cargando = false")
        assertTrue(
            "YaVerificado debe poner cargando=false antes de llamar comprobarVerificacion()",
            liberarCargando >= 0 && liberarCargando < (llamada?.range?.first ?: -1)
        )
    }

    @Test
    fun comprobarVerificacionIgnoraSiSigueCargando() {
        val archivo = File("src/main/java/com/megamarket/cliente/viewmodel/SesionViewModel.kt")
        val fuente = archivo.readText(Charsets.UTF_8)
        val inicio = fuente.indexOf("fun comprobarVerificacion()")
        assertTrue(inicio >= 0)
        val fin = fuente.indexOf("fun enviarRestablecimiento", inicio).let {
            if (it < 0) fuente.indexOf("fun iniciarSesionGoogle", inicio) else it
        }
        val bloque = fuente.substring(inicio, fin)
        assertTrue(bloque.contains("if (_estado.value.cargando) return"))
    }
}
