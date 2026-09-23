import { HttpErrorResponse } from '@angular/common/http';
import { describe, expect, it } from 'vitest';
import { duracionLegible, errorLegible, slugDesde, slugValido } from './gestion-eventos';

/** Lo que el editor decide solo, sin preguntarle al servidor. */
describe('gestión de eventos · utilidades', () => {
  describe('el slug sale del nombre', () => {
    it.each([
      ['Sistema de Alto Rendimiento · Sáb 26', 'sistema-de-alto-rendimiento-sab-26'],
      ['Dirige tu Vida · Vie 18', 'dirige-tu-vida-vie-18'],
      ['  Año Nuevo, ¡Niñez!  ', 'ano-nuevo-ninez'],
      ['RENASER WEEK 2026', 'renaser-week-2026'],
    ])('%s → %s', (nombre, slug) => {
      expect(slugDesde(nombre)).toBe(slug);
      expect(slugValido(slugDesde(nombre))).toBe(true);
    });

    it('nunca pasa de 60 caracteres ni termina en guion', () => {
      const s = slugDesde('palabra '.repeat(20));
      expect(s.length).toBeLessThanOrEqual(60);
      expect(s.endsWith('-')).toBe(false);
    });
  });

  it.each(['ab', 'Con-Mayus', 'con espacio', '-empieza', 'doble--guion'])('"%s" no es un slug válido', (s) => {
    expect(slugValido(s)).toBe(false);
  });

  it.each([
    [1440, '24 h'],
    [120, '2 h'],
    [90, '1 h 30 min'],
    [30, '30 min'],
    [-180, '3 h'],
  ])('%i minutos se leen «%s»', (min, texto) => {
    expect(duracionLegible(min)).toBe(texto);
  });

  it('del error del servidor se enseña su detail, no el volcado técnico', () => {
    const e = new HttpErrorResponse({ status: 409, error: { detail: 'Ese día tiene 3 inscritos.' } });
    expect(errorLegible(e)).toBe('Ese día tiene 3 inscritos.');
    expect(errorLegible(new HttpErrorResponse({ status: 0 }))).toBe('No hay conexión con el servidor.');
  });
});

describe('errorLegible · reinicio del servidor', () => {
  it('un 502 de un despliegue se explica, y otros errores dicen su codigo', async () => {
    const { HttpErrorResponse } = await import('@angular/common/http');
    const { errorLegible } = await import('./gestion-eventos');
    expect(errorLegible(new HttpErrorResponse({ status: 502 }), 'No se pudo guardar el evento.'))
      .toContain('se está actualizando');
    expect(errorLegible(new HttpErrorResponse({ status: 500 }), 'No se pudo guardar el evento.'))
      .toBe('No se pudo guardar el evento. (error 500)');
  });
});
