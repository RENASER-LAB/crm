import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { CLAVE_PESTANA_FLYER, PestanaFlyer, PestanasFlyer } from './pestanas-flyer';

@Component({
  imports: [PestanasFlyer],
  template: `
    <app-pestanas-flyer [(abierta)]="pestana">
      <p pestana="disenos" class="contenido">Las cuatro miniaturas</p>
      <p pestana="texto" class="contenido">El editor del texto</p>
      <p pestana="foto" class="contenido">La foto y el fondo</p>
      <p pestana="datos" class="contenido">Días, quien da la sesión y cupos</p>
      <p pestana="chat" class="contenido">El chat con el agente</p>
      <p class="suelto">Sin pestaña</p>
    </app-pestanas-flyer>
  `,
})
class Anfitrion {
  readonly pestana = signal<PestanaFlyer | undefined>(undefined);
}

function montar(inicial?: PestanaFlyer) {
  const f = TestBed.createComponent(Anfitrion);
  f.componentInstance.pestana.set(inicial);
  f.detectChanges();
  const el = f.nativeElement as HTMLElement;
  const pestanas = () => [...el.querySelectorAll<HTMLElement>('[role="tab"]')];
  const lista = () => el.querySelector<HTMLElement>('[role="tablist"]')!;
  const seleccionadas = () => pestanas().map((p) => p.getAttribute('aria-selected'));
  /** El texto del panel que se ve: el que no está `inert`. */
  const visible = () =>
    [...el.querySelectorAll<HTMLElement>('[role="tabpanel"]')]
      .filter((p) => !p.hasAttribute('inert'))
      .map((p) => p.textContent?.trim());
  const tecla = (key: string) => {
    lista().dispatchEvent(new KeyboardEvent('keydown', { key, bubbles: true }));
    f.detectChanges();
  };
  return { f, el, a: f.componentInstance, pestanas, lista, seleccionadas, visible, tecla };
}

