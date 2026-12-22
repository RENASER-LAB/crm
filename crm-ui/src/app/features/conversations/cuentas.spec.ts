import { beforeEach, describe, expect, it } from 'vitest';
import type { ConversacionBandejaApi } from '../../core/conversaciones/bandeja-api';
import { CLAVE_NUMERO, TODOS, consultaDeCuenta, cuentaDeChat, cuentaGuardada, cuentasDe, guardarCuenta, nombrarCuentas } from './cuentas';

const numero = (id: string, nombre: string, numeroVisible: string | null = null) => ({ id, nombre, numeroVisible });
const chat = (extra: Partial<ConversacionBandejaApi>) =>
  ({ conversation_id: 'c', interlocutor: '51999888777', state: 'AUTOMATICA', revision: 1, pending: false, ...extra }) as ConversacionBandejaApi;

describe('las cuentas: un WhatsApp por número, y las redes', () => {
  it('cada número lleva su nombre, su número completo y un color que no cambia', () => {
    const cuentas = cuentasDe([numero('r1', 'Eventos', '51900000482'), numero('k1', 'Ventas', '51900000736')], []);
    expect(cuentas).toEqual([
      { clave: 'r1', id: 'r1', red: 'whatsapp', nombre: 'Eventos', detalle: '+51 900 000 482', corto: 'Eventos', color: '1' },
      { clave: 'k1', id: 'k1', red: 'whatsapp', nombre: 'Ventas', detalle: '+51 900 000 736', corto: 'Ventas', color: '2' },
    ]);
  });

  it('con ocho, ninguno repite color; el noveno vuelve al primero', () => {
    const cuentas = cuentasDe(Array.from({ length: 9 }, (_, i) => numero(`n${i}`, `Número ${i}`)), []);
    expect(new Set(cuentas.slice(0, 8).map((k) => k.color)).size).toBe(8);
    expect(cuentas[8].color).toBe('1');
  });

  it('sin nombre se llama por su número, y sin nada, «WhatsApp 2»: nunca sale en blanco', () => {
    const cuentas = cuentasDe([numero('a', ' ', '51900000482'), numero('b', '')], []);
    expect(cuentas.map((k) => [k.nombre, k.detalle])).toEqual([['+51 900 000 482', ''], ['WhatsApp 2', '']]);
  });

  it('dos con el mismo nombre se distinguen por cómo termina su número, con las cifras que hagan falta', () => {
    const cuentas = cuentasDe([numero('a', 'Ventas', '51900000482'), numero('b', 'Ventas', '51911111482'), numero('c', 'Soporte', '51900000159')], []);
    expect(cuentas.map((k) => k.corto)).toEqual(['Ventas · 0482', 'Ventas · 1482', 'Soporte']);
    // En la columna se ve el número completo: el nombre no se toca.
    expect(cuentas[0].nombre).toBe('Ventas');
  });

  it('Instagram y Facebook van después, con su @cuenta; dos de la misma red se dicen por su @', () => {
    const cuentas = cuentasDe([numero('r1', 'Eventos')], [
      { id: 'i1', red: 'INSTAGRAM', usuario: 'renaser.pe' }, { id: 'i2', red: 'INSTAGRAM', usuario: '@escuela' }, { id: 'f1', red: 'FACEBOOK', usuario: 'renaser' },
    ]);
    expect(cuentas.map((k) => k.clave)).toEqual(['r1', 'instagram:i1', 'instagram:i2', 'facebook:f1']);
    expect(cuentas.slice(1).map((k) => [k.nombre, k.detalle, k.corto])).toEqual([
      ['Instagram', '@renaser.pe', '@renaser.pe'], ['Instagram', '@escuela', '@escuela'], ['Facebook', '@renaser', 'Facebook'],
    ]);
  });

  it('dice qué pedir al bot por cada una; «Todos juntos» no pide nada más', () => {
    expect(consultaDeCuenta('r1')).toEqual({ numero: 'r1' });
    expect(consultaDeCuenta('instagram:i1')).toEqual({ red: 'instagram', cuenta: 'i1' });
    expect(consultaDeCuenta('instagram:')).toEqual({ red: 'instagram' });
    expect(consultaDeCuenta(TODOS)).toEqual({});
    expect(consultaDeCuenta('')).toEqual({});
  });

  it('sabe a cuál escribió cada persona, y de una red sin cuenta conocida dice al menos cuál es', () => {
    const cuentas = cuentasDe([numero('r1', 'Eventos')], [{ id: 'i1', red: 'INSTAGRAM', usuario: 'renaser.pe' }]);
    expect(cuentaDeChat(chat({ cuentaId: 'r1' }), cuentas)?.nombre).toBe('Eventos');
    expect(cuentaDeChat(chat({ cuentaId: 'i1', canal: 'instagram' }), cuentas)?.clave).toBe('instagram:i1');
    expect(cuentaDeChat(chat({ cuentaId: 'otra', canal: 'tiktok', cuenta_usuario: '@renaser' }), cuentas)).toMatchObject({ clave: '', nombre: 'TikTok', detalle: '@renaser' });
    expect(cuentaDeChat(chat({ cuentaId: 'borrado' }), cuentas)).toBeNull();
    // Un chat de una red nunca se atribuye a un número, aunque los dos tuvieran el mismo id.
    expect(cuentaDeChat(chat({ cuentaId: 'r1', canal: 'instagram' }), cuentas)?.red).toBe('instagram');
  });

  it('nombra una o dos; de más, dice cuántas', () => {
    const [a, b, c] = cuentasDe([numero('a', 'Ventas'), numero('b', 'Soporte'), numero('c', 'Eventos')], []);
    expect(nombrarCuentas([a])).toBe('Ventas');
    expect(nombrarCuentas([a, b])).toBe('Ventas y Soporte');
    expect(nombrarCuentas([a, b, c])).toBe('otras 3 cuentas');
  });

  describe('la última que se abrió', () => {
    beforeEach(() => localStorage.removeItem(CLAVE_NUMERO));

    it('se recuerda en este navegador', () => {
      expect(cuentaGuardada()).toBe('');
      guardarCuenta('k1');
      expect(cuentaGuardada()).toBe('k1');
    });
  });
});
