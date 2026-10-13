import { describe, expect, it } from 'vitest';
import { PALETA_RENASER, PALETAS } from './paleta';
import {
  armarEditorial,
  armarFlyer,
  DIMENSIONES,
  programaRecortado,
  type ContenidoFlyer,
  type DisenoFlyer,
  type FormatoFlyer,
  type MarcaFlyer,
} from './plantilla';

/** Todo lleno: el caso que más ocupa, para medir los márgenes. */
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
const MARCA: MarcaFlyer = { nombre: 'RENASER', lugar: 'Arequipa', ponente: 'Ana Torres' };
const FOTO = 'data:image/png;base64,iVBORw0KGgo=';
const FORMATOS: FormatoFlyer[] = ['vertical', 'cuadrado', 'historia'];

function svg(texto: string): SVGSVGElement {
  return new DOMParser().parseFromString(texto, 'image/svg+xml')
    .documentElement as unknown as SVGSVGElement;
}

/** Lo que se lee: el texto de cada <text>, sin atributos (el xmlns lleva «http»). */
function leido(texto: string): string {
  return Array.from(svg(texto).querySelectorAll('text'))
    .map((t) => t.textContent ?? '')
    .join('\n');
}

describe('armarFlyer: medidas', () => {
  it.each(FORMATOS)('%s mide lo que dice DIMENSIONES, con y sin foto', (formato) => {
    for (const foto of [null, FOTO]) {
      const raiz = svg(armarFlyer(LLENO, MARCA, foto, 'centro', formato));
      const { ancho, alto } = DIMENSIONES[formato];
      expect(raiz.getAttribute('width')).toBe(String(ancho));
      expect(raiz.getAttribute('height')).toBe(String(alto));
      expect(raiz.getAttribute('viewBox')).toBe(`0 0 ${ancho} ${alto}`);
    }
  });

  it('los tres formatos son los de FR-024', () => {
    expect(DIMENSIONES).toEqual({
      vertical: { ancho: 1080, alto: 1350 },
      cuadrado: { ancho: 1080, alto: 1080 },
      historia: { ancho: 1080, alto: 1920 },
    });
  });
});

describe('armarFlyer: historia', () => {
  it('ningún texto, dato ni botón cae en los 250 px de arriba ni en los de abajo (FR-024, SC-005)', () => {
    const MARGEN = 250;
    const ALTO = 1920;
    for (const contenido of [LLENO, { ...LLENO, titular_acento: undefined, pregunta: null }]) {
      for (const foto of [null, FOTO]) {
        const raiz = svg(armarFlyer(contenido, MARCA, foto, 'derecha', 'historia'));
        for (const t of Array.from(raiz.querySelectorAll('text'))) {
          const y = Number(t.getAttribute('y'));
          const talla = Number(t.getAttribute('font-size'));
          // La línea base es «y»: las mayúsculas suben ~0,8 em y los rasgos bajan ~0,25 em.
          expect(y - talla * 0.8, t.textContent ?? '').toBeGreaterThanOrEqual(MARGEN);
          expect(y + talla * 0.25, t.textContent ?? '').toBeLessThanOrEqual(ALTO - MARGEN);
        }
        const boton = Array.from(raiz.querySelectorAll('rect')).find((r) => r.getAttribute('rx'));
        expect(boton).toBeDefined();
        const y = Number(boton!.getAttribute('y'));
        expect(y).toBeGreaterThanOrEqual(MARGEN);
        expect(y + Number(boton!.getAttribute('height'))).toBeLessThanOrEqual(ALTO - MARGEN);
      }
    }
  });
});

