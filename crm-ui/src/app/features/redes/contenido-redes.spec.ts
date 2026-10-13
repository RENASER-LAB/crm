import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { Publicacion, ResumenCuenta } from '../../core/redes/redes-api';
import {
  CLAVE_ORDEN_FACEBOOK,
  CLAVE_ORDEN_INSTAGRAM,
  ContenidoRedes,
  dentroDelPeriodo,
  idFila,
  ordenGuardado,
  porAlcance,
  porFecha,
} from './contenido-redes';

const PUBLICACIONES: Publicacion[] = [
  {
    id: 'viejo',
    tipo: 'REEL',
    texto: 'Reel viejo',
    publicadaEn: '2026-08-01T15:00:00Z',
    alcance: 5400,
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

const ids = (ps: { id: string }[]) => ps.map((p) => p.id);

/** La pestaña Contenido (specs/006, T020; el orden por fecha, specs/008, FR-035). */
describe('contenido: orden y periodo', () => {
  it('ordena por alcance y deja al final las que no lo tienen', () => {
    expect(ids(porAlcance(PUBLICACIONES))).toEqual(['viejo', 'nuevo', 'sin']);
  });

  it('por fecha, de la más nueva a la más antigua; sin fecha, al final', () => {
    expect(ids(porFecha(PUBLICACIONES))).toEqual(['nuevo', 'viejo', 'sin']);
    expect(
      ids(porFecha([{ ...PUBLICACIONES[2], publicadaEn: undefined }, PUBLICACIONES[1]])),
    ).toEqual(['sin', 'nuevo']);
  });

  it('el orden recordado: «cifra» si se eligió; cualquier otra cosa, o sin almacenamiento, por fecha', () => {
    localStorage.removeItem(CLAVE_ORDEN_INSTAGRAM);
    expect(ordenGuardado(CLAVE_ORDEN_INSTAGRAM)).toBe('fecha');
    localStorage.setItem(CLAVE_ORDEN_INSTAGRAM, 'alcance');
    expect(ordenGuardado(CLAVE_ORDEN_INSTAGRAM)).toBe('fecha');
    localStorage.setItem(CLAVE_ORDEN_INSTAGRAM, 'cifra');
    expect(ordenGuardado(CLAVE_ORDEN_INSTAGRAM)).toBe('cifra');
    vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => {
      throw new Error('bloqueado');
    });
    expect(ordenGuardado(CLAVE_ORDEN_INSTAGRAM)).toBe('fecha');
    vi.restoreAllMocks();
    localStorage.removeItem(CLAVE_ORDEN_INSTAGRAM);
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
    [compacta]="compacta()"
    (abrir)="abiertas.push($event.id)"
  />`,
})
class Anfitrion {
  readonly resumen = signal<ResumenCuenta>(RESUMEN);
  readonly elegida = signal<string | null>(null);
  readonly compacta = signal(false);
  readonly abiertas: string[] = [];
}

describe('ContenidoRedes', () => {
  beforeEach(() => {
    localStorage.removeItem(CLAVE_ORDEN_INSTAGRAM);
    localStorage.removeItem(CLAVE_ORDEN_FACEBOOK);
  });

  afterEach(() => {
    vi.restoreAllMocks();
    localStorage.removeItem(CLAVE_ORDEN_INSTAGRAM);
    localStorage.removeItem(CLAVE_ORDEN_FACEBOOK);
  });

  function montar() {
    const f = TestBed.createComponent(Anfitrion);
    f.detectChanges();
    return { f, el: f.nativeElement as HTMLElement };
  }

  const limpio = (n: Element | null | undefined) => n?.textContent?.replace(/\s+/g, ' ').trim();
  const textos = (el: HTMLElement) =>
    [...el.querySelectorAll('tbody .abrir')].map((b) => b.textContent?.trim());
  const botonDeOrden = (el: HTMLElement, texto: string) =>
    [...el.querySelectorAll<HTMLButtonElement>('.orden button')].find(
      (b) => b.textContent?.trim() === texto,
    )!;

  it('se abre por fecha, la más nueva arriba, con «Más recientes» pulsado (dueño, 13/10)', () => {
    const { el } = montar();
    expect(limpio(el.querySelector('h2'))).toBe('Publicaciones más recientes');
    expect(limpio(el.querySelector('.sub'))).toBe(
      'Últimas 3 publicaciones, de la más nueva a la más antigua. ● publicada dentro del periodo.',
    );
    expect(textos(el)).toEqual(['<b>Un carrusel</b> & más', 'Reel viejo', 'Antigua sin métricas']);
    expect(limpio(el.querySelector('caption'))).toBe(
      'Publicaciones de la cuenta, de la más nueva a la más antigua',
    );
    expect(limpio(el.querySelector('th[aria-sort="descending"]'))).toBe('Fecha');

    const grupo = el.querySelector('.orden[role="group"]')!;
    expect(limpio(el.querySelector('#' + grupo.getAttribute('aria-labelledby')))).toBe('Ordenar');
    const botones = [...grupo.querySelectorAll('button')];
    expect(botones.map((b) => [limpio(b), b.getAttribute('aria-pressed'), b.type])).toEqual([
      ['Más recientes', 'true', 'button'],
      ['Más alcance', 'false', 'button'],
    ]);
    expect(botones[0].classList).toContain('chip');
    expect(botones[0].classList).toContain('activo');
  });

  it('«Más alcance» ordena de más a menos alcance, lo recuerda y «Más recientes» vuelve; las filas se mueven, no se pintan de nuevo', () => {
    const { f, el } = montar();
    const filas = [...el.querySelectorAll('tbody tr')];

    botonDeOrden(el, 'Más alcance').click();
    f.detectChanges();
    expect(textos(el)).toEqual(['Reel viejo', '<b>Un carrusel</b> & más', 'Antigua sin métricas']);
    expect(limpio(el.querySelector('h2'))).toBe('Publicaciones con más alcance');
    expect(limpio(el.querySelector('.sub'))).toContain(
      'de más a menos cuentas alcanzadas; las que no tienen alcance van al final.',
    );
    expect(limpio(el.querySelector('th[aria-sort="descending"]'))).toBe('Alcance');
    expect(botonDeOrden(el, 'Más alcance').getAttribute('aria-pressed')).toBe('true');
    expect(botonDeOrden(el, 'Más recientes').getAttribute('aria-pressed')).toBe('false');
    expect(localStorage.getItem(CLAVE_ORDEN_INSTAGRAM)).toBe('cifra');
    // Solo la de Instagram: Facebook recuerda el suyo aparte.
    expect(localStorage.getItem(CLAVE_ORDEN_FACEBOOK)).toBeNull();
    const ahora = [...el.querySelectorAll('tbody tr')];
    expect(ahora).toHaveLength(filas.length);
    expect(filas.every((tr) => ahora.includes(tr))).toBe(true);

    botonDeOrden(el, 'Más recientes').click();
    f.detectChanges();
    expect(textos(el)).toEqual(['<b>Un carrusel</b> & más', 'Reel viejo', 'Antigua sin métricas']);
    expect(localStorage.getItem(CLAVE_ORDEN_INSTAGRAM)).toBe('fecha');
  });

  it('se abre con el orden que se eligió la última vez en este navegador', () => {
    localStorage.setItem(CLAVE_ORDEN_INSTAGRAM, 'cifra');
    const { el } = montar();
    expect(limpio(el.querySelector('h2'))).toBe('Publicaciones con más alcance');
    expect(textos(el)).toEqual(['Reel viejo', '<b>Un carrusel</b> & más', 'Antigua sin métricas']);
    expect(botonDeOrden(el, 'Más alcance').getAttribute('aria-pressed')).toBe('true');
  });

  it('el orden de Facebook no cambia el de Instagram', () => {
    localStorage.setItem(CLAVE_ORDEN_FACEBOOK, 'cifra');
    const { el } = montar();
    expect(limpio(el.querySelector('h2'))).toBe('Publicaciones más recientes');
  });

  it('sin almacenamiento (modo privado), por fecha, y cambiar de orden sigue funcionando', () => {
    vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => {
      throw new Error('bloqueado');
    });
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new Error('bloqueado');
    });
    const { f, el } = montar();
    expect(textos(el)[0]).toBe('<b>Un carrusel</b> & más');
    botonDeOrden(el, 'Más alcance').click();
    f.detectChanges();
    expect(textos(el)[0]).toBe('Reel viejo');
  });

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

  // specs/008: a 1366 px con la ficha abierta, el texto se partía cada dos o tres palabras.
  it('compacta (con la ficha al lado): el texto con su formato y fecha, y el alcance como única cifra, también por fecha; sin volver a pintar las filas', () => {
    const { f, el } = montar();
    const filas = [...el.querySelectorAll('tbody tr')];
    expect(el.querySelector('.meta')).toBeNull();

    f.componentInstance.compacta.set(true);
    f.detectChanges();
    expect(el.querySelector('table')?.classList).toContain('compacta');
    expect(
      [...el.querySelectorAll('thead th:not(.secundaria)')].map((th) => th.textContent?.trim()),
    ).toEqual(['Publicación', 'Alcance']);
    expect(el.querySelectorAll('tbody tr:first-child td:not(.secundaria)')).toHaveLength(2);
    expect(el.querySelector('tbody .meta')?.textContent?.replace(/\s+/g, ' ').trim()).toBe(
      'Carrusel 07/10/2026',
    );
    expect(limpio(el.querySelector('tbody tr:first-child td.n:not(.secundaria)'))).toBe('1,200');
    expect([...el.querySelectorAll('tbody tr')]).toEqual(filas);
    // El orden se puede cambiar con la ficha abierta; la cifra sigue siendo el alcance.
    expect(el.querySelector('.orden')).not.toBeNull();

    f.componentInstance.compacta.set(false);
    f.detectChanges();
    expect(el.querySelector('table')?.classList).not.toContain('compacta');
    expect(el.querySelector('.meta')).toBeNull();
  });

  it('sin publicaciones lo dice', () => {
    const { f, el } = montar();
    f.componentInstance.resumen.set({ ...RESUMEN, publicaciones: [] });
    f.detectChanges();
    expect(el.querySelector('table')).toBeNull();
    expect(el.querySelector('.vacio')?.textContent).toContain('no tiene publicaciones');
    expect(el.querySelector('.orden')).toBeNull();
  });
});
