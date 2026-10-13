import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { Cifra, FichaFacebook, Motivo } from '../../core/redes/redes-api';
import {
  FichaFacebookVista,
  nombreDeEdad,
  nombreDePais,
  nombreDeReaccion,
  partesDelPublico,
  reaccionesPorTipo,
  tiempoPorEdadYSexo,
  tiempoPorPais,
} from './ficha-facebook';

const P = '20000000000000001';

const BASE = {
  red: 'FACEBOOK' as const,
  paginaId: P,
  paginaNombre: 'Página de prueba uno',
  publicadaEn: '2026-10-01T12:30:00Z',
  enlace: 'https://www.facebook.com/20000000000000001/posts/1',
  texto: 'Texto completo de la publicación',
  compartida: false,
  avisos: [],
  generadoEn: '2026-10-13T15:00:00Z',
  copia: false,
};

const FOTO: FichaFacebook = {
  ...BASE,
  id: `${P}_1`,
  tipo: 'FOTO',
  medios: [{ tipo: 'IMAGEN', url: 'https://cdn.prueba/1.jpg' }],
  resumen: {
    visualizaciones: { valor: 3000 },
    espectadores: { valor: 1200 },
    interacciones: { valor: 54 },
    clicsEnlace: {
      motivo: 'SIN_CONFIRMAR',
      detalle: 'su nombre en Meta todavía no se vio en una respuesta real',
    },
    clicsTotal: { valor: 0 },
  },
  publico: {
    seguidoresFrenteAOtros: {
      partes: [
        { clave: 'otros', valor: 1800 },
        { clave: 'seguidores', valor: 1200 },
      ],
    },
    organicoFrenteAAnuncios: { partes: [{ clave: 'organico', valor: 3000 }] },
  },
  interacciones: {
    reacciones: {
      partes: [
        { clave: 'like', valor: 40 },
        { clave: 'love', valor: 7 },
        { clave: 'nueva', valor: 2 },
      ],
    },
    comentarios: { valor: 5 },
    compartidos: { valor: 0 },
    guardados: { motivo: 'RED' },
    seguidores: { motivo: 'RED' },
  },
  reproduccion: null,
};

const VIDEO: FichaFacebook = {
  ...FOTO,
  id: `${P}_3`,
  tipo: 'VIDEO',
  medios: [{ tipo: 'VIDEO', miniatura: 'https://cdn.prueba/v.jpg' }],
  reproduccion: {
    tiempoMedio: { valor: 7350 },
    reproducciones3s: { valor: 640 },
    tiempoTotal: { valor: 200000 },
    tiempoPorEdadYSexo: {
      partes: [
        { clave: 'F.25-34', valor: 90000 },
        { clave: 'M.25-34', valor: 45000 },
        { clave: 'F.65+', valor: 4000 },
        { clave: 'F.18-24', valor: 30000 },
      ],
    },
    tiempoPorPais: {
      partes: [
        { clave: 'PE', valor: 150000 },
        { clave: 'CL', valor: 30000 },
      ],
    },
  },
};

const POCAS_PERSONAS: FichaFacebook = {
  ...VIDEO,
  id: `${P}_4`,
  reproduccion: {
    ...VIDEO.reproduccion,
    tiempoPorEdadYSexo: { motivo: 'MINIMO_PERSONAS' },
    tiempoPorPais: { motivo: 'MINIMO_PERSONAS' },
  },
};

const todas = (motivo: Motivo): Cifra => ({ motivo });

const COMPARTIDA: FichaFacebook = {
  ...BASE,
  id: `${P}_5`,
  tipo: 'OTRO',
  compartida: true,
  avisos: ['COMPARTIDA'],
  medios: [],
  resumen: {
    visualizaciones: todas('COMPARTIDA'),
    espectadores: todas('COMPARTIDA'),
    interacciones: todas('COMPARTIDA'),
    clicsEnlace: todas('COMPARTIDA'),
    clicsTotal: todas('COMPARTIDA'),
  },
  publico: {
    seguidoresFrenteAOtros: { motivo: 'COMPARTIDA' },
    organicoFrenteAAnuncios: { motivo: 'COMPARTIDA' },
  },
  interacciones: {
    reacciones: { motivo: 'COMPARTIDA' },
    comentarios: todas('COMPARTIDA'),
    compartidos: todas('COMPARTIDA'),
    guardados: todas('RED'),
    seguidores: todas('RED'),
  },
  reproduccion: null,
};

