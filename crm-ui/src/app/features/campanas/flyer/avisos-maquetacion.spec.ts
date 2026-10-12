import { describe, expect, it } from 'vitest';
import {
  avisosDeMaquetacion,
  contrasteWcag,
  fondoDelFlyer,
  type AvisoMaquetacion,
  type EstilosAvisos,
  type TipoAviso,
} from './avisos-maquetacion';
import type { BloquePintado, Caja, IdBloque, MaquetacionFormato } from './maquetacion';
import { PALETAS } from './paleta';
import {
  armarFlyerConBloques,
  type ContenidoFlyer,
  type DisenoFlyer,
  type FormatoFlyer,
  type MarcaFlyer,
} from './plantilla';

/**
 * Los avisos de maquetación (specs/005, T026, research R6, FR-116 y FR-119): cada uno con su caso
 * límite sobre cajas hechas a mano, y luego con la plantilla de verdad.
 */

const caja = (x: number, y: number, ancho: number, alto: number): Caja => ({ x, y, ancho, alto });

/** Un bloque de prueba: sin mover, sin cortar, blanco y de 20 px, salvo lo que se diga. */
function bloque(id: IdBloque, inicial: Caja, a: Partial<BloquePintado> = {}): BloquePintado {
  return {
    id,
    inicial,
    final: a.final ?? inicial,
    cortado: a.cortado ?? false,
    colores: a.colores ?? ['#ffffff', '#ffffff', '#ffffff', '#ffffff'],
    talla: a.talla === undefined ? 20 : a.talla,
  };
}

const NEGRO = '#000000';
const BLANCO = '#ffffff';
const SIN_MAQ: EstilosAvisos = { diseno: 'editorial', maq: null };

function avisos(
  bloques: BloquePintado[],
  a: {
    quitados?: IdBloque[];
    formato?: FormatoFlyer;
    fondo?: string;
    estilos?: EstilosAvisos;
  } = {},
): AvisoMaquetacion[] {
  return avisosDeMaquetacion(
    bloques,
    a.quitados ?? [],
    a.formato ?? 'vertical',
    a.fondo ?? NEGRO,
    a.estilos ?? SIN_MAQ,
  );
}

const deTipo = (lista: AvisoMaquetacion[], tipo: TipoAviso) => lista.filter((x) => x.tipo === tipo);

describe('fuera del lienzo', () => {
  it('entera dentro, aunque toque los bordes, no avisa', () => {
    expect(avisos([bloque('titular', caja(0, 0, 1080, 1350))])).toEqual([]);
    expect(avisos([bloque('titular', caja(0, 0, 1080, 1080))], { formato: 'cuadrado' })).toEqual(
      [],
    );
  });

  it('un píxel fuera por cualquier lado avisa, con el alto de cada formato', () => {
    const fuera = (final: Caja, formato: FormatoFlyer = 'vertical') =>
      deTipo(
        avisos([bloque('titular', caja(100, 400, 200, 100), { final })], { formato }),
        'fuera',
      );
    expect(fuera(caja(-1, 400, 200, 100))).toHaveLength(1);
    expect(fuera(caja(100, -1, 200, 100))).toHaveLength(1);
    expect(fuera(caja(881, 400, 200, 100))).toHaveLength(1);
    expect(fuera(caja(100, 1251, 200, 100))).toHaveLength(1);
    expect(fuera(caja(100, 1250, 200, 100))).toHaveLength(0);
    expect(fuera(caja(100, 981, 200, 100), 'cuadrado')).toHaveLength(1);
    expect(fuera(caja(100, 1820, 200, 100), 'historia')).toHaveLength(0);
  });

  it('dice si se sale en parte o si está fuera del todo, en singular o en plural', () => {
    const parte = avisos([
      bloque('titular', caja(100, 400, 200, 100), { final: caja(-50, 400, 200, 100) }),
    ]);
    expect(parte).toEqual([
      {
        tipo: 'fuera',
        bloque: 'titular',
        texto: 'El titular se sale del lienzo: la parte de fuera no se ve en el flyer.',
      },
    ]);
    const todo = avisos([
      bloque('etiquetas', caja(100, 400, 200, 100), { final: caja(1080, 400, 200, 100) }),
    ]);
    expect(todo[0].texto).toBe('Las etiquetas están fuera del lienzo y no se ven en el flyer.');
  });
});

