import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { EstadoAgente, puntosDe } from './estado-agente';

const BASE = { listo: true, modo: 'real', sesionChatgpt: true, respaldoClave: true, cola: 0, pausaLimiteHasta: null, mediciones: null };

async function asentar(f: ComponentFixture<unknown>): Promise<void> {
  await f.whenStable();
  await new Promise((r) => setTimeout(r));
  f.detectChanges();
}

describe('EstadoAgente (spec 041, U-05)', () => {
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  async function pintar(cuerpo: object, status = 200): Promise<ComponentFixture<EstadoAgente>> {
    const f = TestBed.createComponent(EstadoAgente);
    f.detectChanges();
    TestBed.tick();
    http.expectOne('/api/admin/agente/estado').flush(cuerpo, { status, statusText: 'x' });
    await asentar(f);
    return f;
  }
  const texto = (f: ComponentFixture<EstadoAgente>) => (f.nativeElement as HTMLElement).textContent ?? '';

  it('muestra la suscripción conectada, el respaldo y las mediciones', async () => {
    const f = await pintar({ ...BASE, mediciones: { p50Ms: 4200, p95Ms: 11800, pctRespaldo: 3, pctSaturado: 1 } });
    expect(texto(f)).toContain('Suscripción de ChatGPT conectada');
    expect(texto(f)).toContain('Respaldo con clave disponible');
    expect(texto(f)).toContain('4.2 s');
    expect(texto(f)).toContain('11.8 s');
    expect(texto(f)).toContain('3 % fue a respaldo');
  });

  it('dice cuándo la suscripción no está conectada, está saturado o en pausa por el límite', () => {
    const t = puntosDe({ ...BASE, sesionChatgpt: false, cola: 3, pausaLimiteHasta: '2026-11-25T12:00:00Z', respaldoClave: false }).map((p) => p.texto);
    expect(t).toContain('Suscripción de ChatGPT sin conectar');
    expect(t).toContain('Saturado: hay cola');
    expect(t).toContain('Cupo del plan agotado: en pausa');
    expect(t).toContain('Sin respaldo con clave');
  });

  it('servicio apagado: lo dice sin más', async () => {
    const f = await pintar({ ...BASE, listo: false });
    expect(texto(f)).toContain('Servicio de modelos sin respuesta');
  });

  it('con error ofrece Reintentar', async () => {
    const f = await pintar({}, 500);
    expect(texto(f)).toContain('No se pudo ver el estado');
    expect(f.nativeElement.querySelector('[role="alert"] button')?.textContent).toContain('Reintentar');
  });
});
