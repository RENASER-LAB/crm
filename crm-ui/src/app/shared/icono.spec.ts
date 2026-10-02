import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { CANALES, ORDEN_CANALES } from './canales';
import { Icono, NombreIcono } from './icono';

@Component({
  imports: [Icono],
  template: `<app-icono [nombre]="nombre()" />`,
})
class Anfitrion {
  readonly nombre = signal<NombreIcono>('inicio');
}

/** Los que añadió el rediseño (specs/004, T007). */
const NUEVOS: readonly NombreIcono[] = [
  'buscar', 'campana', 'desplegar', 'menu', 'descargar', 'llamadas', 'tickets', 'redes', 'equipo', 'conocimiento',
  'whatsapp', 'facebook', 'instagram', 'tiktok',
];

function pintar(nombre: NombreIcono) {
  const f = TestBed.createComponent(Anfitrion);
  f.componentInstance.nombre.set(nombre);
  f.detectChanges();
  return f.nativeElement.querySelector('svg') as SVGSVGElement;
}

describe('Icono', () => {
  it.each(NUEVOS)('«%s» se dibuja con trazos', (nombre) => {
    const svg = pintar(nombre);
    const trazos = [...svg.querySelectorAll('path')].map((p) => p.getAttribute('d') ?? '');
    expect(trazos.length).toBeGreaterThan(0);
    for (const d of trazos) expect(d).toMatch(/^M/);
  });

  it('es siempre decorativo y del color del texto: lo que se lee es el texto de al lado', () => {
    const svg = pintar('whatsapp');
    expect(svg.getAttribute('aria-hidden')).toBe('true');
    expect(svg.getAttribute('focusable')).toBe('false');
    expect(svg.getAttribute('stroke')).toBe('currentColor');
  });
});

describe('canales', () => {
  it('cada canal tiene su etiqueta, su icono y sus dos colores', () => {
    expect(ORDEN_CANALES[0]).toBe('WHATSAPP');
    for (const canal of ORDEN_CANALES) {
      const d = CANALES[canal];
      expect(d.etiqueta.length).toBeGreaterThan(0);
      expect(pintar(d.icono).querySelectorAll('path').length).toBeGreaterThan(0);
      expect(d.color).toMatch(/^var\(--canal-[a-z]+\)$/);
      expect(d.colorSobreOscuro).toMatch(/^var\(--canal-[a-z]+-sobre-oscuro\)$/);
    }
  });
});
