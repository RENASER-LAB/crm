/** Estado de cada evento en trabajo/<evento>/estado.json. */
import path from 'node:path';
import { promises as fs } from 'node:fs';
import type { Etapa, Informe } from '@rn/contratos';
import { escribirJSON, leerJSON, type Rutas } from './rutas.ts';

export type EtapaPanel = Etapa | 'en_cola' | 'interrumpido';
export const TERMINADAS: EtapaPanel[] = ['listo', 'fallo', 'interrumpido'];

/** Lo que ve la persona, en palabras simples. */
export const TEXTO_ETAPA: Record<EtapaPanel, string> = {
  en_cola: 'Esperando su turno',
  validando: 'Revisando los datos',
  medios: 'Revisando tus fotos',
  referencias: 'Mirando tus referencias',
  disenando: 'Diseñando las páginas',
  revisando: 'Revisando que todo funcione',
  exportando: 'Preparando el HTML',
  listo: 'Listo',
  fallo: 'Algo falló',
  interrumpido: 'Se interrumpió',
};
/** Nombre de cada página para el panel. */
export const NOMBRE_PAGINA = (v: string) => v === 'landing' ? 'Landing' : v === 'registro' ? 'Cuestionario' : v === 'gracias' ? 'Gracias' : v.charAt(0).toUpperCase() + v.slice(1);

export const ETAPAS_EN_CURSO: Etapa[] = ['validando', 'medios', 'referencias', 'disenando', 'revisando', 'exportando'];

export interface EstadoEvento {
  evento: string;
  trabajo_id: string;
  tipo: 'crear' | 'cambios';
  etapa: EtapaPanel;
  mensaje: string;
  historial: { etapa: EtapaPanel; mensaje: string; en: string }[];
  creado_en: string;
  actualizado_en: string;
  /** Versión publicada en salida/ (0 si todavía no hay ninguna). */
  version: number;
  informe?: Informe;
  /** Opciones del pedido de cambios en curso. */
  cambios?: { texto: string; pagina?: string };
}

export const rutaEstado = (r: Rutas, evento: string) => path.join(r.trabajo, evento, 'estado.json');
export const leerEstado = (r: Rutas, evento: string) => leerJSON<EstadoEvento>(rutaEstado(r, evento));
export const guardarEstado = (r: Rutas, e: EstadoEvento) => escribirJSON(rutaEstado(r, e.evento), { ...e, actualizado_en: new Date().toISOString() });

/** Eventos con brief (los que creó el panel o el CLI), sin la carpeta de borradores. */
export async function listarEventos(r: Rutas): Promise<string[]> {
  let dirs: string[] = [];
  try { dirs = await fs.readdir(r.trabajo); } catch { return []; }
  const ids: string[] = [];
  for (const d of dirs) {
    if (d.startsWith('_')) continue;
    try { await fs.access(path.join(r.trabajo, d, 'brief.json')); ids.push(d); } catch { /* sin brief */ }
  }
  return ids;
}

/** Al arrancar: lo que quedó a medias pasa a "interrumpido". */
export async function marcarInterrumpidos(r: Rutas) {
  for (const id of await listarEventos(r)) {
    const e = await leerEstado(r, id);
    if (e && !TERMINADAS.includes(e.etapa)) {
      const ahora = new Date().toISOString();
      await guardarEstado(r, { ...e, etapa: 'interrumpido', mensaje: 'El servidor se reinició mientras se creaba. Puedes intentarlo de nuevo.', historial: [...e.historial, { etapa: 'interrumpido', mensaje: TEXTO_ETAPA.interrumpido, en: ahora }] });
    }
  }
}
