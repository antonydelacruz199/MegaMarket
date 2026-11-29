const bcrypt = require('bcryptjs');
const jwt = require('jsonwebtoken');
const crypto = require('crypto');
const pool = require('../database');
const { textoError } = require('../erroresDb');
const {
  verificarIdToken,
  clasificarErrorFirebase,
  PROVEEDORES_PERMITIDOS
} = require('../services/firebaseAdmin');

const JWT_EXPIRA_SEGUNDOS = 60 * 60 * 24;

function mapearUsuario(fila) {
  return {
    id: fila.id,
    nombre: fila.nombre,
    usuario: fila.usuario,
    correo: fila.correo,
    rol: fila.rol,
    version: fila.version
  };
}

function emitirRespuestaSesion(fila) {
  const secreto = process.env.JWT_SECRET;
  if (!secreto || !String(secreto).trim()) {
    const error = new Error('JWT_SECRET no configurado');
    error.code = 'JWT_SECRET_AUSENTE';
    throw error;
  }

  const expiresAt = new Date(Date.now() + JWT_EXPIRA_SEGUNDOS * 1000).toISOString();
  const accessToken = jwt.sign(
    {
      id: fila.id,
      usuario: fila.usuario,
      rol: fila.rol
    },
    secreto,
    { expiresIn: JWT_EXPIRA_SEGUNDOS }
  );

  return {
    accessToken,
    tokenType: 'Bearer',
    expiresAt,
    usuario: mapearUsuario(fila)
  };
}

function proveedorFirebase(decoded) {
  return String(decoded?.firebase?.sign_in_provider || '').trim();
}

function correoVerificadoFirebase(decoded) {
  const correo = String(decoded?.email || '').trim().toLowerCase();
  if (!correo || !correo.includes('@')) {
    return null;
  }
  if (decoded.email_verified !== true) {
    return null;
  }
  return correo;
}

function nombreDesdeFirebase(decoded, correo) {
  const nombre = String(decoded?.name || '').trim();
  if (nombre) {
    return nombre.slice(0, 120);
  }
  if (correo) {
    return correo.split('@')[0].slice(0, 120);
  }
  return 'Cliente MegaMarket';
}

function baseUsuarioDesdeCorreo(correo) {
  const local = String(correo.split('@')[0] || 'cliente')
    .toLowerCase()
    .replace(/[^a-z0-9_]/g, '_')
    .replace(/_+/g, '_')
    .replace(/^_|_$/g, '')
    .slice(0, 24);
  return local || 'cliente';
}

async function generarUsuarioUnico(cliente, correo) {
  const base = baseUsuarioDesdeCorreo(correo);
  for (let intento = 0; intento < 12; intento += 1) {
    const sufijo = intento === 0
      ? ''
      : `_${crypto.randomBytes(2).toString('hex')}`;
    const candidato = `${base}${sufijo}`.slice(0, 40);
    const existe = await cliente.query(
      `SELECT 1 FROM usuarios WHERE usuario = $1 LIMIT 1`,
      [candidato]
    );
    if (existe.rows.length === 0) {
      return candidato;
    }
  }
  return `cliente_${crypto.randomBytes(6).toString('hex')}`;
}

async function buscarUsuarioPorFirebaseUid(firebaseUid, clienteDb = pool) {
  const resultado = await clienteDb.query(
    `SELECT u.id, u.nombre, u.usuario, u.correo, u.rol, u.version, u.deleted_at
     FROM usuarios_firebase uf
     INNER JOIN usuarios u ON u.id = uf.usuario_id
     WHERE uf.firebase_uid = $1
     LIMIT 1`,
    [firebaseUid]
  );
  return resultado.rows[0] || null;
}

