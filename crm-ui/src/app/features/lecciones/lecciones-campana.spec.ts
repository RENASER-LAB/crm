import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { LeccionesCampana } from './lecciones-campana';

const URL = '/api/admin/campanas/c1/lecciones';
const MATERIAL = '/api/admin/marcas/m1/material';
const lec = (id: string, orden: number, extra: object = {}) => ({
  id, orden, dia: orden - 1, hora: '09:00', tipo: 'LECCION', titulo: `Clase ${orden}`, redacciones: [`Texto de la clase ${orden}`],
  pregunta: '¿Qué precio cobras hoy?', materialId: null, plantillaRespaldo: null, revision: 3, ...extra,
});
const GUARDADO = { activas: false, lecciones: [lec('l2', 2), lec('l1', 1)] };
const PIEZAS = {
  items: [
    { id: 'a1', tipo: 'AUDIO', nombre: 'Audio de bienvenida', activo: true, palabras: [] },
    { id: 'v1', tipo: 'VIDEO', nombre: 'Video de precios', activo: true, palabras: [] },
    { id: 'e1', tipo: 'ENLACE', nombre: 'Un enlace', activo: true, palabras: [] },
  ],
  total: 3,
};

async function asentar(f: ComponentFixture<unknown>): Promise<void> {
  await f.whenStable();
  await new Promise((r) => setTimeout(r));
  f.detectChanges();
}

