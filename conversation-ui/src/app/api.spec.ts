import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Api } from './api';
import { Conversation, ManualRequest } from './types';

describe('Api de la bandeja', () => {
  let api: Api;
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(Api);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('ingresa con cookie y restaura el CSRF de la sesión', async () => {
    const login = api.login('rosa-operadora', 'clave-prueba');
    const request = http.expectOne('/v1/sesion');
    expect(request.request.withCredentials).toBe(true);
    expect(request.request.body).toEqual({ login: 'rosa-operadora', password: 'clave-prueba' });
    request.flush({ csrf_token: 'csrf-primero', operador_id: 'rosa', expires_at: '2026-10-03T00:00:00Z', scopes: ['chat:read'] });
    expect((await login).csrf_token).toBe('csrf-primero');
    const resume = api.session();
    const resumed = http.expectOne('/v1/sesion');
    expect(resumed.request.method).toBe('GET');
    resumed.flush({ csrf_token: 'csrf-nuevo', operador_id: 'rosa', expires_at: '2026-10-03T00:00:00Z', scopes: ['chat:read'] });
    expect((await resume).csrf_token).toBe('csrf-nuevo');
  });
  it('mantiene el cursor y los filtros unidos a la cuenta', async () => {
    const result = api.conversations('cuenta-rosa', { search: ' 5199999 ', state: 'TOMADA', pending: true }, 'cursor-seguro');
    const request = http.expectOne((req) => req.url === '/v1/conversaciones');
    expect(request.request.params.get('account_id')).toBe('cuenta-rosa');
    expect(request.request.params.get('search')).toBe('5199999');
    expect(request.request.params.get('state')).toBe('TOMADA');
    expect(request.request.params.get('pending')).toBe('true');
    expect(request.request.params.get('cursor')).toBe('cursor-seguro');
    request.flush({ items: [], next_cursor: null });
    await result;
  });
  it('pide solo postulantes con el filtro y, sin él, deja la exclusión por defecto de la API', async () => {
    const solo = api.conversations('cuenta-rosa', { search: '', state: '', pending: false, postulantes: true });
    const filtrada = http.expectOne((req) => req.url === '/v1/conversaciones');
    expect(filtrada.request.params.get('postulantes')).toBe('solo');
    filtrada.flush({ items: [], next_cursor: null });
    await solo;
    const defecto = api.conversations('cuenta-rosa', { search: '', state: '', pending: false, postulantes: false });
    const normal = http.expectOne((req) => req.url === '/v1/conversaciones');
    expect(normal.request.params.has('postulantes')).toBe(false);
    normal.flush({ items: [], next_cursor: null });
    await defecto;
  });
  it('envía la revisión y la clave originales de una toma', async () => {
    const conversation = { conversation_id: 'conversacion-rosa', revision: 19 } as Conversation;
    const result = api.attention(conversation, 'TOMAR', 'csrf-rosa', 'clave-igual');
    const request = http.expectOne('/v1/conversaciones/conversacion-rosa/atencion');
    expect(request.request.body).toEqual({ expected_revision: 19, action: 'TOMAR' });
    expect(request.request.headers.get('Idempotency-Key')).toBe('clave-igual');
    expect(request.request.headers.get('X-CSRF-Token')).toBe('csrf-rosa');
    expect(request.request.withCredentials).toBe(true);
    request.flush({ conversation_id: 'conversacion-rosa', state: 'TOMADA', revision: 20, operador_id: 'rosa' });
    await result;
  });
  it('reutiliza request_id para que el envío manual pueda recuperarse', async () => {
    const payload = { conversation_id: 'conversacion-rosa', request_id: 'solicitud-unica', origin: 'MANUAL' } as ManualRequest;
    const first = api.send(payload, 'csrf-rosa');
    const request = http.expectOne('/v1/conversaciones/conversacion-rosa/mensajes');
    expect(request.request.body).toBe(payload);
    expect(request.request.headers.get('Idempotency-Key')).toBe('solicitud-unica');
    request.flush({ envio_id: 'envio-uno', execution: 'PENDIENTE', revision: 1 });
    await first;
    const retry = api.send(payload, 'csrf-rosa');
    const repeated = http.expectOne('/v1/conversaciones/conversacion-rosa/mensajes');
    expect(repeated.request.body).toEqual(payload);
    expect(repeated.request.headers.get('Idempotency-Key')).toBe('solicitud-unica');
    repeated.flush({ envio_id: 'envio-uno', execution: 'PENDIENTE', revision: 1 });
    await retry;
  });
  it('revoca la sesión con CSRF', async () => {
    const result = api.logout('csrf-rosa');
    const request = http.expectOne('/v1/sesion');
    expect(request.request.method).toBe('DELETE');
    expect(request.request.headers.get('X-CSRF-Token')).toBe('csrf-rosa');
    request.flush(null, { status: 204, statusText: 'No Content' });
    await result;
  });
});
