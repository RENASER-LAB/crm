import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';

/** Cómo va una invitación de evento (spec 034): cuántas salieron, a quién no y cuántas faltan. */
export interface ResumenInvitaciones {
  enviadas: number;
  yaConversaban: number;
  fuera: number;
  dijeronSi: number;
  pendientes: number;
}

/** Lo que la consola muestra en «Invitar»: quién puede recibirla, por qué número y con qué mensaje. */
export interface Invitaciones {
  puedeInvitar: boolean;
  /** Por qué no se puede invitar (p. ej. «El evento no tiene una campaña activa»); `null` si se puede. */
  razon: string | null;
  /** El número de WhatsApp desde el que sale la invitación. */
  numero: string | null;
  /** Personas que pueden recibirla ahora mismo. */
  publico: number;
  /** El mensaje tal como llegará, con *negritas* y saltos de línea de WhatsApp. */
  previa: string;
  resumen: ResumenInvitaciones;
}

/**
 * `/api/admin/eventos/{id}/invitaciones`: invitar por WhatsApp a quienes ya escribieron al número del evento.
 * El POST responde 202 con el resumen (el envío sigue en segundo plano) y es idempotente: repetirlo no duplica.
 */
@Injectable({ providedIn: 'root' })
export class InvitacionesApi {
  private readonly http = inject(HttpClient);

  private url(eventoId: string): string {
    return `/api/admin/eventos/${encodeURIComponent(eventoId)}/invitaciones`;
  }

  consultar(eventoId: string): Promise<Invitaciones> {
    return firstValueFrom(this.http.get<Invitaciones>(this.url(eventoId)));
  }

  /** Envía la invitación; devuelve el resumen con las pendientes que quedan por salir. */
  enviar(eventoId: string): Promise<ResumenInvitaciones> {
    return firstValueFrom(this.http.post<ResumenInvitaciones>(this.url(eventoId), {}));
  }
}
