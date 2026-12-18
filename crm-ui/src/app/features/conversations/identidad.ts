import type { ConversacionBandejaApi } from '../../core/conversaciones/bandeja-api';
import { NOMBRE_CANAL, canalDe, esDeRed } from '../redes/automatizaciones/conversacion-red';
import { duracionEspera, minutosEsperando } from './avisos';
import { EstadoLegible, atendidaDesdeCelular, estadoConversacion, telefonoLegible } from './presentacion';

/** Cómo se llama la persona: su nombre en Contactos, el de su perfil o su teléfono. En una red no hay teléfono. */
export function nombreDeChat(c: ConversacionBandejaApi): string {
  const propio = c.contacto?.nombre?.trim() || c.nombre?.trim();
  if (propio) return propio;
  if (!esDeRed(c)) return telefonoLegible(c.interlocutor);
  const usuario = c.usuario?.trim().replace(/^@/, '');
  return usuario ? `@${usuario}` : `Persona de ${NOMBRE_CANAL[canalDe(c)] ?? 'una red'}`;
}

/** Evita repetir el teléfono cuando ya ocupa el lugar del nombre. */
export function terminacionDeContacto(c: ConversacionBandejaApi): string | null {
  if (esDeRed(c) || /^[+()\s.\d-]+$/.test(nombreDeChat(c))) return null;
  const digitos = c.interlocutor.replace(/\D/g, '');
  return digitos.length >= 3 ? digitos.slice(-3) : null;
}

/** «#» si de la persona solo se sabe el teléfono; nulo si hay un nombre del que sacar iniciales. */
export function signoDeChat(c: ConversacionBandejaApi): string | null {
  return /^[+\d]/.test(nombreDeChat(c)) ? '#' : null;
}

export function telefonoDeChat(c: ConversacionBandejaApi): string {
  return esDeRed(c) ? 'Sin teléfono todavía' : telefonoLegible(c.interlocutor);
}

/** Quién la lleva, en una etiqueta: «Bot», «Equipo», «Espera 18 min»… */
export function estadoDeChat(c: ConversacionBandejaApi, ahora: number): EstadoLegible {
  if (c.responsable === 'OTRA_PERSONA') return { texto: 'Otra persona', tono: 'info' };
  if (c.state === 'PENDIENTE_HUMANO') return { texto: `Espera ${duracionEspera(minutosEsperando(c, ahora))}`, tono: 'aviso' };
  if (atendidaDesdeCelular(c, ahora)) return { texto: 'Desde el celular', tono: 'info' };
  return estadoConversacion(c.state, !!c.importada);
}