describe('tapa otro bloque', () => {
  const titular = caja(100, 300, 600, 200);
  const bajada = caja(100, 600, 600, 100);

  it('tocarse por el borde no cuenta; cruzarse un píxel, sí', () => {
    const toca = avisos([
      bloque('titular', titular),
      bloque('bajada', bajada, { final: caja(100, 500, 600, 100) }),
    ]);
    expect(deTipo(toca, 'tapa')).toEqual([]);
    const cruza = avisos([
      bloque('titular', titular),
      bloque('bajada', bajada, { final: caja(100, 499, 600, 100) }),
    ]);
    expect(deTipo(cruza, 'tapa')).toEqual([
      {
        tipo: 'tapa',
        bloque: 'bajada',
        otro: 'titular',
        texto: 'La bajada y el titular se tapan entre sí.',
      },
    ]);
  });

  it('si en el diseño ya se cruzaban, no avisa', () => {
    const lista = avisos([
      bloque('titular', titular, { final: caja(120, 320, 600, 200) }),
      bloque('bajada', caja(100, 450, 600, 100)),
    ]);
    expect(deTipo(lista, 'tapa')).toEqual([]);
  });

  it('el aviso va en el bloque que se movió; si se movieron los dos, en el primero', () => {
    const lista = avisos([
      bloque('titular', titular, { final: caja(100, 550, 600, 200) }),
      bloque('bajada', bajada, { final: caja(100, 640, 600, 100) }),
    ]);
    expect(deTipo(lista, 'tapa').map((x) => [x.bloque, x.otro])).toEqual([['titular', 'bajada']]);
  });

  it('la foto a sangre está debajo de todo y no avisa, aunque se achique', () => {
    const lista = avisos([
      bloque('foto', caja(0, 0, 1080, 1350), { final: caja(0, 0, 500, 500), talla: null }),
      bloque('titular', caja(600, 600, 300, 100), { final: caja(100, 100, 300, 100) }),
    ]);
    expect(deTipo(lista, 'tapa')).toEqual([]);
  });

  it('la columna de la foto del retrato sí cuenta: un texto encima la tapa', () => {
    const lista = avisos(
      [
        bloque('foto', caja(0, 0, 368, 1350), { talla: null }),
        bloque('titular', caja(424, 300, 600, 200), { final: caja(300, 300, 600, 200) }),
      ],
      { estilos: { diseno: 'retrato', maq: null } },
    );
    expect(deTipo(lista, 'tapa').map((x) => [x.bloque, x.otro])).toEqual([['titular', 'foto']]);
  });
});

describe('en la franja de Instagram (solo en historia)', () => {
  const franja = (
    final: Caja,
    formato: FormatoFlyer = 'historia',
    inicial = caja(100, 800, 400, 100),
  ) => deTipo(avisos([bloque('boton', inicial, { final })], { formato }), 'franja');

  it('arriba: desde y = 250 no avisa; en 249, sí', () => {
    expect(franja(caja(100, 250, 400, 100))).toEqual([]);
    expect(franja(caja(100, 249, 400, 100))).toEqual([
      {
        tipo: 'franja',
        bloque: 'boton',
        texto:
          'El botón cae en la franja de arriba de la historia, que Instagram tapa con sus botones.',
      },
    ]);
  });

  it('abajo: hasta y = 1670 no avisa; en 1671, sí', () => {
    expect(franja(caja(100, 1570, 400, 100))).toEqual([]);
    expect(franja(caja(100, 1571, 400, 100))[0].texto).toContain('en la franja de abajo');
  });

  it('las dos franjas a la vez', () => {
    expect(franja(caja(100, 200, 400, 1600))[0].texto).toContain(
      'en las franjas de arriba y de abajo',
    );
  });

  it('si en el diseño ya la tocaba, no avisa; si toca la otra, sí', () => {
    const inicial = caja(100, 1700, 400, 100);
    expect(franja(caja(100, 1750, 400, 100), 'historia', inicial)).toEqual([]);
    expect(franja(caja(100, 100, 400, 100), 'historia', inicial)[0].texto).toContain(
      'en la franja de arriba',
    );
  });

  it('en el vertical y el cuadrado no hay franjas', () => {
    expect(franja(caja(100, 100, 400, 100), 'vertical')).toEqual([]);
    expect(franja(caja(100, 100, 400, 100), 'cuadrado')).toEqual([]);
  });

  it('lo que queda fuera del lienzo no cae en la franja: ya avisa «fuera del lienzo»', () => {
    const lista = avisos(
      [bloque('boton', caja(100, 800, 400, 100), { final: caja(100, 1920, 400, 100) })],
      {
        formato: 'historia',
      },
    );
    expect(lista.map((x) => x.tipo)).toEqual(['fuera']);
  });
});

