import { HttpClient, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { Metrics } from '../types';

@Injectable({ providedIn: 'root' })
export class MetricasApi {
  private readonly http = inject(HttpClient);

  /** Lectura autorizada por cuenta (metrics:read); el periodo es [desde, hasta). */
  get(accountId: string, desde?: string, hasta?: string): Promise<Metrics> {
    let params = new HttpParams().set('account_id', accountId);
    if (desde) params = params.set('desde', desde);
    if (hasta) params = params.set('hasta', hasta);
    return firstValueFrom(this.http.get<Metrics>('/v1/metricas', { withCredentials: true, params }));
  }
}
