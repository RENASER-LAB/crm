import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { PanelApi, PanelCanales, etiquetaEstadoCanal } from './panel.service';

describe('PanelApi', () => {
  let backend: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    backend = TestBed.inject(HttpTestingController);
  });

  afterEach(() => backend.verify());

  it('pide los canales a /api/admin/panel/canales', async () => {
    const respuesta: PanelCanales = {
      canales: [
        { canal: 'WHATSAPP', estado: 'PRUEBA' },
        { canal: 'FACEBOOK', estado: 'PROXIMAMENTE' },
      ],
    };
    const promesa = TestBed.inject(PanelApi).canales();
    const peticion = backend.expectOne('/api/admin/panel/canales');
    expect(peticion.request.method).toBe('GET');
    peticion.flush(respuesta);
    expect(await promesa).toEqual(respuesta);
  });

  it('pide los indicadores del periodo, la semana si no se dice', async () => {
    const api = TestBed.inject(PanelApi);
    const semana = api.indicadores();
    backend.expectOne((r) => r.url === '/api/admin/panel/indicadores' && r.params.get('periodo') === 'SEMANA')
      .flush({ desde: '2026-09-26', hasta: '2026-10-02', indicadores: [] });
    expect((await semana).desde).toBe('2026-09-26');

    const mes = api.indicadores('MES');
    backend.expectOne((r) => r.url === '/api/admin/panel/indicadores' && r.params.get('periodo') === 'MES')
      .flush({ desde: '2026-09-03', hasta: '2026-10-02', indicadores: [] });
    expect((await mes).desde).toBe('2026-09-03');
  });

  it('si falla, la promesa se rechaza para que el bloque avise en su sitio', async () => {
    const promesa = TestBed.inject(PanelApi).canales();
    backend.expectOne('/api/admin/panel/canales').flush('caído', { status: 503, statusText: 'Service Unavailable' });
    await expect(promesa).rejects.toBeTruthy();
  });
});

describe('etiquetaEstadoCanal', () => {
  it('dice cada estado como lo lee una persona', () => {
    expect(etiquetaEstadoCanal('CONECTADO')).toBe('Conectado');
    expect(etiquetaEstadoCanal('PRUEBA')).toBe('En prueba');
    expect(etiquetaEstadoCanal('SIN_CONECTAR')).toBe('Sin conectar');
    expect(etiquetaEstadoCanal('PROXIMAMENTE')).toBe('Próximamente');
  });
});
