import { describe, expect, it } from 'vitest';
import {
  ETAPAS,
  accionManual,
  etiquetaEtapa,
  etiquetaMotivo,
  filtroContactosDesdeQuery,
  limpiarEtiqueta,
  paramsContactos,
  queryContactos,
} from './contactos';

describe('contactos · utilidades', () => {
  it('las etapas van en el orden del embudo y cada una tiene su nombre', () => {
    expect(ETAPAS.map((e) => e.valor)).toEqual(['NUEVO', 'INTERESADO', 'INSCRITO', 'CONFIRMADO', 'ASISTIO', 'CITA', 'CLIENTE', 'PERDIDO']);
    expect(etiquetaEtapa('CITA')).toBe('Cita');
    expect(etiquetaEtapa('CLIENTE')).toBe('Cliente');
    expect(etiquetaEtapa('ASISTIO')).toBe('Asistió');
    expect(etiquetaEtapa(null)).toBe('Sin evento');
    expect(etiquetaMotivo('NO_SHOW')).toBe('No vino');
    expect(etiquetaMotivo(null)).toBeNull();
  });

  it('a mano solo se da por perdida una oportunidad viva, y solo se deshace lo que marcó el equipo', () => {
    expect(accionManual({ manual: false, motivo: null })).toBe('perder');
    expect(accionManual({ manual: true, motivo: 'A_MANO' })).toBe('volver');
    // La baja o el no-show los decidió la persona o el sistema: no se tocan desde el tablero.
    expect(accionManual({ manual: false, motivo: 'BAJA' })).toBeNull();
    expect(accionManual({ manual: false, motivo: 'NO_SHOW' })).toBeNull();
  });

  it('los filtros van a la API y a la URL sin lo vacío', () => {
    const f = { q: ' rosa ', eventoId: 'e1', etapa: 'INSCRITO' as const, campanaId: 'ca1', etiqueta: 'vip', temperatura: null, page: 2 };
    expect(paramsContactos(f)).toEqual({ q: 'rosa', eventoId: 'e1', etapa: 'INSCRITO', campanaId: 'ca1', etiqueta: 'vip', page: '2' });
    expect(queryContactos(f)).toEqual({ q: 'rosa', evento: 'e1', etapa: 'INSCRITO', campana: 'ca1', etiqueta: 'vip' });
    expect(paramsContactos({ q: '', eventoId: null, etapa: null, campanaId: null, etiqueta: null, temperatura: null, page: 0 })).toEqual({});
  });

  it('lee la URL de /contactos e ignora valores que no existen', () => {
    expect(filtroContactosDesdeQuery(new URLSearchParams('evento=e1&campana=ca1&etapa=cita&temperatura=tibio&etiqueta= VIP '))).toEqual({
      q: '', eventoId: 'e1', etapa: 'CITA', campanaId: 'ca1', etiqueta: 'vip', temperatura: 'TIBIO', page: 0,
    });
    const raro = filtroContactosDesdeQuery(new URLSearchParams('etapa=GANADO&temperatura=HIRVIENDO'));
    expect(raro.etapa).toBeNull();
    expect(raro.campanaId).toBeNull();
    expect(raro.temperatura).toBeNull();
  });

  it('limpia la etiqueta como la guarda el servidor', () => {
    expect(limpiarEtiqueta('  Pregunta   por BECA ')).toBe('pregunta por beca');
  });
});
