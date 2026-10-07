import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { Contador, TipoContador, textoContador } from './contador';

@Component({
  imports: [Contador],
  template: `<app-contador [valor]="valor()" [tipo]="tipo()" [etiqueta]="etiqueta()" />`,
})
class Anfitrion {
  readonly valor = signal<number | null>(3);
  readonly tipo = signal<TipoContador>('urgente');
  readonly etiqueta = signal<string | null>('necesitan a una persona');
}

function montar(cambios: Partial<{ valor: number | null; tipo: TipoContador; etiqueta: string | null }> = {}) {
  const f = TestBed.createComponent(Anfitrion);
  if ('valor' in cambios) f.componentInstance.valor.set(cambios.valor ?? null);
  if (cambios.tipo) f.componentInstance.tipo.set(cambios.tipo);
  if ('etiqueta' in cambios) f.componentInstance.etiqueta.set(cambios.etiqueta ?? null);
  f.detectChanges();
  return f.nativeElement.querySelector('.cont') as HTMLElement | null;
}

describe('textoContador', () => {
  it('0, negativos, nulos o basura no se pintan', () => {
    for (const v of [0, -2, null, undefined, Number.NaN, Number.POSITIVE_INFINITY]) expect(textoContador(v)).toBeNull();
  });

  it('de 1 a 99 el número, y por encima «99+»', () => {
    expect(textoContador(1)).toBe('1');
    expect(textoContador(99)).toBe('99');
    expect(textoContador(100)).toBe('99+');
    expect(textoContador(1248)).toBe('99+');
  });
});

describe('Contador', () => {
  it('pinta el número con su tipo y lo describe con el número exacto', () => {
    const el = montar({ valor: 1248 });
    expect(el?.textContent?.trim()).toBe('99+');
    expect(el?.classList).toContain('urgente');
    expect(el?.getAttribute('aria-label')).toBe('1248 necesitan a una persona');
  });

  it('con 0 no deja nada en pantalla', () => {
    expect(montar({ valor: 0 })).toBeNull();
  });

  it('sin etiqueta se lee el número tal cual, y el tipo cambia el color', () => {
    const el = montar({ valor: 12, tipo: 'info', etiqueta: null });
    expect(el?.textContent?.trim()).toBe('12');
    expect(el?.hasAttribute('aria-label')).toBe(false);
    expect(el?.classList).toContain('info');
  });
});
