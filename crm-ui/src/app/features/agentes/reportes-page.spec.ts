import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { ultimasSemanas } from '../../core/agentes/reportes';
import { ReportesPage } from './reportes-page';

const LUNES = ultimasSemanas(new Date(), 1)[0];

function reporte(extra: Record<string, unknown> = {}) {
  return {
    id: 't1', alcanceTipo: 'EVENTO', alcanceId: 'e1', alcanceNombre: 'Paraíso Renaser', desde: LUNES, hasta: LUNES,
    estado: 'LISTA', motivo: null, intentos: 1, creadaEn: '2026-11-03T15:00:00Z', actualizadaEn: '2026-11-03T15:01:00Z',
    propuesta: {
      id: 'p1', texto: '## Lo que pasó\nHubo **40** inscritos e ingresos de S/ 1,200.', proveedor: 'SUSCRIPCION',
      modelo: 'gpt-6.1-sol', esfuerzo: 'xhigh', tokensEntrada: 1000, tokensSalida: 200, costoUsd: 0,
      creadaEn: '2026-11-03T15:01:00Z',
      validacion: { resultado: 'AUTOMATICO', regla: 'OK', reglaTexto: 'Pasó todas las reglas', detalle: null },
      decision: { quien: 'SISTEMA', accion: 'APROBADA', decididaEn: '2026-11-03T15:01:00Z' },
    },
    ...extra,
  };
}

