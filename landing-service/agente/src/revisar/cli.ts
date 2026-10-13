/** npm run revisar -- <id>   (desde sitio/). Sale con código 1 si un control que bloquea falla. */
import { revisar, resumenRevision } from './revisar.ts';

const id = process.argv.slice(2).find(a => !a.startsWith('-'));
if (!id) { console.error('Uso: npm run revisar -- <evento>'); process.exit(2); }
try {
  const res = await revisar(id, { registrar: t => console.log(t) });
  console.log('\n' + resumenRevision(res));
  process.exit(res.ok ? 0 : 1);
} catch (e) {
  console.error(`No se pudo revisar "${id}": ${(e as Error).message}`);
  process.exit(1);
}
