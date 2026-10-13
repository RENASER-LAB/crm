/** npm run capturar -- <id>   (desde sitio/). Exporta con el Pixel de prueba y saca capturas, sin correr los controles. */
import path from 'node:path';
import { revisar } from './revisar.ts';
import { rutas } from '../rutas.ts';

const id = process.argv.slice(2).find(a => !a.startsWith('-'));
if (!id) { console.error('Uso: npm run capturar -- <evento>'); process.exit(2); }
try {
  const res = await revisar(id, { soloCapturas: true, registrar: t => console.log(t) });
  const build = res.controles.find(c => c.id === 'build');
  if (build && !build.ok) { console.error(`El build falló:\n${build.detalle}`); process.exit(1); }
  console.log(`\nCapturas en ${path.join(rutas(id).trabajo, 'capturas')}:\n${res.capturas.map(c => `- ${path.basename(c)}`).join('\n')}`);
} catch (e) {
  console.error(`No se pudo capturar "${id}": ${(e as Error).message}`);
  process.exit(1);
}
