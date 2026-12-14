import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { describe, expect, it } from 'vitest';
import { FilaCuenta, Red } from '../../core/analisis-contenido/modelos';
import { fila, medida, tablero } from './prueba-datos';
import { TablaCuentas, columnasDe } from './tabla-cuentas';

@Component({ template: '' })
class Vacia {}

function montar(red: Red, filas: FilaCuenta[]) {
  TestBed.configureTestingModule({ providers: [provideRouter([{ path: '**', component: Vacia }])] });
  const f = TestBed.createComponent(TablaCuentas);
  f.componentRef.setInput('red', red);
  f.componentRef.setInput('filas', filas);
  f.detectChanges();
  const el = f.nativeElement as HTMLElement;
  const nombres = () => [...el.querySelectorAll('tbody th a')].map((a) => a.textContent?.trim());
  const encabezado = (t: string) =>
    [...el.querySelectorAll('thead th')].find((th) => th.textContent?.includes(t))! as HTMLElement;
  return { f, el, nombres, encabezado };
}

describe('TablaCuentas', () => {
  const ig = tablero().cuentas.filter((c) => c.red === 'INSTAGRAM');

  it('las columnas de Instagram dicen «Alcance» y las de Facebook «Espectadores» (FR-015)', () => {
    expect(columnasDe('INSTAGRAM').map((c) => c.titulo)).toEqual([
      'Cuenta', 'Seguidores', 'Publicaciones', 'Interés en videos', 'Interés en flyers', 'Alcance por video', 'Alcance por flyer', 'Sin publicar',
    ]);
    expect(columnasDe('FACEBOOK').map((c) => c.titulo).slice(5, 7)).toEqual(['Espectadores por video', 'Espectadores por flyer']);
  });

  it('pinta las filas de la maqueta, con números de Perú y «No disponible» en lugar de 0', () => {
    const { el, nombres } = montar('INSTAGRAM', ig);
    expect(nombres()).toEqual(['@cuenta_uno', '@cuenta_dos', '@cuenta_tres']);
    const texto = (el.textContent ?? '').replace(/\s+/g, ' ');
    expect(texto).toContain('12,400');
    expect(texto).toContain('3.1');
    expect(texto).toContain('2 días');
    expect(texto).toContain('12 días');
    expect(texto).toContain('44 días');
    const tercera = el.querySelectorAll('tbody tr')[2].textContent!.replace(/\s+/g, ' ');
    expect(tercera).toContain('No disponible');
    expect(tercera).toContain('muestra chica');
    expect(tercera).not.toMatch(/\b0\.0\b/);
  });

  it('cada cuenta enlaza a su detalle con la red en minúscula', () => {
    const { el } = montar('INSTAGRAM', ig);
    expect(el.querySelector('tbody th a')?.getAttribute('href')).toBe('/analisis-contenido/instagram/17841400000000001');
  });

  it('y la de una página de Facebook, con facebook', () => {
    const { el } = montar('FACEBOOK', [fila({ red: 'FACEBOOK', cuentaId: 'p1', nombre: 'Página uno' })]);
    expect(el.querySelector('tbody th a')?.getAttribute('href')).toBe('/analisis-contenido/facebook/p1');
  });

  it('usa th con scope y los encabezados son botones reales con aria-sort', () => {
    const { el, encabezado } = montar('INSTAGRAM', ig);
    expect([...el.querySelectorAll('thead th')].every((th) => th.getAttribute('scope') === 'col')).toBe(true);
    expect(el.querySelector('tbody th')?.getAttribute('scope')).toBe('row');
    expect(encabezado('Seguidores').getAttribute('aria-sort')).toBe('descending');
    expect(encabezado('Cuenta').getAttribute('aria-sort')).toBe('none');
    expect(encabezado('Cuenta').querySelector('button')).not.toBeNull();
  });

  it('se ordena por cualquier columna y al tocar la misma se invierte', () => {
    const { f, nombres, encabezado } = montar('INSTAGRAM', ig);
    const tocar = (t: string) => {
      (encabezado(t).querySelector('button') as HTMLButtonElement).click();
      f.detectChanges();
    };
    tocar('Cuenta');
    expect(nombres()).toEqual(['@cuenta_dos', '@cuenta_tres', '@cuenta_uno'].sort());
    expect(encabezado('Cuenta').getAttribute('aria-sort')).toBe('ascending');
    tocar('Cuenta');
    expect(nombres()).toEqual(['@cuenta_uno', '@cuenta_tres', '@cuenta_dos']);
    tocar('Sin publicar');
    expect(nombres()).toEqual(['@cuenta_tres', '@cuenta_dos', '@cuenta_uno']);
    expect(encabezado('Sin publicar').getAttribute('aria-sort')).toBe('descending');
    // «No disponible» va siempre al final, sea cual sea el sentido.
    tocar('Alcance por video');
    expect(nombres()[2]).toBe('@cuenta_tres');
    tocar('Alcance por video');
    expect(nombres()[2]).toBe('@cuenta_tres');
  });

  it('una cuenta sin publicaciones lo dice en su fila', () => {
    const { el } = montar('INSTAGRAM', [fila({ publicaciones: 0, interesVideo: medida(null, 0), diasSinPublicar: 80 })]);
    expect(el.textContent).toContain('Sin publicaciones en este periodo');
    expect(el.textContent).toContain('80 días');
  });

  it('días sin publicar nulo dice «No disponible», no 0 días', () => {
    const { el } = montar('INSTAGRAM', [fila({ diasSinPublicar: null })]);
    const ultima = [...el.querySelectorAll('tbody td')].at(-1)!;
    expect(ultima.textContent?.trim()).toBe('No disponible');
  });
});
