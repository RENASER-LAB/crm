/** npm run generar -- trabajo/<id>/brief.json [--cambios "texto"] [--pagina landing|corta|registro|gracias] [--retomar] [--simular] [--presupuesto 2.5] */
import '../env.ts';
import fs from 'node:fs';
import path from 'node:path';
import { generar } from '../index.ts';

const args = process.argv.slice(2);
const valor = (n: string) => { const i = args.indexOf(n); return i >= 0 ? args[i + 1] : undefined; };
const archivo = args.find((a, i) => !a.startsWith('--') && !['--cambios', '--pagina', '--presupuesto'].includes(args[i - 1]));
if (!archivo) { console.error('Uso: npm run generar -- trabajo/<evento>/brief.json [--cambios "…"] [--pagina x] [--retomar] [--simular] [--presupuesto 2.5]'); process.exit(2); }
const ruta = path.resolve(process.env.INIT_CWD ?? process.cwd(), archivo);
if (!fs.existsSync(ruta)) { console.error(`No existe ${ruta}`); process.exit(2); }

const brief = JSON.parse(fs.readFileSync(ruta, 'utf8'));
const ac = new AbortController();
process.on('SIGINT', () => { console.log('\nCancelando…'); ac.abort(); });
let ultima = '';
const inf = await generar(brief, {
  cambios: valor('--cambios'), pagina: valor('--pagina'), simular: args.includes('--simular'), retomar: args.includes('--retomar'),
  presupuestoUsd: valor('--presupuesto') ? Number(valor('--presupuesto')) : undefined,
  baseMedios: path.dirname(ruta), signal: ac.signal,
  alEtapa: (e, m) => { const l = `[${e}] ${m}`; if (l !== ultima) console.log(l); ultima = l; },
});
console.log('');
console.log(inf.estado === 'listo' ? `✓ ${inf.mensaje}` : `✗ ${inf.mensaje}`);
for (const c of inf.controles.filter(x => !x.ok && x.bloquea)) console.log(`  ${c.bloquea ? '✗' : '!'} ${c.nombre}${c.detalle ? ` — ${c.detalle}` : ''}`);
for (const a of inf.avisos) console.log(`  ! ${a}`);
console.log(`Versión ${inf.version} · ${inf.rondas} revisiones · ${inf.tokens.entrada + inf.tokens.cache_lectura} tokens de entrada, ${inf.tokens.salida} de salida · ≈ ${inf.costo_usd.toFixed(2)} USD`);
if (inf.estado === 'listo') console.log(`HTML: ${inf.salida}\nZip:  ${inf.zip}\nVer:  cd sitio && npm run ver -- ${inf.evento}`);
process.exit(inf.estado === 'listo' ? 0 : 1);
