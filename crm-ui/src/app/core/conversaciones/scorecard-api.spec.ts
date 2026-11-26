import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { ScorecardApi, tramoDelPuntaje } from './scorecard-api';

describe('ScorecardApi (spec 043, U-01)', () => {
  let api: ScorecardApi;
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(ScorecardApi);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('pide el puntaje de una conversación por su id, sin teléfono en la URL', async () => {
    const p = api.deConversacion('c-1');
    const r = http.expectOne({ method: 'GET', url: '/api/bandeja/conversaciones/c-1/scorecard' });
    r.flush({ conversacionId: 'c-1', estado: 'CALIFICADA', total: 82, veto: false, ganadora: false, evaluados: 10, criterios: [], momentoClave: null, mejoras: [] });
    expect((await p).total).toBe(82);
  });

  it('un 404 es «sin calificar», no un error', async () => {
    const p = api.deConversacion('c-2');
    http.expectOne('/api/bandeja/conversaciones/c-2/scorecard').flush({}, { status: 404, statusText: 'No' });
    expect((await p).estado).toBe('SIN_CALIFICAR');
  });

  it('guarda en memoria: pedir la misma conversación dos veces es una sola llamada', async () => {
    const a = api.deConversacion('c-3');
    http.expectOne('/api/bandeja/conversaciones/c-3/scorecard').flush({ conversacionId: 'c-3', estado: 'COACH_APAGADO', total: null, veto: false, ganadora: false, evaluados: 0, criterios: [], momentoClave: null, mejoras: [] });
    await a;
    expect((await api.deConversacion('c-3')).estado).toBe('COACH_APAGADO');
  });

  it('el tramo sale del número: 90+ ganadora, 75+ bien, 60+ regular, menos mejorar', () => {
    expect(tramoDelPuntaje(95).clave).toBe('ganadora');
    expect(tramoDelPuntaje(80).clave).toBe('bien');
    expect(tramoDelPuntaje(60).clave).toBe('regular');
    expect(tramoDelPuntaje(59).clave).toBe('mejorar');
    expect(tramoDelPuntaje(59).texto).toContain('Mejorar');
  });
});
