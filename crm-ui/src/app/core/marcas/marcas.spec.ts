import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { MarcasApi, avisoDePermisos, errorDeLogo, estadoConProblema, etiquetaEstado, etiquetaTipo, mensajeDeError } from './marcas';

describe('MarcasApi', () => {
  let api: MarcasApi;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(MarcasApi);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('crea, edita, archiva y restaura por sus rutas', async () => {
    const a = api.crear({ nombre: 'X' });
    const r = http.expectOne('/api/admin/marcas');
    expect(r.request.method).toBe('POST');
    r.flush({ id: 'm1' });
    await a;

    const b = api.editar('m1', { nombre: 'Y', iniciales: 'Y', color: '#112233' });
    const e = http.expectOne('/api/admin/marcas/m1');
    expect(e.request.method).toBe('PUT');
    e.flush({ id: 'm1' });
    await b;

    const c = api.archivar('m1');
    http.expectOne('/api/admin/marcas/m1/archivar').flush({ id: 'm1' });
    await c;
    const d = api.restaurar('m1');
    http.expectOne('/api/admin/marcas/m1/restaurar').flush({ id: 'm1' });
    await d;
  });

  it('asigna con marcaId nulo para dejar la cuenta sin asignar', async () => {
    const p = api.asignar('whatsapp', 'c1', null);
    const r = http.expectOne('/api/admin/cuentas-meta/whatsapp/c1/marca');
    expect(r.request.body).toEqual({ marcaId: null });
    r.flush(null, { status: 204, statusText: 'No Content' });
    await p;
  });
});

describe('logo de la marca (spec 038)', () => {
  let api: MarcasApi;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(MarcasApi);
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  it('sube el archivo en el campo «archivo», lo quita y arma la dirección', async () => {
    const archivo = new File([new Uint8Array(4)], 'logo.png', { type: 'image/png' });
    const p = api.subirLogo('m1', archivo);
    const r = http.expectOne('/api/admin/marcas/m1/logo');
    expect(r.request.method).toBe('POST');
    expect((r.request.body as FormData).get('archivo')).toBeInstanceOf(File);
    r.flush({ id: 'm1', tieneLogo: true });
    expect((await p).tieneLogo).toBe(true);

    const q = api.quitarLogo('m1');
    const d = http.expectOne('/api/admin/marcas/m1/logo');
    expect(d.request.method).toBe('DELETE');
    d.flush(null, { status: 204, statusText: 'No Content' });
    await q;

    expect(api.urlLogo('m1')).toBe('/api/admin/marcas/m1/logo');
    expect(api.urlLogo('m1', 3)).toBe('/api/admin/marcas/m1/logo?v=3');
  });

  it('la voz viaja en el cuerpo al crear y editar', async () => {
    const a = api.editar('m1', { nombre: 'Y', voz: 'Cercana' });
    const r = http.expectOne('/api/admin/marcas/m1');
    expect(r.request.body.voz).toBe('Cercana');
    r.flush({ id: 'm1' });
    await a;
  });

  it('rechaza antes de subir lo que no es PNG o JPG, o pesa más de 5 MB', () => {
    expect(errorDeLogo({ type: 'image/png', size: 100 })).toBeNull();
    expect(errorDeLogo({ type: 'image/jpeg', size: 100 })).toBeNull();
    expect(errorDeLogo({ type: 'text/html', size: 100 })).toContain('PNG o JPG');
    expect(errorDeLogo({ type: 'image/png', size: 6 * 1024 * 1024 })).toContain('5 MB');
  });

  it('traduce archivo_invalido y marca_archivada', () => {
    expect(mensajeDeError(new HttpErrorResponse({ status: 400, error: { code: 'archivo_invalido', message: 'crudo' } }))).toContain('PNG o JPG');
    expect(mensajeDeError(new HttpErrorResponse({ status: 409, error: { code: 'marca_archivada' } }))).toContain('archivada');
  });
});

describe('textos de marcas y cuentas', () => {
  it('etiquetas en español de Perú', () => {
    expect(etiquetaTipo('anuncios')).toBe('Cuenta de anuncios');
    expect(etiquetaEstado('REQUIERE_RECONEXION')).toBe('Por reconectar');
    expect(etiquetaEstado('SIN_ACCESO')).toBe('Sin acceso');
    expect(estadoConProblema('SIN_ACCESO')).toBe(true);
    expect(estadoConProblema('ACTIVA')).toBe(false);
  });

  it('el aviso de permisos nombra cada permiso y la salida manual', () => {
    expect(avisoDePermisos([])).toBeNull();
    expect(avisoDePermisos(['ads_read'])).toContain('Falta el permiso ads_read');
    const varios = avisoDePermisos(['ads_read', 'instagram_basic']) ?? '';
    expect(varios).toContain('Faltan los permisos');
    expect(varios).toContain('instagram_basic');
    expect(varios).toContain('Pídelos');
  });

  it('el mensaje de error usa el del CRM y, si no hay, uno general', () => {
    const rechazo = new HttpErrorResponse({ status: 409, error: { code: 'x', message: 'Ya hay una marca.' } });
    expect(mensajeDeError(rechazo)).toBe('Ya hay una marca.');
    expect(mensajeDeError(new HttpErrorResponse({ status: 500 }))).toContain('No se pudo completar');
    expect(mensajeDeError(new HttpErrorResponse({ status: 404 }))).toContain('no están encendidas');
  });
});