describe('armarFlyer: lo que lleva y lo que no', () => {
  it('pinta con la paleta y las letras de RENASER', () => {
    const texto = armarFlyer(LLENO, MARCA, FOTO, 'centro', 'vertical');
    expect(texto).toContain(`fill="${PALETA_RENASER.fondo}"`);
    expect(texto).toContain(`fill="${PALETA_RENASER.tinta}"`);
    expect(texto).toContain(`fill="${PALETA_RENASER.acento}"`);
    expect(texto).toContain("'Instrument Serif'");
    expect(texto).toContain("'Geist Variable'");
  });

  it('el editorial acepta otra paleta sin tocar nada más', () => {
    const otra = { fondo: '#000001', tinta: '#000002', tinta2: '#000003', acento: '#000004' };
    const texto = armarEditorial(LLENO, MARCA, null, 'centro', 'vertical', otra);
    expect(texto).toContain('fill="#000004"');
    expect(texto).not.toContain(PALETA_RENASER.acento);
  });

  it('la plantilla no añade teléfonos, enlaces ni QR: para actuar está el botón (FR-029)', () => {
    for (const formato of FORMATOS) {
      const visible = leido(armarFlyer(LLENO, MARCA, FOTO, 'centro', formato));
      expect(visible).not.toMatch(/https?:|www\./i);
      expect(visible).not.toMatch(/\d[\d\s-]{6,}\d/);
      expect(visible).not.toMatch(/\bqr\b/i);
    }
  });

  it('el contenido se escapa: un «<» o un «&» no rompen el SVG', () => {
    const texto = armarFlyer(
      { ...LLENO, titular: 'Uno & otro <b>', bajada: '"comillas" y <script>' },
      MARCA,
      null,
      'centro',
      'vertical',
    );
    expect(texto).not.toContain('<script>');
    expect(texto).toContain('&amp;');
    expect(svg(texto).querySelector('parsererror')).toBeNull();
  });

  it('sin foto no hay imagen ni velo; con foto, la imagen va a sangre con el encuadre elegido', () => {
    expect(armarFlyer(LLENO, MARCA, null, 'centro', 'vertical')).not.toContain('<image');
    const conFoto = svg(armarFlyer(LLENO, MARCA, FOTO, 'derecha', 'vertical'));
    expect(conFoto.querySelector('image')?.getAttribute('preserveAspectRatio')).toBe(
      'xMaxYMid slice',
    );
  });

  it('la marca lleva la firma si la hay y, si no, el nombre', () => {
    expect(leido(armarFlyer(LLENO, { nombre: 'RENASER' }, null))).toContain('RENASER');
    expect(leido(armarFlyer(LLENO, { nombre: 'RENASER', firma: 'Renaser Lab' }, null))).toContain(
      'RENASER LAB',
    );
  });
});

/** Los datos del dorado, el claro y el retrato (FR-039) y el programa (R14), todos puestos. */
const COMPLETA: MarcaFlyer = {
  ...MARCA,
  lugar: null,
  programa: 'Sistema de alto rendimiento',
  rol: 'Arquitecta de empresarios y creadores',
  cupos: 30,
  modalidad: 'PRESENCIAL',
};
const NUEVOS: DisenoFlyer[] = ['dorado', 'claro', 'retrato'];
const DISENOS: DisenoFlyer[] = ['editorial', ...NUEVOS];

/** Los `id` llevan un sufijo por pieza: para comparar dos SVG se quita. */
const sinSufijos = (texto: string) =>
  texto.replace(/(id="|url\(#)([a-zA-Z-]+?)-[0-9a-z]+([")])/g, '$1$2$3');

