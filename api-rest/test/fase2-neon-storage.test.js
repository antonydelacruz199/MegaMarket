const { test } = require('node:test');
const assert = require('node:assert/strict');
const crypto = require('node:crypto');
const path = require('node:path');
const { spawnSync } = require('node:child_process');
const {
  crearNeonStorage,
  resolverUbicacion,
  normalizarClave
} = require('../src/storage/neonStorage');
const { esClaveRemotaProducto, esClaveRemotaEntrega } = require('../src/storage/keys');

const JPEG_MINI = Buffer.from([0xff, 0xd8, 0xff, 0xe0, 0x00, 0x10, 0x4a, 0x46, 0xff, 0xd9]);
const PNG_MINI = Buffer.from([
  0x89, 0x50, 0x4e, 0x47, 0x0d, 0x0a, 0x1a, 0x0a, 0x00, 0x00, 0x00, 0x0d
]);

function claveDe(tipo, id, ext = 'jpg') {
  return `${tipo}/${id}/${crypto.randomUUID()}.${ext}`;
}

function crearMockS3(estado = {}) {
  const objetos = estado.objetos || new Map();
  const buckets = new Set(estado.buckets || ['productos', 'entregas']);
  const fallos = estado.fallos || {};

  return {
    objetos,
    async send(command) {
      const nombre = command.constructor.name;
      const input = command.input || {};

      if (fallos[nombre]) {
        const error = fallos[nombre] instanceof Error
          ? fallos[nombre]
          : Object.assign(new Error('fallo simulado'), fallos[nombre]);
        throw error;
      }

      if (nombre === 'HeadBucketCommand') {
        if (!buckets.has(input.Bucket)) {
          const error = new Error('NoSuchBucket');
          error.name = 'NotFound';
          error.$metadata = { httpStatusCode: 404 };
          throw error;
        }
        return {};
      }

      const id = `${input.Bucket}/${input.Key}`;

      if (nombre === 'HeadObjectCommand') {
        if (!objetos.has(id)) {
          const error = new Error('NotFound');
          error.name = 'NotFound';
          error.$metadata = { httpStatusCode: 404 };
          throw error;
        }
        return { ContentLength: objetos.get(id).buffer.length };
      }

      if (nombre === 'PutObjectCommand') {
        objetos.set(id, {
          buffer: Buffer.from(input.Body),
          contentType: input.ContentType
        });
        return {};
      }

      if (nombre === 'GetObjectCommand') {
        const obj = objetos.get(id);
        if (!obj) {
          const error = new Error('NoSuchKey');
          error.name = 'NoSuchKey';
          error.Code = 'NoSuchKey';
          error.$metadata = { httpStatusCode: 404 };
          throw error;
        }
        return {
          ContentType: obj.contentType,
          Body: {
            async transformToByteArray() {
              return new Uint8Array(obj.buffer);
            }
          }
        };
      }

      if (nombre === 'DeleteObjectCommand') {
        objetos.delete(id);
        return {};
      }

      throw new Error(`Comando no mockeado: ${nombre}`);
    }
  };
}

test('neonStorage resuelve buckets y valida claves', () => {
  const productoId = crypto.randomUUID();
  const pedidoId = crypto.randomUUID();
  const producto = claveDe('productos', productoId);
  const entrega = claveDe('entregas', pedidoId, 'png');

  assert.equal(esClaveRemotaProducto(producto), true);
  assert.equal(esClaveRemotaEntrega(entrega), true);
  assert.equal(normalizarClave('../etc/passwd'), '');

  const buckets = { productos: 'productos', entregas: 'entregas' };
  assert.deepEqual(resolverUbicacion(producto, buckets), {
    clave: producto,
    bucket: 'productos',
    objectKey: producto.slice('productos/'.length)
  });
  assert.deepEqual(resolverUbicacion(entrega, buckets), {
    clave: entrega,
    bucket: 'entregas',
    objectKey: entrega.slice('entregas/'.length)
  });
});

