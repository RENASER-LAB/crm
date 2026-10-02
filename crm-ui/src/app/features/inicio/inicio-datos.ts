import type { DiaDetalle, EventoAdminResumen } from '../../core/eventos/gestion-eventos';
import type { ClaveIndicador, Indicador, PanelIndicadores, Periodo } from '../../core/panel/panel.service';
import type { NombreIcono } from '../../shared/icono';
import { describirVariacion, miles } from '../../shared/numeros';

/**
 * Cuentas puras de la pantalla de Inicio: saludo, próximo evento y cuenta regresiva.
 *
 * Perú no cambia de hora en verano: la hora de pared de un evento es siempre UTC-5, así que
 * un «2026-09-26 09:00» se convierte en instante sin depender de la zona del navegador.
 */

const LIMA = 'America/Lima';

/** Hora (0–23) en Lima. */
export function horaEnLima(ahora: Date): number {
  const h = new Intl.DateTimeFormat('en-GB', { timeZone: LIMA, hour: '2-digit', hourCycle: 'h23' }).format(ahora);
  return Number(h) % 24;
}

export function saludo(hora: number): string {
  if (hora >= 5 && hora < 12) return 'Buenos días';
  if (hora >= 12 && hora < 19) return 'Buenas tardes';
  return 'Buenas noches';
}

/** «jueves, 24 de septiembre», en Lima. */
export function fechaLarga(ahora: Date): string {
  return new Intl.DateTimeFormat('es-PE', { timeZone: LIMA, weekday: 'long', day: 'numeric', month: 'long' }).format(ahora);
}

/** Fecha y hora de pared del evento → instante. */
export function instanteLima(fecha: string, hora: string): Date {
  return new Date(`${fecha}T${hora.slice(0, 5)}:00-05:00`);
}

/**
 * El evento que toca mirar: el que el equipo eligió arriba si todavía viene, y si no el que
 * empieza antes entre los que no han terminado. Los publicados van primero: un borrador
 * rara vez es «el próximo evento» para la gente de la puerta.
 */
export function elegirProximo(
  lista: readonly EventoAdminResumen[],
  hoy: string,
  elegido: string | null = null,
): EventoAdminResumen | null {
  const vigentes = lista.filter((e) => e.primerDia && (e.ultimoDia ?? e.primerDia) >= hoy);
  const delSelector = elegido ? vigentes.find((e) => e.id === elegido) : undefined;
  if (delSelector) return delSelector;
  return (
    [...vigentes].sort(
      (a, b) => Number(b.publicado) - Number(a.publicado) || a.primerDia!.localeCompare(b.primerDia!),
    )[0] ?? null
  );
}

/** El primer día que todavía no terminó. */
export function proximoDia(dias: readonly DiaDetalle[], ahora: Date): DiaDetalle | null {
  return (
    [...dias]
      .sort((a, b) => (a.fecha + a.inicio).localeCompare(b.fecha + b.inicio))
      .find((d) => instanteLima(d.fecha, d.fin) > ahora) ?? null
  );
}

/** «Faltan 3 días», «Falta 1 día y 4 h», «Faltan 2 h 15 min», «Faltan 8 min», «En curso». */
export function cuentaRegresiva(inicio: Date, fin: Date, ahora: Date): string {
  if (ahora >= fin) return 'Terminó';
  if (ahora >= inicio) return 'En curso ahora';
  const min = Math.ceil((inicio.getTime() - ahora.getTime()) / 60_000);
  const dias = Math.floor(min / 1440);
  const horas = Math.floor((min % 1440) / 60);
  const minutos = min % 60;
  if (dias >= 2) return `Faltan ${dias} días`;
  if (dias === 1) return horas ? `Falta 1 día y ${horas} h` : 'Falta 1 día';
  if (horas > 0) return minutos ? `Faltan ${horas} h ${minutos} min` : horas === 1 ? 'Falta 1 h' : `Faltan ${horas} h`;
  return minutos === 1 ? 'Falta 1 min' : `Faltan ${minutos} min`;
}

/** Una línea amable bajo el saludo, según lo que hay pendiente. */
export function lineaDelDia(pendientes: number | null, hayEventoHoy: boolean): string {
  if (pendientes && pendientes > 0) {
    return pendientes === 1
      ? 'Hay 1 conversación esperando respuesta. Empecemos por ahí.'
      : `Hay ${pendientes} conversaciones esperando respuesta. Empecemos por ahí.`;
  }
  if (hayEventoHoy) return 'Hoy hay evento. Que todo salga muy bien.';
  return 'Todo en orden por ahora. Aquí tienes el resumen del día.';
}