describe('armarFlyer: los diseños (T059)', () => {
  it.each(DISENOS)('%s mide lo que dice DIMENSIONES en cada formato, con y sin foto', (diseno) => {
    for (const formato of FORMATOS) {
      for (const foto of [null, FOTO]) {
        const raiz = svg(armarFlyer(LLENO, COMPLETA, foto, 'centro', formato, diseno));
        expect(raiz.querySelector('parsererror')).toBeNull();
        expect(raiz.getAttribute('width')).toBe(String(DIMENSIONES[formato].ancho));
        expect(raiz.getAttribute('height')).toBe(String(DIMENSIONES[formato].alto));
      }
    }
  });

  it.each(NUEVOS)(
    '%s en historia: ningún texto, tarjeta ni botón cae en los 250 px de arriba ni de abajo (FR-024, SC-005)',
    (diseno) => {
      const MARGEN = 250;
      const ALTO = 1920;
      for (const contenido of [LLENO, { ...LLENO, titular_acento: undefined, pregunta: null }]) {
        for (const foto of [null, FOTO]) {
          const raiz = svg(armarFlyer(contenido, COMPLETA, foto, 'derecha', 'historia', diseno));
          for (const t of Array.from(raiz.querySelectorAll('text'))) {
            const y = Number(t.getAttribute('y'));
            const talla = Number(t.getAttribute('font-size'));
            expect(y - talla * 0.8, t.textContent ?? '').toBeGreaterThanOrEqual(MARGEN);
            expect(y + talla * 0.25, t.textContent ?? '').toBeLessThanOrEqual(ALTO - MARGEN);
          }
          // La tarjeta y el botón; los rectángulos de los iconos van dentro de su grupo.
          for (const r of Array.from(raiz.querySelectorAll(':scope > rect[rx]'))) {
            const y = Number(r.getAttribute('y'));
            expect(y).toBeGreaterThanOrEqual(MARGEN);
            expect(y + Number(r.getAttribute('height'))).toBeLessThanOrEqual(ALTO - MARGEN);
          }
        }
      }
    },
  );

  it.each(NUEVOS)('%s: ningún texto se sale del lienzo ni se monta con el siguiente', (diseno) => {
    for (const formato of FORMATOS) {
      for (const foto of [null, FOTO]) {
        const raiz = svg(armarFlyer(LLENO, COMPLETA, foto, 'derecha', formato, diseno));
        const alto = DIMENSIONES[formato].alto;
        for (const t of Array.from(raiz.querySelectorAll('text'))) {
          const y = Number(t.getAttribute('y'));
          expect(y, t.textContent ?? '').toBeGreaterThan(40);
          expect(y, t.textContent ?? '').toBeLessThan(alto - 20);
          expect(Number(t.getAttribute('x')), t.textContent ?? '').toBeGreaterThanOrEqual(40);
        }
      }
    }
  });

  it.each(NUEVOS)('%s no añade teléfonos, enlaces ni QR (FR-029)', (diseno) => {
    for (const formato of FORMATOS) {
      const visible = leido(armarFlyer(LLENO, COMPLETA, FOTO, 'centro', formato, diseno));
      expect(visible).not.toMatch(/https?:|www\./i);
      expect(visible).not.toMatch(/\d[\d\s-]{6,}\d/);
      expect(visible).not.toMatch(/\bqr\b/i);
    }
  });

  it('el dorado: tarjeta con el programa, la fecha y la hora, la sede y la modalidad, los cupos; quien da la sesión y su rol', () => {
    const visible = leido(armarFlyer(LLENO, COMPLETA, FOTO, 'centro', 'vertical', 'dorado'));
    expect(visible).toContain('SISTEMA DE ALTO');
    expect(visible).toContain('SÁBADO 17 DE OCTUBRE · 5:00 P. M.');
    expect(visible).toContain('AUDITORIO UMACOLLO · PRESENCIAL');
    expect(visible).toContain('30 CUPOS');
    expect(visible).toContain('Ana Torres');
    expect(visible).toContain('ARQUITECTA DE EMPRESARIOS');
    expect(visible).toContain('LO QUE NADIE TE PREGUNTA');
    for (const e of ['MENTE', 'EMOCIÓN', 'RUMBO', 'CALMA']) {
      expect(visible).toContain(e);
    }
    expect(visible).not.toContain('Escríbenos');
    const texto = armarFlyer(LLENO, COMPLETA, FOTO, 'centro', 'vertical', 'dorado');
    expect(texto).toContain("'Playfair Display'");
    expect(texto).toContain(PALETAS.dorado.acento);
  });

  it('el claro y el retrato: el programa en dos mitades y una línea de datos con la sede, la modalidad, los cupos y quien da la sesión', () => {
    for (const diseno of ['claro', 'retrato'] as const) {
      const visible = leido(armarFlyer(LLENO, COMPLETA, null, 'centro', 'vertical', diseno));
      expect(visible, diseno).toContain('SISTEMA DE');
      expect(visible, diseno).toContain('ALTO RENDIMIENTO');
      expect(visible, diseno).toContain('SÁBADO 17 DE OCTUBRE · 5:00 P. M.');
      expect(visible, diseno).toContain('AUDITORIO UMACOLLO · PRESENCIAL · 30 CUPOS · ANA TORRES');
      expect(visible, diseno).not.toContain('ARQUITECTA');
    }
    expect(leido(armarFlyer(LLENO, COMPLETA, null, 'centro', 'vertical', 'claro'))).toContain(
      '¿Cuándo fue la última vez',
    );
  });

  it.each(NUEVOS)(
    '%s: sin rol, cupos ni modalidad, esas filas no salen; la fecha, la hora y la sede siempre (FR-029, FR-039)',
    (diseno) => {
      const sinDatos: MarcaFlyer = { nombre: 'RENASER', programa: 'Sistema de alto rendimiento' };
      const visible = leido(armarFlyer(LLENO, sinDatos, null, 'centro', 'vertical', diseno));
      expect(visible).not.toMatch(/CUPO|PRESENCIAL|VIRTUAL|ARQUITECTA|Ana Torres|ANA TORRES/);
      expect(visible).toContain('SÁBADO 17 DE OCTUBRE');
      expect(visible).toContain('5:00 P. M.');
      expect(visible).toContain('AUDITORIO UMACOLLO');
      if (diseno === 'dorado') {
        // Tarjeta con programa, fecha y sede: tres iconos, sin el de los cupos.
        expect(
          armarFlyer(LLENO, sinDatos, null, 'centro', 'vertical', diseno).match(/<g transform/g),
        ).toHaveLength(3);
      }
    },
  );

  it('«a. m.» y «p. m.» no se parten entre líneas', () => {
    const larga = {
      ...LLENO,
      datos: [
        { etiqueta: 'FECHA', valor: 'sábado 17 y domingo 18 de octubre' },
        { etiqueta: 'HORA', valor: '10:00 a. m.' },
        { etiqueta: 'SEDE', valor: 'Auditorio Umacollo' },
      ],
    };
    for (const diseno of NUEVOS) {
      const lineas = leido(armarFlyer(larga, COMPLETA, FOTO, 'centro', 'vertical', diseno)).split(
        '\n',
      );
      expect(
        lineas.some((l) => /^M\.$|^A\. M\./.test(l.trim())),
        diseno,
      ).toBe(false);
    }
  });

  it('un programa largo se corta con «…» y se avisa; el editorial no lo pinta (R14)', () => {
    const largo =
      'Programa intensivo de alto rendimiento para empresarias, emprendedores y creadores de contenido';
    for (const diseno of NUEVOS) {
      expect(programaRecortado(largo, diseno, true), diseno).toBe(true);
      expect(
        leido(
          armarFlyer(LLENO, { ...COMPLETA, programa: largo }, FOTO, 'centro', 'vertical', diseno),
        ),
      ).toContain('…');
      expect(programaRecortado('Sistema de alto rendimiento', diseno, true), diseno).toBe(false);
    }
    expect(programaRecortado(largo, 'editorial', true)).toBe(false);
  });

  it('cada pieza lleva sus propios id, y cada url(#…) apunta a uno suyo', () => {
    for (const diseno of DISENOS) {
      const uno = armarFlyer(LLENO, COMPLETA, FOTO, 'centro', 'vertical', diseno);
      const otro = armarFlyer(LLENO, COMPLETA, FOTO, 'centro', 'vertical', diseno);
      const ids = [...uno.matchAll(/ id="([^"]+)"/g)].map((m) => m[1]);
      expect(ids.length, diseno).toBeGreaterThan(0);
      for (const ref of uno.matchAll(/url\(#([^)]+)\)/g)) {
        expect(ids, diseno).toContain(ref[1]);
      }
      expect(otro, diseno).not.toContain(` id="${ids[0]}"`);
      expect(sinSufijos(otro), diseno).toBe(sinSufijos(uno));
    }
  });

  it('el editorial no cambia: por defecto es la maqueta de siempre', () => {
    for (const formato of FORMATOS) {
      expect(sinSufijos(armarFlyer(LLENO, MARCA, FOTO, 'derecha', formato))).toBe(
        armarEditorial(LLENO, MARCA, FOTO, 'derecha', formato),
      );
    }
  });
});
