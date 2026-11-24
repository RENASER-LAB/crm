import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { Faq, FaqApi, PUBLICOS, estadoEnElBot, leerErrorFaq, palabrasDesde, publicoDe, textoDePalabras } from './faq-api';

const FAQ: Faq = {
  id: '0199a5c4-1234-7abc-8def-0123456789ab', pregunta: '¿Dónde quedan?', palabras: ['dónde quedan', 'dirección'],
  respuesta: 'Av. Ejército 101, Arequipa.', revision: 1, retirada: false, aprobadaPor: 'consola', elBotLaConoce: false,
};

describe('palabras de «Cuándo responde»', () => {
  it('separa por comas, punto y coma o renglones, recorta y no repite', () => {
    expect(palabrasDesde(' dónde quedan,  Dirección ;ubicación\nDÓNDE QUEDAN , , ')).toEqual(['dónde quedan', 'Dirección', 'ubicación']);
    expect(palabrasDesde('')).toEqual([]);
    expect(palabrasDesde('cómo   llego')).toEqual(['cómo llego']);
    expect(textoDePalabras(['a b', 'c'])).toBe('a b, c');
  });
});

describe('estado en el bot', () => {
  it('dice si ya la conoce, si la está aprendiendo o si la dejó', () => {
    expect(estadoEnElBot({ retirada: false, elBotLaConoce: true })).toEqual({ texto: 'El bot ya la conoce', tono: 'ok' });
    expect(estadoEnElBot({ retirada: false, elBotLaConoce: false }).texto).toBe('El bot la aprende en un minuto');
    expect(estadoEnElBot({ retirada: false }).tono).toBe('aviso');
    expect(estadoEnElBot({ retirada: true, elBotLaConoce: true }).texto).toBe('Retirada · el bot ya no la usa');
    expect(estadoEnElBot({ retirada: true, elBotLaConoce: false }).texto).toBe('Retirada · el bot la deja en un minuto');
  });
});

describe('para quién (spec 014)', () => {
  it('sin el campo es para todos y las opciones son «Todos» y «Postulantes de EX»', () => {
    expect(publicoDe({})).toBe('GENERAL');
    expect(publicoDe({ publico: 'POSTULANTES' })).toBe('POSTULANTES');
    expect(PUBLICOS.map((p) => [p.valor, p.etiqueta])).toEqual([['GENERAL', 'Todos'], ['POSTULANTES', 'Postulantes de EX']]);
    const e = leerErrorFaq(new HttpErrorResponse({ status: 422, error: { campos: { publico: 'Elige para quién es.' } } }));
    expect(e.campos.publico).toBe('Elige para quién es.');
  });
});

describe('errores al guardar', () => {
  const error = (status: number, error: unknown = null) => new HttpErrorResponse({ status, error });

  it('pone cada mensaje junto a su campo', () => {
    const e = leerErrorFaq(error(422, { detail: 'Revisa lo marcado: no se guardó nada.', campos: { pregunta: 'Muy corta', otro: 'x' } }));
    expect(e.campos).toEqual({ pregunta: 'Muy corta' });
    expect(e.incierto).toBe(false);
  });

  it('un 409 trae su código y la versión de la otra persona', () => {
    const e = leerErrorFaq(error(409, { code: 'revision_obsoleta', detail: 'Otra persona cambió esta pregunta', actual: { ...FAQ, revision: 2 } }));
    expect(e.codigo).toBe('revision_obsoleta');
    expect(e.actual?.revision).toBe(2);
  });

  it('sin respuesta o con el servidor caído es incierto: se verifica sin repetir', () => {
    expect(leerErrorFaq(error(0)).incierto).toBe(true);
    expect(leerErrorFaq(error(503)).mensaje).toContain('Verificar');
    expect(leerErrorFaq(error(404)).codigo).toBe('no_existe');
    expect(leerErrorFaq(new Error('x')).mensaje).toContain('No se pudo guardar');
  });
});

describe('FaqApi', () => {
  let http: HttpTestingController;
  let api: FaqApi;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    api = TestBed.inject(FaqApi);
  });

  afterEach(() => http.verify());

  it('lista, crea con la clave de idempotencia, cambia con la revisión vista y retira', async () => {
    const lista = api.listar();
    http.expectOne({ method: 'GET', url: '/api/admin/conocimiento/faq' }).flush([FAQ]);
    expect(await lista).toEqual([FAQ]);

    const cuerpo = { pregunta: FAQ.pregunta, palabras: FAQ.palabras, respuesta: FAQ.respuesta };
    const creada = api.crear(cuerpo, 'clave-1');
    const post = http.expectOne({ method: 'POST', url: '/api/admin/conocimiento/faq' });
    expect(post.request.headers.get('Idempotency-Key')).toBe('clave-1');
    expect(post.request.body).toEqual(cuerpo);
    post.flush(FAQ, { status: 201, statusText: 'Created' });
    expect((await creada).id).toBe(FAQ.id);

    const cambiada = api.cambiar(FAQ.id, cuerpo, 1);
    const put = http.expectOne({ method: 'PUT', url: `/api/admin/conocimiento/faq/${FAQ.id}` });
    expect(put.request.body).toEqual({ ...cuerpo, expectedRevision: 1 });
    put.flush({ ...FAQ, revision: 2 });
    expect((await cambiada).revision).toBe(2);

    const retirada = api.retirar(FAQ.id);
    http.expectOne({ method: 'DELETE', url: `/api/admin/conocimiento/faq/${FAQ.id}` }).flush(null, { status: 204, statusText: 'No Content' });
    await retirada;
  });

  it('el cerebro de una marca se pide con marcaId y se crea con marcaId (spec 038)', async () => {
    const lista = api.listar('m-1');
    http.expectOne({ method: 'GET', url: '/api/admin/conocimiento/faq?marcaId=m-1' }).flush([FAQ]);
    expect(await lista).toEqual([FAQ]);

    const cuerpo = { pregunta: FAQ.pregunta, palabras: FAQ.palabras, respuesta: FAQ.respuesta, marcaId: 'm-1' };
    const creada = api.crear(cuerpo, 'clave-2');
    const post = http.expectOne({ method: 'POST', url: '/api/admin/conocimiento/faq' });
    expect(post.request.body.marcaId).toBe('m-1');
    post.flush({ ...FAQ, marcaId: 'm-1' }, { status: 201, statusText: 'Created' });
    await creada;
  });

  it('una marca archivada no admite preguntas nuevas y el mensaje lo dice', () => {
    const e = leerErrorFaq(new HttpErrorResponse({ status: 409, error: { code: 'marca_archivada' } }));
    expect(e.codigo).toBe('marca_archivada');
    expect(e.mensaje).toContain('archivada');
  });
});
