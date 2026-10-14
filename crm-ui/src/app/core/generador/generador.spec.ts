import { describe, expect, it } from 'vitest';
import { cookieGenerador, hashValido, mensajeGenerador, rutaInterna, urlGenerador } from './generador';

describe('generador de landings', () => {
  it('vive en el 8444 del mismo dominio', () => {
    expect(urlGenerador({ protocol: 'https:', hostname: 'crm.ejemplo.io' })).toBe('https://crm.ejemplo.io:8444/');
    expect(urlGenerador({ protocol: 'http:', hostname: 'localhost' })).toBe('http://localhost:8444/');
  });

  it('la cookie lleva la clave sin «Basic», segura en https, y se borra con null', () => {
    const doc = { cookie: '' };
    cookieGenerador('Basic cHVlcnRhOmNsYXZl', doc, true);
    expect(doc.cookie).toBe('rn_generador=cHVlcnRhOmNsYXZl; Path=/; SameSite=Strict; Secure');
    cookieGenerador(null, doc, false);
    expect(doc.cookie).toBe('rn_generador=; Path=/; SameSite=Strict; Max-Age=0');
  });

  it('solo acepta mensajes suyos bien formados, rutas del panel conocidas y rutas internas de la consola', () => {
    expect(mensajeGenerador({ rn: 'generador', tipo: 'ruta', hash: '#/datos/x' })).toEqual({ rn: 'generador', tipo: 'ruta', hash: '#/datos/x' });
    expect(mensajeGenerador({ rn: 'generador', tipo: 'cambios', id: 3, hay: 'si' })).toMatchObject({ hay: false });
    expect(mensajeGenerador({ rn: 'otro', tipo: 'ruta', hash: '#/x' })).toBeNull();
    expect(mensajeGenerador({ rn: 'generador', tipo: 'navegar' })).toBeNull();
    expect(mensajeGenerador('hola')).toBeNull();
    expect(hashValido('#/editar/sistema-alto-oct-2026')).toBe(true);
    expect(hashValido('#/otra/x')).toBe(false);
    expect(hashValido('#/datos/../x')).toBe(false);
    expect(rutaInterna('/variantes/01a1-b')).toBe(true);
    expect(rutaInterna('//malo.example')).toBe(false);
    expect(rutaInterna('https://malo.example')).toBe(false);
    expect(rutaInterna('javascript:alert(1)')).toBe(false);
  });
});
