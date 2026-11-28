import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { Redacciones } from './redacciones';

@Component({ imports: [Redacciones], template: `<app-redacciones [valores]="v()" etiqueta="Mensaje" (cambio)="v.set($event)" />` })
class Anfitrion {
  v = signal<string[]>(['Hola']);
}

describe('Redacciones (spec 044, G9)', () => {
  function pintar() {
    const f = TestBed.createComponent(Anfitrion);
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    const cajas = () => [...el.querySelectorAll<HTMLTextAreaElement>('textarea')];
    const boton = (t: string) => [...el.querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.includes(t));
    return { f, el, cajas, boton };
  }

  it('una sola redacción es lo de siempre: una caja y sin «Quitar»', () => {
    const { cajas, boton } = pintar();
    expect(cajas()).toHaveLength(1);
    expect(boton('Quitar')).toBeUndefined();
  });

  it('agrega hasta 3 redacciones y entonces ya no deja más', () => {
    const { f, cajas, boton } = pintar();
    boton('Agregar otra redacción')!.click();
    f.detectChanges();
    boton('Agregar otra redacción')!.click();
    f.detectChanges();
    expect(cajas()).toHaveLength(3);
    expect(f.componentInstance.v()).toEqual(['Hola', '', '']);
    expect(boton('Agregar otra redacción')).toBeUndefined();
  });

  it('escribir devuelve la lista y quitar saca solo esa redacción', () => {
    const { f, cajas, boton } = pintar();
    boton('Agregar otra redacción')!.click();
    f.detectChanges();
    const segunda = cajas()[1];
    segunda.value = 'Buenas';
    segunda.dispatchEvent(new Event('input'));
    f.detectChanges();
    expect(f.componentInstance.v()).toEqual(['Hola', 'Buenas']);
    boton('Quitar')!.click();
    f.detectChanges();
    expect(f.componentInstance.v()).toEqual(['Hola']);
  });

  it('muestra cuántos caracteres lleva cada redacción', () => {
    const { el } = pintar();
    expect(el.textContent).toContain('4 / 1024');
  });
});
