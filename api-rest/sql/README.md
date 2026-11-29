# Organización de SQL de MegaMarket

- `001_esquema_inicial.sql` a `007_abastecimiento.sql`: scripts históricos existentes; no se han modificado.
- `bootstrap/`: **plantillas no ejecutables** de la arquitectura solicitada.
- `bootstrap/00_limpiar_version_anterior.sql`: marcador exclusivo para una posible base de pruebas; nunca ejecutar contra la base productiva.
- La secuencia histórica de scripts todavía debe conciliarse con el esquema real de Neon antes de crear una base nueva.

En esta fase no se ejecutó ningún SQL, no se alteró `public` y no se crearon esquemas `dw` ni `ml`.
