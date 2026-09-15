/**
 * Reglas del ingreso a mano.
 *
 * Viven aquí y no en cada pantalla porque hay dos sitios desde donde se puede
 * dejar entrar a alguien sin escanear —la consola y el propio escáner— y una
 * regla de negocio duplicada acaba divergiendo. El servidor valida igualmente,
 * pero el criterio de terminado dice que tiene que ser **imposible desde la
 * interfaz**, no solo rechazado después.
 */

/** El contrato exige `motivo` de al menos 5 caracteres. */
export const MIN_MOTIVO = 5;

export interface SolicitudManual {
  asistenteId?: string | null;
  diaEventoId?: string | null;
  motivo: string;
  staffUsuario: string;
}

/** Un motivo de espacios en blanco no es un motivo. */
export function motivoSuficiente(motivo: string): boolean {
  return motivo.trim().length >= MIN_MOTIVO;
}

/**
 * `true` solo si el ingreso puede registrarse: persona, día, motivo y quién lo
 * autoriza. Sin las cuatro cosas la auditoría no sirve para responder, meses
 * después, por qué entró alguien sin código.
 */
export function puedeRegistrarManual(s: SolicitudManual): boolean {
  return (
    !!s.asistenteId &&
    !!s.diaEventoId &&
    motivoSuficiente(s.motivo) &&
    s.staffUsuario.trim().length > 0
  );
}
