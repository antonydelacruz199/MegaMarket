#!/usr/bin/env node
/**
 * Migración manual e idempotente: api-rest/data/media → Neon Object Storage.
 *
 * Uso (desde api-rest/):
 *   node scripts/migrar-medios-neon.js
 *   node scripts/migrar-medios-neon.js --dry-run
 *   node scripts/migrar-medios-neon.js --root data/media
 *
 * No borra archivos locales. No sobrescribe objetos existentes.
 * No modifica PostgreSQL si la clave ya coincide.
 */

require('dotenv').config();

const fs = require('fs');
const fsp = require('fs/promises');
const path = require('path');
const pool = require('../src/database');
const { crearNeonStorage } = require('../src/storage/neonStorage');
const {
  esClaveRemotaProducto,
  esClaveRemotaEntrega
} = require('../src/storage/keys');
const { detectarTipo } = require('../src/storage/validateImage');

const API_ROOT = path.resolve(__dirname, '..');

function parseArgs(argv) {
  const opts = { dryRun: false, root: process.env.MEDIA_ROOT || 'data/media' };
  for (let i = 2; i < argv.length; i += 1) {
    const arg = argv[i];
    if (arg === '--dry-run') opts.dryRun = true;
    else if (arg === '--root' && argv[i + 1]) {
      opts.root = argv[++i];
    }
  }
  return opts;
}

async function listarArchivos(raiz) {
  const salida = [];
  async function recorrer(dir) {
    let entradas;
    try {
      entradas = await fsp.readdir(dir, { withFileTypes: true });
    } catch (error) {
      if (error.code === 'ENOENT') return;
      throw error;
    }
    for (const entrada of entradas) {
      const completa = path.join(dir, entrada.name);
      if (entrada.isSymbolicLink()) continue;
      if (entrada.isDirectory()) {
        await recorrer(completa);
      } else if (entrada.isFile() && !entrada.name.startsWith('.')) {
        salida.push(completa);
      }
    }
  }
  await recorrer(raiz);
  return salida;
}

function claveDesdeRuta(raiz, archivo) {
  const relativo = path.relative(raiz, archivo).split(path.sep).join('/');
  return relativo;
}

async function cargarReferenciasDb() {
  const productos = await pool.query(
    `SELECT id::text AS id, imagen_key
     FROM productos
     WHERE deleted_at IS NULL
       AND imagen_key IS NOT NULL
       AND btrim(imagen_key) <> ''`
  );
  const entregas = await pool.query(
    `SELECT pedido_id::text AS pedido_id, foto_referencia
     FROM entregas
     WHERE foto_referencia IS NOT NULL
       AND btrim(foto_referencia) <> ''`
  );
  return {
    productos: productos.rows,
    entregas: entregas.rows
  };
}

