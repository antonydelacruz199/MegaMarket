/**
 * Almacén S3-compatible contra Neon Object Storage.
 * Las claves lógicas siguen siendo productos/{id}/{uuid}.ext y entregas/{id}/{uuid}.ext.
 * En S3: bucket según prefijo; object key = resto de la ruta (sin el prefijo).
 */

const {
  S3Client,
  PutObjectCommand,
  HeadObjectCommand,
  GetObjectCommand,
  DeleteObjectCommand,
  HeadBucketCommand
} = require('@aws-sdk/client-s3');
const { getSignedUrl } = require('@aws-sdk/s3-request-presigner');
const { esClaveRemotaProducto, esClaveRemotaEntrega } = require('./keys');

const MIME_POR_EXTENSION = Object.freeze({
  jpg: 'image/jpeg',
  jpeg: 'image/jpeg',
  png: 'image/png',
  webp: 'image/webp'
});

function errorAlmacen(mensaje, codigo) {
  const error = new Error(mensaje);
  error.codigo = codigo;
  return error;
}

function envolverS3(causa, accion) {
  const error = new Error(`No se pudo ${accion} la imagen en Neon Object Storage`);
  error.codigo = 'STORAGE_ERROR';
  if (causa) {
    error.causaCodigo = causa.name || causa.Code || causa.code;
    error.causaHttp = causa.$metadata && causa.$metadata.httpStatusCode;
  }
  return error;
}

function normalizarClave(clave) {
  if (typeof clave !== 'string') return '';
  if (clave.includes('\0') || clave.includes('\\') || clave.includes('..')) return '';
  const limpia = clave.trim();
  if (!esClaveRemotaProducto(limpia) && !esClaveRemotaEntrega(limpia)) return '';
  return limpia;
}

function mimeDeClave(clave) {
  const coincidencia = String(clave).toLowerCase().match(/\.(jpeg|jpg|png|webp)$/);
  if (!coincidencia) return null;
  return MIME_POR_EXTENSION[coincidencia[1]];
}

function requerirEnv(nombre) {
  const valor = String(process.env[nombre] || '').trim();
  if (!valor) {
    throw errorAlmacen(`Falta ${nombre} para MEDIA_STORAGE=neon`, 'STORAGE_CONFIG');
  }
  return valor;
}

/**
 * Clave lógica → bucket + object key.
 * productos/{id}/{uuid}.jpg → bucket productos, key {id}/{uuid}.jpg
 */
function resolverUbicacion(clave, buckets) {
  const limpia = normalizarClave(clave);
  if (!limpia) {
    throw errorAlmacen('Referencia de imagen inválida', 'CLAVE_INVALIDA');
  }
  const barra = limpia.indexOf('/');
  const prefijo = limpia.slice(0, barra);
  const objectKey = limpia.slice(barra + 1);
  if (!objectKey || objectKey.includes('..')) {
    throw errorAlmacen('Referencia de imagen inválida', 'CLAVE_INVALIDA');
  }
  if (prefijo === 'productos') {
    return { clave: limpia, bucket: buckets.productos, objectKey };
  }
  if (prefijo === 'entregas') {
    return { clave: limpia, bucket: buckets.entregas, objectKey };
  }
  throw errorAlmacen('Referencia de imagen inválida', 'CLAVE_INVALIDA');
}

function crearClienteS3(opciones = {}) {
  if (opciones.client) return opciones.client;

  const endpoint = opciones.endpoint || requerirEnv('AWS_ENDPOINT_URL_S3');
  const region = opciones.region || requerirEnv('AWS_REGION');
  const accessKeyId = opciones.accessKeyId || requerirEnv('AWS_ACCESS_KEY_ID');
  const secretAccessKey = opciones.secretAccessKey || requerirEnv('AWS_SECRET_ACCESS_KEY');

  return new S3Client({
    region,
    endpoint,
    credentials: { accessKeyId, secretAccessKey },
    forcePathStyle: true,
    requestChecksumCalculation: 'WHEN_REQUIRED'
  });
}

