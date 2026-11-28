import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { Marca } from '../../core/marcas/marcas';
import { IdentidadMarca } from './identidad-marca';

const MARCA: Marca = {
  id: 'm1', nombre: 'Marca de prueba', slug: 'marca-de-prueba', iniciales: 'MP', color: '#0f766e', archivada: false, cuentas: 0,
  voz: 'Cercana', tieneLogo: false,
};

describe('IdentidadMarca (spec 038)', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  function pintar(marca: Marca = MARCA): ComponentFixture<IdentidadMarca> {
    const f = TestBed.createComponent(IdentidadMarca);
    f.componentRef.setInput('marca', marca);
    f.detectChanges();
    return f;
  }
  const el = (f: ComponentFixture<IdentidadMarca>) => f.nativeElement as HTMLElement;
  const q = <T extends HTMLElement>(f: ComponentFixture<IdentidadMarca>, css: string) => el(f).querySelector<T>(css)!;

  function elegir(f: ComponentFixture<IdentidadMarca>, archivo: File): void {
    const campo = q<HTMLInputElement>(f, 'input[type="file"]');
    Object.defineProperty(campo, 'files', { value: [archivo], configurable: true });
    campo.dispatchEvent(new Event('change'));
  }

  it('sin logo muestra las iniciales; con logo, la imagen de su ruta', () => {
    const sin = pintar();
    expect(el(sin).querySelector('img')).toBeNull();
    expect(el(sin).textContent).toContain('MP');
    const con = pintar({ ...MARCA, tieneLogo: true });
    expect(el(con).querySelector('img')?.getAttribute('src')).toBe('/api/admin/marcas/m1/logo?v=0');
    expect(el(con).querySelector('#quitar-logo')).not.toBeNull();
  });

  it('sube el logo y avisa a la pantalla para que vuelva a leer la marca', async () => {
    const f = pintar();
    let avisos = 0;
    f.componentInstance.cambiada.subscribe(() => avisos++);
    elegir(f, new File([new Uint8Array(3)], 'logo.png', { type: 'image/png' }));
    const r = http.expectOne('/api/admin/marcas/m1/logo');
    expect(r.request.method).toBe('POST');
    r.flush({ ...MARCA, tieneLogo: true });
    await f.whenStable();
    expect(avisos).toBe(1);
    expect(el(f).textContent).toContain('Logo guardado');
  });

  it('no sube lo que no es PNG o JPG ni lo que pesa más de 5 MB', () => {
    const f = pintar();
    elegir(f, new File(['<html>'], 'x.html', { type: 'text/html' }));
    f.detectChanges();
    expect(el(f).textContent).toContain('PNG o JPG');
    elegir(f, new File([new Uint8Array(6 * 1024 * 1024)], 'grande.png', { type: 'image/png' }));
    f.detectChanges();
    expect(el(f).textContent).toContain('5 MB');
    http.expectNone('/api/admin/marcas/m1/logo');
  });

  it('quita el logo', async () => {
    const f = pintar({ ...MARCA, tieneLogo: true });
    q<HTMLButtonElement>(f, '#quitar-logo').click();
    const r = http.expectOne('/api/admin/marcas/m1/logo');
    expect(r.request.method).toBe('DELETE');
    r.flush(null, { status: 204, statusText: 'No Content' });
    await f.whenStable();
    f.detectChanges();
    expect(el(f).textContent).toContain('Logo quitado');
  });

  it('la voz tiene contador y límite de 2000, y solo se guarda si cambió', async () => {
    const f = pintar();
    expect(q<HTMLButtonElement>(f, '#guardar-voz').disabled).toBe(true);
    expect(el(f).querySelector('.contador')?.textContent).toContain('7/2000');
    expect(q(f, 'textarea').getAttribute('maxlength')).toBe('2000');

    const caja = q<HTMLTextAreaElement>(f, 'textarea');
    caja.value = 'x'.repeat(2001);
    caja.dispatchEvent(new Event('input'));
    f.detectChanges();
    expect(q<HTMLButtonElement>(f, '#guardar-voz').disabled).toBe(true);
    expect(el(f).querySelector('.contador.excedido')).not.toBeNull();

    caja.value = 'Cercana y directa';
    caja.dispatchEvent(new Event('input'));
    f.detectChanges();
    q<HTMLButtonElement>(f, '#guardar-voz').click();
    const r = http.expectOne('/api/admin/marcas/m1');
    expect(r.request.method).toBe('PUT');
    expect(r.request.body).toEqual({ nombre: 'Marca de prueba', iniciales: 'MP', color: '#0f766e', voz: 'Cercana y directa' });
    r.flush({ ...MARCA, voz: 'Cercana y directa' });
    await f.whenStable();
    expect(el(f).textContent).toContain('Voz guardada');
  });

  it('una voz vacía viaja como null', async () => {
    const f = pintar();
    const caja = q<HTMLTextAreaElement>(f, 'textarea');
    caja.value = '   ';
    caja.dispatchEvent(new Event('input'));
    f.detectChanges();
    q<HTMLButtonElement>(f, '#guardar-voz').click();
    const r = http.expectOne('/api/admin/marcas/m1');
    expect(r.request.body.voz).toBeNull();
    r.flush({ ...MARCA, voz: null });
    await f.whenStable();
  });

  it('con la marca archivada todo está deshabilitado', () => {
    const f = pintar({ ...MARCA, archivada: true, tieneLogo: true });
    expect(q<HTMLButtonElement>(f, '#subir-logo').disabled).toBe(true);
    expect(q<HTMLButtonElement>(f, '#quitar-logo').disabled).toBe(true);
    expect(q<HTMLTextAreaElement>(f, 'textarea').disabled).toBe(true);
    expect(el(f).textContent).toContain('archivada');
  });

  it('muestra el error en llano si el CRM rechaza el archivo', async () => {
    const f = pintar();
    elegir(f, new File([new Uint8Array(3)], 'logo.png', { type: 'image/png' }));
    http.expectOne('/api/admin/marcas/m1/logo').flush({ code: 'archivo_invalido' }, { status: 400, statusText: 'Bad Request' });
    await f.whenStable();
    f.detectChanges();
    expect(el(f).querySelector('[role="alert"]')?.textContent).toContain('PNG o JPG');
  });
});
