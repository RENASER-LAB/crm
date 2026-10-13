import { describe, expect, it } from 'vitest';
import {
  blobADataUri,
  exportarPng,
  FUENTES,
  SinLetras,
  svgAutonomo,
  TOPE_FUENTES_MS,
  type Entorno,
  type ReglaFuente,
} from './exportar-png';
import { armarFlyer, armarFlyerConBloques, type ContenidoFlyer } from './plantilla';

const CONTENIDO: ContenidoFlyer = {
  antetitulo: 'Sesión privada',
  titular: 'Resuelves lo de todos',
  titular_acento: 'y lo tuyo espera',
  bajada: 'Una tarde para ti.',
  pregunta: '¿Cuándo pensaste en ti?',
  datos: [{ etiqueta: 'FECHA', valor: 'sábado 17 de octubre' }],
  puntos: ['Un plan'],
  accion: 'Reserva tu lugar',
};

function regla(familia: string, archivo: string, estilo = 'normal'): ReglaFuente {
  const url = `./media/${archivo}`;
  return {
    familia,
    url,
    base: 'http://localhost:4200/styles.css',
    cssText: `@font-face { font-family: "${familia}"; font-style: ${estilo}; src: url("${url}") format("woff2"); }`,
  };
}

const REGLAS: ReglaFuente[] = [
  regla('Instrument Serif', 'instrument-serif-latin-ext-400-normal-ABC.woff2'),
  regla('Instrument Serif', 'instrument-serif-latin-400-normal-DEF.woff2'),
  regla('Instrument Serif', 'instrument-serif-latin-400-italic-GHI.woff2', 'italic'),
  regla('Geist Variable', 'geist-latin-wght-normal-JKL.woff2'),
  regla('Geist Variable', 'geist-latin-ext-wght-normal-MNO.woff2'),
  regla('Playfair Display', 'playfair-display-latin-700-normal-PQR.woff2'),
  regla('Playfair Display', 'playfair-display-latin-ext-700-normal-STU.woff2'),
  regla('Otra Letra', 'otra.woff2'),
];

/** Un navegador de mentira que apunta lo que le piden. */
function entorno(cambios: Partial<Entorno> = {}) {
  const pedidas: {
    fuentes?: string[];
    tope?: number;
    leidas: string[];
    dibujado?: { svg: string; ancho: number; alto: number };
  } = {
    leidas: [],
  };
  const e: Entorno = {
    async esperarFuentes(fuentes, tope) {
      pedidas.fuentes = fuentes;
      pedidas.tope = tope;
      return true;
    },
    reglas: () => REGLAS,
    async leer(url) {
      pedidas.leidas.push(url);
      return new Blob([`bytes de ${url}`], { type: 'application/octet-stream' });
    },
    async rasterizar(svg, ancho, alto) {
      pedidas.dibujado = { svg, ancho, alto };
      return new Blob(['png'], { type: 'image/png' });
    },
    ...cambios,
  };
  return { e, pedidas };
}

