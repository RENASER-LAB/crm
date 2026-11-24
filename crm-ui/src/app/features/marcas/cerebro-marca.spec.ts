import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { Marca } from '../../core/marcas/marcas';
import { CerebroMarca } from './cerebro-marca';

const MARCA: Marca = { id: 'm1', nombre: 'Marca de prueba', slug: 'marca', iniciales: 'MP', color: '#0f766e', archivada: false, cuentas: 0 };
const FAQ = {
  id: 'f1', pregunta: '¿Qué ofrecen?', palabras: ['qué ofrecen'], respuesta: 'Cursos y talleres.', revision: 1, retirada: false,
  elBotLaConoce: true, marcaId: 'm1',
};
const URL_LISTA = '/api/admin/conocimiento/faq?marcaId=m1';

/** Deja correr las promesas encadenadas del componente antes de mirar la pantalla. */
async function asentar(f: ComponentFixture<unknown>): Promise<void> {
  await f.whenStable();
  await new Promise((r) => setTimeout(r));
  f.detectChanges();
}

describe('CerebroMarca (spec 038)', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  async function pintar(lista: unknown[] = [], marca: Marca = MARCA): Promise<ComponentFixture<CerebroMarca>> {
    const f = TestBed.createComponent(CerebroMarca);
    f.componentRef.setInput('marca', marca);
    f.detectChanges();
    TestBed.tick();
    http.expectOne({ method: 'GET', url: URL_LISTA }).flush(lista);
    await asentar(f);
    f.detectChanges();
    return f;
  }
  const el = (f: ComponentFixture<CerebroMarca>) => f.nativeElement as HTMLElement;
  const boton = (f: ComponentFixture<CerebroMarca>, texto: string) =>
    [...el(f).querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.trim() === texto)!;
  function escribir(f: ComponentFixture<CerebroMarca>, nombre: string, valor: string): void {
    const c = el(f).querySelector<HTMLInputElement>(`[name="${nombre}"]`)!;
    c.value = valor;
    c.dispatchEvent(new Event('input'));
    f.detectChanges();
  }

  it('pide solo el cerebro de la marca y avisa «Sin cerebro» si está vacío', async () => {
    const f = await pintar([]);
    expect(el(f).querySelector('#sin-cerebro')?.textContent).toContain('Sin cerebro');
    expect(el(f).textContent).toContain('usa solo su guía');
  });

  it('lista las preguntas vigentes y no muestra las retiradas', async () => {
    const f = await pintar([FAQ, { ...FAQ, id: 'f2', pregunta: 'Vieja', retirada: true }]);
    expect(el(f).querySelectorAll('[data-faq]').length).toBe(1);
    expect(el(f).textContent).toContain('¿Qué ofrecen?');
    expect(el(f).textContent).not.toContain('Vieja');
    expect(el(f).querySelector('#sin-cerebro')).toBeNull();
  });

  it('crea una pregunta con la marca y su clave de idempotencia, y vuelve a leer', async () => {
    const f = await pintar([]);
    boton(f, 'Agregar una pregunta').click();
    f.detectChanges();
    escribir(f, 'pregunta', '¿Qué ofrecen?');
    escribir(f, 'palabras', 'qué ofrecen, servicios, Servicios');
    escribir(f, 'respuesta', 'Cursos y talleres.');
    el(f).querySelector('form')!.dispatchEvent(new Event('submit'));
    const post = http.expectOne({ method: 'POST', url: '/api/admin/conocimiento/faq' });
    expect(post.request.headers.get('Idempotency-Key')).toBeTruthy();
    expect(post.request.body).toEqual({ pregunta: '¿Qué ofrecen?', palabras: ['qué ofrecen', 'servicios'], respuesta: 'Cursos y talleres.', marcaId: 'm1' });
    post.flush(FAQ, { status: 201, statusText: 'Created' });
    await asentar(f);
    http.expectOne({ method: 'GET', url: URL_LISTA }).flush([FAQ]);
    await asentar(f);
    f.detectChanges();
    expect(el(f).textContent).toContain('Guardado');
    expect(el(f).querySelectorAll('[data-faq]').length).toBe(1);
  });

  it('edita con la revisión vista y retira tras confirmar', async () => {
    const f = await pintar([FAQ]);
    boton(f, 'Cambiar').click();
    f.detectChanges();
    escribir(f, 'respuesta', 'Cursos, talleres y asesorías.');
    el(f).querySelector('form')!.dispatchEvent(new Event('submit'));
    const put = http.expectOne({ method: 'PUT', url: '/api/admin/conocimiento/faq/f1' });
    expect(put.request.body.expectedRevision).toBe(1);
    expect(put.request.body.marcaId).toBe('m1');
    put.flush({ ...FAQ, revision: 2 });
    await asentar(f);
    http.expectOne({ method: 'GET', url: URL_LISTA }).flush([{ ...FAQ, revision: 2 }]);
    await asentar(f);
    f.detectChanges();

    boton(f, 'Retirar').click();
    f.detectChanges();
    boton(f, 'Sí, retirar').click();
    http.expectOne({ method: 'DELETE', url: '/api/admin/conocimiento/faq/f1' }).flush(null, { status: 204, statusText: 'No Content' });
    await asentar(f);
    http.expectOne({ method: 'GET', url: URL_LISTA }).flush([{ ...FAQ, retirada: true }]);
    await asentar(f);
    f.detectChanges();
    expect(el(f).querySelector('#sin-cerebro')).not.toBeNull();
  });

  it('con la marca archivada no deja agregar ni cambiar', async () => {
    const f = await pintar([FAQ], { ...MARCA, archivada: true });
    expect(boton(f, 'Agregar una pregunta')).toBeUndefined();
    expect(boton(f, 'Cambiar').disabled).toBe(true);
    expect(el(f).textContent).toContain('archivada');
  });

  it('si el servidor dice marca archivada al guardar, lo muestra en llano', async () => {
    const f = await pintar([]);
    boton(f, 'Agregar una pregunta').click();
    f.detectChanges();
    escribir(f, 'pregunta', 'P');
    escribir(f, 'palabras', 'p');
    escribir(f, 'respuesta', 'R');
    el(f).querySelector('form')!.dispatchEvent(new Event('submit'));
    http.expectOne({ method: 'POST', url: '/api/admin/conocimiento/faq' }).flush({ code: 'marca_archivada' }, { status: 409, statusText: 'Conflict' });
    await asentar(f);
    f.detectChanges();
    expect(el(f).querySelector('[role="alert"]')?.textContent).toContain('archivada');
  });
});
