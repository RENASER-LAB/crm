import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { RedesApi, avisoDeError } from './redes-api';

/** El servicio de Redes sociales (specs/006, T012). */
describe('RedesApi', () => {
  let api: RedesApi;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    api = TestBed.inject(RedesApi);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('pide el estado y las cuentas, y solo con «actualizar» añade el parámetro', async () => {
    const estado = api.estado();
    http.expectOne('/api/admin/redes/estado').flush({ modo: 'fake', clave: 'VALIDA' });
    expect(await estado).toEqual({ modo: 'fake', clave: 'VALIDA' });

    const cuentas = api.cuentas(true);
    const req = http.expectOne((r) => r.url === '/api/admin/redes/cuentas');
    expect(req.request.params.get('actualizar')).toBe('true');
    req.flush({ cuentas: [], copia: false });
    expect((await cuentas).copia).toBe(false);
  });

  it('pide el resumen de una cuenta con su periodo', async () => {
    const resumen = api.resumen('17841400000000000', 7);
    const req = http.expectOne(
      (r) => r.url === '/api/admin/redes/cuentas/17841400000000000/resumen',
    );
    expect(req.request.params.get('dias')).toBe('7');
    expect(req.request.params.has('actualizar')).toBe(false);
    req.flush({ periodo: { dias: 7 }, copia: false });
    expect((await resumen).periodo.dias).toBe(7);
  });

  it('pide la ficha de una publicación de Instagram, y «actualizar» la pide de nuevo a Meta (specs/008, T021)', async () => {
    const ficha = api.fichaInstagram('17841400000000000', 'uno-1');
    const req = http.expectOne(
      (r) => r.url === '/api/admin/redes/cuentas/17841400000000000/publicaciones/uno-1',
    );
    expect(req.request.method).toBe('GET');
    expect(req.request.params.has('actualizar')).toBe(false);
    req.flush({
      red: 'INSTAGRAM',
      id: 'uno-1',
      igId: '17841400000000000',
      tipo: 'REEL',
      medios: [{ tipo: 'VIDEO', miniatura: 'https://cdn.prueba/m.jpg' }],
      resumen: { visualizaciones: { valor: 1200 }, vistasEnFacebook: { motivo: 'SIN_DATO' } },
      interacciones: {},
      perfil: { visitas: { motivo: 'TIPO' }, acciones: { motivo: 'TIPO' } },
      reproduccion: { saltadoEn3s: { valor: 83.3 } },
      avisos: [],
      copia: false,
    });
    const f = await ficha;
    expect(f.resumen.visualizaciones?.valor).toBe(1200);
    expect(f.resumen.vistasEnFacebook?.motivo).toBe('SIN_DATO');
    expect(f.perfil.acciones?.motivo).toBe('TIPO');

    const otra = api.fichaInstagram('17841400000000000', 'uno-1', true);
    const pedido = http.expectOne((r) => r.url.endsWith('/publicaciones/uno-1'));
    expect(pedido.request.params.get('actualizar')).toBe('true');
    pedido.flush({ copia: true });
    expect((await otra).copia).toBe(true);
  });

  it('codifica los ids en la ruta', async () => {
    const ficha = api.fichaInstagram('1/2', 'a b');
    http.expectOne('/api/admin/redes/cuentas/1%2F2/publicaciones/a%20b').flush({ copia: false });
    await ficha;
  });
});

describe('avisoDeError', () => {
  const error = (status: number, cuerpo: unknown) =>
    new HttpErrorResponse({ status, error: cuerpo });

  it('traduce los códigos de Meta del 503 y del 502', () => {
    expect(avisoDeError(error(503, { codigo: 'SIN_CLAVE' })).codigo).toBe('SIN_CLAVE');
    expect(avisoDeError(error(503, { codigo: 'CLAVE_INVALIDA' })).texto).toContain(
      'venció o no es válida',
    );
    const caida = avisoDeError(
      error(502, { codigo: 'META_NO_DISPONIBLE', detail: 'Meta no respondió.' }),
    );
    expect(caida.codigo).toBe('META_NO_DISPONIBLE');
    expect(caida.texto).toContain('no hay una copia guardada');
    expect(caida.texto).toContain('(Meta no respondió.)');
  });

  it('sin conexión, o un error sin código, lo dice con sus palabras', () => {
    expect(avisoDeError(error(0, null)).codigo).toBe('SIN_CONEXION');
    expect(avisoDeError(error(404, { detail: 'Esa cuenta de Instagram no está.' })).texto).toBe(
      'Esa cuenta de Instagram no está.',
    );
    expect(avisoDeError(error(500, null)).texto).toBe('El servidor respondió 500.');
    expect(avisoDeError(new Error('x')).codigo).toBe('OTRO');
  });

  it('la publicación borrada (404 PUBLICACION_NO_EXISTE) no afirma más de lo que se sabe (research R7)', () => {
    const aviso = avisoDeError(
      error(404, { codigo: 'PUBLICACION_NO_EXISTE', detail: 'Meta: 100/33' }),
    );
    expect(aviso.codigo).toBe('PUBLICACION_NO_EXISTE');
    expect(aviso.texto).toBe(
      'Esta publicación ya no existe en la red o la clave ya no puede leerla.',
    );
  });
});
