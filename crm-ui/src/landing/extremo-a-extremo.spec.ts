import jsQR from 'jsqr';
import { describe, expect, it } from 'vitest';
import { matrizDe } from '../app/core/qr/qr-svg';

/**
 * Token real que la landing pintó en el navegador durante la prueba manual del
 * 15 de septiembre, emitido por un firmante Ed25519 y leído de vuelta desde el
 * DOM. Sirve de vector fijo: si alguien toca el generador y este código deja de
 * decodificar, la entrada de un asistente deja de leerse en la puerta.
 */
const TOKEN_DE_LA_LANDING =
  'eyJ2IjoxLCJ0IjoiMWVmYThjYjYtYjMzOC00ZmEzLWI3OTYtMDVhMTFhNmMyNzhkIiwiYSI6Ijg1YzM3ZmJl' +
  'LWI4NWMtNGI1MC1hYTc1LTZhNzgyZGJkOGM3OSIsImQiOiJkMzUyODliYi04MGY1LTRjNzEtYTFjNy1jMTg1' +
  'NDNlZmM3M2EiLCJlIjoxNzg5NjIxMTk5fQ.tnkTOTzkrNKHIR8NH1a-W2LGCOe9odiloBubwCnyf2LV_RlDc' +
  'lK4QZKZnEP_61EBxw9_ck2uOF6DD9X92K3aCA';

function aRgba(lado: number, oscuro: readonly (readonly boolean[])[], escala = 4, margen = 4) {
  const total = (lado + margen * 2) * escala;
  const datos = new Uint8ClampedArray(total * total * 4).fill(255);
  for (let f = 0; f < lado; f++) {
    for (let c = 0; c < lado; c++) {
      if (!oscuro[f][c]) continue;
      for (let dy = 0; dy < escala; dy++) {
        for (let dx = 0; dx < escala; dx++) {
          const p = (((f + margen) * escala + dy) * total + (c + margen) * escala + dx) * 4;
          datos[p] = datos[p + 1] = datos[p + 2] = 0;
        }
      }
    }
  }
  return { datos, total };
}

describe('la entrada que pinta la landing', () => {
  it('decodifica al token que firmó el servidor', () => {
    const { lado, oscuro } = matrizDe(TOKEN_DE_LA_LANDING);
    const { datos, total } = aRgba(lado, oscuro);

    expect(jsQR(datos, total, total)?.data).toBe(TOKEN_DE_LA_LANDING);
  });

  it('cabe en 61 módulos, que es el presupuesto de la puerta', () => {
    // Este número gobierna la velocidad de lectura: cada módulo de más es un
    // píxel de cámara menos por módulo. 61 es lo que da el nivel L con un token
    // de 289 caracteres; si el contrato alarga el token, esta prueba lo avisa
    // antes de que alguien lo note en la cola.
    expect(matrizDe(TOKEN_DE_LA_LANDING).lado).toBe(61);
  });

  it('el nivel M costaría 69 módulos: queda escrito por qué no es el defecto', () => {
    expect(matrizDe(TOKEN_DE_LA_LANDING, 'M').lado).toBe(69);
  });
});
