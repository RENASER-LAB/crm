import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { AdministradoresApi, validarAdministradores } from './administradores-api';

describe('AdministradoresApi (spec 044, U-02)', () => {
  let api: AdministradoresApi;
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(AdministradoresApi);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('lee y guarda; el teléfono ya guardado llega enmascarado', async () => {
    const l = api.leer('g1');
    http.expectOne({ method: 'GET', url: '/api/admin/grupos-whatsapp/g1/administradores' }).flush({
      administradora: { nombre: 'Rosa', telefonoEnmascarado: '+51 9** *** 001', activo: true }, segundoAdministrador: null,
    });
    expect((await l).administradora?.telefonoEnmascarado).toContain('***');
    const g = api.guardar('g1', { administradora: { nombre: 'Rosa', activo: true }, segundoAdministrador: null });
    const r = http.expectOne({ method: 'PUT', url: '/api/admin/grupos-whatsapp/g1/administradores' });
    expect(r.request.body.administradora).toEqual({ nombre: 'Rosa', activo: true });
    r.flush({ administradora: null, segundoAdministrador: null });
    await g;
  });

  it('valida: nombre, teléfono con código de país, y que no sea el mismo teléfono dos veces', () => {
    const ok = { nombre: 'Rosa', telefono: '+51 911 000 001', activo: true };
    expect(validarAdministradores({ administradora: ok, segundoAdministrador: null })).toEqual([]);
    expect(validarAdministradores({ administradora: { ...ok, nombre: ' ' }, segundoAdministrador: null })).toContain('Cada persona necesita su nombre.');
    expect(validarAdministradores({ administradora: { ...ok, telefono: '911' }, segundoAdministrador: null }))
      .toContain('Escribe cada teléfono con código de país, por ejemplo +51 911 000 001.');
    expect(validarAdministradores({ administradora: ok, segundoAdministrador: { ...ok, nombre: 'Luis' } })).toContain('La administradora y el segundo administrador no pueden tener el mismo teléfono.');
    expect(validarAdministradores({ administradora: null, segundoAdministrador: ok })).toContain('Falta la administradora: el segundo administrador es su respaldo.');
    expect(validarAdministradores({ administradora: { nombre: 'Rosa', activo: true }, segundoAdministrador: null })).toEqual([]);
  });
});
