import { describe, expect, it } from 'vitest';
import { PALETA_RENASER } from './paleta';
import {
  armarFlyer,
  DIMENSIONES,
  type ContenidoFlyer,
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

  it('acepta otra paleta sin tocar nada más', () => {
    const otra = { fondo: '#000001', tinta: '#000002', tinta2: '#000003', acento: '#000004' };
    const texto = armarFlyer(LLENO, MARCA, null, 'centro', 'vertical', otra);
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
