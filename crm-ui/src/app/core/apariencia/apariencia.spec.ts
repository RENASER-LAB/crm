import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
  APARIENCIA_POR_DEFECTO,
  AparienciaStore,
  CLAVE_APARIENCIA,
  LOGO_MAX_BYTES,
  VERSION_APARIENCIA,
  aplicarApariencia,
  guardarApariencia,
  leerApariencia,
  logoAceptable,
  normalizarHex,
  sanear,
  temaEfectivo,
  textoSobre,
} from './apariencia';

const almacenQueFalla = () => {
  throw new DOMException('bloqueado', 'SecurityError');
};

describe('apariencia: funciones puras', () => {
  it('normaliza colores hex y rechaza lo demás', () => {
    expect(normalizarHex('#ABC')).toBe('#aabbcc');
    expect(normalizarHex('0f5B66')).toBe('#0f5b66');
    expect(normalizarHex('rojo')).toBeNull();
    expect(normalizarHex('#12345')).toBeNull();
    expect(normalizarHex(null)).toBeNull();
  });

  it('elige texto blanco sobre colores oscuros y oscuro sobre claros', () => {
    expect(textoSobre('#18181b')).toBe('#ffffff');
    expect(textoSobre('#1e3a8a')).toBe('#ffffff');
    expect(textoSobre('#ffe066')).toBe('#111113');
    expect(textoSobre('#ffffff')).toBe('#111113');
  });

  it('«como el sistema» sigue la preferencia; claro y oscuro la ignoran', () => {
    expect(temaEfectivo('sistema', true)).toBe('oscuro');
    expect(temaEfectivo('sistema', false)).toBe('claro');
    expect(temaEfectivo('claro', true)).toBe('claro');
    expect(temaEfectivo('oscuro', false)).toBe('oscuro');
  });

  it('acepta logos https o data URL de imagen dentro del tope', () => {
    expect(logoAceptable('https://renaser.pe/logo.png')).toBe(true);
    expect(logoAceptable('data:image/png;base64,iVBORw0KGgo=')).toBe(true);
    expect(logoAceptable('http://inseguro.pe/logo.png')).toBe(false);
    expect(logoAceptable('javascript:alert(1)')).toBe(false);
    expect(logoAceptable('data:text/html;base64,PGgxPg==')).toBe(false);
    expect(logoAceptable(`data:image/png;base64,${'A'.repeat(Math.ceil(LOGO_MAX_BYTES * 1.5))}`)).toBe(false);
    expect(logoAceptable(null)).toBe(false);
  });

  it('sanea lo guardado campo a campo', () => {
    expect(sanear(null)).toEqual(APARIENCIA_POR_DEFECTO);
    expect(
      sanear({ nombre: '  Mi Academia ', acento: '#ABC', densidad: 'compacta', tema: 'oscuro', logo: 'ftp://x', lateralColapsado: true }),
    ).toEqual({
      nombre: 'Mi Academia', logo: null, acento: '#aabbcc', densidad: 'compacta', tema: 'oscuro', lateralColapsado: true,
    });
    expect(sanear({ nombre: '', acento: 'verde', densidad: 'enorme', tema: 'azul' })).toEqual(APARIENCIA_POR_DEFECTO);
  });

  it('lee la de por defecto si el almacenamiento falla o tiene basura', () => {
    expect(leerApariencia(almacenQueFalla)).toEqual(APARIENCIA_POR_DEFECTO);
    const basura = { getItem: () => '{no es json' } as unknown as Storage;
    expect(leerApariencia(() => basura)).toEqual(APARIENCIA_POR_DEFECTO);
    expect(guardarApariencia(almacenQueFalla, APARIENCIA_POR_DEFECTO)).toBe(false);
  });

  it('aplica tema, densidad y acento en la consola, y los quita fuera de ella', () => {
    const raiz = document.createElement('html');
    const a = { ...APARIENCIA_POR_DEFECTO, acento: '#7a1f3d', densidad: 'compacta' as const };

    aplicarApariencia(raiz, a, true, true);
    expect(raiz.hasAttribute('data-consola')).toBe(true);
    expect(raiz.getAttribute('data-tema')).toBe('oscuro');
    expect(raiz.getAttribute('data-densidad')).toBe('compacta');
    expect(raiz.style.getPropertyValue('--acento')).toBe('#7a1f3d');
    expect(raiz.style.getPropertyValue('--sobre-acento')).toBe('#ffffff');

    // En /pase o /escaner no queda nada de la consola.
    aplicarApariencia(raiz, a, true, false);
    expect(raiz.hasAttribute('data-consola')).toBe(false);
    expect(raiz.hasAttribute('data-tema')).toBe(false);
    expect(raiz.hasAttribute('data-densidad')).toBe(false);
    expect(raiz.style.getPropertyValue('--acento')).toBe('');

    // El acento por defecto (azul) no escribe variables: lo pinta styles.scss según el tema.
    aplicarApariencia(raiz, APARIENCIA_POR_DEFECTO, false, true);
    expect(raiz.hasAttribute('data-tema')).toBe(false);
    expect(raiz.getAttribute('data-acento')).toBe('azul');
    expect(raiz.style.getPropertyValue('--acento')).toBe('');

    // La tinta tampoco: es lo que queda sin marca.
    aplicarApariencia(raiz, { ...APARIENCIA_POR_DEFECTO, acento: 'tinta' }, false, true);
    expect(raiz.hasAttribute('data-acento')).toBe(false);
    expect(raiz.style.getPropertyValue('--acento')).toBe('');

    // Fuera de la consola no queda la marca del azul.
    aplicarApariencia(raiz, APARIENCIA_POR_DEFECTO, false, false);
    expect(raiz.hasAttribute('data-acento')).toBe(false);
  });

  it('el azul es el acento por defecto desde el rediseño', () => {
    expect(APARIENCIA_POR_DEFECTO.acento).toBe('azul');
    expect(sanear({ acento: 'azul', version: VERSION_APARIENCIA }).acento).toBe('azul');
  });

  it('una «Tinta» guardada antes de la versión 2 pasa al azul al leerla', () => {
    const guardado = (o: object) => () => ({ getItem: () => JSON.stringify(o) }) as unknown as Storage;
    // Hasta la versión 1 se guardaba todo con cualquier cambio: esa tinta era la de por defecto.
    expect(leerApariencia(guardado({ acento: 'tinta', lateralColapsado: true })).acento).toBe('azul');
    // Elegida otra vez después del rediseño, se respeta.
    expect(leerApariencia(guardado({ acento: 'tinta', version: VERSION_APARIENCIA })).acento).toBe('tinta');
    // Un color propio no se toca, sea de la versión que sea.
    expect(leerApariencia(guardado({ acento: '#7a1f3d' })).acento).toBe('#7a1f3d');
    // Sanear no migra: lo que se elige en Ajustes pasa por sanear y tiene que quedarse.
    expect(sanear({ acento: 'tinta' }).acento).toBe('tinta');
  });

  it('guarda con la versión, para que la tinta elegida no vuelva a migrarse', () => {
    let guardado = '';
    const almacen = { setItem: (_: string, v: string) => (guardado = v) } as unknown as Storage;
    expect(guardarApariencia(() => almacen, { ...APARIENCIA_POR_DEFECTO, acento: 'tinta' })).toBe(true);
    expect(JSON.parse(guardado)).toMatchObject({ acento: 'tinta', version: VERSION_APARIENCIA });
    expect(sanear(JSON.parse(guardado)).acento).toBe('tinta');
  });
});

