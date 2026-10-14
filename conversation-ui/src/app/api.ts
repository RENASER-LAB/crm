import { HttpClient, HttpParams } from '@angular/common/http';
import { inject, Injectable } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { Account, Attention, AttentionAction, Conversation, ManualRequest, Message, Page, SendResult, Session } from './types';

@Injectable({ providedIn: 'root' })
export class Api {
  private readonly http = inject(HttpClient);

  session(): Promise<Session> {
    return firstValueFrom(this.http.get<Session>('/v1/sesion', { withCredentials: true }));
  }
  login(login: string, password: string): Promise<Session> {
    return firstValueFrom(this.http.post<Session>('/v1/sesion', { login, password }, { withCredentials: true }));
  }
  logout(csrf: string): Promise<void> {
    return firstValueFrom(this.http.delete<void>('/v1/sesion', { withCredentials: true, headers: { 'X-CSRF-Token': csrf } }));
  }
  accounts(): Promise<Page<Account>> {
    return firstValueFrom(this.http.get<Page<Account>>('/v1/cuentas', { withCredentials: true }));
  }
  /** Sin `postulantes`, la API oculta a los postulantes de EX salvo que esperen a una persona. */
  conversations(accountId: string, filters: { search: string; state: string; pending: boolean; postulantes?: boolean }, cursor?: string): Promise<Page<Conversation>> {
    let params = new HttpParams().set('account_id', accountId).set('limit', '30');
    if (filters.search.trim()) params = params.set('search', filters.search.trim());
    if (filters.state) params = params.set('state', filters.state);
    if (filters.pending) params = params.set('pending', 'true');
    if (filters.postulantes) params = params.set('postulantes', 'solo');
    if (cursor) params = params.set('cursor', cursor);
    return firstValueFrom(this.http.get<Page<Conversation>>('/v1/conversaciones', { withCredentials: true, params }));
  }
  messages(conversationId: string, cursor?: string): Promise<Page<Message>> {
    let params = new HttpParams().set('limit', '50');
    if (cursor) params = params.set('cursor', cursor);
    return firstValueFrom(this.http.get<Page<Message>>(`/v1/conversaciones/${encodeURIComponent(conversationId)}/mensajes`, { withCredentials: true, params }));
  }
  attention(conversation: Conversation, action: AttentionAction, csrf: string, idempotencyKey: string): Promise<Attention> {
    return firstValueFrom(this.http.post<Attention>(`/v1/conversaciones/${encodeURIComponent(conversation.conversation_id)}/atencion`,
      { expected_revision: conversation.revision, action },
      { withCredentials: true, headers: { 'X-CSRF-Token': csrf, 'Idempotency-Key': idempotencyKey } }));
  }
  send(request: ManualRequest, csrf: string): Promise<SendResult> {
    return firstValueFrom(this.http.post<SendResult>(`/v1/conversaciones/${encodeURIComponent(request.conversation_id)}/mensajes`, request,
      { withCredentials: true, headers: { 'X-CSRF-Token': csrf, 'Idempotency-Key': request.request_id } }));
  }
}