const SIN_PERMISO: FichaFacebook = {
  ...BASE,
  id: `${P}_6`,
  tipo: 'FOTO',
  avisos: ['SIN_PERMISO_ESTADISTICAS'],
  medios: [{ tipo: 'IMAGEN', url: 'https://cdn.prueba/6.jpg' }],
  resumen: {
    visualizaciones: { motivo: 'PERMISO', detalle: 'falta la tarea «Estadísticas» en la página' },
    espectadores: todas('PERMISO'),
    interacciones: todas('PERMISO'),
    clicsEnlace: todas('PERMISO'),
    clicsTotal: todas('PERMISO'),
  },
  publico: {
    seguidoresFrenteAOtros: { motivo: 'PERMISO' },
    organicoFrenteAAnuncios: { motivo: 'PERMISO' },
  },
  interacciones: {
    reacciones: { motivo: 'PERMISO' },
    comentarios: todas('PERMISO'),
    compartidos: todas('PERMISO'),
    guardados: todas('RED'),
    seguidores: todas('RED'),
  },
  reproduccion: null,
};

@Component({
  imports: [FichaFacebookVista],
  template: `<app-ficha-facebook [ficha]="ficha()" />`,
})
class Anfitrion {
  readonly ficha = signal<FichaFacebook>(FOTO);
}

