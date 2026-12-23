import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { GRUPOS_EMOJIS, buscarEmojis } from './emojis';
import { CLAVE_EMOJIS, SelectorEmojis, emojisRecientes } from './selector-emojis';

describe('El selector de emojis', () => {
  let f: ComponentFixture<SelectorEmojis>;
  let elegidos: string[];
  const el = () => f.nativeElement as HTMLElement;
  const buscador = () => el().querySelector('input')!;
  const cuadros = () => [...el().querySelectorAll<HTMLButtonElement>('[data-emoji]')];
  const titulos = () => [...el().querySelectorAll('h3')].map((x) => x.textContent);
  const buscar = (texto: string) => {
    buscador().value = texto;
    buscador().dispatchEvent(new Event('input'));
    f.detectChanges();
  };
  const tecla = (key: string) => {
    document.activeElement!.dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true, cancelable: true }));
    f.detectChanges();
  };
  function montar(tactil = false): void {
    f = TestBed.createComponent(SelectorEmojis);
    f.componentRef.setInput('tactil', tactil);
    elegidos = [];
    f.componentInstance.elegir.subscribe((e) => elegidos.push(e));
    document.body.append(el());
    f.detectChanges();
    TestBed.tick();
  }

  beforeEach(() => localStorage.removeItem(CLAVE_EMOJIS));
  afterEach(() => f?.destroy());

  it('las categorías están en español, cada una con su pestaña, y ningún emoji se repite', () => {
    montar();
    expect(titulos()).toEqual(['Caritas y personas', 'Animales y naturaleza', 'Comida y bebida', 'Actividades', 'Viajes y lugares', 'Objetos', 'Símbolos', 'Banderas']);
    expect([...el().querySelectorAll('.pestanas button')].map((b) => b.getAttribute('aria-label'))).toEqual(titulos());
    const todos = GRUPOS_EMOJIS.flatMap((g) => g.emojis.map((e) => e.emoji));
    expect(new Set(todos).size).toBe(todos.length);
    expect(cuadros().every((b) => b.getAttribute('aria-label'))).toBe(true);
  });

  it('se busca en español, con o sin tildes y mayúsculas', () => {
    const son = (texto: string) => buscarEmojis(texto).map((e) => e.emoji);
    expect(son('corazón')).toContain('❤️');
    expect(son('CORAZON')).toEqual(son('corazón'));
    expect(son('perro')).toContain('🐶');
    expect(son('perú')).toContain('🇵🇪');
    expect(son('zzzz')).toEqual([]);
  });

  it('encuentra lo que se escribe en un chat: «aplauso», «te amo», «carita feliz», «check»', () => {
    const primeros = (texto: string) => buscarEmojis(texto).slice(0, 3).map((e) => e.emoji);
    expect(primeros('aplauso')).toContain('👏');
    expect(primeros('aplausos')).toContain('👏');
    expect(primeros('te amo')).toContain('❤️');
    expect(primeros('carita feliz')).toContain('😊');
    expect(primeros('check')[0]).toBe('✅');
  });

  it('con Enter apretado se pone uno solo', () => {
    montar();
    buscar('perro');
    tecla('Enter');
    for (let i = 0; i < 5; i++) document.activeElement!.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', repeat: true, bubbles: true, cancelable: true }));
    expect(elegidos).toHaveLength(1);
  });

  it('en el celular lleva una tecla para borrar; en la computadora, no', () => {
    montar();
    expect(el().querySelector('[aria-label="Borrar"]')).toBeNull();
    f.destroy();
    montar(true);
    const borrar = vi.fn();
    f.componentInstance.borrar.subscribe(borrar);
    el().querySelector<HTMLButtonElement>('[aria-label="Borrar"]')!.click();
    expect(borrar).toHaveBeenCalledOnce();
  });

  it('al buscar se ve solo lo que coincide, se dice cuántos son, e Intro pone el primero', () => {
    montar();
    expect(document.activeElement).toBe(buscador());
    buscar('perro');
    expect(cuadros().map((b) => b.dataset['emoji'])).toEqual(buscarEmojis('perro').map((e) => e.emoji));
    expect(el().querySelector('[role="status"]')!.textContent).toContain(`${cuadros().length} emoji`);
    tecla('Enter');
    expect(elegidos).toEqual([cuadros()[0].dataset['emoji']]);
    buscar('zzzz');
    expect(el().querySelector('.lista')!.textContent).toContain('Ningún emoji se llama así');
    tecla('Enter');
    expect(elegidos).toHaveLength(1);
  });

  it('los usados hace poco salen primero la próxima vez, sin moverse mientras se elige', () => {
    montar();
    cuadros()[3].click();
    cuadros()[5].click();
    cuadros()[3].click();
    f.detectChanges();
    expect(titulos()).not.toContain('Recientes');
    const [tercero, quinto] = [cuadros()[3].dataset['emoji'], cuadros()[5].dataset['emoji']];
    expect(elegidos).toEqual([tercero, quinto, tercero]);
    f.destroy();
    montar();
    expect(titulos()[0]).toBe('Recientes');
    expect([...el().querySelector('section')!.querySelectorAll<HTMLElement>('[data-emoji]')].map((b) => b.dataset['emoji'])).toEqual([tercero, quinto]);
  });

  it('unos recientes estropeados no rompen nada', () => {
    for (const malo of ['{', '{"a":1}', '[1,null,"<b>"]']) {
      localStorage.setItem(CLAVE_EMOJIS, malo);
      expect(emojisRecientes()).toEqual([]);
    }
    localStorage.setItem(CLAVE_EMOJIS, '["👍","x","👍"]');
    expect(emojisRecientes().map((e) => e.emoji)).toEqual(['👍']);
  });

  it('se recorre con las flechas, y Tab para una sola vez', () => {
    montar();
    expect(cuadros().every((b) => b.tabIndex === -1)).toBe(true);
    tecla('ArrowDown');
    expect(document.activeElement).toBe(cuadros()[0]);
    tecla('ArrowRight');
    expect(document.activeElement).toBe(cuadros()[1]);
    tecla('ArrowLeft');
    expect(document.activeElement).toBe(cuadros()[0]);
    tecla('ArrowUp');
    expect(document.activeElement).toBe(buscador());
  });

  it('con pantalla táctil no se enfoca el buscador: abriría el teclado', () => {
    montar(true);
    expect(document.activeElement).not.toBe(buscador());
  });
});
