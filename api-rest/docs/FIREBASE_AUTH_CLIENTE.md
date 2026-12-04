# Firebase Authentication — Cliente MegaMarket

Autenticación Firebase (Google, GitHub y correo/contraseña) exclusiva de la app Android **cliente** (`com.megamarket.cliente`).  
La fuente de verdad de usuarios, roles y negocio sigue siendo **Neon PostgreSQL**.

## Arquitectura

```text
Cliente Android
  ├─ Credential Manager / OAuthProvider / Email+Password → Firebase Authentication
  ├─ (correo) createUser → sendEmailVerification → solo tras isEmailVerified
  ├─ Firebase ID Token
  └─ POST /api/auth/firebase
        ↓
API REST (Node.js + Express)
  ├─ Firebase Admin SDK (verifyIdToken + checkRevoked)
  ├─ Proveedores: google.com | github.com | password
  ├─ usuarios_firebase (firebase_uid → usuarios.id)
  ├─ usuarios (rol CLIENTE, clave_hash NULL para Firebase)
  └─ JWT MegaMarket (igual que login tradicional)
        ↓
Módulos protegidos (catálogo, carrito, pedidos, pagos, …)
```

Regla clave: **un Firebase ID Token válido nunca autoriza por sí solo** los endpoints de negocio.  
Solo el **JWT MegaMarket** emitido tras verificar Neon concede acceso.  
Las contraseñas de Firebase **no** se guardan en Neon ni en Room.

## Google Sign-In

1. El usuario pulsa **Continuar con Google**.
2. Credential Manager muestra el selector de cuentas.
3. Se obtiene un Google ID Token.
4. `FirebaseAuth.signInWithCredential(GoogleAuthProvider…)` valida la identidad.
5. Se obtiene el **Firebase ID Token**.
6. Android llama `POST /api/auth/firebase` con `{ "idToken": "..." }`.
7. Si la API responde 200, se guarda el JWT y se abre la pantalla principal.

Cancelación del selector, ausencia de cuentas o fallos de Play Services se muestran en español y no bloquean la UI.

### Client ID Web

Credential Manager requiere el **Client ID tipo Web** de Firebase/Google Cloud:

```properties
# local.properties (no versionar)
MEGAMARKET_GOOGLE_WEB_CLIENT_ID=xxxxx.apps.googleusercontent.com
```

Si `cliente/google-services.json` aún tiene `"oauth_client": []`, descarga de nuevo el archivo desde la consola Firebase tras registrar la huella SHA-1 del keystore debug (también usado en release de este proyecto) y el cliente OAuth Web. **No regenerar proyectos**; solo completar OAuth del existente.

## GitHub OAuth

1. El usuario pulsa **Continuar con GitHub**.
2. `OAuthProvider.newBuilder("github.com")` con scope `user:email`.
3. Firebase abre el flujo OAuth; al volver se resuelve `pendingAuthResult` si la Activity se recreó.
4. Se obtiene el Firebase ID Token y se envía a la API.

El Client Secret de GitHub permanece solo en la configuración de Firebase Console.  
No se almacena en Android ni en el repositorio.

Si GitHub no aporta un correo público/verificado, el **registro** de un cliente nuevo falla con un error explícito (`CORREO_NO_DISPONIBLE`). No se inventan correos.

En el **primer acceso** se crea `usuarios` + `usuarios_firebase`. En accesos posteriores se reutiliza el mismo UUID Neon sin duplicar.

El Client ID y Client Secret de GitHub viven **solo** en Firebase Console.

## Correo y contraseña (Firebase Email/Password)

1. En la pantalla de sesión, **Crear cuenta**.
2. Formulario: nombre completo, correo, contraseña y confirmación.
3. `FirebaseAuth.createUserWithEmailAndPassword()` + `updateProfile(displayName)` + `sendEmailVerification()`.
4. Pantalla de confirmación: reenviar correo y **Ya verifiqué**.
5. **No** se llama a `POST /api/auth/firebase` ni se crea fila en Neon hasta `email_verified === true`.
6. Tras verificar: `getIdToken(true)` → `POST /api/auth/firebase` (proveedor `password`).
7. Inicio de sesión: si el campo usuario parece un correo, se usa `signInWithEmailAndPassword()`; si no, login tradicional Neon.
8. **Olvidé mi contraseña**: `sendPasswordResetEmail()` (Firebase).

