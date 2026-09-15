import jsQR from 'jsqr';
import { beforeEach, describe, expect, it } from 'vitest';
import { matrizDe } from '../app/core/qr/qr-svg';
import { VerificadorTicket } from '../app/core/checkin/verificador-ticket';
import { leerToken } from '../app/core/checkin/ticket';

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

/**
 * La cadena entera, con datos de la corrida real del 15/09/2026 contra el
 * backend de Spring: alguien se inscribió desde la landing verde, el intake le
 * emitió este ticket y `GET /api/checkin/clave-publica` sirvió esta clave.
 *
 * Es la prueba que ninguna de las otras hace: que lo que firma Java, lo que
 * pinta la landing y lo que valida el escáner son la misma cosa. Cada pieza por
 * separado ya estaba probada; lo que se rompe en un proyecto de cuatro personas
 * es la junta entre ellas.
 */
describe('la cadena completa contra el backend real', () => {
  const TOKEN_DE_JAVA =
    'eyJ2IjoxLCJ0IjoiYmZjNTJiYzEtYWY1MC00ZWNmLWI1NGMtZmFjZTk3MDlhNjc1IiwiYSI6IjBjYWU0Yzgx' +
    'LTRkZGEtNDNlZC04Y2E2LTYyYzQ0MDQ0ODdhYSIsImQiOiI5YmQ2NmY4Ni05YjVlLTQzNTYtOGY2My0wM2Iz' +
    'YjJhNzMxYzEiLCJlIjoxNzg5NzgzMjAwfQ.EwC4VY0S0eiM8xBVxcjfkSTvDbvCL0mBoJfD_ww-j0sCAwRA' +
    'b2u5Mcy7JOEEHmWe0eOoKrshaR3M-Fgv1Lc7CQ';

  /** Tal cual la sirve el backend: SPKI de 44 bytes en base64 con relleno. */
  const CLAVE_DEL_BACKEND = 'MCowBQYDK2VwAyEA7qFVrtiGIetphooIRziSewq4uYul5NyYRpL6fEDhUZo=';

  let verificador: VerificadorTicket;

  beforeEach(() => {
    verificador = new VerificadorTicket();
  });

  it('el escáner valida la firma del ticket que emitió el intake', async () => {
    await verificador.cargarClave(CLAVE_DEL_BACKEND);
    const leido = leerToken(TOKEN_DE_JAVA);

    expect(leido).not.toBeNull();
    expect(await verificador.verificar(leido!)).toBe(true);
  });

  it('el QR que pintó la landing decodifica a ese mismo token', () => {
    const { lado, oscuro } = matrizDe(TOKEN_DE_JAVA);
    const { datos, total } = aRgba(lado, oscuro);

    expect(jsQR(datos, total, total)?.data).toBe(TOKEN_DE_JAVA);
  });

  it('una firma alterada en un byte no pasa la puerta', async () => {
    await verificador.cargarClave(CLAVE_DEL_BACKEND);
    const [carga, firma] = TOKEN_DE_JAVA.split('.');
    const alterada = (firma[0] === 'A' ? 'B' : 'A') + firma.slice(1);
    const leido = leerToken(`${carga}.${alterada}`);

    expect(await verificador.verificar(leido!)).toBe(false);
  });
});