/** Las pestañas de la columna izquierda del flyer (specs/005, T008). */
describe('PestanasFlyer', () => {
  beforeEach(() => sessionStorage.clear());
  afterEach(() => {
    vi.restoreAllMocks();
    sessionStorage.clear();
  });

  it('son una lista de cinco pestañas con nombre, cada una con su panel', () => {
    const { el, pestanas, lista } = montar();
    expect(lista().getAttribute('aria-label')).toBe('Herramientas del flyer');
    expect(pestanas().map((p) => p.textContent?.trim())).toEqual([
      'Diseños',
      'Texto',
      'Foto',
      'Datos',
      'Chat',
    ]);
    // Cada pestaña lleva su icono, decorativo: se lee el nombre.
    for (const p of pestanas()) {
      expect(p.querySelector('app-icono svg')?.getAttribute('aria-hidden')).toBe('true');
      expect(p.querySelector('span')?.textContent).toBe(p.textContent?.trim());
    }
    const paneles = [...el.querySelectorAll('[role="tabpanel"]')];
    expect(paneles.length).toBe(5);
    pestanas().forEach((p, i) => {
      expect(p.getAttribute('aria-controls')).toBe(paneles[i].id);
      expect(paneles[i].getAttribute('aria-labelledby')).toBe(p.id);
    });
  });

  it('sin memoria abre Diseños, y solo su panel se ve', () => {
    const { a, el, seleccionadas, visible } = montar();
    expect(seleccionadas()).toEqual(['true', 'false', 'false', 'false', 'false']);
    expect(visible()).toEqual(['Las cuatro miniaturas']);
    expect(a.pestana()).toBeUndefined();
    // Lo que no lleva `pestana` no se pinta en ningún panel.
    expect(el.querySelector('.suelto')).toBeNull();
  });

  it('con el ratón: pulsar otra pestaña la abre, cierra la anterior y avisa al panel', () => {
    const { f, a, pestanas, seleccionadas, visible } = montar();
    pestanas()[3].click();
    f.detectChanges();
    expect(a.pestana()).toBe('datos');
    expect(seleccionadas()).toEqual(['false', 'false', 'false', 'true', 'false']);
    expect(visible()).toEqual(['Días, quien da la sesión y cupos']);
  });

  it('con el teclado: las flechas arriba y abajo, Inicio y Fin cambian de pestaña', () => {
    const { a, pestanas, seleccionadas, visible, tecla } = montar();
    pestanas()[0].focus();
    tecla('ArrowDown');
    expect(a.pestana()).toBe('texto');
    expect(visible()).toEqual(['El editor del texto']);
    tecla('End');
    expect(a.pestana()).toBe('chat');
    expect(seleccionadas()).toEqual(['false', 'false', 'false', 'false', 'true']);
    tecla('ArrowDown');
    // Da la vuelta: de la última a la primera.
    expect(a.pestana()).toBe('disenos');
    tecla('ArrowUp');
    expect(a.pestana()).toBe('chat');
    tecla('Home');
    expect(a.pestana()).toBe('disenos');
    expect(visible()).toEqual(['Las cuatro miniaturas']);
  });

  it('la lista es vertical: las flechas izquierda y derecha no cambian de pestaña', () => {
    const { a, lista, pestanas, seleccionadas, tecla } = montar();
    expect(lista().getAttribute('aria-orientation')).toBe('vertical');
    pestanas()[0].focus();
    tecla('ArrowRight');
    tecla('ArrowLeft');
    expect(a.pestana()).toBeUndefined();
    expect(seleccionadas()[0]).toBe('true');
  });

  it('con el teclado, el foco va con la pestaña elegida y solo ella entra con Tab', () => {
    const { el, pestanas, tecla } = montar();
    pestanas()[0].focus();
    tecla('ArrowDown');
    tecla('ArrowDown');
    expect(document.activeElement).toBe(pestanas()[2]);
    expect(pestanas().map((p) => p.getAttribute('tabindex'))).toEqual([
      '-1',
      '-1',
      '0',
      '-1',
      '-1',
    ]);
    expect(el.querySelector('[role="tabpanel"]:not([inert])')?.textContent?.trim()).toBe(
      'La foto y el fondo',
    );
  });

  it('el panel abierto entra con Tab después de las pestañas y se llama como la suya (T035)', () => {
    const { el, pestanas } = montar();
    const panel = el.querySelector<HTMLElement>('[role="tabpanel"]:not([inert])')!;
    expect(panel.getAttribute('tabindex')).toBe('0');
    const nombre = panel.getAttribute('aria-labelledby');
    expect(nombre).toBe(pestanas()[0].id);
    expect(pestanas()[0].getAttribute('aria-controls')).toBe(panel.id);
    // Los demás, en pausa: ni se ven ni entran con Tab.
    expect(el.querySelectorAll('[role="tabpanel"][inert]')).toHaveLength(4);
  });

  it('abrir desde fuera: «Corregir a mano» abre Texto aunque se esté en otra', () => {
    const { f, a, pestanas, seleccionadas, visible } = montar();
    pestanas()[4].click();
    f.detectChanges();
    expect(a.pestana()).toBe('chat');

    a.pestana.set('texto');
    f.detectChanges();
    expect(seleccionadas()).toEqual(['false', 'true', 'false', 'false', 'false']);
    expect(visible()).toEqual(['El editor del texto']);
  });

  it('si el panel empieza con una pestaña, abre esa', () => {
    const { seleccionadas, visible } = montar('foto');
    expect(seleccionadas()).toEqual(['false', 'false', 'true', 'false', 'false']);
    expect(visible()).toEqual(['La foto y el fondo']);
  });

  it('el contenido de un panel se conserva al cambiar de pestaña y volver', () => {
    const { f, el, pestanas } = montar();
    pestanas()[1].click();
    f.detectChanges();
    const editor = el.querySelector('[pestana="texto"]');
    pestanas()[4].click();
    f.detectChanges();
    expect(editor?.isConnected).toBe(true);
    expect(editor?.closest('[role="tabpanel"]')?.hasAttribute('inert')).toBe(true);
    pestanas()[1].click();
    f.detectChanges();
    expect(el.querySelector('[pestana="texto"]')).toBe(editor);
  });

  it('recuerda la pestaña mientras dura la sesión de la página', () => {
    const primera = montar();
    primera.pestanas()[2].click();
    primera.f.detectChanges();
    expect(sessionStorage.getItem(CLAVE_PESTANA_FLYER)).toBe('foto');
    primera.f.destroy();

    const otra = montar();
    expect(otra.seleccionadas()).toEqual(['false', 'false', 'true', 'false', 'false']);
    expect(otra.visible()).toEqual(['La foto y el fondo']);
  });

  it('recuerda también la que se abre desde fuera', () => {
    const { f, a } = montar();
    a.pestana.set('chat');
    f.detectChanges();
    expect(sessionStorage.getItem(CLAVE_PESTANA_FLYER)).toBe('chat');
  });

  it('ignora una memoria que no es una pestaña', () => {
    sessionStorage.setItem(CLAVE_PESTANA_FLYER, 'otra-cosa');
    const { seleccionadas } = montar();
    expect(seleccionadas()[0]).toBe('true');
  });

  it('sin sessionStorage funciona igual, sin memoria', () => {
    vi.spyOn(Storage.prototype, 'getItem').mockImplementation(() => {
      throw new DOMException('Bloqueado', 'SecurityError');
    });
    vi.spyOn(Storage.prototype, 'setItem').mockImplementation(() => {
      throw new DOMException('Bloqueado', 'SecurityError');
    });
    const { f, a, pestanas, seleccionadas } = montar();
    expect(seleccionadas()[0]).toBe('true');
    pestanas()[1].click();
    f.detectChanges();
    expect(a.pestana()).toBe('texto');
  });
});
