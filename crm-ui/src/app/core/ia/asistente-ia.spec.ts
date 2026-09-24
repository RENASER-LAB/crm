import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { respuestaVacia } from '../bot/respuestas-bot';
import {
  AsistenteIaApi,
  aplicarRedaccion,
  erroresDeMarcadores,
  etiquetaIntencion,
  marcadores,
  trozos,
} from './asistente-ia';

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

  it('lista los marcadores sin repetir', () => {
    expect(marcadores('[COMPLETAR precio] y [COMPLETAR precio] y [COMPLETAR hora]')).toEqual([
      '[COMPLETAR precio]',
      '[COMPLETAR hora]',
    ]);
    expect(marcadores('nada')).toEqual([]);
  });

  it('no deja guardar mientras quede algo por completar', () => {
    expect(erroresDeMarcadores({ titulo: 'Precio', texto: 'Cuesta S/ 50.' })).toEqual([]);
    expect(erroresDeMarcadores({ titulo: 'Precio', texto: 'Cuesta [COMPLETAR precio].' })[0]).toContain(
      '[COMPLETAR precio]',
    );
  });

  it('el borrador llena el formulario sin tocar el evento ni si está activa, y suma palabras sin repetir', () => {
    const antes = { ...respuestaVacia('e1'), disparadores: ['Precio'], activo: false };
    const despues = aplicarRedaccion(antes, {
      titulo: 'Precio del evento',
      disparadores: ['precio', 'cuanto cuesta', 'hay descuento'],
      texto: 'Cuesta [COMPLETAR precio].',
      botones: [{ titulo: '📍 Ubicación', accion: 'UBICACION' }],
    });
    expect(despues).toEqual({
      eventoId: 'e1',
      activo: false,
      titulo: 'Precio del evento',
      disparadores: ['Precio', 'cuanto cuesta', 'hay descuento'],
      texto: 'Cuesta [COMPLETAR precio].',
      botones: [{ titulo: '📍 Ubicación', accion: 'UBICACION', destino: null }],
    });
  });

  it('cada intención tiene su etiqueta; una desconocida se enseña tal cual', () => {
    expect(etiquetaIntencion('QUIERE_PERSONA')).toBe('Quiere hablar con alguien');
    expect(etiquetaIntencion('NUEVA')).toBe('NUEVA');
  });
});

describe('AsistenteIaApi', () => {
  it('llama a las dos rutas de solo lectura', async () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const api = TestBed.inject(AsistenteIaApi);
    const http = TestBed.inject(HttpTestingController);

    const resumen = api.resumir('c1');
    const r1 = http.expectOne('/api/conversaciones/c1/resumen-ia');
    expect(r1.request.method).toBe('POST');
    r1.flush({ resumen: 'x', intencion: 'DUDA', siguientePaso: 'y', borradorRespuesta: null });
    expect((await resumen).intencion).toBe('DUDA');

    const redaccion = api.redactar('el precio', 'e1');
    const r2 = http.expectOne('/api/admin/bot/redactar');
    expect(r2.request.method).toBe('POST');
    expect(r2.request.body).toEqual({ descripcion: 'el precio', eventoId: 'e1', tono: null });
    r2.flush({ titulo: 't', disparadores: ['a', 'b', 'c'], texto: 'x', botones: [] });
    expect((await redaccion).titulo).toBe('t');
    http.verify();
  });
});
