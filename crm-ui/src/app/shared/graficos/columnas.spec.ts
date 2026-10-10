import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { Columna, GraficoColumnas, geometriaColumnas } from './columnas';

const REELS: Columna[] = [
  {
    etiqueta: '01/10',
    valor: 6.4,
    titulo: 'Reel uno',
    enlace: 'https://www.instagram.com/reel/1/',
  },
  {
    etiqueta: '04/10',
    valor: 9.1,
    titulo: 'Reel dos',
    enlace: 'https://www.instagram.com/reel/2/',
  },
  { etiqueta: '07/10', valor: 7.8, titulo: 'Reel tres' },
];

/** Columnas del tiempo de visualización (specs/006, T016). */
describe('geometriaColumnas', () => {
  it('rejilla en segundos, la mejor destacada y la columna más alta la del mejor valor', () => {
    const g = geometriaColumnas(REELS)!;
    expect(g.lineas.map((l) => l.texto)).toEqual(['0s', '5s', '10s']);
    expect(g.columnas.map((c) => c.mejor)).toEqual([false, true, false]);
    expect(g.columnas[1].alto).toBeGreaterThan(g.columnas[2].alto);
    expect(g.columnas[1].y + g.columnas[1].alto).toBeCloseTo(160);
  });

  it('como mucho 8, las últimas; sin columnas, nada', () => {
    const muchas = Array.from({ length: 11 }, (_, i) => ({
      etiqueta: `${i}`,
      valor: i + 1,
      titulo: `r${i}`,
    }));
    expect(geometriaColumnas(muchas)!.columnas.map((c) => c.titulo)[0]).toBe('r3');
    expect(geometriaColumnas([])).toBeNull();
  });
});

@Component({
  imports: [GraficoColumnas],
  template: `<app-grafico-columnas
    [columnas]="columnas()"
    etiqueta="Tiempo medio de visualización"
    textoVacio="No hay reels en las últimas publicaciones"
  />`,
})
class Anfitrion {
  readonly columnas = signal<Columna[]>(REELS);
}

describe('GraficoColumnas', () => {
  it('cada columna con enlace abre su publicación en otra pestaña, y hay resumen y tabla', () => {
    const f = TestBed.createComponent(Anfitrion);
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    const enlaces = [...el.querySelectorAll('a')];
    expect(enlaces).toHaveLength(2);
    expect(enlaces[0].getAttribute('href')).toBe('https://www.instagram.com/reel/1/');
    expect(enlaces[0].getAttribute('target')).toBe('_blank');
    expect(enlaces[0].getAttribute('rel')).toBe('noopener');
    expect(el.querySelector('svg')?.getAttribute('aria-label')).toBe(
      'Tiempo medio de visualización: 3 reels; el mejor, 9.1 s (Reel dos)',
    );
    expect(el.querySelectorAll('tbody tr')).toHaveLength(3);
    expect(el.querySelector('.columna.mejor')).not.toBeNull();
  });

  it('sin reels lo dice', () => {
    const f = TestBed.createComponent(Anfitrion);
    f.componentInstance.columnas.set([]);
    f.detectChanges();
    expect((f.nativeElement as HTMLElement).querySelector('.vacio')?.textContent).toBe(
      'No hay reels en las últimas publicaciones',
    );
  });
});
