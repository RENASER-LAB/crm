import type { ConversacionBandejaApi } from '../../core/conversaciones/bandeja-api';
import { NOMBRE_CANAL, canalDe, esDeRed } from '../redes/automatizaciones/conversacion-red';
import { telefonoLegible } from './presentacion';

/** Cómo se llama la persona: su nombre en Contactos, el de su perfil o su teléfono. En una red no hay teléfono. */
export function nombreDeChat(c: ConversacionBandejaApi): string {
  const propio = c.contacto?.nombre?.trim() || c.nombre?.trim();
  if (propio) return propio;
  if (!esDeRed(c)) return telefonoLegible(c.interlocutor);
  const usuario = c.usuario?.trim().replace(/^@/, '');
  return usuario ? `@${usuario}` : `Persona de ${NOMBRE_CANAL[canalDe(c)] ?? 'una red'}`;
}

/** De la persona solo se sabe el teléfono: no hay un nombre del que sacar iniciales. */
export function soloTelefono(c: ConversacionBandejaApi): boolean {
  return /^[+()\s.\d-]+$/.test(nombreDeChat(c));
}

export function telefonoDeChat(c: ConversacionBandejaApi): string {
  return esDeRed(c) ? 'Sin teléfono todavía' : telefonoLegible(c.interlocutor);
}
