import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import {
  PaginaFacebook,
  Periodo,
  PublicacionFacebook,
  PublicacionesPagina,
} from '../../core/redes/redes-api';
import {
  ContenidoPagina,
  TIPOS_FACEBOOK,
  dentroDelPeriodoDePagina,
  inicioDelPeriodo,
  porEspectadores,
} from './contenido-pagina';
import { CLAVE_ORDEN_FACEBOOK, CLAVE_ORDEN_INSTAGRAM, idFila, porFecha } from './contenido-redes';

const P = '20000000000000001';

const PUBLICACIONES: PublicacionFacebook[] = [
  {
    id: `${P}_1`,
    tipo: 'FOTO',
    texto: 'Una foto',
    publicadaEn: '2026-10-08T04:30:00Z',
    compartida: false,
    espectadores: 900,
    visualizaciones: 1500,
    reacciones: 40,
    comentarios: 5,
    compartidos: 0,
    clics: 12,
  },
  {
    id: `${P}_2`,
    tipo: 'EVENTO',
    texto: 'Un evento sin cifras',
    publicadaEn: '2026-09-20T12:00:00Z',
    compartida: false,
  },
  {
    id: `${P}_3`,
    tipo: 'VIDEO',
    texto: '<b>Un video</b> & más',
    publicadaEn: '2026-10-01T12:00:00Z',
    compartida: false,
    espectadores: 1200,
    visualizaciones: 3000,
    reacciones: 80,
    comentarios: 9,
    compartidos: 3,
    clics: 50,
  },
  {
    id: `${P}_4`,
    tipo: 'OTRO',
    publicadaEn: '2026-09-01T12:00:00Z',
    compartida: true,
  },
];

const LISTA: PublicacionesPagina = {
  paginaId: P,
  publicaciones: PUBLICACIONES,
  generadoEn: '2026-10-10T15:00:00Z',
  copia: false,
};

const PAGINA: PaginaFacebook = {
  paginaId: P,
  nombre: 'Página de prueba uno',
  puedeVerEstadisticas: true,
};

const ids = (ps: PublicacionFacebook[]) => ps.map((p) => p.id.split('_')[1]);

/** Contenido de una página de Facebook (specs/008, T034; FR-018). */
describe('contenido de una página: orden y periodo', () => {
  it('ordena por espectadores y deja al final, en su orden, las que no tienen cifras', () => {
    expect(ids(porEspectadores(PUBLICACIONES))).toEqual(['3', '1', '2', '4']);
  });

  it('por fecha, de la más nueva a la más antigua; sin fecha, al final', () => {
    expect(ids(porFecha(PUBLICACIONES))).toEqual(['1', '3', '2', '4']);
    expect(
      ids(porFecha([{ ...PUBLICACIONES[3], publicadaEn: undefined }, PUBLICACIONES[1]])),
    ).toEqual(['2', '4']);
  });

  it('el periodo son los días elegidos antes de la lectura de Meta; sin lectura no se marca nada', () => {
    const desde = inicioDelPeriodo(LISTA.generadoEn, 7);
    expect(desde?.toISOString()).toBe('2026-10-03T15:00:00.000Z');
    expect(dentroDelPeriodoDePagina(PUBLICACIONES[0], desde)).toBe(true);
    expect(dentroDelPeriodoDePagina(PUBLICACIONES[2], desde)).toBe(false);
    expect(dentroDelPeriodoDePagina(PUBLICACIONES[2], inicioDelPeriodo(LISTA.generadoEn, 14))).toBe(
      true,
    );
    expect(inicioDelPeriodo(undefined, 30)).toBeNull();
    expect(dentroDelPeriodoDePagina(PUBLICACIONES[0], null)).toBe(false);
  });

  it('«Evento» y «Otra» para EVENTO y OTRO (decisión del dueño del 12/10)', () => {
    expect(TIPOS_FACEBOOK.EVENTO).toBe('Evento');
    expect(TIPOS_FACEBOOK.OTRO).toBe('Otra');
  });
});

