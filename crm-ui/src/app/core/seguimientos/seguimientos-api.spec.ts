import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { nuevoId } from './id-provisional';
import {
  CONSOLA,
  Seguimiento,
  SeguimientosApi,
  accionesDisponibles,
  construirCambio,
  errorSeguimiento,
  esIncierto,
  estaVencido,
  instanteFuturo,
  mananaALas9,
  responsableLegible,
} from './seguimientos-api';

/** Casos portados de `conversation-ui/src/app/seguimiento/reglas.spec.ts` (spec 011, research R1). */
describe('Reglas de seguimiento', () => {
  const ahora = Date.parse('2026-10-02T12:00:00Z');
  const s: Seguimiento = {
    id: 't', source_operation_id: 's', conversation_id: 'c', responsable: null,
    vencimiento: '2026-10-03T12:00:00+00:00', evidencia: 'Llamar', estado: 'PENDIENTE', revision: 3,
  };

  it('ofrece solo acciones que el bot acepta', () => {
    expect(accionesDisponibles(s)).toEqual(['TOMAR', 'CAMBIAR_FECHA', 'CANCELAR']);
    expect(accionesDisponibles({ ...s, estado: 'ASIGNADA', responsable: CONSOLA }))
      .toEqual(['HECHO', 'SOLTAR', 'CAMBIAR_FECHA', 'CANCELAR']);
    // De otra persona: se puede tomar, pero no marcarlo como hecho (el bot exige ser el responsable).
    expect(accionesDisponibles({ ...s, estado: 'ASIGNADA', responsable: '0199a5c4-1234-7abc-8def-0123456789ab' }))
      .toEqual(['TOMAR', 'SOLTAR', 'CAMBIAR_FECHA', 'CANCELAR']);
    expect(accionesDisponibles({ ...s, estado: 'RESUELTA' })).toEqual([]);
    expect(accionesDisponibles({ ...s, estado: 'CANCELADA' })).toEqual([]);
  });

  it('envía la revisión vista y no cambia responsable ni vencimiento al cerrar', () => {
    const asignado = { ...s, estado: 'ASIGNADA' as const, responsable: CONSOLA };
    expect(construirCambio(s, 'TOMAR')).toEqual({ expected_revision: 3, estado: 'ASIGNADA', responsable: CONSOLA, vencimiento: s.vencimiento });
    expect(construirCambio(asignado, 'HECHO')).toEqual({ expected_revision: 3, estado: 'RESUELTA', responsable: CONSOLA, vencimiento: s.vencimiento });
    const ajeno = { ...asignado, responsable: 'otro-id' };
    expect(construirCambio(ajeno, 'CANCELAR').responsable).toBe('otro-id');
    expect(construirCambio(asignado, 'SOLTAR')).toMatchObject({ estado: 'PENDIENTE', responsable: null });
    expect(construirCambio(asignado, 'CAMBIAR_FECHA', '2026-10-09T15:00:00.000Z'))
      .toMatchObject({ estado: 'ASIGNADA', responsable: CONSOLA, vencimiento: '2026-10-09T15:00:00.000Z' });
  });

  it('marca vencidos solo los abiertos', () => {
    expect(estaVencido({ ...s, vencimiento: '2026-10-02T11:00:00Z' }, ahora)).toBe(true);
    expect(estaVencido({ ...s, vencimiento: '2026-10-02T11:00:00Z', estado: 'RESUELTA' }, ahora)).toBe(false);
    expect(estaVencido({ ...s, vencimiento: '2026-10-02T11:00:00Z', estado: 'CANCELADA' }, ahora)).toBe(false);
    expect(estaVencido(s, ahora)).toBe(false);
  });

  it('acepta solo fechas futuras', () => {
    expect(instanteFuturo('', ahora)).toBeNull();
    expect(instanteFuturo('2020-01-01T10:00', ahora)).toBeNull();
    expect(instanteFuturo('2099-01-01T10:00', ahora)).toMatch(/^2099-01-01T/);
    expect(mananaALas9(new Date(2026, 9, 2, 22, 30))).toBe('2026-10-03T09:00');
  });

  it('nombra al responsable sin exponer ids', () => {
    expect(responsableLegible(s)).toBe('Sin responsable');
    expect(responsableLegible({ ...s, responsable: CONSOLA })).toBe('Consola del equipo');
    expect(responsableLegible({ ...s, responsable: '0199a5c4-1234-7abc-8def-0123456789ab' })).toBe('Otra persona');
  });

  it('explica el conflicto de revisión, los rechazos y la caída del bot en llano', () => {
    const error = (status: number, code?: string) => new HttpErrorResponse({ status, error: code ? { code, message: 'x' } : null });
    expect(errorSeguimiento(error(409, 'revision_obsoleta'))).toContain('Otra persona cambió');
    expect(errorSeguimiento(error(409, 'sujeto_suprimido'))).toContain('no recibir más mensajes');
    expect(errorSeguimiento(error(403, 'responsable_ajeno'))).toContain('Lo atiendo yo');
    expect(errorSeguimiento(error(503, 'bandeja_no_disponible'))).toContain('Sin conexión con el bot');
    expect(errorSeguimiento(error(502, 'bandeja_credencial'))).toContain('clave del CRM');
  });

  it('solo es incierto lo que pudo haber llegado', () => {
    expect(esIncierto(new HttpErrorResponse({ status: 0 }))).toBe(true);
    expect(esIncierto(new HttpErrorResponse({ status: 503, error: { code: 'bandeja_no_disponible' } }))).toBe(true);
    expect(esIncierto(new HttpErrorResponse({ status: 502, error: { code: 'bandeja_credencial' } }))).toBe(false);
    expect(esIncierto(new HttpErrorResponse({ status: 409 }))).toBe(false);
  });

  it('genera UUIDv7 ordenados en el tiempo', () => {
    const a = nuevoId(Date.parse('2026-10-14T10:00:00Z'));
    const b = nuevoId(Date.parse('2026-10-14T10:00:01Z'));
    expect(a).toMatch(/^[0-9a-f]{8}-[0-9a-f]{4}-7[0-9a-f]{3}-[89ab][0-9a-f]{3}-[0-9a-f]{12}$/);
    expect(a < b).toBe(true);
  });
});

