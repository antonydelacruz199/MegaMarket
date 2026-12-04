# MegaMarket · Administrador Android

Este repositorio contiene la aplicación Android de administración y, **temporalmente**, el backend Node.js necesario para que el servicio de Render continúe desplegándose.

## Componentes actuales en `main`

- `app/`: aplicación del administrador.
- `modelo/`: modelos y utilidades Android compartidos.
- `api-rest/`: copia operativa del backend que Render todavía construye desde este repositorio (`rootDir: api-rest/`).
- `gradle/`, `build.gradle.kts`, `settings.gradle.kts`, `gradlew`, `gradlew.bat`: compilación Android.

El módulo Android `settings.gradle.kts` incluye únicamente `:app` y `:modelo`.

## Compilar Android

```powershell
.\gradlew.bat :app:assembleDebug
.\gradlew.bat :app:testDebugUnitTest
```

## Ejecutar API localmente

```powershell
cd api-rest
npm ci
npm test
npm start
```

## Render: importante

El servicio `megamarket-api` está configurado con:

- Repository: `antonydelacruz199/MegaMarket`
- Branch: `main`
- Root Directory: `api-rest/`
- Build: `npm ci`
- Start: `npm start`

**No quitar `api-rest/` de `main` antes de cambiar el repositorio o la rama de Render.**
El destino independiente previsto para la API es https://github.com/antonydelacruz199/api_rest_supermarket.

La aplicación cliente y la app picker/delivery se mantienen fuera de esta rama. El proyecto completo previo a la separación sigue disponible en `respaldo/megamarket-completo`.
