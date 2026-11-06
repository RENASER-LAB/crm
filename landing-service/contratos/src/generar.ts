/** Interfaz entre el agente (agente/) y el panel (panel/). El agente la implementa; el panel solo la llama. */
import type { Brief } from './brief.ts';

export const ETAPAS = ['validando', 'medios', 'referencias', 'disenando', 'revisando', 'exportando', 'listo', 'fallo'] as const;
export type Etapa = typeof ETAPAS[number];

export interface Control { id: string; nombre: string; bloquea: boolean; ok: boolean; detalle?: string }

/**
 * Por qué se cortó el diseño, para que el panel lo diga claro:
 * - sin_saldo: la cuenta de OpenAI se quedó sin créditos (o llegó a su tope de gasto);
 * - clave: la clave, la cuenta o el modelo de OpenAI no sirven;
 * - saturado: OpenAI limitó o rechazó las llamadas por un rato;
 * - tope: se llegó al tope de pasos del diseño.
 */
export const CAUSAS_CORTE = ['sin_saldo', 'clave', 'saturado', 'tope'] as const;
export type CausaCorte = typeof CAUSAS_CORTE[number];

export interface Informe {
  evento: string;
  version: number;
  estado: 'listo' | 'fallo';
  etapa_fallo?: Etapa;
  /** Si el diseño se cortó por algo de afuera (saldo, clave, tope). También va cuando se rescató lo hecho. */
  causa?: CausaCorte;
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
  /**
   * Reintento de una creación que no terminó (sin saldo, tope, servidor reiniciado): no falla porque el
   * evento ya exista y el agente sigue con lo que quedó escrito en vez de empezar de cero.
   */
  retomar?: boolean;
  alEtapa?: (etapa: Etapa, mensaje: string) => void;
  signal?: AbortSignal;
}

/** Firma que exporta agente/src/index.ts: */
export type Generar = (brief: Brief, opciones?: OpcionesGenerar) => Promise<Informe>;
