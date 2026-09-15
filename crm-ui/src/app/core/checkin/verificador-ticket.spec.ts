import { beforeEach, describe, expect, it } from 'vitest';
import { leerToken } from './ticket';
import { VerificadorTicket } from './verificador-ticket';

/**
 * Par de claves y token generados con las primitivas Ed25519 de Node, que son
 * las mismas que usa el TicketSigner de Java. Estas pruebas no comprueban que
 * el código se entienda consigo mismo: comprueban que entiende lo que firma
 * otra implementación, que es el riesgo real de este proyecto.
 */
const CLAVE_SPKI = 'MCowBQYDK2VwAyEAMCmXtkLn0obyevih33bP/OrQEgUM1UlDOUNjWpO+QEY=';
const CLAVE_RAW = 'MCmXtkLn0obyevih33bP/OrQEgUM1UlDOUNjWpO+QEY=';
const TOKEN =
  'eyJ2IjoxLCJ0IjoiNDY1Zjc5NTItNjBlNS00YTkxLWE5Y2ItN2Q3ZGM1YjgyNTFjIiwiYSI6ImMyMTI4MGRlLTJjOTUtNGVlMy05MTRmLTQwZTMzZDhkODU3ZCIsImQiOiJiYjZlMzNjNi1kZGEyLTQyNjYtYmU1ZC1iMmI1MDU4OTNjNWMiLCJlIjoxNzg5NTc4MDAwfQ.F_WF3R5n6ltuYLzFnfixpOOEjfYCNVZxSvudtub3aeTW4X2PJlprEyaG20VdYrDD6ELxrogMZgfDgu8xOw9KAw';

/** Mismo payload, un byte cambiado en la firma. */
function conFirmaAlterada(token: string): string {
  const [payload, firma] = token.split('.');
  const bytes = [...atob(firma.replace(/-/g, '+').replace(/_/g, '/').padEnd(Math.ceil(firma.length / 4) * 4, '='))]
    .map((c) => c.charCodeAt(0));
  bytes[0] ^= 0xff;
  const alterada = btoa(String.fromCharCode(...bytes))
    .replace(/\+/g, '-')
    .replace(/\//g, '_')
    .replace(/=+$/, '');
  return `${payload}.${alterada}`;
}

describe('VerificadorTicket', () => {
  let verificador: VerificadorTicket;

  beforeEach(() => {
    verificador = new VerificadorTicket();
  });

  describe('formato de la clave pública', () => {
    it('acepta el SPKI de 44 bytes, que es lo que entrega Java', async () => {
      await verificador.cargarClave(CLAVE_SPKI);
      expect(verificador.tieneClave).toBe(true);
    });

    it('acepta los 32 bytes crudos, que es lo que espera @noble', async () => {
      await verificador.cargarClave(CLAVE_RAW);
      expect(verificador.tieneClave).toBe(true);
    });

    it('rechaza una clave de longitud imposible', async () => {
      // El contrato dice solo "base64". Si P2 cambiara el formato, esto falla
      // aquí y no delante de una cola de gente.
      await expect(verificador.cargarClave(btoa('demasiado corta'))).rejects.toThrow(/32|44/);
    });
  });

  describe('verificación', () => {
    it('acepta una firma real de Java con la clave SPKI', async () => {
      await verificador.cargarClave(CLAVE_SPKI);
      expect(await verificador.verificar(leerToken(TOKEN)!)).toBe(true);
    });

    it('acepta la misma firma con la clave en crudo', async () => {
      await verificador.cargarClave(CLAVE_RAW);
      expect(await verificador.verificar(leerToken(TOKEN)!)).toBe(true);
    });

    it('rechaza una firma alterada en un solo byte', async () => {
      await verificador.cargarClave(CLAVE_SPKI);
      expect(await verificador.verificar(leerToken(conFirmaAlterada(TOKEN))!)).toBe(false);
    });

    it('sin clave cargada no valida nada', async () => {
      // Un verde por defecto dejaría pasar a cualquiera con cualquier código.
      expect(await verificador.verificar(leerToken(TOKEN)!)).toBe(false);
    });
  });

  describe('respaldo sin Ed25519 nativo', () => {
    it('verifica igual cuando el navegador no trae Ed25519', async () => {
      // Chrome en Linux no expone Ed25519 en Web Crypto. Ese camino tiene que
      // dar exactamente el mismo resultado que el nativo.
      await verificador.cargarClave(CLAVE_SPKI);
      (verificador as unknown as { claveWebCrypto: CryptoKey | null }).claveWebCrypto = null;

      expect(await verificador.verificar(leerToken(TOKEN)!)).toBe(true);
      expect(await verificador.verificar(leerToken(conFirmaAlterada(TOKEN))!)).toBe(false);
    });
  });
});
