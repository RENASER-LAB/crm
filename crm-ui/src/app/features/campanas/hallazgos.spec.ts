import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { Revision } from '../../core/campanas/campanas-api';
import { Hallazgos, SONDEO_MS } from './hallazgos';

const REVISION: Revision = {
  estado: 'CON_HALLAZGOS',
  version: 2,
  motor: 'DETERMINISTA+IA',
  error: null,
  hallazgos: [
    { id: 'h2', tipo: 'OFRECE_OTROS_DIAS', severidad: 'AVISO', origen: 'DETERMINISTA', fragmento: 'Jueves 17',
      esperado: 'La campaña es del miércoles 16', sugerencia: '', estado: 'ABIERTO', motivoDescarte: null },
    { id: 'h1', tipo: 'DIA_SEMANA_INCORRECTO', severidad: 'BLOQUEANTE', origen: 'DETERMINISTA', fragmento: 'Jueves 18',
      esperado: 'El 18/09/2026 es viernes', sugerencia: 'Viernes 18', estado: 'ABIERTO', motivoDescarte: null },
    { id: 'h0', tipo: 'ANIO_INCORRECTO', severidad: 'BLOQUEANTE', origen: 'IA', fragmento: '2025',
      esperado: '2026', sugerencia: '2026', estado: 'DESCARTADO', motivoDescarte: 'Es el año de la edición anterior' },
  ],
};

describe('Hallazgos', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
    vi.useRealTimers();
  });

  function pintar(revision: Revision = REVISION) {
    const f = TestBed.createComponent(Hallazgos);
    f.componentRef.setInput('varianteId', 'v1');
    f.componentRef.setInput('revision', revision);
    f.detectChanges();
    return { f, el: f.nativeElement as HTMLElement };
  }

  it('muestra fragmento resaltado → lo que dice el CRM → sugerencia, y primero lo que bloquea', () => {
    const { el } = pintar();
    const tarjetas = [...el.querySelectorAll('.hallazgo')];
    expect(tarjetas.length).toBe(2);
    expect(tarjetas[0].textContent).toContain('Bloquea la entrega');
    expect(tarjetas[0].querySelector('mark')?.textContent).toBe('Jueves 18');
    expect(tarjetas[0].textContent).toContain('El 18/09/2026 es viernes');
    expect(tarjetas[0].textContent).toContain('Viernes 18');
    expect(tarjetas[1].textContent).toContain('Aviso');
    expect(el.querySelector('.estado')?.textContent).toContain('Con hallazgos');
    expect(el.querySelector('.historial')?.textContent).toContain('Es el año de la edición anterior');
  });

  it('no deja descartar sin un motivo de al menos 5 caracteres, y lo manda al servidor', async () => {
    const { f, el } = pintar();
    const cambio = vi.fn();
    f.componentInstance.cambio.subscribe(cambio);

    [...el.querySelectorAll<HTMLButtonElement>('.hallazgo button')].find((b) => b.textContent?.includes('Descartar'))!.click();
    f.detectChanges();
    const enviar = () => el.querySelector<HTMLButtonElement>('.descarte button[type=submit]')!;
    expect(enviar().disabled).toBe(true);

    const textarea = el.querySelector('textarea')!;
    textarea.value = 'ok';
    textarea.dispatchEvent(new Event('input'));
    f.detectChanges();
    expect(enviar().disabled).toBe(true);

    textarea.value = 'La fecha va así a propósito';
    textarea.dispatchEvent(new Event('input'));
    f.detectChanges();
    expect(enviar().disabled).toBe(false);

    enviar().click();
    const req = http.expectOne({ method: 'POST', url: '/api/admin/hallazgos/h1/descartar' });
    expect(req.request.body).toEqual({ motivo: 'La fecha va así a propósito' });
    req.flush(null);
    await f.whenStable();
    expect(cambio).toHaveBeenCalled();
  });

  it('mientras la revisión está en curso pide el detalle cada 3 s, y deja de hacerlo al terminar', () => {
    vi.useFakeTimers();
    const { f } = pintar({ ...REVISION, estado: 'EN_CURSO', hallazgos: [] });
    const cambio = vi.fn();
    f.componentInstance.cambio.subscribe(cambio);

    vi.advanceTimersByTime(SONDEO_MS * 2);
    expect(cambio).toHaveBeenCalledTimes(2);

    f.componentRef.setInput('revision', { ...REVISION, estado: 'SIN_HALLAZGOS', hallazgos: [] });
    f.detectChanges();
    vi.advanceTimersByTime(SONDEO_MS * 3);
    expect(cambio).toHaveBeenCalledTimes(2);
  });

  it('«Relanzar revisión» llama al servidor', async () => {
    const { f, el } = pintar({ ...REVISION, estado: 'DESACTUALIZADA' });
    expect(el.textContent).toContain('El evento cambió');
    [...el.querySelectorAll('button')].find((b) => b.textContent?.includes('Relanzar'))!.click();
    http.expectOne({ method: 'POST', url: '/api/admin/variantes/v1/revisiones' }).flush(null, { status: 202, statusText: 'Accepted' });
    await f.whenStable();
  });
});
