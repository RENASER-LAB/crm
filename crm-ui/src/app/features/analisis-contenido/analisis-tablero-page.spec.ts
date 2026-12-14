import { HttpErrorResponse } from '@angular/common/http';
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { AnalisisContenidoApi } from '../../core/analisis-contenido/analisis-contenido-api';
import { Tablero } from '../../core/analisis-contenido/modelos';
import { AnalisisTableroPage, SONDEO_LECTURA_MS } from './analisis-tablero-page';
import { lectura, tablero } from './prueba-datos';

@Component({ template: '' })
class Vacia {}

describe('AnalisisTableroPage', () => {
  const api = {
    tablero: vi.fn<(d: number) => Promise<Tablero>>(),
    actualizarAhora: vi.fn<() => Promise<'LANZADA' | 'EN_CURSO'>>(),
  };
  let f: ComponentFixture<AnalisisTableroPage>;
  const el = () => f.nativeElement as HTMLElement;
  const texto = () => (el().textContent ?? '').replace(/\s+/g, ' ');
  const asentar = async () => {
    for (let i = 0; i < 4; i++) await Promise.resolve();
    await new Promise((r) => setTimeout(r));
    f.detectChanges();
  };

  async function montar(): Promise<void> {
    f = TestBed.createComponent(AnalisisTableroPage);
    f.detectChanges();
    await asentar();
  }

  beforeEach(() => {
    api.tablero.mockReset().mockResolvedValue(tablero());
    api.actualizarAhora.mockReset().mockResolvedValue('LANZADA');
    TestBed.configureTestingModule({
      providers: [provideRouter([{ path: '**', component: Vacia }]), { provide: AnalisisContenidoApi, useValue: api }],
    });
  });
  afterEach(() => vi.useRealTimers());

  it('muestra el tablero en dos bloques, Instagram y Facebook, con la fecha de la última lectura', async () => {
    await montar();
    expect(api.tablero).toHaveBeenCalledWith(365);
    const titulos = [...el().querySelectorAll('h2')].map((h) => h.textContent?.trim());
    expect(titulos).toEqual(['Instagram', 'Facebook']);
    expect(el().querySelectorAll('app-tabla-cuentas').length).toBe(2);
    expect(texto()).toContain('Actualizado: 14/12/2026');
    expect(texto()).toContain('Facebook no da los guardados');
    expect(texto()).toContain('Alcance por video');
    expect(texto()).toContain('Espectadores por video');
  });

  it('mientras llega dice que carga, y si falla ofrece reintentar sin inventar datos', async () => {
    api.tablero.mockRejectedValueOnce(new HttpErrorResponse({ status: 500, error: { detail: 'Se cayó el CRM' } }));
    await montar();
    expect(texto()).toContain('Se cayó el CRM');
    expect(el().querySelector('app-tabla-cuentas')).toBeNull();
    (el().querySelector('.error-aviso button') as HTMLButtonElement).click();
    await asentar();
    expect(el().querySelectorAll('app-tabla-cuentas').length).toBe(2);
  });

  it('el periodo vuelve a pedir el tablero', async () => {
    await montar();
    const botones = [...el().querySelectorAll('app-selector-segmentado button')] as HTMLButtonElement[];
    botones.find((b) => b.textContent?.includes('90 días'))!.click();
    await asentar();
    expect(api.tablero).toHaveBeenLastCalledWith(90);
  });

  it('el filtro de marca deja solo las cuentas de esa marca, con «Sin marca» para las que no la tienen', async () => {
    await montar();
    const select = el().querySelector('select') as HTMLSelectElement;
    expect([...select.options].map((o) => o.textContent?.trim())).toEqual(['Todas las marcas', 'Escuela', 'Renaser', 'Sin marca']);
    select.value = 'm2';
    select.dispatchEvent(new Event('change'));
    await asentar();
    const nombres = () => [...el().querySelectorAll('tbody th a')].map((a) => a.textContent?.trim());
    expect(nombres()).toEqual(['@cuenta_dos']);
    expect(el().querySelector('#h-facebook')).toBeNull();
    select.value = '__sin_marca__';
    select.dispatchEvent(new Event('change'));
    await asentar();
    expect(nombres()).toEqual(['@cuenta_tres']);
  });

  it('primera lectura en curso: no hay tablero, hay una explicación', async () => {
    api.tablero.mockResolvedValue(tablero({ cuentas: [], lectura: lectura({ enCurso: true, ultimaCompleta: null }) }));
    await montar();
    expect(texto()).toContain('Estamos haciendo la primera lectura');
    expect(texto()).toContain('Todavía no hay una lectura completa');
    expect(el().querySelector('table')).toBeNull();
  });

  it('sin cuentas y sin lectura en curso, invita a actualizar', async () => {
    api.tablero.mockResolvedValue(tablero({ cuentas: [], lectura: lectura({ ultimaCompleta: null }) }));
    await montar();
    expect(texto()).toContain('Toca «Actualizar ahora»');
  });

  it('con una lectura que falló sigue mostrando los datos y dice qué cuenta falló', async () => {
    api.tablero.mockResolvedValue(
      tablero({
        lectura: lectura({
          fallos: [{ red: 'INSTAGRAM', cuentaId: '2', nombre: '@cuenta_dos', motivo: 'Meta limitó las consultas', ultimaBuena: '2026-12-13T11:00:00Z' }],
        }),
      }),
    );
    await montar();
    expect(el().querySelectorAll('app-tabla-cuentas').length).toBe(2);
    expect(texto()).toContain('@cuenta_dos (Instagram): Meta limitó las consultas');
    expect(texto()).toContain('Última lectura buena: 13/12/2026');
  });

  it('con el módulo apagado (404) lo dice y no inventa nada', async () => {
    api.tablero.mockRejectedValue(new HttpErrorResponse({ status: 404 }));
    await montar();
    expect(texto()).toContain('El análisis de contenido está apagado');
  });

  it('«Actualizar ahora» lanza la lectura, avisa y el botón queda ocupado mientras dura', async () => {
    api.tablero
      .mockResolvedValueOnce(tablero())
      .mockResolvedValue(tablero({ lectura: lectura({ enCurso: true }) }));
    await montar();
    const boton = () => el().querySelector('.actualizar') as HTMLButtonElement;
    expect(boton().getAttribute('aria-disabled')).toBe('false');
    boton().click();
    await asentar();
    expect(api.actualizarAhora).toHaveBeenCalledTimes(1);
    expect(texto()).toContain('empezamos a leer tus cuentas');
    expect(boton().getAttribute('aria-disabled')).toBe('true');
    expect(boton().textContent).toContain('Leyendo…');
    boton().click();
    await asentar();
    expect(api.actualizarAhora).toHaveBeenCalledTimes(1);
  });

  it('si ya había una lectura (409) lo dice con otras palabras', async () => {
    api.actualizarAhora.mockResolvedValue('EN_CURSO');
    await montar();
    (el().querySelector('.actualizar') as HTMLButtonElement).click();
    await asentar();
    expect(texto()).toContain('Ya hay una lectura en curso');
  });

  it('si «Actualizar ahora» falla, dice por qué y no toca lo que se ve', async () => {
    api.actualizarAhora.mockRejectedValue(new HttpErrorResponse({ status: 500, error: { detail: 'Meta no respondió' } }));
    await montar();
    (el().querySelector('.actualizar') as HTMLButtonElement).click();
    await asentar();
    expect(texto()).toContain('Meta no respondió');
    expect(el().querySelectorAll('app-tabla-cuentas').length).toBe(2);
  });

  it('mientras hay una lectura en curso pregunta cada tanto, y deja de preguntar al salir', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
    api.tablero
      .mockResolvedValueOnce(tablero({ lectura: lectura({ enCurso: true }) }))
      .mockResolvedValue(tablero());
    f = TestBed.createComponent(AnalisisTableroPage);
    f.detectChanges();
    await vi.advanceTimersByTimeAsync(0);
    expect(api.tablero).toHaveBeenCalledTimes(1);
    await vi.advanceTimersByTimeAsync(SONDEO_LECTURA_MS);
    expect(api.tablero).toHaveBeenCalledTimes(2);
    // Ya terminó: no sigue preguntando.
    await vi.advanceTimersByTimeAsync(SONDEO_LECTURA_MS * 3);
    expect(api.tablero).toHaveBeenCalledTimes(2);

    api.tablero.mockResolvedValue(tablero({ lectura: lectura({ enCurso: true }) }));
    f.componentInstance['dias'].set(90);
    f.detectChanges();
    await vi.advanceTimersByTimeAsync(0);
    const antes = api.tablero.mock.calls.length;
    f.destroy();
    await vi.advanceTimersByTimeAsync(SONDEO_LECTURA_MS * 3);
    expect(api.tablero.mock.calls.length).toBe(antes);
  });
});
