import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { VarianteDetalle } from '../../core/campanas/campanas-api';
import { medicionDePrueba, varianteDePrueba } from '../../core/campanas/campanas-prueba';
import { PaginaFinal, RECORDATORIO_CORS } from './pagina-final';

describe('PaginaFinal', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    // La descarga crea un enlace temporal; jsdom no implementa createObjectURL.
    URL.createObjectURL = vi.fn(() => 'blob:x');
    URL.revokeObjectURL = vi.fn();
  });

  afterEach(() => http.verify());

  function pintar(v: VarianteDetalle, diaCampana: string | null = 'd16') {
    const f = TestBed.createComponent(PaginaFinal);
    f.componentRef.setInput('variante', v);
    f.componentRef.setInput('diaCampana', diaCampana);
    f.detectChanges();
    return { f, el: f.nativeElement as HTMLElement };
  }

  const boton = (el: HTMLElement, texto: string) =>
    [...el.querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.includes(texto));

  it('sin versión aprobada no ofrece nada todavía: dice que aparece al aprobar', () => {
    const { el } = pintar(varianteDePrueba());
    expect(el.textContent).toContain('Aparece aquí cuando apruebes una versión en el Paso 3.');
    expect(boton(el, 'Copiar la página final')).toBeUndefined();
    expect(boton(el, 'Descargar')).toBeUndefined();
  });

  it('aprobada: ofrece copiar y descargar, el registro vinculado y el recordatorio del sitio', () => {
    const { el } = pintar(varianteDePrueba({ versionVigente: 3, versionAprobada: 2 }));
    expect(boton(el, 'Copiar la página final (v2)')).toBeDefined();
    expect(boton(el, 'Descargar')).toBeDefined();
    expect(el.textContent).toContain('Pégala en el bloque de código de Systeme.io');
    expect(el.textContent).toContain('La página final sigue siendo la v2 hasta que apruebes la v3');
    expect(el.querySelector<HTMLInputElement>('input[readonly]')?.value).toBe('POST https://crm.renaser.pe/api/intake');
    // Registro vinculado: cada opción del formulario dice a qué día del evento registra.
    const destinos = [...el.querySelectorAll('.destinos li')].map((li) => li.textContent?.replace(/\s+/g, ' ').trim());
    expect(destinos.length).toBe(2);
    expect(destinos[0]).toMatch(/^«Miércoles 16»→mié, 16 set/);
    expect(el.textContent).toContain(RECORDATORIO_CORS);
  });

  it('la medición va siempre: sin guardarla, dice que se puede guardar después sin volver a copiar', () => {
    const sin = pintar(varianteDePrueba({ versionAprobada: 1, medicion: medicionDePrueba({ configurada: false }) })).el;
    expect(sin.textContent).toContain('La página final ya lleva el código de medición');
    expect(sin.textContent).toContain('sin volver a copiar la página');
    const con = pintar(varianteDePrueba({ versionAprobada: 1, medicion: medicionDePrueba() })).el;
    expect(con.textContent).toContain('La página final lleva el código de medición.');
  });

  it('copia la página final para pegarla directo en Systeme.io', async () => {
    const writeText = vi.fn().mockResolvedValue(undefined);
    Object.defineProperty(navigator, 'clipboard', { value: { writeText }, configurable: true });
    const { f, el } = pintar(varianteDePrueba({ versionVigente: 2, versionAprobada: 2 }));

    boton(el, 'Copiar la página final')!.click();
    http.expectOne('/api/admin/variantes/v1/html-final?formato=fragmento').flush(new Blob(['<html><body>final</body></html>']), {
      headers: { 'Content-Disposition': 'attachment; filename="riqueza-hero-negro-v2.html"' },
    });
    await vi.waitFor(() => expect(writeText).toHaveBeenCalledWith('<html><body>final</body></html>'));
    await f.whenStable();
    f.detectChanges();
    expect(el.textContent).toContain('Página final (v2) copiada');
    // Copiar no descarga nada.
    expect(URL.createObjectURL).not.toHaveBeenCalled();
  });

  it('descarga la página final con el nombre que pone el servidor', async () => {
    const { f, el } = pintar(varianteDePrueba({ versionAprobada: 1 }));
    boton(el, 'Descargar')!.click();
    http.expectOne('/api/admin/variantes/v1/html-final?formato=fragmento').flush(new Blob(['<html></html>']), {
      headers: { 'Content-Disposition': 'attachment; filename="riqueza-hero-negro-v1.html"' },
    });
    await vi.waitFor(() => expect(URL.createObjectURL).toHaveBeenCalled());
    await f.whenStable();
    f.detectChanges();
    expect(el.textContent).toContain('Descargado: riqueza-hero-negro-v1.html.');
  });
});
