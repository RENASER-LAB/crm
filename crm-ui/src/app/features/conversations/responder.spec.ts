import { HttpRequest, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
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

  it('si se pierde la respuesta, «Comprobar» manda la MISMA solicitud con la MISMA clave, y la cola espera', async () => {
    await montar();
    escribir('Hola, Rosa');
    enter();
    escribir('¿Cómo estás?');
    enter();
    const primera = await pedido(envio);
    primera.flush(null, { status: 0, statusText: 'Unknown Error' });
    await paso();

    expect(alerta()).toContain('no sabemos si llegó');
    expect(envios.cola().map((m) => m.estado)).toEqual(['sin-confirmar', 'enviando']);
    expect(campo().disabled).toBe(true);
    http.expectNone(envio);
    // Y se dice qué hay que hacer para seguir escribiendo.
    expect(campo().placeholder).toBe('Primero pulsa «Comprobar»');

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
    abierta.abrir(conversacion({ conversation_id: OTRA }));
    http.match((r) => r.url.includes(OTRA)).forEach((r) => r.flush({ items: [], next_cursor: null }));
    await paso();
    expect(campo().value).toBe('');
    expect(abierta.borradores()[ID]).toBe('a medias');
    abierta.abrir(conversacion());
    (await pedido(hilo)).flush({ items: [], next_cursor: null });
    await paso();
    expect(campo().value).toBe('a medias');
  });

  describe('pasar a otro chat con algo saliendo (ronda 1 de QA)', () => {
    const hiloDe = (id: string) => (r: HttpRequest<unknown>) => r.url === `/api/bandeja/conversaciones/${id}/mensajes` && r.method === 'GET';
    const envioA = (id: string) => (r: HttpRequest<unknown>) => r.url === `/api/bandeja/conversaciones/${id}/mensajes` && r.method === 'POST';
    const otra = () => conversacion({ conversation_id: OTRA, interlocutor: '51911222333', contacto: { id: 'k2', nombre: 'Luis' } });

    async function pasarALaOtra(): Promise<void> {
      abierta.abrir(otra());
      TestBed.tick();
      f.detectChanges();
      (await pedido(hiloDe(OTRA))).flush({ items: [], next_cursor: null });
      await paso();
    }

    it('se abre al instante; el envío termina en su chat y lo que se escribe va al que se ve', async () => {
      await montar();
      escribir('Para Rosa');
      enter();
      const deRosa = await pedido(envio);
      await pasarALaOtra();
      expect(abierta.conversacion()?.conversation_id).toBe(OTRA);
      expect(envios.cola()).toEqual([]);
      escribir('Para Luis');
      deRosa.flush({ envio_id: 'e1', execution: 'ACEPTADO', revision: 1 });
      (await pedido(buscar)).flush({ items: [conversacion({ revision: 5 })] });
      await paso();
      // Lo de Rosa no recarga, no borra ni cambia nada de lo que se ve.
      http.expectNone(hilo);
      expect(abierta.conversacion()?.revision).toBe(4);
      expect(campo().value).toBe('Para Luis');
      enter();
      (await pedido((r) => r.url === `/api/bandeja/conversaciones/${OTRA}/atencion`)).flush(toma(5, 'm9', { conversation_id: OTRA }));
      const deLuis = await pedido(envioA(OTRA));
      expect(deLuis.request.body).toMatchObject({ conversation_id: OTRA, content: { body: 'Para Luis' } });
      deLuis.flush({ envio_id: 'e2', execution: 'ACEPTADO', revision: 1 });
      (await pedido(buscar)).flush({ items: [otra()] });
      (await pedido(hiloDe(OTRA))).flush({ items: [], next_cursor: null });
      await paso();
    });

    it('lo que no salió vuelve al borrador de SU chat, no al que se está viendo', async () => {
      await montar();
      escribir('Para Rosa');
      enter();
      const deRosa = await pedido(envio);
      await pasarALaOtra();
      deRosa.flush({ code: 'bandeja_credencial' }, { status: 403, statusText: 'x' });
      await paso();
      expect(campo().value).toBe('');
      expect(alerta()).toBe('');
      expect(abierta.borradores()[ID]).toBe('Para Rosa');
      abierta.abrir(conversacion());
      (await pedido(hilo)).flush({ items: [], next_cursor: null });
      await paso();
      expect(campo().value).toBe('Para Rosa');
      expect(alerta()).toContain('permiso');
    });

    it('con uno sin confirmar se puede salir; al volver sigue ahí y se comprueba la MISMA solicitud', async () => {
      await montar();
      escribir('Para Rosa');
      enter();
      const primera = await pedido(envio);
      primera.flush(null, { status: 0, statusText: 'x' });
      await paso();
      await pasarALaOtra();
      expect(abierta.conversacion()?.conversation_id).toBe(OTRA);
      expect(campo().disabled).toBe(false);
      abierta.abrir(conversacion());
      (await pedido(hilo)).flush({ items: [entrante(1)], next_cursor: null });
      await paso();
      expect(envios.cola()).toMatchObject([{ texto: 'Para Rosa', estado: 'sin-confirmar' }]);
      raiz().querySelector<HTMLButtonElement>('button.verificar')!.click();
      const segunda = await pedido(envio);
      expect(segunda.request.body).toEqual(primera.request.body);
      segunda.flush({ envio_id: 'e1', execution: 'ACEPTADO', revision: 2 });
      await trasEnvio(5, [entrante(1), propio(2, 'Para Rosa')]);
      expect(envios.cola()).toEqual([]);
    });
  });

  describe('las respuestas rápidas (ronda 1 de QA)', () => {
    const panel = () => raiz().querySelector('.rapidas');
    const rayo = () => raiz().querySelector<HTMLButtonElement>('button.rapido')!;
    const conTexto = (texto: string) => [...raiz().querySelectorAll<HTMLButtonElement>('button')].find((x) => x.textContent!.trim() === texto)!;
    const escape = (donde: HTMLElement) => donde.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true }));
    const abrir = () => {
      rayo().focus();
      rayo().click();
      f.detectChanges();
    };

    beforeEach(async () => {
      await montar();
      document.body.append(raiz());
    });
    afterEach(() => raiz().remove());

    it('Escape las cierra desde cualquier parte, también al editarlas, y el foco vuelve al rayo', async () => {
      abrir();
      escape(panel()!.querySelector<HTMLElement>('.rapida')!);
      await paso();
      expect(panel()).toBeNull();
      expect(document.activeElement).toBe(rayo());
      abrir();
      conTexto('Editar respuestas rápidas').click();
      f.detectChanges();
      escape(raiz().querySelector<HTMLElement>('.editor textarea')!);
      await paso();
      expect(panel()).toBeNull();
    });

    it('un clic fuera las cierra; mientras se editan no, para no perder lo escrito', async () => {
      abrir();
      document.body.dispatchEvent(new Event('pointerdown', { bubbles: true }));
      await paso();
      expect(panel()).toBeNull();
      abrir();
      conTexto('Editar respuestas rápidas').click();
      f.detectChanges();
      document.body.dispatchEvent(new Event('pointerdown', { bubbles: true }));
      await paso();
      expect(panel()).not.toBeNull();
    });

    it('«Listo» guarda la que se estaba escribiendo', async () => {
      abrir();
      conTexto('Editar respuestas rápidas').click();
      f.detectChanges();
      const nueva = [...raiz().querySelectorAll<HTMLTextAreaElement>('.editor textarea')].at(-1)!;
      nueva.value = 'Nos vemos el sábado';
      conTexto('Listo').click();
      await paso();
      expect(JSON.parse(localStorage.getItem(CLAVE_RESPUESTAS_RAPIDAS)!)).toContain('Nos vemos el sábado');
    });

    it('«Quitar» se puede deshacer', async () => {
      abrir();
      const antes = [...raiz().querySelectorAll('.rapida')].map((x) => x.textContent!.trim());
      conTexto('Editar respuestas rápidas').click();
      f.detectChanges();
      conTexto('Quitar').click();
      f.detectChanges();
      conTexto('Deshacer').click();
      f.detectChanges();
      conTexto('Listo').click();
      f.detectChanges();
      expect([...raiz().querySelectorAll('.rapida')].map((x) => x.textContent!.trim())).toEqual(antes);
    });

    it('tiene una ✕ para cerrarlas', async () => {
      abrir();
      raiz().querySelector<HTMLButtonElement>('[aria-label="Cerrar las respuestas rápidas"]')!.click();
      await paso();
      expect(panel()).toBeNull();
    });

    it('con «/», las flechas eligen cuál se pone con Enter', async () => {
      escribir('/');
      const segunda = raiz().querySelectorAll('.rapida')[1].textContent!.trim();
      campo().dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown', cancelable: true }));
      f.detectChanges();
      expect(raiz().querySelector('.rapida.primera')!.textContent!.trim()).toBe(segunda);
      enter();
      f.detectChanges();
      expect(campo().value).toBe(segunda);
    });
  });

  const opciones = () => {
    raiz().querySelector<HTMLButtonElement>('.mas')!.click();
    f.detectChanges();
    return [...document.querySelectorAll('[role="menuitem"]')].map((x) => x.textContent!.trim());
  };

  it('el menú «+» ofrece archivos, una plantilla y las respuestas rápidas', async () => {
    await montar();
    expect(opciones()).toEqual(['Fotos y videos', 'Documento', 'Plantilla', 'Respuestas rápidas']);
  });

  it('en Instagram y Facebook no hay archivos ni micrófono (spec 053)', async () => {
    await montar(conversacion({ canal: 'instagram', red: 'INSTAGRAM' } as Partial<ConversacionBandejaApi>));
    expect(opciones()).toEqual(['Respuestas rápidas']);
    expect(raiz().querySelector('.voz')).toBeNull();
  });

  it('sin nada escrito, el micrófono está en el sitio de enviar; al escribir, se va (spec 053)', async () => {
    await montar();
    expect(raiz().querySelector('.voz')?.getAttribute('aria-label')).toBe('Grabar una nota de voz');
    escribir('Hola');
    expect(raiz().querySelector('.voz')).toBeNull();
    expect(raiz().querySelector<HTMLButtonElement>('.enviar')!.disabled).toBe(false);
  });

  describe('los emojis', () => {
    const boton = () => raiz().querySelector<HTMLButtonElement>('.cara')!;
    const panel = () => raiz().querySelector('app-selector-emojis');
    const emoji = (e: string) => [...raiz().querySelectorAll<HTMLButtonElement>('[data-emoji]')].find((b) => b.dataset['emoji'] === e)!;
    async function abrir(): Promise<void> {
      boton().click();
      f.detectChanges();
      await vi.waitFor(async () => {
        await paso();
        expect(emoji('👍')).toBeDefined();
      }, 5000);
    }
    const escape = async () => {
      (document.activeElement ?? document.body).dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true, cancelable: true }));
      await paso();
    };

    beforeEach(() => localStorage.removeItem('crm.chats.emojis'));

    it('se ponen donde está el cursor, varios seguidos, y se mandan con el texto', async () => {
      await montar();
      escribir('Hola Rosa');
      campo().setSelectionRange(4, 4);
      await abrir();
      emoji('👍').click();
      emoji('🎉').click();
      f.detectChanges();
      expect(campo().value).toBe('Hola👍🎉 Rosa');
      expect(abierta.borrador()).toBe('Hola👍🎉 Rosa');
      expect(campo().selectionStart).toBe('Hola👍🎉'.length);
      expect(panel()).not.toBeNull();
      expect(raiz().querySelector<HTMLButtonElement>('.enviar')!.disabled).toBe(false);
    });

    it('reemplazan lo seleccionado', async () => {
      await montar();
      escribir('Hola Rosa');
      campo().setSelectionRange(5, 9);
      await abrir();
      emoji('👍').click();
      expect(campo().value).toBe('Hola 👍');
    });

    it('Escape, el mismo botón o un clic fuera los cierran', async () => {
      await montar();
      document.body.append(raiz());
      await abrir();
      expect(boton().getAttribute('aria-expanded')).toBe('true');
      await escape();
      expect(panel()).toBeNull();
      expect(document.activeElement).toBe(campo());
      await abrir();
      boton().click();
      await paso();
      expect(panel()).toBeNull();
      await abrir();
      document.body.dispatchEvent(new Event('pointerdown', { bubbles: true }));
      await paso();
      expect(panel()).toBeNull();
    });

    it('o están los emojis o están las respuestas rápidas', async () => {
      await montar();
      await abrir();
      raiz().querySelector<HTMLButtonElement>('.rapido')!.click();
      await paso();
      expect(panel()).toBeNull();
      expect(raiz().querySelector('.rapida')).not.toBeNull();
      await abrir();
      expect(raiz().querySelector('.rapida')).toBeNull();
    });
  });

  describe('lo que se arregló en la ronda 2 de QA', () => {
    const cuadro = () => f.componentInstance as unknown as { traerSelector: () => Promise<unknown>; borrarAtras(): void };
    async function dejarSinConfirmar(): Promise<void> {
      escribir('Hola, Rosa');
      enter();
      (await pedido(envio)).flush(null, { status: 0, statusText: 'Unknown Error' });
      await paso();
      await paso();
    }

    it('Enter apretado manda una sola vez, y al elegir una rápida con «/» no la manda', async () => {
      await montar();
      escribir('/');
      enter();
      enter({ repeat: true });
      f.detectChanges();
      expect(campo().value.length).toBeGreaterThan(5);
      expect(envios.cola()).toEqual([]);
    });

    it('sin confirmar, el foco pasa a «Comprobar», y al confirmarse vuelve al cuadro', async () => {
      await montar();
      document.body.append(raiz());
      campo().focus();
      await dejarSinConfirmar();
      const comprobar = raiz().querySelector<HTMLButtonElement>('.verificar')!;
      expect(document.activeElement).toBe(comprobar);
      comprobar.click();
      f.detectChanges();
      expect(document.activeElement).toBe(comprobar);
      (await pedido(envio)).flush({ envio_id: 'e1', execution: 'ACEPTADO', revision: 2 });
      await trasEnvio(5, [entrante(1), propio(2, 'Hola, Rosa')]);
      await paso();
      expect(document.activeElement).toBe(campo());
      raiz().remove();
    });

    it('sin confirmar, ni «+» ni las respuestas rápidas cambian lo escrito', async () => {
      await montar();
      await dejarSinConfirmar();
      expect(raiz().querySelector<HTMLButtonElement>('.mas')!.disabled).toBe(true);
      expect(raiz().querySelector<HTMLButtonElement>('.rapido')!.disabled).toBe(true);
      (f.componentInstance as unknown as { insertar(r: string): void }).insertar('Nos vemos');
      expect(abierta.borrador()).toBe('');
    });

    it('si los emojis no cargan se pueden volver a pedir sin recargar la página', async () => {
      await montar();
      const traer = cuadro().traerSelector;
      cuadro().traerSelector = () => Promise.reject(new Error('sin red'));
      raiz().querySelector<HTMLButtonElement>('.cara')!.click();
      await paso();
      await paso();
      expect(alerta()).toContain('No se pudieron cargar los emojis.');
      cuadro().traerSelector = traer;
      raiz().querySelector<HTMLButtonElement>('.otra-vez')!.click();
      await vi.waitFor(async () => {
        await paso();
        expect(raiz().querySelector('app-selector-emojis')).not.toBeNull();
      }, 5000);
      expect(alerta()).toBe('');
    });

    it('la tecla de borrar quita un emoji entero, o lo elegido', async () => {
      await montar();
      escribir('Hola 👨‍👩‍👧');
      campo().setSelectionRange(campo().value.length, campo().value.length);
      cuadro().borrarAtras();
      expect(campo().value).toBe('Hola ');
      campo().setSelectionRange(0, 4);
      cuadro().borrarAtras();
      expect(abierta.borrador()).toBe(' ');
      campo().setSelectionRange(0, 0);
      cuadro().borrarAtras();
      expect(abierta.borrador()).toBe(' ');
    });

    it('un toque en su propio menú no cierra los emojis', async () => {
      await montar();
      raiz().querySelector<HTMLButtonElement>('.cara')!.click();
      await paso();
      const capa = document.createElement('div');
      capa.className = 'cdk-overlay-container';
      capa.innerHTML = '<button></button>';
      document.body.append(capa);
      capa.firstElementChild!.dispatchEvent(new Event('pointerdown', { bubbles: true }));
      await paso();
      expect(raiz().querySelector('.emojis')).not.toBeNull();
      capa.remove();
    });

    it('en el celular, el panel y el teclado se cambian en el mismo instante, cuando el teclado ya se movió', async () => {
      const vista = Object.assign(new EventTarget(), { height: window.innerHeight - 300 });
      vi.stubGlobal('visualViewport', vista);
      vi.stubGlobal('matchMedia', () => ({ matches: true, addEventListener: () => undefined, removeEventListener: () => undefined }));
      try {
        await montar();
        const cara = () => raiz().querySelector<HTMLButtonElement>('.cara')!;
        const panel = () => raiz().querySelector('.emojis');
        cara().click();
        await paso();
        expect(panel()).toBeNull();
        vista.dispatchEvent(new Event('resize'));
        await paso();
        expect(panel()).not.toBeNull();
        document.body.append(raiz());
        cara().click();
        await paso();
        expect(panel()).not.toBeNull();
        vista.dispatchEvent(new Event('resize'));
        await paso();
        expect(panel()).toBeNull();
      } finally {
        raiz().remove();
        vi.unstubAllGlobals();
      }
    });
  });

  it('una plantilla pulsada dos veces sale una sola', async () => {
    await montar();
    const mandar = vi.spyOn(envios, 'mandar').mockResolvedValue();
    const r = f.componentInstance as unknown as { plantillas: { set(v: boolean): void }; enviarPlantilla(p: unknown): Promise<void> };
    r.plantillas.set(true);
    const p = { contenido: { type: 'template', name: 'x', language: 'es' }, texto: 'x' };
    void r.enviarPlantilla(p);
    void r.enviarPlantilla(p);
    expect(mandar).toHaveBeenCalledOnce();
  });
});
