import { CdkContextMenuTrigger, CdkMenu, CdkMenuItem } from '@angular/cdk/menu';
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { PulsacionLarga } from './pulsacion-larga';

@Component({
  imports: [CdkContextMenuTrigger, CdkMenu, CdkMenuItem, PulsacionLarga],
  template: `
    <button class="fila" [cdkContextMenuTriggerFor]="menu" appPulsacionLarga (pulsado)="abiertos = abiertos + 1">Rosa</button>
    <ng-template #menu><div cdkMenu><button cdkMenuItem (cdkMenuItemTriggered)="archivados = archivados + 1">Archivar</button></div></ng-template>
  `,
})
class Prueba {
  abiertos = 0;
  archivados = 0;
}

describe('Mantener pulsado (ronda 1 de QA)', () => {
  let f: ComponentFixture<Prueba>;
  const fila = () => (f.nativeElement as HTMLElement).querySelector<HTMLElement>('.fila')!;
  const opcion = () => document.querySelector<HTMLElement>('[role="menuitem"]');
  const dedo = (tipo: string, donde: HTMLElement = fila(), x = 10) =>
    donde.dispatchEvent(Object.assign(new MouseEvent(tipo, { bubbles: true, cancelable: true, clientX: x, clientY: 10 }), { pointerType: 'touch' }));
  const clic = (donde: HTMLElement) => donde.dispatchEvent(new MouseEvent('click', { bubbles: true, cancelable: true }));

  beforeEach(() => {
    vi.useFakeTimers();
    f = TestBed.createComponent(Prueba);
    document.body.append(f.nativeElement);
    f.detectChanges();
  });
  afterEach(() => {
    dedo('pointerdown', document.body);
    f.destroy();
    vi.useRealTimers();
  });

  it('abre a los 450 ms, con el dedo todavía puesto', () => {
    dedo('pointerdown');
    vi.advanceTimersByTime(440);
    expect(opcion()).toBeNull();
    vi.advanceTimersByTime(20);
    expect(opcion()).not.toBeNull();
  });

  it('soltar el dedo no la cierra ni pulsa la opción que quede debajo; el siguiente toque sí', () => {
    dedo('pointerdown');
    vi.advanceTimersByTime(460);
    dedo('pointerup');
    clic(opcion()!);
    expect(opcion()).not.toBeNull();
    expect(f.componentInstance.archivados).toBe(0);
    dedo('pointerdown', opcion()!);
    clic(opcion()!);
    expect(f.componentInstance.archivados).toBe(1);
  });

  it('mover el dedo es desplazarse, y un toque corto abre el chat', () => {
    dedo('pointerdown');
    dedo('pointermove', fila(), 30);
    vi.advanceTimersByTime(600);
    expect(opcion()).toBeNull();
    dedo('pointerdown');
    dedo('pointerup');
    clic(fila());
    expect(f.componentInstance.abiertos).toBe(1);
  });
});
