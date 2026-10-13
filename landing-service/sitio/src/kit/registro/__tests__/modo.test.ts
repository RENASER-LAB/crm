import { describe, expect, it } from 'vitest';
import { Evento } from '@rn/contratos';
import { modoRegistro } from '../modo';

const base = {
  evento: 'x', campana: 'X', seo: { titulo: 'X', descripcion: 'X' },
  sesiones: [{ id: 'aqp', ciudad: 'Arequipa', lugar: 'L', fecha: '2099-01-01', hora_inicio: '18:00', hora_fin: '21:00' }],
  acceso: { tipo: 'gratuito' }, ponentes: ['kelin'], variantes: ['landing', 'corta'],
};
const ev = (modo: 'corto' | 'cuestionario', filtro: boolean) => Evento.parse({ ...base, registro: { modo, filtro } });

describe('modoRegistro', () => {
  it('la página registro siempre muestra los pasos', () => expect(modoRegistro(ev('cuestionario', true), 'registro')).toBe('pasos'));
  it('modo corto: en línea en todas las landings', () => {
    expect(modoRegistro(ev('corto', true), 'landing')).toBe('corto');
    expect(modoRegistro(ev('corto', true), 'corta')).toBe('corto');
  });
  it('cuestionario con filtro: todas las landings llevan al cuestionario', () => {
    expect(modoRegistro(ev('cuestionario', true), 'landing')).toBe('enlace');
    expect(modoRegistro(ev('cuestionario', true), 'corta')).toBe('enlace');
  });
  it('cuestionario sin filtro: la principal lleva al cuestionario y la variante registra en línea', () => {
    expect(modoRegistro(ev('cuestionario', false), 'landing')).toBe('enlace');
    expect(modoRegistro(ev('cuestionario', false), 'corta')).toBe('corto');
  });
});
