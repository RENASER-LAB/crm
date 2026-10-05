import { Conversation } from '../types';
import { calcularAvisos, enHorario, tituloPestana } from './avisos';

// Martes 6 de octubre de 2026, 10:00 en Lima = 15:00 UTC.
const MARTES_10 = Date.parse('2026-10-06T15:00:00Z');

function conv(pending: boolean, minutosAtras: number | null): Conversation {
  return {
    conversation_id: crypto.randomUUID(),
    account_id: 'a',
    state: pending ? 'PENDIENTE_HUMANO' : 'AUTOMATICA',
    revision: 1,
    pending,
    window_until: null,
    interlocutor: '51999999001',
    operador_id: null,
    last_activity: minutosAtras === null ? null : new Date(MARTES_10 - minutosAtras * 60000).toISOString(),
  };
}

describe('avisos de la bandeja', () => {
  it('cuenta pendientes y demoradas sin contar las automáticas', () => {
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

  it('avisa fuera de horario aunque no haya pendientes', () => {
    const avisos = calcularAvisos([conv(true, 1)], Date.parse('2026-10-11T15:00:00Z'));
    expect(avisos.texto).toContain('Fuera del horario de atención (08:00–20:00, hora de Lima)');
    expect(avisos.texto.startsWith('1 conversación espera')).toBe(true);
  });

  it('pone los pendientes en el título', () => {
    expect(tituloPestana(0)).toBe('Atención · RENASER');
    expect(tituloPestana(4)).toBe('(4) Atención · RENASER');
  });
});