@Component({
  imports: [ContenidoPagina],
  template: `<app-contenido-pagina
    [publicaciones]="lista()"
    [pagina]="pagina()"
    [dias]="dias()"
    [compacta]="compacta()"
    [elegida]="elegida()"
    (abrir)="abiertas.push($event.id)"
  />`,
})
class Anfitrion {
  readonly lista = signal<PublicacionesPagina>(LISTA);
  readonly pagina = signal<PaginaFacebook | null>(PAGINA);
  readonly dias = signal<Periodo>(7);
  readonly compacta = signal(false);
  readonly elegida = signal<string | null>(null);
  readonly abiertas: string[] = [];
}

describe('ContenidoPagina', () => {
  beforeEach(() => {
    localStorage.removeItem(CLAVE_ORDEN_FACEBOOK);
    localStorage.removeItem(CLAVE_ORDEN_INSTAGRAM);
  });

  afterEach(() => {
    localStorage.removeItem(CLAVE_ORDEN_FACEBOOK);
    localStorage.removeItem(CLAVE_ORDEN_INSTAGRAM);
  });

  function montar() {
    const f = TestBed.createComponent(Anfitrion);
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    const limpio = (n: Element | null) => n?.textContent?.replace(/\s+/g, ' ').trim();
    const celdas = (i: number) =>
      [...el.querySelectorAll('tbody tr')[i].querySelectorAll('td')].map((td) => limpio(td));
    return { f, el, limpio, celdas };
  }

  const textos = (el: HTMLElement) =>
    [...el.querySelectorAll('tbody .abrir')].map((b) => b.textContent?.trim());
  const botonDeOrden = (el: HTMLElement, texto: string) =>
    [...el.querySelectorAll<HTMLButtonElement>('.orden button')].find(
      (b) => b.textContent?.trim() === texto,
    )!;
  const POR_FECHA = ['Una foto', '<b>Un video</b> & más', 'Un evento sin cifras', '(sin texto)'];
  const POR_ESPECTADORES = [
    '<b>Un video</b> & más',
    'Una foto',
    'Un evento sin cifras',
    '(sin texto)',
  ];

  it('las 25 por fecha, la más nueva arriba, con su tipo, su fecha de Lima y sus cifras; sin cifra, «—»', () => {
    const { el, celdas, limpio } = montar();
    expect(limpio(el.querySelector('h2'))).toBe('Publicaciones más recientes');
    expect([...el.querySelectorAll('thead th')].map((th) => limpio(th))).toEqual([
      'Publicación',
      'Espectadores',
      'Vistas',
      'Reacciones',
      'Comentarios',
      'Compartidos',
      'Clics',
    ]);
    // Por fecha no hay columna ordenada: la fecha va bajo el texto.
    expect(el.querySelector('th[aria-sort]')).toBeNull();
    expect(textos(el)).toEqual(POR_FECHA);
    expect(celdas(1)).toEqual([
      '<b>Un video</b> & más Video 01/10/2026',
      '1,200',
      '3,000',
      '80',
      '9',
      '3',
      '50',
    ]);
    // Compartidos 0 es un 0 de verdad: Meta omite shares cuando nadie la compartió (V8).
    expect(celdas(0)).toEqual([
      'Una foto ● (dentro del periodo) Foto 07/10/2026',
      '900',
      '1,500',
      '40',
      '5',
      '0',
      '12',
    ]);
    expect(celdas(2)).toEqual([
      'Un evento sin cifras Evento 20/09/2026',
      '—',
      '—',
      '—',
      '—',
      '—',
      '—',
    ]);
    expect(celdas(3)[0]).toBe('(sin texto) Otra 01/09/2026 Compartida de otra página');
    expect(celdas(3).slice(1)).toEqual(['—', '—', '—', '—', '—', '—']);
  });

  it('«Más recientes» va pulsado por defecto; «Más espectadores» ordena de más a menos, lo recuerda y se puede volver', () => {
    const { f, el, limpio } = montar();
    const grupo = el.querySelector('.orden[role="group"]')!;
    expect(limpio(el.querySelector('#' + grupo.getAttribute('aria-labelledby')))).toBe('Ordenar');
    expect(
      [...grupo.querySelectorAll('button')].map((b) => [limpio(b), b.getAttribute('aria-pressed')]),
    ).toEqual([
      ['Más recientes', 'true'],
      ['Más espectadores', 'false'],
    ]);

    botonDeOrden(el, 'Más espectadores').click();
    f.detectChanges();
    expect(textos(el)).toEqual(POR_ESPECTADORES);
    expect(limpio(el.querySelector('h2'))).toBe('Publicaciones con más espectadores');
    expect(limpio(el.querySelector('.sub'))).toContain(
      'de más a menos espectadores; las que no tienen cifras van al final.',
    );
    expect(limpio(el.querySelector('caption'))).toBe(
      'Publicaciones de la página, ordenadas por espectadores',
    );
    expect(limpio(el.querySelector('th[aria-sort="descending"]'))).toBe('Espectadores');
    expect(botonDeOrden(el, 'Más espectadores').getAttribute('aria-pressed')).toBe('true');
    expect(botonDeOrden(el, 'Más espectadores').classList).toContain('activo');
    expect(localStorage.getItem(CLAVE_ORDEN_FACEBOOK)).toBe('cifra');
    // Solo la de Facebook: Instagram recuerda el suyo aparte.
    expect(localStorage.getItem(CLAVE_ORDEN_INSTAGRAM)).toBeNull();

    botonDeOrden(el, 'Más recientes').click();
    f.detectChanges();
    expect(textos(el)).toEqual(POR_FECHA);
    expect(localStorage.getItem(CLAVE_ORDEN_FACEBOOK)).toBe('fecha');
  });

  it('se abre con el orden que se eligió la última vez en este navegador', () => {
    localStorage.setItem(CLAVE_ORDEN_FACEBOOK, 'cifra');
    const { el, limpio } = montar();
    expect(limpio(el.querySelector('h2'))).toBe('Publicaciones con más espectadores');
    expect(textos(el)).toEqual(POR_ESPECTADORES);
  });

  it('sin la tarea «Estadísticas», por fecha y sin el control del orden, aunque se recordara «Más espectadores»', () => {
    localStorage.setItem(CLAVE_ORDEN_FACEBOOK, 'cifra');
    const { f, el, limpio } = montar();
    f.componentInstance.pagina.set({ ...PAGINA, puedeVerEstadisticas: false });
    f.detectChanges();
    expect(el.querySelector('.orden')).toBeNull();
    expect(limpio(el.querySelector('h2'))).toBe('Publicaciones más recientes');
    expect(textos(el)).toEqual(POR_FECHA);
    // Lo recordado no se toca: vuelve con una página que sí da cifras.
    expect(localStorage.getItem(CLAVE_ORDEN_FACEBOOK)).toBe('cifra');
  });

  it('el texto de Facebook se ve como texto, nunca como HTML', () => {
    const { el } = montar();
    expect(el.querySelector('tbody b')).toBeNull();
    expect(el.querySelectorAll('tbody .abrir')[1]?.textContent?.trim()).toBe(
      '<b>Un video</b> & más',
    );
  });

  it('la marca del periodo sale de la lectura de Meta y de los días elegidos', () => {
    const { f, el, limpio } = montar();
    expect(limpio(el.querySelector('.sub'))).toBe(
      'Últimas 4 publicaciones, de la más nueva a la más antigua. ● publicada en los 7 días hasta el 10/10/2026.',
    );
    const marcadas = () =>
      [...el.querySelectorAll('tbody tr')].filter((tr) => tr.querySelector('.punto')).length;
    expect(marcadas()).toBe(1);

    f.componentInstance.dias.set(14);
    f.detectChanges();
    expect(marcadas()).toBe(2);
    expect(limpio(el.querySelector('.sub'))).toContain(
      'publicada en los 14 días hasta el 10/10/2026.',
    );
  });

  it('las filas abren la ficha (T040): el texto es un botón, sin enlace a Facebook en la lista', () => {
    const { f, el } = montar();
    expect(el.querySelector('tbody a')).toBeNull();
    expect(el.querySelectorAll('tbody button.abrir')).toHaveLength(4);
    // Tocar en cualquier parte de la fila también la abre.
    (el.querySelectorAll('tbody tr')[1].querySelector('td.n') as HTMLElement).click();
    expect(f.componentInstance.abiertas).toEqual([`${P}_3`]);
  });

  it('el botón de cada fila tiene un id estable, y la elegida lleva aria-current', () => {
    const { f, el } = montar();
    f.componentInstance.elegida.set(`${P}_1`);
    f.detectChanges();
    const botones = [...el.querySelectorAll<HTMLButtonElement>('tbody button')];
    expect(botones.map((b) => b.id)).toEqual(['1', '3', '2', '4'].map((n) => idFila(`${P}_${n}`)));
    expect(botones[0].getAttribute('aria-current')).toBe('true');
    expect(botones[1].getAttribute('aria-label')).toBe('<b>Un video</b> & más (abre su ficha)');
    botones[2].click();
    expect(f.componentInstance.abiertas).toEqual([`${P}_2`]);
    expect(el.querySelector('tbody tr.elegida button')?.id).toBe(idFila(`${P}_1`));
  });

  it('sin la tarea «Estadísticas», las filas también abren la ficha (enseña la vista previa)', () => {
    const { f, el } = montar();
    f.componentInstance.pagina.set({ ...PAGINA, puedeVerEstadisticas: false });
    f.detectChanges();
    el.querySelector<HTMLButtonElement>('tbody button.abrir')!.click();
    expect(f.componentInstance.abiertas).toEqual([`${P}_1`]);
  });

  it('compacta (con la ficha al lado): el texto con su tipo y fecha, y los espectadores como única cifra, también por fecha; sin volver a pintar las filas', () => {
    const { f, el, limpio } = montar();
    const filas = [...el.querySelectorAll('tbody tr')];
    f.componentInstance.compacta.set(true);
    f.detectChanges();
    expect(el.querySelector('table')?.classList).toContain('compacta');
    const visibles = [...el.querySelectorAll('thead th:not(.secundaria)')].map((th) =>
      th.textContent?.trim(),
    );
    expect(visibles).toEqual(['Publicación', 'Espectadores']);
    expect(el.querySelectorAll('tbody tr:first-child td:not(.secundaria)')).toHaveLength(2);
    expect(limpio(el.querySelector('tbody tr:first-child .meta'))).toBe('Foto 07/10/2026');
    expect(limpio(el.querySelector('tbody tr:first-child td.n:not(.secundaria)'))).toBe('900');
    expect([...el.querySelectorAll('tbody tr')]).toEqual(filas);
  });

  it('sin la tarea «Estadísticas» (ANALYZE): las publicaciones sin cifras, por fecha, y dice por qué y qué hacer', () => {
    const { f, el, limpio, celdas } = montar();
    f.componentInstance.pagina.set({ ...PAGINA, puedeVerEstadisticas: false });
    f.detectChanges();
    const aviso = limpio(el.querySelector('.aviso'));
    expect(aviso).toContain('Meta no da las cifras de esta página');
    expect(aviso).toContain('«Estadísticas» (ANALYZE)');
    expect(aviso).toContain('el dueño asigna esa tarea al usuario del sistema');
    expect([...el.querySelectorAll('thead th')].map((th) => limpio(th))).toEqual(['Publicación']);
    expect(celdas(0)).toEqual(['Una foto ● (dentro del periodo) Foto 07/10/2026']);
    expect(limpio(el.querySelector('.sub'))).toContain('de la más nueva a la más antigua.');
    expect(el.querySelector('.orden')).toBeNull();
    expect(el.querySelector('table')?.textContent).not.toContain('—');
  });

  it('sin publicaciones lo dice', () => {
    const { f, el } = montar();
    f.componentInstance.lista.set({ ...LISTA, publicaciones: [] });
    f.detectChanges();
    expect(el.querySelector('table')).toBeNull();
    expect(el.querySelector('.vacio')?.textContent).toContain('no tiene publicaciones');
  });
});
