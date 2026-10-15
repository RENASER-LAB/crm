import type { NombreIcono } from '../../../shared/icono';

/** El icono de cada red (los glifos propios de la consola; Messenger usa el de conversaciones). */
export function iconoDeRed(red: string | null | undefined): NombreIcono {
  switch ((red ?? '').toLowerCase()) {
    case 'instagram':
      return 'instagram';
    case 'facebook':
      return 'facebook';
    case 'tiktok':
      return 'tiktok';
    case 'whatsapp':
      return 'whatsapp';
    default:
      return 'conversaciones';
  }
}
