import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { Indicador, TonoIndicador, VariacionIndicador } from './indicador';

@Component({
  imports: [Indicador],
  template: `
    <app-indicador
      etiqueta="Alcance"
      icono="kpis"
      [valor]="valor()"
      [detalle]="detalle()"
      [variacion]="variacion()"
      [tono]="tono()"
      [cargando]="cargando()"
      [noDisponible]="noDisponible()"
      [mejorSiBaja]="mejorSiBaja()"
    />
  `,
})
class Anfitrion {
  readonly valor = signal('12,480');
  readonly detalle = signal<string | null>('Cuentas alcanzadas');
  readonly variacion = signal<VariacionIndicador | null>({ direccion: 'sube', texto: '12%' });
  readonly tono = signal<TonoIndicador>(2);
  readonly cargando = signal(false);
  readonly noDisponible = signal(false);
  readonly mejorSiBaja = signal(false);
}

function montar() {
  const f = TestBed.createComponent(Anfitrion);
  f.detectChanges();
  const el = f.nativeElement as HTMLElement;
  const texto = () => (el.textContent ?? '').replace(/\s+/g, ' ').trim();
  return { f, el, texto };
}

/** La tarjeta de indicador (specs/006, T006). */
describe('Indicador', () => {
  it('muestra la etiqueta, el valor, la variación con su flecha y el detalle', () => {
    const { el, texto } = montar();
    expect(el.querySelector('.nombre')?.textContent).toBe('Alcance');
    expect(el.querySelector('.valor')?.textContent?.trim()).toBe('12,480');
    expect(el.querySelector('.icono')?.getAttribute('data-tono')).toBe('2');
    expect(el.querySelector('.icono')?.getAttribute('aria-hidden')).toBe('true');
    const variacion = el.querySelector('.variacion')!;
    expect(variacion.getAttribute('data-direccion')).toBe('sube');
    expect(variacion.querySelector('.flecha')).not.toBeNull();
    expect(texto()).toContain('Sube 12%');
    expect(texto()).toContain('Cuentas alcanzadas');
  });

  it('baja lleva «Baja» para el lector de pantalla; igual va sin flecha', () => {
    const { f, el, texto } = montar();
    f.componentInstance.variacion.set({ direccion: 'baja', texto: '25%' });
    f.detectChanges();
    expect(texto()).toContain('Baja 25%');

    f.componentInstance.variacion.set({ direccion: 'igual', texto: '= periodo ant.' });
    f.detectChanges();
    expect(el.querySelector('.flecha')).toBeNull();
    expect(el.querySelector('.sr-only')).toBeNull();
    expect(texto()).toContain('= periodo ant.');
  });

  it('sin variación ni detalle, solo el valor', () => {
    const { f, el } = montar();
    f.componentInstance.variacion.set(null);
    f.componentInstance.detalle.set(null);
    f.detectChanges();
    expect(el.querySelector('.variacion')).toBeNull();
    expect(el.querySelector('.detalle')).toBeNull();
  });

  it('no disponible: no inventa la cifra ni la variación, y el detalle dice por qué', () => {
    const { f, el, texto } = montar();
    f.componentInstance.noDisponible.set(true);
    f.componentInstance.detalle.set('Meta no respondió para esta bandeja');
    f.detectChanges();
    expect(el.querySelector('.valor')?.textContent?.trim()).toBe('No disponible');
    expect(el.querySelector('.variacion')).toBeNull();
    expect(texto()).not.toContain('12,480');
    expect(texto()).toContain('Meta no respondió para esta bandeja');
  });

  it('una cifra que es mejor que baje (specs/008): se marca para cruzar los colores, y la flecha sigue', () => {
    const { f, el, texto } = montar();
    expect(el.querySelector('.variacion')?.hasAttribute('data-mejor-si-baja')).toBe(false);
    f.componentInstance.mejorSiBaja.set(true);
    f.detectChanges();
    const variacion = el.querySelector('.variacion')!;
    expect(variacion.hasAttribute('data-mejor-si-baja')).toBe(true);
    expect(variacion.getAttribute('data-direccion')).toBe('sube');
    expect(variacion.querySelector('.flecha')).not.toBeNull();
    expect(texto()).toContain('Sube 12%');
  });

  it('cargando: esqueleto en lugar del valor y aria-busy', () => {
    const { f, el } = montar();
    f.componentInstance.cargando.set(true);
    f.detectChanges();
    expect(el.querySelector('.esqueleto')).not.toBeNull();
    expect(el.querySelector('.valor')).toBeNull();
    expect(el.querySelector('.indicador')?.getAttribute('aria-busy')).toBe('true');
  });
});
