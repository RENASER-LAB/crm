import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { EstadoCita } from '../agendas/agendas-api';

/**
 * Lo que la ficha de una persona muestra de la spec 040: sus citas y su historial único por marca. La persona se nombra por
 * su `contactoId` (el teléfono nunca va en la URL).
 */
export interface CitaDePersona {
  id: string;
  agenda: string;
  marca?: string | null;
  /** UTC. */
  inicio: string;
  zona?: string | null;
  estado: EstadoCita;
  origen: 'BOT' | 'PANEL';
}

export interface MensajeDeHistorial {
  id: string;
  /** El número por el que se habló, ya rotulado por el CRM: nombre y últimos 3 dígitos. */
  numero: string;
  direccion: 'ENTRANTE' | 'SALIENTE';
  tipo?: string | null;
  texto?: string | null;
  plantilla?: string | null;
  occurredAt: string;
  /** Spec 041: con `tipo: 'ACCION_AGENTE'` no es un mensaje sino algo que el agente hizo. */
  herramienta?: string | null;
  estado?: string | null;
  motivo?: string | null;
  resumen?: string | null;
}

export interface PaginaHistorial {
  items: MensajeDeHistorial[];
  /** El cursor de la página siguiente; nulo = no hay más. */
  siguiente: string | null;
}

@Injectable({ providedIn: 'root' })
export class PersonaApi {
  private readonly http = inject(HttpClient);

  citas(contactoId: string): Promise<CitaDePersona[]> {
    return firstValueFrom(this.http.get<CitaDePersona[]>(`/api/admin/contactos/${contactoId}/citas`));
  }

  historial(contactoId: string, marcaId: string, cursor?: string | null): Promise<PaginaHistorial> {
    let p = new HttpParams().set('marca', marcaId);
    if (cursor) p = p.set('cursor', cursor);
    return firstValueFrom(this.http.get<PaginaHistorial>(`/api/admin/contactos/${contactoId}/historial`, { params: p }));
  }
}
