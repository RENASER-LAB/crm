import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Metrics } from '../types';
import { MetricasApi } from './metricas-api';
import { MetricasPanel } from './metricas';
import { knownCostNote, lastDays, latencyLabel, SIN_DATO, totalCostLabel } from './presentacion';

describe('Métricas', () => {
  const base: Metrics = { as_of: '2026-10-02T12:00:00Z', captured: 4, confirmed_conversions: 1, pending: 2,
    known_cost: 0.25, unknown_cost_executions: 0, total_cost: 0.25 };

  it('nunca muestra un costo desconocido como cero', () => {
    expect(totalCostLabel({ ...base, total_cost: null, unknown_cost_executions: 3, known_cost: 0 })).toBe(SIN_DATO);
    expect(totalCostLabel({ ...base, total_cost: undefined })).toBe(SIN_DATO);
    expect(totalCostLabel({ ...base, total_cost: 0, unknown_cost_executions: 0 })).toMatch(/^0[.,]00$/);
    expect(knownCostNote({ ...base, unknown_cost_executions: 2, total_cost: null })).toContain('no es el total');
  });
  it('muestra latencia sin muestras como sin dato', () => {
    expect(latencyLabel(null)).toBe(SIN_DATO);
    expect(latencyLabel(850)).toBe('850 ms');
    expect(latencyLabel(2500)).toMatch(/^2[.,]5 s$/);
  });
  it('calcula el periodo hacia atrás desde ahora', () => {
    const now = Date.parse('2026-10-31T00:00:00Z');
    expect(lastDays(30, now)).toEqual({ desde: '2026-10-01T00:00:00.000Z', hasta: '2026-10-31T00:00:00.000Z' });
  });
  it('consulta por cuenta y periodo con cookie', async () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const http = TestBed.inject(HttpTestingController);
    const result = TestBed.inject(MetricasApi).get('cuenta', '2026-10-01T00:00:00.000Z', '2026-10-02T00:00:00.000Z');
    const request = http.expectOne((req) => req.url === '/v1/metricas');
    expect(request.request.params.get('account_id')).toBe('cuenta');
    expect(request.request.params.get('desde')).toBe('2026-10-01T00:00:00.000Z');
    expect(request.request.withCredentials).toBe(true);
    request.flush(base);
    expect((await result).captured).toBe(4);
    http.verify();
  });
  it('el panel carga la cuenta activa y avisa la sesión vencida', async () => {
    const api = { get: vi.fn().mockRejectedValue(new HttpErrorResponse({ status: 401 })) };
    TestBed.configureTestingModule({ providers: [{ provide: MetricasApi, useValue: api }] });
    const fixture = TestBed.createComponent(MetricasPanel);
    const expired = vi.fn();
    fixture.componentInstance.expired.subscribe(expired);
    fixture.componentRef.setInput('accountId', 'cuenta');
    fixture.detectChanges();
    await fixture.whenStable();
    expect(api.get).toHaveBeenCalledWith('cuenta', expect.any(String), expect.any(String));
    expect(expired).toHaveBeenCalled();
  });
});
