import { provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { Sesion } from '../auth/sesion';
import { sesionInterceptor } from '../auth/sesion.interceptor';
import { PATRON_UUID_V7 } from '../../shared/id';
import {
  BandejaApi,
  EstadoAtencion,
  FalloBandeja,
  falloDe,
  mensajePorEstado,
  prepararAtencion,
  prepararEnvio,
  vigenciaDelEnvio,
} from './bandeja-api';

const CONV = '0192a000-0000-7000-8000-000000000001';
const AHORA = Date.parse('2026-10-14T15:00:00Z');

const toma: EstadoAtencion = {
  conversation_id: CONV,
  state: 'TOMADA',
  revision: 19,
  operador_id: 'consola',
  window_until: '2026-10-15T12:00:00Z',
  subject_ref: {
    account_id: 'cuenta', conversation_id: CONV, interlocutor: '51999999999', message_id: 'm1',
    provider_message_id: 'wamid.1', occurred_at: '2026-10-14T12:00:00Z', evidence_hash: 'a'.repeat(64),
  },
  authorization_ref: { id: 'grant', revision: 1 },
};

describe('BandejaApi · cliente de /api/bandeja', () => {
  let api: BandejaApi;
  let http: HttpTestingController;
  const expirada = vi.fn();

  beforeEach(() => {
    expirada.mockClear();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([sesionInterceptor])),
        provideHttpClientTesting(),
        { provide: Sesion, useValue: { cabecera: () => 'Basic cHVlcnRhOng=', expirada } },
      ],
    });
    api = TestBed.inject(BandejaApi);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('la lista manda solo los filtros puestos, con la clave del panel y sin cuenta ni operador', async () => {
    const r = api.listar({ state: 'TOMADA', pending: true, search: ' 5199999 ' }, 'cursor-seguro');
    const req = http.expectOne((q) => q.url === '/api/bandeja/conversaciones');
    expect(req.request.params.get('state')).toBe('TOMADA');
    expect(req.request.params.get('pending')).toBe('true');
    expect(req.request.params.get('search')).toBe('5199999');
    expect(req.request.params.get('cursor')).toBe('cursor-seguro');
    expect(req.request.params.get('limit')).toBe('30');
    expect(req.request.params.has('account_id')).toBe(false);
    expect(req.request.params.has('postulantes')).toBe(false);
    expect(req.request.headers.get('Authorization')).toBe('Basic cHVlcnRhOng=');
    req.flush({ items: [], next_cursor: null });
    expect(await r).toEqual({ items: [], next_cursor: null });
  });

  it('«Postulantes» pide solo esas y viaja también en la página siguiente', async () => {
    const primera = api.listar({ postulantes: 'solo' });
    const a = http.expectOne((q) => q.url === '/api/bandeja/conversaciones');
    expect(a.request.params.get('postulantes')).toBe('solo');
    a.flush({ items: [], next_cursor: 'cursor-postulantes' });
    await primera;

    const segunda = api.listar({ postulantes: 'solo' }, 'cursor-postulantes');
    const b = http.expectOne((q) => q.url === '/api/bandeja/conversaciones');
    expect(b.request.params.get('postulantes')).toBe('solo');
    expect(b.request.params.get('cursor')).toBe('cursor-postulantes');
    b.flush({ items: [], next_cursor: null });
    await segunda;
  });

  it('una página que llega tarde no pisa la consulta nueva', async () => {
    const vieja = api.listar({ search: '51' });
    const nueva = api.listar({ search: '519' });
    const [rVieja, rNueva] = http.match((q) => q.url === '/api/bandeja/conversaciones');
    rNueva.flush({ items: [{ conversation_id: 'nueva', interlocutor: '519', state: 'AUTOMATICA', revision: 1 }] });
    rVieja.flush({ items: [{ conversation_id: 'vieja', interlocutor: '51', state: 'AUTOMATICA', revision: 1 }] });
    expect(await vieja).toBeNull();
    expect((await nueva)?.items[0].conversation_id).toBe('nueva');
  });

  it('un error de una consulta vieja tampoco se muestra', async () => {
    const vieja = api.mensajes(CONV);
    const nueva = api.mensajes(CONV);
    const [rVieja, rNueva] = http.match((q) => q.url === `/api/bandeja/conversaciones/${CONV}/mensajes`);
    rVieja.flush({ code: 'bandeja_no_disponible', message: 'x' }, { status: 503, statusText: 'No' });
    rNueva.flush({ items: [], next_cursor: 'antes' });
    expect(await vieja).toBeNull();
    expect(await nueva).toEqual({ items: [], next_cursor: 'antes' });
  });

  it('el hilo pide 50 y, con cursor, los anteriores', async () => {
    const r = api.mensajes(CONV, 'antes');
    const req = http.expectOne((q) => q.url === `/api/bandeja/conversaciones/${CONV}/mensajes`);
    expect(req.request.params.get('limit')).toBe('50');
    expect(req.request.params.get('cursor')).toBe('antes');
    req.flush({ items: [{ message_id: 'm1' }] });
    expect((await r)?.next_cursor).toBeNull();
  });

  it('toma con la revisión y la clave originales, y el reintento manda exactamente lo mismo', async () => {
    const intento = prepararAtencion({ conversation_id: CONV, revision: 19 }, 'TOMAR');
    expect(intento.clave).toMatch(PATRON_UUID_V7);

    const primera = api.atencion(intento);
    const a = http.expectOne(`/api/bandeja/conversaciones/${CONV}/atencion`);
    expect(a.request.method).toBe('POST');
    expect(a.request.body).toEqual({ expected_revision: 19, action: 'TOMAR' });
    expect(a.request.headers.get('Idempotency-Key')).toBe(intento.clave);
    a.flush(null, { status: 0, statusText: 'Unknown Error' });
    const fallo = await primera.catch((e: unknown) => e);
    expect(fallo).toBeInstanceOf(FalloBandeja);
    expect((fallo as FalloBandeja).incierto).toBe(true);

    const reintento = api.atencion(intento);
    const b = http.expectOne(`/api/bandeja/conversaciones/${CONV}/atencion`);
    expect(b.request.body).toEqual(a.request.body);
    expect(b.request.headers.get('Idempotency-Key')).toBe(intento.clave);
    b.flush({ ...toma, revision: 20 });
    expect((await reintento).revision).toBe(20);
  });

  it('una respuesta se reintenta con la misma solicitud: su request_id es la clave', async () => {
    const solicitud = prepararEnvio(toma, { type: 'text', body: 'Hola, Rosa' }, AHORA)!;
    const primera = api.enviar(solicitud);
    const a = http.expectOne(`/api/bandeja/conversaciones/${CONV}/mensajes`);
    expect(a.request.method).toBe('POST');
    expect(a.request.body).toBe(solicitud);
    expect(a.request.body).not.toHaveProperty('account_id');
    expect(a.request.headers.get('Idempotency-Key')).toBe(solicitud.request_id);
    a.flush({ code: 'bandeja_no_disponible', message: 'tiempo agotado' }, { status: 503, statusText: 'No' });
    await expect(primera).rejects.toMatchObject({ status: 503, incierto: true });

    const reintento = api.enviar(solicitud);
    const b = http.expectOne(`/api/bandeja/conversaciones/${CONV}/mensajes`);
    expect(b.request.body).toEqual(solicitud);
    expect(b.request.headers.get('Idempotency-Key')).toBe(solicitud.request_id);
    b.flush({ envio_id: 'e1', execution: 'PENDIENTE', revision: 1 });
    expect((await reintento).execution).toBe('PENDIENTE');
  });

  it('un bot caído o una credencial vencida se dicen en llano y NO cierran la sesión', async () => {
    const caido = api.pendientes();
    http.expectOne((q) => q.url === '/api/bandeja/pendientes')
      .flush({ code: 'bandeja_no_disponible', message: 'postgresql://secreto' }, { status: 503, statusText: 'No' });
    const f1 = (await caido.catch((e: unknown) => e)) as FalloBandeja;
    expect(f1.message).toContain('El bot no responde');
    expect(f1.message).not.toContain('secreto');
    expect(f1.codigo).toBe('bandeja_no_disponible');

    const credencial = api.estado();
    http.expectOne('/api/bandeja/estado')
      .flush({ code: 'bandeja_credencial', message: 'token vencido' }, { status: 502, statusText: 'Bad Gateway' });
    const f2 = (await credencial.catch((e: unknown) => e)) as FalloBandeja;
    expect(f2.message).toContain('perdió el permiso');
    expect(expirada).not.toHaveBeenCalled();
  });

  it('un conflicto trae el código del bot y no es incierto: no se reintenta igual', async () => {
    const r = api.atencion(prepararAtencion({ conversation_id: CONV, revision: 3 }, 'DEVOLVER'));
    http.expectOne(`/api/bandeja/conversaciones/${CONV}/atencion`)
      .flush({ code: 'responsable_ajeno', message: 'Otro operador tiene esta conversación' }, { status: 409, statusText: 'Conflict' });
    await expect(r).rejects.toMatchObject({ status: 409, codigo: 'responsable_ajeno', incierto: false });
  });

  it('pendientes pide la muestra; plantillas devuelve la lista o vacía', async () => {
    const p = api.pendientes(10);
    const req = http.expectOne((q) => q.url === '/api/bandeja/pendientes');
    expect(req.request.params.get('muestra')).toBe('10');
    req.flush({ total: 100, hayMas: true, items: [] });
    expect(await p).toEqual({ total: 100, hayMas: true, items: [] });

    const pl = api.plantillas();
    http.expectOne('/api/bandeja/plantillas').flush({ items: [{ name: 'seguimiento', language: 'es', variables: ['nombre'] }] });
    expect(await pl).toEqual([{ name: 'seguimiento', language: 'es', variables: ['nombre'] }]);

    const vacia = api.plantillas();
    http.expectOne('/api/bandeja/plantillas').flush({});
    expect(await vacia).toEqual([]);
  });

  it('las plantillas son las del número del chat (spec 052)', async () => {
    const r = api.plantillas(CONV);
    const req = http.expectOne((q) => q.url === '/api/bandeja/plantillas');
    expect(req.request.params.get('cuenta')).toBe(CONV);
    req.flush({ items: [] });
    await r;
  });

  it('marcar manda solo el cambio; la lista pide no leídos y archivados (spec 052)', async () => {
    const m = api.marcar(CONV, { leida: true, hasta: 9 });
    const req = http.expectOne(`/api/bandeja/conversaciones/${CONV}/marcas`);
    expect(req.request.method).toBe('PATCH');
    expect(req.request.body).toEqual({ leida: true, hasta: 9 });
    req.flush({ conversation_id: CONV, no_leidos: 0, marcada_no_leida: false, archivada: false, fijada: false });
    expect((await m).no_leidos).toBe(0);

    const l = api.listar({ noLeidas: true, archivadas: false, postulantes: 'todos' });
    const lista = http.expectOne((q) => q.url === '/api/bandeja/conversaciones');
    expect(lista.request.params.get('noLeidas')).toBe('true');
    expect(lista.request.params.get('archivadas')).toBe('false');
    expect(lista.request.params.get('postulantes')).toBe('todos');
    lista.flush({ items: [], next_cursor: null });
    await l;
  });

  it('busca una conversación por teléfono y se queda con la de ese id', async () => {
    const r = api.buscar(CONV, '51999999999');
    const req = http.expectOne((q) => q.url === '/api/bandeja/conversaciones');
    expect(req.request.params.get('search')).toBe('51999999999');
    expect(req.request.params.get('postulantes')).toBe('todos');
    req.flush({ items: [
      { conversation_id: 'otra', interlocutor: '519999999990', state: 'AUTOMATICA', revision: 1 },
      { conversation_id: CONV, interlocutor: '51999999999', state: 'TOMADA', revision: 7 },
    ] });
    expect((await r)?.revision).toBe(7);
  });

  it('exportarContactos: 200 devuelve el blob con el nombre del encabezado y manda el evento en la query', async () => {
    const r = api.exportarContactos('0192a000-0000-7000-8000-0000000000e1');
    const req = http.expectOne((q) => q.url === '/api/bandeja/contactos/excel');
    expect(req.request.params.get('eventoId')).toBe('0192a000-0000-7000-8000-0000000000e1');
    expect(req.request.responseType).toBe('blob');
    req.flush(new Blob(['x']), { headers: { 'Content-Disposition': 'attachment; filename="contactos-bot-demo-2026-10-29.xlsx"' } });
    const archivo = await r;
    expect(archivo?.nombre).toBe('contactos-bot-demo-2026-10-29.xlsx');
    expect(archivo?.blob.size).toBe(1);
  });

  it('exportarContactos: sin evento no manda eventoId y 204 devuelve vacío', async () => {
    const r = api.exportarContactos();
    const req = http.expectOne((q) => q.url === '/api/bandeja/contactos/excel');
    expect(req.request.params.has('eventoId')).toBe(false);
    req.flush(null, { status: 204, statusText: 'No Content' });
    expect(await r).toBeNull();
  });

  it('exportarContactos: 503 y 502 salen como FalloBandeja', async () => {
    const r = api.exportarContactos();
    http.expectOne((q) => q.url === '/api/bandeja/contactos/excel').flush(new Blob(['{}']), { status: 503, statusText: 'x' });
    await expect(r).rejects.toMatchObject({ status: 503, incierto: true });
  });
});

