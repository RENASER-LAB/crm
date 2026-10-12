import { describe, expect, it } from 'vitest';
import type { Contenido, FlyerVista } from '../../../core/api/models';
import { IDS_BLOQUE, type IdBloque, type MaquetacionFormato } from './maquetacion';
import { PALETA_RENASER, PALETAS } from './paleta';
import {
  componerVersion,
  componerVersionConBloques,
  contenidoParaPlantilla,
  imagenDelFlyer,
  marcaParaPlantilla,
} from './para-plantilla';
import {
  armarFlyer,
  armarFlyerConBloques,
  type ContenidoFlyer,
  type DisenoFlyer,
  type FormatoFlyer,
  type MarcaFlyer,
} from './plantilla';
import { PLAYFAIR, SANS, SERIF } from './svg-flyer';

/**
 * La plantilla con la maquetación (specs/005, T021 a T025, research R2): sin ella, el SVG de la 003;
 * con ella, cada bloque en su `<g data-bloque>`, movido, escalado y pintado con sus colores y su letra.
 */

/** Todo lleno, como en `plantilla-congelada.spec.ts`. Es un contenido de prueba, no real. */
const LLENO: ContenidoFlyer = {
  antetitulo: 'Sesión privada',
  titular: 'Resuelves lo de todos',
  titular_acento: 'y lo tuyo sigue esperando',
  bajada: 'Una tarde para mirar tus prioridades con calma, pensada para quien siempre va primero.',
  pregunta: '¿Cuándo fue la última vez que pensaste en ti?',
  etiquetas: ['MENTE', 'EMOCIÓN', 'RUMBO', 'CALMA'],
  datos: [
    { etiqueta: 'FECHA', valor: 'sábado 17 de octubre' },
    { etiqueta: 'HORA', valor: '5:00 p. m.' },
    { etiqueta: 'SEDE', valor: 'Auditorio Umacollo' },
  ],
  puntos: ['Tus tres prioridades, claras y por escrito'],
  accion: 'Reserva tu lugar',
  pie: 'Escríbenos por WhatsApp',
  nota_margen: 'Lo que nadie te pregunta',
};

/** Un titular que no cabe entero: cada diseño suelta sus bloques opcionales. */
const LARGO: ContenidoFlyer = {
  ...LLENO,
  titular: 'Resuelves lo de todos los días con tus clientes y tu familia',
  titular_acento: 'y lo tuyo sigue esperando que llegue su momento de verdad',
};

const MARCA: MarcaFlyer = {
  nombre: 'RENASER',
  lugar: 'Arequipa',
  ponente: 'Ana Torres',
  programa: 'Sistema de alto rendimiento',
  rol: 'Arquitecta de empresarios y creadores',
  cupos: 30,
  modalidad: 'PRESENCIAL',
};

const FOTO = 'data:image/png;base64,iVBORw0KGgo=';
const DISENOS: DisenoFlyer[] = ['editorial', 'dorado', 'claro', 'retrato'];
const FORMATOS: FormatoFlyer[] = ['vertical', 'cuadrado', 'historia'];
const VACIA: MaquetacionFormato = { bloques: {}, fondo: null };

const CASOS = DISENOS.flatMap((diseno) =>
  FORMATOS.flatMap((formato) => [
    { diseno, formato, foto: null as string | null, conFoto: 'sin foto' },
    { diseno, formato, foto: FOTO as string | null, conFoto: 'con foto' },
  ]),
);

/** Los `id` llevan un sufijo que cambia en cada llamada (`conIdsPropios`): se quita. */
const sinSufijos = (texto: string) =>
  texto.replace(/(id="|url\(#)([a-zA-Z-]+?)-[0-9a-z]+([")])/g, '$1$2$3');

function raiz(texto: string): Element {
  return new DOMParser().parseFromString(texto, 'image/svg+xml').documentElement;
}

/**
 * Lo que se pinta, sin los grupos de la maquetación: cada elemento con sus atributos y su texto
 * propio, ordenado. Si dos SVG dan lo mismo, pintan lo mismo aunque uno vaya agrupado.
 */
