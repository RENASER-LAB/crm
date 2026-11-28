import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { Marca } from '../../core/marcas/marcas';
import { MaterialMarca } from './material-marca';

const MARCA: Marca = { id: 'm1', nombre: 'Marca', slug: 'marca', iniciales: 'M', color: '#0f766e', archivada: false, cuentas: 1 };
const AJUSTES = { maxImagenMb: 2, maxAudioMb: 16, maxVideoMb: 16, maxPdfMb: 100, textoEnvio: null };
const PDF = { id: 'p1', tipo: 'PDF', nombre: 'Ficha del lote', descripcion: 'Resumen', palabras: ['ficha'], bytes: 2097152, activo: true };
const IMG = { id: 'i1', tipo: 'IMAGEN', nombre: 'Plano', descripcion: null, palabras: [], bytes: 1024, activo: false };
const RUTA = '/api/admin/marcas/m1/material';

async function asentar(f: ComponentFixture<unknown>): Promise<void> {
  await f.whenStable();
  await new Promise((r) => setTimeout(r));
  f.detectChanges();
}

describe('MaterialMarca (spec 040, C6)', () => {
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  async function pintar(items: unknown[] = [PDF, IMG], marca: Marca = MARCA): Promise<ComponentFixture<MaterialMarca>> {
    const f = TestBed.createComponent(MaterialMarca);
    f.componentRef.setInput('marca', marca);
    f.detectChanges();
    TestBed.tick();
    http.expectOne({ method: 'GET', url: `${RUTA}?estado=ACTIVA` }).flush({ items, total: items.length, tamano: 20 });
    http.expectOne({ method: 'GET', url: '/api/admin/marcas/m1/biblioteca/ajustes' }).flush(AJUSTES);
    await asentar(f);
    return f;
  }
  const el = (f: ComponentFixture<MaterialMarca>) => f.nativeElement as HTMLElement;
  const boton = (f: ComponentFixture<MaterialMarca>, texto: string, dentro: ParentNode = el(f)) =>
    [...dentro.querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.trim() === texto)!;
  function escribir(f: ComponentFixture<MaterialMarca>, nombre: string, valor: string): void {
    const c = el(f).querySelector<HTMLInputElement>(`[name="${nombre}"]`)!;
    c.value = valor;
    c.dispatchEvent(new Event('input'));
    f.detectChanges();
  }
  function soltar(f: ComponentFixture<MaterialMarca>, archivo: File): void {
    const ev = new Event('drop', { cancelable: true }) as Event & { dataTransfer: unknown };
    ev.dataTransfer = { files: [archivo] };
    el(f).querySelector('#zona-subida')!.dispatchEvent(ev);
    f.detectChanges();
  }

  it('lista las piezas con su estado y muestra los topes de la marca', async () => {
    const f = await pintar();
    expect(el(f).querySelector('[data-material="Ficha del lote"]')?.textContent).toContain('2.0 MB');
    expect(el(f).querySelector('[data-material="Plano"]')?.textContent).toContain('Inactiva');
    expect(el(f).querySelector('#zona-subida')?.textContent).toContain('Imagen hasta 2 MB');
  });

  it('sin piezas dice que todavía no hay material', async () => {
    const f = await pintar([]);
    expect(el(f).textContent).toContain('Todavía no hay material');
  });

  it('filtra por tipo, estado y texto pidiendo la lista de nuevo', async () => {
    const f = await pintar();
    const tipo = el(f).querySelector<HTMLSelectElement>('#m-tipo')!;
    tipo.value = 'PDF';
    tipo.dispatchEvent(new Event('change'));
    f.detectChanges();
    TestBed.tick();
    http.expectOne({ method: 'GET', url: `${RUTA}?tipo=PDF&estado=ACTIVA` }).flush({ items: [PDF], total: 1 });
    await asentar(f);
    const q = el(f).querySelector<HTMLInputElement>('#m-q')!;
    q.value = 'ficha';
    q.dispatchEvent(new Event('change'));
    f.detectChanges();
    TestBed.tick();
    http.expectOne({ method: 'GET', url: `${RUTA}?tipo=PDF&estado=ACTIVA&q=ficha` }).flush({ items: [PDF], total: 1 });
    await asentar(f);
  });

  it('un archivo de formato o peso no admitido se rechaza en llano, sin llamar al CRM', async () => {
    const f = await pintar();
    soltar(f, new File(['x'], 'animacion.gif', { type: 'image/gif' }));
    expect(el(f).querySelector('[role="alert"]')?.textContent).toContain('no se puede enviar por WhatsApp');
    soltar(f, new File([new Uint8Array(3 * 1024 * 1024)], 'grande.png', { type: 'image/png' }));
    expect(el(f).querySelector('[role="alert"]')?.textContent).toContain('más de 2 MB');
    expect(el(f).querySelector('form.editor')).toBeNull();
  });

  it('sube un PDF con nombre y palabras clave como multipart', async () => {
    const f = await pintar([]);
    soltar(f, new File(['%PDF-1'], 'ficha-lote.pdf', { type: 'application/pdf' }));
    expect(el(f).querySelector<HTMLInputElement>('[name="nombre"]')!.value).toBe('ficha-lote');
    escribir(f, 'nombre', 'Ficha del lote');
    escribir(f, 'palabras', 'ficha, brochure, ficha');
    boton(f, 'Guardar', el(f).querySelector('form.editor')!).click();
    f.detectChanges();
    const r = http.expectOne({ method: 'POST', url: RUTA });
    const cuerpo = r.request.body as FormData;
    expect(cuerpo.get('tipo')).toBe('PDF');
    expect(cuerpo.get('nombre')).toBe('Ficha del lote');
    expect(cuerpo.getAll('palabras')).toEqual(['ficha', 'brochure']);
    expect((cuerpo.get('archivo') as File).name).toBe('ficha-lote.pdf');
    r.flush(PDF);
    await asentar(f);
    TestBed.tick();
    http.expectOne({ method: 'GET', url: `${RUTA}?estado=ACTIVA` }).flush({ items: [PDF], total: 1 });
    await asentar(f);
  });

  it('muestra el rechazo del CRM y no cierra el formulario', async () => {
    const f = await pintar([]);
    soltar(f, new File(['x'], 'a.pdf', { type: 'application/pdf' }));
    boton(f, 'Guardar', el(f).querySelector('form.editor')!).click();
    f.detectChanges();
    http.expectOne({ method: 'POST', url: RUTA }).flush({ code: 'archivo_invalido', message: 'El PDF está dañado.' }, { status: 400, statusText: 'Bad Request' });
    await asentar(f);
    expect(el(f).querySelector('[role="alert"]')?.textContent).toContain('no sirve para WhatsApp');
    expect(el(f).querySelector('form.editor')).not.toBeNull();
  });

  it('agrega un enlace como JSON y exige https', async () => {
    const f = await pintar([]);
    boton(f, 'Agregar enlace').click();
    f.detectChanges();
    escribir(f, 'nombre', 'Web');
    escribir(f, 'enlaceUrl', 'http://x.pe');
    boton(f, 'Guardar', el(f).querySelector('form.editor')!).click();
    f.detectChanges();
    expect(el(f).querySelector('[role="alert"]')?.textContent).toContain('https://');
    escribir(f, 'enlaceUrl', 'https://x.pe/curso');
    boton(f, 'Guardar', el(f).querySelector('form.editor')!).click();
    f.detectChanges();
    const r = http.expectOne({ method: 'POST', url: RUTA });
    expect(r.request.body).toMatchObject({ tipo: 'ENLACE', nombre: 'Web', enlaceUrl: 'https://x.pe/curso', palabras: [] });
    r.flush({ ...PDF, tipo: 'ENLACE' });
    await asentar(f);
    TestBed.tick();
    http.expectOne({ method: 'GET', url: `${RUTA}?estado=ACTIVA` }).flush({ items: [], total: 0 });
    await asentar(f);
  });

  it('muestra la vista previa y activa o desactiva una pieza', async () => {
    const f = await pintar();
    boton(f, 'Ver', el(f).querySelector('[data-material="Plano"]')!).click();
    f.detectChanges();
    expect(el(f).querySelector('[data-previa="i1"] img')?.getAttribute('src')).toBe('/api/admin/marcas/m1/material/i1/archivo');
    boton(f, 'Activar', el(f).querySelector('[data-material="Plano"]')!).click();
    f.detectChanges();
    http.expectOne({ method: 'POST', url: `${RUTA}/i1/activar` }).flush({ ...IMG, activo: true });
    await asentar(f);
    TestBed.tick();
    http.expectOne({ method: 'GET', url: `${RUTA}?estado=ACTIVA` }).flush({ items: [PDF], total: 1 });
    await asentar(f);
  });

  it('guarda topes que bajan y no deja subir por encima del techo de WhatsApp', async () => {
    const f = await pintar();
    escribir(f, 'maxImagenMb', '9');
    boton(f, 'Guardar topes').click();
    f.detectChanges();
    expect(el(f).textContent).toContain('El tope de imagen va de 1 a 5 MB');
    escribir(f, 'maxImagenMb', '3');
    escribir(f, 'textoEnvio', 'Te paso esto:');
    boton(f, 'Guardar topes').click();
    f.detectChanges();
    const r = http.expectOne({ method: 'PUT', url: '/api/admin/marcas/m1/biblioteca/ajustes' });
    expect(r.request.body).toMatchObject({ maxImagenMb: 3, maxPdfMb: 100, textoEnvio: 'Te paso esto:' });
    r.flush({ ...AJUSTES, maxImagenMb: 3, textoEnvio: 'Te paso esto:' });
    await asentar(f);
    TestBed.tick();
    http.expectOne({ method: 'GET', url: '/api/admin/marcas/m1/biblioteca/ajustes' }).flush({ ...AJUSTES, maxImagenMb: 3 });
    await asentar(f);
    expect(el(f).textContent).toContain('Guardado.');
  });

  it('una marca archivada no ofrece subir ni cambiar', async () => {
    const f = await pintar([PDF], { ...MARCA, archivada: true });
    expect(el(f).querySelector('#zona-subida')).toBeNull();
    expect(boton(f, 'Editar')).toBeUndefined();
  });
});
