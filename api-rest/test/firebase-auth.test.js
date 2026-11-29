const { test, describe, mock, beforeEach, afterEach } = require('node:test');
const assert = require('node:assert/strict');
const { DatabaseSync } = require('node:sqlite');
const vm = require('node:vm');
const fs = require('node:fs');
const path = require('node:path');
const { createRequire } = require('node:module');
const jwt = require('jsonwebtoken');
const bcrypt = require('bcryptjs');

const UID_A = 'firebase-uid-google-001';
const UID_B = 'firebase-uid-github-002';
const USER_A = '123e4567-e89b-42d3-a456-426614174101';
const USER_B = '123e4567-e89b-42d3-a456-426614174102';
const USER_ADMIN = '123e4567-e89b-42d3-a456-426614174103';

function crearDb() {
  const db = new DatabaseSync(':memory:');
  db.exec(`
    CREATE TABLE usuarios (
      id TEXT PRIMARY KEY,
      nombre TEXT NOT NULL,
      usuario TEXT NOT NULL UNIQUE,
      correo TEXT NOT NULL,
      clave_hash TEXT,
      rol TEXT NOT NULL,
      version INTEGER DEFAULT 1,
      created_at TEXT,
      updated_at TEXT,
      deleted_at TEXT
    );
    CREATE TABLE usuarios_firebase (
      firebase_uid TEXT PRIMARY KEY,
      usuario_id TEXT NOT NULL UNIQUE,
      created_at TEXT DEFAULT CURRENT_TIMESTAMP
    );
  `);
  return db;
}

function adaptadorPool(db) {
  function query(sql, params = []) {
    const crudo = String(sql).trim();
    if (/^(BEGIN|COMMIT|ROLLBACK)\b/i.test(crudo)) {
      return { rows: [] };
    }

    const orden = [];
    const texto = crudo
      .replace(/FOR UPDATE/gi, '')
      .replace(/\$(\d+)/g, (_, n) => {
        orden.push(params[Number(n) - 1]);
        return '?';
      });

    // SQLite del runner no aplica RETURNING de Postgres; simulamos el alta.
    if (/INSERT INTO usuarios\b/i.test(texto) && /RETURNING/i.test(crudo)) {
      const id = require('node:crypto').randomUUID();
      const nombre = orden[0];
      const usuario = orden[1];
      const correo = orden[2];
      const rol = 'CLIENTE';
      try {
        db.prepare(
          `INSERT INTO usuarios (id, nombre, usuario, correo, clave_hash, rol, version)
           VALUES (?, ?, ?, ?, NULL, ?, 1)`
        ).run(id, nombre, usuario, correo, rol);
      } catch (error) {
        const err = new Error(error.message);
        err.code = '23505';
        throw err;
      }
      return {
        rows: [{ id, nombre, usuario, correo, rol, version: 1, deleted_at: null }]
      };
    }

    if (/INSERT INTO usuarios_firebase/i.test(texto)) {
      try {
        db.prepare(
          `INSERT INTO usuarios_firebase (firebase_uid, usuario_id) VALUES (?, ?)`
        ).run(orden[0], orden[1]);
        return { rows: [] };
      } catch (error) {
        const err = new Error(error.message);
        err.code = '23505';
        throw err;
      }
    }

    const stmt = db.prepare(texto);
    if (/^\s*(INSERT|UPDATE|DELETE)/i.test(texto)) {
      try {
        stmt.run(...orden);
      } catch (error) {
        const err = new Error(error.message);
        err.code = '23505';
        throw err;
      }
      return { rows: [] };
    }
    return { rows: stmt.all(...orden) };
  }

  return {
    async query(sql, params) {
      return query(sql, params);
    },
    async connect() {
      return {
        async query(sql, params) {
          return query(sql, params);
        },
        release() {}
      };
    }
  };
}

function cargarControlador(poolFake, firebaseFake) {
  const filename = path.resolve(__dirname, '../src/controllers/sesion.controller.js');
  const realRequire = createRequire(filename);
  const scope = {
    module: { exports: {} },
    exports: {},
    console,
    process,
    require(name) {
      if (name === '../database') return poolFake;
      if (name === '../services/firebaseAdmin') return firebaseFake;
      if (name === '../erroresDb') return { textoError: (e) => String(e?.message || e) };
      return realRequire(name);
    }
  };
  vm.runInNewContext(fs.readFileSync(filename, 'utf8'), scope, { filename });
  return scope.module.exports;
}