function piezas(texto: string): string[] {
  return Array.from(raiz(sinSufijos(texto)).querySelectorAll('*'))
    .filter((el) => !el.hasAttribute('data-bloque'))
    .map((el) => {
      const atributos = Array.from(el.attributes)
        .map((a) => `${a.name}=${a.value}`)
        .sort()
        .join(' ');
      const propio = Array.from(el.childNodes)
        .filter((n) => n.nodeType === 3)
        .map((n) => n.textContent ?? '')
        .join('')
        .trim();
      return `${el.tagName} ${atributos} ${propio}`;
    })
    .sort();
}

const grupo = (texto: string, id: IdBloque) => raiz(texto).querySelector(`g[data-bloque="${id}"]`);
const textosDe = (texto: string, id: IdBloque) =>
  Array.from(grupo(texto, id)?.querySelectorAll('text') ?? []);

function armar(
  diseno: DisenoFlyer,
  maq: MaquetacionFormato | null,
  a: { c?: ContenidoFlyer; marca?: MarcaFlyer; foto?: string | null; formato?: FormatoFlyer } = {},
) {
  return armarFlyerConBloques(
    a.c ?? LLENO,
    a.marca ?? MARCA,
    a.foto === undefined ? FOTO : a.foto,
    'centro',
    a.formato ?? 'vertical',
    diseno,
    maq,
  );
}

describe('armarFlyerConBloques sin maquetación: el SVG de la 003 (T021, T025)', () => {
  it.each(CASOS)('$diseno $formato $conFoto: igual a armarFlyer', ({ diseno, formato, foto }) => {
    const con = armarFlyerConBloques(LLENO, MARCA, foto, 'centro', formato, diseno, null);
    expect(sinSufijos(con.svg)).toBe(
      sinSufijos(armarFlyer(LLENO, MARCA, foto, 'centro', formato, diseno)),
    );
    expect(con.svg).not.toContain('data-bloque');
    // Aun sin maquetación, dice qué bloques pintó y dónde.
    expect(con.bloques.length).toBeGreaterThan(5);
  });
});

describe('armarFlyerConBloques con una maquetación vacía: el mismo dibujo, agrupado (T021–T024)', () => {
  it.each(CASOS)('$diseno $formato $conFoto', ({ diseno, formato, foto }) => {
    const sin = armarFlyer(LLENO, MARCA, foto, 'centro', formato, diseno);
    const con = armarFlyerConBloques(LLENO, MARCA, foto, 'centro', formato, diseno, VACIA);
    expect(piezas(con.svg)).toEqual(piezas(sin));

    const grupos = Array.from(raiz(con.svg).querySelectorAll('g[data-bloque]'));
    // Un grupo por bloque pintado, en el orden en que se pintan, colgando del <svg>.
    expect(grupos.map((g) => g.getAttribute('data-bloque'))).toEqual(con.bloques.map((b) => b.id));
    for (const g of grupos) {
      expect(g.parentElement?.tagName).toBe('svg');
      expect(g.hasAttribute('transform')).toBe(false);
      // `data-bloque` y no `id`: `conIdsPropios` le pondría un sufijo.
      expect(g.hasAttribute('id')).toBe(false);
    }
    for (const b of con.bloques) {
      expect(IDS_BLOQUE).toContain(b.id);
      expect(b.final).toEqual(b.inicial);
      expect(b.inicial.ancho).toBeGreaterThan(0);
      expect(b.inicial.alto).toBeGreaterThan(0);
    }
  });
});

