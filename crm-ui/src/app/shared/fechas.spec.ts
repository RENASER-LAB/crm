import { describe, expect, it } from 'vitest';
import { fechaLocal, formatoDia, formatoFechaHora, formatoHora } from './fechas';

describe('fechaLocal', () => {
  it('no corre la fecha por zona horaria', () => {
    // `new Date('2026-10-20')` se interpreta como UTC y en Perú, que va cinco
    // horas por detrás, mostraría el 19. Aquí se parsea a mano por eso.
    const d = fechaLocal('2026-10-20');
    expect(d.getFullYear()).toBe(2026);
    expect(d.getMonth()).toBe(9);
    expect(d.getDate()).toBe(20);
  });
});

describe('formatos', () => {
  it('una fecha sin hora mantiene su día', () => {
    expect(formatoDia('2026-10-20')).toContain('20');
  });

  it('los valores ausentes no imprimen "undefined"', () => {
    expect(formatoDia(null)).toBe('—');
    expect(formatoFechaHora(undefined)).toBe('—');
    expect(formatoHora(null)).toBe('—');
  });

  it('una cadena inservible no revienta la pantalla', () => {
    // En la puerta, un guion es infinitamente mejor que "Invalid Date".
    expect(formatoFechaHora('no-es-una-fecha')).toBe('—');
    expect(formatoHora('')).toBe('—');
  });

  it('la hora de entrada sale en formato de 24 horas', () => {
    expect(formatoHora('2026-10-20T14:15:00Z')).toMatch(/^\d{2}:\d{2}$/);
  });
});
