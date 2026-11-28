import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { Scorecard } from '../../core/conversaciones/scorecard-api';
import { ScorecardChip } from './scorecard-chip';

const BASE: Scorecard = {
  conversacionId: 'c1', estado: 'CALIFICADA', total: 82, veto: false, ganadora: false, evaluados: 10,
  criterios: [{ clave: 'precio', etiqueta: 'Precio correcto', puntos: 10, max: 10 }, { clave: 'cierre', etiqueta: 'Propone el cierre', puntos: 4, max: 10, nota: 'No pidió la inscripción' }],
  momentoClave: 'Cuando preguntó por el precio', mejoras: ['Pedir la inscripción antes'],
};

async function asentar(f: ComponentFixture<unknown>): Promise<void> {
  await f.whenStable();
  await new Promise((r) => setTimeout(r));
  f.detectChanges();
}

describe('ScorecardChip (spec 043, U-02)', () => {
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  async function pintar(datos: Scorecard, detalle = false): Promise<HTMLElement> {
    const f = TestBed.createComponent(ScorecardChip);
    f.componentRef.setInput('conversacionId', 'c1');
    f.componentRef.setInput('detalle', detalle);
    f.detectChanges();
    TestBed.tick();
    http.expectOne('/api/bandeja/conversaciones/c1/scorecard').flush(datos);
    await asentar(f);
    return f.nativeElement as HTMLElement;
  }

  it('muestra el número y el tramo con su palabra, no solo el color', async () => {
    const el = await pintar(BASE);
    const chip = el.querySelector('[data-puntaje]')!;
    expect(chip.textContent).toContain('82');
    expect(chip.textContent).toContain('Bien');
  });

  it('con veto lo dice aparte', async () => {
    const el = await pintar({ ...BASE, total: 59, veto: true });
    expect(el.textContent).toContain('Veto');
  });

  it('sin calificar y coach apagado se dicen con palabras', async () => {
    expect((await pintar({ ...BASE, estado: 'SIN_CALIFICAR', total: null })).textContent).toContain('Sin calificar');
  });

  it('coach apagado no muestra puntaje', async () => {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    const el = await pintar({ ...BASE, estado: 'COACH_APAGADO', total: null });
    expect(el.textContent).toContain('Coach apagado');
    expect(el.querySelector('[data-puntaje]')).toBeNull();
  });

  it('en el detalle despliega criterios, momento clave y mejoras; en la lista no', async () => {
    const lista = await pintar(BASE, false);
    expect(lista.querySelector('[data-criterios]')).toBeNull();
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    const det = await pintar(BASE, true);
    expect(det.querySelectorAll('[data-criterio]').length).toBe(2);
    expect(det.textContent).toContain('4 / 10');
    expect(det.textContent).toContain('No pidió la inscripción');
    expect(det.textContent).toContain('Cuando preguntó por el precio');
    expect(det.textContent).toContain('Pedir la inscripción antes');
  });

  it('compacto (en la lista) solo muestra el puntaje; sin calificar o apagado no hace ruido', async () => {
    const f = TestBed.createComponent(ScorecardChip);
    f.componentRef.setInput('conversacionId', 'c1');
    f.componentRef.setInput('compacto', true);
    f.detectChanges();
    TestBed.tick();
    http.expectOne('/api/bandeja/conversaciones/c1/scorecard').flush({ ...BASE, estado: 'COACH_APAGADO', total: null });
    await asentar(f);
    expect((f.nativeElement as HTMLElement).textContent?.trim()).toBe('');
  });

  it('si el CRM falla no muestra nada (no estorba la conversación)', async () => {
    const f = TestBed.createComponent(ScorecardChip);
    f.componentRef.setInput('conversacionId', 'c1');
    f.detectChanges();
    TestBed.tick();
    http.expectOne('/api/bandeja/conversaciones/c1/scorecard').flush({}, { status: 500, statusText: 'x' });
    await asentar(f);
    expect((f.nativeElement as HTMLElement).textContent?.trim()).toBe('');
  });
});