describe('exportarPng', () => {
  it.each([
    ['vertical', 1080, 1350],
    ['cuadrado', 1080, 1080],
    ['historia', 1080, 1920],
  ] as const)('dibuja el %s en un lienzo de su tamaño exacto', async (formato, ancho, alto) => {
    const { e, pedidas } = entorno();
    const png = await exportarPng(
      armarFlyer(CONTENIDO, { nombre: 'RENASER' }, null, 'centro', formato),
      e,
    );
    expect(png.type).toBe('image/png');
    expect(pedidas.dibujado).toMatchObject({ ancho, alto });
  });

  it('espera las letras de los tres diseños, con un tope de 5 s', async () => {
    const { e, pedidas } = entorno();
    await exportarPng(armarFlyer(CONTENIDO, { nombre: 'RENASER' }), e);
    expect(pedidas.fuentes).toEqual(FUENTES);
    expect(pedidas.fuentes).toEqual([
      "400 16px 'Instrument Serif'",
      "italic 400 16px 'Instrument Serif'",
      "400 16px 'Geist Variable'",
      "700 16px 'Playfair Display'",
    ]);
    expect(pedidas.tope).toBe(TOPE_FUENTES_MS);
    expect(TOPE_FUENTES_MS).toBe(5000);
  });

  it('si las letras no cargan a tiempo, no descarga y lo dice', async () => {
    const { e, pedidas } = entorno({ esperarFuentes: async () => false });
    await expect(
      exportarPng(armarFlyer(CONTENIDO, { nombre: 'RENASER' }), e),
    ).rejects.toBeInstanceOf(SinLetras);
    await expect(exportarPng(armarFlyer(CONTENIDO, { nombre: 'RENASER' }), e)).rejects.toThrow(
      /no se descarga/,
    );
    expect(pedidas.dibujado).toBeUndefined();
  });

  it('si falta la regla de una letra, o no se puede leer, no descarga', async () => {
    const sinGeist = entorno({
      reglas: () => REGLAS.filter((r) => r.familia !== 'Geist Variable'),
    });
    await expect(
      exportarPng(armarFlyer(CONTENIDO, { nombre: 'RENASER' }), sinGeist.e),
    ).rejects.toThrow(/Geist Variable/);
    expect(sinGeist.pedidas.dibujado).toBeUndefined();

    const rota = entorno({
      leer: async () => {
        throw new Error('404');
      },
    });
    await expect(
      exportarPng(armarFlyer(CONTENIDO, { nombre: 'RENASER' }), rota.e),
    ).rejects.toBeInstanceOf(SinLetras);
  });
});

