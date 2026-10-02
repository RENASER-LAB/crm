import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { Avatar, TONOS_AVATAR, iniciales, tonoDe } from './avatar';

@Component({
  imports: [Avatar],
  template: `<app-avatar [nombre]="nombre()" [describir]="describir()" tamano="sm" />`,
})
class Anfitrion {
  readonly nombre = signal('Ana Torres');
  readonly describir = signal(false);
}

describe('iniciales', () => {
  it('toma la primera letra de la primera y de la última palabra', () => {
    expect(iniciales('Ana Torres')).toBe('AT');
    expect(iniciales('Ana de la Torre')).toBe('AT');
    expect(iniciales('  ana   ')).toBe('A');
    expect(iniciales('ñandú Ávila')).toBe('ÑÁ');
  });

  it('sin ninguna letra (un teléfono, vacío o nulo) muestra «?» en vez de inventar', () => {
    expect(iniciales('+51 987 654 321')).toBe('?');
    expect(iniciales('')).toBe('?');
    expect(iniciales(null)).toBe('?');
  });
});

describe('tonoDe', () => {
  it('da siempre el mismo tono al mismo nombre, sin importar tildes, mayúsculas ni espacios', () => {
    expect(tonoDe('José Pérez')).toBe(tonoDe('jose  perez '));
  });

  it('reparte los nombres entre los seis tonos', () => {
    const nombres = ['Ana Torres', 'Luis Ramos', 'María Quispe', 'Jorge Salas', 'Rosa Huamán', 'Pedro Díaz',
      'Lucía Vega', 'Carlos Rojas', 'Elena Cruz', 'Miguel Flores', 'Sofía León', 'Diego Paredes'];
    const tonos = new Set(nombres.map(tonoDe));
    for (const t of tonos) {
      expect(t).toBeGreaterThanOrEqual(1);
      expect(t).toBeLessThanOrEqual(TONOS_AVATAR);
    }
    expect(tonos.size).toBeGreaterThan(3);
  });
});

describe('Avatar', () => {
  it('muestra las iniciales con el tono y el tamaño, y es decorativo por defecto', () => {
    const f = TestBed.createComponent(Anfitrion);
    f.detectChanges();
    const el: HTMLElement = f.nativeElement.querySelector('app-avatar');
    expect(el.textContent?.trim()).toBe('AT');
    expect(el.classList).toContain(`tono-${tonoDe('Ana Torres')}`);
    expect(el.classList).toContain('sm');
    expect(el.getAttribute('aria-hidden')).toBe('true');
    expect(el.hasAttribute('role')).toBe(false);
  });

  it('si va solo, dice de quién es', () => {
    const f = TestBed.createComponent(Anfitrion);
    f.componentInstance.describir.set(true);
    f.detectChanges();
    const el: HTMLElement = f.nativeElement.querySelector('app-avatar');
    expect(el.getAttribute('role')).toBe('img');
    expect(el.getAttribute('aria-label')).toBe('Ana Torres');
    expect(el.hasAttribute('aria-hidden')).toBe(false);
  });
});
