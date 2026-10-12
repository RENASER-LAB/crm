import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import type { Angulo, Contenido, VersionFlyer } from '../../../core/api/models';
import { SettingsStore } from '../../../core/settings/settings-store';
import { EditorContenido, caracteres, limpio, palabras } from './editor-contenido';

const BASE = '/api/admin/campanas/c1/flyer';
const V1: VersionFlyer = {
  id: 'v1',
  numero: 1,
  angulo: 'ESPEJO',
  origen: 'IA',
  fotoIdeal: 'Mujer de 45 años mirando por la ventana, tranquila',
  contenido: {
    antetitulo: 'SESIÓN PRIVADA',
    titular: 'Resuelves lo de todos',
    titularAcento: 'y lo tuyo espera',
    bajada: 'Una tarde para mirar tus prioridades con calma.',
    pregunta: null,
    etiquetas: ['MENTE', 'RUMBO'],
    puntos: ['Tus prioridades, claras', 'Un plan para 90 días'],
    accion: 'RESERVA TU LUGAR',
    pie: null,
    notaMargen: 'Lo que nadie te pregunta',
  },
};

@Component({
  imports: [EditorContenido],
  template: `<app-editor-contenido
    campanaId="c1"
    [base]="base"
    [anguloInicial]="angulo"
    (borrador)="borradores.push($event)"
    (anguloElegido)="angulos.push($event)"
    (guardada)="guardadas.push($event)"
    (cancelado)="cancelados.set(cancelados() + 1)"
  />`,
})
class Anfitrion {
  base: VersionFlyer | null = null;
  angulo: Angulo = 'RECUPERA';
  readonly borradores: Contenido[] = [];
  readonly angulos: Angulo[] = [];
  readonly guardadas: VersionFlyer[] = [];
  readonly cancelados = signal(0);
}

