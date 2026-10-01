import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { PlantillaWa } from '../../core/plantillas/plantillas-api';
import { INTERVALO_REVISION_MS, PlantillasPage, volverSeguro } from './plantillas-page';

const p = (estado: PlantillaWa['estado'], extra: Partial<PlantillaWa> = {}): PlantillaWa => ({
  nombre: 'recordatorio_corto', idioma: 'es', categoria: 'UTILIDAD', estado, motivoRechazo: null,
  cuerpo: 'Hola {{1}}, gracias.', variables: 1, botones: [], actualizadoEn: '2026-10-01T10:00:00Z', origen: 'CRM', ...extra,
});

describe('PlantillasPage', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    vi.useFakeTimers();
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])] });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => vi.useRealTimers());

  it('vuelve a pedir la lista cada 5 s mientras alguna está en revisión, y para al resolverse', async () => {
    const f = TestBed.createComponent(PlantillasPage);
    f.detectChanges();
    http.expectOne('/api/admin/plantillas').flush([p('EN_REVISION')]);
    await vi.advanceTimersByTimeAsync(0);
    f.detectChanges();
    expect((f.nativeElement as HTMLElement).querySelector('[data-estado=EN_REVISION]')?.textContent).toContain('En revisión');

    await vi.advanceTimersByTimeAsync(INTERVALO_REVISION_MS);
    http.expectOne('/api/admin/plantillas').flush([p('RECHAZADA', { motivoRechazo: 'Parece promoción.' })]);
    await vi.advanceTimersByTimeAsync(0);
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    expect(el.querySelector('[data-estado=RECHAZADA]')).not.toBeNull();
    expect(el.querySelector('.motivo')?.textContent).toContain('Parece promoción.');

    await vi.advanceTimersByTimeAsync(INTERVALO_REVISION_MS * 2);
    http.expectNone('/api/admin/plantillas');
    http.verify();
  });

  it('al salir de la página deja de vigilar', async () => {
    const f = TestBed.createComponent(PlantillasPage);
    f.detectChanges();
    http.expectOne('/api/admin/plantillas').flush([p('EN_REVISION')]);
    await vi.advanceTimersByTimeAsync(0);
    f.destroy();
    await vi.advanceTimersByTimeAsync(INTERVALO_REVISION_MS * 2);
    http.expectNone('/api/admin/plantillas');
  });

  it('solo vuelve a pantallas de eventos del CRM', () => {
    expect(volverSeguro('/eventos/e1')).toBe('/eventos/e1');
    expect(volverSeguro('https://otra.web')).toBeNull();
    expect(volverSeguro('//otra.web/eventos/e1')).toBeNull();
    expect(volverSeguro(null)).toBeNull();
  });
});
