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

/** Huecos por fecha y eje que no empieza en cero (specs/007, T040). */
describe('geometriaLinea con fechas y eje ajustado', () => {
  // Seguidores de TikTok: lejos del cero, con el 11 sin foto.
  const FOTOS: PuntoLinea[] = [
    { fecha: '2026-10-08', valor: 67480 },
    { fecha: '2026-10-09', valor: 67500 },
    { fecha: '2026-10-10', valor: 67510 },
    { fecha: '2026-10-12', valor: 67540 },
  ];

  it('sin opciones, la serie de Instagram se ve igual que antes', () => {
    const g = geometriaLinea(SERIE)!;
    expect(g.camino).toBe(geometriaLinea(SERIE, { porFecha: false, ejeAjustado: false })!.camino);
    expect(g.camino.match(/M/g)).toHaveLength(1);
    expect(g.area.match(/Z/g)).toHaveLength(1);
    expect(g.base).toBe(0);
    expect(g.huecos).toBe(0);
    expect(g.sueltos).toEqual([]);
  });

  it('un día sin punto deja un hueco: la línea se corta y el punto que queda solo se dibuja', () => {
    const g = geometriaLinea(FOTOS, { porFecha: true })!;
    // Dos tramos: 08–10 y el 12 solo.
    expect(g.camino.match(/M/g)).toHaveLength(2);
    expect(g.huecos).toBe(1);
    expect(g.sueltos).toHaveLength(1);
    expect(g.sueltos[0].x).toBeCloseTo(626);
    // El 10 está a 2/4 del ancho, no a 2/3 como si los puntos fueran seguidos.
    const x10 = Number(g.camino.split(' ')[2].slice(1).split(',')[0]);
    expect(x10).toBeCloseTo(60 + 566 * 0.5, 0);
    // Solo el tramo de tres días tiene área.
    expect(g.area.match(/Z/g)).toHaveLength(1);
    expect(g.marcas.map((m) => m.texto)).toEqual(['08/10', '10/10', '12/10']);
  });

  it('ordena por fecha aunque lleguen desordenados', () => {
    const g = geometriaLinea([...FOTOS].reverse(), { porFecha: true })!;
    expect(g.ultimo.x).toBeCloseTo(626);
    expect(g.marcas[0].texto).toBe('08/10');
  });

  it('con valores lejos del cero, el eje empieza cerca de ellos; cerca del cero, sigue en 0', () => {
    const g = geometriaLinea(FOTOS, { ejeAjustado: true })!;
    expect(g.base).toBe(67480);
    expect(g.lineas.map((l) => l.texto)).toEqual(['67,480', '67,500', '67,520', '67,540']);
    // El más bajo toca el suelo del eje y el más alto el techo: la subida se ve.
    expect(g.ultimo.y).toBeCloseTo(16);
    expect(geometriaLinea(SERIE, { ejeAjustado: true })!.base).toBe(0);
  });

  it('todos iguales: una línea en medio, no pegada al borde', () => {
    const g = geometriaLinea(
      [
        { fecha: '2026-10-08', valor: 500 },
        { fecha: '2026-10-09', valor: 500 },
      ],
      { ejeAjustado: true },
    )!;
    expect(g.lineas.map((l) => l.texto)).toEqual(['499', '500', '501']);
    expect(g.ultimo.y).toBeCloseTo(16 + (220 - 16 - 34) / 2);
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

@Component({
  imports: [GraficoLinea],
  template: `<app-grafico-linea
    [puntos]="puntos"
    etiqueta="Seguidores por día"
    nombreValor="Seguidores"
    [porFecha]="true"
    [ejeAjustado]="true"
  />`,
})
class AnfitrionConHuecos {
  readonly puntos: PuntoLinea[] = [
    { fecha: '2026-10-08', valor: 67480 },
    { fecha: '2026-10-10', valor: 67540 },
  ];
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

  it('con huecos, el texto alternativo dice cuántos días tienen dato y dónde empieza el eje', () => {
    const f = TestBed.createComponent(AnfitrionConHuecos);
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    expect(el.querySelector('svg')!.getAttribute('aria-label')).toBe(
      'Seguidores por día: 2 días con datos de 3, pico de 67,540, último día 67,540, el eje empieza en 67,480',
    );
    // Dos puntos sueltos, sin área: no se rellena el día que falta.
    expect(el.querySelectorAll('circle.suelto')).toHaveLength(2);
    expect(el.querySelector('.area')).toBeNull();
    expect(el.querySelectorAll('tbody tr')).toHaveLength(2);
  });
});