describe('los bloques de cada diseño (T021–T024)', () => {
  it.each([
    [
      'editorial',
      [
        'foto',
        'antetitulo',
        'etiquetas',
        'titular',
        'bajada',
        'pregunta',
        'datos',
        'marca',
        'ponente',
        'puntos',
        'boton',
        'nota',
        'pie',
      ],
    ],
    [
      'dorado',
      ['foto', 'marca', 'etiquetas', 'titular', 'bajada', 'tarjeta', 'ponente', 'boton', 'nota'],
    ],
    ['claro', ['foto', 'marca', 'titular', 'pregunta', 'programa', 'bajada', 'datos', 'boton']],
    ['retrato', ['foto', 'marca', 'titular', 'bajada', 'programa', 'datos', 'boton']],
  ] as const)('%s pinta %j', (diseno, ids) => {
    const { bloques, quitados } = armar(diseno, VACIA);
    expect(bloques.map((b) => b.id)).toEqual(ids);
    expect(quitados).toEqual([]);
  });

  it('cada bloque dice con qué colores se pintó, uno por papel, y la talla de su texto', () => {
    const { bloques } = armar('dorado', VACIA);
    const de = (id: IdBloque) => bloques.find((b) => b.id === id)!;
    expect(de('titular').colores).toEqual([
      PALETAS.dorado.tinta,
      'url(#dorado-oro)',
      PALETAS.dorado.detalle,
    ]);
    expect(de('boton').colores).toEqual(['url(#dorado-boton)', PALETAS.dorado.sobreAcento]);
    expect(de('tarjeta').colores).toHaveLength(4);
    expect(de('foto').colores).toEqual([]);
    expect(de('foto').talla).toBeNull();
    expect(de('ponente').talla).toBe(52);
  });

  it('en el claro sin pregunta, la bajada sube y el primer punto queda bajo el programa', () => {
    const { bloques } = armar('claro', VACIA, { c: { ...LLENO, pregunta: null } });
    expect(bloques.map((b) => b.id)).toEqual([
      'foto',
      'marca',
      'titular',
      'bajada',
      'programa',
      'puntos',
      'datos',
      'boton',
    ]);
  });

  it('una clave que el diseño no tiene se ignora al pintar', () => {
    const { svg, bloques } = armar('claro', {
      bloques: { tarjeta: { x: 5, y: 5 }, ponente: { escala: 2 } },
      fondo: null,
    });
    expect(svg).not.toContain('data-bloque="tarjeta"');
    expect(svg).not.toContain('data-bloque="ponente"');
    expect(bloques.every((b) => b.final === b.inicial || b.id === 'foto')).toBe(true);
  });
});