Códigos relevantes: `CORREO_NO_VERIFICADO` (password sin verificar), `CORREO_NO_DISPONIBLE`, `CUENTA_EXISTENTE_NO_VINCULADA` (sin auto-vínculo por correo).

## Firebase Admin SDK

Servicio: `api-rest/src/services/firebaseAdmin.js`

- Lee `FIREBASE_PROJECT_ID`.
- Resuelve `GOOGLE_APPLICATION_CREDENTIALS` **en absoluto respecto a `api-rest/`** (no depende del cwd).
- Inicializa Admin una sola vez.
- `verifyIdToken(token, checkRevoked=true)`.
- Rechaza `aud` distinto del proyecto configurado.
- Clasifica errores: expirado, revocado, deshabilitado, inválido.

Cuenta de servicio: `api-rest/secrets/firebase-admin.json` (gitignored vía `/secrets`).

## Endpoint `POST /api/auth/firebase`

**Body**

```json
{
  "idToken": "FIREBASE_ID_TOKEN"
}
```

**Proceso**

1. Validar presencia de `idToken`.
2. Verificar con Firebase Admin (firma, proyecto, expiración, revocación).
3. Comprobar proveedor `google.com`, `github.com` o `password`.
4. Buscar `usuarios_firebase` por `firebase_uid`.
5. Si existe → cargar `usuarios` (no eliminado, rol `CLIENTE`).
6. Si no existe → registro seguro solo con correo verificado (`email_verified`); `clave_hash = NULL`.
7. Emitir JWT MegaMarket (mismo contrato que `POST /api/auth/login`).
8. Roles ADMINISTRADOR / PICKER / REPARTIDOR → `403` / `ROL_NO_AUTORIZADO`.

**Respuesta 200** (contrato existente)

```json
{
  "accessToken": "JWT_MEGA_MARKET",
  "tokenType": "Bearer",
  "expiresAt": "2026-12-01T00:00:00.000Z",
  "usuario": {
    "id": "UUID_NEON",
    "nombre": "Nombre",
    "usuario": "usuario_generado",
    "correo": "correo@ejemplo.com",
    "rol": "CLIENTE",
    "version": 1
  }
}
```

Códigos frecuentes: `400` token/correo ausente, `401` token inválido/expirado/revocado, `403` proveedor/rol/usuario eliminado, `409` cuenta existente no vinculada.

## Relación Firebase UID ↔ UUID Neon

| Tabla | Campo | Rol |
|-------|-------|-----|
| `usuarios` | `id` (UUID) | Identificador principal MegaMarket |
| `usuarios_firebase` | `firebase_uid` | PK de identidad Firebase |
| `usuarios_firebase` | `usuario_id` | FK única → `usuarios.id` |

Google y GitHub pueden enlazarse a la misma cuenta Firebase (mismo UID).  
Un UID Firebase no se vincula a dos usuarios Neon.

## Registro de clientes nuevos

En transacción PostgreSQL:

1. Confirmar que el UID no está vinculado.
2. Exigir correo verificado del token.
3. Si ya existe un `usuarios.correo` activo **sin** vinculación → **no** asociar; responder `CUENTA_EXISTENTE_NO_VINCULADA`.
4. Insertar `usuarios` con `rol='CLIENTE'`, `clave_hash=NULL`, usuario único.
5. Insertar fila en `usuarios_firebase`.
6. Emitir JWT.

Conflictos de unicidad (`23505`) se reintentan como lectura del vínculo existente (idempotencia).

## Vinculación de cuentas existentes

`POST /api/auth/firebase/vincular`  
Requiere `Authorization: Bearer <JWT MegaMarket>` + `{ "idToken": "..." }`.

- Verifica JWT y Firebase ID Token.
- Solo rol `CLIENTE`.
- Rechaza UID ya usado por otro usuario.
- Conserva el UUID Neon, pedidos, carrito y billetera.

No hay vinculación automática por coincidencia de correo.

## JWT MegaMarket

- Misma emisión que el login tradicional (`emitirRespuestaSesion`).
- Payload: `{ id, usuario, rol }`, expiración 24 h.
- `verificarToken` / `verificarRol` **no** cambian: siguen validando JWT propio.
- Firebase no sustituye al middleware de los módulos.

## Login tradicional y `clave_hash` NULL

`POST /api/auth/login` se conserva.

- Si `clave_hash` es `NULL` o vacío → `401 Credenciales incorrectas` (sin 500, sin enumeración).
- Hash válido → `bcrypt.compare` como antes.
- Admin / picker / repartidor no usan Firebase.

