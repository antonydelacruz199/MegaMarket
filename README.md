# MegaMarket · API REST

Este repositorio mantiene exclusivamente el backend de MegaMarket para el servicio **megamarket-api** en Render.

## Estructura

```text
MegaMarket/
├── api-rest/
│   ├── src/
│   ├── sql/
│   ├── test/
│   ├── docs/
│   ├── scripts/
│   ├── package.json
│   └── package-lock.json
└── README.md
```

## Despliegue en Render

- Repositorio: `antonydelacruz199/MegaMarket`
- Rama: `main`
- Root Directory: `api-rest/`
- Build Command: `npm ci`
- Start Command: `npm start`

**Mantener `api-rest/` dentro de la raíz del repositorio mientras Render use `api-rest/` como Root Directory.**

## Ejecución local

```powershell
cd api-rest
npm ci
npm test
npm start
```

Configurar las variables de entorno siguiendo `api-rest/.env.example`. No versionar credenciales.

## Repositorios Android

- Administrador: se separará de este repositorio.
- Cliente: https://github.com/antonydelacruz199/app_cliente
- Picker y repartidor: https://github.com/antonydelacruz199/app_picker_delivery

El estado previo a esta separación permanece en la historia de Git y en la rama `respaldo/megamarket-completo`.