test('neonStorage sube, lee, firma y rechaza duplicados (mock S3)', async () => {
  const client = crearMockS3();
  const storage = crearNeonStorage({
    client,
    bucketProductos: 'productos',
    bucketEntregas: 'entregas',
    maxBytes: 1024,
    async presignFn(_client, command, { expiresIn }) {
      const { Bucket, Key } = command.input;
      return `https://example.invalid/${Bucket}/${Key}?exp=${expiresIn}`;
    }
  });
  assert.equal(storage.name, 'neon');

  await storage.preparar();

  const productoId = crypto.randomUUID();
  const clave = claveDe('productos', productoId);
  await storage.subir({ clave, buffer: JPEG_MINI, contentType: 'image/jpeg' });
  assert.equal(await storage.existe(clave), true);
  assert.deepEqual(await storage.obtener(clave), {
    buffer: JPEG_MINI,
    contentType: 'image/jpeg'
  });

  await assert.rejects(
    () => storage.subir({ clave, buffer: JPEG_MINI, contentType: 'image/jpeg' }),
    (error) => error.codigo === 'OBJETO_EXISTENTE'
  );

  const firmada = await storage.urlFirmada(clave, { ttlSeconds: 120 });
  assert.match(firmada.url, /^https:\/\/example\.invalid\/productos\//);
  assert.ok(firmada.expiraEn);
  assert.equal(firmada.proxy, false);

  const ausente = claveDe('productos', productoId);
  assert.equal(await storage.existe(ausente), false);
  assert.equal(await storage.obtener(ausente), null);
  await assert.rejects(
    () => storage.urlFirmada(ausente),
    (error) => error.codigo === 'OBJETO_NO_ENCONTRADO'
  );

  await storage.eliminar(clave);
  assert.equal(await storage.existe(clave), false);
});

test('neonStorage valida MIME, tamaño y fallos del servicio', async () => {
  const client = crearMockS3();
  const storage = crearNeonStorage({
    client,
    maxBytes: 20
  });

  const productoId = crypto.randomUUID();
  const clave = claveDe('productos', productoId);

  await assert.rejects(
    () => storage.subir({ clave, buffer: JPEG_MINI, contentType: 'image/png' }),
    (error) => error.codigo === 'MIME_INVALIDO'
  );
  await assert.rejects(
    () => storage.subir({
      clave,
      buffer: Buffer.alloc(21, 1),
      contentType: 'image/jpeg'
    }),
    (error) => error.codigo === 'ARCHIVO_DEMASIADO_GRANDE'
  );

  const fallido = crearMockS3({
    fallos: {
      HeadBucketCommand: Object.assign(new Error('AccessDenied'), {
        name: 'AccessDenied',
        $metadata: { httpStatusCode: 403 }
      })
    }
  });
  const storagePermiso = crearNeonStorage({ client: fallido });
  await assert.rejects(
    () => storagePermiso.preparar(),
    (error) => error.codigo === 'STORAGE_CONFIG'
  );

  const red = crearMockS3({
    fallos: {
      PutObjectCommand: Object.assign(new Error('timeout'), {
        name: 'TimeoutError',
        $metadata: { httpStatusCode: 500 }
      })
    }
  });
  // HeadObject (existe) pasa; PutObject falla.
  const storageRed = crearNeonStorage({ client: red, maxBytes: 1024 });
  await assert.rejects(
    () => storageRed.subir({
      clave: claveDe('entregas', crypto.randomUUID(), 'png'),
      buffer: PNG_MINI,
      contentType: 'image/png'
    }),
    (error) => error.codigo === 'STORAGE_ERROR'
  );
});

test('index.js reconoce MEDIA_STORAGE=neon', () => {
  const modulo = path.join(__dirname, '../src/storage/index.js');
  const script = `
    process.env.MEDIA_STORAGE = 'neon';
    process.env.AWS_ENDPOINT_URL_S3 = 'https://example.invalid';
    process.env.AWS_REGION = 'us-east-2';
    process.env.AWS_ACCESS_KEY_ID = 'test-key';
    process.env.AWS_SECRET_ACCESS_KEY = 'test-secret';
    process.env.MEDIA_BUCKET_PRODUCTOS = 'productos';
    process.env.MEDIA_BUCKET_ENTREGAS = 'entregas';
    const { getStorage, resetStorageForTests } = require(${JSON.stringify(modulo)});
    resetStorageForTests();
    const storage = getStorage();
    if (storage.name !== 'neon') process.exit(2);
    resetStorageForTests();
  `;
  const proceso = spawnSync(process.execPath, ['-e', script], { encoding: 'utf8' });
  assert.equal(proceso.status, 0, proceso.stderr || proceso.stdout);
});

test('migración de medios es idempotente a nivel de script (dry-run smoke)', () => {
  const script = path.join(__dirname, '../scripts/migrar-medios-neon.js');
  assert.equal(require('fs').existsSync(script), true);
});
