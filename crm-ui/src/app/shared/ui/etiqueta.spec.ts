import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { NombreIcono } from '../icono';
import { Etiqueta, TonoEtiqueta } from './etiqueta';

@Component({
  imports: [Etiqueta],
  template: `<app-etiqueta [texto]="texto()" [tono]="tono()" [icono]="icono()" />`,
})
class Anfitrion {
  readonly texto = signal('Confirmado');
  readonly tono = signal<TonoEtiqueta>('info');
  readonly icono = signal<NombreIcono | null>(null);
}

describe('Etiqueta', () => {
  it('lleva siempre el texto, con su tono y el texto completo al pasar el puntero', () => {
    const f = TestBed.createComponent(Anfitrion);
    f.detectChanges();
    const el: HTMLElement = f.nativeElement.querySelector('app-etiqueta');
    expect(el.textContent?.trim()).toBe('Confirmado');
    expect(el.classList).toContain('info');
    expect(el.getAttribute('title')).toBe('Confirmado');
    expect(el.querySelector('app-icono')).toBeNull();
  });

  it('el icono es opcional y decorativo: el texto es el que se lee', () => {
    const f = TestBed.createComponent(Anfitrion);
    f.componentInstance.icono.set('enlace');
    f.componentInstance.tono.set('acento');
    f.detectChanges();
    const el: HTMLElement = f.nativeElement.querySelector('app-etiqueta');
    expect(el.querySelector('app-icono svg')?.getAttribute('aria-hidden')).toBe('true');
    expect(el.textContent?.trim()).toBe('Confirmado');
    expect(el.classList).toContain('acento');
  });
});