describe('un bloque movido, escalado y pintado (T021)', () => {
  const MOVIDO: MaquetacionFormato = {
    bloques: {
      titular: { x: 120, y: 520, escala: 1.5, colores: ['#FF0000', '#00ff00'], letra: 'PLAYFAIR' },
    },
    fondo: null,
  };

  it('el titular lleva su transform desde la caja de partida, y su caja final', () => {
    const { svg, bloques } = armar('editorial', MOVIDO);
    const titular = bloques.find((b) => b.id === 'titular')!;
    const { x, y, ancho, alto } = titular.inicial;
    expect(grupo(svg, 'titular')?.getAttribute('transform')).toBe(
      `translate(120 520) scale(1.5) translate(${-x} ${-y})`,
    );
    expect(titular.final).toEqual({
      x: 120,
      y: 520,
      ancho: Math.round(ancho * 1.5 * 10) / 10,
      alto: Math.round(alto * 1.5 * 10) / 10,
    });
  });

  it('pinta cada mitad con su color y todo el titular con la letra elegida', () => {
    const { svg } = armar('editorial', MOVIDO);
    const textos = textosDe(svg, 'titular');
    const fills = new Set(textos.map((t) => t.getAttribute('fill')));
    expect(fills).toEqual(new Set(['#ff0000', '#00ff00']));
    expect(textos.every((t) => t.getAttribute('font-family') === PLAYFAIR)).toBe(true);
    // Mueve solo el titular: lo demás sale igual que sin maquetación.
    expect(grupo(svg, 'bajada')?.hasAttribute('transform')).toBe(false);
    expect(textosDe(svg, 'bajada').every((t) => t.getAttribute('font-family') === SANS)).toBe(true);
    expect(raiz(svg).querySelectorAll(`text[font-family="${PLAYFAIR}"]`)).toHaveLength(
      textos.length,
    );
  });

  it('las líneas del titular no cambian: la escala es el tamaño de letra (research R1)', () => {
    const sin = armar('editorial', VACIA).svg;
    const con = armar('editorial', MOVIDO).svg;
    expect(textosDe(con, 'titular').map((t) => t.textContent)).toEqual(
      textosDe(sin, 'titular').map((t) => t.textContent),
    );
    expect(textosDe(con, 'titular').map((t) => t.getAttribute('font-size'))).toEqual(
      textosDe(sin, 'titular').map((t) => t.getAttribute('font-size')),
    );
  });

  it.each(DISENOS)('%s: el titular movido conserva el dibujo de los demás bloques', (diseno) => {
    const sin = armar(diseno, VACIA);
    const con = armar(diseno, MOVIDO);
    for (const b of sin.bloques.filter((b) => b.id !== 'titular')) {
      expect(con.bloques.find((o) => o.id === b.id)).toEqual(b);
    }
  });

  it('el oro con degradado del dorado pasa a liso solo en el papel cambiado (T022)', () => {
    const soloA = armar('dorado', {
      bloques: { titular: { colores: ['#123456'] } },
      fondo: null,
    }).svg;
    const fillsA = textosDe(soloA, 'titular').map((t) => t.getAttribute('fill'));
    expect(fillsA).toContain('#123456');
    expect(fillsA.some((f) => f?.startsWith('url(#dorado-oro'))).toBe(true);

    const ambas = armar('dorado', {
      bloques: { titular: { colores: ['#123456', '#abcdef'] }, boton: { colores: ['#00AA00'] } },
      fondo: null,
    }).svg;
    expect(grupo(ambas, 'titular')?.innerHTML).not.toContain('url(#');
    expect(grupo(ambas, 'boton')?.querySelector('rect')?.getAttribute('fill')).toBe('#00aa00');
  });

  it('los iconos del dorado siguen siendo <g transform> dentro de la tarjeta (T022)', () => {
    const { svg } = armar('dorado', VACIA);
    const iconos = grupo(svg, 'tarjeta')?.querySelectorAll(':scope > g[transform]');
    expect(iconos?.length).toBe(4);
  });

  it('la letra de un bloque del claro y del retrato cambia solo ese bloque (T023, T024)', () => {
    for (const diseno of ['claro', 'retrato'] as const) {
      const { svg } = armar(diseno, {
        bloques: { datos: { letra: 'INSTRUMENT_SERIF', colores: ['#010203'] } },
        fondo: null,
      });
      const datos = textosDe(svg, 'datos');
      expect(datos.length).toBeGreaterThan(0);
      expect(datos.every((t) => t.getAttribute('font-family') === SERIF)).toBe(true);
      expect(datos.every((t) => t.getAttribute('fill') === '#010203')).toBe(true);
      expect(textosDe(svg, 'boton').every((t) => t.getAttribute('font-family') === SANS)).toBe(
        true,
      );
    }
  });

  it('el fondo cambiado pinta el fondo y el velo, y no deja el del diseño', () => {
    const editorial = armar('editorial', { bloques: {}, fondo: '#FFFFFF' }).svg;
    expect(editorial).toContain('<rect width="1080" height="1350" fill="#ffffff"/>');
    expect(editorial).toContain('stop-color="#ffffff"');
    expect(editorial).not.toContain(PALETA_RENASER.fondo);
    const dorado = armar('dorado', { bloques: {}, fondo: '#FFFFFF' }).svg;
    expect(dorado).not.toContain(PALETAS.dorado.fondo);
  });
});

