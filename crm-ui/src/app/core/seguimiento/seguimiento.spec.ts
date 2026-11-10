import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { CasoSeguimiento, SeguimientoApi, mensajeDeSeguimiento, porcentaje, puedeEnviarse } from './seguimiento';

describe('SeguimientoApi', () => {
  let api: SeguimientoApi;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(SeguimientoApi);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('lista con marcaId y, si hay, evento y estado', async () => {
    const p = api.listar('m1', 'e1', 'BORRADOR');
    const r = http.expectOne((x) => x.url === '/api/admin/seguimiento');
    expect(r.request.method).toBe('GET');
    expect(r.request.params.get('marcaId')).toBe('m1');
    expect(r.request.params.get('eventoId')).toBe('e1');
    expect(r.request.params.get('estado')).toBe('BORRADOR');
    r.flush({ items: [], total: 0 });
    await p;

    const q = api.listar('m1');
    const s = http.expectOne((x) => x.url === '/api/admin/seguimiento');
    expect(s.request.params.has('eventoId')).toBe(false);
    s.flush({ items: [], total: 0 });
    await q;
  });

  it('tomar, soltar, aprobar, descartar, recalcular y analizar usan sus rutas y cuerpos', async () => {
    const llamadas: [Promise<unknown>, string, unknown][] = [
      [api.tomar('c1'), '/api/admin/seguimiento/c1/tomar', {}],
      [api.soltar('c1'), '/api/admin/seguimiento/c1/soltar', {}],
      [api.aprobar('c1', 'Hola'), '/api/admin/seguimiento/c1/aprobar', { texto: 'Hola' }],
      [api.descartar('c1', null), '/api/admin/seguimiento/c1/descartar', { motivo: null }],
      [api.recalcular('c1', 'Dijo que sí'), '/api/admin/seguimiento/c1/recalcular', { comentario: 'Dijo que sí' }],
      [api.analizar('m1', null), '/api/admin/seguimiento/analizar', { marcaId: 'm1', eventoId: null }],
    ];
    for (const [p, url, cuerpo] of llamadas) {
      const r = http.expectOne(url);
      expect(r.request.method).toBe('POST');
      expect(r.request.body).toEqual(cuerpo);
      r.flush({});
      await p;
    }
  });

  it('el acierto se pide por marca', async () => {
    const p = api.acierto('m1');
    const r = http.expectOne((x) => x.url === '/api/admin/seguimiento/acierto');
    expect(r.request.params.get('marcaId')).toBe('m1');
    r.flush({ rangos: [] });
    expect(await p).toEqual({ rangos: [] });
  });
});

describe('textos y reglas de seguimiento', () => {
  const caso = (extra: Partial<CasoSeguimiento> = {}) =>
    ({ estado: 'BORRADOR', borrador: { texto: 'x', modalidad: 'TEXTO' }, ...extra }) as CasoSeguimiento;

  it('un caso bloqueado nunca ofrece enviar', () => {
    expect(puedeEnviarse(caso())).toBe(true);
    expect(puedeEnviarse(caso({ estado: 'BLOQUEADO' }))).toBe(false);
    expect(puedeEnviarse(caso({ motivoBloqueo: 'Pidió no contacto' }))).toBe(false);
    expect(puedeEnviarse(caso({ borrador: null }))).toBe(false);
  });

  it('el porcentaje de la barra se acota', () => {
    expect(porcentaje(10, 20)).toBe(50);
    expect(porcentaje(30, 20)).toBe(100);
    expect(porcentaje(5, 0)).toBe(0);
  });

  it('los errores del CRM salen en llano', () => {
    const e = (status: number, code?: string) => new HttpErrorResponse({ status, error: code ? { code, message: 'm' } : null });
    expect(mensajeDeSeguimiento(e(409, 'caso_tomado_por_otra_persona'))).toContain('Otra persona');
    expect(mensajeDeSeguimiento(e(409, 'plantilla_no_aprobada'))).toContain('no está aprobada');
    expect(mensajeDeSeguimiento(e(409, 'envio_no_permitido'))).toContain('No se puede enviar');
    expect(mensajeDeSeguimiento(e(503, 'bot_no_disponible'))).toContain('no está disponible');
    expect(mensajeDeSeguimiento(e(500))).toContain('No se pudo completar');
  });
});
