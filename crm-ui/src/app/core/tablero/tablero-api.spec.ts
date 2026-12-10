import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { TableroApi, costoPorVenta, textoCostoPorVenta } from './tablero-api';

describe('TableroApi (spec 043, U-01)', () => {
  let api: TableroApi;
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(TableroApi);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('pide el tablero con marca y rango', async () => {
    const p = api.leer({ marcaId: 'm1', desde: '2026-11-01', hasta: '2026-11-30' });
    const r = http.expectOne((q) => q.url === '/api/admin/tablero');
    expect(r.request.params.get('marcaId')).toBe('m1');
    expect(r.request.params.get('desde')).toBe('2026-11-01');
    expect(r.request.params.get('hasta')).toBe('2026-11-30');
    r.flush({ desde: '2026-11-01', hasta: '2026-11-30', campanas: [] });
    expect((await p).campanas).toEqual([]);
  });

  it('carga el gasto de un día con Idempotency-Key', async () => {
    const p = api.cargarGasto({ campanaId: 'c1', varianteId: null, dia: '2026-11-20', monto: 400 }, 'k1');
    const r = http.expectOne({ method: 'PUT', url: '/api/admin/tablero/gasto' });
    expect(r.request.headers.get('Idempotency-Key')).toBe('k1');
    expect(r.request.body).toEqual({ campanaId: 'c1', varianteId: null, dia: '2026-11-20', monto: 400 });
    r.flush({ campanaId: 'c1', varianteId: null, dia: '2026-11-20', monto: 400 });
    expect((await p).monto).toBe(400);
  });

  it('el costo por venta: gasto entre ventas, o «sin gasto» / «sin ventas»', () => {
    expect(costoPorVenta(400, 2)).toBe(200);
    expect(textoCostoPorVenta(400, 2)).toBe('S/ 200.00');
    expect(textoCostoPorVenta(null, 2)).toBe('sin gasto');
    expect(textoCostoPorVenta(0, 2)).toBe('sin gasto');
    expect(textoCostoPorVenta(400, 0)).toBe('sin ventas');
    expect(costoPorVenta(400, 0)).toBeNull();
  });
});