describe('ReportesPage', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    localStorage.setItem('crm.eventoId', 'e1');
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    localStorage.removeItem('crm.eventoId');
    http.match(() => true);
  });

  async function pintar(reportes: unknown[]): Promise<ComponentFixture<ReportesPage>> {
    const f = TestBed.createComponent(ReportesPage);
    f.detectChanges();
    http.match('/api/eventos').forEach((r) => r.flush([{ id: 'e1', nombre: 'Paraíso Renaser' }]));
    http.match('/api/admin/eventos').forEach((r) => r.flush([{ id: 'e1', nombre: 'Paraíso Renaser', publicado: true }]));
    TestBed.tick();
    http.expectOne((r) => r.url === '/api/admin/agentes/reportes' && r.params.get('eventoId') === 'e1').flush(reportes);
    await f.whenStable();
    f.detectChanges();
    return f;
  }

  const texto = (f: ComponentFixture<ReportesPage>) => (f.nativeElement as HTMLElement).textContent ?? '';
  const boton = (f: ComponentFixture<ReportesPage>, nombre: string) =>
    [...(f.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.trim() === nombre);

  it('pinta el texto, la regla del Validador, el proveedor, el modelo y el costo', async () => {
    const f = await pintar([reporte()]);
    const el = f.nativeElement as HTMLElement;

    expect(texto(f)).toContain('Listo');
    expect(el.querySelector('[data-texto] h3')?.textContent).toContain('Lo que pasó');
    expect(el.querySelector('[data-texto] b')?.textContent).toBe('40');
    expect(el.querySelector('[data-validador]')?.textContent).toContain('Pasó todas las reglas');
    const meta = el.querySelector('[data-meta]')?.textContent?.replace(/\s+/g, ' ') ?? '';
    expect(meta).toContain('Suscripción de ChatGPT');
    expect(meta).toContain('gpt-6.1-sol');
    expect(meta).toContain('US$ 0.00');
    expect(el.querySelector('[data-decision]')?.textContent).toContain('el sistema');
  });

  it('«Generar reporte» pide la semana elegida y vuelve a leer la lista', async () => {
    const f = await pintar([]);
    expect(texto(f)).toContain('Todavía no hay un reporte de esta semana');

    boton(f, 'Generar reporte')?.click();
    const pedido = http.expectOne((r) => r.method === 'POST' && r.url === '/api/admin/agentes/reportes');
    expect(pedido.request.body).toEqual({ eventoId: 'e1', semana: LUNES });
    pedido.flush(reporte({ estado: 'PENDIENTE', propuesta: null }), { status: 202, statusText: 'Accepted' });
    // Sin whenStable: esperaría a la lectura que justamente hay que contestar.
    await new Promise((r) => setTimeout(r, 0));
    TestBed.tick();

    http.expectOne((r) => r.method === 'GET' && r.url === '/api/admin/agentes/reportes')
      .flush([reporte({ estado: 'PENDIENTE', propuesta: null })]);
    await f.whenStable();
    f.detectChanges();
    expect(texto(f)).toContain('En la cola');
    expect(texto(f)).toContain('se actualiza sola');
  });

  it('mientras está en curso se vuelve a preguntar solo', async () => {
    const original = globalThis.setTimeout;
    const pendientes: { fn: () => void; ms: number }[] = [];
    globalThis.setTimeout = ((fn: () => void, ms: number) => {
      if (ms === 3000) {
        pendientes.push({ fn, ms });
        return 0 as unknown as ReturnType<typeof setTimeout>;
      }
      return original(fn, ms);
    }) as typeof setTimeout;
    try {
      const f = await pintar([reporte({ estado: 'EN_CURSO', propuesta: null })]);
      expect(texto(f)).toContain('Redactando');
      expect(pendientes.length).toBeGreaterThan(0);

      pendientes[0].fn();
      TestBed.tick();
      http.expectOne((r) => r.method === 'GET' && r.url === '/api/admin/agentes/reportes')
        .flush([reporte()]);
      await f.whenStable();
      f.detectChanges();
      expect(texto(f)).toContain('Listo');
      expect(texto(f)).not.toContain('Redactando');
    } finally {
      globalThis.setTimeout = original;
    }
  });

  it('un reporte fallido muestra su motivo y «Reintentar» vuelve a pedirlo', async () => {
    const f = await pintar([reporte({ estado: 'FALLIDA', motivo: 'El agente no tiene clave de IA configurada.', propuesta: null })]);
    expect(texto(f)).toContain('Falló');
    expect(texto(f)).toContain('El agente no tiene clave de IA configurada.');

    boton(f, 'Reintentar')?.click();
    const pedido = http.expectOne((r) => r.method === 'POST' && r.url === '/api/admin/agentes/reportes');
    expect(pedido.request.body).toEqual({ eventoId: 'e1', semana: LUNES });
    pedido.flush(reporte({ estado: 'PENDIENTE', propuesta: null }), { status: 202, statusText: 'Accepted' });
  });

  it('un texto bloqueado enseña su regla y solo deja descartar; «Regenerar» pide otra propuesta', async () => {
    const bloqueado = reporte({
      propuesta: {
        ...reporte().propuesta,
        validacion: { resultado: 'BLOQUEADO', regla: 'CIFRA_NO_CALCULADA', reglaTexto: 'El texto trae una cifra que el CRM no calculó', detalle: null },
        decision: null,
      },
    });
    const f = await pintar([bloqueado]);
    const validador = (f.nativeElement as HTMLElement).querySelector('[data-validador]');
    expect(validador?.getAttribute('data-resultado')).toBe('BLOQUEADO');
    expect(validador?.textContent).toContain('una cifra que el CRM no calculó');
    expect(boton(f, 'Aprobar')).toBeUndefined();
    expect(boton(f, 'Descartar')).toBeDefined();

    boton(f, 'Regenerar')?.click();
    http.expectOne((r) => r.method === 'POST' && r.url === '/api/admin/agentes/reportes/t1/regenerar')
      .flush(reporte({ estado: 'PENDIENTE' }), { status: 202, statusText: 'Accepted' });
  });

  it('un error al pedir se muestra en llano', async () => {
    const f = await pintar([]);
    boton(f, 'Generar reporte')?.click();
    http.expectOne((r) => r.method === 'POST').flush({ detail: 'La semana debe empezar un lunes.' }, { status: 400, statusText: 'Bad Request' });
    await f.whenStable();
    f.detectChanges();
    expect(texto(f)).toContain('La semana debe empezar un lunes.');
  });
});