async function registrarClienteFirebase(decoded, firebaseUid) {
  const correo = correoVerificadoFirebase(decoded);
  if (!correo) {
    const proveedor = proveedorFirebase(decoded);
    const sinCorreo = !String(decoded?.email || '').trim();
    const error = new Error(
      sinCorreo
        ? 'Se requiere un correo verificado del proveedor para registrar la cuenta'
        : 'Debes verificar tu correo electrónico antes de activar la cuenta MegaMarket'
    );
    error.status = 400;
    error.codigo = sinCorreo || proveedor !== 'password'
      ? 'CORREO_NO_DISPONIBLE'
      : 'CORREO_NO_VERIFICADO';
    throw error;
  }

  const cliente = await pool.connect();
  try {
    await cliente.query('BEGIN');

    const yaVinculado = await buscarUsuarioPorFirebaseUid(firebaseUid, cliente);
    if (yaVinculado) {
      await cliente.query('COMMIT');
      return yaVinculado;
    }

    const porCorreo = await cliente.query(
      `SELECT id, nombre, usuario, correo, rol, version, deleted_at, clave_hash
       FROM usuarios
       WHERE lower(correo) = lower($1) AND deleted_at IS NULL
       LIMIT 1
       FOR UPDATE`,
      [correo]
    );

    if (porCorreo.rows[0]) {
      await cliente.query('ROLLBACK');
      const error = new Error(
        'Ya existe una cuenta MegaMarket con este correo. Inicia sesión con tu usuario y contraseña tradicionales; no se vinculan cuentas automáticamente por correo.'
      );
      error.status = 409;
      error.codigo = 'CUENTA_EXISTENTE_NO_VINCULADA';
      throw error;
    }

    const nombre = nombreDesdeFirebase(decoded, correo);
    const usuario = await generarUsuarioUnico(cliente, correo);

    const insertado = await cliente.query(
      `INSERT INTO usuarios (nombre, usuario, correo, clave_hash, rol)
       VALUES ($1, $2, $3, NULL, 'CLIENTE')
       RETURNING id, nombre, usuario, correo, rol, version, deleted_at`,
      [nombre, usuario, correo]
    );

    const fila = insertado.rows[0];
    await cliente.query(
      `INSERT INTO usuarios_firebase (firebase_uid, usuario_id)
       VALUES ($1, $2)`,
      [firebaseUid, fila.id]
    );

    await cliente.query('COMMIT');
    return fila;
  } catch (error) {
    try {
      await cliente.query('ROLLBACK');
    } catch (_rollbackError) {
      // Ignorar fallo de rollback.
    }

    // Carrera concurrente: otra petición ya vinculó el UID.
    if (error && error.code === '23505') {
      const existente = await buscarUsuarioPorFirebaseUid(firebaseUid);
      if (existente) {
        return existente;
      }
    }
    throw error;
  } finally {
    cliente.release();
  }
}

async function resolverUsuarioDesdeFirebase(decoded) {
  const firebaseUid = String(decoded.uid || '').trim();
  if (!firebaseUid) {
    const error = new Error('Token de Firebase sin UID');
    error.status = 401;
    error.codigo = 'FIREBASE_TOKEN_INVALIDO';
    throw error;
  }

  const proveedor = proveedorFirebase(decoded);
  if (!PROVEEDORES_PERMITIDOS.includes(proveedor)) {
    const error = new Error(
      'Solo se permite iniciar sesión con Google, GitHub o correo verificado'
    );
    error.status = 403;
    error.codigo = 'PROVEEDOR_NO_PERMITIDO';
    throw error;
  }
  // Incluso si el UID ya está vinculado, un correo/password sin verificar no inicia sesión.
  if (proveedor === 'password' && !correoVerificadoFirebase(decoded)) {
    const error = new Error('Verifica tu correo electrónico antes de ingresar');
    error.status = 403;
    error.codigo = 'CORREO_NO_VERIFICADO';
    throw error;
  }

  let fila = await buscarUsuarioPorFirebaseUid(firebaseUid);
  if (!fila) {
    fila = await registrarClienteFirebase(decoded, firebaseUid);
  }

  if (fila.deleted_at) {
    const error = new Error('Usuario no disponible');
    error.status = 403;
    error.codigo = 'USUARIO_ELIMINADO';
    throw error;
  }

  if (fila.rol !== 'CLIENTE') {
    const error = new Error('No tienes permiso para acceder a esta aplicación');
    error.status = 403;
    error.codigo = 'ROL_NO_AUTORIZADO';
    throw error;
  }

  return fila;
}

