import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { FichaInstagram } from '../../core/redes/redes-api';
import { FichaInstagramVista, accionesDelPerfil, filaDeCifra } from './ficha-instagram';

const BASE = {
  red: 'INSTAGRAM' as const,
  igId: '10000000000000001',
  usuario: 'cuenta.prueba.uno',
  publicadaEn: '2026-10-01T12:30:00Z',
  enlace: 'https://www.instagram.com/p/X/',
  texto: 'Texto completo de la publicación',
  avisos: [],
  generadoEn: '2026-10-12T15:00:00Z',
  copia: false,
};

const POST: FichaInstagram = {
  ...BASE,
  id: 'uno-1',
  tipo: 'POST',
  medios: [{ tipo: 'IMAGEN', url: 'https://cdn.prueba/1.jpg' }],
  resumen: {
    visualizaciones: { valor: 3000, conPromocion: 4500 },
    alcance: { valor: 1200 },
    interacciones: { valor: 60 },
    toquesEnlaceBio: { valor: 0 },
    seguidores: { valor: 3 },
    vistasEnFacebook: { valor: 140 },
  },
  interacciones: {
    meGusta: { valor: 40 },
    comentarios: { valor: 5 },
    compartidos: { valor: 4 },
    guardados: { valor: 12 },
    reposts: { valor: 0 },
  },
  perfil: {
    visitas: { valor: 25 },
    acciones: {
      partes: [
        { clave: 'BIO_LINK_CLICKED', valor: 7 },
        { clave: 'text', valor: 2 },
        { clave: 'nueva_accion', valor: 1 },
      ],
    },
  },
  reproduccion: null,
};

const CARRUSEL: FichaInstagram = {
  ...POST,
  id: 'uno-2',
  tipo: 'CARRUSEL',
  medios: [
    { tipo: 'IMAGEN', url: 'https://cdn.prueba/a.jpg' },
    { tipo: 'IMAGEN', url: 'https://cdn.prueba/b.jpg' },
    { tipo: 'IMAGEN', url: 'https://cdn.prueba/c.jpg' },
  ],
  resumen: {
    ...POST.resumen,
    vistasEnFacebook: {
      motivo: 'SIN_DATO',
      detalle: 'Meta solo lo da si la publicación se publicó también en Facebook',
    },
  },
};

const REEL: FichaInstagram = {
  ...POST,
  id: 'uno-3',
  tipo: 'REEL',
  medios: [
    { tipo: 'VIDEO', url: 'https://cdn.prueba/r.mp4', miniatura: 'https://cdn.prueba/r.jpg' },
  ],
  resumen: {
    visualizaciones: { valor: 9000 },
    alcance: { valor: 5000 },
    interacciones: { valor: 300 },
    toquesEnlaceBio: { motivo: 'TIPO' },
    seguidores: { motivo: 'TIPO' },
    vistasEnFacebook: { valor: 800 },
  },
  perfil: { visitas: { motivo: 'TIPO' }, acciones: { motivo: 'TIPO' } },
  reproduccion: {
    tiempoMedio: { valor: 7350 },
    tiempoTotal: { valor: 200000 },
    saltadoEn3s: { valor: 83.3 },
  },
};

const OCULTOS: FichaInstagram = { ...POST, id: 'uno-4', avisos: ['ME_GUSTA_OCULTOS'] };

const ANTIGUA: FichaInstagram = {
  ...POST,
  id: 'uno-5',
  avisos: ['ANTIGUA_SIN_ESTADISTICAS'],
  resumen: {
    visualizaciones: { motivo: 'ANTIGUEDAD' },
    alcance: { motivo: 'ANTIGUEDAD' },
    interacciones: { motivo: 'ANTIGUEDAD' },
    toquesEnlaceBio: { motivo: 'ANTIGUEDAD' },
    seguidores: { motivo: 'ANTIGUEDAD' },
    vistasEnFacebook: { motivo: 'ANTIGUEDAD' },
  },
  interacciones: {
    meGusta: { valor: 15 },
    comentarios: { valor: 2 },
    compartidos: { motivo: 'ANTIGUEDAD' },
    guardados: { motivo: 'ANTIGUEDAD' },
    reposts: { motivo: 'ANTIGUEDAD' },
  },
  perfil: { visitas: { motivo: 'ANTIGUEDAD' }, acciones: { motivo: 'ANTIGUEDAD' } },
};

