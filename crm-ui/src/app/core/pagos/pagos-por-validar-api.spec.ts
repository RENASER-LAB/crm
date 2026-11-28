import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { PagosPorValidarApi, dinero, errorDeValidacion } from './pagos-por-validar-api';

const CAPTURA = { id: 'k1', marcaId: 'm1', persona: 'Rosa', evento: 'Taller', monto: 30, moneda: 'PEN', recibidaEn: '2026-11-26T10:00:00Z', conImagen: true, ordenId: 'o1' };

describe('PagosPorValidarApi (spec 042, U-01)', () => {
  let api: PagosPorValidarApi;
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(PagosPorValidarApi);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('lista las pendientes, de una marca o de todas, aceptando {items} o un arreglo', async () => {
    const a = api.listar('m1');
    http.expectOne({ method: 'GET', url: '/api/admin/pagos/por-validar?marcaId=m1' }).flush({ items: [CAPTURA], total: 1 });
    expect((await a).map((c) => c.id)).toEqual(['k1']);
    const b = api.listar();
    http.expectOne({ method: 'GET', url: '/api/admin/pagos/por-validar' }).flush([CAPTURA]);
    expect(await b).toHaveLength(1);
  });

  it('trae la imagen como archivo para la vista previa', async () => {
    const p = api.archivo('k1');
    const r = http.expectOne({ method: 'GET', url: '/api/admin/pagos/capturas/k1/archivo' });
    expect(r.request.responseType).toBe('blob');
    r.flush(new Blob(['x'], { type: 'image/png' }));
    expect((await p).type).toBe('image/png');
  });

  it('validar manda la Idempotency-Key y la nota; reintentar con la misma clave no valida dos veces', async () => {
    const p = api.validar('k1', 'clave-1', 'Llegó S/ 30');
    const r = http.expectOne({ method: 'POST', url: '/api/admin/pagos/capturas/k1/validar' });
    expect(r.request.headers.get('Idempotency-Key')).toBe('clave-1');
    expect(r.request.body).toEqual({ nota: 'Llegó S/ 30' });
    r.flush({});
    await p;
    const q = api.validar('k1', 'clave-1');
    const r2 = http.expectOne('/api/admin/pagos/capturas/k1/validar');
    expect(r2.request.body).toEqual({});
    r2.flush({});
    await q;
  });

  it('rechazar manda el motivo y la clave', async () => {
    const p = api.rechazar('k1', 'La imagen no se lee', 'clave-2');
    const r = http.expectOne({ method: 'POST', url: '/api/admin/pagos/capturas/k1/rechazar' });
    expect(r.request.body).toEqual({ motivo: 'La imagen no se lee' });
    expect(r.request.headers.get('Idempotency-Key')).toBe('clave-2');
    r.flush({});
    await p;
  });

  it('da el monto con la moneda de la orden', () => {
    expect(dinero(30, 'PEN')).toBe('S/ 30.00');
    expect(dinero(12.5)).toBe('S/ 12.50');
    expect(dinero(10, 'USD')).toBe('US$ 10.00');
  });

  it('explica cada fallo en llano, sin el mensaje crudo', () => {
    const e = (status: number, code?: string) => new HttpErrorResponse({ status, error: code ? { code } : null });
    expect(errorDeValidacion(e(409, 'sin_cupo'))).toContain('cupo');
    expect(errorDeValidacion(e(409, 'ya_validada'))).toContain('Ya la resolvió');
    expect(errorDeValidacion(e(403))).toContain('permiso');
    expect(errorDeValidacion(e(404))).toContain('ya no está');
    expect(errorDeValidacion(e(0))).toContain('conexión');
    expect(errorDeValidacion(new Error('boom'))).not.toContain('boom');
  });
});
