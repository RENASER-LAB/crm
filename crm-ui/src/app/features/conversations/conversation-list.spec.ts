import { Location } from '@angular/common';
import { HttpRequest, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { PaseApi } from '../../core/conversaciones/pase-api';
import { AtencionPendiente } from '../../core/conversaciones/atencion-pendiente';
import type { ConversacionBandejaApi } from '../../core/conversaciones/bandeja-api';
import { ConversationList } from './conversation-list';

const ID = (n: number) => `0192a000-0000-7000-8000-${String(n).padStart(12, '0')}`;

/** Lo que devuelve el chat viejo para el detalle de una conversación. */
const DETALLE_VIEJO = {
  id: 'c1', telefono: '+51******333', telefonoEnmascarado: '+51******333', nombre: 'Rosa del chat viejo',
  evento: null, estadoAsistente: null, ventanaAbierta: false, ventanaExpiraEn: null, mensajes: [],
};

describe('Conversaciones · los chats y, desde su menú, el historial del bot anterior (specs 011 y 052)', () => {
  let f: ComponentFixture<ConversationList>;
  let http: HttpTestingController;
  let pedidasViejas: string[];
  const total = signal(0);
  const items = signal<ConversacionBandejaApi[]>([]);
  const sinConexion = signal(false);

  const el = () => f.nativeElement as HTMLElement;
  const paso = async () => {
    TestBed.tick();
    await new Promise((r) => setTimeout(r, 0));
    f.detectChanges();
  };
  async function pedido(pred: (r: HttpRequest<unknown>) => boolean): Promise<TestRequest> {
    for (let i = 0; i < 30; i++) {
      const r = http.match(pred);
      if (r.length === 1) return r[0];
      if (r.length > 1) throw new Error(`${r.length} pedidos iguales`);
      await new Promise((res) => setTimeout(res, 0));
    }
    throw new Error('No salió el pedido esperado');
  }
  const listaBandeja = (r: HttpRequest<unknown>) => r.url === '/api/bandeja/conversaciones';
  const hayChats = () => el().querySelector('app-bandeja-conversaciones') !== null;
  const hayHistorial = () => el().querySelector('app-historial-conversaciones') !== null;
  /** El menú ⋮ de los chats se abre en una capa aparte, fuera del componente. */
  const delMenu = (texto: string) => {
    el().querySelector<HTMLButtonElement>('[aria-label="Más opciones"]')!.click();
    f.detectChanges();
    [...document.querySelectorAll<HTMLElement>('[role="menuitem"]')].find((b) => b.textContent?.includes(texto))!.click();
    f.detectChanges();
  };

  function configurar(query: Record<string, string>, legado: 'conoce' | 'no-conoce' = 'no-conoce'): void {
    pedidasViejas = [];
    vi.stubGlobal('fetch', vi.fn((url: string) => {
      pedidasViejas.push(url);
      if (url === '/api/conversaciones/c1') {
        return Promise.resolve(new Response(JSON.stringify(DETALLE_VIEJO), { status: legado === 'conoce' ? 200 : 404 }));
      }
      if (url.startsWith('/api/conversaciones/')) return Promise.resolve(new Response('{}', { status: 404 }));
      const cuerpo = url.startsWith('/api/admin/') ? [] : { items: [], total: 0, conteos: {} };
      return Promise.resolve(new Response(JSON.stringify(cuerpo), { status: 200 }));
    }));
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: ActivatedRoute, useValue: { snapshot: { queryParamMap: convertToParamMap(query) } } },
        { provide: PaseApi, useValue: { leer: async () => null } },
        { provide: AtencionPendiente, useValue: { total, items, sinConexion, listo: signal(true), consultar: vi.fn() } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  }

  async function montar(): Promise<void> {
    f = TestBed.createComponent(ConversationList);
    f.detectChanges();
    await paso();
    await sinNumeros();
  }
  /** La lista espera a saber qué números hay (spec 025): aquí, ninguno. */
  async function sinNumeros(): Promise<void> {
    http.match('/api/admin/numeros-whatsapp').forEach((r) => r.flush([]));
    http.match('/api/bandeja/cuentas-de-redes').forEach((r) => r.flush({ items: [] }));
    await paso();
  }

  beforeEach(() => {
    total.set(0);
    items.set([]);
    sinConexion.set(false);
  });

  afterEach(() => {
    f?.destroy();
    // La lista de números (spec 025) la pide también el panel de exportar.
    http.match('/api/admin/numeros-whatsapp').forEach((r) => r.flush([]));
    http.match('/api/admin/eventos').forEach((r) => r.flush([]));
    // El puntaje del coach (spec 043) lo piden las filas; estos tests no lo usan.
    http.match((r) => r.url.endsWith('/scorecard')).forEach((r) => r.flush({}, { status: 404, statusText: 'sin calificar' }));
    http.verify();
    vi.unstubAllGlobals();
  });

  it('abre en los chats, a pantalla completa y sin segundo inicio de sesión', async () => {
    configurar({});
    await montar();
    (await pedido(listaBandeja)).flush({ items: [], next_cursor: null });
    await paso();

    expect(el().querySelector('h1')?.textContent).toBe('Chats');
    expect(hayChats()).toBe(true);
    expect(hayHistorial()).toBe(false);
    expect(el().querySelector('a[target="_blank"]')).toBeNull();
    expect(el().querySelector('input[type="password"]')).toBeNull();
  });

  it('arriba avisa si no hay conexión con el bot', async () => {
    configurar({});
    await montar();
    (await pedido(listaBandeja)).flush({ items: [], next_cursor: null });
    await paso();
    expect(el().querySelector('p.urgente')).toBeNull();
    sinConexion.set(true);
    f.detectChanges();
    expect(el().querySelector('p.urgente')?.textContent).toBe('Sin conexión. Lo que ves puede no estar al día.');
  });

  it('«Exportar a Excel» está en el menú', async () => {
    configurar({});
    await montar();
    (await pedido(listaBandeja)).flush({ items: [], next_cursor: null });
    await paso();
    delMenu('Exportar a Excel');
    expect(el().querySelector('app-dialogo app-exportar-contactos')).not.toBeNull();
  });

  it('los filtros del chat viejo abren «Historial», de solo lectura y con sus filtros de siempre', async () => {
    configurar({ vista: 'pendientes', evento: 'e1' });
    await montar();
    await f.whenStable();
    await paso();

    expect(hayHistorial()).toBe(true);
    expect(pedidasViejas).toContain('/api/conversaciones?atencion=CUALQUIERA&eventoId=e1');
    expect(el().querySelector('.solo-lectura')).not.toBeNull();
    http.expectNone(listaBandeja);
  });

  it('un ?id= que conoce el chat viejo (Interesados, la ficha) se abre en «Historial»', async () => {
    configurar({ id: 'c1' }, 'conoce');
    f = TestBed.createComponent(ConversationList);
    f.detectChanges();
    expect(el().textContent).toContain('Abriendo el chat…');
    await paso();
    await f.whenStable();
    await paso();
    await f.whenStable();
    await paso();

    expect(hayHistorial()).toBe(true);
    expect(el().textContent).toContain('Rosa del chat viejo');
    http.expectNone(listaBandeja);
  });

  it('un ?id= que el chat viejo no conoce se busca en la «Bandeja»', async () => {
    configurar({ id: ID(9) });
    await montar();
    await sinNumeros(); // primero se pregunta al chat viejo
    (await pedido((r) => listaBandeja(r) && r.params.get('limit') === '30')).flush({ items: [], next_cursor: null });
    (await pedido((r) => listaBandeja(r) && r.params.get('pending') === 'true' && r.params.get('limit') === '100')).flush({
      items: [{ conversation_id: ID(9), interlocutor: '51999888777', state: 'PENDIENTE_HUMANO', revision: 2, pending: true }],
    });
    (await pedido((r) => r.url === `/api/bandeja/conversaciones/${ID(9)}/mensajes`)).flush({ items: [], next_cursor: null });
    await paso();

    expect(pedidasViejas).toContain(`/api/conversaciones/${ID(9)}`);
    expect(hayChats()).toBe(true);
    expect(el().querySelector('.cv-hilo-titulo')?.textContent).toContain('+51 999 888 777');
  });

  it('del historial se vuelve a la misma lista, con su botón y con «atrás»', async () => {
    configurar({ vista: 'tomadas' });
    await montar();
    const primera = await pedido(listaBandeja);
    expect(primera.request.params.get('state')).toBe('TOMADA');
    primera.flush({ items: [], next_cursor: null });
    await paso();

    delMenu('Chats antiguos');
    await paso();
    expect(hayHistorial()).toBe(true);
    expect(hayChats()).toBe(false);

    const volver = async (como: () => void) => {
      como();
      await vi.waitFor(async () => {
        await paso();
        expect(hayChats()).toBe(true);
      });
      await sinNumeros();
      const otraVez = await pedido(listaBandeja);
      expect(otraVez.request.params.get('state')).toBe('TOMADA');
      otraVez.flush({ items: [], next_cursor: null });
      await paso();
      expect(hayHistorial()).toBe(false);
    };
    await volver(() => el().querySelector<HTMLButtonElement>('.volver')!.click());
    delMenu('Chats antiguos');
    await paso();
    expect(hayHistorial()).toBe(true);
    await volver(() => TestBed.inject(Location).back());
  });
});