describe('la foto cambia su marco (T021, T024)', () => {
  it.each([
    ['editorial', 'lienzo', { x: 0, y: 0, ancho: 1080, alto: 1350 }],
    ['dorado', 'dorado-lienzo', { x: 0, y: 0, ancho: 1080, alto: 1350 }],
    ['claro', 'claro-lienzo', { x: 0, y: 0, ancho: 1080, alto: 1350 }],
    ['retrato', 'retrato-columna', { x: 0, y: 0, ancho: 368, alto: 1350 }],
  ] as const)(
    '%s: la imagen y su recorte van al marco nuevo, con el mismo encuadre',
    (diseno, recorte, inicial) => {
      const marco = { x: 540, y: 100, ancho: 500, alto: 700 };
      const sin = raiz(
        armarFlyerConBloques(LLENO, MARCA, FOTO, 'derecha', 'vertical', diseno, VACIA).svg,
      );
      const con = armarFlyerConBloques(LLENO, MARCA, FOTO, 'derecha', 'vertical', diseno, {
        bloques: { foto: marco },
        fondo: null,
      });
      const imagen = raiz(con.svg).querySelector('g[data-bloque="foto"] > image')!;
      expect(grupo(con.svg, 'foto')?.hasAttribute('transform')).toBe(false);
      expect([
        imagen.getAttribute('x'),
        imagen.getAttribute('y'),
        imagen.getAttribute('width'),
        imagen.getAttribute('height'),
      ]).toEqual(['540', '100', '500', '700']);
      expect(imagen.getAttribute('preserveAspectRatio')).toBe(
        sin.querySelector('image')?.getAttribute('preserveAspectRatio'),
      );
      const rect = raiz(sinSufijos(con.svg)).querySelector(`clipPath[id="${recorte}"] > rect`)!;
      expect(rect.getAttribute('width')).toBe('500');
      expect(rect.getAttribute('height')).toBe('700');
      const foto = con.bloques.find((b) => b.id === 'foto')!;
      expect(foto.inicial).toEqual(inicial);
      expect(foto.final).toEqual(marco);
    },
  );

  it('el retrato sin foto no pinta la columna, y su maquetación se conserva (T024)', () => {
    const maq: MaquetacionFormato = {
      bloques: { foto: { x: 10, ancho: 300, alto: 900 } },
      fondo: null,
    };
    const copia = structuredClone(maq);
    const { svg, bloques } = armar('retrato', maq, { foto: null });
    expect(svg).not.toContain('<image');
    expect(bloques.map((b) => b.id)).not.toContain('foto');
    expect(maq).toEqual(copia);
  });
});

describe('cortado y quitados (T021–T024)', () => {
  it('cortado cuando repartir puso «…»; no si cabe', () => {
    const largo = armar('editorial', VACIA, {
      c: {
        ...LLENO,
        bajada:
          'Una tarde entera para mirar tus prioridades con calma, sin prisa y sin culpa, pensada para quien siempre va primero y nunca se detiene a pensar en lo suyo.',
        accion: 'Reserva tu lugar en la sesión privada de esta semana',
      },
    }).bloques;
    expect(largo.find((b) => b.id === 'bajada')?.cortado).toBe(true);
    expect(largo.find((b) => b.id === 'boton')?.cortado).toBe(true);
    const corto = armar('editorial', VACIA).bloques;
    expect(corto.find((b) => b.id === 'bajada')?.cortado).toBe(false);
    expect(corto.find((b) => b.id === 'boton')?.cortado).toBe(false);
  });

  it.each([
    ['editorial', ['pregunta']],
    ['dorado', ['bajada', 'puntos']],
    ['claro', ['bajada', 'pregunta']],
    ['retrato', ['bajada', 'puntos']],
  ] as const)('%s: los bloques opcionales que el ajuste quitó van en quitados', (diseno, ids) => {
    const { svg, quitados, bloques } = armar(diseno, VACIA, {
      c: LARGO,
      foto: null,
      formato: 'cuadrado',
    });
    expect([...quitados].sort()).toEqual(ids);
    for (const id of quitados.filter((q) => q !== 'puntos')) {
      expect(svg).not.toContain(`data-bloque="${id}"`);
    }
    // El titular que no cabe ni a la menor talla sale cortado.
    if (diseno !== 'editorial') {
      expect(bloques.find((b) => b.id === 'titular')?.cortado).toBe(true);
    }
  });
});

