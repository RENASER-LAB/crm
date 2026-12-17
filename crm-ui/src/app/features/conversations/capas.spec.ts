import { Location } from '@angular/common';
import { SpyLocation } from '@angular/common/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { Capas } from './capas';

describe('Capas · «atrás» en el celular cierra lo que está encima del chat', () => {
  let capas: Capas;
  let location: Location;
  const enPantalla = (celular: boolean) => vi.stubGlobal('matchMedia', () => ({ matches: celular }));

  /** Lo cerrado con su botón quita su página un instante después. */
  const alRato = () => vi.advanceTimersByTime(60);

  beforeEach(() => {
    vi.useFakeTimers();
    enPantalla(true);
    TestBed.configureTestingModule({ providers: [{ provide: Location, useClass: SpyLocation }] });
    capas = TestBed.inject(Capas);
    location = TestBed.inject(Location);
    location.go('/conversaciones?id=c1');
    location.subscribe(() => capas.atras());
    capas.encender();
  });
  afterEach(() => {
    vi.useRealTimers();
    vi.unstubAllGlobals();
  });

  it('«atrás» la cierra y la URL sigue siendo la del chat', () => {
    const cerrar = vi.fn();
    capas.abrir('ficha', cerrar);
    location.back();
    expect(cerrar).toHaveBeenCalledOnce();
    expect(location.path()).toBe('/conversaciones?id=c1');
    expect(capas.salir()).toBe(0);
  });

  it('cerrarla con su botón quita su página, sin cerrar nada más', () => {
    const ficha = vi.fn();
    capas.abrir('ficha', ficha);
    const foto = capas.abrir('foto', vi.fn());
    const ir = vi.spyOn(location, 'historyGo');
    capas.cerrada(foto);
    alRato();
    expect(ir).toHaveBeenCalledWith(-1);
    expect(ficha).not.toHaveBeenCalled();
  });

  it('lo que se abre desde un menú ocupa la página del menú', () => {
    const ir = vi.spyOn(location, 'go');
    const volver = vi.spyOn(location, 'historyGo');
    const plantillas = vi.fn();
    const menu = capas.abrir('menu', vi.fn());
    capas.cerrada(menu);
    capas.abrir('plantillas', plantillas);
    alRato();
    expect(ir).toHaveBeenCalledOnce();
    expect(volver).not.toHaveBeenCalled();
    location.back();
    expect(plantillas).toHaveBeenCalledOnce();
  });

  it('si lo elegido en el menú llevó a otra pantalla, no vuelve atrás', () => {
    const volver = vi.spyOn(location, 'historyGo');
    capas.cerrada(capas.abrir('menu', vi.fn()));
    location.go('/inicio');
    alRato();
    expect(volver).not.toHaveBeenCalled();
  });

  it('al salir del chat con algo encima, dice cuántas páginas son', () => {
    const menu = capas.abrir('menu', vi.fn());
    expect(capas.salir()).toBe(1);
    const volver = vi.spyOn(location, 'historyGo');
    capas.cerrada(menu);
    alRato();
    expect(volver).not.toHaveBeenCalled();
  });

  it('en la computadora, o sin la bandeja en pantalla, no suma páginas', () => {
    const ir = vi.spyOn(location, 'go');
    enPantalla(false);
    expect(capas.abrir('ficha', vi.fn())).toBeNull();
    enPantalla(true);
    capas.apagar();
    expect(capas.abrir('ficha', vi.fn())).toBeNull();
    expect(ir).not.toHaveBeenCalled();
  });
});
