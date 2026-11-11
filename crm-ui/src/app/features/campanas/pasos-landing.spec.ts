import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { pasosDePrueba } from '../../core/campanas/campanas-prueba';
import { PasosLanding } from './pasos-landing';

describe('PasosLanding', () => {
  function pintar(actual: number, elegido = actual) {
    const f = TestBed.createComponent(PasosLanding);
    f.componentRef.setInput('pasos', pasosDePrueba(actual).pasos);
    f.componentRef.setInput('elegido', elegido);
    const elegidos: number[] = [];
    f.componentInstance.elegir$.subscribe((n) => elegidos.push(n));
    f.detectChanges();
    return { f, el: f.nativeElement as HTMLElement, elegidos };
  }

  it('pinta los seis pasos con bolita, nombre y nota; lo hecho con ✓ y el que toca con aria-current', () => {
    const { el } = pintar(4);
    const filas = [...el.querySelectorAll('.escritorio li')];
    expect(filas.length).toBe(6);
    expect(filas.map((li) => li.querySelector('.bolita')?.textContent?.trim())).toEqual(['✓', '✓', '✓', '4', '5', '6']);
    expect(filas.map((li) => li.getAttribute('data-estado'))).toEqual(['HECHO', 'HECHO', 'HECHO', 'ACTUAL', 'BLOQUEADO', 'BLOQUEADO']);
    expect(filas[2].querySelector('.nota')?.textContent?.trim()).toBe('Landings Renaser · 4 etapas');
    expect(filas[4].querySelector('.nota')?.textContent).toContain('Después del paso 4');
    expect(filas[4].querySelector('.nota')?.textContent).toContain('🔒');
    const actual = el.querySelectorAll('.escritorio [aria-current="step"]');
    expect(actual.length).toBe(1);
    expect(actual[0].textContent).toContain('Dirección');
  });

  it('elegir un paso, también uno bloqueado, emite cuál', () => {
    const { el, elegidos } = pintar(4);
    const botones = el.querySelectorAll<HTMLButtonElement>('.escritorio button');
    botones[1].click();
    botones[5].click();
    expect(elegidos).toEqual([2, 6]);
  });

  it('el elegido se resalta aunque no sea el que toca', () => {
    const { el } = pintar(4, 2);
    const filas = el.querySelectorAll('.escritorio li');
    expect(filas[1].classList.contains('elegido')).toBe(true);
    expect(filas[3].classList.contains('elegido')).toBe(false);
  });

  it('en el celular: una línea «Paso N de 6 · <nombre>» que despliega la lista y se pliega al elegir', () => {
    const { f, el, elegidos } = pintar(4);
    const plegable = el.querySelector<HTMLDetailsElement>('details.movil')!;
    expect(plegable.querySelector('summary')?.textContent?.trim()).toBe('Paso 4 de 6 · Dirección');
    plegable.open = true;
    plegable.querySelectorAll<HTMLButtonElement>('button')[0].click();
    f.detectChanges();
    expect(elegidos).toEqual([1]);
    expect(plegable.open).toBe(false);
  });
});