describe('SeguimientosApi', () => {
  let http: HttpTestingController;
  let api: SeguimientosApi;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    api = TestBed.inject(SeguimientosApi);
  });

  afterEach(() => http.verify());

  it('lista por contacto y solo lo abierto, por el proxy del CRM', async () => {
    const pagina = api.listar({ contacto: 'k1', abiertos: true });
    const req = http.expectOne((r) => r.url === '/api/bandeja/seguimientos');
    expect(req.request.params.get('contacto')).toBe('k1');
    expect(req.request.params.get('abiertos')).toBe('true');
    expect(req.request.params.has('account_id')).toBe(false);
    req.flush({ items: [{ id: 't1' }], next_cursor: 'c2' });
    expect(await pagina).toEqual({ items: [{ id: 't1' }], next_cursor: 'c2' });
  });

  it('una respuesta sin items se lee como lista vacía', async () => {
    const pagina = api.listar({ contacto: 'k1' });
    http.expectOne((r) => r.url === '/api/bandeja/seguimientos').flush({});
    expect(await pagina).toEqual({ items: [], next_cursor: null });
  });

  it('crea y cambia con la clave de idempotencia en la cabecera', async () => {
    const cuerpo = { source_operation_id: 'o', conversation_id: 'c', responsable: CONSOLA, vencimiento: 'v', evidencia: 'e' } as const;
    const creado = api.crear(cuerpo, 'clave-1');
    const post = http.expectOne('/api/bandeja/seguimientos');
    expect(post.request.method).toBe('POST');
    expect(post.request.headers.get('Idempotency-Key')).toBe('clave-1');
    expect(post.request.body).toEqual(cuerpo);
    post.flush({ id: 't1' }, { status: 202, statusText: 'Accepted' });
    expect((await creado).id).toBe('t1');

    const cambio = { expected_revision: 2, responsable: null, estado: 'PENDIENTE' as const, vencimiento: 'v' };
    const cambiado = api.cambiar('t1', cambio, 'clave-2');
    const patch = http.expectOne('/api/bandeja/seguimientos/t1');
    expect(patch.request.method).toBe('PATCH');
    expect(patch.request.headers.get('Idempotency-Key')).toBe('clave-2');
    expect(patch.request.body).toEqual(cambio);
    patch.flush({ id: 't1', revision: 3 });
    expect((await cambiado).revision).toBe(3);
  });

  it('encuentra la conversación del teléfono sin el «+» y exige que coincida entero', async () => {
    const encontrada = api.conversacionDe('+51 911 000 001');
    const req = http.expectOne((r) => r.url === '/api/bandeja/conversaciones');
    expect(req.request.params.get('search')).toBe('51911000001');
    req.flush({ items: [
      { conversation_id: 'otra', interlocutor: '519110000012', state: 'AUTOMATICA', revision: 1 },
      { conversation_id: 'c1', interlocutor: '51911000001', state: 'AUTOMATICA', revision: 1 },
    ] });
    expect((await encontrada)?.conversation_id).toBe('c1');

    const ninguna = api.conversacionDe('+51911000009');
    http.expectOne((r) => r.url === '/api/bandeja/conversaciones').flush({ items: [] });
    expect(await ninguna).toBeNull();
  });
});
