import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { Type } from '@angular/core';
import { describe, expect, it } from 'vitest';
import { DetalleCuenta } from '../../core/analisis-contenido/modelos';
import { EvolucionMensual } from './evolucion-mensual';
import { InteresNormal } from './interes-normal';
import { detalle, detalleFormato, medida } from './prueba-datos';
import { Ritmo } from './ritmo';
import { VideoContraFlyer } from './video-contra-flyer';

function pintar(componente: Type<unknown>, d: DetalleCuenta) {
  TestBed.configureTestingModule({ providers: [provideRouter([])] });
  const f = TestBed.createComponent(componente);
  f.componentRef.setInput('detalle', d);
  f.detectChanges();
  const el = f.nativeElement as HTMLElement;
  return { el, texto: (el.textContent ?? '').replace(/\s+/g, ' ') };
}

describe('VideoContraFlyer', () => {
  it('dice cuántas veces llega más lejos el video y muestra cada formato con su cantidad', () => {
    const { texto, el } = pintar(VideoContraFlyer, detalle());
    expect(texto).toContain('Un video llega a 6 veces más gente que un flyer.');
    expect(texto).toContain('Video (28 reels)');
    expect(texto).toContain('900');
    expect(texto).toContain('Flyer (36 publicaciones)');
    expect(texto).toContain('150');
    expect(texto).toContain('Personas alcanzadas, valor del medio.');
    const anchos = [...el.querySelectorAll('.barra')].map((b) => (b as HTMLElement).style.width);
    expect(anchos[0]).toBe('100%');
    expect(parseFloat(anchos[1])).toBeCloseTo(16.7, 0);
  });

  it('un dato que el CRM omite (Meta no lo dio) dice «No disponible», nunca NaN', () => {
    const d = detalle({ formatos: [detalleFormato({ alcance: { muestra: 0, muestraChica: false } as never }), detalleFormato({ formato: 'VIDEO' })] });
    const { texto } = pintar(VideoContraFlyer, { ...d, vecesVideoSobreFlyer: undefined as never });
    expect(texto).toContain('No disponible');
    expect(texto).not.toMatch(/NaN|undefined/);
  });

  it('muestra las vistas por video con su cantidad', () => {
    const d = detalle({ cuenta: { ...detalle().cuenta, vistasVideo: medida(200, 3, true) } });
    expect(pintar(VideoContraFlyer, d).texto).toContain('Vistas por video: 200 (3 reels)');
  });

  it('en Facebook se llaman espectadores', () => {
    const d = detalle({ cuenta: { ...detalle().cuenta, red: 'FACEBOOK' } });
    expect(pintar(VideoContraFlyer, d).texto).toContain('Espectadores, valor del medio.');
  });

  it('con un solo formato dice que no hay con qué comparar', () => {
    const d = detalle({ formatos: [detalleFormato({ formato: 'VIDEO', publicaciones: 12, alcance: medida(900, 12) })], vecesVideoSobreFlyer: null });
    const { texto } = pintar(VideoContraFlyer, d);
    expect(texto).toContain('Solo hay videos en este periodo, así que no hay con qué comparar.');
    expect(texto).not.toContain('Flyer (');
  });

  it('si falta la cifra de un formato, no inventa la comparación ni dibuja su barra', () => {
    const d = detalle({
      vecesVideoSobreFlyer: null,
      formatos: [detalleFormato({ formato: 'VIDEO', publicaciones: 9, alcance: medida(null, 0) }), detalleFormato()],
    });
    const { texto, el } = pintar(VideoContraFlyer, d);
    expect(texto).toContain('Falta la cifra de uno de los dos formatos');
    expect(texto).toContain('No disponible');
    expect(el.querySelectorAll('.barra').length).toBe(1);
  });

  it('sin publicaciones no dibuja barras vacías', () => {
    const d = detalle({ formatos: [], vecesVideoSobreFlyer: null });
    const { texto, el } = pintar(VideoContraFlyer, d);
    expect(texto).toContain('Todavía no hay publicaciones en este periodo para comparar.');
    expect(el.querySelectorAll('.barra').length).toBe(0);
  });
});

