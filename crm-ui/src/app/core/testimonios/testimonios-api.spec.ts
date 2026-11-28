import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { TestimoniosApi, errorDeTestimonio, nombreVisible, validarMinutos } from './testimonios-api';

describe('TestimoniosApi (spec 044, U-04 y U-05)', () => {
  let api: TestimoniosApi;
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(TestimoniosApi);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('lista con los filtros que tienen valor y nada más', async () => {
    const p = api.listar({ marcaId: 'm1', permiso: '', programa: 'Ventas', campanaId: '', estado: '' });
    const r = http.expectOne((x) => x.url === '/api/admin/testimonios');
    expect(r.request.params.get('marcaId')).toBe('m1');
    expect(r.request.params.get('programa')).toBe('Ventas');
    expect(r.request.params.has('permiso')).toBe(false);
    expect(r.request.params.has('estado')).toBe(false);
    r.flush({ puedeVerSinPermiso: false, items: [] });
    expect((await p).puedeVerSinPermiso).toBe(false);
  });

  it('pide el enlace del video, guarda la transcripción con revisión y revoca', async () => {
    const a = api.archivo('t1');
    http.expectOne({ method: 'GET', url: '/api/admin/testimonios/t1/archivo' }).flush({ url: 'https://firmado/x' });
    expect((await a).url).toBe('https://firmado/x');
    const t = api.guardarTranscripcion('t1', 'hola', 2);
    const r = http.expectOne({ method: 'PUT', url: '/api/admin/testimonios/t1/transcripcion' });
    expect(r.request.body).toEqual({ transcripcion: 'hola', expectedRevision: 2 });
    r.flush({ id: 't1' });
    await t;
    const v = api.revocar('t1');
    http.expectOne({ method: 'POST', url: '/api/admin/testimonios/t1/revocar' }).flush({ id: 't1' });
    await v;
  });

  it('los interruptores de la marca', async () => {
    const a = api.pedirTestimonios('m1', true);
    const ra = http.expectOne({ method: 'PUT', url: '/api/admin/marcas/m1/testimonios' });
    expect(ra.request.body).toEqual({ pedirTestimonios: true });
    ra.flush({ pedirTestimonios: true });
    await a;
    const b = api.minutosDelPublicador('m1', 30, 60);
    const rb = http.expectOne({ method: 'PUT', url: '/api/admin/marcas/m1/publicador' });
    expect(rb.request.body).toEqual({ minutosRecordatorio: 30, minutosAviso: 60 });
    rb.flush({ minutosRecordatorio: 30, minutosAviso: 60 });
    await b;
  });

  it('un testimonio anónimo nunca muestra el nombre', () => {
    expect(nombreVisible({ permiso: 'ANONIMO', nombrePublico: 'Ana Pérez' })).toBe('Anónimo');
    expect(nombreVisible({ permiso: 'CON_NOMBRE', nombrePublico: 'Ana Pérez' })).toBe('Ana Pérez');
    expect(nombreVisible({ permiso: 'CON_NOMBRE', nombrePublico: null })).toBe('Sin nombre');
  });

  it('los minutos: de 1 a 240 y el aviso va después del recordatorio', () => {
    expect(validarMinutos(30, 60)).toEqual([]);
    expect(validarMinutos(0, 60)).toContain('Los minutos van de 1 a 240.');
    expect(validarMinutos(30, 30)).toContain('El aviso al jefe debe ir después del recordatorio.');
  });

  it('traduce los fallos', () => {
    const e = (status: number) => new HttpErrorResponse({ status, error: null });
    expect(errorDeTestimonio(e(403))).toContain('permiso');
    expect(errorDeTestimonio(e(409))).toContain('Alguien');
    expect(errorDeTestimonio(new Error('boom'))).not.toContain('boom');
  });
});
