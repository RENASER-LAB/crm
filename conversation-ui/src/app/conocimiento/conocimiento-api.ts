import { HttpClient } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { ApplyResult, IntegrationEnvelope } from '../types';

/** No existe listado de publicaciones: la consola sólo envía revisiones aprobadas. */
@Injectable({ providedIn: 'root' })
export class ConocimientoApi {
  private readonly http = inject(HttpClient);

  /** Idempotency-Key = event_id: reenviar el mismo sobre devuelve el resultado durable. */
  publish(envelope: IntegrationEnvelope, csrf: string): Promise<ApplyResult> {
    return firstValueFrom(this.http.post<ApplyResult>('/v1/publicaciones', envelope,
      { withCredentials: true, headers: { 'X-CSRF-Token': csrf, 'Idempotency-Key': envelope.event_id } }));
  }
}
