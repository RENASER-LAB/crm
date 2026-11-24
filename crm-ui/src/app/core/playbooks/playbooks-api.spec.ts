import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { PlaybooksApi } from './playbooks-api';

describe('PlaybooksApi', () => {
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('lista los playbooks en /api/admin/playbooks y acepta las variables como texto o como objeto', async () => {
    const p = TestBed.inject(PlaybooksApi).listar();
    http.expectOne({ method: 'GET', url: '/api/admin/playbooks' }).flush([
      { tipo: 'EVENTO_GRATUITO', nombre: 'Evento gratuito', disponible: true, modeloId: 'm1', variables: ['fecha', { clave: 'precio', nombre: 'Precio' }] },
      { tipo: 'RETIRO', nombre: 'Retiro', disponible: false, modeloId: null },
    ]);
    const lista = await p;
    expect(lista[0].variables).toEqual([{ clave: 'fecha' }, { clave: 'precio', nombre: 'Precio' }]);
    expect(lista[1]).toMatchObject({ disponible: false, modeloId: null, variables: [] });
  });
});
