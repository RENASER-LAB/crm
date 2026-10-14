import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import {
  Kpis,
  KpisApi,
  MetricasBot,
  SIN_DATO,
  costoTotalBot,
  deMayorAMenor,
  etiquetaOperacion,
  etiquetaEstado,
  latenciaBot,
  notaCostoBot,
  periodoDelBot,
  etiquetaMotivo,
  grafico,
  hoyEnLima,
  pasosDelEmbudo,
  porcentaje,
  rangoUltimos,
  restarDias,
  textoPorcentaje,
  tonoEstado,
} from './kpis';

describe('porcentajes', () => {
  it('redondea y no inventa un 0 % cuando no hay base', () => {
    expect(porcentaje(1, 3)).toBe(33);
    expect(porcentaje(2, 3)).toBe(67);
    expect(porcentaje(5, 0)).toBeNull();
    expect(textoPorcentaje(null)).toBe('—');
    expect(textoPorcentaje(40)).toBe('40 %');
  });
});

/** Casos portados de la bandeja aparte, ya retirada (`metricas/metricas.spec.ts`) (spec 011, research R1 y R6). */
describe('métricas del bot', () => {
  const base: MetricasBot = {
    as_of: '2026-10-02T12:00:00Z', captured: 4, confirmed_conversions: 1, pending: 2,
    known_cost: 0.25, unknown_cost_executions: 0, total_cost: 0.25,
  };

  it('nunca muestra un costo desconocido como cero', () => {
    expect(costoTotalBot({ ...base, total_cost: null, unknown_cost_executions: 3, known_cost: 0 })).toBe(SIN_DATO);
    expect(costoTotalBot({ ...base, total_cost: undefined })).toBe(SIN_DATO);
    // Aunque el total llegue, si hubo respuestas sin costo no se da por bueno.
    expect(costoTotalBot({ ...base, total_cost: 0.25, unknown_cost_executions: 1 })).toBe(SIN_DATO);
    expect(costoTotalBot({ ...base, total_cost: 0, unknown_cost_executions: 0 })).toMatch(/^0[.,]00$/);
    expect(costoTotalBot({ ...base, budgets: [{ resource: 'modelo', currency: 'USD', limit: 10, used: 1, percent: 10, stopped: false }] }))
      .toMatch(/^0[.,]25 USD$/);
    expect(notaCostoBot({ ...base, unknown_cost_executions: 2, total_cost: null })).toContain('no es el total');
    expect(notaCostoBot(base)).toContain('Todas');
  });

  it('muestra la latencia sin muestras como «sin dato»', () => {
    expect(latenciaBot(null)).toBe(SIN_DATO);
    expect(latenciaBot(undefined)).toBe(SIN_DATO);
    expect(latenciaBot(850)).toBe('850 ms');
    expect(latenciaBot(2500)).toMatch(/^2[.,]5 s$/);
  });

  it('pide el periodo de días de Lima completos, en instantes', () => {
    expect(periodoDelBot('2026-10-01', '2026-10-30')).toEqual({
      desde: '2026-10-01T05:00:00.000Z',
      hasta: '2026-10-31T05:00:00.000Z',
    });
  });

  it('etiqueta las operaciones del CRM y ordena de mayor a menor', () => {
    expect(etiquetaOperacion('INSCRIBIR')).toBe('Inscripciones');
    expect(etiquetaOperacion('ALGO_NUEVO')).toBe('Algo nuevo');
    expect(deMayorAMenor({ CONSULTAR: 2, INSCRIBIR: 5 })).toEqual([['INSCRIBIR', 5], ['CONSULTAR', 2]]);
    expect(deMayorAMenor(undefined)).toEqual([]);
  });

  it('consulta por el proxy del CRM, sin cuenta: la pone el CRM', async () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const http = TestBed.inject(HttpTestingController);
    const resultado = TestBed.inject(KpisApi).metricasBot('2026-10-01', '2026-10-02');
    const req = http.expectOne((r) => r.url === '/api/bandeja/metricas');
    expect(req.request.params.get('desde')).toBe('2026-10-01T05:00:00.000Z');
    expect(req.request.params.get('hasta')).toBe('2026-10-03T05:00:00.000Z');
    expect(req.request.params.has('account_id')).toBe(false);
    req.flush(base);
    expect((await resultado).captured).toBe(4);
    http.verify();
  });
});

