import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { CLAVE_PESTANA, RedesPage } from './redes-page';

/** El armazón de `/redes` (specs/006, T004): el encabezado y las cinco pestañas. */
describe('RedesPage', () => {
  beforeEach(() => localStorage.removeItem(CLAVE_PESTANA));
  afterEach(() => localStorage.removeItem(CLAVE_PESTANA));

  function montar() {
    const f = TestBed.createComponent(RedesPage);
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    const pestanas = () => [...el.querySelectorAll<HTMLElement>('[role="tab"]')];
    return { f, el, pestanas };
  }

  it('tiene su título y las cinco pestañas, en orden, con Resumen abierta la primera vez', () => {
    const { el, pestanas } = montar();
    expect(el.querySelector('h1')?.textContent).toBe('Redes sociales');
    expect(el.querySelector('[role="tablist"]')?.getAttribute('aria-label')).toBe(
      'Secciones de Redes sociales',
    );
    expect(pestanas().map((p) => p.textContent?.trim())).toEqual([
      'Resumen',
      'Contenido',
      'Pipeline',
      'Calendario',
      'Generador',
    ]);
    expect(pestanas()[0].getAttribute('aria-selected')).toBe('true');
    expect(el.querySelector('[role="tabpanel"]:not([inert]) .vacio')?.textContent).toContain(
      'resumen',
    );
  });

  it('al cambiar de pestaña cambia el contenido y la recuerda en este navegador (FR-002)', () => {
    const { f, el, pestanas } = montar();
    pestanas()[2].click();
    f.detectChanges();
    TestBed.tick();

    expect(pestanas()[2].getAttribute('aria-selected')).toBe('true');
    expect(el.querySelectorAll('.vacio')).toHaveLength(1);
    expect(el.querySelector('.vacio')?.textContent).toContain('pipeline');
    expect(localStorage.getItem(CLAVE_PESTANA)).toBe('pipeline');

    const otra = montar();
    expect(otra.pestanas()[2].getAttribute('aria-selected')).toBe('true');
  });

  it('una pestaña guardada que ya no existe abre Resumen', () => {
    localStorage.setItem(CLAVE_PESTANA, 'agenda');
    const { pestanas } = montar();
    expect(pestanas()[0].getAttribute('aria-selected')).toBe('true');
  });
});
