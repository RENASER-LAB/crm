import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting, TestRequest } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Title } from '@angular/platform-browser';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { AtencionPendiente, MUESTRA_CAMPANA, SONDEO_ATENCION_MS, tituloConContador } from './atencion-pendiente';

describe('tituloConContador', () => {
  it('antepone (N) solo si hay pendientes, «99+» si pasan de 99, y no apila prefijos', () => {
    expect(tituloConContador('Renaser CRM', 3)).toBe('(3) Renaser CRM');
    expect(tituloConContador('(3) Renaser CRM', 5)).toBe('(5) Renaser CRM');
    expect(tituloConContador('(3) Renaser CRM', 0)).toBe('Renaser CRM');
    expect(tituloConContador('Renaser CRM', 0)).toBe('Renaser CRM');
    expect(tituloConContador('Renaser CRM', 100)).toBe('(99+) Renaser CRM');
    expect(tituloConContador('(99+) Renaser CRM', 2)).toBe('(2) Renaser CRM');
  });
});

describe('AtencionPendiente · contador del bot nuevo', () => {
  let http: HttpTestingController;
  let visibilidad: DocumentVisibilityState;

  const conSesion = (activa: boolean) => {
    if (activa) sessionStorage.setItem('renaser.sesion', 'Basic cHVlcnRhOng=');
    else sessionStorage.removeItem('renaser.sesion');
    localStorage.removeItem('renaser.sesion');
  };
  const pedido = (): TestRequest => http.expectOne((r) => r.url === '/api/bandeja/pendientes');
  const item = (id: string) => ({ conversation_id: id, interlocutor: '51999999999', state: 'PENDIENTE_HUMANO', revision: 1, pending: true });

  beforeEach(() => {
    visibilidad = 'visible';
    Object.defineProperty(document, 'visibilityState', { configurable: true, get: () => visibilidad });
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    http = TestBed.inject(HttpTestingController);
    TestBed.inject(Title).setTitle('Renaser CRM');
  });

  afterEach(() => {
    conSesion(false);
    vi.useRealTimers();
    http.verify();
  });

  it('pregunta al bot por /api/bandeja/pendientes, con la muestra para la campana, y lo pone en la pestaña', async () => {
    conSesion(true);
    const atencion = TestBed.inject(AtencionPendiente);

    const consulta = atencion.consultar();
    const req = pedido();
    expect(req.request.params.get('muestra')).toBe(String(MUESTRA_CAMPANA));
    req.flush({ total: 4, hayMas: false, items: [item('a'), item('b')] });
    await consulta;
    TestBed.tick();

    expect(atencion.total()).toBe(4);
    expect(atencion.items().map((c) => c.conversation_id)).toEqual(['a', 'b']);
    expect(atencion.sinConexion()).toBe(false);
    expect(TestBed.inject(Title).getTitle()).toBe('(4) Renaser CRM');
  });

  it('con más de 100 esperando, el contador dice «99+»', async () => {
    conSesion(true);
    const atencion = TestBed.inject(AtencionPendiente);
    const consulta = atencion.consultar();
    pedido().flush({ total: 100, hayMas: true, items: [] });
    await consulta;
    TestBed.tick();
    expect(atencion.total()).toBe(100);
    expect(TestBed.inject(Title).getTitle()).toBe('(99+) Renaser CRM');
  });

  it('con 0 el título queda limpio', async () => {
    conSesion(true);
    const atencion = TestBed.inject(AtencionPendiente);
    let consulta = atencion.consultar();
    pedido().flush({ total: 2, hayMas: false, items: [] });
    await consulta;
    TestBed.tick();

    consulta = atencion.consultar();
    pedido().flush({ total: 0, hayMas: false, items: [] });
    await consulta;
    TestBed.tick();
    expect(TestBed.inject(Title).getTitle()).toBe('Renaser CRM');
  });

  it('si el bot no responde conserva el último número y avisa «sin conexión»', async () => {
    conSesion(true);
    const atencion = TestBed.inject(AtencionPendiente);
    let consulta = atencion.consultar();
    pedido().flush({ total: 2, hayMas: false, items: [item('a')] });
    await consulta;

    consulta = atencion.consultar();
    pedido().flush({ code: 'bandeja_no_disponible', message: 'x' }, { status: 503, statusText: 'No disponible' });
    await consulta;
    expect(atencion.total()).toBe(2);
    expect(atencion.items()).toHaveLength(1);
    expect(atencion.sinConexion()).toBe(true);

    consulta = atencion.consultar();
    pedido().flush({ total: 1, hayMas: false, items: [] });
    await consulta;
    expect(atencion.sinConexion()).toBe(false);
    expect(atencion.total()).toBe(1);
  });

  it('una respuesta vieja no pisa a la nueva', async () => {
    conSesion(true);
    const atencion = TestBed.inject(AtencionPendiente);
    const vieja = atencion.consultar();
    const nueva = atencion.consultar();
    const [rVieja, rNueva] = http.match((r) => r.url === '/api/bandeja/pendientes');
    rNueva.flush({ total: 1, hayMas: false, items: [] });
    rVieja.flush({ total: 9, hayMas: false, items: [] });
    await Promise.all([vieja, nueva]);
    expect(atencion.total()).toBe(1);
  });

  it('con la pestaña oculta no llama a la API, y al volver pregunta enseguida', async () => {
    conSesion(true);
    visibilidad = 'hidden';
    const atencion = TestBed.inject(AtencionPendiente);
    await atencion.consultar();
    http.expectNone((r) => r.url === '/api/bandeja/pendientes');

    vi.useFakeTimers();
    atencion.iniciar();
    http.expectNone((r) => r.url === '/api/bandeja/pendientes');
    visibilidad = 'visible';
    document.dispatchEvent(new Event('visibilitychange'));
    pedido().flush({ total: 3, hayMas: false, items: [] });
  });

  it('sondea cada 5 segundos mientras la pestaña está visible', async () => {
    conSesion(true);
    vi.useFakeTimers();
    const atencion = TestBed.inject(AtencionPendiente);
    atencion.iniciar();
    pedido().flush({ total: 0, hayMas: false, items: [] });
    await vi.advanceTimersByTimeAsync(SONDEO_ATENCION_MS);
    pedido().flush({ total: 1, hayMas: false, items: [] });
    await vi.advanceTimersByTimeAsync(SONDEO_ATENCION_MS);
    pedido().flush({ total: 2, hayMas: false, items: [] });
    await vi.advanceTimersByTimeAsync(0);
    expect(atencion.total()).toBe(2);
    expect(SONDEO_ATENCION_MS).toBeLessThan(10_000); // SC-005: en el contador en menos de 10 s
  });

  it('sin sesión no llama a la API', async () => {
    conSesion(false);
    await TestBed.inject(AtencionPendiente).consultar();
    http.expectNone((r) => r.url === '/api/bandeja/pendientes');
  });
});
