import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { FilaBarra, GraficoBarras, barrasProporcionales, pasosDeEmbudo } from './barras-embudo';

/** Barras y embudo (specs/006, T015). */
describe('barrasProporcionales', () => {
  it('cada barra es su parte de la suma; un nulo es «n/d», no 0', () => {
    const b = barrasProporcionales([
      { etiqueta: 'Reels', valor: 600 },
      { etiqueta: 'Posts', valor: 400 },
      { etiqueta: 'Historias', valor: null },
    ]);
    expect(b.map((x) => [x.ancho, x.cifra, x.tono])).toEqual([
      [60, '600', 1],
      [40, '400', 2],
      [0, 'n/d', 3],
    ]);
  });
});

describe('pasosDeEmbudo', () => {
  const EMBUDO: FilaBarra[] = [
    { etiqueta: 'Alcance', valor: 12000 },
    { etiqueta: 'Visitas al perfil', valor: 600 },
    { etiqueta: 'Clics al enlace', valor: 90 },
    { etiqueta: 'Conversaciones DM', valor: null },
    { etiqueta: 'Agendas', valor: null, pendiente: true },
  ];

  it('escala logarítmica, «base» y el paso entre filas; sin dato «n/d» y «—»; pendientes rayadas', () => {
    const p = pasosDeEmbudo(EMBUDO);
    expect(p[0]).toMatchObject({ ancho: 100, paso: 'base', cifra: '12,000' });
    expect(p[1].paso).toBe('→ 5%');
    expect(p[1].ancho).toBeCloseTo((Math.log10(601) / Math.log10(12001)) * 100);
    expect(p[2].paso).toBe('→ 15%');
    expect(p[3]).toMatchObject({ cifra: 'n/d', paso: '—', ancho: 0 });
    expect(p[4]).toMatchObject({ pendiente: true, cifra: 'pendiente', ancho: 100 });
  });

  it('una barra con valor nunca baja de 3 para que se vea', () => {
    expect(
      pasosDeEmbudo([
        { etiqueta: 'a', valor: 1_000_000_000_000 },
        { etiqueta: 'b', valor: 1 },
      ])[1].ancho,
    ).toBe(3);
  });
});

@Component({
  imports: [GraficoBarras],
  template: `<app-grafico-barras [filas]="filas()" etiqueta="Embudo" [modo]="modo()" />`,
})
class Anfitrion {
  readonly filas = signal<FilaBarra[]>([
    { etiqueta: 'Alcance', valor: 12000 },
    { etiqueta: 'Visitas al perfil', valor: 600 },
    { etiqueta: 'Ventas', valor: null, pendiente: true },
  ]);
  readonly modo = signal<'barras' | 'embudo'>('embudo');
}

describe('GraficoBarras', () => {
  it('en modo embudo: lista con nombre, paso y cifra en texto, barras decorativas y la nota de la escala', () => {
    const f = TestBed.createComponent(Anfitrion);
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    const filas = [...el.querySelectorAll('li')].map((li) =>
      li.textContent?.replace(/\s+/g, ' ').trim(),
    );
    expect(filas).toEqual([
      'Alcance base 12,000',
      'Visitas al perfil → 5% 600',
      'Ventas pendiente pendiente',
    ]);
    expect(el.querySelector('.pista')?.getAttribute('aria-hidden')).toBe('true');
    expect(el.querySelector('li.pendiente')).not.toBeNull();
    expect(el.querySelector('.nota')?.textContent).toContain('logarítmica');
  });

  it('en modo barras no hay paso ni nota; y sin ningún valor dice que no hay datos', () => {
    const f = TestBed.createComponent(Anfitrion);
    f.componentInstance.modo.set('barras');
    f.componentInstance.filas.set([{ etiqueta: 'Reels', valor: 5 }]);
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    expect(el.querySelector('small')).toBeNull();
    expect(el.querySelector('.nota')).toBeNull();

    f.componentInstance.filas.set([{ etiqueta: 'Reels', valor: null }]);
    f.detectChanges();
    expect(el.querySelector('.vacio')?.textContent).toBe('Sin datos en el periodo');
  });
});
