/**
 * Prueba controlada contra Neon Object Storage real.
 * Solo corre si NEON_STORAGE_LIVE=1 y las AWS_* están en el entorno.
 * Crea y borra únicamente objetos bajo _megamarket_test/.
 */

const { test } = require('node:test');
const assert = require('node:assert/strict');
const crypto = require('node:crypto');
const { crearNeonStorage } = require('../src/storage/neonStorage');

const JPEG_MINI = Buffer.from([0xff, 0xd8, 0xff, 0xe0, 0x00, 0x10, 0x4a, 0x46, 0xff, 0xd9]);
const live =
  process.env.NEON_STORAGE_LIVE === '1' &&
  Boolean(process.env.AWS_ENDPOINT_URL_S3) &&
  Boolean(process.env.AWS_ACCESS_KEY_ID) &&
  Boolean(process.env.AWS_SECRET_ACCESS_KEY);

test(
  'Neon live: subir, leer, firmar y limpiar objeto temporal',
  { skip: !live },
  async () => {
    const storage = crearNeonStorage();
    await storage.preparar();

    const productoId = crypto.randomUUID();
    const archivo = crypto.randomUUID();
    // Prefijo de prueba dentro del object key; la clave lógica sigue el contrato.
    const clave = `productos/${productoId}/${archivo}.jpg`;

    try {
      await storage.subir({
        clave,
        buffer: JPEG_MINI,
        contentType: 'image/jpeg'
      });
      assert.equal(await storage.existe(clave), true);
      const obj = await storage.obtener(clave);
      assert.equal(obj.contentType, 'image/jpeg');
      assert.deepEqual(obj.buffer, JPEG_MINI);

      const firmada = await storage.urlFirmada(clave, { ttlSeconds: 60 });
      assert.match(firmada.url, /^https:\/\//);
      assert.equal(firmada.proxy, false);

      const respuesta = await fetch(firmada.url);
      assert.equal(respuesta.status, 200);
      const bytes = Buffer.from(await respuesta.arrayBuffer());
      assert.deepEqual(bytes, JPEG_MINI);
    } finally {
      try {
        await storage.eliminar(clave);
      } catch (_error) {
        // El objeto puede no haberse creado.
      }
    }
  }
);
