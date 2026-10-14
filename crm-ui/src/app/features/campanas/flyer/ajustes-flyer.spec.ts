import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import type { FlyerVista } from '../../../core/api/models';
import { AjustesFlyer } from './ajustes-flyer';

const BASE = '/api/admin/campanas/c1/flyer';
const VISTA: FlyerVista = {
  campanaId: 'c1',
  diasNoCaben: false,
  diasAnunciados: null,
  nombrePonente: null,
  diasDeLaCampana: [
    { id: 'd0', etiqueta: 'miércoles 14 de octubre · Auditorio', terminado: true },
    { id: 'd1', etiqueta: 'sábado 17 de octubre · Auditorio', terminado: false },
    { id: 'd2', etiqueta: 'domingo 18 de octubre · Hotel', terminado: false },
  ],
} as FlyerVista;

@Component({
  imports: [AjustesFlyer],
  template: `<app-ajustes-flyer
    campanaId="c1"
    [vista]="vista()"
    [archivada]="archivada()"
    (cambio)="cambios.push($event)"
  />`,
})
class Anfitrion {
  readonly vista = signal<FlyerVista>(VISTA);
  readonly archivada = signal(false);
  readonly cambios: FlyerVista[] = [];
}

/** Días anunciados, ponente y los datos del dorado (specs/003, T036 y T061). */
describe('AjustesFlyer', () => {
  let http: HttpTestingController;
  let f: ComponentFixture<Anfitrion>;
  const el = () => f.nativeElement as HTMLElement;
  const texto = () => el().textContent ?? '';
  const boton = (etiqueta: string) =>
    [...el().querySelectorAll('button')].find((b) => b.textContent?.trim() === etiqueta);
  const asentar = async () => {
    await new Promise((r) => setTimeout(r));
    f.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    f = TestBed.createComponent(Anfitrion);
    f.detectChanges();
  });

  afterEach(() => http.verify());

  it('dice que anuncia todos los días que no han pasado, y marca los que ya pasaron', () => {
    expect(texto()).toContain('Todos los que no han pasado');
    expect(el().querySelector('details')?.open).toBe(false);
    expect(texto()).toContain('miércoles 14 de octubre · Auditorio (ya pasó)');
    expect(boton('Guardar los días')?.disabled).toBe(true);
  });

  it('con los días que no caben se abre solo y explica qué hacer', () => {
    f.componentInstance.vista.set({ ...VISTA, diasNoCaben: true });
    f.detectChanges();
    expect(el().querySelector('details')?.open).toBe(true);
    expect(texto()).toContain('Los días anunciados no caben en el flyer');
  });

  it('limitar a algunos días los guarda; volver a todos manda null', async () => {
    const radios = el().querySelectorAll<HTMLInputElement>('input[name="modo-dias"]');
    radios[1].click();
    f.detectChanges();
    el().querySelectorAll<HTMLInputElement>('input[type="checkbox"]')[1].click();
    f.detectChanges();
    boton('Guardar los días')!.click();
    const req = http.expectOne({ method: 'PUT', url: `${BASE}/dias` });
    expect(req.request.body).toEqual({ diaEventoIds: ['d1'] });
    req.flush({ ...VISTA, diasAnunciados: ['d1'] });
    await asentar();
    expect(f.componentInstance.cambios.at(-1)?.diasAnunciados).toEqual(['d1']);

    f.componentInstance.vista.set({ ...VISTA, diasAnunciados: ['d1'] });
    f.detectChanges();
    expect(el().querySelector('summary')?.textContent).toContain('1 elegido');
    expect(el().querySelector('summary')?.textContent).not.toContain('elegidos');
    el().querySelectorAll<HTMLInputElement>('input[name="modo-dias"]')[0].click();
    f.detectChanges();
    boton('Guardar los días')!.click();
    const todos = http.expectOne({ method: 'PUT', url: `${BASE}/dias` });
    expect(todos.request.body).toEqual({ diaEventoIds: null });
    todos.flush(VISTA);
    await asentar();
  });

  it('el ponente se guarda; en blanco se quita; un rechazo se dice con su motivo', async () => {
    const campo = el().querySelector<HTMLInputElement>('input[type="text"]')!;
    campo.value = '  Ana Torres ';
    campo.dispatchEvent(new Event('input'));
    f.detectChanges();
    boton('Guardar')!.click();
    const req = http.expectOne({ method: 'PUT', url: `${BASE}/ponente` });
    expect(req.request.body).toEqual({ nombre: 'Ana Torres' });
    req.flush({ ...VISTA, nombrePonente: 'Ana Torres' });
    await asentar();

    f.componentInstance.vista.set({ ...VISTA, nombrePonente: 'Ana Torres' });
    f.detectChanges();
    campo.value = 'Ana 987 654 321';
    campo.dispatchEvent(new Event('input'));
    f.detectChanges();
    boton('Guardar')!.click();
    http.expectOne(`${BASE}/ponente`).flush(
      {
        detail:
          'El nombre se pinta en la imagen: no puede llevar teléfonos, enlaces, correos, @usuarios ni QR',
      },
      { status: 422, statusText: 'No' },
    );
    await asentar();
    expect(el().querySelector('[role="alert"]')?.textContent).toContain(
      'no puede llevar teléfonos',
    );

    campo.value = '';
    campo.dispatchEvent(new Event('input'));
    f.detectChanges();
    boton('Guardar')!.click();
    const quitar = http.expectOne(`${BASE}/ponente`);
    expect(quitar.request.body).toEqual({ nombre: null });
    quitar.flush(VISTA);
    await asentar();
  });

  it('guardar dice qué se guardó y el foco no se pierde: si el botón queda desactivado, va al campo (T035)', async () => {
    const campo = el().querySelector<HTMLInputElement>('input[type="text"]')!;
    campo.value = 'Ana Torres';
    campo.dispatchEvent(new Event('input'));
    f.detectChanges();
    const guardar = boton('Guardar')!;
    guardar.focus();
    guardar.click();
    // El navegador saca el foco del botón que se desactiva; jsdom no: se hace a mano.
    guardar.blur();
    f.detectChanges();
    expect(campo.disabled).toBe(true);
    const req = http.expectOne({ method: 'PUT', url: `${BASE}/ponente` });
    req.flush({ ...VISTA, nombrePonente: 'Ana Torres' });
    // El panel repinta con lo guardado: ya no hay cambios y «Guardar» se queda desactivado.
    f.componentInstance.vista.set({ ...VISTA, nombrePonente: 'Ana Torres' });
    await asentar();
    await asentar();
    expect(guardar.disabled).toBe(true);
    expect(document.activeElement).toBe(campo);
    expect(el().querySelector('[role="status"].ok')?.textContent?.trim()).toBe(
      'Se guardó quien da la sesión.',
    );

    // Los días: lo dice igual; un error borra lo dicho y avisa.
    el().querySelectorAll<HTMLInputElement>('input[name="modo-dias"]')[1].click();
    f.detectChanges();
    el().querySelector<HTMLInputElement>('.lista-dias input')!.click();
    f.detectChanges();
    boton('Guardar los días')!.click();
    http
      .expectOne({ method: 'PUT', url: `${BASE}/dias` })
      .flush({}, { status: 500, statusText: 'Error' });
    await asentar();
    expect(el().querySelector('[role="status"].ok')).toBeNull();
    expect(el().querySelector('[role="alert"]')?.textContent).toContain('guardar los días');
    boton('Guardar los días')!.click();
    http.expectOne({ method: 'PUT', url: `${BASE}/dias` }).flush(VISTA);
    await asentar();
    expect(el().querySelector('[role="status"].ok')?.textContent?.trim()).toBe(
      'Se guardaron los días que anuncia el flyer.',
    );
  });

  it('rol, cupos y modalidad: parten de lo guardado y se guardan juntos (FR-039, T061)', async () => {
    f.componentInstance.vista.set({
      ...VISTA,
      rolPonente: 'Coach',
      cupos: 30,
      modalidad: 'PRESENCIAL',
    });
    f.detectChanges();
    const rol = el().querySelector<HTMLInputElement>('input[name="rol"]')!;
    const cupos = el().querySelector<HTMLInputElement>('input[name="cupos"]')!;
    const modalidad = el().querySelector<HTMLSelectElement>('select[name="modalidad"]')!;
    expect(rol.value).toBe('Coach');
    expect(cupos.value).toBe('30');
    expect(modalidad.value).toBe('PRESENCIAL');
    expect(texto()).toContain('5 / 60');
    expect(texto()).toContain('Vienen del evento y de la campaña');
    expect(boton('Guardar los datos')?.disabled).toBe(true);

    rol.value = '  Coach de alto rendimiento ';
    rol.dispatchEvent(new Event('input'));
    cupos.value = '25';
    cupos.dispatchEvent(new Event('input'));
    modalidad.value = 'VIRTUAL';
    modalidad.dispatchEvent(new Event('change'));
    f.detectChanges();
    boton('Guardar los datos')!.click();
    const guardar = http.expectOne({ method: 'PUT', url: `${BASE}/detalles` });
    expect(guardar.request.body).toEqual({
      rolPonente: 'Coach de alto rendimiento',
      cupos: 25,
      modalidad: 'VIRTUAL',
    });
    const guardada = {
      ...VISTA,
      rolPonente: 'Coach de alto rendimiento',
      cupos: 25,
      modalidad: 'VIRTUAL',
    } as FlyerVista;
    guardar.flush(guardada);
    await asentar();
    expect(f.componentInstance.cambios.at(-1)).toEqual(guardada);
  });

  it('vaciarlos los quita; unos cupos que no son un entero desde 1 no se guardan', async () => {
    f.componentInstance.vista.set({
      ...VISTA,
      rolPonente: 'Coach',
      cupos: 30,
      modalidad: 'PRESENCIAL',
    });
    f.detectChanges();
    const cupos = el().querySelector<HTMLInputElement>('input[name="cupos"]')!;
    cupos.value = '0';
    cupos.dispatchEvent(new Event('input'));
    f.detectChanges();
    expect(boton('Guardar los datos')?.disabled).toBe(true);
    expect(cupos.getAttribute('aria-invalid')).toBe('true');

    const rol = el().querySelector<HTMLInputElement>('input[name="rol"]')!;
    rol.value = '';
    rol.dispatchEvent(new Event('input'));
    cupos.value = '';
    cupos.dispatchEvent(new Event('input'));
    const modalidad = el().querySelector<HTMLSelectElement>('select[name="modalidad"]')!;
    modalidad.value = '';
    modalidad.dispatchEvent(new Event('change'));
    f.detectChanges();
    boton('Guardar los datos')!.click();
    const quitar = http.expectOne(`${BASE}/detalles`);
    expect(quitar.request.body).toEqual({ rolPonente: null, cupos: null, modalidad: null });
    quitar.flush(VISTA);
    await asentar();
  });

  it('un rol con un dato de contacto lo rechaza el servidor, y se dice con su motivo', async () => {
    const rol = el().querySelector<HTMLInputElement>('input[name="rol"]')!;
    rol.value = 'Coach 987 654 321';
    rol.dispatchEvent(new Event('input'));
    f.detectChanges();
    boton('Guardar los datos')!.click();
    http.expectOne(`${BASE}/detalles`).flush(
      {
        detail:
          'El rol se pinta en la imagen: no puede llevar teléfonos, enlaces, correos, @usuarios ni QR',
      },
      { status: 422, statusText: 'No' },
    );
    await asentar();
    expect(el().querySelector('[role="alert"]')?.textContent).toContain(
      'El rol se pinta en la imagen',
    );
  });

  it('con la campaña archivada no se cambia nada', () => {
    f.componentInstance.archivada.set(true);
    f.detectChanges();
    expect(el().querySelector<HTMLInputElement>('input[type="text"]')?.disabled).toBe(true);
    expect(el().querySelector<HTMLFieldSetElement>('fieldset')?.disabled).toBe(true);
    expect(boton('Guardar')).toBeUndefined();
    expect(boton('Guardar los datos')).toBeUndefined();
    expect(el().querySelector<HTMLInputElement>('input[name="rol"]')?.disabled).toBe(true);
    expect(el().querySelector<HTMLInputElement>('input[name="cupos"]')?.disabled).toBe(true);
    expect(el().querySelector<HTMLSelectElement>('select[name="modalidad"]')?.disabled).toBe(true);
  });
});
