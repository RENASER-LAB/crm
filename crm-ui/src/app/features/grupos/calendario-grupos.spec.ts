import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { GruposApi } from '../../core/grupos/grupos-api';
import { gruposFalsos } from '../../core/grupos/grupos-prueba';
import { CalendarioGrupos } from './calendario-grupos';

const URL = '/api/admin/campanas/c1/publicaciones-grupo';
const GRUPOS = [
  { id: 'g1', nombre: 'Arequipa', enlace: 'https://x', ciudades: [], fueraDelPeru: false, activo: true, revision: 1, enUso: { campanas: 1, eventos: 0 } },
  { id: 'g2', nombre: 'Cusco', enlace: 'https://y', ciudades: [], fueraDelPeru: false, activo: true, revision: 1, enUso: { campanas: 1, eventos: 0 } },
];
const pub = (id: string, grupoId: string, fechaHora: string, estado: string, extra: object = {}) => ({
  id, grupoId, grupoNombre: grupoId === 'g1' ? 'Arequipa' : 'Cusco', fechaHora, tipo: 'TEXTO', redacciones: ['Hoy es el día, los esperamos'],
  materialId: null, estado, revision: 2, ...extra,
});
const SEMANA = {
  publicadorActivo: false,
  publicaciones: [
    pub('p1', 'g1', '2026-12-01T09:00', 'PROGRAMADA'),
    pub('p2', 'g1', '2026-12-02T07:00', 'ENTREGADA'),
    pub('p3', 'g2', '2026-12-02T10:30', 'SIN_ADMIN'),
  ],
};

async function asentar(f: ComponentFixture<unknown>): Promise<void> {
  await f.whenStable();
  await new Promise((r) => setTimeout(r));
  f.detectChanges();
}