/** La ficha de Facebook (specs/008, T039). */
describe('FichaFacebookVista', () => {
  function montar(ficha: FichaFacebook) {
    const f = TestBed.createComponent(Anfitrion);
    f.componentInstance.ficha.set(ficha);
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    const limpio = (s: string | null | undefined) => (s ?? '').replace(/\s+/g, ' ').trim();
    /** Lo que dice una fila de una lista `<dl>`, por un atributo: «etiqueta: valor». */
    const dato = (selector: string) => {
      const d = el.querySelector(selector);
      return d
        ? `${limpio(d.querySelector('dt')?.textContent)}: ${limpio(d.querySelector('dd')?.textContent)}`
        : null;
    };
    const cifra = (clave: string) => dato(`[data-clave="${clave}"]`);
    const nota = (desglose: string) =>
      limpio(el.querySelector(`[data-desglose="${desglose}"]`)?.textContent) || null;
    const titulos = () => [...el.querySelectorAll('h3')].map((h) => h.textContent?.trim());
    return { f, el, cifra, dato, nota, titulos, limpio };
  }

  it('una foto: resumen, público, interacciones y vista previa, sin reproducción', () => {
    const { el, cifra, titulos } = montar(FOTO);
    expect(titulos()).toEqual(['Resumen', 'Público', 'Interacciones', 'Vista previa']);
    expect(cifra('visualizaciones')).toBe('Visualizaciones: 3,000');
    expect(cifra('espectadores')).toBe('Espectadores: 1,200');
    // El 0 que Meta dio es 0.
    expect(cifra('clicsTotal')).toBe('Clics: 0');
    expect(cifra('tiempoMedio')).toBeNull();
    expect(el.querySelector('table')).toBeNull();
    expect(el.querySelector('a')?.textContent).toContain('Ver publicación en Facebook');
    expect(el.querySelector('a')?.getAttribute('href')).toBe(FOTO.enlace);
  });

  it('interacciones dice que es una suma, y los clics en el enlace salen «No disponible por ahora»', () => {
    const { cifra } = montar(FOTO);
    expect(cifra('interacciones')).toBe(
      'Interacciones: 54 Suma de reacciones, comentarios y compartidos',
    );
    expect(cifra('clicsEnlace')).toBe(
      'Clics en el enlace: No disponible por ahora (su nombre en Meta todavía no se vio en una respuesta real)',
    );
  });

  it('guardados y seguidores: «No disponible en Facebook» (FR-021)', () => {
    const { el, cifra } = montar(FOTO);
    expect(cifra('guardados')).toBe('Veces que se guardó: No disponible en Facebook');
    expect(cifra('seguidores')).toBe('Seguidores ganados: No disponible en Facebook');
    expect(el.querySelector('[data-clave="guardados"]')?.classList).toContain('nd');
  });

  it('las reacciones: el total y cada tipo con su nombre; compartidos 0 es 0', () => {
    const { el, cifra, limpio } = montar(FOTO);
    expect(cifra('reacciones')).toBe('Reacciones: 49');
    expect(cifra('comentarios')).toBe('Comentarios: 5');
    expect(cifra('compartidos')).toBe('Veces que se compartió: 0');
    const tipos = [...el.querySelectorAll('[data-reaccion]')].map(
      (d) =>
        `${limpio(d.querySelector('dt')?.textContent)} ${limpio(d.querySelector('dd')?.textContent)}`,
    );
    expect(tipos).toEqual(['Me gusta 40', 'Me encanta 7', 'nueva 2']);
  });

  it('el público: seguidores frente a otros con su parte, y la que Meta no dio sale «—», sin porcentaje', () => {
    const { el, dato } = montar(FOTO);
    expect(dato('[data-parte="seguidores"]')).toBe('De seguidores de la página: 1,200 · 40%');
    expect(dato('[data-parte="otros"]')).toBe('De otras personas: 1,800 · 60%');
    expect(dato('[data-parte="organico"]')).toBe('Orgánicas: 3,000');
    expect(dato('[data-parte="anuncios"]')).toBe('De anuncios: —');
    // Las barras acompañan al texto y no se anuncian.
    const barras = [...el.querySelectorAll<HTMLElement>('.barra')];
    expect(barras).toHaveLength(2);
    expect(barras.every((b) => b.getAttribute('aria-hidden') === 'true')).toBe(true);
    expect((barras[0].firstElementChild as HTMLElement).style.width).toBe('40%');
  });

  it('un video: la reproducción en segundos o minutos, y el tiempo visto por edad y sexo en una tabla de texto', () => {
    const { el, cifra, dato, titulos, limpio } = montar(VIDEO);
    expect(titulos()).toEqual([
      'Resumen',
      'Público',
      'Interacciones',
      'Reproducción',
      'Vista previa',
    ]);
    expect(cifra('tiempoMedio')).toBe('Tiempo medio visto: 7.4 s');
    expect(cifra('reproducciones3s')).toBe('Reproducciones de 3 segundos o más: 640');
    expect(cifra('tiempoTotal')).toBe('Tiempo total visto: 3 min 20 s');
    // FR-022: es tiempo visto, no visualizaciones.
    expect(limpio(el.querySelector('.tiempo-visto')?.textContent)).toContain(
      'el tiempo que la vieron, no las visualizaciones',
    );
    const tabla = el.querySelector('table')!;
    expect(tabla.getAttribute('aria-labelledby')).toBe(
      [...el.querySelectorAll('h4')].find((h) => h.textContent === 'Tiempo visto por edad y sexo')
        ?.id,
    );
    expect([...tabla.querySelectorAll('thead th')].map((th) => limpio(th.textContent))).toEqual([
      'Edad',
      'Mujeres',
      'Hombres',
    ]);
    const filas = [...tabla.querySelectorAll('tbody tr')].map((tr) =>
      [...tr.children].map((c) => limpio(c.textContent)),
    );
    expect(filas).toEqual([
      ['18 a 24', '30 s', '—'],
      ['25 a 34', '1 min 30 s', '45 s'],
      ['65 o más', '4 s', '—'],
    ]);
    expect(tabla.querySelectorAll('tbody th[scope="row"]')).toHaveLength(3);
    expect(dato('[data-pais="PE"]')).toBe('Perú: 2 min 30 s');
    expect(dato('[data-pais="CL"]')).toBe('Chile: 30 s');
    expect(el.querySelector('img')?.getAttribute('src')).toBe('https://cdn.prueba/v.jpg');
  });

  it('un video con menos de 100 personas: el desglose dice que Meta solo lo da desde 100', () => {
    const { el, nota, cifra } = montar(POCAS_PERSONAS);
    expect(el.querySelector('table')).toBeNull();
    expect(nota('edad')).toBe('Meta solo lo da desde 100 personas');
    expect(nota('pais')).toBe('Meta solo lo da desde 100 personas');
    expect(cifra('tiempoMedio')).toBe('Tiempo medio visto: 7.4 s');
  });

  it('una compartida de otra página: dice que Meta no da sus cifras, en vez de ceros (FR-023)', () => {
    const { el, cifra, nota, limpio } = montar(COMPARTIDA);
    expect(limpio(el.querySelector('.avisos-ficha')?.textContent)).toBe(
      'Es una publicación compartida de otra página: Meta no da sus cifras.',
    );
    expect(cifra('visualizaciones')).toBe(
      'Visualizaciones: Meta no da cifras de publicaciones compartidas',
    );
    expect(cifra('reacciones')).toBe('Reacciones: Meta no da cifras de publicaciones compartidas');
    expect(nota('seguidores')).toBe('Meta no da cifras de publicaciones compartidas');
    expect(nota('reacciones')).toBe('Meta no da cifras de publicaciones compartidas');
    const valores = [...el.querySelectorAll('.valor')].map((v) => v.textContent?.trim());
    expect(valores).not.toContain('0');
  });

  it('una compartida sin el aviso del servidor lo dice igual, una sola vez', () => {
    const { el } = montar({ ...COMPARTIDA, avisos: [] });
    expect(el.querySelectorAll('.avisos-ficha li')).toHaveLength(1);
  });

  it('una página sin permiso de estadísticas: el aviso, el motivo en cada cifra y la vista previa', () => {
    const { el, cifra, nota } = montar(SIN_PERMISO);
    expect(el.querySelector('.avisos-ficha')?.textContent).toContain(
      'Falta el permiso de estadísticas de esta página',
    );
    expect(cifra('visualizaciones')).toBe(
      'Visualizaciones: Falta un permiso (falta la tarea «Estadísticas» en la página)',
    );
    expect(cifra('espectadores')).toBe('Espectadores: Falta un permiso');
    expect(nota('anuncios')).toBe('Falta un permiso');
    expect(el.querySelector('img')?.getAttribute('src')).toBe('https://cdn.prueba/6.jpg');
  });

  it('ninguna cifra nula ni ausente sale como 0 (SC-002)', () => {
    const vacia: FichaFacebook = {
      ...FOTO,
      resumen: { visualizaciones: { valor: null as unknown as number } },
      publico: {},
      interacciones: {},
      reproduccion: { tiempoMedio: { valor: null as unknown as number } },
    };
    const { el, cifra, nota } = montar(vacia);
    expect(cifra('visualizaciones')).toBe('Visualizaciones: —');
    expect(cifra('espectadores')).toBe('Espectadores: —');
    expect(cifra('reacciones')).toBe('Reacciones: —');
    expect(cifra('compartidos')).toBe('Veces que se compartió: —');
    expect(cifra('tiempoMedio')).toBe('Tiempo medio visto: —');
    expect(nota('seguidores')).toBe('—');
    expect(nota('edad')).toBe('—');
    const valores = [...el.querySelectorAll('.valor, td')].map((v) => v.textContent?.trim());
    expect(valores).not.toContain('0');
    expect(valores).not.toContain('0 s');
  });

  it('dice una vez qué no da Meta por publicación (FR-006), sin gráficas', () => {
    const { el } = montar(VIDEO);
    expect(el.querySelectorAll('.fuera')).toHaveLength(1);
    expect(el.querySelector('.fuera')?.textContent).toContain('publicación de Facebook');
    expect(el.querySelector('.fuera')?.textContent).toContain('evolución de las cifras');
    expect(el.querySelector('canvas')).toBeNull();
    expect([...el.querySelectorAll('*')].some((n) => n.tagName.startsWith('APP-GRAFICO'))).toBe(
      false,
    );
  });
});

