import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import {
  CLAVE_RESPUESTAS_RAPIDAS,
  MAX_LARGO_RAPIDA,
  MAX_RAPIDAS,
  RAPIDAS_POR_DEFECTO,
  RespuestasRapidasStore,
  guardarRapidas,
  leerRapidas,
  sanearRapidas,
} from './respuestas-rapidas';

const almacenQueFalla = () => {
  throw new DOMException('bloqueado', 'SecurityError');
};

describe('respuestas rápidas: funciones puras', () => {
  it('sanea lo guardado: solo textos, sin vacíos ni repetidos, dentro de los topes', () => {
    expect(sanearRapidas(null)).toEqual(RAPIDAS_POR_DEFECTO);
    expect(sanearRapidas({ a: 1 })).toEqual(RAPIDAS_POR_DEFECTO);
    expect(sanearRapidas(['  Hola ', '', 'Hola', 3, 'Chau'])).toEqual(['Hola', 'Chau']);
    expect(sanearRapidas(['x'.repeat(MAX_LARGO_RAPIDA + 50)])[0]).toHaveLength(MAX_LARGO_RAPIDA);
    expect(sanearRapidas(Array.from({ length: 40 }, (_, i) => `r${i}`))).toHaveLength(MAX_RAPIDAS);
  });

  it('sin nada guardado salen las de siempre; una lista vacía guardada se respeta', () => {
    const almacen = new Map<string, string>();
    const falso = () => ({
      getItem: (k: string) => almacen.get(k) ?? null,
      setItem: (k: string, v: string) => void almacen.set(k, v),
    }) as unknown as Storage;

    expect(leerRapidas(falso)).toEqual(RAPIDAS_POR_DEFECTO);
    expect(guardarRapidas(falso, [])).toBe(true);
    expect(leerRapidas(falso)).toEqual([]);
  });

  it('con basura guardada vuelven las de siempre', () => {
    const falso = () => ({ getItem: () => '{no es json' }) as unknown as Storage;
    expect(leerRapidas(falso)).toEqual(RAPIDAS_POR_DEFECTO);
  });

  it('sin almacenamiento (modo privado, bloqueado) no rompe: lee las de siempre y avisa al guardar', () => {
    expect(leerRapidas(almacenQueFalla)).toEqual(RAPIDAS_POR_DEFECTO);
    expect(guardarRapidas(almacenQueFalla, ['Hola'])).toBe(false);
  });
});

describe('RespuestasRapidasStore', () => {
  beforeEach(() => localStorage.removeItem(CLAVE_RESPUESTAS_RAPIDAS));
  afterEach(() => vi.restoreAllMocks());

  it('agrega, cambia y quita, y queda guardado en este navegador', () => {
    const store = TestBed.inject(RespuestasRapidasStore);
    store.agregar('Nos vemos en la puerta 👋');
    store.cambiar(0, 'Te llamo en 10 minutos 📞');
    store.quitar(1);

    const esperado = ['Te llamo en 10 minutos 📞', ...RAPIDAS_POR_DEFECTO.slice(2), 'Nos vemos en la puerta 👋'];
    expect(store.lista()).toEqual(esperado);
    expect(JSON.parse(localStorage.getItem(CLAVE_RESPUESTAS_RAPIDAS)!)).toEqual(esperado);
    expect(store.persistida()).toBe(true);

    store.restablecer();
    expect(store.lista()).toEqual(RAPIDAS_POR_DEFECTO);
  });

  it('si el navegador no deja guardar, sigue funcionando en la pestaña y lo dice', () => {
    const store = TestBed.inject(RespuestasRapidasStore);
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new DOMException('lleno', 'QuotaExceededError');
    });

    store.agregar('Hola');

    expect(store.lista()).toContain('Hola');
    expect(store.persistida()).toBe(false);
  });
});
