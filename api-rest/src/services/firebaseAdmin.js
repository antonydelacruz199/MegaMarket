const fs = require('fs');
const path = require('path');
const { initializeApp, getApps, cert, applicationDefault } = require('firebase-admin/app');
const { getAuth } = require('firebase-admin/auth');

/** Raíz de api-rest/ (independiente del cwd al arrancar Node). */
const API_REST_ROOT = path.resolve(__dirname, '../..');

let appInicializada = false;

/**
 * Resuelve GOOGLE_APPLICATION_CREDENTIALS de forma absoluta respecto a api-rest/.
 * En Render puede usarse Application Default Credentials sin archivo local.
 */
function rutaCredenciales() {
  const raw = process.env.GOOGLE_APPLICATION_CREDENTIALS;
  if (!raw || !String(raw).trim()) {
    return null;
  }
  const valor = String(raw).trim();
  if (path.isAbsolute(valor)) {
    return valor;
  }
  return path.resolve(API_REST_ROOT, valor);
}

function obtenerProjectId() {
  const projectId = String(process.env.FIREBASE_PROJECT_ID || '').trim();
  if (!projectId) {
    throw new Error('FIREBASE_PROJECT_ID no configurado');
  }
  return projectId;
}

function inicializarFirebaseAdmin() {
  if (appInicializada || getApps().length > 0) {
    appInicializada = true;
    return getApps()[0];
  }

  const projectId = obtenerProjectId();
  const credPath = rutaCredenciales();
  const opciones = { projectId };

  if (credPath && fs.existsSync(credPath)) {
    // eslint-disable-next-line import/no-dynamic-require, global-require
    const serviceAccount = require(credPath);
    opciones.credential = cert(serviceAccount);
  } else {
    // Render / Cloud: ADC vía variables de entorno o metadatos.
    opciones.credential = applicationDefault();
  }

  const app = initializeApp(opciones);
  appInicializada = true;
  return app;
}

/**
 * Verifica un Firebase ID Token.
 * @param {string} idToken
 * @param {{ checkRevoked?: boolean }} [opciones]
 * @returns {Promise<object>}
 */
async function verificarIdToken(idToken, opciones = {}) {
  const checkRevoked = opciones.checkRevoked !== false;
  inicializarFirebaseAdmin();
  const projectId = obtenerProjectId();
  const decoded = await getAuth().verifyIdToken(String(idToken), checkRevoked);

  if (decoded.aud !== projectId) {
    const error = new Error('Token de un proyecto Firebase distinto');
    error.code = 'auth/incorrect-project';
    throw error;
  }

  return decoded;
}

function clasificarErrorFirebase(error) {
  const codigo = String(error?.code || '');
  if (codigo === 'auth/id-token-expired') {
    return { status: 401, error: 'Token de Firebase expirado', codigo: 'FIREBASE_TOKEN_EXPIRADO' };
  }
  if (codigo === 'auth/id-token-revoked') {
    return { status: 401, error: 'Token de Firebase revocado', codigo: 'FIREBASE_TOKEN_REVOCADO' };
  }
  if (codigo === 'auth/user-disabled') {
    return { status: 403, error: 'Cuenta de Firebase deshabilitada', codigo: 'FIREBASE_USUARIO_DESHABILITADO' };
  }
  if (codigo === 'auth/incorrect-project' || codigo === 'auth/argument-error') {
    return { status: 401, error: 'Token de Firebase inválido', codigo: 'FIREBASE_TOKEN_INVALIDO' };
  }
  if (codigo.startsWith('auth/')) {
    return { status: 401, error: 'Token de Firebase inválido', codigo: 'FIREBASE_TOKEN_INVALIDO' };
  }
  return null;
}

module.exports = {
  inicializarFirebaseAdmin,
  verificarIdToken,
  clasificarErrorFirebase,
  rutaCredenciales,
  obtenerProjectId,
  // password = Firebase Email/Password (solo CLIENTE vía sesion.controller).
  PROVEEDORES_PERMITIDOS: Object.freeze(['google.com', 'github.com', 'password'])
};
