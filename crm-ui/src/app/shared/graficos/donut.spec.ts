import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { GraficoDonut, ParteDonut, segmentosDonut } from './donut';

const PARTES: ParteDonut[] = [
  { etiqueta: 'Me gusta', valor: 700 },
  { etiqueta: 'Comentarios', valor: 200 },
  { etiqueta: 'Guardados', valor: 100 },
  { etiqueta: 'Reposts', valor: null },
  { etiqueta: 'Respuestas', valor: 0 },
];

/** El donut (specs/006, T014). */
describe('segmentosDonut', () => {
  it('un arco por parte con valor, con su porcentaje y su tono, uno detrás de otro', () => {
    const { total, segmentos } = segmentosDonut(PARTES);
    expect(total).toBe(1000);
    expect(segmentos.map((s) => [s.etiqueta, s.parte, s.tono])).toEqual([
      ['Me gusta', '70%', 1],
      ['Comentarios', '20%', 2],
      ['Guardados', '10%', 3],
    ]);
    const circunferencia = 2 * Math.PI * 50;
    expect(segmentos[0].desplazamiento).toBe(-0);
    expect(segmentos[1].desplazamiento).toBeCloseTo(-circunferencia * 0.7);
  });

  it('sin valores no hay arcos', () => {
    expect(segmentosDonut([{ etiqueta: 'x', valor: null }])).toEqual({ total: 0, segmentos: [] });
  });
});

@Component({
  imports: [GraficoDonut],
  template: `<app-grafico-donut
    [partes]="partes()"
    etiqueta="Reparto de las interacciones"
    unidad="interacciones"
  />`,
})
class Anfitrion {
  readonly partes = signal<ParteDonut[]>(PARTES);
}

describe('GraficoDonut', () => {
  it('total al centro, leyenda con cantidad y porcentaje, y un resumen para el lector de pantalla', () => {
    const f = TestBed.createComponent(Anfitrion);
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    expect(el.querySelector('.total')?.textContent).toBe('1,000');
    expect(
      [...el.querySelectorAll('.leyenda li')].map((li) =>
        li.textContent?.replace(/\s+/g, ' ').trim(),
      ),
    ).toEqual(['Me gusta 700 · 70%', 'Comentarios 200 · 20%', 'Guardados 100 · 10%']);
    expect(el.querySelector('svg')?.getAttribute('aria-label')).toContain(
      'Reparto de las interacciones: 1,000 interacciones',
    );
    expect(el.querySelectorAll('circle.arco')).toHaveLength(3);
  });

  it('sin interacciones lo dice', () => {
    const f = TestBed.createComponent(Anfitrion);
    f.componentInstance.partes.set([]);
    f.detectChanges();
    expect((f.nativeElement as HTMLElement).querySelector('.vacio')?.textContent).toBe(
      'Sin datos en el periodo',
    );
  });
});