/** El editor a mano del flyer (specs/003, US4, T041), sin vista previa propia (specs/005, T010). */
describe('EditorContenido', () => {
  let http: HttpTestingController;
  let f: ComponentFixture<Anfitrion>;
  const el = () => f.nativeElement as HTMLElement;
  const campo = (nombre: string) =>
    el().querySelector<HTMLInputElement | HTMLTextAreaElement>(`[name="${nombre}"]`)!;
  /** El bloque de un campo: su etiqueta, su contador, su ayuda y su mensaje. */
  const etiquetaDe = (control: Element) => control.closest<HTMLElement>('.campo')!;
  const contador = (nombre: string) => etiquetaDe(campo(nombre)).querySelector('.contador')!;
  const mensaje = (nombre: string) =>
    etiquetaDe(campo(nombre)).querySelector('.mensaje')?.textContent?.trim() ?? '';
  const casilla = (grupo: 'Puntos' | 'Etiquetas', i: number) => {
    const fs = [...el().querySelectorAll('fieldset')].find((x) =>
      x.querySelector('legend')?.textContent?.startsWith(grupo),
    )!;
    return fs.querySelectorAll('input')[i];
  };
  const escribir = (control: HTMLInputElement | HTMLTextAreaElement, valor: string) => {
    control.value = valor;
    control.dispatchEvent(new Event('input'));
    f.detectChanges();
  };
  const boton = (etiqueta: string) =>
    [...el().querySelectorAll('button')].find((b) => b.textContent?.trim() === etiqueta);
  const asentar = async () => {
    await new Promise((r) => setTimeout(r));
    f.detectChanges();
  };

  function crear(base: VersionFlyer | null = null) {
    f = TestBed.createComponent(Anfitrion);
    f.componentInstance.base = base;
    f.detectChanges();
  }

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    TestBed.inject(SettingsStore).staffUsuario.set('');
  });

  afterEach(() => http.verify());

  it('cuenta como el servidor: una tilde o un emoji es un carácter, y los espacios de más no cuentan', () => {
    expect(caracteres('Decisión 🙂')).toBe(10);
    expect(caracteres('Decisión')).toBe(8);
    expect(caracteres('  dos   espacios  ')).toBe(12);
    expect(palabras('  auto-liderazgo   20 años ')).toBe(3);
    expect(palabras('   ')).toBe(0);
    expect(limpio('  a   b ')).toBe('a b');
  });

  it('desde cero: los campos vacíos, el ángulo elegido y un contador con el límite de cada campo', () => {
    crear();
    expect(el().querySelector('select')!.value).toBe('RECUPERA');
    expect(contador('antetitulo').textContent?.trim()).toBe('0 palabras');
    expect(contador('titular').textContent?.trim()).toBe('0/45');
    expect(contador('titularAcento').textContent?.trim()).toBe('0/45');
    expect(contador('bajada').textContent?.trim()).toBe('0/100');
    expect(contador('pregunta').textContent?.trim()).toBe('0/70');
    expect(contador('accion').textContent?.trim()).toBe('0/30');
    expect(contador('pie').textContent?.trim()).toBe('0/60');
    expect(contador('fotoIdeal').textContent?.trim()).toBe('0/600');
    expect(etiquetaDe(casilla('Puntos', 0)).querySelector('.contador')?.textContent?.trim()).toBe(
      '0/46',
    );
    expect(el().querySelectorAll('fieldset input')).toHaveLength(6);
    expect(f.componentInstance.borradores.at(-1)).toMatchObject({ titular: '', puntos: [] });
  });

  it('corregir: parte de la versión, con su ángulo, sus puntos, sus etiquetas y su dirección de foto', () => {
    crear(V1);
    expect(el().querySelector('select')!.value).toBe('ESPEJO');
    expect(campo('titular').value).toBe('Resuelves lo de todos');
    expect(contador('titular').textContent?.trim()).toBe('21/45');
    expect(campo('fotoIdeal').value).toContain('Mujer de 45 años');
    expect(casilla('Puntos', 1).value).toBe('Un plan para 90 días');
    expect(casilla('Etiquetas', 1).value).toBe('RUMBO');
    expect(casilla('Etiquetas', 2).value).toBe('');
    expect(f.componentInstance.borradores.at(-1)?.titular).toBe('Resuelves lo de todos');
  });

  it('pasar un límite pone el contador en rojo y lo dice bajo el campo, pero deja guardar', () => {
    crear(V1);
    escribir(campo('titular'), 'x'.repeat(46));
    expect(contador('titular').classList).toContain('pasa');
    expect(mensaje('titular')).toBe('Tiene 46 caracteres; el máximo es 45.');
    expect(campo('titular').getAttribute('aria-invalid')).toBe('true');

    escribir(campo('antetitulo'), 'SESIÓN');
    expect(mensaje('antetitulo')).toBe('Tiene 1 palabra; van de 2 a 3.');
    escribir(casilla('Etiquetas', 0), 'mente clara');
    expect(etiquetaDe(casilla('Etiquetas', 0)).textContent).toContain(
      'Cada etiqueta es una sola palabra.',
    );
    escribir(casilla('Puntos', 0), 'p'.repeat(47));
    expect(etiquetaDe(casilla('Puntos', 0)).textContent).toContain('Tiene 47 caracteres');

    expect(boton('Guardar como versión nueva')?.disabled).toBe(false);
  });

  it('un titular de más de 8 palabras se avisa, sin impedir guardar', () => {
    crear(V1);
    escribir(campo('titular'), 'Llevas años decidiendo lo de todos');
    escribir(campo('titularAcento'), 'menos lo tuyo hoy');
    expect(el().textContent).toContain('El titular completo tiene 10 palabras');
    expect(el().textContent).toContain('sobran 2');
    expect(boton('Guardar como versión nueva')?.disabled).toBe(false);
  });

  it('el ángulo elegido sale al abrir y al cambiarlo, para que el lienzo use su diseño (T060)', () => {
    crear();
    expect(f.componentInstance.angulos).toEqual(['RECUPERA']);
    const select = el().querySelector('select')!;
    select.value = 'CASO';
    select.dispatchEvent(new Event('change'));
    f.detectChanges();
    expect(f.componentInstance.angulos).toEqual(['RECUPERA', 'CASO']);
  });

  it('no tiene vista previa propia: cada cambio sale por «borrador», ya limpio y sin casillas vacías, para el lienzo (specs/005, T010)', () => {
    crear();
    escribir(campo('titular'), '  Vuelve   a decidir ');
    escribir(casilla('Puntos', 1), 'Un plan');
    expect(el().querySelector('svg, .previa, .lienzo')).toBeNull();
    const ultimo = f.componentInstance.borradores.at(-1)!;
    expect(ultimo.titular).toBe('Vuelve a decidir');
    expect(ultimo.puntos).toEqual(['Un plan']);
    expect(ultimo.etiquetas).toBeNull();
    expect(ultimo.pregunta).toBeNull();
  });

  it('guardar crea la versión nueva a partir de la base; reintentar sin cambios repite el idPeticion', async () => {
    crear(V1);
    escribir(campo('bajada'), 'Una tarde para ordenar lo tuyo.');
    escribir(casilla('Etiquetas', 0), '');
    boton('Guardar como versión nueva')!.focus();
    boton('Guardar como versión nueva')!.click();
    f.detectChanges();
    // Mientras guarda: aria-disabled, y el foco se queda en «Guardando…» (T035).
    expect(boton('Guardando…')?.getAttribute('aria-disabled')).toBe('true');
    expect(document.activeElement).toBe(boton('Guardando…'));
    boton('Cancelar')!.click();
    f.detectChanges();
    expect(boton('Seguir escribiendo')).toBeUndefined();
    const primera = http.expectOne({ method: 'POST', url: `${BASE}/versiones/manual` });
    expect(primera.request.body).toEqual({
      idPeticion: expect.any(String),
      angulo: 'ESPEJO',
      versionBaseId: 'v1',
      fotoIdeal: 'Mujer de 45 años mirando por la ventana, tranquila',
      contenido: {
        antetitulo: 'SESIÓN PRIVADA',
        titular: 'Resuelves lo de todos',
        titularAcento: 'y lo tuyo espera',
        bajada: 'Una tarde para ordenar lo tuyo.',
        pregunta: null,
        etiquetas: ['RUMBO'],
        puntos: ['Tus prioridades, claras', 'Un plan para 90 días'],
        accion: 'RESERVA TU LUGAR',
        pie: null,
        notaMargen: 'Lo que nadie te pregunta',
      },
      actor: null,
    });
    const id = primera.request.body.idPeticion;
    primera.flush({}, { status: 0, statusText: 'Sin red' });
    await asentar();
    expect(el().querySelector('[role="alert"]')?.textContent).toContain(
      'No hay conexión con el CRM',
    );

    boton('Guardar como versión nueva')!.click();
    const reintento = http.expectOne(`${BASE}/versiones/manual`);
    expect(reintento.request.body.idPeticion).toBe(id);
    reintento.flush({}, { status: 500, statusText: 'Error' });
    await asentar();

    escribir(campo('pie'), 'Cupos limitados');
    boton('Guardar como versión nueva')!.click();
    const otra = http.expectOne(`${BASE}/versiones/manual`);
    expect(otra.request.body.idPeticion).not.toBe(id);
    expect(otra.request.body.contenido.pie).toBe('Cupos limitados');
    otra.flush({ id: 'v2', numero: 2 }, { status: 201, statusText: 'Created' });
    await asentar();
    expect(f.componentInstance.guardadas.map((v) => v.id)).toEqual(['v2']);
  });

  it('guardar firma con el nombre de Ajustes, sin los espacios de los extremos (specs/005, T004)', async () => {
    TestBed.inject(SettingsStore).staffUsuario.set('  Ana Torres ');
    crear(V1);
    escribir(campo('pie'), 'Cupos limitados');
    boton('Guardar como versión nueva')!.click();
    const req = http.expectOne(`${BASE}/versiones/manual`);
    expect(req.request.body.actor).toBe('Ana Torres');
    req.flush({ id: 'v2', numero: 2 }, { status: 201, statusText: 'Created' });
    await asentar();
    expect(f.componentInstance.guardadas.map((v) => v.id)).toEqual(['v2']);
  });

  it('el 422 marca cada falla en su campo, también el punto escrito en la segunda casilla', async () => {
    crear();
    escribir(campo('antetitulo'), 'SESIÓN PRIVADA');
    escribir(casilla('Puntos', 1), 'p'.repeat(50));
    boton('Guardar como versión nueva')!.click();
    const req = http.expectOne(`${BASE}/versiones/manual`);
    expect(req.request.body.versionBaseId).toBeNull();
    expect(req.request.body.angulo).toBe('RECUPERA');
    expect(req.request.body.fotoIdeal).toBeNull();
    req.flush(
      {
        detail: 'El titular es obligatorio. El punto 1 tiene 50 caracteres; el máximo es 46.',
        fallas: [
          { campo: 'titular', mensaje: 'El titular es obligatorio.' },
          { campo: 'puntos[0]', mensaje: 'El punto 1 tiene 50 caracteres; el máximo es 46.' },
        ],
      },
      { status: 422, statusText: 'No procesable' },
    );
    await asentar();
    await asentar();
    expect(mensaje('titular')).toBe('El titular es obligatorio.');
    expect(etiquetaDe(casilla('Puntos', 1)).textContent).toContain(
      'El punto 1 tiene 50 caracteres',
    );
    expect(el().querySelector('[role="alert"]')?.textContent).toContain('hay 2 cosas por corregir');
    expect(document.activeElement).toBe(campo('titular'));

    escribir(campo('titular'), 'Vuelve a decidir');
    expect(mensaje('titular')).toBe('');
    expect(f.componentInstance.guardadas).toEqual([]);
  });

  it('una corrección que no cambia nada se avisa sin guardar', async () => {
    crear(V1);
    boton('Guardar como versión nueva')!.click();
    http
      .expectOne(`${BASE}/versiones/manual`)
      .flush(
        { detail: 'La corrección no cambia nada respecto a la v1' },
        { status: 422, statusText: 'No procesable' },
      );
    await asentar();
    expect(el().querySelector('[role="alert"]')?.textContent).toContain(
      'La corrección no cambia nada respecto a la v1',
    );
    expect(f.componentInstance.guardadas).toEqual([]);
  });

  it('cancelar sin cambios sale; con cambios pide confirmar antes de perder lo escrito', () => {
    crear(V1);
    boton('Cancelar')!.click();
    expect(f.componentInstance.cancelados()).toBe(1);

    escribir(campo('titular'), 'Otro titular');
    boton('Cancelar')!.click();
    f.detectChanges();
    expect(el().textContent).toContain('Lo que escribiste no se ha guardado y se pierde.');
    expect(f.componentInstance.cancelados()).toBe(1);
    boton('Seguir escribiendo')!.click();
    f.detectChanges();
    expect(campo('titular').value).toBe('Otro titular');

    boton('Cancelar')!.click();
    f.detectChanges();
    boton('Descartar lo escrito')!.click();
    expect(f.componentInstance.cancelados()).toBe(2);
  });

  it('la pregunta al cancelar se lleva el foco a «Seguir escribiendo»; Esc o seguir lo devuelven a «Cancelar» (T035)', async () => {
    crear(V1);
    escribir(campo('titular'), 'Otro titular');
    boton('Cancelar')!.focus();
    boton('Cancelar')!.click();
    await asentar();
    const pregunta = el().querySelector('.editor [role="group"]')!;
    expect(pregunta.getAttribute('aria-labelledby')).toBe(pregunta.querySelector('p')!.id);
    expect(document.activeElement).toBe(boton('Seguir escribiendo'));

    pregunta.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    await asentar();
    expect(boton('Seguir escribiendo')).toBeUndefined();
    expect(document.activeElement).toBe(boton('Cancelar'));
    expect(f.componentInstance.cancelados()).toBe(0);

    boton('Cancelar')!.click();
    await asentar();
    boton('Seguir escribiendo')!.click();
    await asentar();
    expect(document.activeElement).toBe(boton('Cancelar'));
  });
});
