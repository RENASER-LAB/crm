import { describe, expect, it } from 'vitest';
import { claveEtapa, eventoDeEtapa } from './embudo.ts';
// Vite lee el JSON del contrato tal cual (sin depender de los tipos de Node, que este paquete no usa).
import ejemplos from '../../../contracts/etapas-meta.json?raw';

/*
 * Prueba de contrato con el CRM (specs/025 del CRM): el nombre de cada etapa en Meta sale igual del kit que del CRM,
 * que lo calcula para las landings subidas y lo comprueba al guardar lo que informa el generador. Los ejemplos son los
 * de contracts/etapas-meta.json, que también lee EtapasMetaContratoTest (Java).
 */
const contrato = JSON.parse(ejemplos) as {
  ejemplos: { nombre: string; prefijo: string | null; clave: string; evento: string }[];
};

describe('contrato del nombre de las etapas con el CRM', () => {
  it('trae los ejemplos del contrato', () => {
    expect(contrato.ejemplos.length).toBeGreaterThanOrEqual(15);
  });

  for (const e of contrato.ejemplos) {
    it(`«${e.nombre}» con prefijo ${JSON.stringify(e.prefijo)} → ${e.evento}`, () => {
      expect(claveEtapa(e.nombre)).toBe(e.clave);
      expect(eventoDeEtapa(e.prefijo, e.nombre)).toBe(e.evento);
    });
  }
});
