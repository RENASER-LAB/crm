import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { SelectorSegmentado } from './selector-segmentado';

@Component({
  imports: [SelectorSegmentado],
  template: `<app-selector-segmentado etiqueta="Periodo" [opciones]="opciones" [(valor)]="elegido" />`,
})
class Anfitrion {
  readonly opciones = [
    { valor: 365, etiqueta: '12 meses' },
    { valor: 90, etiqueta: '90 días' },
  ];
  readonly elegido = signal(365);
}

describe('SelectorSegmentado', () => {
  it('marca la opción elegida con aria-pressed y cambia al tocar otra', async () => {
    const f = TestBed.createComponent(Anfitrion);
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    const botones = () => [...el.querySelectorAll('button')];
    expect(el.querySelector('[role=group]')?.getAttribute('aria-label')).toBe('Periodo');
    expect(botones().map((b) => b.getAttribute('aria-pressed'))).toEqual(['true', 'false']);

    botones()[1].click();
    f.detectChanges();
    expect(f.componentInstance.elegido()).toBe(90);
    expect(botones().map((b) => b.getAttribute('aria-pressed'))).toEqual(['false', 'true']);
    expect(botones().every((b) => b.type === 'button')).toBe(true);
  });
});