describe('si cambian los días o quien da la sesión, el bloque conserva su sitio y su tamaño (FR-119)', () => {
  it('el editorial: los datos movidos siguen en su sitio con otros días', () => {
    const maq: MaquetacionFormato = {
      bloques: { datos: { x: 120, y: 900, escala: 1.2 } },
      fondo: null,
    };
    const otrosDias: ContenidoFlyer = {
      ...LLENO,
      datos: [
        { etiqueta: 'FECHA', valor: 'sábado 17 y domingo 18 de octubre' },
        ...LLENO.datos.slice(1),
      ],
    };
    const antes = armar('editorial', maq);
    const despues = armar('editorial', maq, { c: otrosDias });
    const datosAntes = antes.bloques.find((b) => b.id === 'datos')!;
    const datosDespues = despues.bloques.find((b) => b.id === 'datos')!;
    expect([datosDespues.final.x, datosDespues.final.y]).toEqual([120, 900]);
    expect([datosAntes.final.x, datosAntes.final.y]).toEqual([120, 900]);
    expect(grupo(despues.svg, 'datos')?.getAttribute('transform')).toMatch(
      /^translate\(120 900\) scale\(1\.2\) /,
    );
  });

  it('el dorado: quien da la sesión, movido, sigue en su sitio con otro nombre, y avisa si no cabe', () => {
    const maq: MaquetacionFormato = {
      bloques: { ponente: { x: 640, y: 300, escala: 0.8 } },
      fondo: null,
    };
    for (const [ponente, noCabe] of [
      ['Ana Torres', false],
      ['Rosa Quispe Mamani', true],
      ['María Fernanda de los Ángeles Quispe', true],
    ] as const) {
      const { svg, bloques } = armar('dorado', maq, { marca: { ...MARCA, ponente } });
      const b = bloques.find((x) => x.id === 'ponente')!;
      expect([b.final.x, b.final.y], ponente).toEqual([640, 300]);
      expect(grupo(svg, 'ponente')?.getAttribute('transform')).toMatch(
        /^translate\(640 300\) scale\(0\.8\) /,
      );
      // El nombre largo ya no cabe en una línea: sale con «…» y el bloque lo dice (T026 avisa).
      expect(b.cortado, ponente).toBe(noCabe);
    }
  });

  it('el claro: los datos movidos siguen en su sitio con otros días y otro ponente', () => {
    const maq: MaquetacionFormato = { bloques: { datos: { x: 300, y: 1000 } }, fondo: null };
    const uno = armar('claro', maq).bloques.find((b) => b.id === 'datos')!;
    const otro = armar('claro', maq, {
      c: { ...LLENO, datos: [{ etiqueta: 'FECHA', valor: 'viernes 16 de octubre' }] },
      marca: { ...MARCA, ponente: 'Beatriz Fernández' },
    }).bloques.find((b) => b.id === 'datos')!;
    expect([uno.final.x, uno.final.y]).toEqual([300, 1000]);
    expect([otro.final.x, otro.final.y]).toEqual([300, 1000]);
  });
});

describe('componerVersion pasa la maquetación (T025)', () => {
  const VISTA = {
    marca: { nombre: 'RENASER', firma: null },
    nombrePonente: 'Ana Torres',
    programa: 'Sistema de alto rendimiento',
    datos: [
      { etiqueta: 'FECHA', valor: 'sábado 17 de octubre' },
      { etiqueta: 'HORA', valor: '5:00 p. m.' },
      { etiqueta: 'SEDE', valor: 'Auditorio Umacollo' },
    ],
    foto: null,
    fondo: null,
  } as unknown as FlyerVista;
  const CONTENIDO: Contenido = {
    antetitulo: 'Sesión privada',
    titular: 'Resuelves lo de todos',
    titularAcento: 'y lo tuyo sigue esperando',
    bajada: 'Una tarde para ti.',
    puntos: ['Un plan'],
    accion: 'Reserva tu lugar',
  };
  const IMAGEN = { foto: null, fondo: null };

  it('sin maquetación, sigue siendo armarFlyer', () => {
    for (const diseno of ['EDITORIAL', 'DORADO', 'CLARO', 'RETRATO'] as const) {
      const svg = componerVersion(VISTA, CONTENIDO, IMAGEN, 'historia', diseno);
      expect(sinSufijos(svg)).toBe(
        sinSufijos(
          armarFlyer(
            contenidoParaPlantilla(CONTENIDO, VISTA.datos),
            marcaParaPlantilla(VISTA),
            null,
            'centro',
            'historia',
            diseno.toLowerCase() as DisenoFlyer,
          ),
        ),
      );
      expect(svg).not.toContain('data-bloque');
      expect(componerVersion(VISTA, CONTENIDO, IMAGEN, 'historia', diseno, null)).not.toContain(
        'data-bloque',
      );
    }
  });

  it('con maquetación, compone con ella y da sus bloques', () => {
    const maq: MaquetacionFormato = { bloques: { titular: { y: 100 } }, fondo: null };
    const svg = componerVersion(VISTA, CONTENIDO, IMAGEN, 'historia', 'DORADO', maq);
    expect(grupo(svg, 'titular')?.getAttribute('transform')).toMatch(/^translate\(72 100\) /);
    const con = componerVersionConBloques(VISTA, CONTENIDO, IMAGEN, 'historia', 'DORADO', maq);
    expect(sinSufijos(con.svg)).toBe(sinSufijos(svg));
    expect(con.bloques.find((b) => b.id === 'titular')?.final.y).toBe(100);
  });
});

