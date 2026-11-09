import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { PATRON_UUID_V7 } from '../../shared/id';
import { NumerosApi, etiquetaNumero, falloNumero, numeroLegible } from './numeros-api';

const BASE = '/api/admin/numeros-whatsapp';

describe('NumerosApi · /api/admin/numeros-whatsapp (spec 025)', () => {
  let api: NumerosApi;
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(NumerosApi);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('lista y lee la configuración del registro integrado', async () => {
    const lista = api.listar();
    http.expectOne({ method: 'GET', url: BASE }).flush([]);
    expect(await lista).toEqual([]);
    const cfg = api.registroIntegrado();
    http.expectOne(`${BASE}/registro-integrado`).flush({ habilitado: false });
    expect((await cfg).habilitado).toBe(false);
  });

  it('conectar manda Idempotency-Key (UUIDv7) y reintentar con la misma clave la repite', async () => {
    const a = api.conectar({ code: 'abcdefgh', wabaId: '123456' });
    const r1 = http.expectOne(`${BASE}/conectar`);
    expect(r1.request.headers.get('Idempotency-Key')).toMatch(PATRON_UUID_V7);
    expect(r1.request.body).toEqual({ code: 'abcdefgh', wabaId: '123456' });
    r1.flush({ id: 'n1' }, { status: 201, statusText: 'Created' });
    await a;

    const b = api.conectar({ code: 'abcdefgh', wabaId: '123456' }, 'clave-fija');
    const r2 = http.expectOne(`${BASE}/conectar`);
    expect(r2.request.headers.get('Idempotency-Key')).toBe('clave-fija');
    r2.flush({ id: 'n1' });
    await b;
  });

  it('actualizar manda If-Match con la revisión y PATCH al id', async () => {
    const p = api.actualizar('n1', 7, { estado: 'PAUSADO' });
    const req = http.expectOne(`${BASE}/n1`);
    expect(req.request.method).toBe('PATCH');
    expect(req.request.headers.get('If-Match')).toBe('7');
    expect(req.request.body).toEqual({ estado: 'PAUSADO' });
    req.flush({ id: 'n1' });
    await p;
  });

  it('comprobar es POST al id', async () => {
    const p = api.comprobar('n1');
    const req = http.expectOne(`${BASE}/n1/comprobar`);
    expect(req.request.method).toBe('POST');
    req.flush({ listo: true, puntos: [] });
    expect((await p).listo).toBe(true);
  });
});

describe('formato y errores de los números', () => {
  it('da forma al número de Perú y a los de otro país', () => {
    expect(numeroLegible('51969485100')).toBe('+51 969 485 100');
    expect(numeroLegible('14155550123')).toBe('+14155550123');
    expect(numeroLegible(null)).toBe('Sin número visible');
    expect(etiquetaNumero({ nombre: 'Kelin Merma', numeroVisible: '51969485100' })).toBe('Kelin Merma · +51 969 485 100');
    expect(etiquetaNumero({ nombre: null, numeroVisible: '51969485100' })).toBe('+51 969 485 100');
  });

  it('traduce los códigos del CRM y no deja pasar el mensaje crudo', () => {
    const rev = falloNumero(
      new HttpErrorResponse({ status: 409, error: { code: 'revision_desactualizada', message: 'SQL interno' } }),
      'x',
    );
    expect(rev.revisionVieja).toBe(true);
    expect(rev.message).toContain('Alguien más cambió');
    expect(rev.message).not.toContain('SQL');
    expect(falloNumero(new HttpErrorResponse({ status: 422, error: { code: 'marca_sin_guia' } }), 'x').message).toContain('guía');
    expect(falloNumero(new HttpErrorResponse({ status: 503 }), 'x').message).toContain('bot no responde');
    expect(falloNumero(new HttpErrorResponse({ status: 0 }), 'x').message).toContain('conexión');
    expect(falloNumero(new HttpErrorResponse({ status: 500 }), 'por defecto').message).toBe('por defecto');
  });
});
