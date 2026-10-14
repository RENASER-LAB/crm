import type { ConversacionBandejaApi } from '../../core/conversaciones/bandeja-api';

/**
 * Avisos de la bandeja: cuántas personas esperan, cuántas llevan demasiado esperando y si estamos
 * fuera del horario de atención. Solo se muestran en la consola (cabecera de Conversaciones y
 * campana); nunca mandan nada a nadie.
 *
 * Portado de la bandeja aparte (`conversation-ui/src/app/conversaciones/avisos.ts`). La hora es
 * siempre la de Lima, esté donde esté el equipo que abre la consola.
 */

/** Horario de atención humana, en hora de Lima (UTC−5 todo el año, sin horario de verano). */
export interface HorarioAtencion {
  /** Días con atención: 0 = domingo … 6 = sábado. */
  dias: number[];
  /** Inicio y fin en minutos desde la medianoche de Lima; el fin no cuenta. */
  desde: number;
  hasta: number;
}

export const HORARIO_RENASER: HorarioAtencion = { dias: [1, 2, 3, 4, 5, 6], desde: 8 * 60, hasta: 20 * 60 };
/** Minutos de espera desde los que una conversación pendiente cuenta como demorada. */
export const ESPERA_LARGA_MIN = 15;
const LIMA_MS = -5 * 60 * 60 * 1000;

export interface Avisos {
  pendientes: number;
  demoradas: number;
  /** La espera más larga entre las pendientes, en minutos; `null` si ninguna trae fecha. */
  esperaMaxMin: number | null;
  enHorario: boolean;
  /** Para la franja de la bandeja; vacío si no hay nada que avisar. */
  texto: string;
}

type ConEspera = Pick<ConversacionBandejaApi, 'state' | 'last_activity'> & { pending?: boolean | null };

/** ¿Espera a una persona? Lo dice el bot con `pending`; si no lo manda, su estado. */
export function esperaPersona(c: ConEspera): boolean {
  return c.pending ?? c.state === 'PENDIENTE_HUMANO';
}

export function enHorario(ahora: number, horario: HorarioAtencion = HORARIO_RENASER): boolean {
  const lima = new Date(ahora + LIMA_MS);
  const minutos = lima.getUTCHours() * 60 + lima.getUTCMinutes();
  return horario.dias.includes(lima.getUTCDay()) && minutos >= horario.desde && minutos < horario.hasta;
}

function hora(minutos: number): string {
  return `${String(Math.floor(minutos / 60)).padStart(2, '0')}:${String(minutos % 60).padStart(2, '0')}`;
}

/** Minutos que lleva esperando, o `null` sin fecha. */
export function minutosEsperando(c: Pick<ConversacionBandejaApi, 'last_activity'>, ahora: number): number | null {
  const desde = c.last_activity ? Date.parse(c.last_activity) : Number.NaN;
  return Number.isFinite(desde) ? Math.max(0, Math.floor((ahora - desde) / 60_000)) : null;
}

/** Cuánto lleva esperando, como se dice: «20 min», «3 h», «2 días». */
export function duracionEspera(minutos: number | null): string {
  if (minutos === null) return 'un rato';
  if (minutos < 60) return `${minutos} min`;
  const horas = Math.floor(minutos / 60);
  if (horas < 24) return `${horas} h`;
  const dias = Math.floor(horas / 24);
  return dias === 1 ? '1 día' : `${dias} días`;
}

/** «Hace 20 min» lleva esperando más de la cuenta. */
export function demorada(c: ConEspera, ahora: number, esperaLargaMin = ESPERA_LARGA_MIN): boolean {
  const m = minutosEsperando(c, ahora);
  return esperaPersona(c) && m !== null && m >= esperaLargaMin;
}

export interface OpcionesAvisos {
  horario?: HorarioAtencion;
  esperaLargaMin?: number;
  /** Cuántas esperan en total, si se sabe por otro lado (el contador): las de la lista pueden ser solo una muestra. */
  total?: number;
}

export function calcularAvisos(conversaciones: readonly ConEspera[], ahora: number, opciones: OpcionesAvisos = {}): Avisos {
  const horario = opciones.horario ?? HORARIO_RENASER;
  const larga = opciones.esperaLargaMin ?? ESPERA_LARGA_MIN;
  const pendientes = conversaciones.filter(esperaPersona);
  const esperas = pendientes.map((c) => minutosEsperando(c, ahora)).filter((m): m is number => m !== null);
  const demoradas = esperas.filter((m) => m >= larga).length;
  const total = Math.max(opciones.total ?? 0, pendientes.length);
  const dentro = enHorario(ahora, horario);

  const partes: string[] = [];
  if (total) {
    partes.push(total === 1 ? '1 conversación espera a una persona' : `${total} conversaciones esperan a una persona`);
    if (demoradas) partes.push(`${demoradas} con más de ${larga} min`);
  }
  if (!dentro) partes.push(`Fuera del horario de atención (${hora(horario.desde)}–${hora(horario.hasta)}, hora de Lima)`);

  return {
    pendientes: total,
    demoradas,
    esperaMaxMin: esperas.length ? Math.max(...esperas) : null,
    enHorario: dentro,
    texto: partes.join(' · '),
  };
}