describe('fechas de Lima', () => {
  it('hoy es el de Lima aunque en UTC ya sea mañana', () => {
    // 02:00 UTC del 11 = 21:00 del 10 en Lima
    expect(hoyEnLima(new Date('2026-09-11T02:00:00Z'))).toBe('2026-09-10');
  });

  it('resta días cruzando meses y arma el rango con hoy incluido', () => {
    expect(restarDias('2026-03-01', 1)).toBe('2026-02-28');
    expect(rangoUltimos(30, '2026-09-24')).toEqual({ desde: '2026-08-26', hasta: '2026-09-24' });
    expect(rangoUltimos(1, '2026-09-24')).toEqual({ desde: '2026-09-24', hasta: '2026-09-24' });
  });
});

describe('pasosDelEmbudo', () => {
  const embudo: Kpis['embudo'] = {
    conversacionesIniciadas: 50,
    interesados: 20,
    inscritos: 25,
    inscritosPorCanal: [{ clave: 'LANDING', cantidad: 20 }, { clave: 'WHATSAPP', cantidad: 5 }],
    confirmados: 15,
    asistieron: 12,
  };

  it('convierte cada paso desde el anterior; inscritos, solo lo que vino por el chat', () => {
    const pasos = pasosDelEmbudo(embudo);
    expect(pasos.map((p) => p.valor)).toEqual([50, 20, 25, 15, 12]);
    expect(pasos.map((p) => p.conversion)).toEqual([null, 40, 25, 60, 80]);
    expect(pasos.map((p) => p.ancho)).toEqual([100, 40, 50, 30, 24]);
  });

  it('sin datos: barras vacías y sin porcentajes', () => {
    const pasos = pasosDelEmbudo({
      conversacionesIniciadas: 0, interesados: 0, inscritos: 0, inscritosPorCanal: [], confirmados: 0, asistieron: 0,
    });
    expect(pasos.every((p) => p.ancho === 0 && p.conversion === null)).toBe(true);
  });
});

describe('grafico', () => {
  it('barras de inscritos y línea de conversaciones en la misma escala', () => {
    const g = grafico(
      [
        { fecha: '2026-09-01', inscritos: 2, conversaciones: 4 },
        { fecha: '2026-09-02', inscritos: 0, conversaciones: 1 },
      ],
      200,
      100,
    );
    expect(g.max).toBe(4);
    expect(g.barras).toHaveLength(2);
    expect(g.barras[0]).toMatchObject({ x: 10, y: 50, ancho: 80, alto: 50, valor: 2 });
    expect(g.barras[1]).toMatchObject({ x: 110, alto: 0 });
    expect(g.linea).toBe('50,0 150,75');
  });

  it('una serie vacía o en cero no divide entre cero', () => {
    expect(grafico([]).linea).toBe('');
    const g = grafico([{ fecha: '2026-09-01', inscritos: 0, conversaciones: 0 }], 100, 100);
    expect(g.max).toBe(1);
    expect(g.barras[0].alto).toBe(0);
  });
});

describe('etiquetas', () => {
  it('traduce lo conocido y deja legible lo nuevo', () => {
    expect(etiquetaEstado('RECHAZADO')).toBe('Frenado por nuestras reglas');
    expect(etiquetaEstado('ALGO_NUEVO')).toBe('Algo nuevo');
    expect(etiquetaMotivo('TOPE_DIARIO')).toBe('Ya recibió los mensajes del día');
    expect(etiquetaMotivo('131049')).toBe('131049');
    expect(tonoEstado('READ')).toBe('ok');
    expect(tonoEstado('FAILED')).toBe('mal');
    expect(tonoEstado('PENDIENTE')).toBe('neutro');
  });
});
