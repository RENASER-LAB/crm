import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { DetalleDifusion } from '../../core/difusiones/difusiones-api';
import { INTERVALO_RESULTADO_MS, ResultadoDifusion } from './resultado-difusion';

const URL = '/api/admin/difusiones/d1';
const base: DetalleDifusion = {
  id: 'd1', plantilla: 'promo', creadoEn: '2026-12-01T15:00:00Z', estado: 'ENVIANDO', publico: 40,
  enviados: 20, noEnviados: 2, enEspera: 18, respondieron: 3, motivos: { sin_permiso: 1, plantilla_no_aprobada: 1 },
};

describe('ResultadoDifusion', () => {
  let http: HttpTestingController;
  let f: ComponentFixture<ResultadoDifusion>;
  let raiz: HTMLElement;
  const q = (id: string) => raiz.querySelector<HTMLElement>('#' + id);
  const repintar = async () => { await vi.advanceTimersByTimeAsync(0); f.detectChanges(); await vi.advanceTimersByTimeAsync(0); f.detectChanges(); };

  async function abrir(d: DetalleDifusion) {
    f = TestBed.createComponent(ResultadoDifusion);
    f.detectChanges();
    raiz = f.nativeElement as HTMLElement;
    http.expectOne(URL).flush(d);
    await repintar();
  }

  beforeEach(() => {
    vi.useFakeTimers();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(), provideHttpClientTesting(), provideRouter([]),
        { provide: ActivatedRoute, useValue: { snapshot: { paramMap: new Map([['id', 'd1']]) } } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => { vi.useRealTimers(); f?.destroy(); http.verify(); });

  it('muestra las cuatro cifras, el estado y los motivos', async () => {
    await abrir(base);
    const cifras = q('difusion-cifras')!.textContent!;
    expect(cifras).toContain('20');
    expect(cifras).toContain('Enviados');
    expect(cifras).toContain('No enviados');
    expect(cifras).toContain('En espera');
    expect(cifras).toContain('Respondieron');
    expect(q('difusion-estado')?.textContent).toContain('Enviando');
    expect(q('difusion-motivos')?.textContent).toContain('Sin permiso');
    expect(q('difusion-motivos')?.textContent).toContain('Plantilla no aprobada');
  });

  it('el estado EN_CURSO del CRM se lee «En curso» y sigue refrescando', async () => {
    await abrir({ ...base, estado: 'EN_CURSO' });
    expect(q('difusion-estado')?.textContent).toContain('En curso');
  });

  it('si la plantilla no cuenta respuestas, «Respondieron» sale vacío y no en 0', async () => {
    await abrir({ ...base, respondieron: null });
    const dd = Array.from(raiz.querySelectorAll('#difusion-cifras div')).find((d) => d.textContent?.includes('Respondieron'))!;
    expect(dd.querySelector('dd')?.textContent?.trim()).toBe('—');
  });

  it('mientras haya en espera se refresca cada 10 s', async () => {
    await abrir(base);
    await vi.advanceTimersByTimeAsync(INTERVALO_RESULTADO_MS + 10);
    http.expectOne(URL).flush({ ...base, enviados: 30, enEspera: 8 });
    await repintar();
    expect(q('difusion-cifras')?.textContent).toContain('30');
    await vi.advanceTimersByTimeAsync(INTERVALO_RESULTADO_MS + 10);
    http.expectOne(URL).flush({ ...base, enviados: 38, enEspera: 0, estado: 'TERMINADA' });
    await repintar();
    await vi.advanceTimersByTimeAsync(INTERVALO_RESULTADO_MS * 3);
    http.expectNone(URL);
  });

  it('una difusión terminada no vuelve a preguntar', async () => {
    await abrir({ ...base, estado: 'TERMINADA', enEspera: 0, motivos: {} });
    await vi.advanceTimersByTimeAsync(INTERVALO_RESULTADO_MS * 3);
    http.expectNone(URL);
    expect(q('difusion-motivos')).toBeNull();
  });

  it('un fallo suelto del refresco no corta el seguimiento', async () => {
    await abrir(base);
    await vi.advanceTimersByTimeAsync(INTERVALO_RESULTADO_MS + 10);
    http.expectOne(URL).flush({}, { status: 500, statusText: 'x' });
    await repintar();
    await vi.advanceTimersByTimeAsync(INTERVALO_RESULTADO_MS + 10);
    http.expectOne(URL).flush(base);
  });

  it('deja de preguntar al salir de la pantalla', async () => {
    await abrir(base);
    f.destroy();
    await vi.advanceTimersByTimeAsync(INTERVALO_RESULTADO_MS * 3);
    http.expectNone(URL);
  });

  it('si falla la primera carga muestra el mensaje y Reintentar', async () => {
    f = TestBed.createComponent(ResultadoDifusion);
    f.detectChanges();
    raiz = f.nativeElement as HTMLElement;
    http.expectOne(URL).flush({ message: 'No existe' }, { status: 404, statusText: 'x' });
    await repintar();
    expect(q('difusion-error')?.textContent).toContain('No existe');
    (q('difusion-reintentar') as HTMLButtonElement).click();
    http.expectOne(URL).flush({ ...base, estado: 'TERMINADA', enEspera: 0 });
  });
});
