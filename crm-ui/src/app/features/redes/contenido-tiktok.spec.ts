import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { VideoTiktok, VideosTiktok } from '../../core/redes/tiktok-api';
import {
  CLAVE_ORDEN_TIKTOK,
  ContenidoTiktok,
  duracion,
  ganadas,
  videosPorFecha,
  videosPorVistas,
} from './contenido-tiktok';

const VIDEOS: VideoTiktok[] = [
  {
    id: 'v-viejo',
    titulo: 'El más visto',
    publicadoEn: '2026-09-02T17:00:00Z',
    duracionS: 754,
    enlace: 'https://tiktok.example/@renaser_demo/video/1',
    portada: 'https://tiktok.example/portada-1.jpg',
    vistas: 98000,
    meGusta: 4100,
    comentarios: 120,
    compartidos: 300,
    enPeriodo: false,
  },
  {
    id: 'v-nuevo',
    titulo: '<b>&</b>',
    publicadoEn: '2026-10-12T04:30:00Z',
    duracionS: 45,
    enlace: 'https://tiktok.example/@renaser_demo/video/2',
    vistas: 1200,
    meGusta: 80,
    comentarios: 3,
    compartidos: 1,
    vistasGanadas: 1200,
    enPeriodo: true,
  },
  { id: 'v-sin-cifras', publicadoEn: '2026-10-01T15:00:00Z', enPeriodo: true },
];

function lista(videos: VideoTiktok[] = VIDEOS, extra: Partial<VideosTiktok> = {}): VideosTiktok {
  return {
    periodo: { dias: 30, desde: '2026-09-13', hasta: '2026-10-13' },
    videos,
    generadoEn: '2026-10-13T15:00:00Z',
    copia: false,
    ...extra,
  };
}

/** Lo puro de Contenido de TikTok (specs/007, T045). */
describe('contenido-tiktok: orden y formato', () => {
  it('por fecha, del más nuevo al más antiguo; por vistas, los que no tienen cifra al final', () => {
    expect(videosPorFecha(VIDEOS).map((v) => v.id)).toEqual(['v-nuevo', 'v-sin-cifras', 'v-viejo']);
    expect(videosPorVistas(VIDEOS).map((v) => v.id)).toEqual([
      'v-viejo',
      'v-nuevo',
      'v-sin-cifras',
    ]);
  });

  it('la duración en minutos y segundos; las vistas ganadas con signo; sin dato, «—»', () => {
    expect(duracion(45)).toBe('0:45');
    expect(duracion(754)).toBe('12:34');
    expect(duracion(3725)).toBe('1:02:05');
    expect(duracion(undefined)).toBe('—');
    expect(ganadas(1200)).toBe('+1,200');
    expect(ganadas(0)).toBe('0');
    expect(ganadas(undefined)).toBe('—');
  });
});

@Component({
  imports: [ContenidoTiktok],
  template: `<app-contenido-tiktok [videos]="v()" />`,
})
class Anfitrion {
  readonly v = signal(lista());
}

