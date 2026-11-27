import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { Marca } from '../../core/marcas/marcas';
import { TestimoniosMarca } from './testimonios-marca';

const MARCA: Marca = { id: 'm1', nombre: 'Marca de prueba', slug: 'marca', iniciales: 'MP', color: '#0f766e', archivada: false, cuentas: 0 };

async function asentar(f: ComponentFixture<unknown>): Promise<void> {
  await f.whenStable();
  await new Promise((r) => setTimeout(r));
  f.detectChanges();
}

describe('TestimoniosMarca (spec 044, U-05)', () => {
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  function pintar(marca: Marca = MARCA) {
    const f = TestBed.createComponent(TestimoniosMarca);
    f.componentRef.setInput('marca', marca);
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    const boton = (t: string) => [...el.querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.trim().startsWith(t))!;
    const escribir = (sel: string, v: string) => {
      const c = el.querySelector<HTMLInputElement>(sel)!;
      c.value = v;
      c.dispatchEvent(new Event('input'));
      f.detectChanges();
    };
    return { f, el, boton, escribir };
  }

  it('nace apagado y con 30 y 60 minutos', () => {
    const { el } = pintar();
    expect(el.querySelector<HTMLInputElement>('[name="pedirTestimonios"]')!.checked).toBe(false);
    expect(el.querySelector<HTMLInputElement>('[name="minutosRecordatorio"]')!.value).toBe('30');
    expect(el.querySelector<HTMLInputElement>('[name="minutosAviso"]')!.value).toBe('60');
  });

  it('muestra lo que la marca ya tiene guardado', () => {
    const { el } = pintar({ ...MARCA, pedirTestimonios: true, minutosRecordatorio: 20, minutosAviso: 90 });
    expect(el.querySelector<HTMLInputElement>('[name="pedirTestimonios"]')!.checked).toBe(true);
    expect(el.querySelector<HTMLInputElement>('[name="minutosAviso"]')!.value).toBe('90');
  });

  it('encender «pedir testimonios» lo guarda al instante', async () => {
    const { f, el } = pintar();
    el.querySelector<HTMLInputElement>('[name="pedirTestimonios"]')!.click();
    const r = http.expectOne({ method: 'PUT', url: '/api/admin/marcas/m1/testimonios' });
    expect(r.request.body).toEqual({ pedirTestimonios: true });
    r.flush({ pedirTestimonios: true });
    await asentar(f);
    expect(el.querySelector<HTMLInputElement>('[name="pedirTestimonios"]')!.checked).toBe(true);
    expect(el.textContent).toContain('Guardado');
  });

  it('el aviso al jefe debe ir después del recordatorio; no deja guardar si no', () => {
    const { el, boton, escribir } = pintar();
    escribir('[name="minutosAviso"]', '30');
    expect(el.textContent).toContain('El aviso al jefe debe ir después del recordatorio.');
    expect(boton('Guardar minutos').disabled).toBe(true);
    escribir('[name="minutosRecordatorio"]', '0');
    expect(el.textContent).toContain('Los minutos van de 1 a 240.');
  });

  it('guarda los minutos', async () => {
    const { f, boton, escribir } = pintar();
    escribir('[name="minutosRecordatorio"]', '20');
    escribir('[name="minutosAviso"]', '45');
    boton('Guardar minutos').click();
    const r = http.expectOne({ method: 'PUT', url: '/api/admin/marcas/m1/publicador' });
    expect(r.request.body).toEqual({ minutosRecordatorio: 20, minutosAviso: 45 });
    r.flush({ minutosRecordatorio: 20, minutosAviso: 45 });
    await asentar(f);
  });

  it('sin permiso lo dice en llano y deja el interruptor como estaba', async () => {
    const { f, el } = pintar();
    el.querySelector<HTMLInputElement>('[name="pedirTestimonios"]')!.click();
    http.expectOne('/api/admin/marcas/m1/testimonios').flush(null, { status: 403, statusText: 'x' });
    await asentar(f);
    expect(el.querySelector('[role="alert"]')!.textContent).toContain('permiso');
    expect(el.querySelector<HTMLInputElement>('[name="pedirTestimonios"]')!.checked).toBe(false);
  });

  it('en una marca archivada no se edita', () => {
    const { el, boton } = pintar({ ...MARCA, archivada: true });
    expect(el.querySelector<HTMLInputElement>('[name="pedirTestimonios"]')!.disabled).toBe(true);
    expect(boton('Guardar minutos').disabled).toBe(true);
  });
});
