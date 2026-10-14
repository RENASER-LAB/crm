import { HttpRequest, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { AtencionPendiente } from '../../core/conversaciones/atencion-pendiente';
import type { ConversacionBandejaApi, EstadoAtencion, MensajeBandeja, SolicitudEnvio } from '../../core/conversaciones/bandeja-api';
import { PATRON_UUID_V7 } from '../../shared/id';
import { ConversacionAbierta } from './conversacion-abierta';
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

describe('Responder · contestar desde la consola al bot nuevo', () => {
  let f: ComponentFixture<Responder>;
  let http: HttpTestingController;
  let abierta: ConversacionAbierta;

  const raiz = () => f.nativeElement as HTMLElement;
  const campo = () => raiz().querySelector<HTMLTextAreaElement>('textarea[aria-label="Respuesta"]')!;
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
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        ConversacionAbierta,
        { provide: AtencionPendiente, useValue: { total: signal(0), items: signal([]), sinConexion: signal(false), consultar: () => undefined } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    abierta = TestBed.inject(ConversacionAbierta);
  });

  afterEach(() => {
    f?.destroy();
    http.verify();
  });

  it('Enter manda la respuesta con la prueba de la toma; su request_id es la clave; aparece «Enviando…» al instante', async () => {
    await montar();
    escribir('  Abrimos a las 9 😊  ');
    const e = enter();
    expect(e.defaultPrevented).toBe(true);
    f.detectChanges();
    expect(raiz().querySelector('.pendiente')?.textContent).toContain('Enviando…');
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

    // El hilo recargado ya trae el mensaje: la burbuja «Enviando…» se va.
    await trasEnvio(5, [entrante(1), { ...entrante(2, 'm2'), direction: 'SALIENTE', source: 'MANUAL', content: { type: 'text', body: 'Abrimos a las 9 😊' }, execution: 'ACEPTADO' }]);
    expect(raiz().querySelector('.pendiente')).toBeNull();
    expect(abierta.atencion()).toBeNull();
    expect(abierta.conversacion()?.revision).toBe(5);
  });

  it('el segundo mensaje renueva la toma sola (la revisión subió con el primero) y sale', async () => {
    await montar(conversacion({ revision: 5 }), null);
    escribir('¿Te reservo un cupo?');
    enter();
    const renovar = await pedido(tomar);
    expect(renovar.request.body).toEqual({ expected_revision: 5, action: 'TOMAR' });
    renovar.flush(toma(5, 'm1'));
    const req = await pedido(envio);
    expect((req.request.body as SolicitudEnvio).expected_revision).toBe(5);
    req.flush({ envio_id: 'e2', execution: 'PENDIENTE', revision: 1 });
    await trasEnvio(6);
  });

  it('no envía si la revisión cambió porque la persona escribió algo que todavía no se ve', async () => {
    await montar(conversacion({ revision: 5 }), toma(4));
    escribir('Hola, Rosa. Te ayudamos con tu registro.');
    enter();
    (await pedido(tomar)).flush(toma(5, 'm-nuevo'));
    (await pedido(hilo)).flush({ items: [entrante(1), entrante(2, 'm-nuevo')], next_cursor: null });
    await paso();

    http.expectNone(envio);
    expect(raiz().querySelector('[role="alert"]')?.textContent).toContain('escribió algo nuevo');
    expect(campo().value).toBe('Hola, Rosa. Te ayudamos con tu registro.');
    expect(raiz().querySelector('.pendiente')).toBeNull();
  });

  it('no permite responder con la toma pendiente de un envío del bot', async () => {
    await montar(conversacion({ revision: 5 }), null);
    escribir('Hola');
    enter();
    (await pedido(tomar)).flush({ conversation_id: ID, state: 'PENDIENTE_HUMANO', revision: 6, operador_id: 'consola' }, { status: 202, statusText: 'Accepted' });
    await paso();
    http.expectNone(envio);
    expect(raiz().querySelector('[role="alert"]')?.textContent).toContain('mensaje del bot saliendo');
    expect(abierta.borrador()).toBe('Hola');
  });

  it('si se pierde la respuesta, «Verificar envío» manda la MISMA solicitud con la MISMA clave', async () => {
    await montar();
    escribir('Hola, Rosa');
    enter();
    const primera = await pedido(envio);
    primera.flush(null, { status: 0, statusText: 'Unknown Error' });
    await paso();

    expect(raiz().querySelector('[role="alert"]')?.textContent).toContain('Verificar envío');
    expect(raiz().querySelector('.pendiente')?.textContent).toContain('Sin confirmar');
    expect(campo().disabled).toBe(true);
    // Mientras no se verifique, no se cambia de conversación.
    expect(abierta.abrir(conversacion({ conversation_id: OTRA }))).toBe(false);
    expect(abierta.conversacion()?.conversation_id).toBe(ID);

    raiz().querySelector<HTMLButtonElement>('button.verificar')!.click();
    const segunda = await pedido(envio);
    expect(segunda.request.body).toEqual(primera.request.body);
    expect(segunda.request.headers.get('Idempotency-Key')).toBe(primera.request.headers.get('Idempotency-Key'));
    segunda.flush({ envio_id: 'e1', execution: 'ACEPTADO', revision: 2 });
    await trasEnvio();
    expect(abierta.envioIncierto()).toBeNull();
    expect(raiz().querySelector('button.verificar')).toBeNull();
  });

  it('un conflicto actualiza la conversación y conserva el borrador', async () => {
    await montar();
    escribir('Hola, Rosa. Te ayudamos con tu registro.');
    enter();
    (await pedido(envio)).flush({ code: 'revision_obsoleta', message: 'cambió' }, { status: 409, statusText: 'Conflict' });
    (await pedido(buscar)).flush({ items: [conversacion({ revision: 6, responsable: 'OTRA_PERSONA' })] });
    (await pedido(hilo)).flush({ items: [entrante(1)], next_cursor: null });
    await paso();

    expect(abierta.envioIncierto()).toBeNull();
    expect(abierta.atencion()).toBeNull();
    expect(abierta.conversacion()?.responsable).toBe('OTRA_PERSONA');
    expect(abierta.borrador()).toBe('Hola, Rosa. Te ayudamos con tu registro.');
    expect(raiz().querySelector('[role="alert"]')?.textContent).toContain('cambió mientras tanto');
  });

  it('si el bot lo rechaza por la política, lo dice en llano y el texto vuelve al cuadro', async () => {
    await montar();
    escribir('¿Sigues ahí?');
    enter();
    (await pedido(envio)).flush({ code: 'baja', message: 'Envío rechazado por la política: baja' }, { status: 422, statusText: 'Unprocessable' });
    await paso();
    const alerta = raiz().querySelector('[role="alert"]')!.textContent!;
    expect(alerta).toContain('pidió no recibir más mensajes');
    expect(alerta).not.toContain('política');
    expect(campo().value).toBe('¿Sigues ahí?');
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

  it('sin tomarla no se puede escribir, y se dice qué hacer', async () => {
    await montar(conversacion({ state: 'PENDIENTE_HUMANO', responsable: null, pending: true }), null);
    expect(campo().disabled).toBe(true);
    expect(raiz().querySelector('.cerrada')?.textContent).toContain('Pulsa «Tomar»');
    await f.componentInstance.enviar();
    http.expectNone(envio);
  });

  it('con la ventana de 24 h cerrada explica por qué y ofrece solo plantillas aprobadas', async () => {
    const cerrada = new Date(Date.now() - 3_600_000).toISOString();
    await montar(conversacion({ window_until: cerrada }), toma(4, 'm1', { window_until: cerrada }));
    expect(campo().disabled).toBe(true);
    expect(raiz().querySelector('.cerrada')?.textContent).toContain('elige una plantilla aprobada');
    (await pedido((r) => r.url === '/api/bandeja/plantillas')).flush({
      items: [{ name: 'seguimiento_atencion', language: 'es', variables: ['nombre'] }],
    });
    await paso();
    expect(raiz().querySelector('app-plantilla-aprobada')?.textContent).toContain('Seguimiento atencion');

    const dato = raiz().querySelector<HTMLInputElement>('app-plantilla-aprobada input[type="text"]')!;
    dato.value = 'Rosa';
    dato.dispatchEvent(new Event('input'));
    f.detectChanges();
    raiz().querySelector<HTMLButtonElement>('app-plantilla-aprobada button.enviar')!.click();
    f.detectChanges();

    const req = await pedido(envio);
    expect((req.request.body as SolicitudEnvio).content).toEqual({
      type: 'template', name: 'seguimiento_atencion', language: 'es', variables: { nombre: 'Rosa' },
    });
    req.flush({ envio_id: 'e3', execution: 'PENDIENTE', revision: 1 });
    await trasEnvio();
  });

  it('cuenta los caracteres contra el máximo de WhatsApp e inserta respuestas rápidas', async () => {
    await montar();
    escribir('Hola');
    expect(raiz().querySelector('.contador')!.textContent).toContain('4/4096');
    raiz().querySelector<HTMLButtonElement>('button.rapido')!.click();
    f.detectChanges();
    const opcion = raiz().querySelector<HTMLButtonElement>('[role="menuitem"]')!;
    expect(opcion.textContent).toContain('Te llamo en 5 minutos');
    opcion.click();
    f.detectChanges();
    expect(abierta.borrador()).toContain('Te llamo en 5 minutos 📞');
    expect(raiz().querySelector('[role="menu"]')).toBeNull();
  });
});
