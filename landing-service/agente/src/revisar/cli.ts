/** npm run revisar -- <id>   (desde sitio/). Sale con código 1 si un control que bloquea falla. */
import fs from 'node:fs';
import { revisar, resumenRevision } from './revisar.ts';

const id = process.argv.slice(2).find(a => !a.startsWith('-'));
if (!id) { console.error('Uso: npm run revisar -- <evento>'); process.exit(2); }

// Dentro de la sesión de diseño (disenar.ts) la revisión tiene un máximo de rondas: el contador va en un archivo.
const contador = process.env.RN_REVISIONES_ARCHIVO, maximo = Number(process.env.RN_MAX_REVISIONES);
if (contador && maximo > 0) {
  const hechas = Number(fs.existsSync(contador) ? fs.readFileSync(contador, 'utf8') : 0) || 0;
  if (hechas >= maximo) {
    console.error(`Ya corriste la revisión ${maximo} veces, el máximo. Cierra con tu resumen: el sistema la corre una vez más al final.`);
    process.exit(3);
  }
  fs.writeFileSync(contador, String(hechas + 1));
}
try {
  const res = await revisar(id, { registrar: t => console.log(t) });
  console.log('\n' + resumenRevision(res));
  process.exit(res.ok ? 0 : 1);
} catch (e) {
  console.error(`No se pudo revisar "${id}": ${(e as Error).message}`);
  process.exit(1);
}
