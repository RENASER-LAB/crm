import type { ConversacionBandejaApi } from '../../../core/conversaciones/bandeja-api';
import { ventanaAbierta } from '../../conversations/presentacion';

/**
 * Conversaciones que vienen de una red (spec 014, FR-032, T040/T046).
 *
 * Lo que el CRM agrega a una conversación que no es de WhatsApp (`canal`, `red`, `origen`, opcionales; T043). Mientras
 * el cliente generado no los traiga, se leen de forma tolerante: si faltan, es una conversación de WhatsApp como
 * siempre. `red` puede venir como el nombre de usuario o como `{ red, usuario }`.
 */
export interface DatosDeRedApi {
  canal?: string | null;
  red?: string | { red?: string | null; usuario?: string | null; cuenta?: string | null } | null;
  origen?: {
    tipo?: string | null;
    texto?: string | null;
    comentario?: string | null;
    publicacion?: string | null;
    publicacion_titulo?: string | null;
    regla?: string | null;
    regla_nombre?: string | null;
    ocurrio_en?: string | null;
  } | null;
}

export type ConversacionConRed = ConversacionBandejaApi & DatosDeRedApi;

export const NOMBRE_CANAL: Record<string, string> = {
  whatsapp: 'WhatsApp',
  instagram: 'Instagram',
  facebook: 'Facebook',
  messenger: 'Messenger',
  tiktok: 'TikTok',
};

/** Las redes por las que se puede filtrar la lista. */
export const FILTRO_RED: readonly { valor: string; etiqueta: string }[] = [
  { valor: '', etiqueta: 'Todas las redes' },
  { valor: 'whatsapp', etiqueta: 'WhatsApp' },
  { valor: 'instagram', etiqueta: 'Instagram' },
  { valor: 'facebook', etiqueta: 'Facebook' },
  { valor: 'messenger', etiqueta: 'Messenger' },
  { valor: 'tiktok', etiqueta: 'TikTok' },
];

/** El canal de la conversación en minúsculas; `whatsapp` si el CRM no dijo nada. */
export function canalDe(c: DatosDeRedApi): string {
  const directo = (c.canal ?? '').trim().toLowerCase();
  if (directo) return directo;
  const red = typeof c.red === 'object' && c.red ? (c.red.red ?? '').trim().toLowerCase() : '';
  return red || 'whatsapp';
}

export function esDeRed(c: DatosDeRedApi): boolean {
  return canalDe(c) !== 'whatsapp';
}

export interface ChipRed {
  /** `instagram`, `facebook`… para el icono. */
  canal: string;
  /** «Instagram · @renaser»: la red y la cuenta, o solo la red si no se sabe la cuenta. */
  texto: string;
}

/** El chip de la fila: red y cuenta con icono **y** texto. Nulo para WhatsApp. */
export function chipDeRed(c: DatosDeRedApi): ChipRed | null {
  if (!esDeRed(c)) return null;
  const canal = canalDe(c);
  const nombre = NOMBRE_CANAL[canal] ?? canal.charAt(0).toUpperCase() + canal.slice(1);
  const usuario = typeof c.red === 'string' ? c.red : (c.red?.usuario ?? c.red?.cuenta ?? null);
  const limpio = usuario?.trim().replace(/^@/, '');
  return { canal, texto: limpio ? `${nombre} · @${limpio}` : nombre };
}

export interface VinoDe {
  titulo: string;
  /** El comentario tal cual lo escribió la persona (texto de un tercero: se pinta como texto). */
  comentario: string | null;
  publicacion: string | null;
  regla: string | null;
  cuando: string | null;
}

/** «Vino de»: de qué comentario, de qué publicación y de qué regla salió la conversación. */
export function vinoDe(c: DatosDeRedApi): VinoDe | null {
  const o = c.origen;
  if (!o || !esDeRed(c)) return null;
  const comentario = (o.comentario ?? o.texto ?? '').trim() || null;
  const publicacion = (o.publicacion_titulo ?? o.publicacion ?? '').trim() || null;
  const regla = (o.regla_nombre ?? o.regla ?? '').trim() || null;
  if (!comentario && !publicacion && !regla) return null;
  return {
    titulo: (o.tipo ?? 'comentario').toLowerCase() === 'comentario' ? 'Vino de un comentario' : 'Vino de un mensaje',
    comentario,
    publicacion,
    regla,
    cuando: o.ocurrio_en ?? null,
  };
}

/**
 * En Instagram, Facebook y Messenger no hay plantillas: pasadas las 24 h no se puede escribir, solo esperar a que la
 * persona escriba. Dicho para quien atiende; nulo si se puede o si es WhatsApp.
 */
export function motivoVentanaDeRed(c: Pick<ConversacionBandejaApi, 'window_until'> & DatosDeRedApi, ahora: number): string | null {
  if (!esDeRed(c) || !c.window_until || ventanaAbierta(c.window_until, ahora)) return null;
  const nombre = NOMBRE_CANAL[canalDe(c)] ?? 'la red';
  return `Pasaron más de 24 horas desde su último mensaje y ${nombre} no permite escribirle antes. Cuando escriba de nuevo podrás responderle aquí.`;
}