describe('CalendarioGrupos (spec 044, U-01)', () => {
  let http: HttpTestingController;
  beforeEach(() => {
    const grupos = gruposFalsos();
    grupos.listar.mockResolvedValue(GRUPOS);
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), { provide: GruposApi, useValue: grupos }] });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  const lista = () => http.expectOne((r) => r.method === 'GET' && r.url === URL);
  async function pintar(datos: object = SEMANA): Promise<{ f: ComponentFixture<CalendarioGrupos>; el: HTMLElement; peticion: TestRequest }> {
    const f = TestBed.createComponent(CalendarioGrupos);
    f.componentRef.setInput('campanaId', 'c1');
    f.componentRef.setInput('semana', '2026-12-02');
    f.detectChanges();
    TestBed.tick();
    const peticion = lista();
    peticion.flush(datos);
    await asentar(f);
    return { f, el: f.nativeElement as HTMLElement, peticion };
  }
  const boton = (el: HTMLElement, texto: string) => [...el.querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.trim().startsWith(texto))!;
  const fila = (el: HTMLElement, id: string) => el.querySelector<HTMLElement>(`[data-publicacion="${id}"]`)!;
  function escribir(el: HTMLElement, selector: string, valor: string): void {
    const c = el.querySelector<HTMLInputElement | HTMLSelectElement | HTMLTextAreaElement>(selector)!;
    c.value = valor;
    c.dispatchEvent(new Event(c.tagName === 'SELECT' ? 'change' : 'input'));
  }

  it('pide la semana de lunes a domingo y dibuja las 3 publicaciones por día con su estado', async () => {
    const { el, peticion } = await pintar();
    expect(peticion.request.params.get('desde')).toBe('2026-11-30');
    expect(peticion.request.params.get('hasta')).toBe('2026-12-06');
    expect(el.querySelectorAll('[data-dia]')).toHaveLength(7);
    expect(el.querySelectorAll('[data-publicacion]')).toHaveLength(3);
    expect(el.querySelector('[data-dia="2026-12-02"]')!.querySelectorAll('[data-publicacion]')).toHaveLength(2);
    expect(fila(el, 'p1').textContent).toContain('Programada');
    expect(fila(el, 'p2').textContent).toContain('Entregada a la administradora');
    expect(fila(el, 'p3').textContent).toContain('Sin administradora');
  });

  it('avisa qué grupo no tiene administradora', async () => {
    const { el } = await pintar();
    const aviso = el.querySelector('[data-aviso-sin-admin]')!;
    expect(aviso.textContent).toContain('Cusco');
    expect(aviso.textContent).not.toContain('Arequipa');
  });

  it('no deja ver ningún teléfono', async () => {
    const { el } = await pintar();
    expect(el.textContent).not.toMatch(/\+?\d{9,}/);
  });

  it('el interruptor del publicador nace apagado y se enciende con un PUT', async () => {
    const { f, el } = await pintar();
    expect(el.querySelector('[data-estado-publicador]')!.textContent).toContain('apagado');
    boton(el, 'Encender').click();
    const r = http.expectOne({ method: 'PUT', url: '/api/admin/campanas/c1/publicador' });
    expect(r.request.body).toEqual({ activo: true });
    r.flush({ activo: true });
    await asentar(f);
    expect(el.querySelector('[data-estado-publicador]')!.textContent).toContain('encendido');
  });

  it('cambiar de semana vuelve a pedir el rango siguiente', async () => {
    const { f, el } = await pintar();
    boton(el, 'Semana siguiente').click();
    f.detectChanges();
    TestBed.tick();
    const r = lista();
    expect(r.request.params.get('desde')).toBe('2026-12-07');
    r.flush({ publicadorActivo: false, publicaciones: [] });
    await asentar(f);
    expect(el.textContent).toContain('Esta semana no hay publicaciones');
  });

  it('el filtro por grupo lo manda al CRM', async () => {
    const { f, el } = await pintar();
    escribir(el, 'select[name="filtro-grupo"]', 'g2');
    f.detectChanges();
    const r = lista();
    expect(r.request.params.get('grupoId')).toBe('g2');
    r.flush({ publicadorActivo: false, publicaciones: [] });
    await asentar(f);
  });

  it('programar: no guarda sin lo necesario y, completo, crea con Idempotency-Key', async () => {
    const { f, el } = await pintar();
    boton(el, 'Programar una publicación').click();
    f.detectChanges();
    expect(boton(el, 'Guardar').disabled).toBe(true);
    expect(el.textContent).toContain('Elige el grupo.');
    escribir(el, 'select[name="grupo"]', 'g1');
    escribir(el, 'input[name="fecha"]', '2026-12-03');
    escribir(el, 'input[name="hora"]', '08:00');
    escribir(el, 'textarea', 'Buenos días, hoy empezamos');
    f.detectChanges();
    expect(boton(el, 'Guardar').disabled).toBe(false);
    boton(el, 'Guardar').click();
    const r = http.expectOne({ method: 'POST', url: URL });
    expect(r.request.headers.get('Idempotency-Key')).toBeTruthy();
    expect(r.request.body).toEqual({ grupoId: 'g1', fechaHora: '2026-12-03T08:00', tipo: 'TEXTO', redacciones: ['Buenos días, hoy empezamos'], materialId: null });
    r.flush({ id: 'p9' });
    await asentar(f);
    lista().flush(SEMANA);
    await asentar(f);
  });

  it('mover una publicación programada la edita con la revisión que se vio; la entregada no se edita', async () => {
    const { f, el } = await pintar();
    expect([...fila(el, 'p2').querySelectorAll('button')].some((b) => b.textContent?.includes('Editar'))).toBe(false);
    boton(fila(el, 'p1'), 'Editar').click();
    f.detectChanges();
    escribir(el, 'input[name="hora"]', '10:00');
    f.detectChanges();
    boton(el, 'Guardar').click();
    const r = http.expectOne({ method: 'PUT', url: '/api/admin/publicaciones-grupo/p1' });
    expect(r.request.body.expectedRevision).toBe(2);
    expect(r.request.body.fechaHora).toBe('2026-12-01T10:00');
    r.flush(pub('p1', 'g1', '2026-12-01T10:00', 'PROGRAMADA'));
    await asentar(f);
    lista().flush(SEMANA);
    await asentar(f);
  });

  it('cancelar pide confirmar y manda la revisión', async () => {
    const { f, el } = await pintar();
    boton(fila(el, 'p1'), 'Cancelar').click();
    f.detectChanges();
    expect(el.textContent).toContain('¿Cancelar esta publicación?');
    boton(el, 'Sí, cancelar').click();
    const r = http.expectOne((x) => x.method === 'DELETE' && x.url === '/api/admin/publicaciones-grupo/p1');
    expect(r.request.params.get('expectedRevision')).toBe('2');
    r.flush(null);
    await asentar(f);
    lista().flush(SEMANA);
    await asentar(f);
  });

  it('duplicar la lleva a otra hora', async () => {
    const { f, el } = await pintar();
    boton(fila(el, 'p1'), 'Duplicar').click();
    f.detectChanges();
    escribir(el, 'input[name="duplicar-fecha"]', '2026-12-04');
    escribir(el, 'input[name="duplicar-hora"]', '18:00');
    f.detectChanges();
    boton(el, 'Duplicar aquí').click();
    const r = http.expectOne({ method: 'POST', url: '/api/admin/publicaciones-grupo/p1/duplicar' });
    expect(r.request.body).toEqual({ fechaHora: '2026-12-04T18:00' });
    expect(r.request.headers.get('Idempotency-Key')).toBeTruthy();
    r.flush(pub('p4', 'g1', '2026-12-04T18:00', 'PROGRAMADA'));
    await asentar(f);
    lista().flush(SEMANA);
    await asentar(f);
  });

  it('si alguien se adelantó (409) lo dice y recarga la semana', async () => {
    const { f, el } = await pintar();
    boton(fila(el, 'p1'), 'Editar').click();
    f.detectChanges();
    boton(el, 'Guardar').click();
    http.expectOne({ method: 'PUT', url: '/api/admin/publicaciones-grupo/p1' }).flush({ code: 'revision_obsoleta' }, { status: 409, statusText: 'x' });
    await asentar(f);
    expect(el.querySelector('[role="alert"]')!.textContent).toContain('Alguien cambió');
    lista().flush(SEMANA);
    await asentar(f);
  });

  it('si no carga, dice por qué y deja reintentar', async () => {
    const f = TestBed.createComponent(CalendarioGrupos);
    f.componentRef.setInput('campanaId', 'c1');
    f.componentRef.setInput('semana', '2026-12-02');
    f.detectChanges();
    TestBed.tick();
    lista().flush(null, { status: 500, statusText: 'x' });
    await asentar(f);
    const el = f.nativeElement as HTMLElement;
    expect(el.querySelector('[role="alert"]')).toBeTruthy();
    boton(el, 'Reintentar').click();
    lista().flush(SEMANA);
    await asentar(f);
    vi.useRealTimers();
  });
});
