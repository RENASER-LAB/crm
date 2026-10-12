import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { FlyerService, nuevaPeticion } from './flyer.service';

const C = '01a1121e-1df4-7876-839f-4fc1d5aa9a70';
const BASE = `/api/admin/campanas/${C}/flyer`;
const V = '01a112be-c3ad-7bf9-803e-cf03fb4a6cdc';
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;
const CONTENIDO = {
  antetitulo: 'SESIÓN PRIVADA',
  titular: 'Resuelves lo de todos',
  titularAcento: 'y lo tuyo espera',
  bajada: 'Una tarde para ti.',
  puntos: ['Un plan'],
  accion: 'RESERVA TU LUGAR',
};

/** El cliente del flyer (specs/003, T016): cada ruta, su método, su cuerpo y su idPeticion. */
describe('FlyerService', () => {
  let http: HttpTestingController;
  let flyer: FlyerService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    flyer = TestBed.inject(FlyerService);
  });

  afterEach(() => http.verify());

  /** Espera la petición, la responde y devuelve lo que llegó. */
  async function responder<T>(
    promesa: Promise<T>,
    metodo: string,
    url: string,
    cuerpo: string | number | boolean | object | null = {},
    estado = 200,
  ) {
    const req = http.expectOne({ method: metodo, url });
    req.flush(cuerpo, { status: estado, statusText: 'OK' });
    return { req: req.request, valor: await promesa };
  }

  it('lee el flyer y una versión', async () => {
    const vista = await responder(flyer.ver(C), 'GET', BASE, { campanaId: C });
    expect(vista.valor).toEqual({ campanaId: C });
    await responder(flyer.version(C, V), 'GET', `${BASE}/versiones/${V}`, { id: V });
  });

  it('generar pide las tres con un idPeticion nuevo en cada clic, y el mismo si se reintenta (T056)', async () => {
    const uno = await responder(
      flyer.generar(C),
      'POST',
      `${BASE}/generaciones`,
      { versiones: [] },
      201,
    );
    const dos = await responder(
      flyer.generar(C),
      'POST',
      `${BASE}/generaciones`,
      { versiones: [] },
      201,
    );
    expect(uno.req.body).toEqual({ idPeticion: expect.stringMatching(UUID) });
    expect(dos.req.body.idPeticion).not.toBe(uno.req.body.idPeticion);

    const id = nuevaPeticion();
    const reintento = await responder(flyer.generar(C, id), 'POST', `${BASE}/generaciones`);
    expect(reintento.req.body).toEqual({ idPeticion: id });
  });

  it('escribir a mano manda la base, el ángulo, el contenido y la dirección de foto', async () => {
    const { req } = await responder(
      flyer.escribir(C, {
        angulo: 'RECUPERA',
        contenido: CONTENIDO,
        versionBaseId: V,
        fotoIdeal: 'Retrato',
      }),
      'POST',
      `${BASE}/versiones/manual`,
      {},
      201,
    );
    expect(req.body).toEqual({
      idPeticion: expect.stringMatching(UUID),
      angulo: 'RECUPERA',
      contenido: CONTENIDO,
      versionBaseId: V,
      fotoIdeal: 'Retrato',
      actor: null,
    });
    const desdeCero = await responder(
      flyer.escribir(C, { angulo: 'ESPEJO', contenido: CONTENIDO, actor: 'Ana Torres' }),
      'POST',
      `${BASE}/versiones/manual`,
    );
    expect(desdeCero.req.body.versionBaseId).toBeNull();
    expect(desdeCero.req.body.fotoIdeal).toBeNull();
    // specs/005, T004: quien corrige firma la auditoría.
    expect(desdeCero.req.body.actor).toBe('Ana Torres');
  });

  it('otro diseño manda el diseño, el actor y su idPeticion, nuevo en cada clic y el mismo si se reintenta (specs/005, T009)', async () => {
    const uno = await responder(
      flyer.otroDiseno(C, V, 'CLARO', 'Ana Torres'),
      'POST',
      `${BASE}/versiones/${V}/diseno`,
      { id: 'v7', diseno: 'CLARO' },
      201,
    );
    expect(uno.req.body).toEqual({
      idPeticion: expect.stringMatching(UUID),
      diseno: 'CLARO',
      actor: 'Ana Torres',
    });
    expect(uno.valor).toEqual({ id: 'v7', diseno: 'CLARO' });

    const dos = await responder(
      flyer.otroDiseno(C, V, 'CLARO', null),
      'POST',
      `${BASE}/versiones/${V}/diseno`,
    );
    expect(dos.req.body.idPeticion).not.toBe(uno.req.body.idPeticion);
    expect(dos.req.body.actor).toBeNull();

    const id = nuevaPeticion();
    const reintento = await responder(
      flyer.otroDiseno(C, V, 'RETRATO', null, id),
      'POST',
      `${BASE}/versiones/${V}/diseno`,
    );
    expect(reintento.req.body).toEqual({ idPeticion: id, diseno: 'RETRATO', actor: null });
  });

  it('valorar, poner en uso y descartar un hallazgo', async () => {
    const valorar = await responder(
      flyer.valorar(C, V, 'NO_SIRVE', 'Suena a anuncio'),
      'PUT',
      `${BASE}/versiones/${V}/valoracion`,
    );
    expect(valorar.req.body).toEqual({ veredicto: 'NO_SIRVE', motivo: 'Suena a anuncio' });

    const enUso = await responder(flyer.ponerEnUso(C, V), 'PUT', `${BASE}/en-uso`);
    expect(enUso.req.body).toEqual({ versionId: V });

    const descarte = await responder(
      flyer.descartar(C, 'h1', 'Es la hora de apertura'),
      'POST',
      `${BASE}/hallazgos/h1/descarte`,
    );
    expect(descarte.req.body).toEqual({ motivo: 'Es la hora de apertura', actor: null });
  });

  it('días anunciados (null vuelve a todos) y ponente', async () => {
    const dias = await responder(flyer.anunciarDias(C, ['d1']), 'PUT', `${BASE}/dias`);
    expect(dias.req.body).toEqual({ diaEventoIds: ['d1'] });
    const todos = await responder(flyer.anunciarDias(C, null), 'PUT', `${BASE}/dias`);
    expect(todos.req.body).toEqual({ diaEventoIds: null });

    const ponente = await responder(
      flyer.cambiarPonente(C, 'Ana Torres'),
      'PUT',
      `${BASE}/ponente`,
    );
    expect(ponente.req.body).toEqual({ nombre: 'Ana Torres' });

    // T061: rol, cupos y modalidad, juntos.
    const detalles = await responder(
      flyer.detalles(C, { rolPonente: 'Coach', cupos: 30, modalidad: 'PRESENCIAL' }),
      'PUT',
      `${BASE}/detalles`,
    );
    expect(detalles.req.body).toEqual({ rolPonente: 'Coach', cupos: 30, modalidad: 'PRESENCIAL' });

    // T066: la conversación y un pedido, con su idPeticion.
    await responder(flyer.chat(C), 'GET', `${BASE}/chat`);
    const pedido = await responder(
      flyer.pedirCambio(C, 'v3', 'Más corto', 'Ana Torres', 'p-1'),
      'POST',
      `${BASE}/chat`,
    );
    expect(pedido.req.body).toEqual({
      idPeticion: 'p-1',
      versionId: 'v3',
      mensaje: 'Más corto',
      actor: 'Ana Torres',
    });
  });

  it('subir la foto va en multipart con el campo «archivo»; el encuadre, en JSON', async () => {
    const archivo = new Blob([new Uint8Array([0x89, 0x50, 0x4e, 0x47])], { type: 'image/png' });
    const { req } = await responder(flyer.subirFoto(C, archivo), 'PUT', `${BASE}/foto`);
    expect(req.body).toBeInstanceOf(FormData);
    expect((req.body as FormData).get('archivo')).toBeInstanceOf(Blob);

    const foco = await responder(flyer.enfocar(C, 'DERECHA'), 'PUT', `${BASE}/foto/foco`);
    expect(foco.req.body).toEqual({ foco: 'DERECHA' });
  });

  it('la foto y el fondo llegan como Blob y aceptan cualquier tipo de imagen', async () => {
    const png = new Blob(['x'], { type: 'image/png' });
    for (const [promesa, url] of [
      [flyer.foto(C), `${BASE}/foto`],
      [flyer.fondo(C), `${BASE}/fondo`],
    ] as const) {
      const req = http.expectOne({ method: 'GET', url });
      expect(req.request.responseType).toBe('blob');
      expect(req.request.headers.get('Accept')).toBe('image/*');
      req.flush(png);
      expect(await promesa).toBeInstanceOf(Blob);
    }
  });

  it('pedir y quitar el fondo', async () => {
    const pedir = await responder(
      flyer.pedirFondo(C, 'Un pasillo con luz cálida'),
      'POST',
      `${BASE}/fondo`,
      {},
      201,
    );
    expect(pedir.req.body).toEqual({
      idPeticion: expect.stringMatching(UUID),
      escena: 'Un pasillo con luz cálida',
    });
    await responder(flyer.quitarFondo(C), 'DELETE', `${BASE}/fondo`, null, 204);
  });

  it('elegir la imagen del flyer es un PUT con la elegida y quien la elige (FR-130)', async () => {
    const { req, valor } = await responder(
      flyer.elegirImagen(C, 'FONDO', 'Ana Torres'),
      'PUT',
      `${BASE}/imagen`,
      { campanaId: C, imagen: 'FONDO' },
    );
    expect(req.body).toEqual({ imagen: 'FONDO', actor: 'Ana Torres' });
    expect(valor.imagen).toBe('FONDO');

    const sinNombre = await responder(flyer.elegirImagen(C, 'FOTO', null), 'PUT', `${BASE}/imagen`);
    expect(sinNombre.req.body).toEqual({ imagen: 'FOTO', actor: null });
  });

  it('registrar una descarga lleva su idPeticion, la versión y el formato', async () => {
    const id = nuevaPeticion();
    const { req } = await responder(
      flyer.registrarDescarga(C, V, 'HISTORIA', id),
      'POST',
      `${BASE}/descargas`,
      null,
      204,
    );
    expect(req.body).toEqual({ idPeticion: id, versionId: V, formato: 'HISTORIA' });
  });

  it('guardar la maquetación hace PUT por versión y formato con la revisión vista, el actor y su idPeticion (specs/005, T027)', async () => {
    const URL = `${BASE}/versiones/${V}/maquetaciones/HISTORIA`;
    const bloques = { titular: { x: 120, y: 100, escala: 1.1 } };
    const uno = await responder(
      flyer.guardarMaquetacion(C, V, 'HISTORIA', { revision: 0, bloques, fondo: null }, 'Ana'),
      'PUT',
      URL,
      { formato: 'HISTORIA', bloques, fondo: null, revision: 1 },
    );
    expect(uno.req.body).toEqual({
      idPeticion: expect.stringMatching(UUID),
      revision: 0,
      bloques,
      fondo: null,
      actor: 'Ana',
    });
    expect(uno.valor.revision).toBe(1);

    const id = nuevaPeticion();
    const reintento = await responder(
      flyer.guardarMaquetacion(
        C,
        V,
        'HISTORIA',
        { revision: 1, bloques: {}, fondo: '#112233' },
        null,
        id,
      ),
      'PUT',
      URL,
      { formato: 'HISTORIA', bloques: {}, fondo: '#112233', revision: 2 },
    );
    expect(reintento.req.body).toEqual({
      idPeticion: id,
      revision: 1,
      bloques: {},
      fondo: '#112233',
      actor: null,
    });

    const choque = flyer.guardarMaquetacion(
      C,
      V,
      'CUADRADO',
      { revision: 1, bloques, fondo: null },
      null,
    );
    http.expectOne({ method: 'PUT', url: `${BASE}/versiones/${V}/maquetaciones/CUADRADO` }).flush(
      {
        title: 'La maquetación cambió',
        actual: { formato: 'CUADRADO', bloques: {}, revision: 3 },
      },
      { status: 409, statusText: 'Conflict' },
    );
    await expect(choque).rejects.toMatchObject({ status: 409, error: { actual: { revision: 3 } } });
  });

  it('un error llega tal cual, para que cada pantalla diga lo suyo', async () => {
    const promesa = flyer.generar(C);
    http
      .expectOne(`${BASE}/generaciones`)
      .flush({ motivo: 'tiempo_agotado' }, { status: 503, statusText: 'No disponible' });
    await expect(promesa).rejects.toMatchObject({
      status: 503,
      error: { motivo: 'tiempo_agotado' },
    });
  });
});
