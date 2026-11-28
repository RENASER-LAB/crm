import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import {
  PublicacionAGuardar, PublicacionesApi, diasDeLaSemana, errorDePublicacion, etiquetaDeEstado, lunesDe, redaccionesLimpias, sumarDias, validarPublicacion,
} from './publicaciones-api';

const BASE: PublicacionAGuardar = { grupoId: 'g1', fechaHora: '2026-12-01T09:00', tipo: 'TEXTO', redacciones: ['Hoy es el día'], materialId: null };

describe('PublicacionesApi (spec 044, U-01)', () => {
  let api: PublicacionesApi;
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(PublicacionesApi);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('lista por rango y grupo', async () => {
    const p = api.listar('c1', '2026-11-30', '2026-12-06', 'g1');
    const r = http.expectOne((x) => x.url === '/api/admin/campanas/c1/publicaciones-grupo');
    expect(r.request.params.get('desde')).toBe('2026-11-30');
    expect(r.request.params.get('hasta')).toBe('2026-12-06');
    expect(r.request.params.get('grupoId')).toBe('g1');
    r.flush({ publicadorActivo: false, publicaciones: [] });
    expect((await p).publicadorActivo).toBe(false);
  });

  it('crea con Idempotency-Key y edita con la revisión que se vio', async () => {
    const c = api.crear('c1', BASE, 'k1');
    const rc = http.expectOne({ method: 'POST', url: '/api/admin/campanas/c1/publicaciones-grupo' });
    expect(rc.request.headers.get('Idempotency-Key')).toBe('k1');
    rc.flush({ id: 'p1', revision: 0 });
    await c;
    const e = api.editar('p1', BASE, 3);
    const re = http.expectOne({ method: 'PUT', url: '/api/admin/publicaciones-grupo/p1' });
    expect(re.request.body.expectedRevision).toBe(3);
    re.flush({ id: 'p1', revision: 4 });
    await e;
  });

  it('cancela, duplica y enciende el publicador', async () => {
    const a = api.cancelar('p1', 2);
    http.expectOne((x) => x.method === 'DELETE' && x.url === '/api/admin/publicaciones-grupo/p1' && x.params.get('expectedRevision') === '2').flush(null);
    await a;
    const d = api.duplicar('p1', '2026-12-02T09:00', 'k2');
    const rd = http.expectOne({ method: 'POST', url: '/api/admin/publicaciones-grupo/p1/duplicar' });
    expect(rd.request.body).toEqual({ fechaHora: '2026-12-02T09:00' });
    expect(rd.request.headers.get('Idempotency-Key')).toBe('k2');
    rd.flush({ id: 'p2' });
    await d;
    const pu = api.publicador('c1', true);
    const rp = http.expectOne({ method: 'PUT', url: '/api/admin/campanas/c1/publicador' });
    expect(rp.request.body).toEqual({ activo: true });
    rp.flush({ activo: true });
    await pu;
  });

  it('valida en llano: grupo, día y hora, mensaje, pieza, 1 a 3 redacciones de hasta 1024', () => {
    expect(validarPublicacion(BASE)).toEqual([]);
    expect(validarPublicacion({ ...BASE, grupoId: '' })).toContain('Elige el grupo.');
    expect(validarPublicacion({ ...BASE, fechaHora: '' })).toContain('Elige el día y la hora.');
    expect(validarPublicacion({ ...BASE, redacciones: ['  '] })).toContain('Escribe el mensaje.');
    expect(validarPublicacion({ ...BASE, redacciones: ['a'.repeat(1025)] })).toContain('Cada redacción admite hasta 1024 caracteres.');
    expect(validarPublicacion({ ...BASE, tipo: 'AUDIO' })).toContain('Elige la pieza de la biblioteca.');
    expect(validarPublicacion({ ...BASE, tipo: 'AUDIO', materialId: 'm1' })).toEqual([]);
  });

  it('las redacciones en blanco no se mandan', () => {
    expect(redaccionesLimpias(['a', ' ', 'b '])).toEqual(['a', 'b']);
  });

  it('la semana va de lunes a domingo y no se corre por la zona horaria', () => {
    expect(lunesDe('2026-12-03')).toBe('2026-11-30');
    expect(lunesDe('2026-11-30')).toBe('2026-11-30');
    expect(lunesDe('2026-12-06')).toBe('2026-11-30');
    expect(sumarDias('2026-12-30', 3)).toBe('2027-01-02');
    expect(diasDeLaSemana('2026-11-30')).toEqual(['2026-11-30', '2026-12-01', '2026-12-02', '2026-12-03', '2026-12-04', '2026-12-05', '2026-12-06']);
  });

  it('los estados se dicen en llano', () => {
    expect(etiquetaDeEstado('SIN_ADMIN')).toBe('Sin administradora');
    expect(etiquetaDeEstado('SIN_MARCAR')).toBe('Sin marcar');
  });

  it('traduce los fallos sin mostrar el mensaje crudo', () => {
    const e = (status: number, code?: string) => new HttpErrorResponse({ status, error: code ? { code } : null });
    expect(errorDePublicacion(e(409, 'revision_obsoleta'))).toContain('Alguien');
    expect(errorDePublicacion(e(409, 'publicacion_entregada'))).toContain('cancela');
    expect(errorDePublicacion(e(0))).toContain('conexión');
    expect(errorDePublicacion(new Error('boom'))).not.toContain('boom');
  });
});
