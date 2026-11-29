package com.megamarket.cliente.data.repository

import com.megamarket.cliente.data.remote.BilleteraSaldoResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import retrofit2.Response

class BilleteraRepositoryTest {

    private fun repositorio(api: ApiPagosFake) =
        BilleteraRepository(api = api, usuarioRemotoId = { "cliente-1" }, io = Dispatchers.Unconfined)

    @Test
    fun cargaSaldoYMovimientos() = runBlocking {
        val exito = repositorio(ApiPagosFake()).cargar() as ResultadoPagos.Exito
        assertEquals(8_500L, exito.valor.billetera.cuenta.saldoCentimos)
        assertEquals(10_000L, exito.valor.billetera.saldoInicialCentimos)
        assertEquals(1, exito.valor.billetera.movimientos.size)
        val mov = exito.valor.billetera.movimientos.single()
        assertEquals("COBRO_PEDIDO", mov.tipo)
        assertFalse(mov.esCredito)
        assertEquals(-1_500L, mov.montoConSigno)
        assertEquals(8_500L, mov.saldoPosteriorCentimos)
    }

    @Test
    fun movimientoCreditoSumaAlSaldo() = runBlocking {
        val api = ApiPagosFake()
        val original = (api.movimientos.body()!!)
        api.movimientos = Response.success(
            original.copy(movimientos = original.movimientos!!.map { it.copy(sentido = "CREDITO") })
        )
        val exito = repositorio(api).listarMovimientos() as ResultadoPagos.Exito
        val mov = exito.valor.billetera.movimientos.single()
        assertTrue(mov.esCredito)
        assertEquals(1_500L, mov.montoConSigno)
    }

    @Test
    fun saldoSinCuentaEsRespuestaInvalida() = runBlocking {
        val api = ApiPagosFake()
        api.saldo = Response.success(BilleteraSaldoResponse(cuenta = null))
        val error = repositorio(api).obtenerSaldo() as ResultadoPagos.Error
        assertEquals(TipoErrorSustitucion.SERVIDOR, error.tipo)
    }

    @Test
    fun sinSesionDevuelveError() = runBlocking {
        val error = BilleteraRepository(
            api = ApiPagosFake(),
            usuarioRemotoId = { null },
            io = Dispatchers.Unconfined
        ).cargar() as ResultadoPagos.Error
        assertEquals(TipoErrorSustitucion.SESION, error.tipo)
    }
}
