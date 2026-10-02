import { NombreIcono } from './icono';

/**
 * Los canales del panel (specs/004): los del bloque «Canales conectados», la bandeja y la
 * actividad. Los valores son los de `GET /api/admin/panel/canales` (contracts/panel-api.yaml).
 * Hoy el único real es WhatsApp; los demás salen como «Próximamente».
 *
 * El color es una variable CSS: `--canal-X` cambia sola con el tema, y sobre el lateral marino
 * se usa la variante `sobreOscuro`.
 */

export type Canal = 'WHATSAPP' | 'FACEBOOK' | 'INSTAGRAM' | 'TIKTOK' | 'LLAMADAS';

export interface DatosCanal {
  etiqueta: string;
  icono: NombreIcono;
  /** Para fondo claro (y en el tema oscuro, la variante clara). */
  color: string;
  /** Para el lateral marino. */
  colorSobreOscuro: string;
}

export const CANALES: Readonly<Record<Canal, DatosCanal>> = {
  WHATSAPP: { etiqueta: 'WhatsApp', icono: 'whatsapp', color: 'var(--canal-whatsapp)', colorSobreOscuro: 'var(--canal-whatsapp-sobre-oscuro)' },
  FACEBOOK: { etiqueta: 'Facebook', icono: 'facebook', color: 'var(--canal-facebook)', colorSobreOscuro: 'var(--canal-facebook-sobre-oscuro)' },
  INSTAGRAM: { etiqueta: 'Instagram', icono: 'instagram', color: 'var(--canal-instagram)', colorSobreOscuro: 'var(--canal-instagram-sobre-oscuro)' },
  TIKTOK: { etiqueta: 'TikTok', icono: 'tiktok', color: 'var(--canal-tiktok)', colorSobreOscuro: 'var(--canal-tiktok-sobre-oscuro)' },
  LLAMADAS: { etiqueta: 'Llamadas', icono: 'llamadas', color: 'var(--canal-llamadas)', colorSobreOscuro: 'var(--canal-llamadas-sobre-oscuro)' },
};

/** El orden en que se muestran: el real primero. */
export const ORDEN_CANALES: readonly Canal[] = ['WHATSAPP', 'FACEBOOK', 'INSTAGRAM', 'TIKTOK', 'LLAMADAS'];
