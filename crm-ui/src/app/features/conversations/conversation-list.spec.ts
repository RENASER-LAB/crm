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

describe('Conversaciones · una sola pantalla con «Bandeja» e «Historial» (spec 011)', () => {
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
  const pestanas = () => [...el().querySelectorAll<HTMLElement>('[role="tab"]')];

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
        { provide: AtencionPendiente, useValue: { total, items, sinConexion, consultar: vi.fn() } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  }

  async function montar(): Promise<void> {
    f = TestBed.createComponent(ConversationList);
    f.detectChanges();
    await paso();
  }

  beforeEach(() => {
    total.set(0);
    items.set([]);
    sinConexion.set(false);
  });

  afterEach(() => {
    f?.destroy();
    // La lista de números (spec 025) la piden la bandeja y el panel de exportar; los tests que no la usan la dejan vacía.
    http.match('/api/admin/numeros-whatsapp').forEach((r) => r.flush([]));
    // El puntaje del coach (spec 043) lo piden las filas; estos tests no lo usan.
    http.match((r) => r.url.endsWith('/scorecard')).forEach((r) => r.flush({}, { status: 404, statusText: 'sin calificar' }));
    http.verify();
    vi.unstubAllGlobals();
  });

  it('abre en «Bandeja», con el contador de las que esperan, y no enlaza a la bandeja aparte', async () => {
    total.set(3);
    configurar({});
    await montar();
    (await pedido(listaBandeja)).flush({ items: [], next_cursor: null });
    await paso();

    expect(el().querySelector('h1')?.textContent).toBe('Conversaciones');
    expect(pestanas().map((p) => p.textContent?.replace(/\s+/g, ' ').trim())).toEqual(['Bandeja 3', 'Historial']);
    expect(pestanas()[0].getAttribute('aria-selected')).toBe('true');
    expect(el().querySelector('app-bandeja-conversaciones')).not.toBeNull();
    expect(el().querySelector('app-historial-conversaciones')).toBeNull();
    expect(el().textContent).not.toContain('Abrir bandeja de atención');
    expect(el().querySelector('a[target="_blank"]')).toBeNull();
    // Sin segundo inicio de sesión: ni usuario ni contraseña en ningún sitio.
    expect(el().querySelector('input[type="password"]')).toBeNull();
  });

  it('la franja avisa cuántas esperan, las demoradas y si no hay conexión con el bot', async () => {
    total.set(2);
    items.set([
      { conversation_id: ID(1), interlocutor: '51999', state: 'PENDIENTE_HUMANO', revision: 1, pending: true, last_activity: new Date(Date.now() - 40 * 60_000).toISOString() },
    ]);
    sinConexion.set(true);
    configurar({});
    await montar();
    (await pedido(listaBandeja)).flush({ items: [], next_cursor: null });
    await paso();

    const franja = el().querySelector('.franja')!;
    expect(franja.textContent).toContain('2 conversaciones esperan a una persona · 1 con más de 15 min');
    expect(franja.textContent).toContain('Sin conexión con el bot');
    expect(franja.classList).toContain('urgente');
  });

  it('los filtros del chat viejo abren «Historial», de solo lectura y con sus filtros de siempre', async () => {
    configurar({ vista: 'pendientes', evento: 'e1' });
    await montar();
    await f.whenStable();
    await paso();

    expect(pestanas()[1].getAttribute('aria-selected')).toBe('true');
    expect(el().querySelector('app-historial-conversaciones')).not.toBeNull();
    expect(pedidasViejas).toContain('/api/conversaciones?atencion=CUALQUIERA&eventoId=e1');
    expect(el().querySelector('.solo-lectura')).not.toBeNull();
    http.expectNone(listaBandeja);
  });

  it('un ?id= que conoce el chat viejo (Interesados, la ficha) se abre en «Historial»', async () => {
    configurar({ id: 'c1' }, 'conoce');
    f = TestBed.createComponent(ConversationList);
    f.detectChanges();
    expect(el().textContent).toContain('Abriendo la conversación…');
    await paso();
    await f.whenStable();
    await paso();
    await f.whenStable();
    await paso();

    expect(pestanas()[1].getAttribute('aria-selected')).toBe('true');
    expect(el().textContent).toContain('Rosa del chat viejo');
    http.expectNone(listaBandeja);
  });

  it('un ?id= que el chat viejo no conoce se busca en la «Bandeja»', async () => {
    configurar({ id: ID(9) });
    await montar();
    await paso();
    (await pedido((r) => listaBandeja(r) && r.params.get('limit') === '30')).flush({ items: [], next_cursor: null });
    (await pedido((r) => listaBandeja(r) && r.params.get('pending') === 'true' && r.params.get('limit') === '100')).flush({
      items: [{ conversation_id: ID(9), interlocutor: '51999888777', state: 'PENDIENTE_HUMANO', revision: 2, pending: true }],
    });
    (await pedido((r) => r.url === `/api/bandeja/conversaciones/${ID(9)}/mensajes`)).flush({ items: [], next_cursor: null });
    await paso();

    expect(pedidasViejas).toContain(`/api/conversaciones/${ID(9)}`);
    expect(pestanas()[0].getAttribute('aria-selected')).toBe('true');
    expect(el().querySelector('.cv-hilo-titulo')?.textContent).toContain('+51 999 888 777');
  });

  it('cambiar de pestaña no vuelve a aplicar la URL de entrada', async () => {
    configurar({ vista: 'tomadas' });
    await montar();
    const primera = await pedido(listaBandeja);
    expect(primera.request.params.get('state')).toBe('TOMADA');
    primera.flush({ items: [], next_cursor: null });
    await paso();

    pestanas()[1].click();
    await paso();
    expect(el().querySelector('app-historial-conversaciones')).not.toBeNull();
    expect(el().querySelector('app-bandeja-conversaciones')).toBeNull();

    pestanas()[0].click();
    await paso();
    const otraVez = await pedido(listaBandeja);
    expect(otraVez.request.params.get('pending')).toBe('true');
    expect(otraVez.request.params.has('state')).toBe(false);
    otraVez.flush({ items: [], next_cursor: null });
  });
});
