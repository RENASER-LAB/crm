import { HttpRequest, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { AtencionPendiente } from '../../core/conversaciones/atencion-pendiente';
import type { ConversacionBandejaApi, EstadoAtencion } from '../../core/conversaciones/bandeja-api';
import { PATRON_UUID_V7 } from '../../shared/id';
import { AtencionConversacion } from './atencion';
import { ConversacionAbierta } from './conversacion-abierta';

const ID = '0192a000-0000-7000-8000-000000000001';
const URL_ATENCION = `/api/bandeja/conversaciones/${ID}/atencion`;
const ventana = () => new Date(Date.now() + 20 * 3_600_000).toISOString();

const conversacion = (extra: Partial<ConversacionBandejaApi> = {}): ConversacionBandejaApi => ({
  conversation_id: ID, interlocutor: '51999888777', state: 'PENDIENTE_HUMANO', revision: 3, pending: true,
  window_until: ventana(), operador_id: null, responsable: null, contacto: { id: 'k1', nombre: 'Rosa' }, ...extra,
});

const tomada = (revision = 4, extra: Partial<EstadoAtencion> = {}): EstadoAtencion => ({
  conversation_id: ID, state: 'TOMADA', revision, operador_id: 'consola', window_until: ventana(),
  subject_ref: {
    account_id: 'cuenta', conversation_id: ID, interlocutor: '51999888777', message_id: 'm1',
    provider_message_id: 'wamid.1', occurred_at: new Date().toISOString(), evidence_hash: 'a'.repeat(64),
  },
  authorization_ref: { id: 'grant', revision: 1 },
  ...extra,
});

describe('Bot | Equipo · quién lleva el chat', () => {
  let f: ComponentFixture<AtencionConversacion>;
  let http: HttpTestingController;
  let abierta: ConversacionAbierta;
  const consultar = vi.fn();

  const el = () => f.nativeElement as HTMLElement;
  const boton = (texto: string) => [...el().querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.trim() === texto);
  const lleva = () => el().querySelector('[aria-pressed="true"]')?.textContent?.trim() ?? null;
  const botones = () => [...el().querySelectorAll('button')].map((b) => b.textContent?.trim());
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
  const atencion = (r: HttpRequest<unknown>) => r.url === URL_ATENCION;
  const hilo = (r: HttpRequest<unknown>) => r.url.endsWith('/mensajes');
  const buscar = (r: HttpRequest<unknown>) => r.url === '/api/bandeja/conversaciones';

  async function montar(c: ConversacionBandejaApi): Promise<void> {
    abierta.abrir(c);
    (await pedido(hilo)).flush({ items: [], next_cursor: null });
    f = TestBed.createComponent(AtencionConversacion);
    f.detectChanges();
    await paso();
  }

  beforeEach(() => {
    sessionStorage.clear();
    consultar.mockClear();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        ConversacionAbierta,
        { provide: AtencionPendiente, useValue: { total: signal(1), items: signal([]), sinConexion: signal(false), consultar } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    abierta = TestBed.inject(ConversacionAbierta);
  });

  afterEach(() => {
    f?.destroy();
    http.verify();
  });

  it('un toque en «Equipo» lo toma con la revisión que se veía y su clave; el interruptor responde al instante', async () => {
    await montar(conversacion({ state: 'AUTOMATICA', pending: false }));
    expect(botones()).toEqual(['Bot', 'Equipo']);
    expect(lleva()).toBe('Bot');

    boton('Equipo')!.click();
    f.detectChanges();
    expect(lleva()).toBe('Equipo');
    expect(boton('Equipo')!.disabled).toBe(true);

    const req = await pedido(atencion);
    expect(req.request.body).toEqual({ expected_revision: 3, action: 'TOMAR' });
    expect(req.request.headers.get('Idempotency-Key')).toMatch(PATRON_UUID_V7);
    req.flush(tomada(4));
    (await pedido(hilo)).flush({ items: [], next_cursor: null });
    await paso();

    expect(abierta.conversacion()).toMatchObject({ state: 'TOMADA', revision: 4, responsable: 'CONSOLA', pending: false });
    expect(abierta.atencion()?.revision).toBe(4);
    expect(consultar).toHaveBeenCalled();
    expect(lleva()).toBe('Equipo');
  });

  it('si se pierde la respuesta, «Verificar» manda la MISMA revisión y la MISMA clave', async () => {
    await montar(conversacion({ state: 'AUTOMATICA', pending: false }));
    boton('Equipo')!.click();
    const primera = await pedido(atencion);
    primera.flush(null, { status: 0, statusText: 'Unknown Error' });
    await paso();

    expect(botones()).toEqual([expect.stringContaining('Verificar')]);
    expect(abierta.error()).toContain('pulsa «Verificar»');
    expect(abierta.ocupada()).toBe(true);
    // Mientras tanto la conversación cambió de revisión: el intento no cambia.
    abierta.actualizar(conversacion({ revision: 5 }));

    el().querySelector('button')!.click();
    const segunda = await pedido(atencion);
    expect(segunda.request.body).toEqual(primera.request.body);
    expect(segunda.request.headers.get('Idempotency-Key')).toBe(primera.request.headers.get('Idempotency-Key'));
    segunda.flush(tomada(4));
    (await pedido(hilo)).flush({ items: [], next_cursor: null });
    await paso();
    expect(abierta.tomaIncierta()).toBeNull();
    expect(abierta.ocupada()).toBe(false);
  });

  it('un mensaje que llega justo antes no molesta: se actualiza y se repite una sola vez', async () => {
    await montar(conversacion({ state: 'TOMADA', responsable: 'CONSOLA', pending: false }));
    boton('Bot')!.click();
    (await pedido(atencion)).flush({ code: 'revision_obsoleta' }, { status: 409, statusText: 'Conflict' });
    (await pedido(buscar)).flush({ items: [conversacion({ state: 'TOMADA', responsable: 'CONSOLA', pending: false, revision: 6 })] });
    const otra = await pedido(atencion);
    expect(otra.request.body).toEqual({ expected_revision: 6, action: 'DEVOLVER' });
    otra.flush({ code: 'revision_obsoleta' }, { status: 409, statusText: 'Conflict' });
    (await pedido(buscar)).flush({ items: [conversacion({ state: 'TOMADA', responsable: 'CONSOLA', pending: false, revision: 7 })] });
    await paso();
    http.expectNone(atencion);
    expect(abierta.error()).toContain('cambió');
  });

  it('con un envío del bot en curso la toma queda pendiente y se dice', async () => {
    await montar(conversacion({ state: 'AUTOMATICA', pending: false }));
    boton('Equipo')!.click();
    (await pedido(atencion)).flush({ conversation_id: ID, state: 'PENDIENTE_HUMANO', revision: 4, operador_id: 'consola' }, { status: 202, statusText: 'Accepted' });
    (await pedido(hilo)).flush({ items: [], next_cursor: null });
    await paso();
    expect(abierta.atencion()).toBeNull();
    expect(abierta.aviso()).toContain('mensaje del bot saliendo');
    expect(lleva()).toBe('Equipo');
  });

  it('si otra persona la tomó, lo dice, recarga la conversación y NO toca el borrador', async () => {
    await montar(conversacion({ state: 'AUTOMATICA', pending: false }));
    abierta.escribir('Hola Rosa, te ayudo');
    boton('Equipo')!.click();
    (await pedido(atencion)).flush({ code: 'responsable_ajeno', message: 'Otro operador tiene esta conversación' }, { status: 409, statusText: 'Conflict' });
    const recarga = await pedido(buscar);
    expect(recarga.request.params.get('search')).toBe('51999888777');
    recarga.flush({ items: [conversacion({ state: 'TOMADA', revision: 6, responsable: 'OTRA_PERSONA', pending: false })] });
    await paso();

    expect(abierta.error()).toContain('La tiene otra persona');
    expect(abierta.conversacion()).toMatchObject({ responsable: 'OTRA_PERSONA', revision: 6 });
    expect(abierta.borrador()).toBe('Hola Rosa, te ayudo');
    expect(abierta.tomaIncierta()).toBeNull();
    for (const b of el().querySelectorAll('button')) expect(b.disabled).toBe(true);
  });

  it('devolver al bot un chat que espera a una persona lo toma antes, como pide el bot', async () => {
    await montar(conversacion());
    expect(lleva()).toBe('Equipo'); // el bot está en pausa
    boton('Bot')!.click();
    const toma = await pedido(atencion);
    expect(toma.request.body).toEqual({ expected_revision: 3, action: 'TOMAR' });
    toma.flush(tomada(4));
    const devolver = await pedido(atencion);
    expect(devolver.request.body).toEqual({ expected_revision: 4, action: 'DEVOLVER' });
    devolver.flush({ conversation_id: ID, state: 'AUTOMATICA', revision: 5, operador_id: null });
    http.match(hilo).filter((r) => !r.cancelled).forEach((r) => r.flush({ items: [], next_cursor: null }));
    await paso();
    http.match(hilo).filter((r) => !r.cancelled).forEach((r) => r.flush({ items: [], next_cursor: null }));
    expect(abierta.conversacion()).toMatchObject({ state: 'AUTOMATICA', responsable: null });
    expect(lleva()).toBe('Bot');
  });

  it('resolver cierra el chat y ninguno queda marcado', async () => {
    await montar(conversacion({ state: 'TOMADA', revision: 7, responsable: 'CONSOLA', pending: false }));
    const hecho = abierta.atender('CERRAR');
    const req = await pedido(atencion);
    expect(req.request.body).toEqual({ expected_revision: 7, action: 'CERRAR' });
    req.flush({ conversation_id: ID, state: 'CERRADA', revision: 8, operador_id: 'consola' });
    expect(await hecho).toBe(true);
    (await pedido(hilo)).flush({ items: [], next_cursor: null });
    await paso();
    expect(abierta.aviso()).toContain('Quedó resuelta');
    expect(lleva()).toBeNull();
  });

  it('con un envío incierto no deja cambiar nada', async () => {
    await montar(conversacion({ state: 'TOMADA', revision: 7, responsable: 'CONSOLA', pending: false }));
    abierta.envioIncierto.set({} as never);
    f.detectChanges();
    for (const b of el().querySelectorAll('button')) expect(b.disabled).toBe(true);
    expect(await abierta.atender('DEVOLVER')).toBe(false);
    http.expectNone(atencion);
  });

  it('atendida desde el celular no marca a nadie; «Bot» deja de esperar al celular (spec 025)', async () => {
    const celular = (h: number) => conversacion({ state: 'AUTOMATICA', pending: false, celular_hasta: new Date(Date.now() + h * 3_600_000).toISOString() });
    await montar(celular(10));
    expect(lleva()).toBeNull();
    boton('Bot')!.click();
    const req = await pedido(atencion);
    expect(req.request.body.action).toBe('DEVOLVER');
    req.flush({ conversation_id: ID, state: 'AUTOMATICA', revision: 4 });
    (await pedido(hilo)).flush({ items: [], next_cursor: null });
    await paso();
    expect(abierta.conversacion()?.celular_hasta).toBeNull();
    expect(lleva()).toBe('Bot');
  });

  it('con el plazo del celular vencido la lleva el bot', async () => {
    await montar(conversacion({ state: 'AUTOMATICA', pending: false, celular_hasta: new Date(Date.now() - 60_000).toISOString() }));
    expect(lleva()).toBe('Bot');
  });
});