describe('el texto no cabe y el diseño quitó un bloque', () => {
  it('avisa del bloque cortado con «…», y no del que cabe', () => {
    const lista = avisos([
      bloque('bajada', caja(100, 300, 600, 100), { cortado: true }),
      bloque('titular', caja(100, 500, 600, 100)),
    ]);
    expect(lista).toEqual([
      {
        tipo: 'no-cabe',
        bloque: 'bajada',
        texto:
          'El texto de la bajada no cabe y sale cortado con «…». Acórtalo para que se lea entero.',
      },
    ]);
    expect(
      avisos([bloque('boton', caja(100, 300, 600, 100), { cortado: true })])[0].texto,
    ).toContain('El texto del botón no cabe');
  });

  it('un aviso por cada bloque quitado, en singular o en plural', () => {
    const lista = avisos([], { quitados: ['pregunta', 'puntos'] });
    expect(lista).toEqual([
      {
        tipo: 'quitado',
        bloque: 'pregunta',
        texto:
          'El diseño quitó la pregunta porque no había sitio. Acorta los textos para que vuelva a salir.',
      },
      {
        tipo: 'quitado',
        bloque: 'puntos',
        texto:
          'El diseño quitó los puntos porque no había sitio. Acorta los textos para que vuelvan a salir.',
      },
    ]);
  });
});

