import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { Marca } from '../../core/marcas/marcas';
import { DocumentosMarca, palabrasDe } from './documentos-marca';

const MARCA: Marca = { id: 'm1', nombre: 'Marca', slug: 'marca', iniciales: 'M', color: '#0f766e', archivada: false, cuentas: 0 };
const URL = '/api/admin/marcas/m1/documentos';
const DOC = { id: 'd1', tipo: 'CEREBRO', titulo: 'Guía', texto: 'Texto', palabras: ['precio'], siempre: true, activo: true, revision: 1 };

async function asentar(f: ComponentFixture<unknown>): Promise<void> {
  await f.whenStable();
  await new Promise((r) => setTimeout(r));
  f.detectChanges();
}

describe('DocumentosMarca (spec 041, U-03)', () => {
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  async function pintar(lista: unknown[]): Promise<ComponentFixture<DocumentosMarca>> {
    const f = TestBed.createComponent(DocumentosMarca);
    f.componentRef.setInput('marca', MARCA);
    f.detectChanges();
    TestBed.tick();
    http.expectOne({ method: 'GET', url: URL }).flush(lista);
    await asentar(f);
    return f;
  }
  const el = (f: ComponentFixture<DocumentosMarca>) => f.nativeElement as HTMLElement;
  const boton = (f: ComponentFixture<DocumentosMarca>, texto: string) =>
    [...el(f).querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.trim() === texto)!;
  function escribir(f: ComponentFixture<DocumentosMarca>, nombre: string, valor: string): void {
    const c = el(f).querySelector<HTMLInputElement>(`[name="${nombre}"]`)!;
    c.value = valor;
    c.dispatchEvent(new Event('input'));
    f.detectChanges();
  }

  it('lista con sus etiquetas y, sin ninguno, lo dice', async () => {
    const f = await pintar([DOC]);
    expect(el(f).querySelector('[data-documento="d1"]')?.textContent).toContain('Siempre');
    const g = await pintar([]);
    expect(el(g).textContent).toContain('Todavía no hay documentos');
  });

  it('crea un documento con palabras, siempre y activo', async () => {
    const f = await pintar([]);
    boton(f, 'Agregar un documento').click();
    f.detectChanges();
    expect(boton(f, 'Guardar').disabled).toBe(true);
    escribir(f, 'titulo', 'Objeción de precio');
    escribir(f, 'texto', 'Responde con calma.');
    escribir(f, 'palabras', 'caro, precio');
    el(f).querySelector<HTMLInputElement>('[name="siempre"]')!.click();
    f.detectChanges();
    boton(f, 'Guardar').click();
    const r = http.expectOne({ method: 'POST', url: URL });
    expect(r.request.body).toMatchObject({ titulo: 'Objeción de precio', palabras: ['caro', 'precio'], siempre: true, activo: true });
    expect(r.request.headers.get('Idempotency-Key')).toBeTruthy();
    r.flush({ ...DOC, id: 'd2' });
    await asentar(f);
    http.expectOne({ method: 'GET', url: URL }).flush([DOC]);
    await asentar(f);
  });

  it('no deja guardar con más de 20 palabras y cuenta los 4 000 del texto', async () => {
    const f = await pintar([]);
    boton(f, 'Agregar un documento').click();
    f.detectChanges();
    escribir(f, 'titulo', 'T');
    escribir(f, 'texto', 'abc');
    escribir(f, 'palabras', Array.from({ length: 21 }, (_, i) => `p${i}`).join(','));
    expect(boton(f, 'Guardar').disabled).toBe(true);
    expect(el(f).textContent).toContain('21 / 20 palabras');
    expect(el(f).textContent).toContain('3 / 4000');
    expect(palabrasDe(' a, ,b ')).toEqual(['a', 'b']);
  });

  it('cambiar envía la revisión y quitar pide confirmación', async () => {
    const f = await pintar([DOC]);
    boton(f, 'Cambiar').click();
    f.detectChanges();
    escribir(f, 'titulo', 'Guía 2');
    boton(f, 'Guardar').click();
    const r = http.expectOne({ method: 'PUT', url: `${URL}/d1` });
    expect(r.request.body.revision).toBe(1);
    r.flush({ ...DOC, revision: 2 });
    await asentar(f);
    http.expectOne({ method: 'GET', url: URL }).flush([DOC]);
    await asentar(f);
    boton(f, 'Quitar').click();
    f.detectChanges();
    http.expectNone(`${URL}/d1`);
    boton(f, 'Sí, quitar').click();
    http.expectOne({ method: 'DELETE', url: `${URL}/d1` }).flush(null);
    await asentar(f);
    http.expectOne({ method: 'GET', url: URL }).flush([]);
    await asentar(f);
  });

  it('el 409 recarga y avisa', async () => {
    const f = await pintar([DOC]);
    boton(f, 'Cambiar').click();
    f.detectChanges();
    boton(f, 'Guardar').click();
    http.expectOne({ method: 'PUT', url: `${URL}/d1` }).flush({ code: 'revision_obsoleta' }, { status: 409, statusText: 'Conflict' });
    await asentar(f);
    http.expectOne({ method: 'GET', url: URL }).flush([DOC]);
    await asentar(f);
    expect(el(f).querySelector('[role="alert"]')?.textContent).toContain('Alguien cambió este documento');
  });
});
