package com.megamarket.cliente.data.remote

import com.google.gson.annotations.SerializedName

data class LoginRequest(
    val usuario: String,
    val clave: String,
    val deviceName: String
)

data class LoginFirebaseRequest(
    val idToken: String
)

data class LoginResponse(
    val accessToken: String,
    val tokenType: String,
    val expiresAt: String?,
    val usuario: UsuarioApiDto
)

data class UsuarioApiDto(
    val id: String,
    val nombre: String,
    val usuario: String,
    val correo: String,
    val rol: String,
    val version: Long?
)

data class ErrorApiDto(
    val error: String? = null,
    val codigo: String? = null,
    val sustitucion: SustitucionDto? = null,
    val sustitucionId: String? = null
)

data class CategoriasResponse(
    val categorias: List<CategoriaApiDto>
)

data class CategoriaApiDto(
    val id: String,
    val nombre: String,
    val version: Long?,
    val createdAt: String?,
    val updatedAt: String?
)

data class ProductosResponse(
    val productos: List<ProductoApiDto>,
    val pagina: Int? = null,
    val limite: Int? = null,
    val total: Int? = null,
    val hayMas: Boolean? = null
)

data class ProductoApiDto(
    val id: String,
    val nombre: String,
    val marca: String,
    val descripcion: String?,
    val categoriaId: String,
    val precioCentimos: Long,
    val precioOfertaCentimos: Long?,
    val stock: Int,
    val reservas: List<ReservaApiDto>? = null,
    val imagenKey: String?,
    val esOferta: Boolean,
    val activo: Boolean,
    val codigoBarras: String? = null,
    val pasillo: String? = null,
    val version: Long?,
    val createdAt: String?,
    val updatedAt: String?
)

data class CrearPedidoRequest(
    val clientUuid: String,
    val contratoVersion: Int = 2,
    val direccion: DireccionPedidoRequest,
    val items: List<ItemPedidoRequest>,
    val franjaEntregaId: String? = null,
    val modalidadPago: String? = null
)

data class ListaFranjasResponse(
    val franjas: List<FranjaApiDto>? = null,
    val error: String? = null
)

data class FranjaResponse(
    val franja: FranjaApiDto? = null,
    val error: String? = null
)

/** Contrato GET /api/franjas — campos reales del servidor (`mapearFranja`). */
data class FranjaApiDto(
    val id: String? = null,
    val fecha: String? = null,
    val horaInicio: String? = null,
    val horaFin: String? = null,
    val capacidad: Int? = null,
    val ocupados: Int? = null,
    val cupoRestante: Int? = null,
    val activa: Boolean? = null,
    val horarioPasado: Boolean? = null,
    val createdAt: String? = null
)

data class DireccionPedidoRequest(
    val departamento: String,
    val provincia: String,
    val distrito: String,
    val direccion: String,
    val telefono: String
)

data class ItemPedidoRequest(
    val productoId: String,
    val cantidad: Int,
    val precioEsperadoCentimos: Long = 0
)

data class CrearPedidoResponse(
    val idempotente: Boolean?,
    val pedido: PedidoApiDto?,
    val detalles: List<DetallePedidoApiDto>? = null
)

data class TransicionPedidoRequest(
    val estado: String
)

data class PedidoApiDto(
    val id: String?,
    @SerializedName("client_uuid") val clientUuid: String?,
    @SerializedName("cliente_id") val clienteId: String?,
    @SerializedName("total_centimos") val totalCentimos: Long?,
    val estado: String?,
    val version: Long?,
    val fecha: String?,
    @SerializedName("franja_entrega_id") val franjaEntregaId: String? = null
)

data class ReservaApiDto(val carritoId: String, val cantidad: Int)
data class ReservaRequest(val revision: Long, val items: List<ItemPedidoRequest>)
data class ReservaResponse(val revision: Long)

data class DetallePedidoApiDto(
    @SerializedName("producto_id") val productoId: String,
    @SerializedName("precio_unitario_centimos") val precioUnitarioCentimos: Long,
    @SerializedName("subtotal_centimos") val subtotalCentimos: Long,
    val cantidad: Int
)
