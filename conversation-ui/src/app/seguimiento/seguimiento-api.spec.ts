import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { FollowupChange, NewFollowup } from '../types';
import { SeguimientoApi } from './seguimiento-api';

describe('Api de seguimiento', () => {
  let api: SeguimientoApi;
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(SeguimientoApi);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('pagina por cuenta con cursor', async () => {
    const result = api.list('cuenta-rosa', 'cursor-2');
    const request = http.expectOne((req) => req.url === '/v1/seguimientos');
    expect(request.request.method).toBe('GET');
    expect(request.request.params.get('account_id')).toBe('cuenta-rosa');
    expect(request.request.params.get('cursor')).toBe('cursor-2');
    expect(request.request.withCredentials).toBe(true);
    request.flush({ items: [], next_cursor: null });
    await result;
  });
  it('crea con clave de idempotencia y CSRF', async () => {
    const body = { source_operation_id: 'op', conversation_id: 'c' } as NewFollowup;
    const result = api.create(body, 'csrf-rosa', 'clave-1');
    const request = http.expectOne('/v1/seguimientos');
    expect(request.request.method).toBe('POST');
    expect(request.request.body).toBe(body);
    expect(request.request.headers.get('Idempotency-Key')).toBe('clave-1');
    expect(request.request.headers.get('X-CSRF-Token')).toBe('csrf-rosa');
    request.flush({ ...body, id: 't', revision: 1, estado: 'PENDIENTE' }, { status: 202, statusText: 'Accepted' });
    expect((await result).id).toBe('t');
  });
  it('cambia con la revisión esperada en el cuerpo', async () => {
    const body: FollowupChange = { expected_revision: 4, estado: 'RESUELTA', responsable: 'rosa', vencimiento: '2026-10-03T12:00:00Z' };
    const result = api.change('tarea/1', body, 'csrf-rosa', 'clave-2');
    const request = http.expectOne('/v1/seguimientos/tarea%2F1');
    expect(request.request.method).toBe('PATCH');
    expect(request.request.body).toEqual(body);
    expect(request.request.headers.get('Idempotency-Key')).toBe('clave-2');
    request.flush({ id: 'tarea/1', revision: 5, estado: 'RESUELTA' });
    await result;
  });
});
