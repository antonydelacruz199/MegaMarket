package com.megamarket.cliente.data.local

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class Migracion1011Test {

    @Test
    fun migracion_10_11_haceClaveHashNullableParaCuentasSociales() {
        val archivo = File("src/main/java/com/megamarket/cliente/data/local/AppDatabase.kt")
        assertTrue(archivo.exists())
        val fuente = archivo.readText(Charsets.UTF_8)
        assertTrue(fuente.contains("version = 11"))
        assertTrue(fuente.contains("MIGRACION_10_11"))
        assertTrue(fuente.contains("`claveHash` TEXT)"))
        assertTrue(fuente.contains("clientes_nuevo"))
        assertFalse(fuente.contains("fallbackToDestructiveMigrationFrom(true, 10)"))
    }
}