describe('la imagen que usa el flyer: la foto subida o la imagen con IA (specs/005, FR-130, T043)', () => {
  const FOTO = { tipo: 'image/png', foco: 'DERECHA', bytes: 10 } as const;
  const FONDO = { escena: 'Un auditorio en penumbra' };
  const vista = (v: Partial<FlyerVista>) =>
    ({
      marca: { nombre: 'RENASER', firma: null },
      programa: 'Sistema de alto rendimiento',
      datos: [],
      ...v,
    }) as unknown as FlyerVista;
  const CONTENIDO: Contenido = {
    antetitulo: 'Sesión privada',
    titular: 'Resuelves lo de todos',
    titularAcento: 'y lo tuyo sigue esperando',
    bajada: 'Una tarde para ti.',
    puntos: ['Un plan'],
    accion: 'Reserva tu lugar',
  };
  const URIS = { foto: 'data:image/png;base64,Rk9UTw==', fondo: 'data:image/png;base64,Rk9ORE8=' };
  const armado = (v: FlyerVista, uri: string | null, foco: 'izquierda' | 'centro' | 'derecha') =>
    sinSufijos(
      armarFlyer(
        contenidoParaPlantilla(CONTENIDO, v.datos),
        marcaParaPlantilla(v),
        uri,
        foco,
        'historia',
        'editorial',
      ),
    );

  it('la elegida manda: FOTO la foto, FONDO el fondo, aunque haya las dos', () => {
    expect(imagenDelFlyer(vista({ foto: FOTO, fondo: FONDO, imagen: 'FOTO' }))).toBe('FOTO');
    expect(imagenDelFlyer(vista({ foto: FOTO, fondo: FONDO, imagen: 'FONDO' }))).toBe('FONDO');
  });

  it('sin `imagen` (una API de antes), la regla de antes: la foto si la hay, si no el fondo', () => {
    expect(imagenDelFlyer(vista({ foto: FOTO, fondo: FONDO }))).toBe('FOTO');
    expect(imagenDelFlyer(vista({ fondo: FONDO }))).toBe('FONDO');
    expect(imagenDelFlyer(vista({ foto: null, fondo: null }))).toBeNull();
    expect(imagenDelFlyer(vista({ imagen: null }))).toBeNull();
  });

  it('una elegida que la vista no trae no se usa', () => {
    expect(imagenDelFlyer(vista({ foto: FOTO, imagen: 'FONDO' }))).toBe('FOTO');
    expect(imagenDelFlyer(vista({ imagen: 'FOTO' }))).toBeNull();
  });

  it('componerVersion pinta la elegida; el fondo va centrado, la foto con su encuadre', () => {
    const conFondo = vista({ foto: FOTO, fondo: FONDO, imagen: 'FONDO' });
    expect(sinSufijos(componerVersion(conFondo, CONTENIDO, URIS, 'historia', 'EDITORIAL'))).toBe(
      armado(conFondo, URIS.fondo, 'centro'),
    );
    const conFoto = vista({ foto: FOTO, fondo: FONDO, imagen: 'FOTO' });
    expect(sinSufijos(componerVersion(conFoto, CONTENIDO, URIS, 'historia', 'EDITORIAL'))).toBe(
      armado(conFoto, URIS.foto, 'derecha'),
    );
    const deAntes = vista({ foto: FOTO, fondo: FONDO });
    expect(sinSufijos(componerVersion(deAntes, CONTENIDO, URIS, 'historia', 'EDITORIAL'))).toBe(
      armado(deAntes, URIS.foto, 'derecha'),
    );
  });
});
