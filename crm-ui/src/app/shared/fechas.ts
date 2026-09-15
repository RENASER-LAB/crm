/**
 * Formateo de fechas para es-PE.
 *
 * Cuidado: `new Date('2026-10-20')` se interpreta como UTC y en Perú (UTC-5)
 * retrocede un día. Las cadenas de solo fecha se parsean a mano.
 */
const DIA = new Intl.DateTimeFormat('es-PE', { weekday: 'short', day: 'numeric', month: 'short' });
const HORA = new Intl.DateTimeFormat('es-PE', { hour: '2-digit', minute: '2-digit', hour12: false });
const FECHA_HORA = new Intl.DateTimeFormat('es-PE', {
  day: 'numeric',
  month: 'short',
  hour: '2-digit',
  minute: '2-digit',
  hour12: false,
});

/** '2026-10-20' → Date en hora local, sin corrimiento por zona horaria. */
export function fechaLocal(soloFecha: string): Date {
  const [anio, mes, dia] = soloFecha.split('-').map(Number);
  return new Date(anio, mes - 1, dia);
}

/** '2026-10-20' → 'lun, 20 oct' */
export function formatoDia(soloFecha?: string | null): string {
  if (!soloFecha) return '—';
  return DIA.format(fechaLocal(soloFecha));
}

/** ISO con hora → '20 oct, 14:15' */
export function formatoFechaHora(iso?: string | null): string {
  if (!iso) return '—';
  const d = new Date(iso);
  return isNaN(d.getTime()) ? '—' : FECHA_HORA.format(d);
}

/** ISO con hora → '14:15'. Es la hora que se muestra en el estado amarillo del escáner. */
export function formatoHora(iso?: string | null): string {
  if (!iso) return '—';
  const d = new Date(iso);
  return isNaN(d.getTime()) ? '—' : HORA.format(d);
}
