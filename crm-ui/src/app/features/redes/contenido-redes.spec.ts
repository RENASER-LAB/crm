import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { Publicacion, ResumenCuenta } from '../../core/redes/redes-api';
import { ContenidoRedes, dentroDelPeriodo, idFila, porAlcance } from './contenido-redes';

const PUBLICACIONES: Publicacion[] = [
  {
    id: 'viejo',
    tipo: 'REEL',
    texto: 'Reel viejo',
    publicadaEn: '2026-08-01T15:00:00Z',
    alcance: 400,
    segundosMedios: 7.4,
  },
  {
    id: 'sin',
    tipo: 'POST',
    texto: 'Antigua sin métricas',
    publicadaEn: '2025-01-05T08:00:00Z',
    meGusta: 15,
  },
  {
    id: 'nuevo',
    tipo: 'CARRUSEL',
    texto: '<b>Un carrusel</b> & más',
    publicadaEn: '2026-10-08T04:30:00Z',
    enlace: 'https://www.instagram.com/p/X/',
    alcance: 1200,
    visualizaciones: 3000,
    guardados: 12,
    compartidos: 4,
    interacciones: 60,
  },
];

const RESUMEN: ResumenCuenta = {
  generadoEn: '2026-10-10T15:00:00Z',
  copia: false,
  periodo: { dias: 30, desde: '2026-09-10T15:00:00Z', hasta: '2026-10-10T15:00:00Z' },
  cuenta: { igId: '1' },
  totales: {},
  serieAlcance: [],
  alcancePorFormato: [],
  publicaciones: PUBLICACIONES,
  conversaciones: {},
};

/** La pestaña Contenido (specs/006, T020). */
describe('contenido: orden y periodo', () => {
  it('ordena por alcance y deja al final las que no lo tienen', () => {
    expect(porAlcance(PUBLICACIONES).map((p) => p.id)).toEqual(['nuevo', 'viejo', 'sin']);
  });

  it('marca solo las publicadas desde el inicio del periodo', () => {
    expect(dentroDelPeriodo(PUBLICACIONES[2], RESUMEN.periodo.desde)).toBe(true);
    expect(dentroDelPeriodo(PUBLICACIONES[0], RESUMEN.periodo.desde)).toBe(false);
  });
});

@Component({
  imports: [ContenidoRedes],
  template: `<app-contenido-redes
    [resumen]="resumen()"
    [elegida]="elegida()"
    (abrir)="abiertas.push($event.id)"
  />`,
})
class Anfitrion {
  readonly resumen = signal<ResumenCuenta>(RESUMEN);
  readonly elegida = signal<string | null>(null);
  readonly abiertas: string[] = [];
}

describe('ContenidoRedes', () => {
  function montar() {
    const f = TestBed.createComponent(Anfitrion);
    f.detectChanges();
    return { f, el: f.nativeElement as HTMLElement };
  }

  it('una fila por publicación, en orden, con su formato, su fecha de Lima y sus cifras; sin dato, «—»', () => {
    const { el } = montar();
    const filas = [...el.querySelectorAll('tbody tr')];
    expect(filas).toHaveLength(3);
    const celdas = (i: number) =>
      [...filas[i].querySelectorAll('td')].map((td) => td.textContent?.replace(/\s+/g, ' ').trim());
    expect(celdas(0)).toEqual([
      '<b>Un carrusel</b> & más ● (dentro del periodo)',
      'Carrusel',
      '07/10/2026',
      '1,200',
      '3,000',
      '12',
      '4',
      '60',
      '—',
    ]);
    expect(celdas(1)[8]).toBe('7.4 s');
    expect(celdas(2).slice(3)).toEqual(['—', '—', '—', '—', '—', '—']);
  });

  it('el texto de Instagram se ve como texto, nunca como HTML (FR-015)', () => {
    const { el } = montar();
    expect(el.querySelector('tbody b')).toBeNull();
    expect(el.querySelector('tbody button')?.textContent?.trim()).toBe('<b>Un carrusel</b> & más');
  });

  // specs/008, FR-001: sustituye a «la publicación con enlace abre Instagram en otra pestaña» (006,
  // historia 2, escenario 3). El enlace a Instagram va ahora dentro de la ficha.
  it('cada fila es un botón con id estable que abre su ficha, y ya no un enlace a Instagram', () => {
    const { f, el } = montar();
    expect(el.querySelector('tbody a')).toBeNull();
    const botones = [...el.querySelectorAll<HTMLButtonElement>('tbody button')];
    expect(botones.map((b) => b.id)).toEqual([idFila('nuevo'), idFila('viejo'), idFila('sin')]);
    expect(botones[0].getAttribute('type')).toBe('button');
    expect(botones[0].getAttribute('aria-label')).toBe('<b>Un carrusel</b> & más (abre su ficha)');

    botones[1].click();
    expect(f.componentInstance.abiertas).toEqual(['viejo']);
    // Tocar la fila, fuera del texto, también la abre.
    (el.querySelectorAll('tbody tr')[2].querySelector('.fecha') as HTMLElement).click();
    expect(f.componentInstance.abiertas).toEqual(['viejo', 'sin']);
  });

  it('marca la elegida con aria-current, sin volver a pintar la lista (SC-004)', () => {
    const { f, el } = montar();
    const filas = [...el.querySelectorAll('tbody tr')];
    expect(el.querySelector('[aria-current]')).toBeNull();

    f.componentInstance.elegida.set('viejo');
    f.detectChanges();
    const elegidas = [...el.querySelectorAll('[aria-current="true"]')];
    expect(elegidas.map((b) => b.id)).toEqual([idFila('viejo')]);
    expect(filas[1].classList).toContain('elegida');
    // Las mismas filas del DOM: no se pintaron de nuevo.
    expect([...el.querySelectorAll('tbody tr')]).toEqual(filas);

    f.componentInstance.elegida.set(null);
    f.detectChanges();
    expect(el.querySelector('[aria-current]')).toBeNull();
  });

  it('sin publicaciones lo dice', () => {
    const { f, el } = montar();
    f.componentInstance.resumen.set({ ...RESUMEN, publicaciones: [] });
    f.detectChanges();
    expect(el.querySelector('table')).toBeNull();
    expect(el.querySelector('.vacio')?.textContent).toContain('no tiene publicaciones');
  });
});
