import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { diaMes, pasoBonito, rejilla } from './escala';
import { GraficoLinea, PuntoLinea, geometriaLinea } from './linea';

const SERIE: PuntoLinea[] = [
  { fecha: '2026-10-08', valor: 120 },
  { fecha: '2026-10-09', valor: 340 },
  { fecha: '2026-10-10', valor: 200 },
];

describe('escala de los gráficos', () => {
  it('el paso «bonito» es 1, 2, 5 o 10 por una potencia de diez', () => {
    expect(pasoBonito(113)).toBe(200);
    expect(pasoBonito(340 / 3)).toBe(200);
    expect(pasoBonito(4)).toBe(5);
    expect(pasoBonito(0)).toBe(1);
    expect(rejilla(340, 3)).toEqual({ paso: 200, tope: 400 });
    expect(diaMes('2026-10-08')).toBe('08/10');
    expect(diaMes('2026-10-08T12:00:00Z')).toBe('08/10');
  });
});

/** La serie diaria (specs/006, T013). */
describe('geometriaLinea', () => {
  it('rejilla de 0 a 400 de 200 en 200, marcas de inicio, mitad y fin, y el último punto', () => {
    const g = geometriaLinea(SERIE)!;
    expect(g.lineas.map((l) => l.texto)).toEqual(['0', '200', '400']);
    expect(g.marcas.map((m) => m.texto)).toEqual(['08/10', '09/10', '10/10']);
    expect(g.camino.startsWith('M60.0,')).toBe(true);
    expect(g.marcas.map((m) => m.ancla)).toEqual(['start', 'middle', 'end']);
    expect(g.camino.split('L')).toHaveLength(3);
    expect(g.area.endsWith('Z')).toBe(true);
    expect(g.ultimo.x).toBeCloseTo(626);
  });

  it('un solo punto va al centro; sin puntos no hay geometría', () => {
    expect(geometriaLinea([{ fecha: '2026-10-10', valor: 5 }])!.ultimo.x).toBeCloseTo(343);
    expect(geometriaLinea([])).toBeNull();
  });
});

@Component({
  imports: [GraficoLinea],
  template: `<app-grafico-linea
    [puntos]="puntos()"
    etiqueta="Alcance diario"
    nombreValor="Alcance"
  />`,
})
class Anfitrion {
  readonly puntos = signal<PuntoLinea[]>(SERIE);
}

describe('GraficoLinea', () => {
  it('es una imagen con resumen, y una tabla con los datos para lectores de pantalla', () => {
    const f = TestBed.createComponent(Anfitrion);
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    const svg = el.querySelector('svg')!;
    expect(svg.getAttribute('role')).toBe('img');
    expect(svg.getAttribute('aria-label')).toBe(
      'Alcance diario: 3 días, pico de 340, último día 200',
    );
    expect(el.querySelectorAll('tbody tr')).toHaveLength(3);
    expect(el.querySelector('caption')?.textContent?.trim()).toBe('Alcance diario');
    expect(el.querySelector('.trazo')?.getAttribute('d')).toContain('M60.0');
  });

  it('sin datos lo dice en vez de dibujar un gráfico vacío', () => {
    const f = TestBed.createComponent(Anfitrion);
    f.componentInstance.puntos.set([]);
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    expect(el.querySelector('svg')).toBeNull();
    expect(el.querySelector('.vacio')?.textContent).toBe('Sin datos en el periodo');
  });
});