function resFake() {
  return {
    code: 200,
    body: null,
    status(code) {
      this.code = code;
      return this;
    },
    json(body) {
      this.body = body;
      return this;
    }
  };
}

function decodedBase(overrides = {}) {
  return {
    uid: UID_A,
    email: 'nuevo@example.com',
    email_verified: true,
    name: 'Cliente Nuevo',
    aud: 'supermarket-7eabd',
    firebase: { sign_in_provider: 'google.com' },
    ...overrides
  };
}

describe('Firebase auth — sesion.controller', () => {
  const secretOriginal = process.env.JWT_SECRET;
  const projectOriginal = process.env.FIREBASE_PROJECT_ID;

  beforeEach(() => {
    process.env.JWT_SECRET = 'test-secret-firebase-auth-megamarket';
    process.env.FIREBASE_PROJECT_ID = 'supermarket-7eabd';
  });

  afterEach(() => {
    process.env.JWT_SECRET = secretOriginal;
    process.env.FIREBASE_PROJECT_ID = projectOriginal;
    mock.restoreAll();
  });

  test('rechaza idToken ausente', async () => {
    const db = crearDb();
    const ctrl = cargarControlador(adaptadorPool(db), {
      verificarIdToken: async () => {
        throw new Error('no debería llamarse');
      },
      clasificarErrorFirebase: () => null,
      PROVEEDORES_PERMITIDOS: ['google.com', 'github.com', 'password']
    });
    const res = resFake();
    await ctrl.loginFirebase({ body: {} }, res);
    assert.equal(res.code, 400);
    assert.equal(res.body.codigo, 'ID_TOKEN_AUSENTE');
    db.close();
  });

  test('rechaza token inválido', async () => {
    const db = crearDb();
    const ctrl = cargarControlador(adaptadorPool(db), {
      verificarIdToken: async () => {
        const err = new Error('invalid');
        err.code = 'auth/argument-error';
        throw err;
      },
      clasificarErrorFirebase: (error) => ({
        status: 401,
        error: 'Token de Firebase inválido',
        codigo: 'FIREBASE_TOKEN_INVALIDO'
      }),
      PROVEEDORES_PERMITIDOS: ['google.com', 'github.com', 'password']
    });
    const res = resFake();
    await ctrl.loginFirebase({ body: { idToken: 'x' } }, res);
    assert.equal(res.code, 401);
    assert.equal(res.body.codigo, 'FIREBASE_TOKEN_INVALIDO');
    db.close();
  });

  test('rechaza token expirado', async () => {
    const db = crearDb();
    const ctrl = cargarControlador(adaptadorPool(db), {
      verificarIdToken: async () => {
        const err = new Error('expired');
        err.code = 'auth/id-token-expired';
        throw err;
      },
      clasificarErrorFirebase: () => ({
        status: 401,
        error: 'Token de Firebase expirado',
        codigo: 'FIREBASE_TOKEN_EXPIRADO'
      }),
      PROVEEDORES_PERMITIDOS: ['google.com', 'github.com', 'password']
    });
    const res = resFake();
    await ctrl.loginFirebase({ body: { idToken: 'exp' } }, res);
    assert.equal(res.code, 401);
    assert.equal(res.body.codigo, 'FIREBASE_TOKEN_EXPIRADO');
    db.close();
  });

  test('rechaza token revocado', async () => {
    const db = crearDb();
    const ctrl = cargarControlador(adaptadorPool(db), {
      verificarIdToken: async () => {
        const err = new Error('revoked');
        err.code = 'auth/id-token-revoked';
        throw err;
      },
      clasificarErrorFirebase: () => ({
        status: 401,
        error: 'Token de Firebase revocado',
        codigo: 'FIREBASE_TOKEN_REVOCADO'
      }),
      PROVEEDORES_PERMITIDOS: ['google.com', 'github.com', 'password']
    });
    const res = resFake();
    await ctrl.loginFirebase({ body: { idToken: 'rev' } }, res);
    assert.equal(res.code, 401);
    assert.equal(res.body.codigo, 'FIREBASE_TOKEN_REVOCADO');
    db.close();
  });

  test('rechaza token de otro proyecto', async () => {
    const db = crearDb();
    const ctrl = cargarControlador(adaptadorPool(db), {
      verificarIdToken: async () => {
        const err = new Error('otro');
        err.code = 'auth/incorrect-project';
        throw err;
      },
      clasificarErrorFirebase: () => ({
        status: 401,
        error: 'Token de Firebase inválido',
        codigo: 'FIREBASE_TOKEN_INVALIDO'
      }),
      PROVEEDORES_PERMITIDOS: ['google.com', 'github.com', 'password']
    });
    const res = resFake();
    await ctrl.loginFirebase({ body: { idToken: 'otro' } }, res);
    assert.equal(res.code, 401);
    db.close();
  });

  test('rechaza proveedor no permitido', async () => {
    const db = crearDb();
    const ctrl = cargarControlador(adaptadorPool(db), {
      verificarIdToken: async () => decodedBase({
        firebase: { sign_in_provider: 'anonymous' }
      }),
      clasificarErrorFirebase: () => null,
      PROVEEDORES_PERMITIDOS: ['google.com', 'github.com', 'password']
    });
    const res = resFake();
    await ctrl.loginFirebase({ body: { idToken: 'ok' } }, res);
    assert.equal(res.code, 403);
    assert.equal(res.body.codigo, 'PROVEEDOR_NO_PERMITIDO');
    db.close();
  });


  test('registra cliente nuevo por correo/password verificado', async () => {
    const db = crearDb();
    const ctrl = cargarControlador(adaptadorPool(db), {
      verificarIdToken: async () => decodedBase({
        firebase: { sign_in_provider: 'password' },
        email: 'correo@example.com'
      }),
      clasificarErrorFirebase: () => null,
      PROVEEDORES_PERMITIDOS: ['google.com', 'github.com', 'password']
    });
    const res = resFake();
    await ctrl.loginFirebase({ body: { idToken: 'token-correo' } }, res);
    assert.equal(res.code, 200);
    assert.equal(res.body.usuario.rol, 'CLIENTE');
    assert.equal(res.body.usuario.correo, 'correo@example.com');
    const fila = db.prepare(
      'SELECT clave_hash FROM usuarios WHERE correo = ?'
    ).get('correo@example.com');
    assert.equal(fila.clave_hash, null);
    assert.equal(db.prepare('SELECT COUNT(*) n FROM usuarios_firebase').get().n, 1);
    db.close();
  });

  test('impide iniciar sesión con correo no verificado incluso con UID ya vinculado', async () => {
    const db = crearDb();
    db.prepare(`INSERT INTO usuarios
      (id, nombre, usuario, correo, clave_hash, rol, version)
      VALUES (?, 'Prueba', 'prueba', 'prueba@example.com', NULL, 'CLIENTE', 1)`
    ).run(USER_A);
    db.prepare('INSERT INTO usuarios_firebase (firebase_uid, usuario_id) VALUES (?, ?)')
      .run(UID_A, USER_A);
    const ctrl = cargarControlador(adaptadorPool(db), {
      verificarIdToken: async () => decodedBase({
        email: 'prueba@example.com',
        email_verified: false,
        firebase: { sign_in_provider: 'password' }
      }),
      clasificarErrorFirebase: () => null,
      PROVEEDORES_PERMITIDOS: ['google.com', 'github.com', 'password']
    });
    const res = resFake();
    await ctrl.loginFirebase({ body: { idToken: 'no-verificado' } }, res);
    assert.equal(res.code, 403);
    assert.equal(res.body.codigo, 'CORREO_NO_VERIFICADO');
    assert.equal(db.prepare('SELECT COUNT(*) n FROM usuarios').get().n, 1);
    db.close();
  });

  test('impide alta Neon con correo/password no verificado', async () => {
    const db = crearDb();
    const ctrl = cargarControlador(adaptadorPool(db), {
      verificarIdToken: async () => decodedBase({
        email_verified: false,
        firebase: { sign_in_provider: 'password' }
      }),
      clasificarErrorFirebase: () => null,
      PROVEEDORES_PERMITIDOS: ['google.com', 'github.com', 'password']
    });
    const res = resFake();
    await ctrl.loginFirebase({ body: { idToken: 'sin-verificar' } }, res);
    assert.equal(res.code, 403);
    assert.equal(res.body.codigo, 'CORREO_NO_VERIFICADO');
    assert.equal(db.prepare('SELECT COUNT(*) n FROM usuarios').get().n, 0);
    assert.equal(db.prepare('SELECT COUNT(*) n FROM usuarios_firebase').get().n, 0);
    db.close();
  });

  test('GitHub registra cliente nuevo y en segundo acceso no duplica', async () => {
    const db = crearDb();
    const ctrl = cargarControlador(adaptadorPool(db), {
      verificarIdToken: async () => decodedBase({
        uid: UID_B,
        email: 'github@example.com',
        name: 'GitHub User',
        firebase: { sign_in_provider: 'github.com' }
      }),
      clasificarErrorFirebase: () => null,
      PROVEEDORES_PERMITIDOS: ['google.com', 'github.com', 'password']
    });
    const primero = resFake();
    await ctrl.loginFirebase({ body: { idToken: 'gh-1' } }, primero);
    assert.equal(primero.code, 200);
    const segundo = resFake();
    await ctrl.loginFirebase({ body: { idToken: 'gh-2' } }, segundo);
    assert.equal(segundo.code, 200);
    assert.equal(primero.body.usuario.id, segundo.body.usuario.id);
    assert.equal(db.prepare('SELECT COUNT(*) n FROM usuarios').get().n, 1);
    assert.equal(db.prepare('SELECT COUNT(*) n FROM usuarios_firebase').get().n, 1);
    db.close();
  });

  test('GitHub sin correo verificado no crea cuenta en Neon', async () => {
    const db = crearDb();
    const ctrl = cargarControlador(adaptadorPool(db), {
      verificarIdToken: async () => decodedBase({
        uid: 'firebase-uid-github-sin-mail',
        email: '',
        email_verified: false,
        firebase: { sign_in_provider: 'github.com' }
      }),
      clasificarErrorFirebase: () => null,
      PROVEEDORES_PERMITIDOS: ['google.com', 'github.com', 'password']
    });
    const res = resFake();
    await ctrl.loginFirebase({ body: { idToken: 'gh-sin-mail' } }, res);
    assert.equal(res.code, 400);
    assert.equal(res.body.codigo, 'CORREO_NO_DISPONIBLE');
    assert.equal(db.prepare('SELECT COUNT(*) n FROM usuarios').get().n, 0);
    db.close();
  });

  test('registra cliente nuevo con Google y emite JWT MegaMarket', async () => {
    const db = crearDb();
    const ctrl = cargarControlador(adaptadorPool(db), {
      verificarIdToken: async () => decodedBase(),
      clasificarErrorFirebase: () => null,
      PROVEEDORES_PERMITIDOS: ['google.com', 'github.com', 'password']
    });
    const res = resFake();
    await ctrl.loginFirebase({ body: { idToken: 'token-nuevo' } }, res);
    assert.equal(res.code, 200);
    assert.equal(res.body.tokenType, 'Bearer');
    assert.ok(res.body.accessToken);
    assert.equal(res.body.usuario.rol, 'CLIENTE');
    assert.equal(res.body.usuario.correo, 'nuevo@example.com');
    const payload = jwt.verify(res.body.accessToken, process.env.JWT_SECRET);
    assert.equal(payload.rol, 'CLIENTE');
    assert.equal(payload.id, res.body.usuario.id);
    const vinculos = db.prepare('SELECT * FROM usuarios_firebase').all();
    assert.equal(vinculos.length, 1);
    assert.equal(vinculos[0].firebase_uid, UID_A);
    db.close();
  });

  test('cliente existente vinculado recupera el mismo usuario', async () => {
    const db = crearDb();
    db.prepare(
      `INSERT INTO usuarios (id, nombre, usuario, correo, clave_hash, rol, version)
       VALUES (?, 'Ana', 'ana', 'ana@example.com', NULL, 'CLIENTE', 1)`
    ).run(USER_A);
    db.prepare(
      `INSERT INTO usuarios_firebase (firebase_uid, usuario_id) VALUES (?, ?)`
    ).run(UID_A, USER_A);

    const ctrl = cargarControlador(adaptadorPool(db), {
      verificarIdToken: async () => decodedBase({
        email: 'ana@example.com',
        name: 'Ana'
      }),
      clasificarErrorFirebase: () => null,
      PROVEEDORES_PERMITIDOS: ['google.com', 'github.com', 'password']
    });
    const res = resFake();
    await ctrl.loginFirebase({ body: { idToken: 'token-ana' } }, res);
    assert.equal(res.code, 200);
    assert.equal(res.body.usuario.id, USER_A);
    assert.equal(res.body.usuario.usuario, 'ana');
    const total = db.prepare('SELECT COUNT(*) n FROM usuarios').get().n;
    assert.equal(total, 1);
    db.close();
  });

  test('cuenta existente no vinculada no se asocia por correo', async () => {
    const db = crearDb();
    const hash = await bcrypt.hash('secreta', 10);
    db.prepare(
      `INSERT INTO usuarios (id, nombre, usuario, correo, clave_hash, rol, version)
       VALUES (?, 'Luis', 'luis', 'luis@example.com', ?, 'CLIENTE', 1)`
    ).run(USER_B, hash);

    const ctrl = cargarControlador(adaptadorPool(db), {
      verificarIdToken: async () => decodedBase({
        uid: UID_B,
        email: 'luis@example.com',
        name: 'Luis',
        firebase: { sign_in_provider: 'github.com' }
      }),
      clasificarErrorFirebase: () => null,
      PROVEEDORES_PERMITIDOS: ['google.com', 'github.com', 'password']
    });
    const res = resFake();
    await ctrl.loginFirebase({ body: { idToken: 'token-luis' } }, res);
    assert.equal(res.code, 409);
    assert.equal(res.body.codigo, 'CUENTA_EXISTENTE_NO_VINCULADA');
    assert.equal(db.prepare('SELECT COUNT(*) n FROM usuarios').get().n, 1);
    assert.equal(db.prepare('SELECT COUNT(*) n FROM usuarios_firebase').get().n, 0);
    db.close();
  });

  test('registro es idempotente ante UID ya vinculado en carrera', async () => {
    const db = crearDb();
    const ctrl = cargarControlador(adaptadorPool(db), {
      verificarIdToken: async () => decodedBase(),
      clasificarErrorFirebase: () => null,
      PROVEEDORES_PERMITIDOS: ['google.com', 'github.com', 'password']
    });
    const r1 = resFake();
    const r2 = resFake();
    await ctrl.loginFirebase({ body: { idToken: 'a' } }, r1);
    await ctrl.loginFirebase({ body: { idToken: 'b' } }, r2);
    assert.equal(r1.code, 200);
    assert.equal(r2.code, 200);
    assert.equal(r1.body.usuario.id, r2.body.usuario.id);
    assert.equal(db.prepare('SELECT COUNT(*) n FROM usuarios').get().n, 1);
    assert.equal(db.prepare('SELECT COUNT(*) n FROM usuarios_firebase').get().n, 1);
    db.close();
  });

  test('rechaza rol no autorizado (administrador vinculado)', async () => {
    const db = crearDb();
    db.prepare(
      `INSERT INTO usuarios (id, nombre, usuario, correo, clave_hash, rol, version)
       VALUES (?, 'Admin', 'admin', 'admin@example.com', NULL, 'ADMINISTRADOR', 1)`
    ).run(USER_ADMIN);
    db.prepare(
      `INSERT INTO usuarios_firebase (firebase_uid, usuario_id) VALUES (?, ?)`
    ).run(UID_A, USER_ADMIN);

    const ctrl = cargarControlador(adaptadorPool(db), {
      verificarIdToken: async () => decodedBase({ email: 'admin@example.com' }),
      clasificarErrorFirebase: () => null,
      PROVEEDORES_PERMITIDOS: ['google.com', 'github.com', 'password']
    });
    const res = resFake();
    await ctrl.loginFirebase({ body: { idToken: 'admin' } }, res);
    assert.equal(res.code, 403);
    assert.equal(res.body.codigo, 'ROL_NO_AUTORIZADO');
    db.close();
  });

  test('rechaza usuario eliminado', async () => {
    const db = crearDb();
    db.prepare(
      `INSERT INTO usuarios (id, nombre, usuario, correo, clave_hash, rol, version, deleted_at)
       VALUES (?, 'Baja', 'baja', 'baja@example.com', NULL, 'CLIENTE', 1, '2026-01-01')`
    ).run(USER_A);
    db.prepare(
      `INSERT INTO usuarios_firebase (firebase_uid, usuario_id) VALUES (?, ?)`
    ).run(UID_A, USER_A);

    const ctrl = cargarControlador(adaptadorPool(db), {
      verificarIdToken: async () => decodedBase({ email: 'baja@example.com' }),
      clasificarErrorFirebase: () => null,
      PROVEEDORES_PERMITIDOS: ['google.com', 'github.com', 'password']
    });
    const res = resFake();
    await ctrl.loginFirebase({ body: { idToken: 'baja' } }, res);
    assert.equal(res.code, 403);
    assert.equal(res.body.codigo, 'USUARIO_ELIMINADO');
    db.close();
  });

  test('login tradicional con clave_hash NULL no produce 500', async () => {
    const db = crearDb();
    db.prepare(
      `INSERT INTO usuarios (id, nombre, usuario, correo, clave_hash, rol, version)
       VALUES (?, 'Social', 'social_user', 'social@example.com', NULL, 'CLIENTE', 1)`
    ).run(USER_A);

    const ctrl = cargarControlador(adaptadorPool(db), {
      verificarIdToken: async () => decodedBase(),
      clasificarErrorFirebase: () => null,
      PROVEEDORES_PERMITIDOS: ['google.com', 'github.com', 'password']
    });
    const res = resFake();
    await ctrl.login({ body: { usuario: 'social_user', clave: 'cualquiera' } }, res);
    assert.equal(res.code, 401);
    assert.equal(res.body.error, 'Credenciales incorrectas');
    db.close();
  });

  test('login tradicional con hash válido se conserva', async () => {
    const db = crearDb();
    const hash = await bcrypt.hash('clave123', 10);
    db.prepare(
      `INSERT INTO usuarios (id, nombre, usuario, correo, clave_hash, rol, version)
       VALUES (?, 'Trad', 'trad_user', 'trad@example.com', ?, 'CLIENTE', 1)`
    ).run(USER_A, hash);

    const ctrl = cargarControlador(adaptadorPool(db), {
      verificarIdToken: async () => decodedBase(),
      clasificarErrorFirebase: () => null,
      PROVEEDORES_PERMITIDOS: ['google.com', 'github.com', 'password']
    });
    const res = resFake();
    await ctrl.login({ body: { usuario: 'trad_user', clave: 'clave123' } }, res);
    assert.equal(res.code, 200);
    assert.equal(res.body.usuario.usuario, 'trad_user');
    assert.ok(res.body.accessToken);
    db.close();
  });

  test('vinculación segura con JWT MegaMarket', async () => {
    const db = crearDb();
    const hash = await bcrypt.hash('clave123', 10);
    db.prepare(
      `INSERT INTO usuarios (id, nombre, usuario, correo, clave_hash, rol, version)
       VALUES (?, 'Luis', 'luis', 'luis@example.com', ?, 'CLIENTE', 1)`
    ).run(USER_B, hash);

    const ctrl = cargarControlador(adaptadorPool(db), {
      verificarIdToken: async () => decodedBase({
        uid: UID_B,
        email: 'otra@example.com',
        firebase: { sign_in_provider: 'github.com' }
      }),
      clasificarErrorFirebase: () => null,
      PROVEEDORES_PERMITIDOS: ['google.com', 'github.com', 'password']
    });
    const res = resFake();
    await ctrl.vincularFirebase(
      { body: { idToken: 'tok' }, usuario: { id: USER_B, usuario: 'luis', rol: 'CLIENTE' } },
      res
    );
    assert.equal(res.code, 200);
    assert.equal(res.body.vinculado, true);
    const row = db.prepare('SELECT * FROM usuarios_firebase WHERE usuario_id = ?').get(USER_B);
    assert.equal(row.firebase_uid, UID_B);
    db.close();
  });

  test('helpers de correo y proveedor', () => {
    const db = crearDb();
    const ctrl = cargarControlador(adaptadorPool(db), {
      verificarIdToken: async () => decodedBase(),
      clasificarErrorFirebase: () => null,
      PROVEEDORES_PERMITIDOS: ['google.com', 'github.com', 'password']
    });
    assert.equal(ctrl.correoVerificadoFirebase({ email: 'a@b.com', email_verified: true }), 'a@b.com');
    assert.equal(ctrl.correoVerificadoFirebase({ email: 'a@b.com', email_verified: false }), null);
    assert.equal(ctrl.proveedorFirebase({ firebase: { sign_in_provider: 'google.com' } }), 'google.com');
    assert.equal(ctrl.baseUsuarioDesdeCorreo('Juan.Perez+1@mail.com'), 'juan_perez_1');
    db.close();
  });
});

describe('firebaseAdmin — ruta de credenciales', () => {
  test('resuelve ruta relativa respecto a api-rest', () => {
    const { rutaCredenciales } = require('../src/services/firebaseAdmin');
    const original = process.env.GOOGLE_APPLICATION_CREDENTIALS;
    process.env.GOOGLE_APPLICATION_CREDENTIALS = './secrets/firebase-admin.json';
    const resuelta = rutaCredenciales();
    assert.ok(path.isAbsolute(resuelta));
    assert.ok(resuelta.replace(/\\/g, '/').endsWith('api-rest/secrets/firebase-admin.json'));
    process.env.GOOGLE_APPLICATION_CREDENTIALS = original;
  });
});
