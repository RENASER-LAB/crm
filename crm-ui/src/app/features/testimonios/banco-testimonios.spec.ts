import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { BancoTestimonios } from './banco-testimonios';

const URL = '/api/admin/testimonios';
const MARCAS = [
  { id: 'm1', nombre: 'RENASER', slug: 'renaser', iniciales: 'RE', color: '#000', archivada: false, cuentas: 1 },
  { id: 'm2', nombre: 'Escuela', slug: 'escuela', iniciales: 'ES', color: '#111', archivada: false, cuentas: 1 },
];
const t = (id: string, extra: object = {}) => ({
  id, marcaId: 'm1', marcaNombre: 'RENASER', campanaId: 'c1', campanaNombre: 'Riqueza', programa: 'Ventas', permiso: 'CON_NOMBRE', estado: 'CON_ARCHIVO',
  nombrePublico: 'Ana Pérez', resumen: 'Pasé de dudar a cobrar el doble', transcripcion: 'Antes dudaba', tieneArchivo: true, revision: 4, ...extra,
});
const BANCO = { puedeVerSinPermiso: false, items: [t('t1'), t('t2', { permiso: 'ANONIMO', nombrePublico: 'Luis Quispe', tieneArchivo: false, transcripcion: null })] };

async function asentar(f: ComponentFixture<unknown>): Promise<void> {
  await f.whenStable();
  await new Promise((r) => setTimeout(r));
  f.detectChanges();
}

