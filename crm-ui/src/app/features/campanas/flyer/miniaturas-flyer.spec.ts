import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';
import type { FlyerVista, VersionFlyer } from '../../../core/api/models';
import { MiniaturasFlyer } from './miniaturas-flyer';

const CONTENIDO = {
  antetitulo: 'Sesión privada',
  titular: 'Resuelves lo de todos',
  titularAcento: 'y lo tuyo sigue esperando',
  bajada: 'Una tarde para mirar tus prioridades con calma.',
  puntos: ['Un plan'],
  accion: 'Reserva tu lugar',
};
const version = (
  id: string,
  numero: number,
  angulo: VersionFlyer['angulo'],
  diseno: VersionFlyer['diseno'],
) =>
  ({
    id,
    numero,
    angulo,
    diseno,
    contenido: CONTENIDO,
    hallazgos: [],
    bloqueada: false,
  }) as VersionFlyer;
const CUATRO = [
  version('v1', 1, 'ESPEJO', 'EDITORIAL'),
  version('v2', 2, 'RECUPERA', 'DORADO'),
  version('v3', 3, 'CASO', 'CLARO'),
  version('v4', 4, 'ESPEJO', 'RETRATO'),
];
const VISTA = {
  campanaId: 'c1',
  marca: { nombre: 'RENASER' },
  programa: 'Sistema de alto rendimiento',
  datos: [
    { etiqueta: 'FECHA', valor: 'sábado 17 de octubre' },
    { etiqueta: 'HORA', valor: '5:00 p. m.' },
    { etiqueta: 'SEDE', valor: 'Auditorio Umacollo' },
  ],
  versionEnUso: CUATRO[0],
  versiones: [
    { id: 'v4', numero: 4 },
    { id: 'v3', numero: 3, veredicto: 'NO_SIRVE' },
    { id: 'v2', numero: 2, bloqueada: true },
    { id: 'v1', numero: 1, enUso: true },
  ],
} as FlyerVista;

@Component({
  imports: [MiniaturasFlyer],
  template: `<app-miniaturas-flyer
    [vista]="vista()"
    [versiones]="versiones"
    [abierta]="abierta()"
    (abrir)="abiertas.push($event)"
  />`,
})
class Anfitrion {
  readonly vista = signal(VISTA);
  readonly versiones = CUATRO;
  readonly abierta = signal<string | null>('v2');
  readonly abiertas: string[] = [];
}

/** Las miniaturas de una generación (specs/003, US6, R18, T060). */
describe('MiniaturasFlyer', () => {
  let f: ComponentFixture<Anfitrion>;
  const minis = () => [
    ...(f.nativeElement as HTMLElement).querySelectorAll<HTMLButtonElement>('.miniatura'),
  ];

  beforeEach(() => {
    f = TestBed.createComponent(Anfitrion);
    f.detectChanges();
  });

  it('una por versión, en su orden, con su número, ángulo y diseño, compuesta sin red', () => {
    expect(minis().map((m) => m.querySelector('strong')?.textContent?.trim())).toEqual([
      'v1 · El espejo',
      'v2 · Lo que recupera',
      'v3 · El caso',
      'v4 · El espejo',
    ]);
    expect(minis().map((m) => m.querySelector('small')?.textContent?.trim())).toEqual([
      'editorial',
      'dorado',
      'claro',
      'retrato',
    ]);
    const svgs = minis().map((m) => m.querySelector('svg')!);
    expect(svgs.every((s) => s.getAttribute('viewBox') === '0 0 1080 1350')).toBe(true);
    expect(svgs[0].outerHTML).toContain("'Instrument Serif'");
    expect(svgs[1].outerHTML).toContain("'Playfair Display'");
    expect(svgs[3].outerHTML).toContain('retrato-columna');
    // Cada una con sus propios id: varias en la página no se pisan los degradados.
    const ids = svgs.flatMap((s) => [...s.querySelectorAll('[id]')].map((e) => e.id));
    expect(new Set(ids).size).toBe(ids.length);
  });

  it('su estado sale del resumen del flyer: en uso, con hallazgos o «no sirve»', () => {
    expect(minis().map((m) => m.querySelector('.estado')?.textContent?.trim() ?? '')).toEqual([
      'En uso',
      'Con hallazgos',
      'No sirve',
      '',
    ]);
  });

  it('la abierta se marca y tocar otra pide abrirla', () => {
    expect(minis().map((m) => m.getAttribute('aria-pressed'))).toEqual([
      'false',
      'true',
      'false',
      'false',
    ]);
    minis()[3].click();
    expect(f.componentInstance.abiertas).toEqual(['v4']);
  });
});