describe('partes de la ficha de Facebook', () => {
  it('las reacciones: sin partes y sin motivo, nadie reaccionó (un 0 de Meta); sin desglose, «—»', () => {
    const vacias = reaccionesPorTipo({ partes: [] });
    expect(vacias.total.texto).toBe('0');
    expect(vacias.nota).toBe('Nadie reaccionó todavía.');
    expect(reaccionesPorTipo(undefined).total.texto).toBe('—');
    expect(reaccionesPorTipo(undefined).nota).toBe('—');
    expect(reaccionesPorTipo({ motivo: 'FALLO_META', detalle: 'límite' }).nota).toBe(
      'Meta no la dio (límite)',
    );
    expect(['like', 'love', 'wow', 'haha', 'sorry', 'anger'].map(nombreDeReaccion)).toEqual([
      'Me gusta',
      'Me encanta',
      'Me asombra',
      'Me divierte',
      'Me entristece',
      'Me enoja',
    ]);
  });

  it('el público: una parte desconocida va al final con su nombre; total 0, sin porcentaje', () => {
    const esperadas = [
      { clave: 'seguidores', etiqueta: 'S' },
      { clave: 'otros', etiqueta: 'O' },
    ];
    expect(
      partesDelPublico(
        {
          partes: [
            { clave: 'seguidores', valor: 3 },
            { clave: 'otros', valor: 1 },
            { clave: 'raro', valor: 0 },
          ],
        },
        esperadas,
      ).filas.map((p) => [p.etiqueta, p.texto]),
    ).toEqual([
      ['S', '3 · 75%'],
      ['O', '1 · 25%'],
      ['raro', '0 · 0%'],
    ]);
    expect(
      partesDelPublico(
        {
          partes: [
            { clave: 'seguidores', valor: 0 },
            { clave: 'otros', valor: 0 },
          ],
        },
        esperadas,
      ).filas.map((p) => p.texto),
    ).toEqual(['0', '0']);
    expect(partesDelPublico({ partes: [] }, esperadas).nota).toBe(
      'Meta no registró visualizaciones.',
    );
  });

  it('edad y sexo: claves sin sexo van a «Sin especificar»; edades de menor a mayor', () => {
    const { tabla } = tiempoPorEdadYSexo({
      partes: [
        { clave: 'U.45-54', valor: 1000 },
        { clave: 'M.13-17', valor: 2000 },
        { clave: 'raro', valor: 3000 },
      ],
    });
    expect(tabla?.columnas.map((c) => c.etiqueta)).toEqual(['Hombres', 'Sin especificar']);
    expect(tabla?.filas.map((f) => [f.etiqueta, ...f.celdas])).toEqual([
      ['13 a 17', '2 s', '—'],
      ['45 a 54', '—', '1 s'],
      ['raro', '—', '3 s'],
    ]);
    expect(tiempoPorEdadYSexo({ partes: [] }).nota).toBe(
      'Meta no registró tiempo visto por edad y sexo.',
    );
    expect(nombreDeEdad('25-34')).toBe('25 a 34');
    expect(nombreDeEdad('65+')).toBe('65 o más');
  });

  it('país: los 10 primeros, de mayor a menor, y un código desconocido sale tal cual', () => {
    const partes = Array.from({ length: 12 }, (_, i) => ({ clave: `X${i}`, valor: i * 1000 }));
    const { filas } = tiempoPorPais({ partes: [...partes, { clave: 'PE', valor: 60000 }] });
    expect(filas).toHaveLength(10);
    expect(filas[0]).toMatchObject({ clave: 'PE', etiqueta: 'Perú', texto: '1 min', ancho: 100 });
    expect(nombreDePais('MX')).toBe('México');
    expect(nombreDePais('??')).toBe('??');
  });
});