function crearNeonStorage(opciones = {}) {
  const client = crearClienteS3(opciones);
  const firmarUrl = opciones.presignFn || getSignedUrl;
  const buckets = {
    productos: String(
      opciones.bucketProductos ||
        process.env.MEDIA_BUCKET_PRODUCTOS ||
        'productos'
    ).trim(),
    entregas: String(
      opciones.bucketEntregas ||
        process.env.MEDIA_BUCKET_ENTREGAS ||
        'entregas'
    ).trim()
  };
  if (!buckets.productos || !buckets.entregas) {
    throw errorAlmacen('Buckets de medios no configurados', 'STORAGE_CONFIG');
  }

  const maxConfigurado = Number(
    opciones.maxBytes !== undefined ? opciones.maxBytes : process.env.MEDIA_MAX_BYTES
  );
  const maxBytes = Number.isFinite(maxConfigurado) && maxConfigurado > 0
    ? maxConfigurado
    : 5 * 1024 * 1024;

  async function preparar() {
    for (const nombre of [buckets.productos, buckets.entregas]) {
      try {
        await client.send(new HeadBucketCommand({ Bucket: nombre }));
      } catch (error) {
        if (error.codigo) throw error;
        const http = error.$metadata && error.$metadata.httpStatusCode;
        if (http === 404 || error.name === 'NotFound' || error.Code === 'NoSuchBucket') {
          throw errorAlmacen(
            `Bucket "${nombre}" no existe en Neon Object Storage`,
            'STORAGE_CONFIG'
          );
        }
        if (http === 403 || error.name === 'AccessDenied' || error.Code === 'AccessDenied') {
          throw errorAlmacen(
            `Sin permiso para el bucket "${nombre}"`,
            'STORAGE_CONFIG'
          );
        }
        throw envolverS3(error, 'verificar el bucket');
      }
    }
  }

  async function existe(clave) {
    const { bucket, objectKey } = resolverUbicacion(clave, buckets);
    try {
      await client.send(new HeadObjectCommand({ Bucket: bucket, Key: objectKey }));
      return true;
    } catch (error) {
      if (error.codigo) throw error;
      const http = error.$metadata && error.$metadata.httpStatusCode;
      if (http === 404 || error.name === 'NotFound' || error.Code === 'NotFound') {
        return false;
      }
      throw envolverS3(error, 'comprobar');
    }
  }

  async function subir({ clave, buffer, contentType }) {
    if (!Buffer.isBuffer(buffer) || buffer.length === 0) {
      throw errorAlmacen('El archivo de imagen no es válido', 'ARCHIVO_INVALIDO');
    }
    if (buffer.length > maxBytes) {
      throw errorAlmacen('El archivo supera el máximo permitido', 'ARCHIVO_DEMASIADO_GRANDE');
    }

    const { clave: limpia, bucket, objectKey } = resolverUbicacion(clave, buckets);
    const mime = mimeDeClave(limpia);
    const declarado = String(contentType || '').split(';')[0].trim().toLowerCase();
    if (!declarado || declarado !== mime) {
      throw errorAlmacen('Content-Type no coincide con la clave', 'MIME_INVALIDO');
    }

    if (await existe(limpia)) {
      throw errorAlmacen('La imagen ya existe', 'OBJETO_EXISTENTE');
    }

    try {
      await client.send(
        new PutObjectCommand({
          Bucket: bucket,
          Key: objectKey,
          Body: buffer,
          ContentType: mime,
          ContentLength: buffer.length,
          CacheControl: 'private, max-age=60'
        })
      );
      return { clave: limpia };
    } catch (error) {
      if (error.codigo) throw error;
      throw envolverS3(error, 'guardar');
    }
  }

  async function obtener(clave) {
    const { clave: limpia, bucket, objectKey } = resolverUbicacion(clave, buckets);
    try {
      const respuesta = await client.send(
        new GetObjectCommand({ Bucket: bucket, Key: objectKey })
      );
      const bytes = await respuesta.Body.transformToByteArray();
      return {
        buffer: Buffer.from(bytes),
        contentType: respuesta.ContentType || mimeDeClave(limpia)
      };
    } catch (error) {
      if (error.codigo) throw error;
      const http = error.$metadata && error.$metadata.httpStatusCode;
      if (http === 404 || error.name === 'NoSuchKey' || error.Code === 'NoSuchKey') {
        return null;
      }
      throw envolverS3(error, 'leer');
    }
  }

  async function urlFirmada(clave, { ttlSeconds = 900 } = {}) {
    const { clave: limpia, bucket, objectKey } = resolverUbicacion(clave, buckets);
    if (!(await existe(limpia))) {
      throw errorAlmacen('Objeto no encontrado', 'OBJETO_NO_ENCONTRADO');
    }
    const ttl = Number(ttlSeconds) > 0 ? Math.min(Number(ttlSeconds), 7 * 24 * 3600) : 900;
    try {
      const url = await firmarUrl(
        client,
        new GetObjectCommand({
          Bucket: bucket,
          Key: objectKey,
          ResponseCacheControl: 'private, max-age=60'
        }),
        { expiresIn: ttl }
      );
      const expira = Date.now() + ttl * 1000;
      return {
        url,
        expiraEn: new Date(expira).toISOString(),
        proxy: false
      };
    } catch (error) {
      if (error.codigo) throw error;
      throw envolverS3(error, 'firmar');
    }
  }

  async function eliminar(clave) {
    const { clave: limpia, bucket, objectKey } = resolverUbicacion(clave, buckets);
    if (!(await existe(limpia))) {
      throw errorAlmacen('Objeto no encontrado', 'OBJETO_NO_ENCONTRADO');
    }
    try {
      await client.send(new DeleteObjectCommand({ Bucket: bucket, Key: objectKey }));
      return { clave: limpia, eliminado: true };
    } catch (error) {
      if (error.codigo) throw error;
      throw envolverS3(error, 'eliminar');
    }
  }

  return {
    name: 'neon',
    preparar,
    subir,
    existe,
    obtener,
    urlFirmada,
    eliminar,
    /** Solo pruebas / migración: inspecciona bucket y object key. */
    _resolverUbicacion(clave) {
      return resolverUbicacion(clave, buckets);
    }
  };
}

module.exports = {
  crearNeonStorage,
  resolverUbicacion,
  normalizarClave
};
