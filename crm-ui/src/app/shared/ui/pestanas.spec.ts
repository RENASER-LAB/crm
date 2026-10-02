import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { OpcionPestana, Pestanas, VariantePestanas } from './pestanas';

@Component({
  imports: [Pestanas],
  template: `
    <app-pestanas etiqueta="Filtrar conversaciones" [opciones]="opciones" [variante]="variante()"
                  [(seleccionada)]="filtro">
      <p class="contenido">Lista: {{ filtro() }}</p>
    </app-pestanas>
  `,
})
class Anfitrion {
  readonly opciones: OpcionPestana[] = [
    { valor: 'todas', etiqueta: 'Todas', contador: 243 },
    { valor: 'sin-leer', etiqueta: 'No leídas', contador: 12, tipoContador: 'info' },
    { valor: 'persona', etiqueta: 'Necesitan a una persona', contador: 3, tipoContador: 'urgente' },
    { valor: 'bot', etiqueta: 'Las lleva el bot', contador: 0 },
  ];
  readonly variante = signal<VariantePestanas>('pildora');
  readonly filtro = signal<string | undefined>('todas');
}

function montar() {
  const f = TestBed.createComponent(Anfitrion);
  f.detectChanges();
  const el = f.nativeElement as HTMLElement;
  const pestanas = () => [...el.querySelectorAll<HTMLElement>('[role="tab"]')];
  return { f, el, pestanas };
}

describe('Pestanas', () => {
  it('es una lista de pestañas con nombre, cada una con su contador; sin contador si es 0', () => {
    const { el, pestanas } = montar();
    expect(el.querySelector('[role="tablist"]')?.getAttribute('aria-label')).toBe('Filtrar conversaciones');
    expect(pestanas().map((p) => p.textContent?.replace(/\s+/g, ' ').trim())).toEqual([
      'Todas 99+',
      'No leídas 12',
      'Necesitan a una persona 3',
      'Las lleva el bot',
    ]);
    expect(pestanas()[2].querySelector('.cont')?.classList).toContain('urgente');
  });

  it('marca la elegida y pinta el contenido una sola vez, en su panel', () => {
    const { el, pestanas } = montar();
    expect(pestanas()[0].getAttribute('aria-selected')).toBe('true');
    expect(pestanas()[1].getAttribute('aria-selected')).toBe('false');
    expect(el.querySelectorAll('.contenido').length).toBe(1);
    const panel = el.querySelector('.contenido')!.closest('[role="tabpanel"]')!;
    expect(panel.id).toBe(pestanas()[0].getAttribute('aria-controls'));
  });

  it('al pulsar otra pestaña cambia la selección y el contenido la sigue', () => {
    const { f, el, pestanas } = montar();
    pestanas()[1].click();
    f.detectChanges();
    expect(f.componentInstance.filtro()).toBe('sin-leer');
    expect(pestanas()[1].getAttribute('aria-selected')).toBe('true');
    expect(el.querySelectorAll('.contenido').length).toBe(1);
    expect(el.querySelector('.contenido')?.textContent).toContain('sin-leer');
  });

  it('al volver a una pestaña ya vista, el contenido vuelve a su panel', () => {
    const { f, el, pestanas } = montar();
    pestanas()[1].click();
    f.detectChanges();
    pestanas()[0].click();
    f.detectChanges();
    expect(f.componentInstance.filtro()).toBe('todas');
    expect(el.querySelectorAll('.contenido').length).toBe(1);
    const panel = el.querySelector('.contenido')!.closest('[role="tabpanel"]')!;
    expect(panel.id).toBe(pestanas()[0].getAttribute('aria-controls'));
    expect(panel.hasAttribute('inert')).toBe(false);
  });

  it('con el teclado: las flechas mueven el foco y Enter elige, sin cambiar antes', () => {
    const { f, pestanas } = montar();
    const lista = pestanas()[0].closest('[role="tablist"]') as HTMLElement;
    pestanas()[0].focus();
    lista.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowRight', bubbles: true }));
    f.detectChanges();
    // La selección es explícita: moverse no elige.
    expect(f.componentInstance.filtro()).toBe('todas');
    lista.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter', bubbles: true }));
    f.detectChanges();
    expect(f.componentInstance.filtro()).toBe('sin-leer');
  });

  it('cambia de aspecto con la variante', () => {
    const { f, el } = montar();
    expect(el.querySelector('app-pestanas')?.classList).toContain('pildora');
    f.componentInstance.variante.set('subrayado');
    f.detectChanges();
    expect(el.querySelector('app-pestanas')?.classList).toContain('subrayado');
  });
});
