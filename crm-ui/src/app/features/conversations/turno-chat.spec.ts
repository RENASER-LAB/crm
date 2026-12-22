import { HttpRequest, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { AtencionPendiente } from '../../core/conversaciones/atencion-pendiente';
import type { ConversacionBandejaApi, EstadoAtencion } from '../../core/conversaciones/bandeja-api';
import { PaseApi, PaseHumano } from '../../core/conversaciones/pase-api';
import { PATRON_UUID_V7 } from '../../shared/id';
import { ConversacionAbierta } from './conversacion-abierta';
import { turnoDe } from './turno';
import { TurnoChat } from './turno-chat';

const ID = '0192a000-0000-7000-8000-000000000001';
const URL_ATENCION = `/api/bandeja/conversaciones/${ID}/atencion`;
const enHoras = (h: number) => new Date(Date.now() + h * 3_600_000).toISOString();

const conversacion = (extra: Partial<ConversacionBandejaApi> = {}): ConversacionBandejaApi => ({
  conversation_id: ID, interlocutor: '51999888777', state: 'PENDIENTE_HUMANO', revision: 3, pending: true,
  window_until: enHoras(20), operador_id: null, responsable: null, contacto: { id: 'k1', nombre: 'Rosa' }, ...extra,
});
const delBot = (extra: Partial<ConversacionBandejaApi> = {}) => conversacion({ state: 'AUTOMATICA', pending: false, ...extra });
const delEquipo = (extra: Partial<ConversacionBandejaApi> = {}) => conversacion({ state: 'TOMADA', responsable: 'CONSOLA', pending: false, ...extra });

const tomada = (revision = 4, extra: Partial<EstadoAtencion> = {}): EstadoAtencion => ({
  conversation_id: ID, state: 'TOMADA', revision, operador_id: 'consola', window_until: enHoras(20),
  subject_ref: {
    account_id: 'cuenta', conversation_id: ID, interlocutor: '51999888777', message_id: 'm1',
    provider_message_id: 'wamid.1', occurred_at: new Date().toISOString(), evidence_hash: 'a'.repeat(64),
  },
  authorization_ref: { id: 'grant', revision: 1 },
  ...extra,
});

describe('a quién le toca responder, en palabras', () => {
  const ahora = Date.now();
  const dice = (c: ConversacionBandejaApi) => turnoDe(c, ahora);

  it('cada estado del bot se dice sin palabras del sistema', () => {
    expect(dice(conversacion())).toMatchObject({ clave: 'te-toca', titulo: 'Te toca responder', detalle: 'El bot dejó este chat en tus manos.' });
    expect(dice(delBot())).toMatchObject({ clave: 'bot', titulo: 'Responde el bot', detalle: 'Si escribes, el bot se calla y sigues tú.' });
    expect(dice(delEquipo())).toMatchObject({ clave: 'tu', titulo: 'Respondes tú', detalle: 'El bot está en pausa.' });
    expect(dice(conversacion({ state: 'CERRADA', pending: false }))).toMatchObject({ clave: 'resuelto', titulo: 'Chat resuelto' });
    expect(dice(delEquipo({ responsable: 'OTRA_PERSONA' }))).toMatchObject({ clave: 'otra-persona', titulo: 'Responde otra persona' });
  });

  it('si el bot pidió ayuda dice por qué, con el punto final una sola vez', () => {
    expect(dice(conversacion({ pase: { motivo: 'captura_pago' } })).detalle).toBe('Mandó una captura de pago.');
    expect(dice(conversacion({ pase: { motivo: 'x', motivo_texto: 'Quiere cambiar su fecha.' } })).detalle).toBe('Quiere cambiar su fecha.');
  });

  it('con las 24 horas cerradas no promete que se pueda escribir', () => {
    expect(dice(delBot({ window_until: enHoras(-1) })).detalle).toBe('Cuando te vuelva a escribir, el bot le contesta.');
  });

  it('atendida desde el celular del dueño, el bot espera; con el plazo vencido responde el bot (spec 025)', () => {
    expect(dice(delBot({ celular_hasta: enHoras(3) }))).toMatchObject({ clave: 'celular', titulo: 'Responden desde el celular' });
    expect(dice(delBot({ celular_hasta: enHoras(3) })).detalle).toMatch(/^El bot espera hasta las \d\d:\d\d\.$/);
    expect(dice(delBot({ celular_hasta: enHoras(-0.1) })).clave).toBe('bot');
  });

  it('en lo traído de Meta sin mensajes en vivo no dice que responda el bot', () => {
    expect(dice(delBot({ importada: true })).titulo).toBe('Aquí no responde el bot');
    // Si una persona la tomó, manda su estado real.
    expect(dice(delEquipo({ importada: true })).clave).toBe('tu');
  });

  it('mientras un cambio va en camino ya dice cómo queda', () => {
    expect(turnoDe(delBot(), ahora, 'TOMAR').clave).toBe('tu');
    expect(turnoDe(conversacion(), ahora, 'DEVOLVER').clave).toBe('bot');
    expect(turnoDe(delBot({ celular_hasta: enHoras(3) }), ahora, 'DEVOLVER').clave).toBe('bot');
  });
});

describe('la franja que dice quién responde', () => {
  let f: ComponentFixture<TurnoChat>;
  let http: HttpTestingController;
  let abierta: ConversacionAbierta;
  let pase: PaseHumano | null;
  const consultar = vi.fn();

  const el = () => f.nativeElement as HTMLElement;
  const boton = (texto: string) => [...el().querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.trim() === texto);
  const botones = () => [...el().querySelectorAll('button')].map((b) => b.textContent?.trim());
  const dice = () => el().querySelector('b')?.textContent ?? null;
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
    f = TestBed.createComponent(TurnoChat);
    f.detectChanges();
    await paso();
  }

  beforeEach(() => {
    sessionStorage.clear();
    consultar.mockClear();
    pase = null;
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        ConversacionAbierta,
        { provide: PaseApi, useValue: { leer: vi.fn(async () => pase) } },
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

  it('en un chat del bot no hay nada que pulsar antes de escribir', async () => {
    await montar(delBot());
    expect(dice()).toBe('Responde el bot');
    expect(botones()).toEqual([]);
  });

  it('tomarlo manda la revisión que se veía y su clave, y la franja responde al instante', async () => {
    await montar(delBot());
    void abierta.atender('TOMAR');
    f.detectChanges();
    expect(dice()).toBe('Respondes tú');
    expect(boton('Que siga el bot')!.disabled).toBe(true);

    const req = await pedido(atencion);
    expect(req.request.body).toEqual({ expected_revision: 3, action: 'TOMAR' });
    expect(req.request.headers.get('Idempotency-Key')).toMatch(PATRON_UUID_V7);
    req.flush(tomada(4));
    (await pedido(hilo)).flush({ items: [], next_cursor: null });
    await paso();

    expect(abierta.conversacion()).toMatchObject({ state: 'TOMADA', revision: 4, responsable: 'CONSOLA', pending: false });
    expect(abierta.atencion()?.revision).toBe(4);
    expect(consultar).toHaveBeenCalled();
    expect(botones()).toEqual(['Que siga el bot', 'Marcar resuelto']);
    expect(boton('Que siga el bot')!.disabled).toBe(false);
  });

  it('si se pierde la respuesta, «Verificar» manda la MISMA revisión y la MISMA clave', async () => {
    await montar(delBot());
    void abierta.atender('TOMAR');
    const primera = await pedido(atencion);
    primera.flush(null, { status: 0, statusText: 'Unknown Error' });
    await paso();

    expect(dice()).toBe('No sabemos si se hizo');
    expect(el().textContent).toContain('Se cortó la conexión al pausar el bot.');
    expect(botones()).toEqual(['Verificar']);
    expect(abierta.ocupada()).toBe(true);
    // Mientras tanto la conversación cambió de revisión: el intento no cambia.
    abierta.actualizar(conversacion({ revision: 5 }));

    boton('Verificar')!.click();
    const segunda = await pedido(atencion);
    expect(segunda.request.body).toEqual(primera.request.body);
    expect(segunda.request.headers.get('Idempotency-Key')).toBe(primera.request.headers.get('Idempotency-Key'));
    segunda.flush(tomada(4));
    (await pedido(hilo)).flush({ items: [], next_cursor: null });
    await paso();
    expect(abierta.tomaIncierta()).toBeNull();
    expect(abierta.ocupada()).toBe(false);
    expect(dice()).toBe('Respondes tú');
  });

  it('un mensaje que llega justo antes no molesta: se actualiza y se repite una sola vez', async () => {
    await montar(delEquipo());
    boton('Que siga el bot')!.click();
    (await pedido(atencion)).flush({ code: 'revision_obsoleta' }, { status: 409, statusText: 'Conflict' });
    (await pedido(buscar)).flush({ items: [delEquipo({ revision: 6 })] });
    const otra = await pedido(atencion);
    expect(otra.request.body).toEqual({ expected_revision: 6, action: 'DEVOLVER' });
    otra.flush({ code: 'revision_obsoleta' }, { status: 409, statusText: 'Conflict' });
    (await pedido(buscar)).flush({ items: [delEquipo({ revision: 7 })] });
    await paso();
    http.expectNone(atencion);
    expect(abierta.error()).toContain('cambió');
  });

  it('con un envío del bot en curso la toma queda pendiente y se dice', async () => {
    await montar(delBot());
    void abierta.atender('TOMAR');
    (await pedido(atencion)).flush({ conversation_id: ID, state: 'PENDIENTE_HUMANO', revision: 4, operador_id: 'consola' }, { status: 202, statusText: 'Accepted' });
    (await pedido(hilo)).flush({ items: [], next_cursor: null });
    await paso();
    expect(abierta.atencion()).toBeNull();
    expect(abierta.aviso()).toContain('mensaje del bot saliendo');
    expect(dice()).toBe('Te toca responder');
  });

  it('si otra persona la tomó, lo dice, recarga la conversación y NO toca el borrador', async () => {
    await montar(delBot());
    abierta.escribir('Hola Rosa, te ayudo');
    void abierta.atender('TOMAR');
    (await pedido(atencion)).flush({ code: 'responsable_ajeno', message: 'Otro operador tiene esta conversación' }, { status: 409, statusText: 'Conflict' });
    const recarga = await pedido(buscar);
    expect(recarga.request.params.get('search')).toBe('51999888777');
    recarga.flush({ items: [conversacion({ state: 'TOMADA', revision: 6, responsable: 'OTRA_PERSONA', pending: false })] });
    await paso();

    expect(abierta.error()).toContain('La tiene otra persona');
    expect(abierta.conversacion()).toMatchObject({ responsable: 'OTRA_PERSONA', revision: 6 });
    expect(abierta.borrador()).toBe('Hola Rosa, te ayudo');
    expect(abierta.tomaIncierta()).toBeNull();
    // Lo dice el cuadro para escribir, que queda cerrado: aquí no hay nada que tocar.
    expect(el().querySelector('.turno')).toBeNull();
    expect(botones()).toEqual([]);
  });

  it('devolver al bot un chat que espera a una persona lo toma antes, como pide el bot', async () => {
    await montar(conversacion());
    expect(dice()).toBe('Te toca responder'); // el bot está en pausa
    void abierta.atender('DEVOLVER');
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
    expect(dice()).toBe('Responde el bot');
  });

  it('«Marcar resuelto» lo pide a quien lo usa, que confirma; resuelto, la franja lo dice', async () => {
    await montar(delEquipo({ revision: 7 }));
    const pedir = vi.fn();
    f.componentInstance.resolver.subscribe(pedir);
    boton('Marcar resuelto')!.click();
    expect(pedir).toHaveBeenCalledOnce();
    http.expectNone(atencion);

    const hecho = abierta.atender('CERRAR');
    const req = await pedido(atencion);
    expect(req.request.body).toEqual({ expected_revision: 7, action: 'CERRAR' });
    req.flush({ conversation_id: ID, state: 'CERRADA', revision: 8, operador_id: 'consola' });
    expect(await hecho).toBe(true);
    (await pedido(hilo)).flush({ items: [], next_cursor: null });
    await paso();
    expect(dice()).toBe('Chat resuelto');
    expect(botones()).toEqual([]);
  });

  it('con un envío incierto no deja cambiar nada', async () => {
    await montar(delEquipo({ revision: 7 }));
    abierta.envioIncierto.set({} as never);
    f.detectChanges();
    expect(botones().length).toBeGreaterThan(0);
    for (const b of el().querySelectorAll('button')) expect(b.disabled).toBe(true);
    expect(await abierta.atender('DEVOLVER')).toBe(false);
    http.expectNone(atencion);
  });

  it('atendida desde el celular, «Que siga el bot» deja de esperar al celular (spec 025)', async () => {
    await montar(delBot({ celular_hasta: enHoras(10) }));
    expect(dice()).toBe('Responden desde el celular');
    expect(botones()).toEqual(['Que siga el bot']);
    boton('Que siga el bot')!.click();
    const req = await pedido(atencion);
    expect(req.request.body.action).toBe('DEVOLVER');
    req.flush({ conversation_id: ID, state: 'AUTOMATICA', revision: 4 });
    (await pedido(hilo)).flush({ items: [], next_cursor: null });
    await paso();
    expect(abierta.conversacion()?.celular_hasta).toBeNull();
    expect(dice()).toBe('Responde el bot');
  });

  it('avisa 2 horas antes de que se acaben las 24 h; antes de eso, no', async () => {
    await montar(delEquipo({ window_until: new Date(Date.now() + 52.5 * 60_000).toISOString() }));
    expect(el().querySelector('.ventana')?.textContent).toBe('Te quedan 52 min para escribirle. Después solo podrás mandarle una plantilla.');
    abierta.actualizar(delEquipo({ window_until: enHoras(2.5) }));
    f.detectChanges();
    expect(el().querySelector('.ventana')).toBeNull();
    // En una red no hay plantillas que mandar después.
    abierta.actualizar({ ...delEquipo({ window_until: enHoras(1.02) }), canal: 'instagram' });
    f.detectChanges();
    expect(el().querySelector('.ventana')?.textContent).toBe('Te quedan 1 h para escribirle. Después tendrás que esperar a que te escriba.');
  });

  it('el resumen de lo que ya habló con el bot se abre y se cierra; al pasar a otro chat, empieza cerrado', async () => {
    pase = { motivo: 'captura_pago', motivo_texto: null, resumen: ['Quiere pagar', 'Mandó la captura'], abierto_en: enHoras(-0.1), estado: 'ABIERTO', alertas: [] };
    await montar(conversacion({ pase: { motivo: 'captura_pago' } }));
    await paso();
    boton('Ver resumen')!.click();
    f.detectChanges();
    expect([...el().querySelectorAll('.resumen li')].map((x) => x.textContent)).toEqual(['Quiere pagar', 'Mandó la captura']);
    expect(boton('Ocultar')!.getAttribute('aria-expanded')).toBe('true');
    abierta.abrir(conversacion({ conversation_id: ID.replace(/1$/, '2'), pase: { motivo: 'captura_pago' } }));
    (await pedido(hilo)).flush({ items: [], next_cursor: null });
    await paso();
    f.detectChanges();
    expect(el().querySelector('.resumen')).toBeNull();
    expect(boton('Ver resumen')).toBeTruthy();
  });
});
