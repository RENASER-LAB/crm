import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { AsistenteIaApi, etiquetaIntencion, trozos } from './asistente-ia';

describe('Asistente IA · utilidades', () => {
  it('parte el texto en trozos y marca los [COMPLETAR …]', () => {
    expect(trozos('Cuesta [COMPLETAR precio] y es el [COMPLETAR fecha].')).toEqual([
      { texto: 'Cuesta ', marcador: false },
      { texto: '[COMPLETAR precio]', marcador: true },
      { texto: ' y es el ', marcador: false },
      { texto: '[COMPLETAR fecha]', marcador: true },
      { texto: '.', marcador: false },
    ]);
    expect(trozos('sin marcas')).toEqual([{ texto: 'sin marcas', marcador: false }]);
    expect(trozos('')).toEqual([]);
  });

  it('cada intención tiene su etiqueta; una desconocida se enseña tal cual', () => {
    expect(etiquetaIntencion('QUIERE_PERSONA')).toBe('Quiere hablar con alguien');
    expect(etiquetaIntencion('NUEVA')).toBe('NUEVA');
  });
});

describe('AsistenteIaApi', () => {
  it('llama a la ruta de solo lectura del resumen', async () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const api = TestBed.inject(AsistenteIaApi);
    const http = TestBed.inject(HttpTestingController);

    const resumen = api.resumir('c1');
    const r1 = http.expectOne('/api/conversaciones/c1/resumen-ia');
    expect(r1.request.method).toBe('POST');
    r1.flush({ resumen: 'x', intencion: 'DUDA', siguientePaso: 'y', borradorRespuesta: null });
    expect((await resumen).intencion).toBe('DUDA');
    http.verify();
  });
});
