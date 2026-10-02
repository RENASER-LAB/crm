import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { EstadoVacio } from './estado-vacio';

@Component({
  imports: [EstadoVacio],
  template: `
    <app-estado-vacio titulo="Todavía no hay leads esta semana"
                      texto="Aparecen cuando alguien escribe por WhatsApp o se inscribe en una landing." icono="interesados">
      <a href="/eventos/nuevo">Crear evento</a>
    </app-estado-vacio>
    <app-estado-vacio id="sin-accion" titulo="Sin actividad" />
  `,
})
class Anfitrion {}

describe('EstadoVacio', () => {
  it('dice qué irá ahí y cómo llenarlo, con su acción', () => {
    const f = TestBed.createComponent(Anfitrion);
    f.detectChanges();
    const el: HTMLElement = f.nativeElement.querySelector('app-estado-vacio');
    expect(el.querySelector('.titulo')?.textContent).toBe('Todavía no hay leads esta semana');
    expect(el.querySelector('.texto')?.textContent).toContain('WhatsApp');
    expect(el.querySelector('app-icono')).not.toBeNull();
    expect(el.querySelector('.accion a')?.textContent).toBe('Crear evento');
    // Nunca un número: el estado vacío no enseña ceros que parezcan resultados.
    expect(el.textContent).not.toMatch(/\d/);
  });

  it('el texto, el icono y la acción son opcionales', () => {
    const f = TestBed.createComponent(Anfitrion);
    f.detectChanges();
    const el: HTMLElement = f.nativeElement.querySelector('#sin-accion');
    expect(el.querySelector('.titulo')?.textContent).toBe('Sin actividad');
    expect(el.querySelector('.texto')).toBeNull();
    expect(el.querySelector('app-icono')).toBeNull();
  });
});
