import { describe, expect, it } from 'vitest';
import { MIN_MOTIVO, motivoSuficiente, puedeRegistrarManual } from './checkin-manual';

const base = {
  asistenteId: 'a-1',
  diaEventoId: 'd-1',
  motivo: 'Se quedó sin batería',
  staffUsuario: 'Andy Meza',
};

describe('motivoSuficiente', () => {
  it('exige el mínimo del contrato', () => {
    expect(motivoSuficiente('a'.repeat(MIN_MOTIVO - 1))).toBe(false);
    expect(motivoSuficiente('a'.repeat(MIN_MOTIVO))).toBe(true);
  });

  it('un motivo de espacios no es un motivo', () => {
    // Sin recortar, diez espacios pasarían el mínimo y dejarían una entrada
    // de auditoría que no explica nada.
    expect(motivoSuficiente('          ')).toBe(false);
  });

  it('recorta antes de medir', () => {
    expect(motivoSuficiente('  ab  ')).toBe(false);
    expect(motivoSuficiente('  abcde  ')).toBe(true);
  });
});

describe('puedeRegistrarManual', () => {
  it('con las cuatro cosas, sí', () => {
    expect(puedeRegistrarManual(base)).toBe(true);
  });

  it('sin motivo, no', () => {
    // Es el quinto criterio de terminado de P3: imposible desde la interfaz.
    expect(puedeRegistrarManual({ ...base, motivo: '' })).toBe(false);
  });

  it('con motivo demasiado corto, no', () => {
    expect(puedeRegistrarManual({ ...base, motivo: 'abc' })).toBe(false);
  });

  it('sin quién lo autoriza, no', () => {
    expect(puedeRegistrarManual({ ...base, staffUsuario: '' })).toBe(false);
    expect(puedeRegistrarManual({ ...base, staffUsuario: '   ' })).toBe(false);
  });

  it('sin persona, no', () => {
    expect(puedeRegistrarManual({ ...base, asistenteId: null })).toBe(false);
    expect(puedeRegistrarManual({ ...base, asistenteId: undefined })).toBe(false);
  });

  it('sin día, no', () => {
    // Sin día el servidor no sabe a qué jornada corresponde la entrada.
    expect(puedeRegistrarManual({ ...base, diaEventoId: null })).toBe(false);
  });
});
