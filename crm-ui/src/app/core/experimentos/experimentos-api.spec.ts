import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { ExperimentosApi, textoDelVeredicto } from './experimentos-api';

describe('ExperimentosApi (spec 043, U-01)', () => {
  let api: ExperimentosApi;
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(ExperimentosApi);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('lista los experimentos de una marca', async () => {
    const p = api.listar('m1');
    const r = http.expectOne((q) => q.url === '/api/admin/experimentos' && q.params.get('marcaId') === 'm1');
    r.flush({ items: [{ id: 'e1' }] });
    expect((await p).map((e) => e.id)).toEqual(['e1']);
  });

  it('sin marca no manda el parámetro', async () => {
    const p = api.listar();
    http.expectOne((q) => q.url === '/api/admin/experimentos' && !q.params.has('marcaId')).flush({ items: [] });
    expect(await p).toEqual([]);
  });

  it('el veredicto se dice en llano', () => {
    expect(textoDelVeredicto({ estado: 'EN_CURSO', ganadora: null, faltan: 1 })).toBe('Faltan 1 envío por variante para decidir.');
    expect(textoDelVeredicto({ estado: 'EN_CURSO', ganadora: null, faltan: 40 })).toBe('Faltan 40 envíos por variante para decidir.');
    expect(textoDelVeredicto({ estado: 'GANADORA', ganadora: 'B', faltan: 0 })).toBe('Gana la variante B.');
    expect(textoDelVeredicto({ estado: 'SIN_DIFERENCIA', ganadora: null, faltan: 0 })).toContain('Sin diferencia clara');
  });
});
