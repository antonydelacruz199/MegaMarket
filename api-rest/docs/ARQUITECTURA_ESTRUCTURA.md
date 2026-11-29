# Estructura objetivo de api-rest — fase de organización

## Alcance

Este cambio crea únicamente carpetas y archivos de referencia para alinear el proyecto a la estructura académica solicitada.
**No refactoriza lógica, no modifica endpoints, no cambia autenticación, no ejecuta SQL, no configura Neon y no despliega en Render.**

## Archivos en uso (sin cambios)

- `src/server.js`: punto de entrada, Express, rutas, errores, escucha y jobs.
- `src/database.js`: pool PostgreSQL actual.
- `src/routes/*.routes.js`: rutas activas con middleware por rol.
- `src/middleware/`: autenticación, autorización y upload actuales.
- `src/controllers/`: controladores operativos.
- `src/pedidosEstados.js`, `src/abastecimiento.js`, `src/picking.js`, `src/billetera.js`: reglas compartidas ya existentes.
- `sql/001_esquema_inicial.sql` a `sql/007_abastecimiento.sql`: scripts históricos.

## Carpetas nuevas (preparación, no conectadas al servidor)

| Carpeta o archivo | Responsabilidad futura |
| --- | --- |
| `src/app.js` | Construir Express, middlewares, rutas y errores sin abrir puerto |
| `src/config/` | Configuración de conexión PostgreSQL y variables |
| `src/routes/index.js` | Mapa completo de endpoints y permisos |
| `src/middlewares/` | Middleware HTTP común |
| `src/controllers/analitica.controller.js` | Controlador de indicadores del dashboard |
| `src/controllers/ml.controller.js` | Controlador de predicciones |
| `src/services/` | Reglas de negocio y orquestación |
| `src/repositories/` | Persistencia SQL desacoplada |
| `src/utils/` | Validaciones, errores y paginación |
| `sql/bootstrap/` | Guiones estructurales para una futura base desde cero |

## Fase posterior (fuera de este commit)

1. Migrar `server.js` a `app.js` y `routes/index.js` con pruebas de regresión.
2. Mover middleware, pool y reglas a sus ubicaciones definitivas.
3. Crear repositorios para consultas SQL; mantener transacciones e idempotencia.
4. Conciliar los scripts SQL con las tablas productivas y diseñar `dw` y `ml`.
5. Diseñar endpoints analíticos y dashboard, sin depender de esta estructura vacía.

## Precauciones

- No importar archivos de andamiaje como si fueran servicios ya implementados.
- No borrar archivos originales antes de migrar las dependencias y ejecutar las pruebas.
- No modificar `rootDir=api-rest`, `npm ci` o `npm start` del servicio actual.
- Mantener el código y recursos de producción existentes intactos.
