import type { ConversacionBandejaApi } from '../../../core/conversaciones/bandeja-api';
import type { Regla } from '../../../core/redes-auto/tipos';
import { ventanaAbierta } from '../../conversations/presentacion';

/**
 * Conversaciones que vienen de una red (spec 014, FR-032, T040/T046). Lee los campos `canal`, `red` y `origen` que el
 * CRM agrega a la Bandeja (T043); sin ellos, es una conversación de WhatsApp como siempre.
 */
export type DatosDeRed = Pick<ConversacionBandejaApi, 'canal' | 'red' | 'origen'> & {
  usuario?: string | null;
  /** @ de NUESTRA cuenta de la red a la que escribió la persona (`usuario`, en cambio, es el de la persona). */
  cuenta_usuario?: string | null;
};

/** Cómo se abrevia la red en el chip de cada conversación. */
const SIGLA_RED: Record<string, string> = { instagram: 'IG', facebook: 'FB', messenger: 'FB' };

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
export function canalDe(c: DatosDeRed): string {
  const directo = (c.canal ?? '').toString().trim().toLowerCase();
  if (directo) return directo;
  return (c.red ?? c.origen?.red ?? '').toString().trim().toLowerCase() || 'whatsapp';
}

export function esDeRed(c: DatosDeRed): boolean {
  return canalDe(c) !== 'whatsapp';
}

export interface ChipRed {
  /** `instagram`, `facebook`… para el icono. */
  canal: string;
  /** «IG · @renaser»: la red y la cuenta de la que es, o solo la red si no se sabe la cuenta. */
  texto: string;
}

/** El chip de la fila: red y cuenta con icono **y** texto. Nulo para WhatsApp. */
export function chipDeRed(c: DatosDeRed): ChipRed | null {
  if (!esDeRed(c)) return null;
  const canal = canalDe(c);
  const nombre = SIGLA_RED[canal] ?? NOMBRE_CANAL[canal] ?? canal.charAt(0).toUpperCase() + canal.slice(1);
  const cuenta = (c.cuenta_usuario ?? c.origen?.usuario)?.trim().replace(/^@/, '');
  return { canal, texto: cuenta ? `${nombre} · @${cuenta}` : nombre };
}

export interface VinoDe {
  titulo: string;
  /** Las palabras de la regla que lo trajo, si ya se conoce la regla. */
  palabras: string | null;
  publicacion: string | null;
  usuario: string | null;
}

/**
 * «Vino de»: la red, la cuenta, la publicación y la regla que trajo la conversación. El CRM manda solo los
 * identificadores; los títulos salen de las reglas ya cargadas (`reglas`), si están.
 */
export function vinoDe(c: DatosDeRed, reglas: readonly Regla[] = []): VinoDe | null {
  // También una conversación de WhatsApp de alguien que vino de una red (vínculo por código): «Vino de»
  // no depende del canal por el que escribe hoy, sino del origen que el CRM conoce.
  const o = c.origen;
  if (!o) return null;
  const regla = o.reglaId ? reglas.find((r) => r.id === o.reglaId) : undefined;
  const palabras = regla?.parametros.palabras.length ? regla.parametros.palabras.map((p) => `«${p}»`).join(', ') : null;
  const publicacion = regla?.publicacion_titulo?.trim() || (o.publicacionExterna ? 'una publicación de la cuenta' : null);
  const nombre = NOMBRE_CANAL[(o.red ?? canalDe(c)).toString().toLowerCase()] ?? 'una red';
  return {
    titulo: `Vino de un comentario en ${nombre}`,
    palabras,
    publicacion,
    usuario: o.usuario ? `@${o.usuario.replace(/^@/, '')}` : null,
  };
}

/**
 * En Instagram, Facebook y Messenger no hay plantillas: pasadas las 24 h no se puede escribir, solo esperar a que la
 * persona escriba. Dicho para quien atiende; nulo si se puede o si es WhatsApp.
 */
export function motivoVentanaDeRed(c: Pick<ConversacionBandejaApi, 'window_until'> & DatosDeRed, ahora: number): string | null {
  if (!esDeRed(c) || ventanaAbierta(c.window_until, ahora)) return null;
  const nombre = NOMBRE_CANAL[canalDe(c)] ?? 'la red';
  // Sin fecha de ventana: no hay ningún mensaje de la persona, ni en vivo ni importado (solo un comentario o
  // un envío nuestro). Con fecha, la ventana está cerrada de verdad: los dos avisos nunca salen a la vez.
  if (!c.window_until) {
    return `Todavía no hay una ventana abierta: ${nombre} solo deja escribirle después de que la persona comente o escriba. Cuando lo haga podrás responderle aquí.`;
  }
  return `Pasaron más de 24 horas desde su último mensaje y ${nombre} no permite escribirle antes. Cuando escriba de nuevo podrás responderle aquí.`;
}
