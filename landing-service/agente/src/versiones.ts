/** Antes de un pedido de cambios: copia del evento y de su última revisión en trabajo/<id>/versiones/<n>/. */
import fs from 'node:fs';
import path from 'node:path';
import { rutas } from './rutas.ts';

export const versionesGuardadas = (id: string) => {
  const d = path.join(rutas(id).trabajo, 'versiones');
  return fs.existsSync(d) ? fs.readdirSync(d).filter(n => /^\d+$/.test(n)).map(Number).sort((a, b) => a - b) : [];
};

/** Número de la versión actual (1 si nunca se pidieron cambios). */
export const versionActual = (id: string) => (versionesGuardadas(id).at(-1) ?? 0) + 1;

export function guardarVersion(id: string): { numero: number; carpeta: string } {
  const r = rutas(id);
  const numero = versionActual(id);
  const carpeta = path.join(r.trabajo, 'versiones', String(numero));
  fs.mkdirSync(carpeta, { recursive: true });
  // El código del evento, sin los medios (no cambian con un pedido de cambios).
  fs.cpSync(r.evento, path.join(carpeta, 'evento'), { recursive: true, filter: f => !f.split(path.sep).includes('medios') });
  for (const f of ['revision.json', 'informe.json']) if (fs.existsSync(path.join(r.trabajo, f))) fs.copyFileSync(path.join(r.trabajo, f), path.join(carpeta, f));
  if (fs.existsSync(path.join(r.trabajo, 'capturas'))) fs.cpSync(path.join(r.trabajo, 'capturas'), path.join(carpeta, 'capturas'), { recursive: true });
  return { numero, carpeta };
}