describe('ContenidoTiktok', () => {
  beforeEach(() => localStorage.removeItem(CLAVE_ORDEN_TIKTOK));
  afterEach(() => localStorage.removeItem(CLAVE_ORDEN_TIKTOK));

  function montar(v: VideosTiktok = lista()) {
    const f = TestBed.createComponent(Anfitrion);
    f.componentInstance.v.set(v);
    f.detectChanges();
    return { f, el: f.nativeElement as HTMLElement };
  }
  const filas = (el: HTMLElement) => [...el.querySelectorAll<HTMLElement>('.tabla tbody tr')];
  const pulsar = (el: HTMLElement, texto: string) =>
    [...el.querySelectorAll<HTMLButtonElement>('.orden button')]
      .find((b) => b.textContent?.trim() === texto)!
      .click();

  it('del más nuevo al más antiguo, y «Más vistas» los reordena y se recuerda', () => {
    const { f, el } = montar();
    expect(el.querySelector('h2')?.textContent?.trim()).toBe('Vídeos más recientes');
    expect(filas(el).map((tr) => tr.dataset['video'])).toEqual([
      'v-nuevo',
      'v-sin-cifras',
      'v-viejo',
    ]);
    pulsar(el, 'Más vistas');
    f.detectChanges();
    expect(el.querySelector('h2')?.textContent?.trim()).toBe('Vídeos con más vistas');
    expect(filas(el).map((tr) => tr.dataset['video'])).toEqual([
      'v-viejo',
      'v-nuevo',
      'v-sin-cifras',
    ]);
    expect(localStorage.getItem(CLAVE_ORDEN_TIKTOK)).toBe('cifra');
    expect(el.querySelector('.orden [aria-pressed="true"]')?.textContent?.trim()).toBe(
      'Más vistas',
    );

    // Al volver, el orden recordado.
    const otra = montar();
    expect(filas(otra.el)[0].dataset['video']).toBe('v-viejo');
  });

  it('cada fila: título como texto, fecha de Lima, duración, los cuatro contadores, las ganadas y la marca', () => {
    const { el } = montar();
    const [nuevo, sinCifras, viejo] = filas(el);
    // El título trae `<b>&</b>`: se ve como texto, nunca como HTML.
    expect(nuevo.querySelector('.titulo')?.textContent).toBe('<b>&</b>');
    expect(nuevo.querySelector('b')).toBeNull();
    // 04:30 UTC del 12 es la noche del 11 en Lima.
    expect(nuevo.querySelector('.fecha')?.textContent).toBe('11/10/2026');
    expect(nuevo.querySelector('.duracion')?.textContent).toBe('Duración 0:45');
    const celdas = (tr: HTMLElement) =>
      [...tr.querySelectorAll('td.n')].map((td) => td.textContent?.trim());
    expect(celdas(nuevo)).toEqual(['1,200', '+1,200', '80', '3', '1']);
    expect(celdas(viejo)).toEqual(['98,000', '—', '4,100', '120', '300']);
    // Lo que TikTok no dio es «—», nunca 0.
    expect(celdas(sinCifras)).toEqual(['—', '—', '—', '—', '—']);
    expect(sinCifras.querySelector('.titulo')?.textContent).toBe('(sin título)');
    expect(nuevo.querySelector('.punto')).not.toBeNull();
    expect(nuevo.textContent).toContain('(publicado dentro del periodo)');
    expect(viejo.querySelector('.punto')).toBeNull();
    expect(el.querySelector('.sub')?.textContent).toContain('entre el 13/09/2026 y el 13/10/2026');
  });

  it('el enlace abre TikTok en otra pestaña sin referrer, con un nombre que dice qué vídeo', () => {
    const { el } = montar();
    const a = filas(el)[2].querySelector<HTMLAnchorElement>('a.ver')!;
    expect(a.getAttribute('href')).toBe('https://tiktok.example/@renaser_demo/video/1');
    expect(a.getAttribute('target')).toBe('_blank');
    expect(a.getAttribute('rel')).toBe('noopener noreferrer');
    expect(a.textContent?.replace(/\s+/g, ' ').trim()).toBe(
      'Ver en TikTok: El más visto (se abre en otra pestaña)',
    );
    // Sin enlace, sin botón.
    expect(filas(el)[1].querySelector('a.ver')).toBeNull();
  });

  it('la portada va sin referrer y, si no carga o no viene (copia), un marcador neutro', () => {
    const { f, el } = montar();
    const viejo = () => filas(el)[2];
    const img = viejo().querySelector('img.portada')!;
    expect(img.getAttribute('referrerpolicy')).toBe('no-referrer');
    expect(img.getAttribute('alt')).toBe('');
    img.dispatchEvent(new Event('error'));
    f.detectChanges();
    expect(viejo().querySelector('img')).toBeNull();
    expect(viejo().querySelector('.portada.marcador')).not.toBeNull();
    // El que no trae portada, marcador desde el principio.
    expect(filas(el)[0].querySelector('img')).toBeNull();
    expect(filas(el)[0].querySelector('.marcador')).not.toBeNull();
  });

  it('en pantallas estrechas hay una tarjeta por vídeo con las mismas cifras', () => {
    const { el } = montar();
    const tarjetas = [...el.querySelectorAll<HTMLElement>('.tarjetas li')];
    expect(tarjetas.map((t) => t.dataset['video'])).toEqual(['v-nuevo', 'v-sin-cifras', 'v-viejo']);
    const pares = [...tarjetas[0].querySelectorAll('.cifras div')].map((d) => [
      d.querySelector('dt')?.textContent?.trim(),
      d.querySelector('dd')?.textContent?.trim(),
    ]);
    expect(pares).toEqual([
      ['Vistas', '1,200'],
      ['Ganadas', '+1,200'],
      ['Me gusta', '80'],
      ['Comentarios', '3'],
      ['Compartidos', '1'],
    ]);
  });

  it('sin vídeos lo dice y no enseña el orden', () => {
    const { el } = montar(lista([]));
    expect(el.querySelector('.vacio')?.textContent).toContain('no tiene vídeos públicos');
    expect(el.querySelector('.orden')).toBeNull();
  });
});