## Seguridad

- Firebase solo en módulo `cliente/`.
- Proveedores: Google y GitHub únicamente.
- Roles siempre desde Neon.
- Autorregistro solo `CLIENTE`.
- Sin secretos en código Android ni documentación.
- `api-rest/secrets/` y `.env` ignorados por Git.
- Sin contraseñas falsas para cuentas sociales.
- Offline tradicional conservado; **no** hay login Firebase offline.

## Configuración de desarrollo

### Backend (`api-rest/.env`)

```dotenv
FIREBASE_PROJECT_ID=<project_id de la cuenta de servicio>
GOOGLE_APPLICATION_CREDENTIALS=./secrets/firebase-admin.json
JWT_SECRET=<secreto existente>
DATABASE_URL=<Neon>
PORT=8020
```

El `FIREBASE_PROJECT_ID` debe coincidir con el `project_id` de `secrets/firebase-admin.json` y de `cliente/google-services.json` (en este repo: `supermarket-7eabd`).

### Android (`local.properties`)

```properties
MEGAMARKET_API_BASE_URL=http://10.0.2.2:8020/
MEGAMARKET_GOOGLE_WEB_CLIENT_ID=<client-id-web>.apps.googleusercontent.com
```

## Pruebas

```bash
cd api-rest
npm test
```

Incluye `test/firebase-auth.test.js` (token inválido/expirado/revocado, proveedores, correo verificado/no verificado, GitHub nuevo/reuso/sin correo, vinculación, `clave_hash` NULL, login tradicional).

```powershell
.\gradlew.bat :cliente:assembleDebug
.\gradlew.bat :cliente:testDebugUnitTest
```

OAuth real Google/GitHub, verificación de correo y restablecimiento: prueba manual en emulador/dispositivo con Play Services y plantillas de correo Firebase habilitadas.

## Render (futuro)

1. Subir la cuenta de servicio como secreto / archivo montado, o usar ADC.
2. Definir `FIREBASE_PROJECT_ID` y, si aplica, `GOOGLE_APPLICATION_CREDENTIALS`.
3. No desplegar `.env` ni JSON de servicio en el repositorio.
4. Verificar que el hostname de la API sea el configurado en la app cliente (release).

## SQL ya aplicado en Neon (no reejecutar)

```sql
ALTER TABLE public.usuarios
ALTER COLUMN clave_hash DROP NOT NULL;

CREATE TABLE public.usuarios_firebase (
    firebase_uid VARCHAR(128) PRIMARY KEY,
    usuario_id UUID NOT NULL UNIQUE,
    created_at TIMESTAMPTZ NOT NULL DEFAULT NOW(),
    CONSTRAINT fk_usuarios_firebase
        FOREIGN KEY (usuario_id) REFERENCES public.usuarios(id) ON DELETE RESTRICT
);
```

## Correo electrónico y contraseña (cliente)

Firebase Console → Authentication → Sign-in method → habilitar **Email/Password** (sin activar Email link si no se utiliza).

- Android crea el usuario con `createUserWithEmailAndPassword`, registra el nombre en el perfil Firebase y solicita `sendEmailVerification()`.
- **No** se llama a Neon ni se emite JWT MegaMarket durante el registro sin verificar.
- Se verifica el correo mediante `FirebaseUser.reload()` y se fuerza `getIdToken(true)` antes de llamar a la API.
- `POST /api/auth/firebase` acepta `sign_in_provider=password` **solo con** `email_verified=true`, incluso para UID vinculados previamente.
- La API usa el mismo registro transaccional y las mismas reglas de conflictos, y siempre asigna rol `CLIENTE`.
- Recuperación: `FirebaseAuth.sendPasswordResetEmail`; ninguna contraseña queda almacenada en Neon.
- Google y GitHub mantienen el flujo actual sin modificaciones.

### Pruebas manuales recomendadas

1. Alta con correo nuevo: llega email, antes de verificar no existe `usuarios_firebase` en Neon.
2. Intentar ingreso con correo sin verificar: denegado; `CORREO_NO_VERIFICADO` en backend.
3. Verificar email, volver y pulsar «Comprobar verificación»: acceso y único cliente creado en Neon.
4. Cerrar sesión y volver a ingresar con correo/password.
5. Probar recuperación de contraseña, correos ya utilizados y reenvío de enlace.
6. Regresión: Google, GitHub, credenciales tradicionales y rol administrador/picker/repartidor.
