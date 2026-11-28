import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { Cambio, CoachApi, ErrorCoach } from '../../core/coach/coach-api';
import { CambioCard } from './cambio-card';

const CAMBIO: Cambio = {
  id: 'c1', tipo: 'INSTRUCCIONES_DEL_AGENTE', titulo: 'Pedir la inscripción antes', antes: 'Cuéntales del evento.', despues: 'Cuéntales del evento y ofrece inscribirlos.',
  cifra: 'Respuesta 34 % y solo 12 % se inscribe', estado: 'PROPUESTO',
};

async function asentar(f: ComponentFixture<unknown>): Promise<void> {
  await f.whenStable();
  await new Promise((r) => setTimeout(r));
  f.detectChanges();
}

describe('CambioCard (spec 043, U-04)', () => {
  const api = { aprobar: vi.fn(), descartar: vi.fn(), revertir: vi.fn() };
  beforeEach(() => {
    vi.resetAllMocks();
    TestBed.configureTestingModule({ providers: [{ provide: CoachApi, useValue: api }] });
  });

  function pintar(c: Cambio): { f: ComponentFixture<CambioCard>; el: HTMLElement; emitidos: Cambio[]; recargas: number[] } {
    const f = TestBed.createComponent(CambioCard);
    f.componentRef.setInput('cambio', c);
    const emitidos: Cambio[] = [];
    const recargas: number[] = [];
    f.componentInstance.cambiado.subscribe((x) => emitidos.push(x));
    f.componentInstance.desactualizado.subscribe(() => recargas.push(1));
    f.detectChanges();
    return { f, el: f.nativeElement as HTMLElement, emitidos, recargas };
  }
  const boton = (el: HTMLElement, t: string) => [...el.querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.trim().startsWith(t));

  it('muestra el título, la cifra y el antes y el después', () => {
    const { el } = pintar(CAMBIO);
    expect(el.textContent).toContain('Pedir la inscripción antes');
    expect(el.textContent).toContain('Respuesta 34 %');
    expect(el.querySelector('[data-antes]')!.textContent).toContain('Cuéntales del evento.');
    expect(el.querySelector('[data-despues]')!.textContent).toContain('ofrece inscribirlos');
  });

  it('dice el tipo del cambio con los nombres que manda el CRM', () => {
    expect(pintar(CAMBIO).el.textContent).toContain('Instrucciones del agente');
    expect(pintar({ ...CAMBIO, tipo: 'DOCUMENTO_DEL_CEREBRO' }).el.textContent).toContain('Documento del cerebro');
    expect(pintar({ ...CAMBIO, tipo: 'VARIANTE_GANADORA' }).el.textContent).toContain('Dejar la variante ganadora');
  });

  it('aprobar pide confirmación y no llama hasta decir «Sí»', async () => {
    const aprobado = { ...CAMBIO, estado: 'APLICADO' as const, aprobadoPor: 'ricardo', versionCreada: 5 };
    api.aprobar.mockResolvedValue(aprobado);
    const { f, el, emitidos } = pintar(CAMBIO);
    boton(el, 'Aprobar')!.click();
    f.detectChanges();
    expect(api.aprobar).not.toHaveBeenCalled();
    expect(el.textContent).toContain('¿Aprobar este cambio?');
    boton(el, 'Sí, aprobar')!.click();
    await asentar(f);
    expect(api.aprobar).toHaveBeenCalledTimes(1);
    expect(api.aprobar.mock.calls[0][0]).toBe('c1');
    expect(emitidos[0].estado).toBe('APLICADO');
  });

  it('«No» cancela la confirmación', () => {
    const { f, el } = pintar(CAMBIO);
    boton(el, 'Aprobar')!.click();
    f.detectChanges();
    boton(el, 'No')!.click();
    f.detectChanges();
    expect(api.aprobar).not.toHaveBeenCalled();
    expect(boton(el, 'Aprobar')).toBeDefined();
  });

  it('un 409 se dice «desactualizado» en llano y pide recargar el informe', async () => {
    api.aprobar.mockRejectedValue(new ErrorCoach('El informe quedó desactualizado: ya lo recargamos.', 409));
    const { f, el, recargas } = pintar(CAMBIO);
    boton(el, 'Aprobar')!.click();
    f.detectChanges();
    boton(el, 'Sí, aprobar')!.click();
    await asentar(f);
    expect(el.querySelector('[role="alert"]')!.textContent).toContain('desactualizado');
    expect(recargas.length).toBe(1);
  });

  it('un cambio aplicado muestra quién lo aprobó y la versión, y ofrece «Revertir este cambio» con confirmación', async () => {
    const aplicado: Cambio = { ...CAMBIO, estado: 'APLICADO', aprobadoPor: 'kelin', versionCreada: 5 };
    api.revertir.mockResolvedValue({ ...aplicado, estado: 'REVERTIDO' });
    const { f, el, emitidos } = pintar(aplicado);
    expect(el.textContent).toContain('Aplicado');
    expect(el.textContent).toContain('kelin');
    expect(el.textContent).toContain('versión 5');
    expect(boton(el, 'Aprobar')).toBeUndefined();
    boton(el, 'Revertir este cambio')!.click();
    f.detectChanges();
    expect(api.revertir).not.toHaveBeenCalled();
    boton(el, 'Sí, revertir')!.click();
    await asentar(f);
    expect(api.revertir).toHaveBeenCalledTimes(1);
    expect(emitidos[0].estado).toBe('REVERTIDO');
  });

  it('un cambio bloqueado solo se puede descartar', () => {
    const { el } = pintar({ ...CAMBIO, estado: 'BLOQUEADO' });
    expect(el.textContent).toContain('Bloqueado');
    expect(boton(el, 'Aprobar')).toBeUndefined();
    expect(boton(el, 'Descartar')).toBeDefined();
  });

  it('descartar no pide confirmación (no cambia nada del agente)', async () => {
    api.descartar.mockResolvedValue({ ...CAMBIO, estado: 'DESCARTADO' });
    const { f, el, emitidos } = pintar(CAMBIO);
    boton(el, 'Descartar')!.click();
    await asentar(f);
    expect(emitidos[0].estado).toBe('DESCARTADO');
  });

  it('revertido y descartado no ofrecen más acciones', () => {
    for (const estado of ['REVERTIDO', 'DESCARTADO'] as const) {
      TestBed.resetTestingModule();
      TestBed.configureTestingModule({ providers: [{ provide: CoachApi, useValue: api }] });
      const { el } = pintar({ ...CAMBIO, estado });
      expect(el.querySelectorAll('button').length).toBe(0);
    }
  });

  it('un error sin 409 no recarga', async () => {
    api.descartar.mockRejectedValue(new HttpErrorResponse({ status: 0 }));
    const { f, el, recargas } = pintar(CAMBIO);
    boton(el, 'Descartar')!.click();
    await asentar(f);
    expect(el.querySelector('[role="alert"]')!.textContent).toContain('conexión');
    expect(recargas.length).toBe(0);
  });
});
