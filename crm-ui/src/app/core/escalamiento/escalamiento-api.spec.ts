import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { EscalamientoApi, GuardarEscalamiento, errorDeEscalamiento, validarEscalamiento } from './escalamiento-api';

const BASE: GuardarEscalamiento = {
  activo: false, minutosSiguiente: 5, minutosJefe: 15,
  responsables: [
    { nombre: 'Ana', telefono: '+51911000001', rol: 'RESPONSABLE', activo: true, silencioDesde: null, silencioHasta: null, cuentaId: null },
    { nombre: 'Kelin', telefono: '+51911000002', rol: 'JEFE', activo: true, silencioDesde: '22:00', silencioHasta: '07:00', cuentaId: null },
  ],
};

describe('EscalamientoApi (spec 042, U-01)', () => {
  let api: EscalamientoApi;
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(EscalamientoApi);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('lee la regla de la marca; el teléfono llega enmascarado', async () => {
    const p = api.leer('m1');
    http.expectOne({ method: 'GET', url: '/api/admin/marcas/m1/escalamiento' }).flush({
      activo: true, minutosSiguiente: 5, minutosJefe: 15,
      responsables: [{ id: 'r1', nombre: 'Ana', telefonoEnmascarado: '+51 9** *** 001', rol: 'RESPONSABLE', activo: true, silencioDesde: null, silencioHasta: null, cuentaId: null }],
    });
    const r = await p;
    expect(r.responsables[0].telefonoEnmascarado).toContain('***');
    expect(r.responsables[0]).not.toHaveProperty('telefono');
  });

  it('una marca sin regla trae una por defecto: apagada, 5 y 15 minutos, sin responsables', async () => {
    const p = api.leer('m1');
    http.expectOne('/api/admin/marcas/m1/escalamiento').flush(null);
    expect(await p).toEqual({ activo: false, minutosSiguiente: 5, minutosJefe: 15, responsables: [], plantillas: null });
  });

  it('guarda con PUT y devuelve lo guardado', async () => {
    const p = api.guardar('m1', BASE);
    const r = http.expectOne({ method: 'PUT', url: '/api/admin/marcas/m1/escalamiento' });
    expect(r.request.body.responsables[1].rol).toBe('JEFE');
    r.flush({ ...BASE, responsables: [] });
    expect((await p).minutosJefe).toBe(15);
  });

  it('valida: minutos de 1 a 60, jefe mayor que siguiente, un solo JEFE, teléfono y nombre', () => {
    expect(validarEscalamiento(BASE)).toEqual([]);
    expect(validarEscalamiento({ ...BASE, minutosSiguiente: 0 })).toContain('Los minutos van de 1 a 60.');
    expect(validarEscalamiento({ ...BASE, minutosJefe: 61 })).toContain('Los minutos van de 1 a 60.');
    expect(validarEscalamiento({ ...BASE, minutosSiguiente: 10, minutosJefe: 10 })).toContain('El aviso al jefe debe ir después del aviso al siguiente.');
    const dosJefes = { ...BASE, responsables: BASE.responsables.map((r) => ({ ...r, rol: 'JEFE' as const })) };
    expect(validarEscalamiento(dosJefes)).toContain('Solo puede haber un jefe.');
    const repetido = { ...BASE, responsables: BASE.responsables.map((r) => ({ ...r, telefono: '+51911000001' })) };
    expect(validarEscalamiento(repetido)).toContain('Un teléfono no puede repetirse en la lista.');
    const sinNombre = { ...BASE, responsables: [{ ...BASE.responsables[0], nombre: ' ' }] };
    expect(validarEscalamiento(sinNombre)).toContain('Cada responsable necesita nombre.');
    const mal = { ...BASE, responsables: [{ ...BASE.responsables[0], telefono: '911' }] };
    expect(validarEscalamiento(mal)).toContain('Escribe cada teléfono con código de país, por ejemplo +51 911 000 001.');
  });

  it('un responsable ya guardado sin teléfono nuevo no se vuelve a pedir (conserva el que tiene el CRM)', () => {
    const r = { ...BASE, responsables: [{ id: 'r1', nombre: 'Ana', rol: 'RESPONSABLE' as const, activo: true, silencioDesde: null, silencioHasta: null, cuentaId: null }] };
    expect(validarEscalamiento(r)).toEqual([]);
  });

  it('traduce los fallos del CRM sin mostrar el mensaje crudo', () => {
    const e = (status: number, code?: string) => new HttpErrorResponse({ status, error: code ? { code } : null });
    expect(errorDeEscalamiento(e(403))).toContain('permiso');
    expect(errorDeEscalamiento(e(409))).toContain('Alguien');
    expect(errorDeEscalamiento(e(422, 'telefono_repetido'))).toContain('teléfono');
    expect(errorDeEscalamiento(e(0))).toContain('conexión');
    expect(errorDeEscalamiento(new Error('boom'))).not.toContain('boom');
  });
});
