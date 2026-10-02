import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { DURACION_AVISO_MS, Proximamente } from './proximamente';

@Component({
  imports: [Proximamente],
  template: `<app-proximamente nombre="Llamadas"><span class="texto">Llamadas</span></app-proximamente>`,
})
class Anfitrion {}

describe('Proximamente', () => {
  beforeEach(() => {
    vi.useFakeTimers();
    TestBed.configureTestingModule({ providers: [provideRouter([])] });
  });

  afterEach(() => {
    vi.useRealTimers();
    document.querySelectorAll('.globo-proximamente').forEach((g) => g.remove());
  });

  function montar() {
    const f = TestBed.createComponent(Anfitrion);
    f.detectChanges();
    const boton = f.nativeElement.querySelector('button.proximamente') as HTMLButtonElement;
    return { f, boton };
  }

  const globo = () => document.querySelector('.globo-proximamente');

  it('se ve, se puede enfocar y dice «Próximamente», pero no es un control muerto', () => {
    const { boton } = montar();
    expect(boton.textContent).toContain('Llamadas');
    expect(boton.textContent).toContain('Próximamente');
    expect(boton.disabled).toBe(false);
    expect(boton.getAttribute('aria-disabled')).toBe('true');
  });

  it('al pulsarlo no navega y avisa al lado, para lectores de pantalla también', () => {
    const { f, boton } = montar();
    const navegar = vi.spyOn(TestBed.inject(Router), 'navigateByUrl');
    boton.click();
    f.detectChanges();
    expect(navegar).not.toHaveBeenCalled();
    expect(globo()?.textContent).toBe('Llamadas todavía no está en el CRM.');
    expect(globo()?.getAttribute('role')).toBe('status');
    expect(boton.getAttribute('aria-describedby')).toBe(globo()?.id);
  });

  it('el aviso se cierra solo', () => {
    const { f, boton } = montar();
    boton.click();
    f.detectChanges();
    vi.advanceTimersByTime(DURACION_AVISO_MS);
    f.detectChanges();
    expect(globo()).toBeNull();
    expect(boton.hasAttribute('aria-describedby')).toBe(false);
  });

  it('y con Esc', () => {
    const { f, boton } = montar();
    boton.click();
    f.detectChanges();
    boton.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    f.detectChanges();
    expect(globo()).toBeNull();
  });

  it('pulsarlo dos veces deja un solo aviso', () => {
    const { f, boton } = montar();
    boton.click();
    boton.click();
    f.detectChanges();
    expect(document.querySelectorAll('.globo-proximamente').length).toBe(1);
  });
});
