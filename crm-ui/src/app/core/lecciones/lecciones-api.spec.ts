import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { LeccionAGuardar, LeccionesApi, errorDeLeccion, validarLeccion } from './lecciones-api';

const BASE: LeccionAGuardar = {
  orden: 1, dia: 0, hora: '09:00', tipo: 'LECCION', titulo: 'Clase 1', redacciones: ['Hoy vemos precios'],
  pregunta: '¿Qué precio cobras hoy?', materialId: null, plantillaRespaldo: null,
};

describe('LeccionesApi (spec 044, U-03)', () => {
  let api: LeccionesApi;
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(LeccionesApi);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('lista, crea con clave, edita con revisión, borra y enciende', async () => {
    const l = api.listar('c1');
    http.expectOne({ method: 'GET', url: '/api/admin/campanas/c1/lecciones' }).flush({ activas: false, lecciones: [] });
    expect((await l).activas).toBe(false);
    const c = api.crear('c1', BASE, 'k1');
    const rc = http.expectOne({ method: 'POST', url: '/api/admin/campanas/c1/lecciones' });
    expect(rc.request.headers.get('Idempotency-Key')).toBe('k1');
    rc.flush({ id: 'l1' });
    await c;
    const e = api.editar('c1', 'l1', BASE, 2);
    const re = http.expectOne({ method: 'PUT', url: '/api/admin/campanas/c1/lecciones/l1' });
    expect(re.request.body.expectedRevision).toBe(2);
    re.flush({ id: 'l1' });
    await e;
    const b = api.borrar('c1', 'l1');
    http.expectOne({ method: 'DELETE', url: '/api/admin/campanas/c1/lecciones/l1' }).flush(null);
    await b;
    const a = api.activar('c1', true);
    const ra = http.expectOne({ method: 'PUT', url: '/api/admin/campanas/c1/lecciones/activas' });
    expect(ra.request.body).toEqual({ activas: true });
    ra.flush({ activas: true });
    await a;
  });

  it('una lección sin pregunta no se guarda y se dice por qué', () => {
    expect(validarLeccion(BASE)).toEqual([]);
    expect(validarLeccion({ ...BASE, pregunta: '' })).toContain('Escribe la pregunta de cierre: es lo que hace que la persona responda.');
    expect(validarLeccion({ ...BASE, pregunta: 'Cuéntame' })).toContain('La pregunta debe terminar en «?».');
    expect(validarLeccion({ ...BASE, pregunta: '¿' + 'a'.repeat(200) + '?' })).toContain('La pregunta admite hasta 200 caracteres.');
  });

  it('el pedido de resumen no pide pregunta aparte: su texto ya es la pregunta', () => {
    expect(validarLeccion({ ...BASE, tipo: 'PEDIDO_RESUMEN', pregunta: '' })).toEqual([]);
  });

  it('valida orden de 1 a 30, día, hora, título y texto', () => {
    expect(validarLeccion({ ...BASE, orden: 0 })).toContain('El orden va de 1 a 30.');
    expect(validarLeccion({ ...BASE, orden: 31 })).toContain('El orden va de 1 a 30.');
    expect(validarLeccion({ ...BASE, dia: -1 })).toContain('El día no puede ser negativo.');
    expect(validarLeccion({ ...BASE, hora: '' })).toContain('Elige la hora.');
    expect(validarLeccion({ ...BASE, titulo: ' ' })).toContain('Ponle un título.');
    expect(validarLeccion({ ...BASE, redacciones: [' '] })).toContain('Escribe el texto de la lección.');
  });

  it('traduce los fallos', () => {
    const e = (status: number, code?: string) => new HttpErrorResponse({ status, error: code ? { code } : null });
    expect(errorDeLeccion(e(409, 'orden_repetido'))).toContain('orden');
    expect(errorDeLeccion(e(409))).toContain('Alguien');
    expect(errorDeLeccion(new Error('boom'))).not.toContain('boom');
  });
});
