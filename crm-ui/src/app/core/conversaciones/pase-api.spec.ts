import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { MOTIVOS_PASE, PaseApi, estadoDeAlerta, minutosEsperando, textoDeMotivo } from './pase-api';

describe('PaseApi (spec 042, U-01)', () => {
  let api: PaseApi;
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    api = TestBed.inject(PaseApi);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('lee el pase de una conversación por el proxy de la bandeja', async () => {
    const p = api.leer('c1');
    http.expectOne({ method: 'GET', url: '/api/bandeja/conversaciones/c1/pase' }).flush({
      motivo: 'captura_pago', motivo_texto: 'Mandó una captura de pago', resumen: ['a', 'b', 'c'],
      abierto_en: '2026-11-26T10:00:00Z', estado: 'ABIERTO', alertas: [],
    });
    const pase = await p;
    expect(pase?.resumen).toHaveLength(3);
    expect(pase?.estado).toBe('ABIERTO');
  });

  it('una conversación sin pase (404 o cuerpo vacío) es null, no un error', async () => {
    const a = api.leer('c1');
    http.expectOne('/api/bandeja/conversaciones/c1/pase').flush({}, { status: 404, statusText: 'No' });
    expect(await a).toBeNull();
    const b = api.leer('c2');
    http.expectOne('/api/bandeja/conversaciones/c2/pase').flush(null);
    expect(await b).toBeNull();
  });

  it('otros fallos sí se propagan', async () => {
    const p = api.leer('c1');
    http.expectOne('/api/bandeja/conversaciones/c1/pase').flush({}, { status: 503, statusText: 'Caído' });
    await expect(p).rejects.toBeInstanceOf(HttpErrorResponse);
  });

  it('dice el motivo en español: el que manda el bot, o uno de la tabla, o uno neutro', () => {
    expect(textoDeMotivo({ motivo: 'x', motivo_texto: 'Texto del bot' })).toBe('Texto del bot');
    expect(textoDeMotivo({ motivo: 'captura_pago' })).toBe(MOTIVOS_PASE['captura_pago']);
    expect(textoDeMotivo({ motivo: 'inventado' })).toBe('Necesita a una persona');
    expect(textoDeMotivo({ motivo: 'invitacion_ex' })).toBe('Respondió a la invitación a postular');
  });

  it('cuenta los minutos de espera sin bajar de 0', () => {
    const ahora = Date.parse('2026-11-26T10:07:30Z');
    expect(minutosEsperando('2026-11-26T10:00:00Z', ahora)).toBe(7);
    expect(minutosEsperando('2026-11-26T10:30:00Z', ahora)).toBe(0);
  });

  it('traduce el estado de cada alerta', () => {
    expect(estadoDeAlerta({ nivel: 1, responsable: 'Ana', estado: 'ENVIADA', motivo: null, enviada_en: null })).toBe('Enviada');
    expect(estadoDeAlerta({ nivel: 2, responsable: null, estado: 'OMITIDA', motivo: 'sin_siguiente', enviada_en: null })).toBe('Omitida: no hay siguiente responsable');
    expect(estadoDeAlerta({ nivel: 2, responsable: null, estado: 'OMITIDA', motivo: 'plantilla_no_aprobada', enviada_en: null })).toBe('Omitida: la plantilla no está aprobada');
    expect(estadoDeAlerta({ nivel: 3, responsable: 'Kelin', estado: 'PROGRAMADA', motivo: null, enviada_en: null })).toBe('Programada');
    expect(estadoDeAlerta({ nivel: 3, responsable: 'Kelin', estado: 'FALLIDA', motivo: null, enviada_en: null })).toBe('No salió');
  });
});