async function login(req, res) {
  try {
    const usuario = String(req.body.usuario || '').trim();
    const clave = String(req.body.clave || '');

    if (!usuario || !clave) {
      return res.status(400).json({ error: 'usuario y clave son obligatorios' });
    }

    const resultado = await pool.query(
      `SELECT id, nombre, usuario, correo, rol, clave_hash, version
       FROM usuarios
       WHERE usuario = $1 AND deleted_at IS NULL
       LIMIT 1`,
      [usuario]
    );

    const fila = resultado.rows[0];
    if (!fila) {
      return res.status(401).json({ error: 'Credenciales incorrectas' });
    }

    // Cuentas sociales (clave_hash NULL) no admiten login por contraseña.
    if (fila.clave_hash == null || String(fila.clave_hash).trim() === '') {
      return res.status(401).json({ error: 'Credenciales incorrectas' });
    }

    const coincide = await bcrypt.compare(clave, fila.clave_hash);
    if (!coincide) {
      return res.status(401).json({ error: 'Credenciales incorrectas' });
    }

    return res.status(200).json(emitirRespuestaSesion(fila));
  } catch (error) {
    if (error && error.code === 'JWT_SECRET_AUSENTE') {
      return res.status(500).json({ error: 'JWT_SECRET no configurado' });
    }
    console.error('Error en login:', textoError(error));
    return res.status(500).json({ error: 'No se pudo iniciar sesión' });
  }
}

async function loginFirebase(req, res) {
  try {
    const idToken = String(req.body.idToken || '').trim();
    if (!idToken) {
      return res.status(400).json({
        error: 'idToken es obligatorio',
        codigo: 'ID_TOKEN_AUSENTE'
      });
    }

    let decoded;
    try {
      decoded = await verificarIdToken(idToken, { checkRevoked: true });
    } catch (errorFirebase) {
      const clasificado = clasificarErrorFirebase(errorFirebase);
      if (clasificado) {
        return res.status(clasificado.status).json({
          error: clasificado.error,
          codigo: clasificado.codigo
        });
      }
      console.error('Error verificando Firebase ID Token:', textoError(errorFirebase));
      return res.status(401).json({
        error: 'Token de Firebase inválido',
        codigo: 'FIREBASE_TOKEN_INVALIDO'
      });
    }

    const fila = await resolverUsuarioDesdeFirebase(decoded);
    return res.status(200).json(emitirRespuestaSesion(fila));
  } catch (error) {
    if (error && error.status) {
      return res.status(error.status).json({
        error: error.message,
        codigo: error.codigo || undefined
      });
    }
    if (error && error.code === 'JWT_SECRET_AUSENTE') {
      return res.status(500).json({ error: 'JWT_SECRET no configurado' });
    }
    console.error('Error en loginFirebase:', textoError(error));
    return res.status(500).json({ error: 'No se pudo iniciar sesión con Firebase' });
  }
}

/**
 * Vincula un Firebase UID a la cuenta MegaMarket autenticada (JWT propio).
 * No asocia automáticamente por coincidencia de correo.
 */
