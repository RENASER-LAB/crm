import jsQR from 'jsqr';
import { describe, expect, it } from 'vitest';
import { matrizDe, svgDe, type Matriz } from './qr-svg';

/**
 * Un token real emitido por el TicketSigner de Java: es el peor caso de tamaño
 * que este generador tiene que aguantar en la puerta.
 */
const TOKEN =
  'eyJ2IjoxLCJ0IjoiM2YyYjhjMWEtNGQ1ZS00YTdiLTljM2QtOGUxZjJhNGI2YzdkIiwiYSI6' +
  'ImE4ZjNiMmMxLTVkNGUtNGY2YS04YjljLTFkMmUzZjRhNWI2YyIsImQiOiJjMWQyZTNmNC0' +
  '1YTZiLTQ3YzgtOWQwZS0yZjNhNGI1YzZkN2UiLCJlIjoxNzkwMjg4MDAwfQ' +
  '.kJ8vQ2xZ3nR7pL1mT4wS6yB9dF0gH5jK8cN2vX7zA1qE3rY6uI9oP4sD7fG0hJ2kL5nM8bV1cX4zQ7wE0rT3yU6i';

/** Rasteriza la matriz a RGBA para dársela a un decodificador de verdad. */
function aRgba(matriz: Matriz, escala = 4, margen = 4): { datos: Uint8ClampedArray; lado: number } {
  const lado = (matriz.lado + margen * 2) * escala;
  const datos = new Uint8ClampedArray(lado * lado * 4).fill(255);

  for (let fila = 0; fila < matriz.lado; fila++) {
    for (let columna = 0; columna < matriz.lado; columna++) {
      if (!matriz.oscuro[fila][columna]) continue;
      for (let dy = 0; dy < escala; dy++) {
        for (let dx = 0; dx < escala; dx++) {
          const y = (fila + margen) * escala + dy;
          const x = (columna + margen) * escala + dx;
          const p = (y * lado + x) * 4;
          datos[p] = datos[p + 1] = datos[p + 2] = 0;
        }
      }
    }
  }
  return { datos, lado };
}

/** Reconstruye la matriz leyendo los `<rect>` del SVG, para comprobar el agrupado. */
function matrizDelSvg(svg: string, lado: number, margen = 4): boolean[][] {
  const salida = Array.from({ length: lado }, () => Array<boolean>(lado).fill(false));
  const rects = svg.slice(svg.indexOf('<g ')).matchAll(
    /<rect x="(\d+)" y="(\d+)" width="(\d+)" height="1"\/>/g,
  );

  for (const [, x, y, ancho] of rects) {
    for (let i = 0; i < Number(ancho); i++) salida[Number(y)][Number(x) + i] = true;
  }
  void margen;
  return salida;
}

describe('generación de QR', () => {
  it('un decodificador independiente recupera el token exacto', () => {
    const { datos, lado } = aRgba(matrizDe(TOKEN));
    const leido = jsQR(datos, lado, lado);

    expect(leido?.data).toBe(TOKEN);
  });

  it('recupera el token en los cuatro niveles de corrección', () => {
    for (const nivel of ['L', 'M', 'Q', 'H'] as const) {
      const { datos, lado } = aRgba(matrizDe(TOKEN, nivel));
      expect(jsQR(datos, lado, lado)?.data, `nivel ${nivel}`).toBe(TOKEN);
    }
  });

  it('el agrupado en tramos no altera ni un módulo', () => {
    // El riesgo real de svgDe() es el agrupado por longitud de tramo: un error
    // de un módulo da un código que parece bien y no lee.
    const matriz = matrizDe(TOKEN);
    const reconstruida = matrizDelSvg(svgDe(TOKEN), matriz.lado);

    expect(reconstruida).toEqual(matriz.oscuro.map((fila) => [...fila]));
  });

  it('deja la zona muda de 4 módulos que exige la norma', () => {
    const matriz = matrizDe(TOKEN);
    const svg = svgDe(TOKEN);

    expect(svg).toContain(`viewBox="0 0 ${matriz.lado + 8} ${matriz.lado + 8}"`);
    expect(svg).toContain('transform="translate(4,4)"');
  });

  it('un texto vacío es un error, no un QR en blanco', () => {
    expect(() => matrizDe('')).toThrow();
    expect(() => svgDe('')).toThrow();
  });

  it('el mismo token da siempre el mismo SVG', () => {
    expect(svgDe(TOKEN)).toBe(svgDe(TOKEN));
  });

  it('el título se escapa y marca el SVG como imagen', () => {
    const svg = svgDe(TOKEN, { titulo: 'Entrada de "Ana" & equipo' });

    expect(svg).toContain('role="img"');
    expect(svg).toContain('aria-label="Entrada de &quot;Ana&quot; &amp; equipo"');
  });

  it('sin título queda como decorativo para que el lector de pantalla lo salte', () => {
    expect(svgDe(TOKEN)).toContain('aria-hidden="true"');
  });

  it('fondo nulo deja el SVG transparente', () => {
    expect(svgDe(TOKEN, { fondo: null })).not.toContain('<rect width=');
  });
});
