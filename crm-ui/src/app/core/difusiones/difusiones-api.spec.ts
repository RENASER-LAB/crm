import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { DifusionesApi, PedidoDifusion, errorDeDifusion } from './difusiones-api';

const PEDIDO: PedidoDifusion = {
  marcaId: 'm1', cuentaId: 'n1', plantilla: 'promo', idioma: 'es',
  variables: { '1': '{nombre}', '2': 'sábado' }, respaldoNombre: 'amigo',
  fuentes: { listas: ['l1'], inscritosAnteriores: true },
};
const BASE = '/api/admin/difusiones';

describe('DifusionesApi', () => {
  let http: HttpTestingController;
  let api: DifusionesApi;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    api = TestBed.inject(DifusionesApi);
  });
  afterEach(() => http.verify());

  it('importarLista simula: POST multipart con marcaId, nombre y simular=true', async () => {
    const archivo = new File(['x'], 'lista.csv');
    const p = api.importarLista('m1', 'Mi lista', archivo, true);
    const r = http.expectOne((x) => x.url === `${BASE}/listas`);
    expect(r.request.method).toBe('POST');
    expect(r.request.params.get('marcaId')).toBe('m1');
    expect(r.request.params.get('nombre')).toBe('Mi lista');
    expect(r.request.params.get('simular')).toBe('true');
    expect((r.request.body as FormData).get('archivo')).toBe(archivo);
    const informe = { simulacion: true, listaId: null, filas: 1, aceptaron: 1, noAceptaron: 0, duplicados: 0, invalidos: 0, conBaja: 0, detalle: [] };
    r.flush(informe);
    expect(await p).toEqual(informe);
  });

  it('importarLista guarda con simular=false', () => {
    void api.importarLista('m1', 'L', new File(['x'], 'l.xlsx'), false);
    const r = http.expectOne((x) => x.url === `${BASE}/listas`);
    expect(r.request.params.get('simular')).toBe('false');
    r.flush({});
  });

  it('listas pide GET /listas?marcaId=', async () => {
    const p = api.listas('m1');
    const r = http.expectOne((x) => x.url === `${BASE}/listas`);
    expect(r.request.method).toBe('GET');
    expect(r.request.params.get('marcaId')).toBe('m1');
    r.flush([{ id: 'l1', nombre: 'A', archivo: 'a.csv', aceptaron: 3, creadoEn: '2026-12-01T10:00:00Z' }]);
    expect((await p)[0].id).toBe('l1');
  });

  it('plantillas pide GET /plantillas?cuentaId=', async () => {
    const p = api.plantillas('n1');
    const r = http.expectOne((x) => x.url === `${BASE}/plantillas`);
    expect(r.request.params.get('cuentaId')).toBe('n1');
    r.flush([{ nombre: 'promo', idioma: 'es', categoria: 'MARKETING', cuerpo: 'Hola {{1}}', variables: 1, botones: ['Sí'] }]);
    expect((await p)[0].variables).toBe(1);
  });

  it('vistaPrevia manda POST /vista-previa con el pedido', async () => {
    const p = api.vistaPrevia(PEDIDO);
    const r = http.expectOne(`${BASE}/vista-previa`);
    expect(r.request.method).toBe('POST');
    expect(r.request.body).toEqual(PEDIDO);
    const cuerpo = { publico: 5, fuera: { baja: 1, postulante: 0, noAcepto: 2, repetidos: 0 }, ejemplo: 'Hola Ana' };
    r.flush(cuerpo);
    expect(await p).toEqual(cuerpo);
  });

  it('confirmar manda POST con Idempotency-Key', async () => {
    const p = api.confirmar(PEDIDO, 'clave-1');
    const r = http.expectOne(BASE);
    expect(r.request.method).toBe('POST');
    expect(r.request.headers.get('Idempotency-Key')).toBe('clave-1');
    expect(r.request.body).toEqual(PEDIDO);
    r.flush({ id: 'd1', publico: 5 });
    expect(await p).toEqual({ id: 'd1', publico: 5 });
  });

  it('listar pide GET /?marcaId= y consultar GET /{id} (escapado)', async () => {
    const p = api.listar('m1');
    const r = http.expectOne((x) => x.url === BASE);
    expect(r.request.params.get('marcaId')).toBe('m1');
    r.flush([]);
    expect(await p).toEqual([]);
    void api.consultar('a/b').catch(() => undefined);
    http.expectOne(`${BASE}/a%2Fb`).flush({});
  });

  it('errorDeDifusion usa el mensaje del cuerpo y, si no hay, uno general', () => {
    const e = new HttpErrorResponse({ status: 422, error: { code: 'x', message: 'Falta la plantilla en la cuenta' } });
    expect(errorDeDifusion(e)).toBe('Falta la plantilla en la cuenta');
    expect(errorDeDifusion(new Error('z'), 'Nada')).toBe('Nada');
  });
});