async function vincularFirebase(req, res) {
  try {
    const idToken = String(req.body.idToken || '').trim();
    if (!idToken) {
      return res.status(400).json({
        error: 'idToken es obligatorio',
        codigo: 'ID_TOKEN_AUSENTE'
      });
    }

    let decoded;
    try {
      decoded = await verificarIdToken(idToken, { checkRevoked: true });
    } catch (errorFirebase) {
      const clasificado = clasificarErrorFirebase(errorFirebase);
      if (clasificado) {
        return res.status(clasificado.status).json({
          error: clasificado.error,
          codigo: clasificado.codigo
        });
      }
      return res.status(401).json({
        error: 'Token de Firebase inválido',
        codigo: 'FIREBASE_TOKEN_INVALIDO'
      });
    }

    const proveedor = proveedorFirebase(decoded);
    if (!PROVEEDORES_PERMITIDOS.includes(proveedor)) {
      return res.status(403).json({
        error: 'Solo se permite vincular Google, GitHub o correo Firebase',
        codigo: 'PROVEEDOR_NO_PERMITIDO'
      });
    }
    if (proveedor === 'password' && !correoVerificadoFirebase(decoded)) {
      return res.status(403).json({
        error: 'Verifica tu correo electrónico antes de vincular la cuenta',
        codigo: 'CORREO_NO_VERIFICADO'
      });
    }

    const firebaseUid = String(decoded.uid || '').trim();
    const usuarioId = req.usuario.id;

    const usuarioNeon = await pool.query(
      `SELECT id, nombre, usuario, correo, rol, version
       FROM usuarios
       WHERE id = $1 AND deleted_at IS NULL
       LIMIT 1`,
      [usuarioId]
    );
    const fila = usuarioNeon.rows[0];
    if (!fila) {
      return res.status(404).json({ error: 'Usuario no encontrado' });
    }
    if (fila.rol !== 'CLIENTE') {
      return res.status(403).json({
        error: 'Solo los clientes pueden vincular Google o GitHub',
        codigo: 'ROL_NO_AUTORIZADO'
      });
    }

    const existenteUid = await buscarUsuarioPorFirebaseUid(firebaseUid);
    if (existenteUid && existenteUid.id !== usuarioId) {
      return res.status(409).json({
        error: 'Esta identidad de Google/GitHub ya está vinculada a otra cuenta',
        codigo: 'FIREBASE_UID_EN_USO'
      });
    }
    if (existenteUid && existenteUid.id === usuarioId) {
      return res.status(200).json({
        vinculado: true,
        usuario: mapearUsuario(fila)
      });
    }

    const vinculacionPropia = await pool.query(
      `SELECT firebase_uid FROM usuarios_firebase WHERE usuario_id = $1 LIMIT 1`,
      [usuarioId]
    );
    if (vinculacionPropia.rows[0]) {
      return res.status(409).json({
        error: 'Esta cuenta ya tiene una identidad Firebase vinculada',
        codigo: 'CUENTA_YA_VINCULADA'
      });
    }

    try {
      await pool.query(
        `INSERT INTO usuarios_firebase (firebase_uid, usuario_id)
         VALUES ($1, $2)`,
        [firebaseUid, usuarioId]
      );
    } catch (errorInsert) {
      if (errorInsert && errorInsert.code === '23505') {
        return res.status(409).json({
          error: 'No se pudo vincular por un conflicto de identidad',
          codigo: 'CONFLICTO_VINCULACION'
        });
      }
      throw errorInsert;
    }

    return res.status(200).json({
      vinculado: true,
      usuario: mapearUsuario(fila)
    });
  } catch (error) {
    console.error('Error en vincularFirebase:', textoError(error));
    return res.status(500).json({ error: 'No se pudo vincular la cuenta' });
  }
}

async function me(req, res) {
  try {
    const resultado = await pool.query(
      `SELECT id, nombre, usuario, correo, rol, version
       FROM usuarios
       WHERE id = $1 AND deleted_at IS NULL
       LIMIT 1`,
      [req.usuario.id]
    );

    const fila = resultado.rows[0];
    if (!fila) {
      return res.status(404).json({ error: 'Usuario no encontrado' });
    }

    return res.status(200).json({ usuario: mapearUsuario(fila) });
  } catch (error) {
    console.error('Error en /auth/me:', textoError(error));
    return res.status(500).json({ error: 'No se pudo obtener el usuario' });
  }
}

module.exports = {
  login,
  loginFirebase,
  vincularFirebase,
  me,
  // Exportados para pruebas unitarias.
  mapearUsuario,
  emitirRespuestaSesion,
  correoVerificadoFirebase,
  proveedorFirebase,
  baseUsuarioDesdeCorreo
};