describe('BancoTestimonios (spec 044, U-04)', () => {
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  const lista = () => http.expectOne((r) => r.method === 'GET' && r.url === URL);
  async function pintar(banco: object = BANCO) {
    const f = TestBed.createComponent(BancoTestimonios);
    f.detectChanges();
    TestBed.tick();
    http.expectOne({ method: 'GET', url: '/api/admin/marcas' }).flush(MARCAS);
    lista().flush(banco);
    await asentar(f);
    const el = f.nativeElement as HTMLElement;
    const tarjeta = (id: string) => el.querySelector<HTMLElement>(`[data-testimonio="${id}"]`)!;
    const boton = (en: ParentNode, texto: string) => [...en.querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.trim().startsWith(texto))!;
    const elegir = (sel: string, v: string) => {
      const c = el.querySelector<HTMLSelectElement | HTMLInputElement>(sel)!;
      c.value = v;
      c.dispatchEvent(new Event(c.tagName === 'SELECT' ? 'change' : 'input'));
      f.detectChanges();
      TestBed.tick();
    };
    return { f, el, tarjeta, boton, elegir };
  }

  it('con el filtro de marca RENASER pide solo esa marca y lista lo que el CRM devuelve', async () => {
    const { f, el, elegir } = await pintar();
    elegir('select[name="marca"]', 'm1');
    const r = lista();
    expect(r.request.params.get('marcaId')).toBe('m1');
    r.flush({ puedeVerSinPermiso: false, items: [t('t1')] });
    await asentar(f);
    expect(el.querySelectorAll('[data-testimonio]')).toHaveLength(1);
    expect(el.querySelector('[data-testimonio="t1"]')!.textContent).toContain('RENASER');
  });

  it('la tarjeta con permiso muestra su nombre; la anónima nunca lo muestra', async () => {
    const { tarjeta } = await pintar();
    expect(tarjeta('t1').textContent).toContain('Ana Pérez');
    expect(tarjeta('t2').textContent).toContain('Anónimo');
    expect(tarjeta('t2').textContent).not.toContain('Luis');
  });

  it('no deja ver ningún teléfono', async () => {
    const { el } = await pintar();
    expect(el.textContent).not.toMatch(/\+?\d{9,}/);
  });

  it('el filtro «Sin permiso» solo aparece a quien administra la marca', async () => {
    const sin = await pintar();
    const opciones = [...sin.el.querySelectorAll<HTMLOptionElement>('select[name="permiso"] option')].map((o) => o.textContent?.trim());
    expect(opciones).not.toContain('Sin permiso (solo equipo)');
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    const con = await pintar({ puedeVerSinPermiso: true, items: [] });
    const opciones2 = [...con.el.querySelectorAll<HTMLOptionElement>('select[name="permiso"] option')].map((o) => o.textContent?.trim());
    expect(opciones2).toContain('Sin permiso (solo equipo)');
  });

  it('filtra por permiso, programa y estado mandando solo lo que se eligió', async () => {
    const { f, elegir } = await pintar();
    elegir('select[name="permiso"]', 'ANONIMO');
    let r = lista();
    expect(r.request.params.get('permiso')).toBe('ANONIMO');
    r.flush(BANCO);
    await asentar(f);
    elegir('select[name="estado"]', 'CON_ARCHIVO');
    r = lista();
    expect(r.request.params.get('estado')).toBe('CON_ARCHIVO');
    expect(r.request.params.has('programa')).toBe(false);
    r.flush(BANCO);
    await asentar(f);
  });

  it('ver el video pide el enlace firmado y lo muestra', async () => {
    const { f, tarjeta, boton } = await pintar();
    expect(boton(tarjeta('t2'), 'Ver video')).toBeUndefined();
    boton(tarjeta('t1'), 'Ver video').click();
    http.expectOne('/api/admin/testimonios/t1/archivo').flush({ url: 'https://firmado/x.mp4' });
    await asentar(f);
    expect(tarjeta('t1').querySelector('video')!.getAttribute('src')).toBe('https://firmado/x.mp4');
  });

  it('edita la transcripción a mano y la guarda con la revisión que se vio', async () => {
    const { f, tarjeta, boton } = await pintar();
    const caja = tarjeta('t1').querySelector<HTMLTextAreaElement>('textarea')!;
    expect(caja.value).toBe('Antes dudaba');
    caja.value = 'Antes dudaba de mis precios';
    caja.dispatchEvent(new Event('input'));
    f.detectChanges();
    boton(tarjeta('t1'), 'Guardar transcripción').click();
    const r = http.expectOne({ method: 'PUT', url: '/api/admin/testimonios/t1/transcripcion' });
    expect(r.request.body).toEqual({ transcripcion: 'Antes dudaba de mis precios', expectedRevision: 4 });
    r.flush(t('t1', { transcripcion: 'Antes dudaba de mis precios', revision: 5 }));
    await asentar(f);
    expect(tarjeta('t1').textContent).toContain('Guardada');
  });

  it('retirar un testimonio pide confirmar y lo oculta', async () => {
    const { f, el, tarjeta, boton } = await pintar();
    boton(tarjeta('t1'), 'Retirar').click();
    f.detectChanges();
    expect(el.textContent).toContain('Se borra el video a los 7 días');
    boton(tarjeta('t1'), 'Sí, retirar').click();
    http.expectOne({ method: 'POST', url: '/api/admin/testimonios/t1/revocar' }).flush(t('t1', { estado: 'REVOCADO' }));
    await asentar(f);
    expect(tarjeta('t1')).toBeNull();
    expect(tarjeta('t2')).toBeTruthy();
  });

  it('sin permiso para retirar lo dice en llano', async () => {
    const { f, tarjeta, boton } = await pintar();
    boton(tarjeta('t1'), 'Retirar').click();
    f.detectChanges();
    boton(tarjeta('t1'), 'Sí, retirar').click();
    http.expectOne({ method: 'POST', url: '/api/admin/testimonios/t1/revocar' }).flush(null, { status: 403, statusText: 'x' });
    await asentar(f);
    expect(tarjeta('t1').querySelector('[role="alert"]')!.textContent).toContain('permiso');
  });

  it('si no carga, lo dice y deja reintentar; sin testimonios, lo dice', async () => {
    const f = TestBed.createComponent(BancoTestimonios);
    f.detectChanges();
    TestBed.tick();
    http.expectOne('/api/admin/marcas').flush(MARCAS);
    lista().flush(null, { status: 500, statusText: 'x' });
    await asentar(f);
    const el = f.nativeElement as HTMLElement;
    expect(el.querySelector('[role="alert"]')).toBeTruthy();
    [...el.querySelectorAll('button')].find((b) => b.textContent?.includes('Reintentar'))!.click();
    lista().flush({ puedeVerSinPermiso: false, items: [] });
    await asentar(f);
    expect(el.textContent).toContain('No hay testimonios');
  });
});
