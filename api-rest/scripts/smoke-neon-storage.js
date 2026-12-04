require('dotenv').config();
const crypto = require('crypto');
const pool = require('../src/database');
const { crearNeonStorage } = require('../src/storage/neonStorage');

const JPEG_MINI = Buffer.from([0xff, 0xd8, 0xff, 0xe0, 0x00, 0x10, 0x4a, 0x46, 0xff, 0xd9]);

async function main() {
  const db = await pool.query(
    `SELECT current_database() AS db,
            current_setting('server_version') AS ver,
            (SELECT count(*)::int FROM information_schema.tables
              WHERE table_schema = 'public' AND table_type = 'BASE TABLE') AS tablas`
  );
  console.log('postgres', db.rows[0]);

  const storage = crearNeonStorage();
  await storage.preparar();
  console.log('buckets_ok', true);

  const productoId = crypto.randomUUID();
  const archivo = crypto.randomUUID();
  const clave = `productos/${productoId}/${archivo}.jpg`;

  try {
    await storage.subir({ clave, buffer: JPEG_MINI, contentType: 'image/jpeg' });
    const existe = await storage.existe(clave);
    const obj = await storage.obtener(clave);
    const firmada = await storage.urlFirmada(clave, { ttlSeconds: 60 });
    const http = await fetch(firmada.url);
    const bytes = Buffer.from(await http.arrayBuffer());
    console.log('upload_ok', {
      existe,
      bytes: obj.buffer.length,
      firmadaHttp: http.status,
      firmadaBytes: bytes.length,
      match: bytes.equals(JPEG_MINI)
    });
  } finally {
    try {
      await storage.eliminar(clave);
      console.log('cleanup_ok', true);
    } catch (error) {
      console.log('cleanup_error', error.codigo || error.message);
    }
    await pool.end();
  }
}

main().catch(async (error) => {
  console.error('SMOKE_FAIL', error.codigo || error.message);
  try {
    await pool.end();
  } catch (_e) {
    // ignore
  }
  process.exit(1);
});
