import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import {
  ReportesApi,
  bloquesDeMarkdown,
  etiquetaProveedor,
  etiquetaSemana,
  formatoCosto,
  lunesDe,
  ultimasSemanas,
} from './reportes';

describe('ReportesApi', () => {
  let api: ReportesApi;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(ReportesApi);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('lista los reportes del evento', async () => {
    const p = api.listar('e1');
    const r = http.expectOne((x) => x.url === '/api/admin/agentes/reportes' && x.params.get('eventoId') === 'e1');
    expect(r.request.method).toBe('GET');
    r.flush([]);
    expect(await p).toEqual([]);
  });

  it('pide el reporte con el evento y el lunes de la semana', async () => {
    const p = api.pedir('e1', '2026-11-02');
    const r = http.expectOne('/api/admin/agentes/reportes');
    expect(r.request.method).toBe('POST');
    expect(r.request.body).toEqual({ eventoId: 'e1', semana: '2026-11-02' });
    r.flush({ id: 't1', estado: 'PENDIENTE' });
    expect((await p).id).toBe('t1');
  });

  it('regenera, decide y lee el detalle por su ruta', async () => {
    const a = api.regenerar('t1');
    http.expectOne('/api/admin/agentes/reportes/t1/regenerar').flush({ id: 't1' });
    await a;

    const b = api.decidir('t1', 'DESCARTADA');
    const r = http.expectOne('/api/admin/agentes/reportes/t1/decision');
    expect(r.request.body).toEqual({ accion: 'DESCARTADA' });
    r.flush({ id: 't1' });
    await b;

    const c = api.detalle('t1');
    http.expectOne('/api/admin/agentes/reportes/t1').flush({ id: 't1' });
    await c;
  });
});

describe('semanas', () => {
  it('el lunes de cualquier día de la semana, domingo incluido', () => {
    expect(lunesDe(new Date(2026, 10, 2))).toBe('2026-11-02'); // lunes
    expect(lunesDe(new Date(2026, 10, 5))).toBe('2026-11-02'); // jueves
    expect(lunesDe(new Date(2026, 10, 8))).toBe('2026-11-02'); // domingo
    expect(lunesDe(new Date(2026, 10, 9))).toBe('2026-11-09');
  });

  it('las últimas semanas, la actual primero y cruzando de año', () => {
    expect(ultimasSemanas(new Date(2026, 0, 7), 3)).toEqual(['2026-01-05', '2025-12-29', '2025-12-22']);
  });

  it('la etiqueta va de lunes a domingo', () => {
    expect(etiquetaSemana('2026-11-02')).toMatch(/2.*nov.*8.*nov/);
  });
});

describe('textos', () => {
  it('el markdown simple da títulos, listas y negrita, sin HTML', () => {
    const b = bloquesDeMarkdown('## Lo que pasó\nHubo **40** inscritos\ny buen ritmo.\n\n- Primero\n* Segundo <b>x</b>');
    expect(b.map((x) => x.tipo)).toEqual(['titulo', 'parrafo', 'item', 'item']);
    expect(b[1].partes).toEqual([
      { texto: 'Hubo ', negrita: false },
      { texto: '40', negrita: true },
      { texto: ' inscritos y buen ritmo.', negrita: false },
    ]);
    // El HTML del texto queda como texto, nunca como etiqueta.
    expect(b[3].partes[0].texto).toBe('Segundo <b>x</b>');
  });

  it('proveedor y costo para personas', () => {
    expect(etiquetaProveedor('SUSCRIPCION')).toBe('Suscripción de ChatGPT');
    expect(etiquetaProveedor('FALSO')).toBe('Texto de prueba');
    expect(etiquetaProveedor('OTRO_NUEVO')).toBe('OTRO_NUEVO');
    expect(formatoCosto(0)).toBe('US$ 0.00');
    expect(formatoCosto(0.0123)).toBe('US$ 0.01');
    expect(formatoCosto(0.0042)).toBe('US$ 0.0042');
  });
});
