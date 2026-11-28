import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { MarcasPage } from './marcas-page';

function marca(extra: Record<string, unknown> = {}) {
  return {
    id: 'm1', nombre: 'Paraíso Renaser', slug: 'paraiso-renaser', iniciales: 'PR', color: '#0f766e', archivada: false,
    archivadaEn: null, cuentas: 2, eventos: 3, ...extra,
  };
}

describe('MarcasPage', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])] });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.match(() => true));

  async function pintar(marcas: unknown[]): Promise<ComponentFixture<MarcasPage>> {
    const f = TestBed.createComponent(MarcasPage);
    f.detectChanges();
    TestBed.tick();
    http.expectOne('/api/admin/marcas').flush(marcas);
    await f.whenStable();
    f.detectChanges();
    return f;
  }

  const el = (f: ComponentFixture<MarcasPage>) => f.nativeElement as HTMLElement;
  const boton = (f: ComponentFixture<MarcasPage>, nombre: string) =>
    [...el(f).querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.trim() === nombre);

  it('lista las marcas con sus cuentas y sin botón de eliminar', async () => {
    const f = await pintar([marca(), marca({ id: 'm2', nombre: 'Kelin Merma', iniciales: 'KM', archivada: true, cuentas: 0 })]);

    expect(el(f).querySelectorAll('[data-marca]').length).toBe(2);
    expect(el(f).querySelector('[data-marca="Paraíso Renaser"]')?.textContent).toContain('2 cuentas de Meta');
    expect(el(f).querySelector('[data-marca="Paraíso Renaser"]')?.textContent).toContain('3 eventos');
    // «Abrir» entra a la marca: sus eventos y sus cuentas (spec 029, fase 2).
    expect(el(f).querySelector('[data-marca="Paraíso Renaser"] a.abrir')?.getAttribute('href')).toBe('/marcas/m1');
    expect(el(f).querySelector('[data-marca="Kelin Merma"]')?.textContent).toContain('Archivada');
    expect(boton(f, 'Archivar')).toBeDefined();
    expect(boton(f, 'Restaurar')).toBeDefined();
    expect([...el(f).querySelectorAll('button')].some((b) => /eliminar|borrar/i.test(b.textContent ?? ''))).toBe(false);
  });

  it('la tarjeta usa el logo si lo hay y las iniciales si no (spec 038)', async () => {
    const f = await pintar([marca({ tieneLogo: true }), marca({ id: 'm2', nombre: 'Otra', iniciales: 'OT', tieneLogo: false })]);
    expect(el(f).querySelector('[data-marca="Paraíso Renaser"] img')?.getAttribute('src')).toBe('/api/admin/marcas/m1/logo?v=0');
    expect(el(f).querySelector('[data-marca="Paraíso Renaser"] .iniciales')).toBeNull();
    expect(el(f).querySelector('[data-marca="Otra"] img')).toBeNull();
    expect(el(f).querySelector('[data-marca="Otra"] .iniciales')?.textContent).toContain('OT');
  });

  it('crea una marca con el nombre escrito y vuelve a leer la lista', async () => {
    const f = await pintar([]);
    expect(el(f).textContent).toContain('Todavía no hay marcas');

    const campo = el(f).querySelector<HTMLInputElement>('input[name="nombre"]')!;
    campo.value = 'Escuela Renaser';
    campo.dispatchEvent(new Event('input'));
    f.detectChanges();
    boton(f, 'Crear marca')!.click();

    const r = http.expectOne('/api/admin/marcas');
    expect(r.request.method).toBe('POST');
    expect(r.request.body.nombre).toBe('Escuela Renaser');
    r.flush(marca({ nombre: 'Escuela Renaser' }));
    await new Promise((r) => setTimeout(r));
    TestBed.tick();
    http.expectOne('/api/admin/marcas').flush([marca({ nombre: 'Escuela Renaser' })]);
    await f.whenStable();
    f.detectChanges();
    expect(el(f).querySelector('[data-marca="Escuela Renaser"]')).not.toBeNull();
  });

  it('archiva y restaura por su ruta', async () => {
    const f = await pintar([marca()]);
    boton(f, 'Archivar')!.click();
    const a = http.expectOne('/api/admin/marcas/m1/archivar');
    expect(a.request.method).toBe('POST');
    a.flush(marca({ archivada: true }));
    await new Promise((r) => setTimeout(r));
    TestBed.tick();
    http.expectOne('/api/admin/marcas').flush([marca({ archivada: true })]);
    await f.whenStable();
    f.detectChanges();

    boton(f, 'Restaurar')!.click();
    http.expectOne('/api/admin/marcas/m1/restaurar').flush(marca());
  });

  it('muestra el mensaje del CRM cuando el nombre ya existe', async () => {
    const f = await pintar([marca()]);
    const campo = el(f).querySelector<HTMLInputElement>('input[name="nombre"]')!;
    campo.value = 'Paraíso Renaser';
    campo.dispatchEvent(new Event('input'));
    f.detectChanges();
    boton(f, 'Crear marca')!.click();
    http.expectOne('/api/admin/marcas').flush(
      { code: 'marca_repetida', message: 'Ya hay una marca con un nombre parecido.' },
      { status: 409, statusText: 'Conflict' },
    );
    await f.whenStable();
    f.detectChanges();
    expect(el(f).querySelector('[role="alert"]')?.textContent).toContain('Ya hay una marca');
  });
});
