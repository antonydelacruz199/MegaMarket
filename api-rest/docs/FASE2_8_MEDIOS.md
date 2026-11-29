# Fase 2.8 — Medios (sin Firebase)

Neon PostgreSQL es la única base de datos. Las referencias viven en `productos.imagen_key` y `entregas.foto_referencia`. **No** se usa Firebase / Firestore / Auth.

## Endpoints (conservados)

| Método | Ruta | Rol | Función |
|---|---|---|---|
| POST | `/api/medios/productos/:productoId` | ADMIN | Valida y sube; actualiza `imagen_key`; no borra la anterior |
| GET | `/api/medios/productos/:productoId` | Autenticado | Proxy/`?download=1` o metadatos de acceso |
| POST | `/api/medios/entregas/:pedidoId` | REPARTIDOR asignado | Foto en `EN_CAMINO` → `fotoReferencia` |
| GET | `/api/medios/entregas/:pedidoId` | Admin / dueño / repartidor | Lectura **privada** |

Validaciones vigentes: MIME real, extensión, tamaño, JWT/rol, pertenencia de clave al recurso, claves locales heredadas (`IMAGEN_LOCAL`).

## Almacén

| `MEDIA_STORAGE` | Adaptador | Uso |
|---|---|---|
| `memory` (omisión) | `memoryStorage` | Pruebas automatizadas de endpoints. No sobrevive a un reinicio. |
| `disk` | `diskStorage` | Disco local. Respaldo / migración de archivos antiguos. |
| `neon` | `neonStorage` | **Operativo.** Neon Object Storage (S3-compatible). |

### Neon Object Storage (`MEDIA_STORAGE=neon`)

Variables (ver `.env.example`):

- `AWS_ENDPOINT_URL_S3` — endpoint del branch (Neon Console / `neon env pull`)
- `AWS_REGION` — p. ej. `us-east-2`
- `AWS_ACCESS_KEY_ID` — `token_id` de la credencial con `storage:read` + `storage:write`
- `AWS_SECRET_ACCESS_KEY` — `s3_secret_access_key`
- `MEDIA_BUCKET_PRODUCTOS` — bucket privado (p. ej. `productos`)
- `MEDIA_BUCKET_ENTREGAS` — bucket privado (p. ej. `entregas`)

El cliente S3 usa `forcePathStyle: true` y `requestChecksumCalculation: 'WHEN_REQUIRED'` (requisito Neon / AWS SDK).

Claves lógicas en PostgreSQL (sin cambiar):

- `productos/{productoId}/{uuid}.ext`
- `entregas/{pedidoId}/{uuid}.ext`

En S3 el object key es el resto tras el prefijo (`{id}/{uuid}.ext`) dentro del bucket correspondiente. Android sigue usando `GET ...?download=1` con JWT; no recibe credenciales S3.

### Disco local (`MEDIA_STORAGE=disk`)

`MEDIA_ROOT` es obligatorio. Puede ser absoluta o relativa a `api-rest/`. Neon PostgreSQL sigue guardando solo las claves.

La subida escribe un temporal, hace `fsync` y publica con enlace duro o `rename`. `subir()` no elimina la imagen anterior.

No hay `express.static` sobre `MEDIA_ROOT`.

## Crear buckets (si aún no existen)

En el proyecto/branch con Object Storage habilitado:

```bash
neon buckets create productos
neon buckets create entregas
```

O desde Neon Console → Object storage → New bucket, acceso `private`.

No hace falta recrearlos si ya existen en `supermarket-storage` / `production`.

## Migrar fotos locales a Neon

Desde `api-rest/`, con `MEDIA_STORAGE`/AWS_* ya configurados:

```bash
npm run migrar:medios:dry
npm run migrar:medios
```

- No borra `data/media`
- No sobrescribe objetos existentes
- Solo sube archivos cuya clave coincida con una referencia vigente en PostgreSQL
- Escribe un JSON de reporte en `data/migracion-medios-*.json`

## Persistencia y Android

Las apps (`app`, `cliente`, `picker`) construyen `api/medios/productos/{id}?download=1` y descargan con el `OkHttpClient` autenticado (Coil). La clave de caché es `imagen_key`, no una URL firmada. Tras reinstalar o cambiar de dispositivo, basta con JWT + API.

## Health

`GET /api/health` reporta `database` y `mediaStorage` (nombre del adaptador activo) sin exponer credenciales.
