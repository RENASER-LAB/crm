import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { Invitaciones, InvitacionesApi } from './invitaciones-api';

const RESUMEN = { enviadas: 2, yaConversaban: 1, fuera: 0, dijeronSi: 1, pendientes: 3 };

describe('InvitacionesApi', () => {
  let http: HttpTestingController;
  let api: InvitacionesApi;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    api = TestBed.inject(InvitacionesApi);
  });
  afterEach(() => http.verify());

  it('consultar pide GET /api/admin/eventos/{id}/invitaciones y devuelve la respuesta tal cual', async () => {
    const cuerpo: Invitaciones = {
      puedeInvitar: true, razon: null, numero: '+51 928 000 111', publico: 12, previa: 'Hola *Ana*', resumen: RESUMEN,
    };
    const p = api.consultar('e1');
    const r = http.expectOne('/api/admin/eventos/e1/invitaciones');
    expect(r.request.method).toBe('GET');
    r.flush(cuerpo);
    expect(await p).toEqual(cuerpo);
  });

  it('enviar manda POST al mismo recurso y devuelve el resumen del 202', async () => {
    const p = api.enviar('e1');
    const r = http.expectOne('/api/admin/eventos/e1/invitaciones');
    expect(r.request.method).toBe('POST');
    r.flush(RESUMEN, { status: 202, statusText: 'Accepted' });
    expect(await p).toEqual(RESUMEN);
  });

  it('escapa el id en la ruta', () => {
    void api.consultar('a/b').catch(() => undefined);
    http.expectOne('/api/admin/eventos/a%2Fb/invitaciones').flush({});
  });
});
