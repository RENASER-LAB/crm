import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { CalificacionPersona } from './calificacion-persona';

const C = {
  marcaId: 'm1', marca: 'Marca A', temperatura: 'CALIENTE' as const, dolor: 'No llega a fin de mes', negocio: 'Tienda', notas: null,
  origen: 'AGENTE' as const, actualizadaEn: '2026-11-25T10:00:00Z',
};

describe('CalificacionPersona (spec 041, U-05)', () => {
  it('muestra por marca la temperatura, el negocio y el dolor, y quién lo anotó', () => {
    const f = TestBed.createComponent(CalificacionPersona);
    f.componentRef.setInput('calificaciones', [C, { ...C, marcaId: 'm2', marca: 'Marca B', temperatura: null, dolor: null, origen: 'PANEL' }]);
    f.detectChanges();
    const t = (f.nativeElement as HTMLElement).textContent ?? '';
    expect(t).toContain('Marca A');
    expect(t).toContain('Caliente');
    expect(t).toContain('No llega a fin de mes');
    expect(t).toContain('Lo anotó el agente');
    expect(t).toContain('Lo anotó el equipo');
    expect(f.nativeElement.querySelectorAll('[data-calificacion]').length).toBe(2);
  });
});