async function main() {
  const opts = parseArgs(process.argv);
  const root = path.resolve(API_ROOT, opts.root);
  const reporte = {
    migrados: [],
    omitidosExistentes: [],
    omitidosSinReferencia: [],
    faltantesEnDisco: [],
    fallidos: [],
    referenciasLocales: [],
    dryRun: opts.dryRun
  };

  console.log(`Raíz local: ${root}`);
  console.log(`Modo: ${opts.dryRun ? 'dry-run' : 'escritura'}`);

  const storage = crearNeonStorage();
  await storage.preparar();
  console.log('Buckets Neon verificados.');

  const refs = await cargarReferenciasDb();
  const clavesDb = new Set();

  for (const fila of refs.productos) {
    const clave = String(fila.imagen_key || '').trim();
    if (/^\d+\.jpg$/i.test(clave)) {
      reporte.referenciasLocales.push({ tipo: 'producto', id: fila.id, clave });
      continue;
    }
    if (!esClaveRemotaProducto(clave)) {
      reporte.fallidos.push({
        clave,
        motivo: 'imagen_key de producto no es clave remota válida'
      });
      continue;
    }
    clavesDb.add(clave);
  }

  for (const fila of refs.entregas) {
    const clave = String(fila.foto_referencia || '').trim();
    if (!esClaveRemotaEntrega(clave)) {
      reporte.fallidos.push({
        clave,
        motivo: 'foto_referencia no es clave remota válida'
      });
      continue;
    }
    clavesDb.add(clave);
  }

  const archivos = await listarArchivos(root);
  const clavesDisco = new Map();
  for (const archivo of archivos) {
    const clave = claveDesdeRuta(root, archivo);
    if (esClaveRemotaProducto(clave) || esClaveRemotaEntrega(clave)) {
      clavesDisco.set(clave, archivo);
    } else {
      reporte.omitidosSinReferencia.push({
        archivo,
        motivo: 'nombre no coincide con clave remota'
      });
    }
  }

  for (const clave of clavesDb) {
    if (!clavesDisco.has(clave)) {
      const ya = await storage.existe(clave).catch(() => false);
      if (ya) {
        reporte.omitidosExistentes.push({ clave, motivo: 'ya en Neon; falta en disco' });
      } else {
        reporte.faltantesEnDisco.push({ clave });
      }
    }
  }

  for (const [clave, archivo] of clavesDisco) {
    try {
      if (await storage.existe(clave)) {
        reporte.omitidosExistentes.push({ clave, archivo });
        continue;
      }
      if (!clavesDb.has(clave)) {
        reporte.omitidosSinReferencia.push({
          clave,
          archivo,
          motivo: 'archivo en disco sin referencia vigente en PostgreSQL'
        });
        // Aun así se puede migrar el objeto huérfano si se desea conservar bytes.
        // Por seguridad académica solo migrar claves referenciadas.
        continue;
      }

      const buffer = await fsp.readFile(archivo);
      const tipo = detectarTipo(buffer);
      if (!tipo) {
        reporte.fallidos.push({ clave, archivo, motivo: 'contenido no es JPEG/PNG/WEBP' });
        continue;
      }
      const ext = path.extname(clave).toLowerCase().replace('.', '');
      const extOk = ext === tipo.ext || (ext === 'jpeg' && tipo.ext === 'jpg');
      if (!extOk) {
        reporte.fallidos.push({
          clave,
          archivo,
          motivo: `extensión .${ext} no coincide con ${tipo.mime}`
        });
        continue;
      }

      if (opts.dryRun) {
        reporte.migrados.push({ clave, archivo, bytes: buffer.length, dryRun: true });
        continue;
      }

      await storage.subir({
        clave,
        buffer,
        contentType: tipo.mime
      });
      const leido = await storage.obtener(clave);
      if (!leido || leido.buffer.length !== buffer.length) {
        reporte.fallidos.push({
          clave,
          archivo,
          motivo: 'verificación post-subida falló (tamaño)'
        });
        continue;
      }
      reporte.migrados.push({ clave, archivo, bytes: buffer.length });
    } catch (error) {
      reporte.fallidos.push({
        clave,
        archivo,
        motivo: error.codigo || error.message
      });
    }
  }

  const resumen = {
    migrados: reporte.migrados.length,
    omitidosExistentes: reporte.omitidosExistentes.length,
    omitidosSinReferencia: reporte.omitidosSinReferencia.length,
    faltantesEnDisco: reporte.faltantesEnDisco.length,
    fallidos: reporte.fallidos.length,
    referenciasLocales: reporte.referenciasLocales.length,
    dryRun: opts.dryRun
  };

  const salida = path.join(API_ROOT, 'data', `migracion-medios-${Date.now()}.json`);
  await fsp.mkdir(path.dirname(salida), { recursive: true });
  await fsp.writeFile(
    salida,
    JSON.stringify({ resumen, detalle: reporte }, null, 2),
    'utf8'
  );

  console.log('Resumen:', resumen);
  console.log('Reporte:', salida);

  await pool.end();
  if (reporte.fallidos.length) process.exitCode = 2;
}

main().catch(async (error) => {
  console.error('Migración abortada:', error.message);
  try {
    await pool.end();
  } catch (_e) {
    // ignore
  }
  process.exit(1);
});
