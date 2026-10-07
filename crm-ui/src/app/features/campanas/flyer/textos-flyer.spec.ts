import { HttpErrorResponse } from '@angular/common/http';
import { describe, expect, it } from 'vitest';
import {
  avisoDeError,
  avisoDeFallidas,
  avisoDeTanda,
  campoLegible,
  costoDeVersionLegible,
  costoLegible,
  disenoDeAngulo,
  faltaLegible,
  motivoLegible,
  nombreDeAngulo,
  nombreDeDiseno,
  PIEZAS,
} from './textos-flyer';

describe('textos del flyer', () => {
  it('lo que falta, en palabras', () => {
    expect(faltaLegible(['SEDE'])).toBe('la sede');
    expect(faltaLegible(['FECHA', 'HORA_INICIO', 'SEDE'])).toBe(
      'la fecha, la hora de inicio y la sede',
    );
    expect(faltaLegible([])).toBe('');
    expect(faltaLegible(undefined)).toBe('');
  });

  it('dónde está el hallazgo', () => {
    expect(campoLegible('titularAcento')).toBe('la segunda mitad del titular');
    expect(campoLegible('puntos[1]')).toBe('el punto 2');
    expect(campoLegible('etiquetas[0]')).toBe('la etiqueta 1');
    expect(campoLegible('pie')).toBe('el pie');
  });

  it('el costo nunca dice «0» si no se sabe', () => {
    expect(costoLegible({ conocido: null, usosSinCosto: 0 })).toBe('Todavía no hay usos de IA.');
    expect(costoLegible({ conocido: null, usosSinCosto: 2 })).toBe(
      'Costo de IA desconocido (2 usos con costo desconocido)',
    );
    expect(costoLegible({ conocido: 0.008548, moneda: 'USD', usosSinCosto: 0 })).toBe(
      'Costo de IA: US$ 0.0085',
    );
    expect(costoLegible({ conocido: 0.00004, moneda: 'USD', usosSinCosto: 1 })).toBe(
      'Costo de IA: menos de US$ 0.0001, más 1 uso con costo desconocido',
    );
    expect(costoLegible(undefined)).toBe('Todavía no hay usos de IA.');
  });

  it('el diseño de cada versión, las cuatro piezas y el aviso de las que no salieron (T056, T069)', () => {
    expect(nombreDeDiseno('DORADO')).toBe('dorado');
    expect(nombreDeDiseno('RETRATO')).toBe('retrato');
    expect(nombreDeDiseno(undefined)).toBe('editorial');
    expect(PIEZAS.map((p) => `${p.angulo}·${p.diseno}`)).toEqual([
      'ESPEJO·EDITORIAL',
      'RECUPERA·DORADO',
      'CASO·CLARO',
      'ESPEJO·RETRATO',
    ]);
    expect(avisoDeFallidas([])).toBeNull();
    expect(
      avisoDeFallidas([{ angulo: 'CASO', diseno: 'CLARO', motivo: 'tiempo_agotado' }])?.texto,
    ).toBe(
      'No salió «El caso · claro»: la IA tardó demasiado en responder. Las demás ya están guardadas; puedes reintentar la que faltó o escribirla a mano.',
    );
    const dos = avisoDeFallidas([
      { angulo: 'ESPEJO', diseno: 'EDITORIAL', motivo: 'modelo_no_disponible' },
      { angulo: 'ESPEJO', diseno: 'RETRATO', motivo: 'tiempo_agotado' },
    ]);
    expect(dos?.texto).toContain(
      'No salieron «El espejo · editorial» y «El espejo · retrato»: la IA no respondió.',
    );
    expect(dos?.sinIa).toBe(true);
    // Sin diseño, solo el ángulo.
    expect(avisoDeFallidas([{ angulo: 'CASO', motivo: 'x' }])?.texto).toContain('«El caso»:');
    expect(dos?.texto).toContain('puedes reintentar las que faltaron o escribirlas a mano.');
  });

  it('el aviso de una generación: lo que faltó y el titular repetido (T060)', () => {
    expect(avisoDeTanda({ fallidas: [], titularRepetido: false })).toBeNull();
    expect(avisoDeTanda({ titularRepetido: true })?.texto).toBe(
      'Dos de las versiones salieron con el mismo titular. Puedes corregir una a mano o volver a generar.',
    );
    const ambos = avisoDeTanda({
      fallidas: [{ angulo: 'CASO', diseno: 'CLARO', motivo: 'tiempo_agotado' }],
      titularRepetido: true,
    });
    expect(ambos?.texto).toMatch(/^No salió «El caso · claro».*mismo titular/);
    expect(ambos?.sinIa).toBe(true);
  });

  it('escrita desde cero, cada ángulo va en el diseño de su primera pieza (T060)', () => {
    expect(disenoDeAngulo('ESPEJO')).toBe('EDITORIAL');
    expect(disenoDeAngulo('RECUPERA')).toBe('DORADO');
    expect(disenoDeAngulo('CASO')).toBe('CLARO');
    expect(disenoDeAngulo(undefined)).toBe('EDITORIAL');
  });

  it('el costo de una versión: la escrita a mano no usó IA; la de IA sin costo lo dice', () => {
    expect(costoDeVersionLegible({ origen: 'IA', costo: 0.0042 })).toBe('US$ 0.0042');
    expect(costoDeVersionLegible({ origen: 'IA', costo: 0.00003 })).toBe('menos de US$ 0.0001');
    expect(costoDeVersionLegible({ origen: 'IA', costo: null })).toBe('costo desconocido');
    expect(costoDeVersionLegible({ origen: 'PERSONA', costo: null })).toBe('sin IA');
  });

  it('los motivos del agente, en palabras', () => {
    expect(motivoLegible('tiempo_agotado')).toBe('la IA tardó demasiado en responder');
    expect(motivoLegible('barreras:contacto,exclamacion')).toBe(
      'la IA no logró un texto que cumpla las reglas del flyer',
    );
    expect(motivoLegible('modelo_apagado')).toBe('la IA no está configurada');
    expect(motivoLegible('otra cosa')).toBe('la IA no respondió');
    expect(motivoLegible(null)).toBe('la IA no respondió');
  });

  it('los avisos de error: 422 con lo que falta, 503 con escribir a mano, 409 con su detalle', () => {
    const e = (status: number, error: unknown) => new HttpErrorResponse({ status, error });
    expect(avisoDeError(e(422, { faltan: ['SEDE'] }), 'generar').texto).toBe(
      'Para generar falta la sede en la campaña.',
    );
    const ia = avisoDeError(e(503, { motivo: 'modelo_apagado' }), 'generar');
    expect(ia.sinIa).toBe(true);
    expect(ia.texto).toContain('la IA no está configurada');
    expect(
      avisoDeError(
        e(409, { detail: 'Otra versión se generó a la vez; vuelve a intentarlo' }),
        'generar',
      ).texto,
    ).toBe('Otra versión se generó a la vez; vuelve a intentarlo');
    expect(avisoDeError(e(0, null), 'generar').texto).toContain('No hay conexión');
    expect(avisoDeError(new Error('x'), 'generar').tono).toBe('mal');
  });

  it('el nombre de cada ángulo', () => {
    expect(nombreDeAngulo('RECUPERA')).toBe('Lo que recupera');
  });
});
