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
  const select = () => el.querySelector<HTMLSelectElement>('.formato select')!;
  const botones = () => [...el.querySelectorAll<HTMLButtonElement>('button')];
  const boton = (texto: string) => botones().find((b) => b.textContent?.trim().startsWith(texto));
  /** La flecha de «Otros formatos»: solo se nombra con `aria-label`. */
  const flecha = () => el.querySelector<HTMLButtonElement>('button[aria-label="Otros formatos"]')!;
  return { f, el, a: f.componentInstance, select, boton, flecha };
}

/** La barra de arriba del flyer (specs/005, T005; tipo Canva desde la revisión del 12/10). */
describe('BarraFlyer', () => {
  it('pinta la campaña, el costo y los tres formatos en un desplegable, con el que se ve elegido', () => {
    const { el, select } = montar();
    expect(el.querySelector('.campana')?.textContent).toBe('Sábado 26');
    expect(el.querySelector('.meta .costo')?.textContent).toBe('Costo de IA: 0,01 USD');
    const opciones = [...select().options];
    expect(opciones.map((o) => o.value)).toEqual(['vertical', 'cuadrado', 'historia']);
    expect(opciones.map((o) => o.textContent?.trim())).toEqual([
      'Vertical · 1080 × 1350',
      'Cuadrado · 1080 × 1080',
      'Historia · 1080 × 1920',
    ]);
    expect(select().value).toBe('vertical');
    expect(el.querySelector('input[type="radio"]')).toBeNull();
  });

  it('el desplegable lleva su etiqueta «Formato»', () => {
    const { select } = montar();
    const etiqueta = select().closest('label');
    expect(etiqueta?.classList).toContain('formato');
    expect(etiqueta?.querySelector('span')?.textContent).toBe('Formato');
  });

  it('elegir otro formato en el desplegable cambia el formato del panel', () => {
    const { f, a, select } = montar();
    select().value = 'historia';
    select().dispatchEvent(new Event('change'));
    f.detectChanges();
    expect(a.formato()).toBe('historia');
    expect(select().value).toBe('historia');
  });

  it('si el panel cambia el formato desde fuera, el desplegable lo sigue', () => {
    const { f, a, select } = montar();
    a.formato.set('cuadrado');
    f.detectChanges();
    expect(select().value).toBe('cuadrado');
    expect([...select().options].map((o) => o.selected)).toEqual([false, true, false]);
  });

  it('«Descargar» es la acción principal, con su icono, y baja el formato que se ve', () => {
    const { f, a, select, boton } = montar();
    const bajar = boton('Descargar')!;
    expect(bajar.textContent?.trim()).toBe('Descargar');
    expect(bajar.classList).toContain('primary');
    expect(bajar.classList).toContain('bajar');
    expect(bajar.querySelector('svg')?.getAttribute('aria-hidden')).toBe('true');
    bajar.click();
    expect(a.pedidas).toEqual([['vertical']]);

    select().value = 'cuadrado';
    select().dispatchEvent(new Event('change'));
    f.detectChanges();
    boton('Descargar')!.click();
    expect(a.pedidas[1]).toEqual(['cuadrado']);
  });

  it('la flecha «Otros formatos» ofrece los otros dos y «Los tres formatos»; elegir uno lo baja y cierra el menú', () => {
    const { f, el, a, boton, flecha } = montar();
    const abrir = flecha();
    expect(abrir.classList).toContain('primary');
    expect(abrir.classList).toContain('mas');
    expect(abrir.querySelector('span')?.getAttribute('aria-hidden')).toBe('true');
    expect(abrir.getAttribute('aria-expanded')).toBe('false');

    abrir.click();
    f.detectChanges();
    expect(abrir.getAttribute('aria-expanded')).toBe('true');
    const menu = el.querySelector('.menu')!;
    expect(abrir.getAttribute('aria-controls')).toBe(menu.id);
    expect(menu.getAttribute('role')).toBe('group');
    expect(menu.getAttribute('aria-label')).toBe('Otros formatos');
    const opciones = [...menu.querySelectorAll('button')].map((b) =>
      b.textContent?.replace(/\s+/g, ' ').trim(),
    );
    expect(opciones).toEqual(['Cuadrado 1080 × 1080', 'Historia 1080 × 1920', 'Los tres formatos']);

    (menu.querySelectorAll('button')[1] as HTMLButtonElement).click();
    f.detectChanges();
    expect(a.pedidas).toEqual([['historia']]);
    expect(el.querySelector('.menu')).toBeNull();

    abrir.click();
    f.detectChanges();
    boton('Los tres formatos')!.click();
    expect(a.pedidas[1]).toEqual(['vertical', 'cuadrado', 'historia']);
  });

  it('el menú ofrece siempre los dos formatos que no se ven', () => {
    const { f, el, a, flecha } = montar();
    a.formato.set('historia');
    f.detectChanges();
    flecha().click();
    f.detectChanges();
    const opciones = [...el.querySelectorAll('.menu button')].map((b) =>
      b.textContent?.replace(/\s+/g, ' ').trim(),
    );
    expect(opciones).toEqual(['Vertical 1080 × 1350', 'Cuadrado 1080 × 1080', 'Los tres formatos']);
  });

  it('Escape cierra el menú y devuelve el foco a la flecha; un clic fuera también lo cierra', () => {
    const { f, el, flecha } = montar();
    const abrir = flecha();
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
    const { f, el, a, boton, flecha } = montar();
    expect(boton('Descargar')!.hasAttribute('aria-describedby')).toBe(false);
    a.bloqueo.set('Con hallazgos abiertos no se descarga.');
    f.detectChanges();

    const bajar = boton('Descargar')!;
    expect(bajar.disabled).toBe(true);
    expect(flecha().disabled).toBe(true);
    const motivo = el.querySelector('.motivo')!;
    expect(motivo.textContent).toBe('Con hallazgos abiertos no se descarga.');
    expect(bajar.getAttribute('aria-describedby')).toBe(motivo.id);
    // El motivo se lee antes que el desplegable del formato.
    expect(
      motivo.compareDocumentPosition(el.querySelector('.formato')!) &
        Node.DOCUMENT_POSITION_FOLLOWING,
    ).toBeTruthy();

    bajar.click();
    expect(a.pedidas).toEqual([]);
  });

  it('mientras descarga, el botón lo dice y no deja pedir otra', () => {
    const { f, a, boton, flecha } = montar();
    a.ocupada.set(true);
    f.detectChanges();
    expect(boton('Descargando…')?.disabled).toBe(true);
    expect(flecha().disabled).toBe(true);
  });

  it('archivada: lo avisa bajo el nombre, pero se sigue pudiendo descargar', () => {
    const { f, el, a, boton } = montar();
    a.archivada.set(true);
    f.detectChanges();
    expect(el.querySelector('.meta .archivada')?.textContent).toContain('no se cambia');
    boton('Descargar')!.click();
    expect(a.pedidas).toEqual([['vertical']]);
  });

  it('dos barras en la misma página no comparten ids', () => {
    const ids = () => {
      const { f, a, el, flecha } = montar();
      a.bloqueo.set('No se descarga.');
      f.detectChanges();
      return [flecha().getAttribute('aria-controls'), el.querySelector('.motivo')!.id];
    };
    const una = ids();
    const otra = ids();
    expect(una[0]).not.toBe(otra[0]);
    expect(una[1]).not.toBe(otra[1]);
  });
});