describe('InteresNormal', () => {
  it('muestra el interés de videos y de flyers con un decimal, y «No disponible» si falta', () => {
    const { texto } = pintar(InteresNormal, detalle());
    expect(texto).toContain('3.1');
    expect(texto).toContain('en videos');
    expect(texto).toContain('2.0');
    expect(texto).toContain('en flyers');
    expect(texto).toContain('video con video y flyer con flyer');

    TestBed.resetTestingModule();
    const sin = pintar(InteresNormal, detalle({ formatos: [detalleFormato({ interes: medida(null, 0) })] }));
    expect(sin.texto).toContain('No disponible');
    expect(sin.texto).not.toContain('0.0');
  });
});

/** Las parejas término / valor de una lista de descripción. */
const filas = (el: HTMLElement) =>
  [...el.querySelectorAll('dl > div')].map((d) => [d.querySelector('dt')!.textContent!.trim(), d.querySelector('dd')!.textContent!.trim()]);

describe('Ritmo', () => {
  it('por semana, hueco más largo y última publicación, como en la maqueta', () => {
    expect(filas(pintar(Ritmo, detalle()).el)).toEqual([
      ['Por semana', '1.2'],
      ['Hueco más largo', '19 días'],
      ['Última publicación', 'hace 2 días'],
    ]);
  });

  it('separa videos y flyers, por semana y por mes (FR-023)', () => {
    const porFormato = [{ formato: 'VIDEO' as const, porSemana: 0.5, porMes: 2.3 }, { formato: 'FLYER' as const, porSemana: 0.7, porMes: 3 }];
    const { texto } = pintar(Ritmo, detalle({ ritmo: { ...detalle().ritmo, porFormato } }));
    expect(texto).toContain('0.5 por semana, 2.3 al mes');
    expect(texto).toContain('0.7 por semana, 3.0 al mes');
  });

  it('con datos que faltan dice «No disponible», no 0', () => {
    const d = detalle({ ritmo: { porSemana: 0.5, huecoMasLargoDias: null, diasSinPublicar: null, diaConMas: '2026-10-13' } });
    expect(filas(pintar(Ritmo, d).el)).toEqual([
      ['Por semana', '0.5'],
      ['Hueco más largo', 'No disponible'],
      ['Última publicación', 'No disponible'],
      ['Día con más publicaciones', '13/10/2026'],
    ]);
  });
});

describe('EvolucionMensual', () => {
  it('un mes sin reels dice «sin reels», no cero', () => {
    const { texto, el } = pintar(EvolucionMensual, detalle());
    expect(texto).toContain('setiembre de 2026');
    expect(texto).toContain('sin reels');
    expect(texto).toContain('1,100');
    const filas = [...el.querySelectorAll('tbody tr')];
    expect(filas.length).toBe(3);
    expect(filas[1].querySelector('.barra')).toBeNull();
    expect(el.querySelector('thead th')?.getAttribute('scope')).toBe('col');
  });

  it('en Facebook habla de videos, no de reels', () => {
    const d = detalle({ cuenta: { ...detalle().cuenta, red: 'FACEBOOK' }, evolucion: [{ mes: '2026-05', reels: 0, medianaVistas: null }] });
    const { texto } = pintar(EvolucionMensual, d);
    expect(texto).toContain('sin videos');
    expect(texto).not.toContain('reel');
  });

  it('sin meses no dibuja una tabla vacía', () => {
    const { el, texto } = pintar(EvolucionMensual, detalle({ evolucion: [] }));
    expect(el.querySelector('table')).toBeNull();
    expect(texto).toContain('Todavía no hay meses para enseñar.');
  });
});
