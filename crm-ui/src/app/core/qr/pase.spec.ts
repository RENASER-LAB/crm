import { describe, expect, it } from 'vitest';
import { codificarPase, decodificarPase, urlDelPase, type Pase } from './pase';

const PASE: Pase = {
  token: 'eyJ2IjoxfQ.firma',
  nombre: 'María José Ñuñez',
  sesion: 'Riqueza con Propósito — Miércoles 16',
  fecha: '2026-09-16',
};

describe('pase de la entrada', () => {
  it('sobrevive la ida y vuelta con tildes, eñes y guiones largos', () => {
    expect(decodificarPase(codificarPase(PASE))).toEqual(PASE);
  });

  it('acepta el fragmento con y sin almohadilla', () => {
    const codificado = codificarPase(PASE);

    expect(decodificarPase(`#${codificado}`)).toEqual(PASE);
    expect(decodificarPase(codificado)).toEqual(PASE);
  });

  it('no genera relleno: algunos clientes de correo cortan la URL en el "="', () => {
    expect(codificarPase(PASE)).not.toContain('=');
    expect(codificarPase(PASE)).not.toMatch(/[+/]/);
  });

  it('el token solo basta: nombre, sesión y fecha son opcionales', () => {
    const minimo = { token: 'abc.def' };

    expect(decodificarPase(codificarPase(minimo))).toEqual(minimo);
  });

  it('un fragmento vacío, cortado o ajeno devuelve null en vez de romper', () => {
    for (const malo of ['', '#', '   ', 'no-es-base64!!', codificarPase(PASE).slice(0, 12)]) {
      expect(decodificarPase(malo), malo).toBeNull();
    }
  });

  it('un pase sin token no es un pase', () => {
    const sinToken = btoa(JSON.stringify({ n: 'Ana' })).replace(/=+$/, '');

    expect(decodificarPase(sinToken)).toBeNull();
  });

  it('el enlace deja el pase en el fragmento y no en la query', () => {
    const url = urlDelPase(PASE, 'https://crm.renaser.pe/');

    expect(url.startsWith('https://crm.renaser.pe/entrada#')).toBe(true);
    expect(url).not.toContain('?');
    expect(url.split('#')[1]).toBe(codificarPase(PASE));
  });
});
