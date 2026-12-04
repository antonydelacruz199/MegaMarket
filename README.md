# MegaMarket · Aplicación Administrador

Repositorio de la aplicación Android para administración de MegaMarket.

## Módulos Gradle

- `app/`: aplicación del administrador (Kotlin + Jetpack Compose).
- `modelo/`: modelos y utilidades Android compartidas que requiere `app/`.

## Construcción

Requiere Android SDK y el entorno JDK compatible con las versiones de Gradle del proyecto. Configurar `local.properties` localmente, sin subir secretos.

```powershell
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:testDebugUnitTest
```

## Organización del proyecto original

El repositorio completo anterior a la separación se conserva en la rama [`respaldo/megamarket-completo`](https://github.com/antonydelacruz199/MegaMarket/tree/respaldo/megamarket-completo).

La API REST debe mantenerse en su repositorio independiente; mientras se ajusta Render, la rama [`deploy/api-rest-legacy`](https://github.com/antonydelacruz199/MegaMarket/tree/deploy/api-rest-legacy) conserva la estructura previa con `api-rest/`.

Repositorios de destino:

- Cliente: https://github.com/antonydelacruz199/app_cliente
- Picker y repartidor: https://github.com/antonydelacruz199/app_picker_delivery
- API REST: https://github.com/antonydelacruz199/api_rest_supermarket

La rama `main` conserva únicamente la app Android administrador y sus dependencias de compilación.
