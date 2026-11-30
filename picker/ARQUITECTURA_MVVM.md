# Organización MVVM de MegaMarket · Picker y repartidor

Referencia: `README.md` de App Delicia proporcionado por el usuario.

## Objetivo
Estructura académica de tres capas: `model/`, `viewmodel/` y `view/`.
En esta rama se han creado **solo archivos y directorios de preparación**, sin lógica activa.

## Estado y correspondencias

| Estructura vigente (sin modificar) | Referencia futura |
| --- | --- |
| `data/local/` | `model/local/` |
| `data/remote/` | `model/remote/` |
| `data/repository/` | `model/repository/` |
| `di/AppContainer.kt` | `model/AppContainer.kt` |
| `worker/` | `model/SyncWorker.kt` |
| `viewmodel/` y `state/` | `viewmodel/` con subcarpetas por pantalla y rol |
| `ui/navigation/` | `view/navigation/` |
| `ui/theme/` | `view/theme/` |
| `ui/components/` | `view/components/` |
| `ui/screens/` | `view/<rol>/`, `view/login/`, `view/splash/` |

## Restricciones
- Los marcadores Kotlin tienen únicamente `package` y comentarios: no declaran clases ni agregan lógica.
- No renombrar ni mover archivos operativos hasta migrar `package`, `import`, referencias Gradle, AndroidManifest y tests conjuntamente.
- No modificar Firebase, JWT, API, endpoints, Neon, SQL, Render, repositorios ni modelos de negocio actuales.
- `MainActivity.kt`, `MegaMarket*Application.kt` y `modelo/` compartido permanecen en sus ubicaciones.
- Los nombres de las pantallas son propios de MegaMarket, no de Pastelería Delicia.

## Siguiente fase (NO realizada)
Con pruebas de regresión, migrar clases y rutas por módulo; solo entonces retirar los paquetes anteriores.
