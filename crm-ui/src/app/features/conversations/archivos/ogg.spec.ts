import { describe, expect, it } from 'vitest';
import { abrirWebm, armarOgg, canalesDeOgg, muestrasDe } from './ogg';

const bytes = (t: string) => new TextEncoder().encode(t);
const junta = (...p: (Uint8Array | number[])[]) => Uint8Array.from(p.flatMap((x) => [...x]));
const caja = (id: number[], dentro: Uint8Array) => junta(id, [0x40 | (dentro.length >> 8), dentro.length & 0xff], dentro);
const DESCONOCIDO = [0x01, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff, 0xff];
const CABECERA = junta(bytes('OpusHead'), [1, 1, 0x38, 0x01, 0x80, 0xbb, 0, 0, 0, 0, 0]);
/** Un paquete de 20 ms (CELT de banda completa, un marco) de ese largo. */
const paquete = (largo: number, semilla: number) => Uint8Array.from({ length: largo }, (_, i) => (i ? (i * semilla) & 0xff : 31 << 3));

/** Como lo escribe el navegador al grabar: el segmento y los grupos sin decir cuánto miden. */
const webm = (paquetes: Uint8Array[], extra: Uint8Array = CABECERA) => junta(
  caja([0x1a, 0x45, 0xdf, 0xa3], bytes('webm')),
  [0x18, 0x53, 0x80, 0x67], DESCONOCIDO,
  caja([0x16, 0x54, 0xae, 0x6b], caja([0xae], caja([0x63, 0xa2], extra))),
  ...[paquetes.slice(0, 3), paquetes.slice(3)].flatMap((g) => [[0x1f, 0x43, 0xb6, 0x75], DESCONOCIDO, caja([0xe7], Uint8Array.of(0)), ...g.map((p) => caja([0xa3], junta([0x81, 0, 0, 0x80], p)))]),
);

describe('De WebM a OGG sin tocar el sonido', () => {
  const paquetes = [40, 255, 300, 510, 7, ...Array<number>(60).fill(90)].map((n, i) => paquete(n, i + 3));

  it('saca la cabecera y los paquetes tal cual', () => {
    const r = abrirWebm(webm(paquetes));
    expect(r.cabecera).toEqual(CABECERA);
    expect(r.paquetes).toEqual(paquetes);
  });

  it('arma páginas OGG válidas: en orden, con su suma, su tiempo y los mismos paquetes', async () => {
    const b = new Uint8Array(await armarOgg({ cabecera: CABECERA, paquetes }, 7).arrayBuffer());
    expect(canalesDeOgg(b)).toBe(1);
    const vistos: Uint8Array[] = [];
    let orden = 0, tiempo = 0, marca = 0;
    for (let en = 0; en < b.length; orden++) {
      const v = new DataView(b.buffer, en);
      expect(new TextDecoder().decode(b.subarray(en, en + 4))).toBe('OggS');
      expect(v.getUint32(18, true)).toBe(orden);
      marca = b[en + 5];
      expect(marca).toBe(orden === 0 ? 2 : en + 27 + 1 > b.length ? 4 : marca);
      tiempo = Number(v.getBigUint64(6, true));
      const tramos = [...b.subarray(en + 27, en + 27 + b[en + 26])];
      let largo = 0, donde = en + 27 + tramos.length;
      for (const t of tramos) {
        largo += t;
        if (t === 255) continue;
        vistos.push(b.slice(donde, donde + largo));
        donde += largo;
        largo = 0;
      }
      // La suma, calculada bit a bit con su sitio en cero.
      const pag = b.slice(en, donde);
      pag.fill(0, 22, 26);
      let suma = 0;
      for (const x of pag) for (let k = 7; k >= 0; k--) suma = (((suma << 1) >>> 0) ^ ((suma >>> 31) ^ ((x >> k) & 1) ? 0x04c11db7 : 0)) >>> 0;
      expect(v.getUint32(22, true)).toBe(suma);
      en = donde;
    }
    expect(marca).toBe(4);
    expect(vistos.slice(2)).toEqual(paquetes);
    expect(tiempo).toBe(paquetes.length * 960);
  });

  it('sabe cuánto suena cada paquete por su primer byte', () => {
    expect(muestrasDe(Uint8Array.of(31 << 3))).toBe(960);
    expect(muestrasDe(Uint8Array.of(3 << 3))).toBe(2880);
    expect(muestrasDe(Uint8Array.of((31 << 3) | 3, 3))).toBe(2880);
    expect(muestrasDe(Uint8Array.of(28 << 3))).toBe(120);
  });

  it('lo que no es Opus o está cortado no se da por bueno', () => {
    expect(() => abrirWebm(webm(paquetes, bytes('OtraCosa')))).toThrow();
    expect(() => abrirWebm(new Uint8Array(20))).toThrow();
    // Cortado a la mitad: vale lo que llegó entero.
    const entero = webm(paquetes);
    expect(abrirWebm(entero.slice(0, entero.length - 5)).paquetes).toHaveLength(paquetes.length - 1);
  });
});
