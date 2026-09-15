import { describe, expect, it } from 'vitest';
import { desdeBase64Url, estaVencido, leerToken } from './ticket';

/**
 * Vector fijo generado con las primitivas Ed25519 de Node, las mismas que usa
 * el TicketSigner de Java. Si un día deja de analizarse, el token cambió de
 * formato y hay que hablar con P2 antes de tocar nada.
 */
const TOKEN_REAL =
  'eyJ2IjoxLCJ0IjoiNDY1Zjc5NTItNjBlNS00YTkxLWE5Y2ItN2Q3ZGM1YjgyNTFjIiwiYSI6ImMyMTI4MGRlLTJjOTUtNGVlMy05MTRmLTQwZTMzZDhkODU3ZCIsImQiOiJiYjZlMzNjNi1kZGEyLTQyNjYtYmU1ZC1iMmI1MDU4OTNjNWMiLCJlIjoxNzg5NTc4MDAwfQ.F_WF3R5n6ltuYLzFnfixpOOEjfYCNVZxSvudtub3aeTW4X2PJlprEyaG20VdYrDD6ELxrogMZgfDgu8xOw9KAw';

describe('desdeBase64Url', () => {
  it('acepta la variante sin relleno, que es la que emite el servidor', () => {
    expect(new TextDecoder().decode(desdeBase64Url('aG9sYQ'))).toBe('hola');
  });

  it('acepta la variante con relleno, porque el contrato no fija cuál', () => {
    expect(new TextDecoder().decode(desdeBase64Url('aG9sYQ=='))).toBe('hola');
  });

  it('traduce los caracteres propios de base64url', () => {
    // '-' y '_' ocupan el lugar de '+' y '/'; sin traducirlos la firma se
    // decodifica mal y todo escaneo saldría inválido.
    const conUrlSafe = desdeBase64Url('--__');
    const conEstandar = desdeBase64Url('++//');
    expect([...conUrlSafe]).toEqual([...conEstandar]);
  });
});

describe('leerToken', () => {
  it('analiza un token firmado de verdad', () => {
    const leido = leerToken(TOKEN_REAL);
    expect(leido).not.toBeNull();
    expect(leido!.claims.t).toBe('465f7952-60e5-4a91-a9cb-7d7dc5b8251c');
    expect(leido!.claims.v).toBe(1);
    expect(leido!.claims.e).toBe(1789578000);
  });

  it('conserva los bytes exactos del payload, no un JSON reserializado', () => {
    // La firma cubre los bytes originales. Si se reserializa el objeto, el
    // orden de las claves o los espacios cambian y la firma deja de validar.
    const leido = leerToken(TOKEN_REAL)!;
    const textoOriginal = TOKEN_REAL.split('.')[0];
    expect(leido.payload).toEqual(desdeBase64Url(textoOriginal));
  });

  it('la firma Ed25519 siempre mide 64 bytes', () => {
    expect(leerToken(TOKEN_REAL)!.firma.length).toBe(64);
  });

  it('rechaza algo que no es un token', () => {
    expect(leerToken('https://ejemplo.com/no-es-un-ticket')).toBeNull();
  });

  it('rechaza un token sin firma', () => {
    expect(leerToken('eyJ2IjoxfQ')).toBeNull();
  });

  it('rechaza una firma de longitud incorrecta', () => {
    const [payload] = TOKEN_REAL.split('.');
    expect(leerToken(`${payload}.YWJj`)).toBeNull();
  });

  it('rechaza un payload que no es JSON', () => {
    expect(leerToken('bm8tZXMtanNvbg.' + TOKEN_REAL.split('.')[1])).toBeNull();
  });

  it('rechaza un payload sin los campos obligatorios', () => {
    const vacio = btoa('{"v":1}').replace(/=+$/, '');
    expect(leerToken(`${vacio}.${TOKEN_REAL.split('.')[1]}`)).toBeNull();
  });
});

describe('estaVencido', () => {
  const claims = { v: 1, t: 't', a: 'a', d: 'd', e: 1_700_000_000 };

  it('compara segundos contra milisegundos', () => {
    // El error clásico: `e` viene en segundos y Date.now() en milisegundos.
    // Sin multiplicar por mil, todo ticket parecería vencido por mil veces.
    expect(estaVencido(claims, 1_699_999_999_000)).toBe(false);
    expect(estaVencido(claims, 1_700_000_001_000)).toBe(true);
  });

  it('el instante exacto de expiración ya no vale', () => {
    expect(estaVencido(claims, 1_700_000_000_000)).toBe(true);
  });
});