describe('contraste bajo (WCAG 2)', () => {
  it('mide como WCAG: negro y blanco 21:1, un color consigo mismo 1:1, un degradado no se mide', () => {
    expect(contrasteWcag(NEGRO, BLANCO)).toBeCloseTo(21, 5);
    expect(contrasteWcag('#a02c16', '#a02c16')).toBeCloseTo(1, 5);
    expect(contrasteWcag('#767676', BLANCO)).toBeCloseTo(4.54, 2);
    expect(contrasteWcag('url(#dorado-oro)', BLANCO)).toBeNull();
  });

  const texto = (color: string, a: { talla?: number; escala?: number } = {}) =>
    deTipo(
      avisos(
        [bloque('bajada', caja(100, 300, 600, 100), { colores: [color], talla: a.talla ?? 20 })],
        {
          fondo: BLANCO,
          estilos: {
            diseno: 'editorial',
            maq: a.escala ? { bloques: { bajada: { escala: a.escala } }, fondo: null } : null,
          },
        },
      ),
      'contraste',
    );

  it('texto normal: 4,5:1 como mínimo (#767676 sobre blanco pasa; #777777, no)', () => {
    expect(texto('#767676')).toEqual([]);
    const aviso = texto('#777777');
    expect(aviso).toHaveLength(1);
    expect(aviso[0].bloque).toBe('bajada');
    expect(aviso[0].contraste?.minimo).toBe(4.5);
    expect(aviso[0].contraste?.medido).toBeCloseTo(4.48, 2);
    expect(aviso[0].texto).toBe(
      'El texto de la bajada se distingue poco de lo que tiene detrás y cuesta leerlo. Prueba un color más claro o más oscuro.',
    );
  });

  it('texto grande, desde 72 px del lienzo: 3:1 (#949494 pasa; #959595, no)', () => {
    expect(texto('#949494', { talla: 72 })).toEqual([]);
    expect(texto('#959595', { talla: 72 })[0].contraste?.minimo).toBe(3);
    expect(texto('#949494', { talla: 71 })).toHaveLength(1);
  });

  it('el tamaño es la talla por la escala: 36 × 2 ya es grande; 36 × 1,99, no', () => {
    expect(texto('#949494', { talla: 36, escala: 2 })).toEqual([]);
    expect(texto('#949494', { talla: 36, escala: 1.99 })).toHaveLength(1);
  });

  it('mide solo los papeles de texto: una raya del color del fondo no avisa', () => {
    const lista = avisos(
      [bloque('titular', caja(100, 300, 600, 100), { colores: [BLANCO, BLANCO, NEGRO] })],
      { fondo: NEGRO },
    );
    expect(lista).toEqual([]);
  });

  it('un degradado no se mide; el peor de los otros textos, sí', () => {
    const lista = avisos(
      [
        bloque('titular', caja(100, 300, 600, 100), {
          colores: ['#333333', 'url(#dorado-oro)', BLANCO],
        }),
      ],
      { fondo: NEGRO, estilos: { diseno: 'dorado', maq: null } },
    );
    expect(deTipo(lista, 'contraste')[0].contraste?.medido).toBeCloseTo(
      contrasteWcag('#333333', NEGRO)!,
      5,
    );
  });

  it('el texto del botón relleno se mide contra su relleno; el de contorno, contra el fondo', () => {
    const boton = bloque('boton', caja(100, 1000, 500, 76), {
      colores: [BLANCO, '#f0f0f0'],
      talla: 23,
    });
    const claro = avisos([boton], { fondo: NEGRO, estilos: { diseno: 'claro', maq: null } });
    expect(deTipo(claro, 'contraste').map((x) => x.bloque)).toEqual(['boton']);
    const editorial = avisos([boton], {
      fondo: NEGRO,
      estilos: { diseno: 'editorial', maq: null },
    });
    expect(deTipo(editorial, 'contraste')).toEqual([]);
  });

  describe('sobre la foto no se mide: compruébalo a ojo', () => {
    const FOTO = bloque('foto', caja(0, 0, 1080, 1350), { colores: [], talla: null });
    const gris = bloque('bajada', caja(100, 300, 600, 100), { colores: ['#777777'] });

    it('con los colores y el fondo del diseño, no avisa', () => {
      expect(avisos([FOTO, gris], { fondo: PALETAS.editorial.fondo })).toEqual([]);
    });

    it('con los colores del texto cambiados, avisa sin medir', () => {
      const lista = avisos([FOTO, gris], {
        fondo: PALETAS.editorial.fondo,
        estilos: {
          diseno: 'editorial',
          maq: { bloques: { bajada: { colores: ['#777777'] } }, fondo: null },
        },
      });
      expect(lista).toEqual([
        {
          tipo: 'contraste',
          bloque: 'bajada',
          contraste: null,
          texto:
            'La bajada está sobre la foto: compruébalo a ojo. Si cuesta leer, prueba otro color u otro sitio.',
        },
      ]);
    });

    it('cambiar solo la raya no cuenta como cambiar el color del texto', () => {
      const lista = avisos([FOTO, gris], {
        fondo: PALETAS.editorial.fondo,
        estilos: {
          diseno: 'editorial',
          maq: { bloques: { bajada: { colores: ['#zzzzzz', '#ff0000'] } }, fondo: null },
        },
      });
      expect(lista).toEqual([]);
    });

    it('con el fondo cambiado, que también es el velo, avisa en cada texto sobre la foto', () => {
      const lista = avisos([FOTO, gris, bloque('titular', caja(100, 600, 600, 100))], {
        fondo: '#123456',
      });
      expect(lista.map((x) => [x.tipo, x.bloque, x.contraste])).toEqual([
        ['contraste', 'bajada', null],
        ['contraste', 'titular', null],
      ]);
    });

    it('un texto llevado sobre la columna de la foto del retrato avisa', () => {
      const columna = bloque('foto', caja(0, 0, 368, 1350), { colores: [], talla: null });
      const titular = bloque('titular', caja(424, 300, 600, 100), {
        final: caja(424, 300, 600, 100),
      });
      const retrato = { diseno: 'retrato', maq: null } as const;
      expect(
        deTipo(
          avisos([columna, titular], { fondo: PALETAS.retrato.fondo, estilos: retrato }),
          'contraste',
        ),
      ).toEqual([]);
      const encima = { ...titular, final: caja(200, 300, 600, 100) };
      expect(
        deTipo(
          avisos([columna, encima], { fondo: PALETAS.retrato.fondo, estilos: retrato }),
          'contraste',
        )[0].texto,
      ).toContain('sobre la foto: compruébalo a ojo');
    });
  });
});

