import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import {
  AnalisisContenidoApi,
  avisoDeErrorAnalisis,
  redDeSegmento,
  segmentoDeRed,
} from './analisis-contenido-api';

const BASE = '/api/admin/redes/analisis';

describe('AnalisisContenidoApi', () => {
  let api: AnalisisContenidoApi;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(AnalisisContenidoApi);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('pregunta si el módulo está encendido', async () => {
    const p = api.estado();
    http.expectOne(`${BASE}/estado`).flush({ habilitado: true });
    expect(await p).toEqual({ habilitado: true });
  });

  it('pide el tablero con el periodo', async () => {
    const p = api.tablero(90);
    const r = http.expectOne((q) => q.url === BASE);
    expect(r.request.method).toBe('GET');
    expect(r.request.params.get('dias')).toBe('90');
    r.flush({ dias: 90, lectura: { enCurso: false, ultimaCompleta: null, fallos: [] }, cuentas: [] });
    expect((await p).dias).toBe(90);
  });

  it('pide el detalle de una cuenta, con la red y el id codificado', async () => {
    const p = api.detalle('FACEBOOK', 'a/b', 365);
    const r = http.expectOne((q) => q.url === `${BASE}/cuentas/FACEBOOK/a%2Fb`);
    expect(r.request.params.get('dias')).toBe('365');
    r.flush({});
    await p;
  });

  it('«Actualizar ahora»: 202 la lanza y 409 dice que ya había una en curso', async () => {
    const a = api.actualizarAhora();
    http.expectOne(`${BASE}/lecturas`).flush(null, { status: 202, statusText: 'Accepted' });
    expect(await a).toBe('LANZADA');

    const b = api.actualizarAhora();
    http.expectOne(`${BASE}/lecturas`).flush({ codigo: 'lectura_en_curso' }, { status: 409, statusText: 'Conflict' });
    expect(await b).toBe('EN_CURSO');

    const c = api.actualizarAhora();
    http.expectOne(`${BASE}/lecturas`).flush({}, { status: 500, statusText: 'Error' });
    await expect(c).rejects.toBeInstanceOf(HttpErrorResponse);
  });

  it('la explicación: 204 es «nunca se pidió» y el pedido manda formato, días y regenerar', async () => {
    const g = api.explicacion('INSTAGRAM', '1', 'FLYER', 365);
    const r = http.expectOne((q) => q.url === `${BASE}/cuentas/INSTAGRAM/1/explicaciones`);
    expect(r.request.params.get('formato')).toBe('FLYER');
    expect(r.request.params.get('dias')).toBe('365');
    r.flush(null, { status: 204, statusText: 'No Content' });
    expect(await g).toBeNull();

    const p = api.pedirExplicacion('INSTAGRAM', '1', 'VIDEO', 30, true);
    const q = http.expectOne(`${BASE}/cuentas/INSTAGRAM/1/explicaciones`);
    expect(q.request.method).toBe('POST');
    expect(q.request.body).toEqual({ formato: 'VIDEO', dias: 30, regenerar: true });
    q.flush(null, { status: 202, statusText: 'Accepted' });
    expect(await p).toBeNull();
  });

  it('traduce los errores a avisos en español', () => {
    const e = (status: number, error: unknown = null) =>
      new HttpErrorResponse({ status, error, statusText: 'x' });
    expect(avisoDeErrorAnalisis(e(0)).codigo).toBe('SIN_CONEXION');
    expect(avisoDeErrorAnalisis(e(404)).codigo).toBe('APAGADO');
    expect(avisoDeErrorAnalisis(e(422, { codigo: 'pocas_publicaciones' }))).toEqual({
      codigo: 'POCAS_PUBLICACIONES',
      texto: 'Todavía hay pocas publicaciones para sacar conclusiones.',
    });
    expect(avisoDeErrorAnalisis(e(500, { detail: 'Se cayó' })).texto).toBe('Se cayó');
    expect(avisoDeErrorAnalisis(new Error('x')).codigo).toBe('OTRO');
  });

  it('convierte el segmento de la ruta en la red y de vuelta', () => {
    expect(redDeSegmento('instagram')).toBe('INSTAGRAM');
    expect(redDeSegmento('Facebook')).toBe('FACEBOOK');
    expect(redDeSegmento('tiktok')).toBeNull();
    expect(segmentoDeRed('FACEBOOK')).toBe('facebook');
  });
});
