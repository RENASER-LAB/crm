import { HttpClient, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { Followup, FollowupChange, NewFollowup, Page } from '../types';

@Injectable({ providedIn: 'root' })
export class SeguimientoApi {
  private readonly http = inject(HttpClient);

  list(accountId: string, cursor?: string): Promise<Page<Followup>> {
    let params = new HttpParams().set('account_id', accountId).set('limit', '50');
    if (cursor) params = params.set('cursor', cursor);
    return firstValueFrom(this.http.get<Page<Followup>>('/v1/seguimientos', { withCredentials: true, params }));
  }
  create(body: NewFollowup, csrf: string, idempotencyKey: string): Promise<Followup> {
    return firstValueFrom(this.http.post<Followup>('/v1/seguimientos', body,
      { withCredentials: true, headers: { 'X-CSRF-Token': csrf, 'Idempotency-Key': idempotencyKey } }));
  }
  change(id: string, body: FollowupChange, csrf: string, idempotencyKey: string): Promise<Followup> {
    return firstValueFrom(this.http.patch<Followup>(`/v1/seguimientos/${encodeURIComponent(id)}`, body,
      { withCredentials: true, headers: { 'X-CSRF-Token': csrf, 'Idempotency-Key': idempotencyKey } }));
  }
}
