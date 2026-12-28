import { HttpErrorResponse, HttpRequest, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ArchivosApi, DatosDeArchivo } from '../../../core/conversaciones/archivos-api';
import { AtencionPendiente } from '../../../core/conversaciones/atencion-pendiente';
import type { ConversacionBandejaApi, EstadoAtencion, MensajeBandeja, SolicitudEnvio } from '../../../core/conversaciones/bandeja-api';
import { ConversacionAbierta } from '../conversacion-abierta';
import { EnvioConversacion } from '../envio';
import { leerEnvios } from '../envios-guardados';
import { comoMensaje } from './en-camino';
import { ArchivoListo, SubidasDeChat } from './subidas';

const ROSA = '0192a000-0000-7000-8000-000000000001';
const LUIS = '0192a000-0000-7000-8000-000000000002';
const enHoras = (h: number) => new Date(Date.now() + h * 3_600_000).toISOString();
const chat = (id: string, extra: Partial<ConversacionBandejaApi> = {}): ConversacionBandejaApi => ({
  conversation_id: id, interlocutor: '51999888777', state: 'TOMADA', revision: 4, pending: false,
  window_until: enHoras(20), operador_id: 'consola', responsable: 'CONSOLA', contacto: { id: 'k1', nombre: 'Rosa' }, ...extra,
});
const toma = (id: string, revision = 4): EstadoAtencion => ({
  conversation_id: id, state: 'TOMADA', revision, operador_id: 'consola', window_until: enHoras(20),
  subject_ref: {
    account_id: 'cuenta', conversation_id: id, interlocutor: '51999888777', message_id: 'm1',
    provider_message_id: 'wamid.1', occurred_at: new Date().toISOString(), evidence_hash: 'a'.repeat(64),
  },
  authorization_ref: { id: 'grant', revision: 1 },
});
const foto = (leyenda = '', nombre = 'playa.jpg'): ArchivoListo => ({
  datos: { clase: 'image', tipo: 'image/jpeg', nombre, bytes: 3, nota_de_voz: false, ancho: 40, alto: 30 }, contenido: new Blob(['abc']), leyenda,
});
/** Como el hilo trae un archivo mandado desde el CRM. */
const enElHilo = (d: DatosDeArchivo, sequence: number, delivery: string | null = null): MensajeBandeja => ({
  message_id: `h${sequence}`, sequence, direction: 'SALIENTE', source: 'MANUAL', occurred_at: new Date().toISOString(), execution: 'ACEPTADO', delivery,
  content: { type: 'media', kind: d.clase, archivo_id: d.archivo_id, archivo: { nombre: d.nombre, tipo: d.tipo, bytes: d.bytes, ancho: 40, alto: 30, segundos: null } },
});

/** El CRM recibiendo archivos: cada subida termina cuando el test lo dice. */
class CrmDeArchivos {
  registrados: { chat: string; datos: DatosDeArchivo }[] = [];
  subidas: { chat: string; id: string; avanzar: (n: number) => void; corte: AbortSignal; listo: () => void; falla: (e: unknown) => void }[] = [];
  cancelados: string[] = [];
  yaEsta = new Set<string>();

  registrar = vi.fn(async (chat: string, datos: DatosDeArchivo) => {
    this.registrados.push({ chat, datos });
    return this.yaEsta.has(datos.archivo_id) ? ('LISTO' as const) : ('SUBIENDO' as const);
  });
  subir = (chat: string, id: string, _: Blob, avanzar: (n: number) => void, corte: AbortSignal) =>
    new Promise<void>((listo, falla) => {
      corte.addEventListener('abort', () => falla(new DOMException('', 'AbortError')));
      this.subidas.push({ chat, id, avanzar, corte, falla, listo: () => { this.yaEsta.add(id); listo(); } });
    });
  cancelar = vi.fn(async (_: string, id: string) => void this.cancelados.push(id));
}

