/** Interfaz entre el agente (agente/) y el panel (panel/). El agente la implementa; el panel solo la llama. */
import type { Brief } from './brief.ts';

export const ETAPAS = ['validando', 'medios', 'referencias', 'disenando', 'revisando', 'exportando', 'listo', 'fallo'] as const;
export type Etapa = typeof ETAPAS[number];

export interface Control { id: string; nombre: string; bloquea: boolean; ok: boolean; detalle?: string }

export interface Informe {
  evento: string;
  version: number;
  estado: 'listo' | 'fallo';
  etapa_fallo?: Etapa;
  /** En palabras simples, para mostrar en el panel. */
  mensaje: string;
  controles: Control[];
  avisos: string[];
  rondas: number;
  tokens: { entrada: number; salida: number; cache_lectura: number; cache_escritura: number };
  costo_usd: number;
  /** Rutas absolutas a las capturas finales (móvil y escritorio de cada página). */
  capturas: string[];
  /** Carpeta salida/<evento>/ y su .zip. */
  salida: string;
  zip: string;
}

export interface OpcionesGenerar {
  /** Pedido de cambios sobre un evento ya generado. */
  cambios?: string;
  pagina?: string;
  presupuestoUsd?: number;
  alEtapa?: (etapa: Etapa, mensaje: string) => void;
  signal?: AbortSignal;
}

/** Firma que exporta agente/src/index.ts: */
export type Generar = (brief: Brief, opciones?: OpcionesGenerar) => Promise<Informe>;
