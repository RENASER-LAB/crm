import { describe, expect, it } from 'vitest';
import { calcularAvisos, demorada, enHorario, esperaPersona, minutosEsperando } from './avisos';

// Martes 6 de octubre de 2026, 10:00 en Lima = 15:00 UTC.
const MARTES_10 = Date.parse('2026-10-06T15:00:00Z');

function conv(pending: boolean, minutosAtras: number | null) {
  return {
    state: pending ? ('PENDIENTE_HUMANO' as const) : ('AUTOMATICA' as const),
    pending,
    last_activity: minutosAtras === null ? null : new Date(MARTES_10 - minutosAtras * 60_000).toISOString(),
  };
}

describe('avisos de la bandeja', () => {
  it('cuenta pendientes y demoradas sin contar las que atiende el bot', () => {
    const avisos = calcularAvisos([conv(true, 3), conv(true, 40), conv(false, 90), conv(true, null)], MARTES_10);
    expect(avisos.pendientes).toBe(3);
    expect(avisos.demoradas).toBe(1);
    expect(avisos.esperaMaxMin).toBe(40);
    expect(avisos.enHorario).toBe(true);
    expect(avisos.texto).toBe('3 conversaciones esperan a una persona · 1 con más de 15 min');
  });

  it('sin pendientes y en horario no avisa nada', () => {
    expect(calcularAvisos([conv(false, 1)], MARTES_10).texto).toBe('');
  });

  it('usa la hora de Lima para el horario', () => {
    expect(enHorario(Date.parse('2026-10-06T12:59:00Z'))).toBe(false); // 07:59 Lima
    expect(enHorario(Date.parse('2026-10-06T13:00:00Z'))).toBe(true); // 08:00 Lima
    expect(enHorario(Date.parse('2026-10-07T00:59:00Z'))).toBe(true); // martes 19:59 Lima
    expect(enHorario(Date.parse('2026-10-07T01:00:00Z'))).toBe(false); // martes 20:00 Lima
    expect(enHorario(Date.parse('2026-10-11T15:00:00Z'))).toBe(false); // domingo
  });

  it('avisa fuera de horario aunque haya pendientes, después de ellas', () => {
    const avisos = calcularAvisos([conv(true, 1)], Date.parse('2026-10-11T15:00:00Z'));
    expect(avisos.texto).toContain('Fuera del horario de atención (08:00–20:00, hora de Lima)');
    expect(avisos.texto.startsWith('1 conversación espera')).toBe(true);
  });

  it('con el total del contador, cuenta todas aunque la lista sea una muestra', () => {
    const avisos = calcularAvisos([conv(true, 20)], MARTES_10, { total: 7 });
    expect(avisos.pendientes).toBe(7);
    expect(avisos.texto).toBe('7 conversaciones esperan a una persona · 1 con más de 15 min');
  });

  it('sin «pending», decide por el estado; los minutos y la demora salen de la última actividad', () => {
    expect(esperaPersona({ state: 'PENDIENTE_HUMANO', last_activity: null })).toBe(true);
    expect(esperaPersona({ state: 'TOMADA', last_activity: null })).toBe(false);
    expect(minutosEsperando(conv(true, 16), MARTES_10)).toBe(16);
    expect(minutosEsperando(conv(true, null), MARTES_10)).toBeNull();
    expect(demorada(conv(true, 15), MARTES_10)).toBe(true);
    expect(demorada(conv(true, 14), MARTES_10)).toBe(false);
    expect(demorada(conv(false, 60), MARTES_10)).toBe(false);
  });
});
