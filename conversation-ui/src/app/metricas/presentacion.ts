import { Metrics } from '../types';

export const SIN_DATO = 'sin dato';

/** Costo total: si hay ejecuciones sin costo, el total es desconocido, nunca 0. */
export function totalCostLabel(metrics: Metrics): string {
  if (metrics.unknown_cost_executions > 0 || metrics.total_cost === null || metrics.total_cost === undefined) return SIN_DATO;
  return money(metrics.total_cost);
}

export function knownCostNote(metrics: Metrics): string {
  if (metrics.unknown_cost_executions <= 0) return 'Todas las ejecuciones tienen costo registrado.';
  const n = metrics.unknown_cost_executions;
  return `${n} ${n === 1 ? 'ejecución' : 'ejecuciones'} sin costo registrado. Costo conocido hasta ahora: ${money(metrics.known_cost)} (no es el total).`;
}

export function money(value: number): string {
  return value.toLocaleString('es-PE', { minimumFractionDigits: 2, maximumFractionDigits: 4 });
}

export function latencyLabel(ms: number | null | undefined): string {
  if (ms === null || ms === undefined) return SIN_DATO;
  return ms < 1000 ? `${ms} ms` : `${(ms / 1000).toLocaleString('es-PE', { maximumFractionDigits: 1 })} s`;
}

export function countLabel(value: number | null | undefined): string {
  return value === null || value === undefined ? SIN_DATO : value.toLocaleString('es-PE');
}

/** Periodo de los últimos `days` días que termina ahora. */
export function lastDays(days: number, now: number): { desde: string; hasta: string } {
  return { desde: new Date(now - days * 86_400_000).toISOString(), hasta: new Date(now).toISOString() };
}

export const operationLabels: Record<string, string> = { INSCRIBIR: 'Inscripciones', CONSULTAR: 'Consultas', CANCELAR: 'Cancelaciones' };
