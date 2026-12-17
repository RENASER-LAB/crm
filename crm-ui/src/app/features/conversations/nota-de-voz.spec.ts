import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { NotaDeVoz, duracionDeAudio } from './nota-de-voz';

describe('duracionDeAudio', () => {
  it('minutos y segundos; sin duración conocida, nada', () => {
    expect(duracionDeAudio(14.2)).toBe('0:14');
    expect(duracionDeAudio(75)).toBe('1:15');
    expect(duracionDeAudio(Number.NaN)).toBeNull();
    expect(duracionDeAudio(Number.POSITIVE_INFINITY)).toBeNull();
  });
});

describe('NotaDeVoz', () => {
  function pintar() {
    const f: ComponentFixture<NotaDeVoz> = TestBed.createComponent(NotaDeVoz);
    f.componentRef.setInput('url', '/voz.ogg');
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    const audio = el.querySelector('audio')!;
    vi.spyOn(audio, 'play').mockImplementation(async () => {
      Object.defineProperty(audio, 'paused', { value: false, configurable: true });
      audio.dispatchEvent(new Event('play'));
    });
    vi.spyOn(audio, 'pause').mockImplementation(() => {
      Object.defineProperty(audio, 'paused', { value: true, configurable: true });
      audio.dispatchEvent(new Event('pause'));
    });
    return { f, el, audio, boton: el.querySelector('button')! };
  }
  beforeEach(() => TestBed.configureTestingModule({}));

  it('dice cuánto dura, se escucha y se pausa con el mismo botón', () => {
    const { f, el, audio, boton } = pintar();
    Object.defineProperty(audio, 'duration', { value: 14, configurable: true });
    audio.dispatchEvent(new Event('loadedmetadata'));
    f.detectChanges();
    expect(el.querySelector('.tiempo')?.textContent).toBe('0:14');

    expect(boton.getAttribute('aria-label')).toBe('Escuchar la nota de voz');
    boton.click();
    f.detectChanges();
    expect(boton.getAttribute('aria-label')).toBe('Pausar la nota de voz');
    boton.click();
    f.detectChanges();
    expect(audio.pause).toHaveBeenCalled();
    expect(boton.getAttribute('aria-label')).toBe('Escuchar la nota de voz');
  });

  it('al sonar una, la otra se calla', () => {
    const una = pintar();
    const otra = pintar();
    una.boton.click();
    otra.boton.click();
    expect(una.audio.pause).toHaveBeenCalled();
    expect(otra.audio.pause).not.toHaveBeenCalled();
  });
});
