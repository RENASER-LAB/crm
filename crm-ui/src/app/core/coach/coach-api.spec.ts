import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { CoachApi, ErrorCoach, leerErrorCoach } from './coach-api';

describe('CoachApi (spec 043, U-01)', () => {
  let api: CoachApi;
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(CoachApi);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('lista los informes y lee uno', async () => {
    const l = api.informes('m1');
    http.expectOne((q) => q.url === '/api/admin/coach/informes' && q.params.get('marcaId') === 'm1').flush({ items: [{ id: 'i1' }] });
    expect((await l).map((i) => i.id)).toEqual(['i1']);
    const d = api.informe('i1');
    http.expectOne({ method: 'GET', url: '/api/admin/coach/informes/i1' }).flush({ id: 'i1', cambios: [] });
    expect((await d).id).toBe('i1');
  });

  it('aprobar, descartar y revertir son POST con Idempotency-Key y reintentar usa la misma', async () => {
    for (const [accion, url] of [['aprobar', 'aprobar'], ['descartar', 'descartar'], ['revertir', 'revertir']] as const) {
      const p = api[accion]('c1', 'clave-' + accion);
      const r = http.expectOne({ method: 'POST', url: `/api/admin/coach/cambios/c1/${url}` });
      expect(r.request.headers.get('Idempotency-Key')).toBe('clave-' + accion);
      r.flush({ id: 'c1', estado: 'X' });
      await p;
    }
  });

  it('pedir otro informe de la semana', async () => {
    const p = api.regenerar('i1', 'k');
    http.expectOne({ method: 'POST', url: '/api/admin/coach/informes/i1/regenerar' }).flush({ id: 'i2', cambios: [] });
    expect((await p).id).toBe('i2');
  });

  it('interruptores de la marca: lee y guarda califica e informe', async () => {
    const g = api.interruptores('m1');
    http.expectOne({ method: 'GET', url: '/api/admin/marcas/m1/coach' }).flush({ califica: false, informe: false });
    expect((await g).califica).toBe(false);
    const s = api.guardarInterruptores('m1', { califica: true, informe: false });
    const r = http.expectOne({ method: 'PUT', url: '/api/admin/marcas/m1/coach' });
    expect(r.request.body).toEqual({ califica: true, informe: false });
    r.flush({ califica: true, informe: false });
    expect((await s).califica).toBe(true);
  });

  it('un 409 se dice «desactualizado» y un 403 «sin permiso», sin mostrar el texto crudo', () => {
    const a = leerErrorCoach(new HttpErrorResponse({ status: 409, error: { message: 'SQL raro' } }));
    expect(a).toBeInstanceOf(ErrorCoach);
    expect(a.desactualizado).toBe(true);
    expect(a.message).not.toContain('SQL');
    expect(a.message).toContain('desactualizado');
    expect(leerErrorCoach(new HttpErrorResponse({ status: 403 })).message).toContain('permiso');
    expect(leerErrorCoach(new HttpErrorResponse({ status: 0 })).message).toContain('conexión');
  });
});
