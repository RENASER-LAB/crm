import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { Numero } from '../../core/numeros/numeros-api';
import { PlantillaWa } from '../../core/plantillas/plantillas-api';
import { INTERVALO_REVISION_MS, PlantillasPage, volverSeguro } from './plantillas-page';

const p = (estado: PlantillaWa['estado'], extra: Partial<PlantillaWa> = {}): PlantillaWa => ({
  nombre: 'recordatorio_corto', idioma: 'es', categoria: 'UTILIDAD', estado, motivoRechazo: null,
  cuerpo: 'Hola {{1}}, gracias.', variables: 1, botones: [], actualizadoEn: '2026-10-01T10:00:00Z', origen: 'CRM', ...extra,
});

const numero = (id: string, nombre: string, principal: boolean): Numero =>
  ({ id, nombre, numeroVisible: principal ? '51900000001' : '51969485100', principal, estado: 'ACTIVO' }) as Numero;
const NUMEROS = [numero('renaser', 'Renaser', true), numero('kelin', 'Kelin Merma', false)];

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
    http.expectOne('/api/admin/numeros-whatsapp').flush([]);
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
    http.expectOne('/api/admin/numeros-whatsapp').flush([]);
    http.expectOne('/api/admin/plantillas').flush([p('EN_REVISION')]);
    await vi.advanceTimersByTimeAsync(0);
    f.destroy();
    await vi.advanceTimersByTimeAsync(INTERVALO_REVISION_MS * 2);
    http.expectNone('/api/admin/plantillas');
  });

  it('con más de un número ofrece elegir la cuenta: el principal usa la de siempre y otro pide la suya', async () => {
    const f = TestBed.createComponent(PlantillasPage);
    f.detectChanges();
    http.expectOne('/api/admin/numeros-whatsapp').flush(NUMEROS);
    http.expectOne('/api/admin/plantillas').flush([p('APROBADA')]);
    await vi.advanceTimersByTimeAsync(0);
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    expect(el.querySelector('label[for=cuenta-plantillas]')?.textContent).toContain('Número / cuenta de WhatsApp');
    const select = el.querySelector('#cuenta-plantillas') as HTMLSelectElement;
    expect([...select.options].map((o) => o.textContent?.trim())).toEqual([
      expect.stringContaining('Renaser'),
      expect.stringContaining('Kelin Merma'),
    ]);
    expect(select.value).toBe('');

    select.value = 'kelin';
    select.dispatchEvent(new Event('change'));
    await vi.advanceTimersByTimeAsync(0);
    http.expectOne('/api/admin/plantillas?cuentaId=kelin').flush([p('APROBADA', { nombre: 'interes_evento' })]);
    await vi.advanceTimersByTimeAsync(0);
    f.detectChanges();
    expect(el.textContent).toContain('interes_evento');

    select.value = '';
    select.dispatchEvent(new Event('change'));
    await vi.advanceTimersByTimeAsync(0);
    http.expectOne('/api/admin/plantillas').flush([p('APROBADA')]);
    await vi.advanceTimersByTimeAsync(0);
    http.verify();
  });

  it('con un solo número no hay selector', async () => {
    const f = TestBed.createComponent(PlantillasPage);
    f.detectChanges();
    http.expectOne('/api/admin/numeros-whatsapp').flush([NUMEROS[0]]);
    http.expectOne('/api/admin/plantillas').flush([]);
    await vi.advanceTimersByTimeAsync(0);
    f.detectChanges();
    expect((f.nativeElement as HTMLElement).querySelector('#cuenta-plantillas')).toBeNull();
  });

  it('solo vuelve a pantallas de eventos del CRM', () => {
    expect(volverSeguro('/eventos/e1')).toBe('/eventos/e1');
    expect(volverSeguro('https://otra.web')).toBeNull();
    expect(volverSeguro('//otra.web/eventos/e1')).toBeNull();
    expect(volverSeguro(null)).toBeNull();
  });
});