describe('svgAutonomo', () => {
  it('incrusta TODAS las reglas de cada familia que pide el SVG, y ninguna otra', async () => {
    const { e, pedidas } = entorno();
    const texto = await svgAutonomo(armarFlyer(CONTENIDO, { nombre: 'RENASER' }), e);
    const estilo = new DOMParser().parseFromString(texto, 'image/svg+xml').documentElement
      .firstElementChild;
    expect(estilo?.tagName).toBe('style');
    const css = estilo?.textContent ?? '';
    expect(css.match(/@font-face/g)).toHaveLength(5);
    expect(css).toContain('font-style: italic');
    expect(css).not.toContain('Otra Letra');
    // El editorial no usa la letra del dorado: no la lleva dentro.
    expect(css).not.toContain('Playfair Display');
    expect(css).not.toContain('./media/');
    expect(css).toContain('url("data:font/woff2;base64,');
    // Las URL se resuelven contra la hoja de estilos, que lleva el hash de la build.
    expect(pedidas.leidas).toContain(
      'http://localhost:4200/media/geist-latin-wght-normal-JKL.woff2',
    );
  });

  it('un SVG con la Playfair Display del dorado la lleva dentro, con todos sus subconjuntos (T058)', async () => {
    const { e, pedidas } = entorno();
    const svg =
      '<svg xmlns="http://www.w3.org/2000/svg" width="1080" height="1350">' +
      '<text font-family="\'Playfair Display\', Georgia, serif" font-weight="700">Titular</text></svg>';
    const texto = await svgAutonomo(svg, e);
    const css =
      new DOMParser().parseFromString(texto, 'image/svg+xml').documentElement.firstElementChild
        ?.textContent ?? '';
    expect(css.match(/@font-face/g)).toHaveLength(2);
    expect(css).toContain('Playfair Display');
    expect(css).not.toContain('Instrument Serif');
    expect(pedidas.leidas).toEqual([
      'http://localhost:4200/media/playfair-display-latin-700-normal-PQR.woff2',
      'http://localhost:4200/media/playfair-display-latin-ext-700-normal-STU.woff2',
    ]);

    const sinPlayfair = entorno({
      reglas: () => REGLAS.filter((r) => r.familia !== 'Playfair Display'),
    });
    await expect(svgAutonomo(svg, sinPlayfair.e)).rejects.toThrow(/Playfair Display/);
  });

  it('una imagen que no es data: se lee y se incrusta; una data: se deja como está', async () => {
    const { e, pedidas } = entorno();
    const conUrl = await svgAutonomo(
      armarFlyer(
        CONTENIDO,
        { nombre: 'RENASER' },
        'http://localhost:4200/api/admin/campanas/c1/flyer/foto',
      ),
      e,
    );
    expect(conUrl).toMatch(/<image[^>]+href="data:/);
    expect(pedidas.leidas).toContain('http://localhost:4200/api/admin/campanas/c1/flyer/foto');

    const otra = entorno();
    await svgAutonomo(
      armarFlyer(CONTENIDO, { nombre: 'RENASER' }, 'data:image/png;base64,AAAA'),
      otra.e,
    );
    expect(otra.pedidas.leidas.some((u) => u.includes('flyer/foto'))).toBe(false);
  });
});

describe('el PNG con la maquetación (specs/005, T025)', () => {
  /** El SVG sin el <style> de las letras que añade `svgAutonomo`, para compararlo con el del lienzo. */
  const sinEstilo = (texto: string) => {
    const raiz = new DOMParser().parseFromString(texto, 'image/svg+xml').documentElement;
    raiz.querySelector('style')?.remove();
    return new XMLSerializer().serializeToString(raiz);
  };
  const reserializar = (texto: string) =>
    new XMLSerializer().serializeToString(
      new DOMParser().parseFromString(texto, 'image/svg+xml').documentElement,
    );

  it('dibuja el mismo SVG que el lienzo, con los bloques movidos y las letras cambiadas dentro', async () => {
    const lienzo = armarFlyerConBloques(
      CONTENIDO,
      { nombre: 'RENASER' },
      'data:image/png;base64,AAAA',
      'centro',
      'historia',
      'editorial',
      {
        bloques: {
          titular: { x: 96, y: 300, escala: 1.2, letra: 'PLAYFAIR', colores: ['#e0b85a'] },
          foto: { x: 0, y: 0, ancho: 540, alto: 1920 },
        },
        fondo: '#101010',
      },
    ).svg;
    const { e, pedidas } = entorno();
    await exportarPng(lienzo, e);

    const dibujado = pedidas.dibujado!.svg;
    expect(pedidas.dibujado).toMatchObject({ ancho: 1080, alto: 1920 });
    // Lo mismo que el lienzo, byte a byte una vez quitadas las letras incrustadas (FR-122, SC-103).
    expect(sinEstilo(dibujado)).toBe(reserializar(lienzo));
    expect(dibujado).toMatch(
      /<g data-bloque="titular" transform="translate\(96 300\) scale\(1\.2\) /,
    );
    expect(dibujado).toContain('width="540" height="1920"');

    // El editorial no usa Playfair: con la letra cambiada, se incrusta con todos sus subconjuntos.
    const css =
      new DOMParser().parseFromString(dibujado, 'image/svg+xml').documentElement.firstElementChild
        ?.textContent ?? '';
    expect(css).toContain('Playfair Display');
    expect(pedidas.leidas).toContain(
      'http://localhost:4200/media/playfair-display-latin-700-normal-PQR.woff2',
    );
    expect(pedidas.leidas).toContain(
      'http://localhost:4200/media/playfair-display-latin-ext-700-normal-STU.woff2',
    );
    // Y siguen las que el diseño ya pedía.
    expect(css).toContain('Instrument Serif');
    expect(css).toContain('Geist Variable');
  });

  it('sin maquetación, el PNG es el de siempre: sin bloques ni letras de más', async () => {
    const { e, pedidas } = entorno();
    await exportarPng(
      armarFlyerConBloques(CONTENIDO, { nombre: 'RENASER' }, null, 'centro', 'vertical').svg,
      e,
    );
    expect(pedidas.dibujado!.svg).not.toContain('data-bloque');
    expect(pedidas.leidas.some((u) => u.includes('playfair'))).toBe(false);
  });
});

describe('blobADataUri', () => {
  it('convierte un Blob en data:, con el tipo que se pida', async () => {
    const blob = new Blob(['hola'], { type: 'image/png' });
    expect(await blobADataUri(blob)).toBe('data:image/png;base64,aG9sYQ==');
    expect(await blobADataUri(blob, 'font/woff2')).toBe('data:font/woff2;base64,aG9sYQ==');
  });
});
