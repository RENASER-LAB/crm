import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';

/**
 * El pase a humano (spec 042, R19): por qué una conversación espera a una persona, su resumen de 3 líneas y
 * cómo van las alertas. La consola lo pide al CRM (`/api/bandeja/**`), que lo lee del bot; aquí solo se lee.
 */

export type EstadoPase = 'ABIERTO' | 'ATENDIDO' | 'CERRADO';
export type EstadoAlerta = 'PROGRAMADA' | 'ENVIADA' | 'OMITIDA' | 'FALLIDA';

export interface AlertaPase {
  nivel: 1 | 2 | 3;
  /** El nombre del responsable; nunca su teléfono. */
  responsable: string | null;
  estado: EstadoAlerta;
  motivo: string | null;
  enviada_en: string | null;
}

export interface PaseHumano {
  motivo: string;
  motivo_texto?: string | null;
  /** A lo más 3 líneas, armadas por el bot sin modelo. */
  resumen: string[];
  abierto_en: string;
  estado: EstadoPase;
  alertas: AlertaPase[];
}

/** Los motivos de lista cerrada con su texto, por si el bot no manda `motivo_texto` (una sola tabla para la consola). */
export const MOTIVOS_PASE: Readonly<Record<string, string>> = {
  captura_pago: 'Mandó una captura de pago',
  menu_pide_persona: 'Pidió hablar con una persona',
  reclamo: 'Tiene un reclamo',
  sin_dato: 'El bot no tenía el dato',
  cita_sin_horarios: 'Quiere una cita y no hay horarios',
  respaldo: 'El bot no supo responder',
  regla_dm: 'Una regla de redes lo pasó al equipo',
  invitacion_ex: 'Respondió a la invitación a postular',
};

const MOTIVO_NEUTRO = 'Necesita a una persona';

const POR_OMISION: Readonly<Record<string, string>> = {
  sin_siguiente: 'no hay siguiente responsable',
  ya_avisado: 'ya se le avisó',
  baja: 'pidió no recibir mensajes',
  plantilla_no_aprobada: 'la plantilla no está aprobada',
};

export function textoDeMotivo(p: { motivo: string; motivo_texto?: string | null }): string {
  return p.motivo_texto?.trim() || MOTIVOS_PASE[p.motivo] || MOTIVO_NEUTRO;
}

export function minutosEsperando(desde: string, ahora: number = Date.now()): number {
  const t = Date.parse(desde);
  return Number.isFinite(t) ? Math.max(0, Math.floor((ahora - t) / 60_000)) : 0;
}

export function estadoDeAlerta(a: AlertaPase): string {
  switch (a.estado) {
    case 'ENVIADA':
      return 'Enviada';
    case 'FALLIDA':
      return 'No salió';
    case 'OMITIDA':
      return a.motivo && POR_OMISION[a.motivo] ? `Omitida: ${POR_OMISION[a.motivo]}` : 'Omitida';
    default:
      return 'Programada';
  }
}

@Injectable({ providedIn: 'root' })
export class PaseApi {
  private readonly http = inject(HttpClient);

  /** `null` si la conversación no tiene pase (404 o sin cuerpo): es normal, no un error. */
  async leer(conversacionId: string): Promise<PaseHumano | null> {
    try {
      const r = await firstValueFrom(this.http.get<PaseHumano | null>(`/api/bandeja/conversaciones/${encodeURIComponent(conversacionId)}/pase`));
      return r && Array.isArray(r.resumen) ? r : null;
    } catch (e) {
      if (e instanceof HttpErrorResponse && e.status === 404) return null;
      throw e;
    }
  }
}