describe('fondoDelFlyer', () => {
  it('el del diseño, o el cambiado si es un color válido', () => {
    expect(fondoDelFlyer('claro', null)).toBe(PALETAS.claro.fondo);
    expect(fondoDelFlyer('claro', { bloques: {}, fondo: '#ABCDEF' })).toBe('#abcdef');
    expect(fondoDelFlyer('dorado', { bloques: {}, fondo: 'rojo' })).toBe(PALETAS.dorado.fondo);
  });
});

/* Con la plantilla de verdad (T021–T024). Es un contenido de prueba, no real. */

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

const MARCA: MarcaFlyer = {
  nombre: 'RENASER',
  lugar: 'Arequipa',
  ponente: 'Ana Torres',
  programa: 'Sistema de alto rendimiento',
  rol: 'Arquitecta de empresarios y creadores',
  cupos: 30,
  modalidad: 'PRESENCIAL',
};

/**
 * Lo mismo, con textos que caben en los cuatro diseños: sin nada cortado ni quitado, cualquier aviso
 * sería de la maquetación.
 */
const CABE: ContenidoFlyer = {
  ...LLENO,
  titular: 'Resuelves todo',
  titular_acento: 'y lo tuyo espera',
  bajada: 'Una tarde para ti, con calma.',
  puntos: ['Tus prioridades'],
};

const FOTO = 'data:image/png;base64,iVBORw0KGgo=';
const DISENOS: DisenoFlyer[] = ['editorial', 'dorado', 'claro', 'retrato'];
const FORMATOS: FormatoFlyer[] = ['vertical', 'cuadrado', 'historia'];

/** Arma el flyer y da sus avisos, como hará la pantalla. */
function avisosDe(
  diseno: DisenoFlyer,
  maq: MaquetacionFormato | null,
  a: { c?: ContenidoFlyer; marca?: MarcaFlyer; foto?: string | null; formato?: FormatoFlyer } = {},
): AvisoMaquetacion[] {
  const formato = a.formato ?? 'vertical';
  const { bloques, quitados } = armarFlyerConBloques(
    a.c ?? CABE,
    a.marca ?? MARCA,
    a.foto === undefined ? null : a.foto,
    'centro',
    formato,
    diseno,
    maq,
  );
  return avisosDeMaquetacion(bloques, quitados, formato, fondoDelFlyer(diseno, maq), {
    diseno,
    maq,
  });
}

const CASOS = DISENOS.flatMap((diseno) =>
  FORMATOS.flatMap((formato) => [
    { diseno, formato, foto: null as string | null, conFoto: 'sin foto' },
    { diseno, formato, foto: FOTO as string | null, conFoto: 'con foto' },
  ]),
);