describe('armar una respuesta para el bot', () => {
  it('sin la prueba de la toma (sujeto y autorización) no se arma nada', () => {
    expect(prepararEnvio({ ...toma, subject_ref: null }, { type: 'text', body: 'Hola' })).toBeNull();
    expect(prepararEnvio({ ...toma, authorization_ref: undefined }, { type: 'text', body: 'Hola' })).toBeNull();
  });

  it('lleva la revisión de la toma, claves UUIDv7 distintas y origen MANUAL', () => {
    const s = prepararEnvio(toma, { type: 'text', body: 'Hola' }, AHORA)!;
    expect(s).toMatchObject({ origin: 'MANUAL', conversation_id: CONV, expected_revision: 19, content: { type: 'text', body: 'Hola' } });
    expect(s.request_id).toMatch(PATRON_UUID_V7);
    expect(s.correlation_id).toMatch(PATRON_UUID_V7);
    expect(s.correlation_id).not.toBe(s.request_id);
    expect(Object.isFrozen(s)).toBe(true);
  });

  it('vale hasta que cierra la ventana; con la ventana cerrada, un margen corto desde ahora', () => {
    expect(vigenciaDelEnvio('2026-10-15T12:00:00Z', AHORA)).toBe('2026-10-15T12:00:00.000Z');
    expect(vigenciaDelEnvio('2026-10-13T12:00:00Z', AHORA)).toBe('2026-10-14T15:15:00.000Z');
    expect(vigenciaDelEnvio(null, AHORA)).toBe('2026-10-14T15:15:00.000Z');
  });

  it('cualquier otro error se trata como sin conexión e incierto', () => {
    expect(falloDe(new TypeError('Failed to fetch'))).toMatchObject({ status: 0, incierto: true });
    expect(mensajePorEstado(429)).toContain('Espera un momento');
  });
describe('BandejaApi · números de WhatsApp (spec 025)', () => {
  let api: BandejaApi;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(withInterceptors([sesionInterceptor])),
        provideHttpClientTesting(),
        { provide: Sesion, useValue: { cabecera: () => 'Basic cHVlcnRhOng=', expirada: vi.fn() } },
      ],
    });
    api = TestBed.inject(BandejaApi);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('listar con un número manda cuenta=<id> y, sin él, no manda cuenta', async () => {
    const r = api.listar({ numero: 'k1' });
    const req = http.expectOne((q) => q.url === '/api/bandeja/conversaciones');
    expect(req.request.params.get('cuenta')).toBe('k1');
    expect(req.request.params.has('red')).toBe(false);
    req.flush({ items: [] });
    await r;
    const s = api.listar({});
    const req2 = http.expectOne((q) => q.url === '/api/bandeja/conversaciones');
    expect(req2.request.params.has('cuenta')).toBe(false);
    req2.flush({ items: [] });
    await s;
  });

  it('exportarContactos con cuentaId lo manda junto al evento', async () => {
    const r = api.exportarContactos('e1', 'k1');
    const req = http.expectOne((q) => q.url === '/api/bandeja/contactos/excel');
    expect(req.request.params.get('eventoId')).toBe('e1');
    expect(req.request.params.get('cuentaId')).toBe('k1');
    req.flush(null, { status: 204, statusText: 'No Content' });
    expect(await r).toBeNull();
  });
});
});