describe('AparienciaStore', () => {
  beforeEach(() => {
    localStorage.removeItem(CLAVE_APARIENCIA);
    TestBed.configureTestingModule({});
  });

  afterEach(() => {
    vi.restoreAllMocks();
    localStorage.removeItem(CLAVE_APARIENCIA);
  });

  it('guarda cada cambio en este navegador y lo recupera al volver', () => {
    const store = TestBed.inject(AparienciaStore);
    store.actualizar({ nombre: 'Academia Sol', tema: 'oscuro', acento: '#0f5b66' });

    expect(store.persistida()).toBe(true);
    expect(store.oscuro()).toBe(true);
    expect(store.inicial()).toBe('A');
    expect(JSON.parse(localStorage.getItem(CLAVE_APARIENCIA)!)).toMatchObject({ nombre: 'Academia Sol', acento: '#0f5b66' });
    expect(leerApariencia(() => localStorage).tema).toBe('oscuro');
  });

  it('quien elige «Tinta» en Ajustes la conserva, también al volver a abrir', () => {
    // Lo que había antes del rediseño: tinta sin versión, que se ve en azul.
    localStorage.setItem(CLAVE_APARIENCIA, JSON.stringify({ acento: 'tinta', lateralColapsado: true }));
    const store = TestBed.inject(AparienciaStore);
    expect(store.apariencia().acento).toBe('azul');

    store.actualizar({ acento: 'tinta' });
    expect(store.apariencia().acento).toBe('tinta');
    expect(leerApariencia(() => localStorage).acento).toBe('tinta');
  });

  it('restablecer vuelve a lo original pero respeta la barra lateral', () => {
    const store = TestBed.inject(AparienciaStore);
    store.actualizar({ nombre: 'Otra', lateralColapsado: true, densidad: 'compacta' });
    store.restablecer();
    expect(store.apariencia()).toEqual({ ...APARIENCIA_POR_DEFECTO, lateralColapsado: true });
  });

  it('funciona aunque el almacenamiento lance: aplica el cambio y avisa que no quedó guardado', () => {
    vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => {
      throw new DOMException('bloqueado', 'SecurityError');
    });
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new DOMException('lleno', 'QuotaExceededError');
    });

    const store = TestBed.inject(AparienciaStore);
    expect(store.apariencia()).toEqual(APARIENCIA_POR_DEFECTO);

    store.actualizar({ densidad: 'compacta' });
    expect(store.apariencia().densidad).toBe('compacta');
    expect(store.persistida()).toBe(false);

    store.aplicar(true);
    expect(document.documentElement.getAttribute('data-densidad')).toBe('compacta');
    store.aplicar(false);
    expect(document.documentElement.hasAttribute('data-densidad')).toBe(false);
  });
});
