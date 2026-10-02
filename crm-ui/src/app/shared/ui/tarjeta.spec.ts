import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { beforeEach, describe, expect, it } from 'vitest';
import { EstadoTarjeta, Tarjeta } from './tarjeta';

@Component({
  imports: [Tarjeta],
  template: `
    <app-tarjeta titulo="Actividad reciente" [estado]="estado()" [verTodo]="verTodo()" (reintentar)="reintentos = reintentos + 1">
      <button acciones type="button">Esta semana</button>
      <p class="contenido">Mensaje de Ana Torres</p>
    </app-tarjeta>
  `,
})
class Anfitrion {
  readonly estado = signal<EstadoTarjeta>('listo');
  readonly verTodo = signal<string | null>('/inicio/actividad');
  reintentos = 0;
}

describe('Tarjeta', () => {
  beforeEach(() => TestBed.configureTestingModule({ providers: [provideRouter([])] }));

  function montar(estado: EstadoTarjeta = 'listo') {
    const f = TestBed.createComponent(Anfitrion);
    f.componentInstance.estado.set(estado);
    f.detectChanges();
    return { f, el: f.nativeElement as HTMLElement };
  }

  it('muestra el título como encabezado de la sección, las acciones, el «Ver todo» y el contenido', () => {
    const { el } = montar();
    const seccion = el.querySelector('section')!;
    const titulo = el.querySelector('h2')!;
    expect(titulo.textContent?.trim()).toBe('Actividad reciente');
    expect(seccion.getAttribute('aria-labelledby')).toBe(titulo.id);
    expect(el.querySelector('[acciones]')?.textContent).toContain('Esta semana');
    expect(el.querySelector('a.ver-todo')?.getAttribute('href')).toBe('/inicio/actividad');
    expect(el.querySelector('.contenido')?.textContent).toContain('Ana Torres');
  });

  it('sin ruta no hay «Ver todo»', () => {
    const f = TestBed.createComponent(Anfitrion);
    f.componentInstance.verTodo.set(null);
    f.detectChanges();
    expect(f.nativeElement.querySelector('a.ver-todo')).toBeNull();
  });

  it('mientras carga enseña el esqueleto, no el contenido, y lo anuncia', () => {
    const { el } = montar('cargando');
    expect(el.querySelector('section')?.getAttribute('aria-busy')).toBe('true');
    expect(el.querySelectorAll('.esqueleto').length).toBeGreaterThan(0);
    expect(el.querySelector('.contenido')).toBeNull();
    expect(el.textContent).toContain('Cargando Actividad reciente');
  });

  it('si falla, lo dice en su sitio y deja reintentar sin tocar el resto', () => {
    const { f, el } = montar('error');
    expect(el.querySelector('[role="status"]')?.textContent).toContain('No pudimos cargar');
    expect(el.querySelector('.contenido')).toBeNull();
    (el.querySelector('.error button') as HTMLButtonElement).click();
    expect(f.componentInstance.reintentos).toBe(1);
  });
});
