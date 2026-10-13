import { describe, expect, it } from 'vitest';
import {
  cajaFinal,
  estiloDe,
  fondoDe,
  IDS_BLOQUE,
  LETRAS,
  LIMITES,
  maquetacionDelFormato,
  Maquetador,
  normalizar,
  PAPELES,
  transformDe,
  unirCajas,
  type Caja,
  type MaquetacionFormato,
} from './maquetacion';
import { PLAYFAIR, SANS, SERIF } from './svg-flyer';

const CAJA: Caja = { x: 76, y: 300, ancho: 600, alto: 200 };

const maq = (bloques: MaquetacionFormato['bloques'], fondo: string | null = null) => ({
  bloques,
  fondo,
});

describe('maquetacion: los bloques y las letras (specs/005, research R1 y R10)', () => {
  it('son los 15 ids estables de research R1, en el orden del contrato', () => {
    expect(IDS_BLOQUE).toEqual([
      'antetitulo',
      'titular',
      'bajada',
      'pregunta',
      'etiquetas',
      'puntos',
      'boton',
      'pie',
      'nota',
      'datos',
      'marca',
      'ponente',
      'programa',
      'tarjeta',
      'foto',
    ]);
  });

  it('las tres letras son las que carga la consola, con el font-family exacto de la plantilla', () => {
    expect(Object.keys(LETRAS)).toEqual(['GEIST', 'INSTRUMENT_SERIF', 'PLAYFAIR']);
    expect(LETRAS.GEIST).toEqual({ nombre: 'Geist', familia: SANS, soloNegrita: false });
    expect(LETRAS.INSTRUMENT_SERIF).toEqual({
      nombre: 'Instrument Serif',
      familia: SERIF,
      soloNegrita: false,
    });
    expect(LETRAS.PLAYFAIR).toEqual({
      nombre: 'Playfair Display',
      familia: PLAYFAIR,
      soloNegrita: true,
    });
  });

  it('cada bloque tiene sus papeles de color, hasta 4 como el contrato; la foto ninguno', () => {
    expect(Object.keys(PAPELES).sort()).toEqual([...IDS_BLOQUE].sort());
    for (const id of IDS_BLOQUE) {
      expect(PAPELES[id].length, id).toBeLessThanOrEqual(LIMITES.colores);
    }
    expect(PAPELES.foto).toEqual([]);
    expect(PAPELES.titular.slice(0, 2)).toEqual(['Primera mitad', 'Segunda mitad']);
    expect(PAPELES.boton).toEqual(['Botón', 'Texto']);
    expect(PAPELES.tarjeta.slice(0, 3)).toEqual(['Borde', 'Texto', 'Acento']);
  });
});

describe('estiloDe', () => {
  const DISENO = ['#111111', 'url(#oro)'];

  it('sin maquetación, o sin cambios en el bloque, devuelve los del diseño', () => {
    for (const m of [null, undefined, maq({}), maq({ bajada: { colores: ['#ff0000'] } })]) {
      const e = estiloDe(m, 'titular', DISENO);
      expect(e.colores).toEqual(DISENO);
      expect(e.letra).toBeNull();
      expect(e.familia(SERIF)).toBe(SERIF);
    }
  });

  it('cambia el color de cada papel por separado y deja el resto del diseño', () => {
    expect(estiloDe(maq({ titular: { colores: ['#ABCDEF'] } }), 'titular', DISENO).colores).toEqual(
      ['#abcdef', 'url(#oro)'],
    );
    // Un degradado cambiado pasa a ser un color liso.
    expect(
      estiloDe(maq({ titular: { colores: ['#111111', '#00ff00'] } }), 'titular', DISENO).colores,
    ).toEqual(['#111111', '#00ff00']);
  });

  it('ignora los colores de más y los mal escritos (nunca pinta lo que no se validó)', () => {
    const e = estiloDe(
      maq({ titular: { colores: ['red', '#00ff00" onload="x', '#123456'] } }),
      'titular',
      DISENO,
    );
    expect(e.colores).toEqual(DISENO);
  });

  it('la letra cambiada vale para todos los textos del bloque', () => {
    const e = estiloDe(maq({ ponente: { letra: 'PLAYFAIR' } }), 'ponente', ['#fff']);
    expect(e.letra).toBe('PLAYFAIR');
    expect(e.familia(SERIF)).toBe(PLAYFAIR);
    expect(e.familia(SANS)).toBe(PLAYFAIR);
  });

  it('una letra desconocida se ignora', () => {
    const e = estiloDe(maq({ ponente: { letra: 'COMIC' as unknown as 'GEIST' } }), 'ponente', [
      '#fff',
    ]);
    expect(e.letra).toBeNull();
    expect(e.familia(SERIF)).toBe(SERIF);
  });
});

describe('fondoDe', () => {
  it('el fondo cambiado en minúsculas, o el del diseño si es nulo o no es un color', () => {
    expect(fondoDe(maq({}, '#FFEEDD'), '#000000')).toBe('#ffeedd');
    expect(fondoDe(maq({}, null), '#000000')).toBe('#000000');
    expect(fondoDe(maq({}, 'blue'), '#000000')).toBe('#000000');
    expect(fondoDe(null, '#000000')).toBe('#000000');
  });
});

