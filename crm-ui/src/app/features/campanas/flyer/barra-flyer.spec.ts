import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { BarraFlyer } from './barra-flyer';
import type { FormatoFlyer } from './plantilla';

@Component({
  imports: [BarraFlyer],
  template: `
    <app-barra-flyer
      campana="Sábado 26"
      [(formato)]="formato"
      [bloqueo]="bloqueo()"
      costo="Costo de IA: 0,01 USD"
      [ocupada]="ocupada()"
      [archivada]="archivada()"
      (descargar)="pedidas.push($event)"
    />
    <button type="button" id="fuera">Fuera</button>
  `,
})
class Anfitrion {
  readonly formato = signal<FormatoFlyer>('vertical');
  readonly bloqueo = signal<string | null>(null);
  readonly ocupada = signal(false);
  readonly archivada = signal(false);
  readonly pedidas: FormatoFlyer[][] = [];
}

function montar() {
  const f = TestBed.createComponent(Anfitrion);
  f.detectChanges();
  const el = f.nativeElement as HTMLElement;
  const radios = () => [...el.querySelectorAll<HTMLInputElement>('input[type="radio"]')];
  const botones = () => [...el.querySelectorAll<HTMLButtonElement>('button')];
  const boton = (texto: string) => botones().find((b) => b.textContent?.trim().startsWith(texto));
  return { f, el, a: f.componentInstance, radios, boton };
}

/** La barra de arriba del flyer (specs/005, T005). */
describe('BarraFlyer', () => {
  it('pinta la campaña, el costo y los tres formatos, con el que se ve elegido', () => {
    const { el, radios } = montar();
    expect(el.querySelector('.campana')?.textContent).toBe('Sábado 26');
    expect(el.querySelector('.costo')?.textContent).toBe('Costo de IA: 0,01 USD');
    expect(radios().map((r) => r.value)).toEqual(['vertical', 'cuadrado', 'historia']);
    expect(radios().map((r) => r.checked)).toEqual([true, false, false]);
    expect(el.querySelector('legend')?.textContent).toBe('Formato');
  });

  it('cambiar de radio cambia el formato del panel, y el botón dice cuál baja', () => {
    const { f, a, radios, boton } = montar();
    radios()[2].click();
    f.detectChanges();
    expect(a.formato()).toBe('historia');
    expect(boton('Descargar')?.textContent?.trim()).toBe('Descargar Historia');

    a.formato.set('cuadrado');
    f.detectChanges();
    expect(radios().map((r) => r.checked)).toEqual([false, true, false]);
  });

  it('teclado: los radios comparten nombre (las flechas son del navegador) y cada uno tiene su etiqueta', () => {
    const { radios } = montar();
    const nombres = new Set(radios().map((r) => r.name));
    expect(nombres.size).toBe(1);
    expect([...nombres][0]).toMatch(/^formato-flyer-\d+$/);
    for (const r of radios()) {
      expect(r.closest('label')?.textContent).toMatch(/Vertical|Cuadrado|Historia/);
    }
  });

  it('«Descargar» baja el formato que se ve', () => {
    const { a, boton } = montar();
    boton('Descargar Vertical')!.click();
    expect(a.pedidas).toEqual([['vertical']]);
  });

  it('«Otros formatos» ofrece los otros dos y «Los tres»; elegir uno lo baja y cierra el menú', () => {
    const { f, el, a, boton } = montar();
    const abrir = boton('Otros formatos')!;
    expect(abrir.getAttribute('aria-expanded')).toBe('false');

    abrir.click();
    f.detectChanges();
    expect(abrir.getAttribute('aria-expanded')).toBe('true');
    const menu = el.querySelector('.menu')!;
    expect(abrir.getAttribute('aria-controls')).toBe(menu.id);
    const opciones = [...menu.querySelectorAll('button')].map((b) =>
      b.textContent?.replace(/\s+/g, ' ').trim(),
    );
    expect(opciones).toEqual(['Cuadrado 1080 × 1080', 'Historia 1080 × 1920', 'Los tres']);

    (menu.querySelectorAll('button')[1] as HTMLButtonElement).click();
    f.detectChanges();
    expect(a.pedidas).toEqual([['historia']]);
    expect(el.querySelector('.menu')).toBeNull();

    abrir.click();
    f.detectChanges();
    boton('Los tres')!.click();
    expect(a.pedidas[1]).toEqual(['vertical', 'cuadrado', 'historia']);
  });

  it('Escape cierra el menú y devuelve el foco al botón; un clic fuera también lo cierra', () => {
    const { f, el, boton } = montar();
    const abrir = boton('Otros formatos')!;
    abrir.click();
    f.detectChanges();
    el.querySelector('.menu')!.dispatchEvent(
      new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }),
    );
    f.detectChanges();
    expect(el.querySelector('.menu')).toBeNull();
    expect(document.activeElement).toBe(abrir);

    abrir.click();
    f.detectChanges();
    (el.querySelector('#fuera') as HTMLButtonElement).click();
    f.detectChanges();
    expect(el.querySelector('.menu')).toBeNull();
  });

  it('con un motivo, la descarga se desactiva y el motivo se lee a la vista, enlazado al botón (FR-105)', () => {
    const { f, el, a, boton } = montar();
    a.bloqueo.set('Con hallazgos abiertos no se descarga.');
    f.detectChanges();

    const bajar = boton('Descargar')!;
    expect(bajar.disabled).toBe(true);
    expect(boton('Otros formatos')!.disabled).toBe(true);
    const motivo = el.querySelector('.motivo')!;
    expect(motivo.textContent).toBe('Con hallazgos abiertos no se descarga.');
    expect(bajar.getAttribute('aria-describedby')).toBe(motivo.id);

    bajar.click();
    expect(a.pedidas).toEqual([]);
  });

  it('mientras descarga, el botón lo dice y no deja pedir otra', () => {
    const { f, a, boton } = montar();
    a.ocupada.set(true);
    f.detectChanges();
    expect(boton('Descargando…')?.disabled).toBe(true);
  });

  it('archivada: lo avisa, pero se sigue pudiendo descargar', () => {
    const { f, el, a, boton } = montar();
    a.archivada.set(true);
    f.detectChanges();
    expect(el.querySelector('.archivada')?.textContent).toContain('no se cambia');
    boton('Descargar')!.click();
    expect(a.pedidas).toEqual([['vertical']]);
  });

  it('dos barras en la misma página no comparten nombre de grupo ni ids', () => {
    const una = montar().radios()[0].name;
    const otra = montar().radios()[0].name;
    expect(una).not.toBe(otra);
  });
});
