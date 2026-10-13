import { describe, expect, it } from 'vitest';
import { etiquetaOrigen, etiquetaTemperatura, paramsInteresados, totalConteos } from './interesados';

describe('interesados · utilidades', () => {
  it('pide solo los sin convertir, y los filtros que haya', () => {
    expect(paramsInteresados({ eventoId: null, temperatura: null })).toEqual({ soloSinConvertir: 'true' });
    expect(paramsInteresados({ eventoId: 'e1', temperatura: 'CALIENTE' })).toEqual({
      soloSinConvertir: 'true',
      eventoId: 'e1',
      temperatura: 'CALIENTE',
    });
  });

  it('el total suma las tres temperaturas, aunque falte alguna', () => {
    expect(totalConteos({ FRIO: 2, TIBIO: 1, CALIENTE: 4 })).toBe(7);
    expect(totalConteos({ TIBIO: 3 })).toBe(3);
    expect(totalConteos({})).toBe(0);
  });

  it('etiquetas en palabras del equipo; lo desconocido sale tal cual', () => {
    expect(etiquetaTemperatura('FRIO')).toBe('Frío');
    expect(etiquetaTemperatura('CALIENTE')).toBe('Caliente');
    expect(etiquetaOrigen('INSCRIPCION_A_MEDIAS')).toBe('Empezó a inscribirse');
    expect(etiquetaOrigen('REDES')).toBe('Llegó desde redes');
    expect(etiquetaOrigen('MENU')).toBe('Tocó el evento en el menú');
    expect(etiquetaOrigen('OTRO')).toBe('OTRO');
  });
});