@Component({
  imports: [FichaInstagramVista],
  template: `<app-ficha-instagram [ficha]="ficha()" />`,
})
class Anfitrion {
  readonly ficha = signal<FichaInstagram>(POST);
}

/** La ficha de Instagram (specs/008, T023). */
describe('FichaInstagramVista', () => {
  function montar(ficha: FichaInstagram) {
    const f = TestBed.createComponent(Anfitrion);
    f.componentInstance.ficha.set(ficha);
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    const limpio = (s: string | null | undefined) => (s ?? '').replace(/\s+/g, ' ').trim();
    /** Lo que dice cada cifra, por su clave: «etiqueta: valor». */
    const dato = (clave: string) => {
      const d = el.querySelector(`[data-clave="${clave}"]`);
      return d
        ? `${limpio(d.querySelector('dt')?.textContent)}: ${limpio(d.querySelector('dd')?.textContent)}`
        : null;
    };
    const titulos = () => [...el.querySelectorAll('h3')].map((h) => h.textContent?.trim());
    return { f, el, dato, titulos, limpio };
  }

  it('un post: resumen, interacciones, perfil y vista previa, sin reproducción, en listas <dl>', () => {
    const { el, dato, titulos } = montar(POST);
    expect(titulos()).toEqual(['Resumen', 'Interacciones', 'Perfil', 'Vista previa']);
    expect(el.querySelectorAll('dl').length).toBeGreaterThanOrEqual(3);
    expect(dato('alcance')).toBe('Alcance (cuentas): 1,200');
    expect(dato('interacciones')).toBe('Interacciones: 60');
    expect(dato('seguidores')).toBe('Seguidores ganados: 3');
    expect(dato('vistasEnFacebook')).toBe('Visualizaciones en Facebook: 140');
    expect(dato('guardados')).toBe('Veces que se guardó: 12');
    expect(dato('visitas')).toBe('Visitas al perfil: 25');
    // El 0 que Meta dio es 0.
    expect(dato('toquesEnlaceBio')).toBe('Toques en el enlace de la bio: 0');
    expect(dato('reposts')).toBe('Reposts: 0');
    expect(dato('tiempoMedio')).toBeNull();
  });

  it('con promoción enseña los dos valores y dice cuál la incluye (FR-015)', () => {
    const { dato } = montar(POST);
    expect(dato('visualizaciones')).toBe(
      'Visualizaciones: 3,000 sin promoción · 4,500 con la promoción',
    );
    expect(dato('alcance')).not.toContain('promoción');
  });

  it('las acciones en el perfil por tipo, con sus nombres; una nueva, con la de Meta', () => {
    const { el, limpio } = montar(POST);
    const acciones = [...el.querySelectorAll('h4 + dl .dato')].map(
      (d) =>
        `${limpio(d.querySelector('dt')?.textContent)} ${limpio(d.querySelector('dd')?.textContent)}`,
    );
    expect(acciones).toEqual([
      'Tocar el enlace de la bio 7',
      'Mandar un mensaje 2',
      'nueva_accion 1',
    ]);
  });

  it('un carrusel: sus imágenes una a una y, si Meta no da las vistas en Facebook, el motivo', () => {
    const { el, dato } = montar(CARRUSEL);
    expect(el.querySelector('.posicion')?.textContent?.trim()).toBe('Imagen 1 de 3');
    expect(dato('vistasEnFacebook')).toBe(
      'Visualizaciones en Facebook: Meta no da este dato para esta publicación (Meta solo lo da si la publicación se publicó también en Facebook)',
    );
    expect(dato('tiempoMedio')).toBeNull();
  });

  it('un reel: la reproducción, y lo que Meta no da para su tipo dice «No disponible para este tipo»', () => {
    const { el, dato, titulos } = montar(REEL);
    expect(titulos()).toEqual([
      'Resumen',
      'Interacciones',
      'Perfil',
      'Reproducción',
      'Vista previa',
    ]);
    expect(dato('toquesEnlaceBio')).toBe(
      'Toques en el enlace de la bio: No disponible para este tipo',
    );
    expect(dato('seguidores')).toBe('Seguidores ganados: No disponible para este tipo');
    expect(dato('visitas')).toBe('Visitas al perfil: No disponible para este tipo');
    expect(el.querySelector('.nota-acciones')?.textContent?.trim()).toBe(
      'No disponible para este tipo',
    );
    expect(dato('vistasEnFacebook')).toBe('Visualizaciones en Facebook: 800');
    expect(dato('tiempoMedio')).toBe('Tiempo medio de visualización: 7.4 s');
    expect(dato('tiempoTotal')).toBe('Tiempo total reproducido: 3 min 20 s');
    expect(dato('saltadoEn3s')).toBe('Lo saltaron en los 3 primeros segundos: 83.3%');
    expect(el.querySelector('[data-clave="seguidores"]')?.classList).toContain('nd');
    expect(el.querySelector('img')?.getAttribute('src')).toBe('https://cdn.prueba/r.jpg');
  });

  it('me gusta ocultos: lo dice en una línea', () => {
    const { el } = montar(OCULTOS);
    expect(el.querySelector('.avisos-ficha')?.textContent).toContain('ocultó los me gusta');
  });

  it('la antigua: el aviso, los contadores que Meta todavía da y ninguna otra cifra', () => {
    const { el, dato } = montar(ANTIGUA);
    expect(el.querySelector('.avisos-ficha')?.textContent).toContain(
      'Meta ya no guarda las estadísticas',
    );
    expect(dato('meGusta')).toBe('Me gusta: 15');
    expect(dato('comentarios')).toBe('Comentarios: 2');
    expect(dato('alcance')).toBe('Alcance (cuentas): Meta ya no guarda sus estadísticas');
    expect(dato('visitas')).toBe('Visitas al perfil: Meta ya no guarda sus estadísticas');
  });

  it('ninguna cifra nula ni ausente sale como 0 (FR-005)', () => {
    const vacia: FichaInstagram = {
      ...POST,
      resumen: { visualizaciones: { valor: null as unknown as number } },
      interacciones: {},
      perfil: {},
    };
    const { el, dato } = montar(vacia);
    expect(dato('visualizaciones')).toBe('Visualizaciones: —');
    expect(dato('alcance')).toBe('Alcance (cuentas): —');
    expect(dato('meGusta')).toBe('Me gusta: —');
    expect(dato('visitas')).toBe('Visitas al perfil: —');
    const valores = [...el.querySelectorAll('.valor')].map((v) => v.textContent?.trim());
    expect(valores).not.toContain('0');
  });

  it('dice una vez qué no da Meta por publicación (FR-006), sin gráficas vacías', () => {
    const { el } = montar(POST);
    expect(el.querySelectorAll('.fuera')).toHaveLength(1);
    expect(el.querySelector('.fuera')?.textContent).toContain('público por edad, sexo y país');
    expect(el.querySelector('canvas')).toBeNull();
    expect([...el.querySelectorAll('*')].some((n) => n.tagName.startsWith('APP-GRAFICO'))).toBe(
      false,
    );
  });
});

describe('filas de la ficha', () => {
  it('la promoción solo si es distinta del orgánico', () => {
    expect(filaDeCifra('v', 'V', { valor: 10, conPromocion: 10 }).promocion).toBeUndefined();
    expect(filaDeCifra('v', 'V', { valor: 10, conPromocion: 12 }).promocion).toBe(
      '12 con la promoción',
    );
    expect(filaDeCifra('v', 'V', { motivo: 'FALLO_META', detalle: 'límite' })).toEqual({
      clave: 'v',
      etiqueta: 'V',
      texto: 'Meta no la dio (límite)',
      disponible: false,
    });
  });

  it('las acciones: sin partes y sin motivo, Meta no registró ninguna; sin desglose, «—»', () => {
    expect(accionesDelPerfil({ partes: [] }).nota).toBe(
      'Meta no registró ninguna acción en el perfil.',
    );
    expect(accionesDelPerfil(undefined).nota).toBe('—');
    expect(accionesDelPerfil({ motivo: 'FALLO_META', detalle: 'x' }).nota).toBe(
      'Meta no la dio (x)',
    );
  });
});
