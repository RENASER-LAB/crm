#!/usr/bin/env node
/**
 * Genera tickets de prueba firmados con Ed25519 y los imprime como códigos QR
 * en el terminal, para poder probar el escáner antes de que P2 entregue los
 * suyos.
 *
 * Emite la misma estructura que contracts/ticket-format.md:
 *   token = base64url(payload) + "." + base64url(firma)
 *
 * Uso:
 *   npm run qr:prueba              # par de claves nuevo en cada corrida
 *   npm run qr:prueba -- --guardar  # guarda la clave y la reutiliza
 *
 * La clave pública que imprime es la que hay que servir en
 * GET /api/checkin/clave-publica para que el escáner valide estos códigos.
 */
import { generateKeyPairSync, sign, randomUUID, createPrivateKey, createPublicKey } from 'node:crypto';
import { readFileSync, writeFileSync, existsSync } from 'node:fs';
import { fileURLToPath } from 'node:url';
import { dirname, join } from 'node:path';

const AQUI = dirname(fileURLToPath(import.meta.url));
const ARCHIVO_CLAVE = join(AQUI, '.clave-prueba.pem');
const guardar = process.argv.includes('--guardar');

let privateKey, publicKey;
if (guardar && existsSync(ARCHIVO_CLAVE)) {
  privateKey = createPrivateKey(readFileSync(ARCHIVO_CLAVE, 'utf8'));
  publicKey = createPublicKey(privateKey);
} else {
  ({ privateKey, publicKey } = generateKeyPairSync('ed25519'));
  if (guardar) {
    writeFileSync(ARCHIVO_CLAVE, privateKey.export({ type: 'pkcs8', format: 'pem' }));
  }
}

const spki = publicKey.export({ type: 'spki', format: 'der' });
const b64url = (b) => b.toString('base64').replace(/\+/g, '-').replace(/\//g, '_').replace(/=+$/, '');
const ahora = Math.floor(Date.now() / 1000);

function token({ exp = ahora + 3600, romper = false } = {}) {
  const payload = Buffer.from(JSON.stringify({
    v: 1, t: randomUUID(), a: randomUUID(), d: randomUUID(), e: exp,
  }));
  const firma = sign(null, payload, privateKey);
  if (romper) firma[0] ^= 0xff;
  return b64url(payload) + '.' + b64url(firma);
}

const casos = [
  ['VÁLIDO — debe salir verde', token()],
  ['VENCIDO — debe salir rojo', token({ exp: ahora - 3600 })],
  ['FIRMA ALTERADA — debe salir rojo', token({ romper: true })],
];

console.log('\nClave pública para GET /api/checkin/clave-publica:');
console.log('  SPKI (44 bytes, el formato de Java): ' + spki.toString('base64'));
console.log('  Crudo (32 bytes):                    ' + spki.subarray(12).toString('base64'));
console.log('\nEl escáner acepta cualquiera de las dos.\n');

let qr;
try {
  qr = (await import('qrcode')).default;
} catch {
  console.log('Instala el generador de imágenes para ver los códigos:\n  npm i -D qrcode\n');
  for (const [titulo, t] of casos) console.log(`--- ${titulo} ---\n${t}\n`);
  process.exit(0);
}

for (const [titulo, t] of casos) {
  console.log(`--- ${titulo} ---`);
  console.log(await qr.toString(t, { type: 'terminal', small: true }));
}
console.log('Escanea estos códigos desde el celular con la app en /escaner.\n');
