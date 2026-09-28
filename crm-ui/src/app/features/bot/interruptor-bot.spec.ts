import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { SettingsStore } from '../../core/settings/settings-store';
import { InterruptorBot } from './interruptor-bot';

const ACTIVO = { activo: true, cambiadoPor: null, cambiadoEn: null };
const PAUSADO = { activo: false, cambiadoPor: 'Andy', cambiadoEn: '2026-09-28T20:00:00Z' };

/** Pausar el bot desde /bot: pide confirmación, dice quién lo hizo y se reanuda de un clic. */
describe('InterruptorBot', () => {
  let http: HttpTestingController;
  let f: ComponentFixture<InterruptorBot>;

  const texto = () => (f.nativeElement as HTMLElement).textContent ?? '';
  const boton = (etiqueta: string) =>
    [...(f.nativeElement as HTMLElement).querySelectorAll('button')].find((b) => b.textContent?.trim() === etiqueta);
  const listo = async () => {
    await new Promise((r) => setTimeout(r, 0));
    await f.whenStable();
    f.detectChanges();
  };

  async function montar(estado: object, staff = 'Andy'): Promise<void> {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    http = TestBed.inject(HttpTestingController);
    TestBed.inject(SettingsStore).staffUsuario.set(staff);
    f = TestBed.createComponent(InterruptorBot);
    f.detectChanges();
    http.expectOne('/api/admin/bot/estado').flush(estado);
    await listo();
  }

  beforeEach(() => TestBed.resetTestingModule());
  afterEach(() => http.verify());

  it('activo: pausar pide confirmación antes de llamar al servidor', async () => {
    await montar(ACTIVO);
    expect(texto()).toContain('Bot activo');

    boton('Pausar bot')!.click();
    f.detectChanges();
    expect(texto()).toContain('Nadie recibirá respuestas del bot');
    http.expectNone('/api/admin/bot/estado');

    boton('Sí, pausar')!.click();
    const put = http.expectOne((r) => r.method === 'PUT' && r.url === '/api/admin/bot/estado');
    expect(put.request.body).toEqual({ activo: false, staffUsuario: 'Andy' });
    put.flush(PAUSADO);
    await listo();

    expect(texto()).toContain('Bot en pausa');
    expect(texto()).toContain('Pausado por Andy');
  });

  it('en pausa: se reanuda de un clic', async () => {
    await montar(PAUSADO);
    expect(texto()).toContain('Conversaciones');

    boton('Reanudar bot')!.click();
    const put = http.expectOne((r) => r.method === 'PUT' && r.url === '/api/admin/bot/estado');
    expect(put.request.body).toEqual({ activo: true, staffUsuario: 'Andy' });
    put.flush(ACTIVO);
    await listo();

    expect(texto()).toContain('Bot activo');
  });

  it('sin nombre en Ajustes no se puede cambiar', async () => {
    await montar(ACTIVO, '');
    expect(boton('Pausar bot')).toBeUndefined();
    expect(texto()).toContain('Ajustes');
  });
});