describe('Los archivos que se mandan desde el chat (spec 053)', () => {
  let http: HttpTestingController;
  let crm: CrmDeArchivos;
  let abierta: ConversacionAbierta;
  let subidas: SubidasDeChat;
  let envios: EnvioConversacion;

  const deChat = (id: string, metodo: string) => (r: HttpRequest<unknown>) => r.url === `/api/bandeja/conversaciones/${id}/mensajes` && r.method === metodo;
  const vuelta = async (n = 3) => {
    for (let i = 0; i < n; i++) {
      TestBed.tick();
      await new Promise((r) => setTimeout(r, 0));
    }
  };
  async function pedido(pred: (r: HttpRequest<unknown>) => boolean): Promise<TestRequest> {
    for (let i = 0; i < 40; i++) {
      const r = http.match(pred);
      if (r.length === 1) return r[0];
      if (r.length > 1) throw new Error(`${r.length} pedidos iguales`);
      await new Promise((res) => setTimeout(res, 0));
    }
    throw new Error('No salió el pedido esperado');
  }
  async function abrir(id: string, mensajes: MensajeBandeja[] = []): Promise<void> {
    abierta.abrir(chat(id));
    (await pedido(deChat(id, 'GET'))).flush({ items: mensajes, next_cursor: null });
    abierta.atencion.set(toma(id));
    await vuelta();
  }
  /** Lo que se pregunta después de cada envío. */
  async function trasEnvio(id: string, mensajes: MensajeBandeja[] = []): Promise<void> {
    (await pedido((r) => r.url === '/api/bandeja/conversaciones')).flush({ items: [chat(id)] });
    (await pedido(deChat(id, 'GET'))).flush({ items: mensajes, next_cursor: null });
    await vuelta();
  }
  const enCamino = () => abierta.sesion().archivos();

  beforeEach(() => {
    sessionStorage.clear();
    crm = new CrmDeArchivos();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(), provideHttpClientTesting(),
        { provide: ArchivosApi, useValue: crm },
        { provide: AtencionPendiente, useValue: { total: signal(0), items: signal([]), sinConexion: signal(false), consultar: () => undefined } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    abierta = TestBed.inject(ConversacionAbierta);
    envios = TestBed.inject(EnvioConversacion);
    envios.pausaMs = 1;
    subidas = TestBed.inject(SubidasDeChat);
    subidas.esperas = [1, 1, 1];
  });
  afterEach(() => http.verify());

  it('se ve al instante, sube y, al terminar, se manda por su identificador: nunca un enlace', async () => {
    await abrir(ROSA);
    expect(subidas.mandar(ROSA, [foto('  Así quedó  ')])).toBe(true);
    expect(enCamino()).toMatchObject([{ leyenda: 'Así quedó', avance: 0 }]);
    await vuelta();
    crm.subidas[0].avanzar(0.4);
    expect(enCamino()[0]).toMatchObject({ estado: 'subiendo', avance: 0.4 });
    http.expectNone(deChat(ROSA, 'POST'));

    crm.subidas[0].listo();
    const req = await pedido(deChat(ROSA, 'POST'));
    const cuerpo = req.request.body as SolicitudEnvio;
    const { datos, clave } = enCamino()[0];
    expect(cuerpo.content).toEqual({ type: 'archivo', archivo_id: datos.archivo_id, caption: 'Así quedó' });
    expect(cuerpo.conversation_id).toBe(ROSA);
    expect(cuerpo.request_id).toBe(clave);
    expect(JSON.stringify(cuerpo)).not.toMatch(/http|link/);
    req.flush({ envio_id: 'e', execution: 'PENDIENTE', revision: 5 });
    await trasEnvio(ROSA, [enElHilo(datos, 9)]);
    // El hilo ya lo trae: no se ve dos veces.
    expect(enCamino()).toEqual([]);
  });

  it('si se pasa a otro chat a mitad de la subida, sigue siendo del suyo', async () => {
    await abrir(ROSA);
    subidas.mandar(ROSA, [foto()]);
    await vuelta();
    await abrir(LUIS);
    expect(enCamino()).toEqual([]);
    crm.subidas[0].listo();
    const req = await pedido(deChat(ROSA, 'POST'));
    expect((req.request.body as SolicitudEnvio).conversation_id).toBe(ROSA);
    http.expectNone(deChat(LUIS, 'POST'));
    req.flush({ envio_id: 'e', execution: 'PENDIENTE', revision: 5 });
    await vuelta();
    // De un chat que no se ve no se pide el hilo; al volver, se carga.
    http.match(() => true).forEach((r) => r.flush({ items: [], next_cursor: null }));
    await vuelta();
    expect(crm.registrados.every((r) => r.chat === ROSA)).toBe(true);
  });

  it('un sticker del equipo se manda sin subir nada, y solo en el chat donde se tocó', async () => {
    const sticker = { id: 's1', huella: 'h', animado: false, bytes: 9000 };
    await abrir(ROSA);
    await abrir(LUIS);
    expect(subidas.mandarSticker(ROSA, sticker)).toBe(false);
    crm.registrar.mockImplementationOnce(async (chat, datos) => { crm.registrados.push({ chat, datos }); return 'LISTO'; });
    expect(subidas.mandarSticker(LUIS, sticker)).toBe(true);
    // Se ve al instante, antes de que conteste el servidor.
    expect(enCamino()).toMatchObject([{ datos: { clase: 'sticker', sticker_id: 's1' }, leyenda: '' }]);
    const req = await pedido(deChat(LUIS, 'POST'));
    expect((req.request.body as SolicitudEnvio).content).toEqual({ type: 'archivo', archivo_id: crm.registrados[0].datos.archivo_id });
    expect(crm.registrados).toMatchObject([{ chat: LUIS, datos: { sticker_id: 's1', tipo: 'image/webp' } }]);
    expect(crm.subidas).toEqual([]);
    req.flush({ envio_id: 'e', execution: 'PENDIENTE', revision: 5 });
    await trasEnvio(LUIS);
    http.expectNone(deChat(LUIS, 'POST'));
  });

  describe('un texto escrito después de un sticker (spec 055)', () => {
    const sticker = (id: string) => ({ id, huella: 'h', animado: false, bytes: 9000 });
    /** Cada sticker entra en el chat cuando la prueba lo dice. */
    const registros: { id: string; listo: () => void; falla: (e: unknown) => void }[] = [];
    const texto = (body: string) => void envios.mandar({ type: 'text', body }, body);
    async function sale(): Promise<string> {
      const req = await pedido(deChat(ROSA, 'POST'));
      const c = (req.request.body as SolicitudEnvio).content as { body?: string; archivo_id?: string };
      req.flush({ envio_id: 'e', execution: 'PENDIENTE', revision: 5 });
      (await pedido((r) => r.url === '/api/bandeja/conversaciones')).flush({ items: [chat(ROSA)] });
      (await pedido(deChat(ROSA, 'GET'))).flush({ items: [], next_cursor: null });
      abierta.atencion.set(toma(ROSA));
      return c.body ?? crm.registrados.find((r) => r.datos.archivo_id === c.archivo_id)!.datos.sticker_id ?? 'foto';
    }
    beforeEach(async () => {
      registros.length = 0;
      crm.registrar.mockImplementation((chat, datos) => {
        crm.registrados.push({ chat, datos });
        if (!datos.sticker_id) return Promise.resolve('SUBIENDO' as const);
        return new Promise((r, falla) => registros.push({ id: datos.sticker_id!, listo: () => r('LISTO' as never), falla }));
      });
      await abrir(ROSA);
    });

    it('sale detrás de él, aunque el sticker tarde: s1, uno, s2, dos', async () => {
      subidas.mandarSticker(ROSA, sticker('s1'));
      texto('uno');
      subidas.mandarSticker(ROSA, sticker('s2'));
      texto('dos');
      await vuelta();
      http.expectNone(deChat(ROSA, 'POST'));
      registros[0].listo();
      expect(await sale()).toBe('s1');
      expect(await sale()).toBe('uno');
      await vuelta();
      http.expectNone(deChat(ROSA, 'POST'));
      registros[1].listo();
      expect([await sale(), await sale()]).toEqual(['s2', 'dos']);
    });

    it('si el sticker no sale o se cancela, el texto sale igual', async () => {
      subidas.esperas = [];
      subidas.mandarSticker(ROSA, sticker('s1'));
      texto('uno');
      await vuelta();
      registros[0].falla(new HttpErrorResponse({ status: 409, error: { code: 'bot_sin_stickers' } }));
      expect(await sale()).toBe('uno');
      expect(enCamino()).toMatchObject([{ estado: 'fallo' }]);
      subidas.mandarSticker(ROSA, sticker('s2'));
      texto('dos');
      await vuelta();
      subidas.cancelar(enCamino()[1].datos.archivo_id);
      expect(await sale()).toBe('dos');
      registros[1].listo();
      await vuelta();
    });

    it('detrás de una foto que sube, un texto sale como siempre; si hay un sticker en medio, sale todo en orden', async () => {
      subidas.mandar(ROSA, [foto()]);
      texto('sin esperar');
      expect(await sale()).toBe('sin esperar');
      subidas.mandarSticker(ROSA, sticker('s1'));
      texto('después');
      await vuelta();
      crm.subidas[0].listo();
      await vi.waitFor(() => expect(registros.length).toBe(1));
      registros[0].listo();
      expect([await sale(), await sale(), await sale()]).toEqual(['foto', 's1', 'después']);
    });

    it('si se recarga la página, el texto que esperaba queda por comprobar y no se manda solo', async () => {
      subidas.mandarSticker(ROSA, sticker('s1'));
      texto('uno');
      await vuelta();
      const guardado = Object.values(leerEnvios())[0];
      expect(guardado.cola.map((m) => m.texto)).toEqual(['uno']);
      expect(guardado.cola[0].solicitud).toBeUndefined();
      expect(guardado.perdidos).toEqual(['Sticker']);
      registros[0].listo();
      expect([await sale(), await sale()]).toEqual(['s1', 'uno']);
    });
  });

  it('lo elegido en un chat no se manda si ya se está viendo otro', async () => {
    await abrir(ROSA);
    await abrir(LUIS);
    expect(subidas.mandar(ROSA, [foto()])).toBe(false);
    await vuelta();
    expect(crm.registrados).toEqual([]);
  });

  it('si se corta la red, insiste con el mismo identificador y se manda una sola vez', async () => {
    await abrir(ROSA);
    subidas.mandar(ROSA, [foto()]);
    await vuelta();
    crm.subidas[0].falla(new HttpErrorResponse({ status: 0 }));
    await vi.waitFor(() => expect(crm.subidas.length).toBe(2));
    expect(crm.subidas[1].id).toBe(crm.subidas[0].id);
    crm.subidas[1].listo();
    (await pedido(deChat(ROSA, 'POST'))).flush({ envio_id: 'e', execution: 'PENDIENTE', revision: 5 });
    await trasEnvio(ROSA);
    http.expectNone(deChat(ROSA, 'POST'));
  });

  it('si no hay forma, lo dice en su burbuja y «Reintentar» sigue con el mismo archivo', async () => {
    subidas.esperas = [];
    await abrir(ROSA);
    subidas.mandar(ROSA, [foto()]);
    await vuelta();
    crm.subidas[0].falla(new HttpErrorResponse({ status: 0 }));
    await vuelta();
    const antes = enCamino()[0];
    expect(antes).toMatchObject({ estado: 'fallo', motivo: 'Se cortó la conexión y no terminó de subir.' });
    subidas.reintentar(antes.datos.archivo_id);
    await vuelta();
    expect(crm.subidas[1].id).toBe(antes.datos.archivo_id);
    crm.subidas[1].listo();
    const req = await pedido(deChat(ROSA, 'POST'));
    // Nunca se había pedido: conserva la clave que tenía.
    expect(req.request.headers.get('Idempotency-Key')).toBe(antes.clave);
    req.flush({ envio_id: 'e', execution: 'PENDIENTE', revision: 5 });
    await trasEnvio(ROSA);
  });

  it('cancelar mientras sube corta la subida, lo borra del CRM y no manda nada; el siguiente sigue', async () => {
    await abrir(ROSA);
    subidas.mandar(ROSA, [foto('', 'una.jpg'), foto('', 'dos.jpg')]);
    await vuelta();
    const [una, dos] = enCamino().map((a) => a.datos.archivo_id);
    subidas.cancelar(una);
    expect(crm.subidas[0].corte.aborted).toBe(true);
    expect(crm.cancelados).toEqual([una]);
    await vuelta();
    expect(crm.subidas[1].id).toBe(dos);
    crm.subidas[1].listo();
    const req = await pedido(deChat(ROSA, 'POST'));
    expect((req.request.body as SolicitudEnvio).content).toMatchObject({ archivo_id: dos });
    req.flush({ envio_id: 'e', execution: 'PENDIENTE', revision: 5 });
    await trasEnvio(ROSA);
  });

  it('si se pierde la respuesta del envío, no lo repite: «Comprobar» pregunta con la misma clave', async () => {
    await abrir(ROSA);
    subidas.mandar(ROSA, [foto()]);
    await vuelta();
    crm.subidas[0].listo();
    const primero = await pedido(deChat(ROSA, 'POST'));
    primero.error(new ProgressEvent('error'));
    await vuelta(6);
    http.expectNone(deChat(ROSA, 'POST'));
    expect(envios.cola()[0].estado).toBe('sin-confirmar');
    // Mientras está «mandando» no se puede cancelar ni reintentar.
    subidas.cancelar(enCamino()[0].datos.archivo_id);
    expect(enCamino().length).toBe(1);

    const revisa = envios.verificar();
    const segundo = await pedido(deChat(ROSA, 'POST'));
    expect(segundo.request.body).toEqual(primero.request.body);
    expect(segundo.request.headers.get('Idempotency-Key')).toBe(primero.request.headers.get('Idempotency-Key'));
    segundo.flush({ envio_id: 'e', execution: 'PENDIENTE', revision: 5 });
    await trasEnvio(ROSA);
    await revisa;
  });

  it('si el bot dice que ya se había mandado con otra clave, no sale otra vez', async () => {
    await abrir(ROSA);
    subidas.mandar(ROSA, [foto()]);
    await vuelta();
    crm.subidas[0].listo();
    (await pedido(deChat(ROSA, 'POST'))).flush({ code: 'archivo_ya_enviado' }, { status: 409, statusText: 'x' });
    (await pedido(deChat(ROSA, 'GET'))).flush({ items: [], next_cursor: null });
    await vuelta();
    expect(enCamino()).toEqual([]);
    expect(envios.error()).toContain('ya se había mandado');
  });

  it('con el bot de antes, lo dice claro y no manda nada', async () => {
    await abrir(ROSA);
    crm.registrar.mockRejectedValueOnce(new HttpErrorResponse({ status: 409, error: { code: 'bot_sin_archivos' } }));
    subidas.mandar(ROSA, [foto()]);
    await vuelta();
    expect(enCamino()[0].estado).toBe('fallo');
    expect(enCamino()[0].motivo).toMatch(/actualiz/i);
    expect(crm.subidas).toEqual([]);
  });

  it('un mensaje del hilo que WhatsApp no entregó se reintenta sin subirlo otra vez', async () => {
    const datos: DatosDeArchivo = { archivo_id: 'arch-1', ...foto().datos };
    const fallido = enElHilo(datos, 7, 'failed');
    await abrir(ROSA, [fallido]);
    subidas.reenviar(fallido);
    const req = await pedido(deChat(ROSA, 'POST'));
    expect((req.request.body as SolicitudEnvio).content).toEqual({ type: 'archivo', archivo_id: 'arch-1' });
    expect(crm.subidas).toEqual([]);
    req.flush({ envio_id: 'e', execution: 'PENDIENTE', revision: 5 });
    await trasEnvio(ROSA, [fallido, enElHilo(datos, 9)]);
    expect(enCamino()).toEqual([]);
  });


  it('si el servidor corta la subida porque dejó de llegar (408), también insiste', async () => {
    await abrir(ROSA);
    subidas.mandar(ROSA, [foto()]);
    await vuelta();
    crm.subidas[0].falla(new HttpErrorResponse({ status: 408 }));
    await vi.waitFor(() => expect(crm.subidas.length).toBe(2));
    subidas.cancelar(enCamino()[0].datos.archivo_id);
    await vuelta();
  });

  it('si WhatsApp dice que pasaron las 24 horas, toda la pantalla lo sabe, aunque el reloj de aquí crea que queda algo', async () => {
    await abrir(ROSA);
    expect(Date.parse(abierta.ventanaHasta()!)).toBeGreaterThan(Date.now());
    subidas.mandar(ROSA, [foto()]);
    await vuelta();
    crm.subidas[0].listo();
    (await pedido(deChat(ROSA, 'POST'))).flush({ code: 'ventana_cerrada' }, { status: 422, statusText: 'x' });
    await vuelta();
    expect(enCamino()[0]).toMatchObject({ estado: 'fallo', motivo: expect.stringContaining('24 horas') });
    expect(Date.parse(abierta.ventanaHasta()!)).toBeLessThan(Date.now());
    // Vuelve a escribir: se abre otra ventana.
    abierta.actualizar(chat(ROSA, { window_until: enHoras(24) }));
    expect(Date.parse(abierta.ventanaHasta()!)).toBeGreaterThan(Date.now());
  });

  it('mientras sube, su burbuja lo sabe; después, ya no', async () => {
    await abrir(ROSA);
    subidas.mandar(ROSA, [foto()]);
    await vuelta();
    expect(comoMensaje(enCamino()[0], false, 0).content['subiendo']).toBe(true);
    crm.subidas[0].listo();
    const req = await pedido(deChat(ROSA, 'POST'));
    expect(comoMensaje(enCamino()[0], false, 0).content['subiendo']).toBeUndefined();
    req.flush({ envio_id: 'e', execution: 'PENDIENTE', revision: 5 });
    await trasEnvio(ROSA);
  });
});
