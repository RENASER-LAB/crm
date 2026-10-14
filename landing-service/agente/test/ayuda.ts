import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { execFileSync } from 'node:child_process';

/** Copia el repositorio de prueba a una carpeta temporal y apunta RN_RAIZ ahí. */
export function raizTemporal(): string {
  const destino = fs.mkdtempSync(path.join(os.tmpdir(), 'rn-agente-'));
  fs.cpSync(path.join(import.meta.dirname, 'fixtures/raiz'), destino, { recursive: true });
  process.env.RN_RAIZ = destino;
  return destino;
}

/** Exporta la plantilla de salida como lo haría el sitio (sin Astro). */
export function exportarFixture(raiz: string, id = 'prueba') {
  execFileSync('node', ['exportar.mjs', id, '--pixel', 'stub', '--registro-url', ''], { cwd: path.join(raiz, 'sitio') });
}

/** Brief válido de prueba. */
export const briefBase = (cambios: Record<string, unknown> = {}) => ({
  evento: 'prueba-dos',
  campana: 'Alquimia para Crear Riqueza',
  sesiones: [{ id: 'aqp', ciudad: 'Arequipa', lugar: 'Teatro Fénix', fecha: '2099-03-14', hora_inicio: '18:00', hora_fin: '21:00' }],
  acceso: { tipo: 'gratuito', cupos: 30 },
  ponentes: ['kelin'],
  indicaciones: 'Más sobrio que el anterior.',
  registro: { modo: 'cuestionario', filtro: true, cuestionario: 'sitio/src/eventos/prueba/registro/cuestionario.json' },
  seguimiento: { prefijo_eventos: 'Prueba' },
  ...cambios,
});
