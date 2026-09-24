import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ResumenIaPanel } from './resumen-ia';

describe('ResumenIaPanel · «✨ Resumir» en una conversación', () => {
  let http: HttpTestingController;
  let f: ComponentFixture<ResumenIaPanel>;

  const el = () => f.nativeElement as HTMLElement;
  const texto = () => el().textContent ?? '';
  const boton = (etiqueta: string) =>
    [...el().querySelectorAll('button')].find((b) => b.textContent?.trim() === etiqueta);
  const listo = async () => {
    await new Promise((r) => setTimeout(r, 0));
    await f.whenStable();
    f.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    f = TestBed.createComponent(ResumenIaPanel);
    f.componentRef.setInput('conversacionId', 'c1');
    f.detectChanges();
  });

  afterEach(() => {
    http.verify();
    vi.unstubAllGlobals();
  });

  it('no pide nada hasta que se pulsa; luego enseña resumen, intención, paso y borrador resaltado', async () => {
    http.expectNone('/api/conversaciones/c1/resumen-ia');
    boton('✨ Resumir')!.click();
    f.detectChanges();
    expect(texto()).toContain('Resumiendo');

    const req = http.expectOne('/api/conversaciones/c1/resumen-ia');
    expect(req.request.method).toBe('POST');
    req.flush({
      resumen: 'Pregunta por el precio. No está inscrita.',
      intencion: 'DUDA',
      siguientePaso: 'Envíale el precio y el enlace.',
      borradorRespuesta: '¡Hola Rosa! Cuesta [COMPLETAR precio].',
    });
    await listo();

    expect(texto()).toContain('Pregunta por el precio. No está inscrita.');
    expect(el().querySelector('.chip')!.textContent).toContain('Tiene una duda');
    expect(texto()).toContain('Envíale el precio y el enlace.');
    expect(el().querySelector('mark')!.textContent).toBe('[COMPLETAR precio]');
    expect(texto()).toContain('No se envió nada');
  });

  it('«Copiar» deja el borrador en el portapapeles', async () => {
    const writeText = vi.fn(() => Promise.resolve());
    vi.stubGlobal('navigator', { ...navigator, clipboard: { writeText } });

    boton('✨ Resumir')!.click();
    http.expectOne('/api/conversaciones/c1/resumen-ia').flush({
      resumen: 'x.', intencion: 'OTRO', siguientePaso: 'y.', borradorRespuesta: 'Hola 😊',
    });
    await listo();

    boton('Copiar')!.click();
    await listo();
    expect(writeText).toHaveBeenCalledWith('Hola 😊');
    expect(boton('✓ Copiado')).toBeTruthy();
  });

  it('si la IA no está disponible enseña el mensaje del servidor y deja reintentar', async () => {
    boton('✨ Resumir')!.click();
    http.expectOne('/api/conversaciones/c1/resumen-ia').flush(
      { detail: 'La IA no está disponible en este momento.' },
      { status: 503, statusText: 'Service Unavailable' },
    );
    await listo();

    expect(el().querySelector('[role=alert]')!.textContent).toContain('La IA no está disponible');
    expect(boton('✨ Resumir')).toBeTruthy();
  });

  it('al cambiar de conversación se borra el resumen anterior', async () => {
    boton('✨ Resumir')!.click();
    http.expectOne('/api/conversaciones/c1/resumen-ia').flush({
      resumen: 'De Rosa.', intencion: 'DUDA', siguientePaso: 'x.', borradorRespuesta: null,
    });
    await listo();
    expect(texto()).toContain('De Rosa.');

    f.componentRef.setInput('conversacionId', 'c2');
    await listo();
    expect(texto()).not.toContain('De Rosa.');
    expect(boton('✨ Resumir')).toBeTruthy();
  });
});
