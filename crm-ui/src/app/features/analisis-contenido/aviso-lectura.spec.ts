import { Component, input } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { EstadoLectura, Red } from '../../core/analisis-contenido/modelos';
import { AvisoLectura } from './aviso-lectura';
import { lectura } from './prueba-datos';

@Component({
  imports: [AvisoLectura],
  template: `<app-aviso-lectura [lectura]="l()" [solo]="solo()" />`,
})
class Anfitrion {
  readonly l = input.required<EstadoLectura>();
  readonly solo = input<{ red: Red; cuentaId: string } | null>(null);
}

function pintar(l: EstadoLectura, solo: { red: Red; cuentaId: string } | null = null) {
  const f = TestBed.createComponent(Anfitrion);
  f.componentRef.setInput('l', l);
  f.componentRef.setInput('solo', solo);
  f.detectChanges();
  return (f.nativeElement as HTMLElement).textContent?.replace(/\s+/g, ' ') ?? '';
}

describe('AvisoLectura', () => {
  it('sin lectura en curso y sin fallos no dice nada', () => {
    expect(pintar(lectura()).trim()).toBe('');
  });

  it('si falta la clave o no vale, lo dice aunque no haya cuentas (FR-029)', () => {
    const t = pintar(lectura({ ultimaCompleta: null, problema: 'Falta la clave de Meta en el servidor' }));
    expect(t).toMatch(/No se pudo leer Meta en el último intento\.\s*Falta la clave de Meta en el servidor\./);
    expect(t).not.toContain('lo último que se leyó bien');
    expect(pintar(lectura({ problema: 'La clave venció.' }))).toContain('La clave venció. Mientras tanto verás lo último que se leyó bien.');
  });

  it('avisa si la clave vence o le falta un permiso (FR-030)', () => {
    expect(pintar(lectura({ avisoClave: 'A la clave le falta el permiso read_insights' }))).toContain('le falta el permiso read_insights.');
  });

  it('dice que hay una lectura en curso', () => {
    expect(pintar(lectura({ enCurso: true }))).toContain('Estamos leyendo tus cuentas en Meta');
  });

  it('dice qué cuenta falló, por qué y la fecha de su última lectura buena', () => {
    const t = pintar(
      lectura({
        fallos: [
          { red: 'INSTAGRAM', cuentaId: '1', nombre: '@cuenta_uno', motivo: 'Meta limitó las consultas', ultimaBuena: '2026-12-13T11:00:00Z' },
          { red: 'FACEBOOK', cuentaId: 'p', nombre: 'Página uno', motivo: 'La clave no tiene permiso', ultimaBuena: null },
        ],
      }),
    );
    expect(t).toContain('No se pudieron leer 2 cuentas');
    expect(t).toContain('@cuenta_uno (Instagram): Meta limitó las consultas. Última lectura buena: 13/12/2026');
    expect(t).toContain('Página uno (Facebook): La clave no tiene permiso. Todavía no hay una lectura buena de esta cuenta.');
  });

  it('no duplica el punto si el motivo ya lo trae', () => {
    const t = pintar(lectura({ fallos: [{ red: 'INSTAGRAM', cuentaId: '1', nombre: '@a', motivo: 'La clave venció.', ultimaBuena: null }] }));
    expect(t).toContain('La clave venció. Todavía');
    expect(t).not.toContain('..');
  });

  it('en el detalle solo cuenta el fallo de esa cuenta', () => {
    const l = lectura({
      fallos: [
        { red: 'INSTAGRAM', cuentaId: '1', nombre: '@cuenta_uno', motivo: 'x', ultimaBuena: null },
        { red: 'INSTAGRAM', cuentaId: '2', nombre: '@cuenta_dos', motivo: 'y', ultimaBuena: null },
      ],
    });
    const t = pintar(l, { red: 'INSTAGRAM', cuentaId: '2' });
    expect(t).toContain('@cuenta_dos');
    expect(t).not.toContain('@cuenta_uno');
    expect(pintar(l, { red: 'FACEBOOK', cuentaId: '2' }).trim()).toBe('');
  });
});
