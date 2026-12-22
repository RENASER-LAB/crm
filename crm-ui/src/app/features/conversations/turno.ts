import type { AccionAtencion, ConversacionBandejaApi } from '../../core/conversaciones/bandeja-api';
import { textoDeMotivo } from '../../core/conversaciones/pase-api';
import type { NombreIcono } from '../../shared/icono';
import { atendidaDesdeCelular, horaDeMensaje, ventanaAbierta } from './presentacion';

export type ClaveTurno = 'te-toca' | 'bot' | 'tu' | 'resuelto' | 'celular' | 'sin-bot' | 'otra-persona';

/** A quién le toca responder un chat, dicho con palabras de quien chatea. */
export interface Turno {
  clave: ClaveTurno;
  /** Quién responde. Son las mismas palabras de los filtros de la lista (`filtros.ts`). */
  titulo: string;
  /** Qué quiere decir para quien va a escribir. */
  detalle: string;
  icono: NombreIcono;
}

/**
 * Lo único que hay que saber antes de escribir: si le toca a ella o si responde el bot.
 *
 * Mientras una acción está en camino se dice ya cómo va a quedar: el botón responde al instante.
 */
export function turnoDe(c: ConversacionBandejaApi, ahora: number, enCurso: AccionAtencion | null = null): Turno {
  if (c.responsable === 'OTRA_PERSONA') {
    return { clave: 'otra-persona', titulo: 'Responde otra persona', detalle: 'La atiende alguien fuera de esta pantalla.', icono: 'persona' };
  }
  const estado = enCurso === 'DEVOLVER' ? 'AUTOMATICA' : enCurso === 'TOMAR' ? 'TOMADA' : c.state;
  if (estado === 'PENDIENTE_HUMANO') {
    const motivo = c.pase ? textoDeMotivo(c.pase) : 'El bot dejó este chat en tus manos';
    return { clave: 'te-toca', titulo: 'Te toca responder', detalle: `${motivo.replace(/\.$/, '')}.`, icono: 'campana' };
  }
  if (estado === 'TOMADA') {
    return { clave: 'tu', titulo: 'Respondes tú', detalle: 'El bot está en pausa.', icono: 'persona' };
  }
  if (estado === 'CERRADA') {
    return { clave: 'resuelto', titulo: 'Chat resuelto', detalle: 'Si vuelve a escribir, aparecerá otra vez en tu lista.', icono: 'visto' };
  }
  if (enCurso !== 'DEVOLVER' && atendidaDesdeCelular(c, ahora)) {
    return { clave: 'celular', titulo: 'Responden desde el celular', detalle: `El bot espera hasta las ${horaDeMensaje(c.celular_hasta)}.`, icono: 'celular' };
  }
  // Traído de Meta y sin mensajes en vivo: el bot no lo atiende, aunque su estado diga AUTOMATICA.
  if (c.importada) {
    return { clave: 'sin-bot', titulo: 'Aquí no responde el bot', detalle: 'Es un chat de antes de conectar esta cuenta.', icono: 'bot' };
  }
  return {
    clave: 'bot', titulo: 'Responde el bot', icono: 'bot',
    detalle: ventanaAbierta(c.window_until, ahora) ? 'Si escribes, el bot se calla y sigues tú.' : 'Cuando te vuelva a escribir, el bot le contesta.',
  };
}
