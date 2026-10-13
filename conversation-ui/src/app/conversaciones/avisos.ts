import { Conversation } from '../types';

/**
 * Avisos internos de la bandeja (T028): sólo se muestran en pantalla y en el título de la
 * pestaña. Nunca envían mensajes al equipo ni a terceros.
 */

/** Horario de atención humana, en hora de Lima (UTC-5 todo el año, sin horario de verano). */
export interface HorarioAtencion {
  /** Días con atención, 0 = domingo … 6 = sábado. */
  dias: number[];
  /** Hora de inicio y fin en minutos desde la medianoche de Lima; fin excluido. */
  desde: number;
  hasta: number;
}

export const HORARIO_RENASER: HorarioAtencion = { dias: [1, 2, 3, 4, 5, 6], desde: 8 * 60, hasta: 20 * 60 };
/** Minutos de espera a partir de los cuales una conversación pendiente se marca como demorada. */
export const ESPERA_LARGA_MIN = 15;
const LIMA_MS = -5 * 60 * 60 * 1000;

export interface Avisos {
  pendientes: number;
  demoradas: number;
  /** Espera más larga entre las pendientes, en minutos; null si no hay pendientes con fecha. */
  esperaMaxMin: number | null;
  enHorario: boolean;
  /** Texto para la franja de la bandeja; vacío si no hay nada que avisar. */
  texto: string;
}

export function enHorario(now: number, horario: HorarioAtencion = HORARIO_RENASER): boolean {
  const lima = new Date(now + LIMA_MS);
  const minutos = lima.getUTCHours() * 60 + lima.getUTCMinutes();
  return horario.dias.includes(lima.getUTCDay()) && minutos >= horario.desde && minutos < horario.hasta;
}

function hora(minutos: number): string {
  return `${String(Math.floor(minutos / 60)).padStart(2, '0')}:${String(minutos % 60).padStart(2, '0')}`;
}

export function calcularAvisos(
  conversaciones: Conversation[],
  now: number,
  horario: HorarioAtencion = HORARIO_RENASER,
  esperaLargaMin = ESPERA_LARGA_MIN,
): Avisos {
  const pendientes = conversaciones.filter((c) => c.pending);
  const esperas = pendientes
    .filter((c) => !!c.last_activity && !Number.isNaN(Date.parse(c.last_activity)))
    .map((c) => Math.max(0, Math.floor((now - Date.parse(c.last_activity!)) / 60000)));
  const demoradas = esperas.filter((m) => m >= esperaLargaMin).length;
  const esperaMaxMin = esperas.length ? Math.max(...esperas) : null;
  const dentro = enHorario(now, horario);
  const partes: string[] = [];
  if (pendientes.length) {
    partes.push(pendientes.length === 1 ? '1 conversación espera a una persona' : `${pendientes.length} conversaciones esperan a una persona`);
    if (demoradas) partes.push(`${demoradas} con más de ${esperaLargaMin} min`);
  }
  if (!dentro) partes.push(`Fuera del horario de atención (${hora(horario.desde)}–${hora(horario.hasta)}, hora de Lima)`);
  return { pendientes: pendientes.length, demoradas, esperaMaxMin, enHorario: dentro, texto: partes.join(' · ') };
}

/** Título de la pestaña con el número de pendientes, para verlo desde otra pestaña. */
export function tituloPestana(pendientes: number, base = 'Atención · RENASER'): string {
  return pendientes > 0 ? `(${pendientes}) ${base}` : base;
}