// ------------------------------------------------------------------ tarjetas de indicadores

export interface TarjetaIndicador {
  clave: ClaveIndicador;
  etiqueta: string;
  icono: NombreIcono;
  /** Uno de los seis tonos de styles.scss (`--tono-N-*`). */
  tono: number;
  /** Ya formateado: «1,248», o «—» si no hay cifra que dar. */
  valor: string;
  variacion: { direccion: 'sube' | 'baja' | 'igual'; texto: string } | null;
  /** La línea de abajo: contra qué se compara, o qué es la cifra. */
  pie: string;
  /** Solo en la asistencia: de qué evento es. */
  detalle: string | null;
  enlace: string;
  queryParams: Record<string, string> | null;
  /** Al abrir la asistencia se elige su evento en el selector de arriba, como haría la persona. */
  eventoId: string | null;
}

export function diasDe(periodo: Periodo): number {
  return periodo === 'MES' ? 30 : 7;
}

const BASE: Record<ClaveIndicador, Pick<TarjetaIndicador, 'etiqueta' | 'icono' | 'tono'>> = {
  LEADS_NUEVOS: { etiqueta: 'Leads nuevos', icono: 'interesados', tono: 1 },
  NECESITAN_PERSONA: { etiqueta: 'Necesitan a una persona', icono: 'conversaciones', tono: 2 },
  INSCRITOS: { etiqueta: 'Inscritos', icono: 'asistentes', tono: 4 },
  ASISTENCIA_ULTIMO_EVENTO: { etiqueta: 'Asistencia del último evento', icono: 'escaner', tono: 3 },
};

export const ORDEN_INDICADORES: readonly ClaveIndicador[] = [
  'LEADS_NUEVOS',
  'NECESITAN_PERSONA',
  'INSCRITOS',
  'ASISTENCIA_ULTIMO_EVENTO',
];

/**
 * Las 4 tarjetas de Inicio (specs/004, T027), siempre las cuatro y en su orden. Sin datos todavía
 * (cargando) salen con «—». Nada se inventa: sin con qué comparar no hay porcentaje, y sin evento
 * empezado la asistencia no muestra un 0 que parezca un evento vacío.
 */
export function tarjetasIndicadores(datos: PanelIndicadores | null, periodo: Periodo): TarjetaIndicador[] {
  const dias = diasDe(periodo);
  const porClave = new Map((datos?.indicadores ?? []).map((i) => [i.clave, i]));
  return ORDEN_INDICADORES.map((clave) => tarjeta(clave, porClave.get(clave) ?? null, dias));
}

function tarjeta(clave: ClaveIndicador, i: Indicador | null, dias: number): TarjetaIndicador {
  const t: TarjetaIndicador = {
    clave,
    ...BASE[clave],
    valor: i ? miles(i.valor) : '—',
    variacion: null,
    pie: '',
    detalle: null,
    enlace: '/inicio',
    queryParams: null,
    eventoId: null,
  };
  switch (clave) {
    case 'LEADS_NUEVOS':
    case 'INSCRITOS':
      t.variacion = describirVariacion(i?.variacion);
      t.pie = !i
        ? `Últimos ${dias} días`
        : t.variacion
          ? `frente a los ${dias} días anteriores`
          : `Los ${dias} días anteriores: ${miles(i.anterior ?? 0)}`;
      t.enlace = clave === 'LEADS_NUEVOS' ? '/interesados' : '/kpis';
      t.queryParams = clave === 'INSCRITOS' ? { dias: String(dias) } : null;
      return t;
    case 'NECESITAN_PERSONA':
      t.pie = 'Esperan respuesta ahora';
      t.enlace = '/conversaciones';
      t.queryParams = { vista: 'pendientes' };
      return t;
    case 'ASISTENCIA_ULTIMO_EVENTO':
      if (i && !i.eventoId) {
        t.valor = '—';
        t.pie = 'Aún no empezó ningún evento';
        t.enlace = '/eventos';
        return t;
      }
      t.pie = i ? (i.total ? `de ${miles(i.total)} registrados` : 'Sin registrados') : 'Personas escaneadas';
      t.detalle = i?.evento ?? null;
      t.eventoId = i?.eventoId ?? null;
      t.enlace = '/metricas';
      return t;
  }
}

