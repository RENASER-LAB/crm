import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import {
  atajoDeshacer,
  enfocable,
  focoPerdido,
  primerEnfocable,
  rescatarFoco,
  seEscribeEn,
} from './foco';

/** El foco en la pantalla del flyer (specs/005, T035; SC-105). */
describe('foco', () => {
  let zona: HTMLElement;
  const de = (selector: string) => zona.querySelector<HTMLElement>(selector)!;

  beforeEach(() => {
    zona = document.createElement('div');
    zona.innerHTML = `
      <button id="uno">Uno</button>
      <button id="apagado" disabled>Apagado</button>
      <fieldset disabled><input id="en-fieldset" /></fieldset>
      <div inert><button id="en-pausa">En pausa</button></div>
      <input id="texto" type="text" />
      <input id="color" type="color" />
      <textarea id="area"></textarea>
      <h2 id="titulo" tabindex="-1">Título</h2>
    `;
    document.body.appendChild(zona);
  });

  afterEach(() => zona.remove());

  it('enfocable: en la página, sin desactivar, fuera de una zona en pausa y nunca la página entera', () => {
    expect(enfocable(de('#uno'))).toBe(true);
    expect(enfocable(de('#titulo'))).toBe(true);
    expect(enfocable(de('#apagado'))).toBe(false);
    expect(enfocable(de('#en-fieldset'))).toBe(false);
    expect(enfocable(de('#en-pausa'))).toBe(false);
    expect(enfocable(document.body)).toBe(false);
    expect(enfocable(null)).toBe(false);
    const suelto = document.createElement('button');
    expect(enfocable(suelto)).toBe(false);
  });

  it('el foco se perdió si está en la página o en algo desactivado', () => {
    de('#uno').focus();
    expect(focoPerdido(document)).toBe(false);
    de('#uno').blur();
    expect(focoPerdido(document)).toBe(true);
    // Lo que se va de la página se lleva el foco.
    de('#uno').focus();
    de('#uno').remove();
    expect(focoPerdido(document)).toBe(true);
  });

  it('rescatarFoco lo lleva al primer candidato que se pueda enfocar, y no lo toca si no se perdió', () => {
    expect(rescatarFoco(document, de('#apagado'), null, de('#titulo'))).toBe(true);
    expect(document.activeElement).toBe(de('#titulo'));
    expect(rescatarFoco(document, de('#uno'))).toBe(false);
    expect(document.activeElement).toBe(de('#titulo'));
  });

  it('primerEnfocable: el primer control de la zona al que se llega con Tab', () => {
    expect(primerEnfocable(zona)).toBe(de('#uno'));
    de('#uno').remove();
    expect(primerEnfocable(zona)).toBe(de('#texto'));
    expect(primerEnfocable(null)).toBeNull();
  });

  it('atajoDeshacer: Ctrl+Z deshace; Ctrl+Mayús+Z y Ctrl+Y rehacen; ⌘ en Mac; lo demás no', () => {
    const tecla = (key: string, extra: KeyboardEventInit = {}) =>
      atajoDeshacer(new KeyboardEvent('keydown', { key, ...extra }));
    expect(tecla('z', { ctrlKey: true })).toBe('deshacer');
    expect(tecla('Z', { ctrlKey: true, shiftKey: true })).toBe('rehacer');
    expect(tecla('y', { ctrlKey: true })).toBe('rehacer');
    expect(tecla('z', { metaKey: true })).toBe('deshacer');
    expect(tecla('z')).toBeNull();
    expect(tecla('z', { ctrlKey: true, altKey: true })).toBeNull();
    expect(tecla('x', { ctrlKey: true })).toBeNull();
  });

  it('seEscribeEn: los campos de texto y las áreas; no los botones ni el cuadro de color', () => {
    expect(seEscribeEn(de('#texto'))).toBe(true);
    expect(seEscribeEn(de('#area'))).toBe(true);
    expect(seEscribeEn(de('#color'))).toBe(false);
    expect(seEscribeEn(de('#uno'))).toBe(false);
    expect(seEscribeEn(null)).toBe(false);
  });
});
