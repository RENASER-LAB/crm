import { describe, expect, it } from 'vitest';
import type { MensajeBandeja } from '../../core/conversaciones/bandeja-api';
import { ESPERA_DUDA_MS, envioEnDuda, nombrarEnvio, sePuedeSeguir, textoDeDuda, textoDeFallo } from './presentacion';

const T0 = Date.parse('2026-12-23T18:42:00Z');
const envio = (extra: Partial<MensajeBandeja> = {}): MensajeBandeja => ({
  message_id: 'm1', sequence: 1, direction: 'SALIENTE', source: 'MANUAL', occurred_at: new Date(T0).toISOString(), execution: 'INCIERTO', delivery: null,
  dudoso_desde: new Date(T0).toISOString(), content: { type: 'media', kind: 'image' }, ...extra,
});

describe('Un envío que no se sabe si llegó (spec 053)', () => {
  it('detiene el chat hasta que se confirma o se decide seguir', () => {
    expect(envioEnDuda([envio()])?.message_id).toBe('m1');
    // Con el bot de antes no viene el dato: también detiene.
    expect(envioEnDuda([envio({ dudoso_desde: undefined })])).not.toBeNull();
    expect(envioEnDuda([envio({ source: 'BOT', dudoso_desde: null })])).not.toBeNull();
    // Ya se siguió, ya se confirmó, o no hay ninguno.
    for (const m of [envio({ dudoso_desde: null }), envio({ delivery: 'delivered' }), envio({ execution: 'ACEPTADO' }), envio({ direction: 'ENTRANTE' })]) expect(envioEnDuda([m])).toBeNull();
    // Hay otro saliendo de verdad: eso sí son unos segundos.
    expect(envioEnDuda([envio(), envio({ message_id: 'm2', execution: 'DESPACHANDO' })])).toBeNull();
  });

  it('«Seguir sin esperar» solo para los del equipo, a los 2 minutos y si el bot sabe hacerlo', () => {
    expect(sePuedeSeguir(envio(), T0 + ESPERA_DUDA_MS)).toBe(true);
    expect(sePuedeSeguir(envio(), T0 + ESPERA_DUDA_MS - 1)).toBe(false);
    for (const m of [envio({ dudoso_desde: undefined }), envio({ source: 'BOT', dudoso_desde: null }), envio({ delivery: 'sent' }), envio({ execution: 'RECHAZADO' })]) expect(sePuedeSeguir(m, T0 + 1e9)).toBe(false);
  });

  it('dice cuál es y qué hacer, no que espere unos segundos', () => {
    expect(textoDeDuda(envio(), T0 + ESPERA_DUDA_MS)).toBe('No sabemos si llegó la foto de las 13:42: puede que sí. Para continuar, pulsa «Seguir sin esperar» debajo de ese mensaje.');
    expect(textoDeDuda(envio(), T0)).toContain('Si en un par de minutos sigue igual');
    expect(textoDeDuda(envio({ dudoso_desde: undefined }), T0 + 1e9)).toBe('No sabemos si llegó la foto de las 13:42: puede que sí.');
    expect(nombrarEnvio(envio({ content: { type: 'media', kind: 'audio', voice: true } }))).toBe('la nota de voz de las 13:42');
    expect(nombrarEnvio(envio({ content: { type: 'text', body: 'Hola' } }))).toBe('el mensaje de las 13:42');
  });

  it('cada rechazo de esa acción tiene su texto', () => {
    for (const codigo of ['bot_sin_seguir', 'envio_reciente', 'envio_no_manual', 'envio_no_disponible', 'archivo_no_descargado', 'archivo_no_aceptado']) expect(textoDeFallo({ codigo, message: 'x' }), codigo).not.toBe('x');
  });
});
