import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { Publicacion, ResumenCuenta } from '../../core/redes/redes-api';
import { ContenidoRedes, dentroDelPeriodo, porAlcance } from './contenido-redes';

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
  template: `<app-contenido-redes [resumen]="resumen()" />`,
})
class Anfitrion {
  readonly resumen = signal<ResumenCuenta>(RESUMEN);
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
    expect(el.querySelector('tbody a')?.textContent).toBe('<b>Un carrusel</b> & más');
  });

  it('la publicación con enlace abre Instagram en otra pestaña; sin enlace, solo el texto', () => {
    const { el } = montar();
    const enlaces = [...el.querySelectorAll('tbody a')];
    expect(enlaces).toHaveLength(1);
    expect(enlaces[0].getAttribute('href')).toBe('https://www.instagram.com/p/X/');
    expect(enlaces[0].getAttribute('target')).toBe('_blank');
    expect(enlaces[0].getAttribute('rel')).toBe('noopener');
  });

  it('sin publicaciones lo dice', () => {
    const { f, el } = montar();
    f.componentInstance.resumen.set({ ...RESUMEN, publicaciones: [] });
    f.detectChanges();
    expect(el.querySelector('table')).toBeNull();
    expect(el.querySelector('.vacio')?.textContent).toContain('no tiene publicaciones');
  });
});
