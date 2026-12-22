import { HttpRequest, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { AtencionPendiente } from '../../core/conversaciones/atencion-pendiente';
import type { ConversacionBandejaApi, EstadoAtencion, MensajeBandeja, SolicitudEnvio } from '../../core/conversaciones/bandeja-api';
import { PATRON_UUID_V7 } from '../../shared/id';
import { ConversacionAbierta } from './conversacion-abierta';
import { EnvioConversacion } from './envio';
import { Responder } from './responder';
import { CLAVE_RESPUESTAS_RAPIDAS } from './respuestas-rapidas';

const ID = '0192a000-0000-7000-8000-000000000001';
const OTRA = '0192a000-0000-7000-8000-000000000002';
const URL_MENSAJES = `/api/bandeja/conversaciones/${ID}/mensajes`;
const URL_ATENCION = `/api/bandeja/conversaciones/${ID}/atencion`;
const enHoras = (h: number) => new Date(Date.now() + h * 3_600_000).toISOString();

const conversacion = (extra: Partial<ConversacionBandejaApi> = {}): ConversacionBandejaApi => ({
  conversation_id: ID, interlocutor: '51999888777', state: 'TOMADA', revision: 4, pending: false,
  window_until: enHoras(20), operador_id: 'consola', responsable: 'CONSOLA', contacto: { id: 'k1', nombre: 'Rosa' }, ...extra,
});

const entrante = (sequence: number, id = `m${sequence}`): MensajeBandeja => ({
  message_id: id, sequence, direction: 'ENTRANTE', content: { type: 'text', text: { body: '¿a qué hora abren?' } },
  occurred_at: new Date().toISOString(), source: 'WHATSAPP', execution: null, delivery: null,
});

const toma = (revision: number, mensaje = 'm1', extra: Partial<EstadoAtencion> = {}): EstadoAtencion => ({
  conversation_id: ID, state: 'TOMADA', revision, operador_id: 'consola', window_until: enHoras(20),
  subject_ref: {
    account_id: 'cuenta', conversation_id: ID, interlocutor: '51999888777', message_id: mensaje,
    provider_message_id: 'wamid.1', occurred_at: new Date().toISOString(), evidence_hash: 'a'.repeat(64),
  },
  authorization_ref: { id: 'grant', revision: 1 },
  ...extra,
});

describe('Responder · escribir y mandar como en WhatsApp', () => {
  let f: ComponentFixture<Responder>;
  let http: HttpTestingController;
  let abierta: ConversacionAbierta;
  let envios: EnvioConversacion;

  const raiz = () => f.nativeElement as HTMLElement;
  const campo = () => raiz().querySelector<HTMLTextAreaElement>('textarea[aria-label="Mensaje"]')!;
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
  const envio = (r: HttpRequest<unknown>) => r.url === URL_MENSAJES && r.method === 'POST';
  const hilo = (r: HttpRequest<unknown>) => r.url === URL_MENSAJES && r.method === 'GET';
  const tomar = (r: HttpRequest<unknown>) => r.url === URL_ATENCION;
  const buscar = (r: HttpRequest<unknown>) => r.url === '/api/bandeja/conversaciones';
  const escribir = (texto: string) => {
    campo().value = texto;
    campo().dispatchEvent(new Event('input'));
    f.detectChanges();
  };
  const enter = (opciones: KeyboardEventInit = {}) => {
    const e = new KeyboardEvent('keydown', { key: 'Enter', cancelable: true, ...opciones });
    campo().dispatchEvent(e);
    return e;
  };
  /** Lo que pide el bot después de un envío: estado de la conversación y el hilo. */
  async function trasEnvio(revision = 5, mensajes: MensajeBandeja[] = [entrante(1)]): Promise<void> {
    (await pedido(buscar)).flush({ items: [conversacion({ revision })] });
    (await pedido(hilo)).flush({ items: mensajes, next_cursor: null });
    await paso();
  }

  async function montar(c: ConversacionBandejaApi = conversacion(), atencion: EstadoAtencion | null = toma(4), mensajes = [entrante(1)]): Promise<void> {
    abierta.abrir(c);
    (await pedido(hilo)).flush({ items: mensajes, next_cursor: null });
    abierta.atencion.set(atencion);
    f = TestBed.createComponent(Responder);
    f.detectChanges();
    await paso();
  }

  beforeEach(() => {
    localStorage.removeItem(CLAVE_RESPUESTAS_RAPIDAS);
    sessionStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        ConversacionAbierta,
        EnvioConversacion,
        { provide: AtencionPendiente, useValue: { total: signal(0), items: signal([]), sinConexion: signal(false), consultar: () => undefined } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    abierta = TestBed.inject(ConversacionAbierta);
    envios = TestBed.inject(EnvioConversacion);
    envios.pausaMs = 1;
  });

  afterEach(() => {
    f?.destroy();
    http.verify();
  });

  const alerta = () => raiz().querySelector('[role="alert"]')?.textContent ?? '';
  const propio = (sequence: number, body: string): MensajeBandeja => ({
    ...entrante(sequence), direction: 'SALIENTE', source: 'MANUAL', content: { type: 'text', body }, execution: 'ACEPTADO',
  });

  it('Enter manda el mensaje con la prueba de la toma; su request_id es la clave; se ve al instante', async () => {
    await montar();
    escribir('  Abrimos a las 9 😊  ');
    const e = enter();
    expect(e.defaultPrevented).toBe(true);
    f.detectChanges();
    expect(envios.cola()).toMatchObject([{ texto: 'Abrimos a las 9 😊', estado: 'enviando' }]);
    expect(campo().value).toBe('');

    const req = await pedido(envio);
    const cuerpo = req.request.body as SolicitudEnvio;
    expect(cuerpo).toMatchObject({
      origin: 'MANUAL', conversation_id: ID, expected_revision: 4,
      content: { type: 'text', body: 'Abrimos a las 9 😊' },
      subject_ref: { message_id: 'm1' }, authorization_ref: { id: 'grant', revision: 1 },
    });
    expect(cuerpo).not.toHaveProperty('account_id');
    expect(cuerpo.request_id).toMatch(PATRON_UUID_V7);
    expect(req.request.headers.get('Idempotency-Key')).toBe(cuerpo.request_id);
    req.flush({ envio_id: 'e1', execution: 'PENDIENTE', revision: 1 }, { status: 202, statusText: 'Accepted' });

    // El hilo recargado ya lo trae: la burbuja de espera se va.
    await trasEnvio(5, [entrante(1), propio(2, 'Abrimos a las 9 😊')]);
    expect(envios.cola()).toEqual([]);
    expect(abierta.atencion()).toBeNull();
    expect(abierta.conversacion()?.revision).toBe(5);
  });

  it('escribir basta: un chat que lleva el bot se toma solo y sale', async () => {
    await montar(conversacion({ state: 'AUTOMATICA', responsable: null, revision: 5 }), null);
    expect(campo().disabled).toBe(false);
    escribir('¿Te reservo un cupo?');
    enter();
    const tomarlo = await pedido(tomar);
    expect(tomarlo.request.body).toEqual({ expected_revision: 5, action: 'TOMAR' });
    tomarlo.flush(toma(6));
    const req = await pedido(envio);
    expect((req.request.body as SolicitudEnvio).expected_revision).toBe(6);
    req.flush({ envio_id: 'e2', execution: 'PENDIENTE', revision: 1 });
    await trasEnvio(7);
  });

  it('varios seguidos salen en orden, uno detrás de otro', async () => {
    await montar();
    escribir('Uno');
    enter();
    escribir('Dos');
    enter();
    expect(envios.cola().map((m) => m.texto)).toEqual(['Uno', 'Dos']);
    const uno = await pedido(envio);
    expect((uno.request.body as SolicitudEnvio).content).toMatchObject({ body: 'Uno' });
    uno.flush({ envio_id: 'e1', execution: 'ACEPTADO', revision: 1 });
    await trasEnvio(5, [entrante(1), propio(2, 'Uno')]);
    (await pedido(tomar)).flush(toma(5));
    const dos = await pedido(envio);
    expect((dos.request.body as SolicitudEnvio).content).toMatchObject({ body: 'Dos' });
    dos.flush({ envio_id: 'e2', execution: 'ACEPTADO', revision: 1 });
    await trasEnvio(6, [entrante(1), propio(2, 'Uno'), propio(3, 'Dos')]);
    expect(envios.cola()).toEqual([]);
  });

  it('con un mensaje del bot saliendo espera a que termine y luego manda', async () => {
    await montar(conversacion({ state: 'AUTOMATICA', responsable: null, revision: 5 }), null);
    escribir('Hola');
    enter();
    (await pedido(tomar)).flush({ conversation_id: ID, state: 'PENDIENTE_HUMANO', revision: 6, operador_id: 'consola' }, { status: 202, statusText: 'Accepted' });
    (await pedido(buscar)).flush({ items: [conversacion({ state: 'PENDIENTE_HUMANO', revision: 7 })] });
    (await pedido(tomar)).flush(toma(8));
    (await pedido(envio)).flush({ envio_id: 'e1', execution: 'ACEPTADO', revision: 1 });
    await trasEnvio(9);
    expect(alerta()).toBe('');
  });

  it('si se pierde la respuesta, «Verificar» manda la MISMA solicitud con la MISMA clave, y la cola espera', async () => {
    await montar();
    escribir('Hola, Rosa');
    enter();
    escribir('¿Cómo estás?');
    enter();
    const primera = await pedido(envio);
    primera.flush(null, { status: 0, statusText: 'Unknown Error' });
    await paso();

    expect(alerta()).toContain('no sabemos si salió');
    expect(envios.cola().map((m) => m.estado)).toEqual(['sin-confirmar', 'enviando']);
    expect(campo().disabled).toBe(true);
    http.expectNone(envio);
    // Mientras no se verifique, no se cambia de chat.
    expect(abierta.abrir(conversacion({ conversation_id: OTRA }))).toBe(false);
    expect(abierta.conversacion()?.conversation_id).toBe(ID);

    raiz().querySelector<HTMLButtonElement>('button.verificar')!.click();
    const segunda = await pedido(envio);
    expect(segunda.request.body).toEqual(primera.request.body);
    expect(segunda.request.headers.get('Idempotency-Key')).toBe(primera.request.headers.get('Idempotency-Key'));
    segunda.flush({ envio_id: 'e1', execution: 'ACEPTADO', revision: 2 });
    await trasEnvio(5, [entrante(1), propio(2, 'Hola, Rosa')]);
    expect(abierta.envioIncierto()).toBeNull();
    // Confirmado el primero, sigue el segundo.
    (await pedido(tomar)).flush(toma(5));
    (await pedido(envio)).flush({ envio_id: 'e2', execution: 'ACEPTADO', revision: 1 });
    await trasEnvio(6, [entrante(1), propio(2, 'Hola, Rosa'), propio(3, '¿Cómo estás?')]);
    expect(raiz().querySelector('button.verificar')).toBeNull();
  });

  it('si la persona escribió justo antes, el bot lo rechaza y se manda de nuevo con la prueba nueva', async () => {
    await montar();
    escribir('Hola, Rosa');
    enter();
    const primera = await pedido(envio);
    primera.flush({ code: 'revision_obsoleta' }, { status: 409, statusText: 'Conflict' });
    (await pedido(hilo)).flush({ items: [entrante(1), entrante(2)], next_cursor: null });
    (await pedido(buscar)).flush({ items: [conversacion({ revision: 6 })] });
    (await pedido(tomar)).flush(toma(6, 'm2'));
    const segunda = await pedido(envio);
    expect(segunda.request.body).toMatchObject({ expected_revision: 6, subject_ref: { message_id: 'm2' }, content: { body: 'Hola, Rosa' } });
    // Lo anterior fue un rechazo: esta es otra solicitud, con su propia clave.
    expect((segunda.request.body as SolicitudEnvio).request_id).not.toBe((primera.request.body as SolicitudEnvio).request_id);
    segunda.flush({ envio_id: 'e1', execution: 'ACEPTADO', revision: 1 });
    await trasEnvio(7, [entrante(1), entrante(2), propio(3, 'Hola, Rosa')]);
  });

  it('si mientras tanto lo tomó otra persona, no insiste y devuelve el texto al cuadro', async () => {
    await montar();
    escribir('Hola, Rosa. Te ayudamos con tu registro.');
    enter();
    (await pedido(envio)).flush({ code: 'revision_obsoleta', message: 'cambió' }, { status: 409, statusText: 'Conflict' });
    (await pedido(hilo)).flush({ items: [entrante(1)], next_cursor: null });
    (await pedido(buscar)).flush({ items: [conversacion({ revision: 6, responsable: 'OTRA_PERSONA' })] });
    await paso();

    http.expectNone(envio);
    expect(abierta.envioIncierto()).toBeNull();
    expect(abierta.conversacion()?.responsable).toBe('OTRA_PERSONA');
    expect(abierta.borrador()).toBe('Hola, Rosa. Te ayudamos con tu registro.');
    expect(alerta()).toContain('cambió mientras tanto');
    expect(raiz().querySelector('.cerrada')?.textContent).toContain('Lo tiene otra persona');
  });

  it('si el bot lo rechaza por la política, lo dice en llano y lo escrito vuelve al cuadro, con lo que iba detrás', async () => {
    await montar();
    escribir('¿Sigues ahí?');
    enter();
    escribir('Te espero');
    enter();
    (await pedido(envio)).flush({ code: 'baja', message: 'Envío rechazado por la política: baja' }, { status: 422, statusText: 'Unprocessable' });
    await paso();
    expect(alerta()).toContain('pidió no recibir más mensajes');
    expect(alerta()).not.toContain('política');
    expect(campo().value).toBe('¿Sigues ahí?\nTe espero');
    http.expectNone(envio);
  });

  it('Shift+Enter hace una nueva línea y un cuadro vacío no envía', async () => {
    await montar();
    escribir('Hola');
    const e = enter({ shiftKey: true });
    expect(e.defaultPrevented).toBe(false);
    escribir('   ');
    enter();
    await paso();
    http.expectNone(envio);
    expect(raiz().querySelector<HTMLButtonElement>('button.enviar')!.disabled).toBe(true);
  });

  it('«/» sin ninguna respuesta que coincida no se manda a la persona', async () => {
    await montar(conversacion(), null);
    escribir('/zzz');
    expect(raiz().querySelector('.ninguna')?.textContent).toContain('Ninguna dice eso');
    expect(raiz().querySelector<HTMLButtonElement>('button.enviar')!.disabled).toBe(true);
    enter();
    await paso();
    http.expectNone(tomar);
    http.expectNone(envio);
    expect(abierta.borrador()).toBe('/zzz');
  });

  it('por debajo solo se escribe: cuánto queda y quién responde lo dice la franja de encima (turno-chat.ts)', async () => {
    const pronto = new Date(Date.now() + 52.5 * 60_000).toISOString();
    await montar(conversacion({ window_until: pronto, state: 'AUTOMATICA', responsable: null, celular_hasta: enHoras(2) }), null);
    expect(raiz().textContent).not.toContain('52 min');
    expect(raiz().textContent).not.toContain('celular');
    expect(campo().disabled).toBe(false);
  });

  it('el botón de agregar lleva a las plantillas del número también con las 24 horas abiertas', async () => {
    await montar(conversacion({ cuentaId: 'n1' }));
    raiz().querySelector<HTMLButtonElement>('button.mas')!.click();
    f.detectChanges();
    [...document.querySelectorAll<HTMLElement>('[role="menuitem"]')].find((b) => b.textContent?.includes('Plantilla'))!.click();
    f.detectChanges();
    const plantillas = await pedido((r) => r.url === '/api/bandeja/plantillas');
    expect(plantillas.request.params.get('cuenta')).toBe('n1');
    plantillas.flush({ items: [] });
  });

  it('con la ventana cerrada bloquea el cuadro, guarda lo escrito y ofrece las plantillas del número', async () => {
    const cerrada = new Date(Date.now() - 3_600_000).toISOString();
    await montar(conversacion({ window_until: cerrada, cuentaId: 'n1', state: 'AUTOMATICA', responsable: null }), null);
    f.componentRef.setInput('persona', 'Rosa Quispe');
    abierta.escribir('Hola, sobre tu pago');
    f.detectChanges();
    expect(campo()).toBeNull();
    expect(raiz().querySelector('.bloqueo')?.textContent).toContain('Pasaron 24 horas desde su último mensaje');
    expect(raiz().querySelector('.bloqueo')?.textContent).toContain('Lo que escribiste queda guardado');

    raiz().querySelector<HTMLButtonElement>('.bloqueo button')!.click();
    f.detectChanges();
    const plantillas = await pedido((r) => r.url === '/api/bandeja/plantillas');
    expect(plantillas.request.params.get('cuenta')).toBe('n1');
    plantillas.flush({ items: [{ name: 'seguimiento_atencion', language: 'es', variables: ['nombre'], texto: 'Hola {{nombre}}, ¿seguimos?' }] });
    await paso();
    raiz().querySelector<HTMLButtonElement>('app-plantilla-aprobada button.enviar')!.click();
    f.detectChanges();
    expect(raiz().querySelector('app-plantilla-aprobada')).toBeNull();

    (await pedido(tomar)).flush(toma(5, 'm1', { window_until: cerrada }));
    const req = await pedido(envio);
    expect((req.request.body as SolicitudEnvio).content).toEqual({
      type: 'template', name: 'seguimiento_atencion', language: 'es', variables: { nombre: 'Rosa' },
    });
    req.flush({ envio_id: 'e3', execution: 'PENDIENTE', revision: 1 });
    await trasEnvio();
    expect(abierta.borrador()).toBe('Hola, sobre tu pago');
  });

  it('si lo último del chat ya es una plantilla, dice que toca esperar y deja enviar otra', async () => {
    const cerrada = new Date(Date.now() - 3_600_000).toISOString();
    await montar(conversacion({ window_until: cerrada }), null);
    f.componentRef.setInput('persona', 'Rosa Quispe');
    abierta.mensajes.set([{
      message_id: 'p1', sequence: 9, direction: 'SALIENTE', content: { type: 'template', name: 'seguimiento', language: 'es' },
      occurred_at: new Date().toISOString(), source: 'MANUAL', execution: 'ACEPTADO', delivery: 'sent',
    }]);
    f.detectChanges();
    expect(raiz().querySelector('.bloqueo')).toBeNull();
    expect(raiz().querySelector('.enviada')?.textContent).toContain('Cuando Rosa Quispe responda, se abrirá el chat por 24 horas.');
    raiz().querySelector<HTMLButtonElement>('.enviada button')!.click();
    f.detectChanges();
    (await pedido((r) => r.url === '/api/bandeja/plantillas')).flush({ items: [] });
  });

  it('en una red con la ventana cerrada dice por qué y no ofrece plantillas', async () => {
    await montar(conversacion({ window_until: new Date(Date.now() - 3_600_000).toISOString() }), null);
    f.componentRef.setInput('motivo', 'Instagram no permite escribirle.');
    f.detectChanges();
    expect(raiz().querySelector('.cerrada')?.textContent).toContain('Instagram no permite escribirle');
    expect(raiz().querySelector('button')).toBeNull();
  });

  it('las respuestas rápidas salen con el rayo o con «/», y Enter pone la primera sin mandarla', async () => {
    await montar();
    raiz().querySelector<HTMLButtonElement>('button.rapido')!.click();
    f.detectChanges();
    const todas = raiz().querySelectorAll<HTMLButtonElement>('button.rapida');
    expect(todas.length).toBeGreaterThan(1);
    const llamada = [...todas].find((b) => b.textContent?.includes('Te llamo en 5 minutos'))!;
    llamada.click();
    f.detectChanges();
    expect(abierta.borrador()).toContain('Te llamo en 5 minutos 📞');
    expect(raiz().querySelector('.rapidas')).toBeNull();

    escribir('/llamo en');
    expect(raiz().querySelectorAll('button.rapida')).toHaveLength(1);
    enter();
    f.detectChanges();
    expect(abierta.borrador()).toContain('Te llamo en 5 minutos');
    await paso();
    http.expectNone(envio);
  });

  it('cuenta los caracteres solo cerca del máximo y no deja pasarse', async () => {
    await montar();
    escribir('Hola');
    expect(raiz().querySelector('.contador')).toBeNull();
    escribir('😀'.repeat(4096)); // un emoji cuenta uno
    expect(raiz().querySelector('.contador')!.textContent).toContain('4096/4096');
    expect(raiz().querySelector<HTMLButtonElement>('button.enviar')!.disabled).toBe(false);
    escribir('a'.repeat(4097));
    expect(raiz().querySelector<HTMLButtonElement>('button.enviar')!.disabled).toBe(true);
  });

  it('cada chat guarda su borrador', async () => {
    await montar();
    escribir('a medias');
    expect(abierta.abrir(conversacion({ conversation_id: OTRA }))).toBe(true);
    http.match((r) => r.url.includes(OTRA)).forEach((r) => r.flush({ items: [], next_cursor: null }));
    await paso();
    expect(campo().value).toBe('');
    expect(abierta.borradores()[ID]).toBe('a medias');
    abierta.abrir(conversacion());
    (await pedido(hilo)).flush({ items: [], next_cursor: null });
    await paso();
    expect(campo().value).toBe('a medias');
  });
});