describe('LeccionesCampana (spec 044, U-03)', () => {
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  async function pintar(datos: object = GUARDADO) {
    const f = TestBed.createComponent(LeccionesCampana);
    f.componentRef.setInput('campanaId', 'c1');
    f.componentRef.setInput('marcaId', 'm1');
    f.detectChanges();
    TestBed.tick();
    http.expectOne({ method: 'GET', url: URL }).flush(datos);
    await asentar(f);
    const el = f.nativeElement as HTMLElement;
    const boton = (t: string) => [...el.querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.trim().startsWith(t))!;
    const escribir = (sel: string, v: string) => {
      const c = el.querySelector<HTMLInputElement | HTMLTextAreaElement | HTMLSelectElement>(sel)!;
      c.value = v;
      c.dispatchEvent(new Event(c.tagName === 'SELECT' ? 'change' : 'input'));
      f.detectChanges();
    };
    const recargar = async () => {
      http.expectOne({ method: 'GET', url: URL }).flush(GUARDADO);
      await asentar(f);
    };
    return { f, el, boton, escribir, recargar };
  }

  it('lista las lecciones en orden con su día y hora', async () => {
    const { el } = await pintar();
    const filas = [...el.querySelectorAll<HTMLElement>('[data-leccion]')];
    expect(filas.map((x) => x.getAttribute('data-leccion'))).toEqual(['l1', 'l2']);
    expect(filas[0].textContent).toContain('Clase 1');
    expect(filas[0].textContent).toContain('Día 0');
    expect(filas[0].textContent).toContain('09:00');
  });

  it('crea 2 lecciones: cada una con su pregunta y su Idempotency-Key', async () => {
    const { f, boton, escribir, recargar } = await pintar({ activas: false, lecciones: [] });
    for (const n of [1, 2]) {
      boton('Agregar lección').click();
      f.detectChanges();
      http.match((r) => r.url === MATERIAL).forEach((r) => r.flush({ items: [], total: 0 }));
      escribir('[name="titulo"]', `Clase ${n}`);
      escribir('textarea', `Texto ${n}`);
      escribir('[name="pregunta"]', `¿Qué aprendiste en la clase ${n}?`);
      boton('Guardar').click();
      const r = http.expectOne({ method: 'POST', url: URL });
      expect(r.request.headers.get('Idempotency-Key')).toBeTruthy();
      expect(r.request.body).toMatchObject({ orden: n, titulo: `Clase ${n}`, redacciones: [`Texto ${n}`], pregunta: `¿Qué aprendiste en la clase ${n}?`, tipo: 'LECCION' });
      r.flush({ id: 'x' });
      await asentar(f);
      http.expectOne({ method: 'GET', url: URL }).flush({ activas: false, lecciones: n === 1 ? [lec('l1', 1)] : [] });
      await asentar(f);
    }
    void recargar;
  });

  it('sin pregunta no se guarda y el mensaje dice por qué', async () => {
    const { f, el, boton, escribir } = await pintar({ activas: false, lecciones: [] });
    boton('Agregar lección').click();
    f.detectChanges();
    http.match((r) => r.url === MATERIAL);
    escribir('[name="titulo"]', 'Clase 1');
    escribir('textarea', 'Texto');
    expect(el.textContent).toContain('Escribe la pregunta de cierre: es lo que hace que la persona responda.');
    expect(boton('Guardar').disabled).toBe(true);
    escribir('[name="pregunta"]', 'Cuéntame');
    expect(el.textContent).toContain('La pregunta debe terminar en «?».');
    expect(boton('Guardar').disabled).toBe(true);
  });

  it('elige una pieza de la biblioteca (sin enlaces) y la plantilla de respaldo', async () => {
    const { f, el, boton, escribir } = await pintar({ activas: false, lecciones: [] });
    boton('Agregar lección').click();
    f.detectChanges();
    http.expectOne((r) => r.url === MATERIAL).flush(PIEZAS);
    await asentar(f);
    const opciones = [...el.querySelectorAll<HTMLOptionElement>('select[name="pieza"] option')].map((o) => o.textContent?.trim());
    expect(opciones).toEqual(['Sin pieza', 'Audio de bienvenida (audio)', 'Video de precios (video)']);
    escribir('select[name="pieza"]', 'a1');
    escribir('[name="plantilla"]', 'leccion_respaldo');
    escribir('[name="titulo"]', 'Clase 1');
    escribir('textarea', 'Texto');
    escribir('[name="pregunta"]', '¿Y tú?');
    boton('Guardar').click();
    const r = http.expectOne({ method: 'POST', url: URL });
    expect(r.request.body).toMatchObject({ materialId: 'a1', plantillaRespaldo: 'leccion_respaldo' });
    r.flush({ id: 'x' });
    await asentar(f);
    http.expectOne({ method: 'GET', url: URL }).flush({ activas: false, lecciones: [] });
    await asentar(f);
  });

  it('la vista previa muestra el texto y la pregunta como llegarán', async () => {
    const { f, el, boton, escribir } = await pintar({ activas: false, lecciones: [] });
    boton('Agregar lección').click();
    f.detectChanges();
    http.expectOne((r) => r.url === MATERIAL).flush(PIEZAS);
    escribir('textarea', 'Hoy vemos precios');
    escribir('[name="pregunta"]', '¿Cuánto cobras?');
    const previa = el.querySelector('[data-vista-previa]')!;
    expect(previa.textContent).toContain('Hoy vemos precios');
    expect(previa.textContent).toContain('¿Cuánto cobras?');
  });

  it('el pedido de resumen no lleva pregunta aparte', async () => {
    const { f, el, boton, escribir } = await pintar({ activas: false, lecciones: [] });
    boton('Agregar pedido de resumen').click();
    f.detectChanges();
    http.expectOne((r) => r.url === MATERIAL).flush(PIEZAS);
    expect(el.querySelector('[name="pregunta"]')).toBeNull();
    escribir('[name="titulo"]', 'Tu resumen');
    escribir('textarea', '¿Qué fue lo que más te movió hoy?');
    expect(boton('Guardar').disabled).toBe(false);
  });

  it('el interruptor de lecciones nace apagado y se enciende', async () => {
    const { f, el, boton } = await pintar();
    expect(el.querySelector('[data-estado-lecciones]')!.textContent).toContain('apagadas');
    boton('Encender').click();
    const r = http.expectOne({ method: 'PUT', url: `${URL}/activas` });
    expect(r.request.body).toEqual({ activas: true });
    r.flush({ activas: true });
    await asentar(f);
    expect(el.querySelector('[data-estado-lecciones]')!.textContent).toContain('encendidas');
  });

  it('editar manda la revisión que se vio; quitar pide confirmar', async () => {
    const { f, el, boton, escribir, recargar } = await pintar();
    http.match((r) => r.url === MATERIAL);
    (el.querySelector('[data-leccion="l1"] button') as HTMLButtonElement).click();
    f.detectChanges();
    http.match((r) => r.url === MATERIAL);
    escribir('[name="titulo"]', 'Clase uno');
    boton('Guardar').click();
    const r = http.expectOne({ method: 'PUT', url: `${URL}/l1` });
    expect(r.request.body.expectedRevision).toBe(3);
    expect(r.request.body.titulo).toBe('Clase uno');
    r.flush(lec('l1', 1));
    await asentar(f);
    await recargar();
    const quitar = [...el.querySelectorAll<HTMLButtonElement>('[data-leccion="l2"] button')].find((b) => b.textContent?.includes('Quitar'))!;
    quitar.click();
    f.detectChanges();
    expect(el.textContent).toContain('¿Quitar esta lección?');
    boton('Sí, quitar').click();
    http.expectOne({ method: 'DELETE', url: `${URL}/l2` }).flush(null);
    await asentar(f);
    await recargar();
  });

  it('un orden repetido o un conflicto se dicen en llano', async () => {
    const { f, el, boton, escribir } = await pintar({ activas: false, lecciones: [] });
    boton('Agregar lección').click();
    f.detectChanges();
    http.match((r) => r.url === MATERIAL);
    escribir('[name="titulo"]', 'Clase 1');
    escribir('textarea', 'Texto');
    escribir('[name="pregunta"]', '¿Y tú?');
    boton('Guardar').click();
    http.expectOne({ method: 'POST', url: URL }).flush({ code: 'orden_repetido' }, { status: 409, statusText: 'x' });
    await asentar(f);
    expect(el.querySelector('[role="alert"]')!.textContent).toContain('orden');
    http.expectOne({ method: 'GET', url: URL }).flush({ activas: false, lecciones: [] });
    await asentar(f);
  });
});