describe('transformDe', () => {
  it('nada si el bloque no está movido: sin ajuste, o solo con colores o letra', () => {
    expect(transformDe(CAJA, undefined)).toBeNull();
    expect(transformDe(CAJA, {})).toBeNull();
    expect(transformDe(CAJA, { colores: ['#ffffff'], letra: 'GEIST' })).toBeNull();
  });

  it('lleva la esquina de partida a la nueva y escala desde ahí', () => {
    expect(transformDe(CAJA, { x: 96, y: 410, escala: 1.15 })).toBe(
      'translate(96 410) scale(1.15) translate(-76 -300)',
    );
  });

  it('solo con escala, crece desde su esquina; solo con x, conserva la y', () => {
    expect(transformDe(CAJA, { escala: 2 })).toBe('translate(76 300) scale(2) translate(-76 -300)');
    expect(transformDe(CAJA, { x: 10 })).toBe('translate(10 300) scale(1) translate(-76 -300)');
  });

  it('la escala se queda entre 0,2 y 5, los límites incluidos', () => {
    expect(transformDe(CAJA, { escala: 0.2 })).toContain('scale(0.2)');
    expect(transformDe(CAJA, { escala: 5 })).toContain('scale(5)');
    expect(transformDe(CAJA, { escala: 0.05 })).toContain('scale(0.2)');
    expect(transformDe(CAJA, { escala: 12 })).toContain('scale(5)');
    // Un paso del 5 % no se pierde al redondear.
    expect(transformDe(CAJA, { escala: 1.05 })).toContain('scale(1.05)');
  });

  it('la posición se queda entre −2160 y 3840', () => {
    expect(transformDe(CAJA, { x: -9999, y: 9999 })).toContain('translate(-2160 3840)');
  });

  it('un número que no es número se ignora', () => {
    expect(transformDe(CAJA, { x: '10' as unknown as number })).toBeNull();
    expect(transformDe(CAJA, { x: Number.NaN })).toBeNull();
  });
});

describe('cajaFinal', () => {
  it('sin ajuste, es la de partida', () => {
    expect(cajaFinal(CAJA, undefined)).toBe(CAJA);
    expect(cajaFinal(CAJA, {})).toEqual(CAJA);
  });

  it('en un texto, la escala multiplica el ancho y el alto desde la nueva esquina', () => {
    expect(cajaFinal(CAJA, { x: 96, y: 410, escala: 1.5 })).toEqual({
      x: 96,
      y: 410,
      ancho: 900,
      alto: 300,
    });
    expect(cajaFinal(CAJA, { escala: 0.01 })).toEqual({ x: 76, y: 300, ancho: 120, alto: 40 });
    expect(cajaFinal(CAJA, { escala: 99 })).toEqual({ x: 76, y: 300, ancho: 3000, alto: 1000 });
  });

  it('en la foto, ancho y alto son su marco y pueden cambiar de proporción', () => {
    const foto: Caja = { x: 0, y: 0, ancho: 1080, alto: 1350 };
    expect(cajaFinal(foto, { x: 540, ancho: 540, alto: 1350 })).toEqual({
      x: 540,
      y: 0,
      ancho: 540,
      alto: 1350,
    });
    expect(cajaFinal(foto, { ancho: 10, alto: 9000 })).toEqual({
      x: 0,
      y: 0,
      ancho: LIMITES.lado.min,
      alto: LIMITES.lado.max,
    });
    // Solo el alto: el ancho sigue siendo el del diseño, sin escalar.
    expect(cajaFinal(foto, { alto: 600 })).toEqual({ x: 0, y: 0, ancho: 1080, alto: 600 });
  });
});