describe('con la plantilla', () => {
  it.each(CASOS)(
    'con la maquetación del diseño no hay ningún aviso: $diseno, $formato, $conFoto',
    ({ diseno, formato, foto }) => {
      // En el cuadrado sin foto, la tarjeta del dorado no tiene sitio para el punto: lo quitaría.
      const c = diseno === 'dorado' && formato === 'cuadrado' ? { ...CABE, puntos: [] } : CABE;
      expect(avisosDe(diseno, null, { c, formato, foto })).toEqual([]);
      expect(avisosDe(diseno, { bloques: {}, fondo: null }, { c, formato, foto })).toEqual([]);
    },
  );

  it.each(CASOS)(
    'con textos más largos, el diseño solo avisa de lo que no cabe: $diseno, $formato, $conFoto',
    ({ diseno, formato, foto }) => {
      const tipos = avisosDe(diseno, null, { c: LLENO, formato, foto }).map((x) => x.tipo);
      expect(tipos.filter((t) => t !== 'no-cabe' && t !== 'quitado')).toEqual([]);
    },
  );

  it('el titular sacado del lienzo avisa «fuera del lienzo»', () => {
    const lista = avisosDe('editorial', {
      bloques: { titular: { x: 900, y: 300 } },
      fondo: null,
    });
    expect(deTipo(lista, 'fuera').map((x) => x.bloque)).toEqual(['titular']);
  });

  it('la bajada llevada sobre los datos avisa «tapa otro bloque» en la bajada', () => {
    const { bloques } = armarFlyerConBloques(CABE, MARCA, null, 'centro', 'vertical', 'claro', {
      bloques: {},
      fondo: null,
    });
    const datos = bloques.find((b) => b.id === 'datos')!.inicial;
    const lista = avisosDe('claro', {
      bloques: { bajada: { x: datos.x, y: datos.y } },
      fondo: null,
    });
    expect(deTipo(lista, 'tapa')).toContainEqual(
      expect.objectContaining({ bloque: 'bajada', otro: 'datos' }),
    );
  });

  it('en la historia, el botón bajado a la franja de abajo avisa, y en el vertical no', () => {
    const maq: MaquetacionFormato = { bloques: { boton: { y: 1750 } }, fondo: null };
    const historia = avisosDe('dorado', maq, { formato: 'historia' });
    expect(deTipo(historia, 'franja').map((x) => x.bloque)).toEqual(['boton']);
    const vertical = avisosDe('dorado', { bloques: { boton: { y: 1150 } }, fondo: null });
    expect(deTipo(vertical, 'franja')).toEqual([]);
  });

  it('un titular demasiado largo: el diseño quita bloques y lo avisa', () => {
    const largo: ContenidoFlyer = {
      ...LLENO,
      titular: 'Resuelves lo de todos los días con tus clientes y tu familia',
      titular_acento: 'y lo tuyo sigue esperando que llegue su momento de verdad',
    };
    const lista = avisosDe('editorial', null, { c: largo, formato: 'cuadrado' });
    expect(deTipo(lista, 'quitado').map((x) => x.bloque)).toEqual(['pregunta']);
  });

  it('gris claro sobre el crema del claro avisa de contraste; sobre su foto, «compruébalo a ojo»', () => {
    const maq: MaquetacionFormato = {
      bloques: { titular: { colores: ['#d8d8d8', '#d8d8d8'] } },
      fondo: null,
    };
    const sinFoto = deTipo(avisosDe('claro', maq), 'contraste');
    expect(sinFoto.map((x) => x.bloque)).toEqual(['titular']);
    expect(sinFoto[0].contraste?.medido).toBeLessThan(3);
    const conFoto = deTipo(avisosDe('claro', maq, { foto: FOTO }), 'contraste');
    expect(conFoto.map((x) => [x.bloque, x.contraste])).toEqual([['titular', null]]);
    expect(conFoto[0].texto).toContain('sobre la foto: compruébalo a ojo');
  });

  it('el fondo del editorial cambiado al color de la letra avisa en sus textos', () => {
    const lista = avisosDe('editorial', { bloques: {}, fondo: PALETAS.editorial.tinta });
    expect(deTipo(lista, 'contraste').map((x) => x.bloque)).toEqual(
      expect.arrayContaining(['titular', 'bajada', 'boton', 'marca']),
    );
  });
});

describe('si cambian los días o quien da la sesión en un bloque movido, avisa si ya no cabe (FR-119)', () => {
  const MOVIDO: MaquetacionFormato = {
    bloques: { ponente: { x: 640, y: 300, escala: 0.8 } },
    fondo: null,
  };

  it.each([
    ['Ana Torres', false],
    ['Rosa Quispe Mamani', true],
    ['María Fernanda de los Ángeles Quispe', true],
  ] as const)('el dorado con «%s» como ponente: «el texto no cabe» es %s', (ponente, noCabe) => {
    const lista = avisosDe('dorado', MOVIDO, { marca: { ...MARCA, ponente } });
    const aviso = deTipo(lista, 'no-cabe');
    expect(aviso.map((x) => x.bloque)).toEqual(noCabe ? ['ponente'] : []);
    if (noCabe) {
      expect(aviso[0].texto).toBe(
        'El texto de quien da la sesión no cabe y sale cortado con «…». Acórtalo para que se lea entero.',
      );
    }
  });

  it('unos días más largos en la tarjeta movida del dorado: avisa si ya no caben', () => {
    const maq: MaquetacionFormato = { bloques: { tarjeta: { x: 100, y: 500 } }, fondo: null };
    expect(deTipo(avisosDe('dorado', maq), 'no-cabe')).toEqual([]);
    const largos = avisosDe('dorado', maq, {
      c: {
        ...CABE,
        datos: [
          {
            etiqueta: 'FECHA',
            valor:
              'sábado 17, domingo 18, lunes 19, martes 20, miércoles 21 y jueves 22 de octubre por la tarde',
          },
          ...CABE.datos.slice(1),
        ],
      },
    });
    expect(deTipo(largos, 'no-cabe').map((x) => x.bloque)).toEqual(['tarjeta']);
  });
});
