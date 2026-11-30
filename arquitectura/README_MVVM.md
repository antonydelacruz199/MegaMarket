# Alineación de MegaMarket con MVVM en tres capas

Esta organización toma como **referencia estructural** el documento *App Delicia: Administrador y Empleado* aportado por el usuario.

- `model/`: fuentes locales (Room, DataStore), remotas (Retrofit y DTO) y repositorios.
- `viewmodel/`: estado observable, acciones y validaciones de pantallas.
- `view/`: pantallas Jetpack Compose, navegación, tema y componentes.
- No se introduce `domain/` en este esquema de referencia.

## Módulos reales de MegaMarket

- `app/`: administrador.
- `cliente/`: cliente.
- `picker/`: picker y repartidor.
- `api-rest/`: backend Node.js, con su estructura distinta de rutas/controladores/servicios.
- `modelo/`: módulo Android compartido; no se renombra ni duplica.

## Resultado de esta rama
Solo nuevas carpetas, marcadores Kotlin y documentación. Se conservan `data/`, `di/`, `ui/`, `state/`, `viewmodel/`, `worker/` y toda la lógica y configuración existentes. Los marcadores no están conectados al código, así que **tener las carpetas no significa que la aplicación ya esté migrada a MVVM estricto**.

No se implementa ML, dashboard, Firebase ni APIs. No se alteran datos o esquemas Neon y no se despliega Render.