describe('normalizar', () => {
  it('quita los bloques sin campos, ordena las claves y pasa los colores a minúsculas', () => {
    const n = normalizar({
      bloques: {
        titular: { y: 410, x: 96, colores: ['#F3F7F1', '#E0B85A'], letra: 'PLAYFAIR' },
        boton: {},
        bajada: { escala: 1.2 },
      },
      fondo: '#0A0A0A',
    });
    expect(JSON.stringify(n)).toBe(
      JSON.stringify({
        bloques: {
          bajada: { escala: 1.2 },
          titular: { colores: ['#f3f7f1', '#e0b85a'], letra: 'PLAYFAIR', x: 96, y: 410 },
        },
        fondo: '#0a0a0a',
      }),
    );
  });

  it('deja fuera lo que el servidor rechazaría: claves, campos, escala en la foto y marco fuera de ella', () => {
    const n = normalizar({
      bloques: {
        foto: { x: 0, escala: 2, ancho: 540, alto: 1350, letra: 'GEIST' },
        titular: { ancho: 300, alto: 100, escala: 1.1 },
        logo: { x: 1 },
        boton: { color: '#ffffff' },
      } as unknown as MaquetacionFormato['bloques'],
      fondo: 'rojo',
    });
    expect(n).toEqual({
      bloques: { foto: { alto: 1350, ancho: 540, x: 0 }, titular: { escala: 1.1 } },
      fondo: null,
    });
  });

  it('acota los números y descarta los colores mal escritos o de más', () => {
    const n = normalizar(
      maq({
        datos: {
          x: -5000,
          y: 5000,
          escala: 0.1,
          colores: ['#111111', 'azul', '#222222', '#333333', '#444444', '#555555'],
        },
        foto: { ancho: 1, alto: 99999 },
      }),
    );
    expect(n.bloques.datos).toEqual({
      x: -2160,
      y: 3840,
      escala: 0.2,
      colores: ['#111111', '#222222', '#333333', '#444444'],
    });
    expect(n.bloques.foto).toEqual({ ancho: 40, alto: 3840 });
  });

  it('es idempotente, y sin maquetación da la vacía', () => {
    const una = normalizar(maq({ titular: { x: 1, colores: ['#ABCDEF'] } }, '#FFFFFF'));
    expect(normalizar(una)).toEqual(una);
    expect(normalizar(null)).toEqual({ bloques: {}, fondo: null });
  });
});

describe('maquetacionDelFormato', () => {
  const FILAS = [
    { formato: 'HISTORIA', bloques: { titular: { y: 100 } }, fondo: null, revision: 3 },
    { formato: 'VERTICAL', bloques: {}, fondo: '#FFFFFF', revision: 1 },
  ];

  it('toma la fila del formato, que el servidor escribe en mayúsculas', () => {
    expect(maquetacionDelFormato(FILAS, 'historia')).toEqual({
      bloques: { titular: { y: 100 } },
      fondo: null,
    });
    expect(maquetacionDelFormato(FILAS, 'vertical')).toEqual({ bloques: {}, fondo: '#ffffff' });
  });

  it('sin fila para ese formato, nula: sale el diseño', () => {
    expect(maquetacionDelFormato(FILAS, 'cuadrado')).toBeNull();
    expect(maquetacionDelFormato(undefined, 'cuadrado')).toBeNull();
  });
});

describe('unirCajas', () => {
  it('la caja que encierra a todas; nula si no hay ninguna', () => {
    expect(
      unirCajas([
        { x: 10, y: 20, ancho: 100, alto: 10 },
        null,
        { x: 0, y: 25, ancho: 50, alto: 50 },
      ]),
    ).toEqual({ x: 0, y: 20, ancho: 110, alto: 55 });
    expect(unirCajas([])).toBeNull();
    expect(unirCajas([null, undefined])).toBeNull();
  });
});

describe('Maquetador', () => {
  it('sin maquetación anota el bloque pero devuelve el SVG tal cual', () => {
    const m = new Maquetador();
    expect(m.activa).toBe(false);
    m.estilo('titular', ['#111111', '#222222']);
    expect(m.bloque('titular', '<text/>', CAJA, { cortado: true, talla: 88 })).toBe('<text/>');
    expect(m.bloques).toEqual([
      {
        id: 'titular',
        inicial: CAJA,
        final: CAJA,
        cortado: true,
        colores: ['#111111', '#222222'],
        talla: 88,
      },
    ]);
  });

  it('con maquetación, aunque vacía, envuelve en <g data-bloque> y solo pone transform si se movió', () => {
    expect(new Maquetador(maq({})).bloque('bajada', '<text/>', CAJA)).toBe(
      '<g data-bloque="bajada"><text/></g>',
    );
    const m = new Maquetador(maq({ bajada: { x: 10, y: 20 } }));
    expect(m.bloque('bajada', '<text/>', CAJA)).toBe(
      '<g data-bloque="bajada" transform="translate(10 20) scale(1) translate(-76 -300)"><text/></g>',
    );
    expect(m.bloques[0].final).toEqual({ x: 10, y: 20, ancho: 600, alto: 200 });
  });

  it('la foto no lleva transform: cambia su marco', () => {
    const foto: Caja = { x: 0, y: 0, ancho: 1080, alto: 1350 };
    const m = new Maquetador(maq({ foto: { x: 100, ancho: 500, alto: 500 } }));
    expect(m.marcoFoto(foto)).toEqual({ x: 100, y: 0, ancho: 500, alto: 500 });
    expect(m.bloque('foto', '<image/>', foto)).toBe('<g data-bloque="foto"><image/></g>');
  });

  it('un bloque sin nada que pintar no se anota ni se envuelve', () => {
    const m = new Maquetador(maq({}));
    expect(m.bloque('pregunta', '', CAJA)).toBe('');
    expect(m.bloque('pregunta', '<text/>', null)).toBe('<text/>');
    expect(m.bloques).toEqual([]);
  });

  it('quitar anota cada bloque una sola vez', () => {
    const m = new Maquetador();
    m.quitar('pregunta');
    m.quitar('pregunta');
    m.quitar('bajada');
    expect(m.quitados).toEqual(['pregunta', 'bajada']);
  });
});
