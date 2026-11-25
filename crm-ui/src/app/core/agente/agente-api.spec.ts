import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { AgenteApi, leerErrorAgente } from './agente-api';
import { DocumentoNuevo } from './agente-modelos';

const DOC: DocumentoNuevo = { tipo: 'CEREBRO', titulo: 'T', texto: 'x', palabras: ['a'], siempre: false, activo: true };

describe('AgenteApi (spec 041, U-01)', () => {
  let api: AgenteApi;
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(AgenteApi);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('lee y guarda las instrucciones con la versión base', async () => {
    const p = api.instrucciones('m1');
    http.expectOne({ method: 'GET', url: '/api/admin/marcas/m1/agente' }).flush({ version: 2, instrucciones: 'a', textos: {}, versiones: [] });
    expect((await p).version).toBe(2);
    const g = api.guardar('m1', { instrucciones: 'b', textos: {}, versionBase: 2 });
    const r = http.expectOne({ method: 'PUT', url: '/api/admin/marcas/m1/agente' });
    expect(r.request.body.versionBase).toBe(2);
    r.flush({ version: 3, instrucciones: 'b', textos: {}, versiones: [] });
    expect((await g).version).toBe(3);
  });

  it('restaura una versión por su número', async () => {
    const p = api.restaurar('m1', 1);
    http.expectOne({ method: 'POST', url: '/api/admin/marcas/m1/agente/versiones/1/restaurar' }).flush({ version: 4, instrucciones: '', textos: {}, versiones: [] });
    expect((await p).version).toBe(4);
  });

  it('documentos: lista, crea con Idempotency-Key, cambia con la revisión y quita', async () => {
    const l = api.documentos('m1');
    http.expectOne({ method: 'GET', url: '/api/admin/marcas/m1/documentos' }).flush({ items: [{ ...DOC, id: 'd1', revision: 1 }], total: 1 });
    expect((await l).map((d) => d.id)).toEqual(['d1']);
    const c = api.crearDocumento('m1', DOC, 'k1');
    const rc = http.expectOne({ method: 'POST', url: '/api/admin/marcas/m1/documentos' });
    expect(rc.request.headers.get('Idempotency-Key')).toBe('k1');
    rc.flush({ ...DOC, id: 'd1', revision: 1 });
    await c;
    const u = api.cambiarDocumento('m1', 'd1', DOC, 1);
    const ru = http.expectOne({ method: 'PUT', url: '/api/admin/marcas/m1/documentos/d1' });
    expect(ru.request.body.revision).toBe(1);
    ru.flush({ ...DOC, id: 'd1', revision: 2 });
    await u;
    const q = api.quitarDocumento('m1', 'd1');
    http.expectOne({ method: 'DELETE', url: '/api/admin/marcas/m1/documentos/d1' }).flush(null);
    await q;
  });

  it('pide el estado del agente', async () => {
    const p = api.estado();
    http.expectOne({ method: 'GET', url: '/api/admin/agente/estado' }).flush({ listo: false });
    expect((await p).listo).toBe(false);
  });

  it('traduce los errores a texto en llano y detecta el 409', () => {
    const c = leerErrorAgente(new HttpErrorResponse({ status: 409, error: { code: 'version_desactualizada', message: 'SQL…' } }));
    expect(c.conflicto).toBe(true);
    expect(c.message).toContain('Alguien guardó otra versión');
    expect(c.message).not.toContain('SQL');
    expect(leerErrorAgente(new HttpErrorResponse({ status: 403 })).message).toContain('permiso');
    expect(leerErrorAgente(new HttpErrorResponse({ status: 0 })).message).toContain('conexión');
    expect(leerErrorAgente(new HttpErrorResponse({ status: 500 }), 'Falló.').message).toBe('Falló.');
  });
});
