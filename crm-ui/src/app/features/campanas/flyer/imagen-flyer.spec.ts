import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import type { FlyerVista, ImagenFlyer as Imagen } from '../../../core/api/models';
import { SettingsStore } from '../../../core/settings/settings-store';
import { ImagenFlyer, avisoDeImagen } from './imagen-flyer';

const BASE = '/api/admin/campanas/c1/flyer';
const FOTO = 'data:image/png;base64,Rk9UTw==';
const FONDO = 'data:image/png;base64,Rk9ORE8=';

@Component({
  imports: [ImagenFlyer],
  template: `<app-imagen-flyer
    campanaId="c1"
    [elegida]="elegida()"
    [hayFoto]="hayFoto()"
    [hayFondo]="hayFondo()"
    [foto]="foto()"
    [fondo]="fondo()"
    [archivada]="archivada()"
    (cambio)="cambios.push($event); elegida.set($event.imagen ?? null)"
  />`,
})
class Anfitrion {
  readonly elegida = signal<Imagen | null>('FOTO');
  readonly hayFoto = signal(true);
  readonly hayFondo = signal(true);
  readonly foto = signal<string | null>(FOTO);
  readonly fondo = signal<string | null>(FONDO);
  readonly archivada = signal(false);
  readonly cambios: FlyerVista[] = [];
}

/** «El flyer usa:», la foto subida o la imagen con IA (specs/005, FR-130, T043). */
describe('ImagenFlyer', () => {
  let http: HttpTestingController;
  let f: ComponentFixture<Anfitrion>;
  const el = () => f.nativeElement as HTMLElement;
  const texto = () => (el().textContent ?? '').replace(/\s+/g, ' ');
  const radio = (valor: Imagen) =>
    el().querySelector<HTMLInputElement>(`input[type="radio"][value="${valor}"]`);
  const opcion = (valor: Imagen) => radio(valor)?.closest('label') as HTMLLabelElement | null;
  const asentar = async () => {
    for (let i = 0; i < 3; i++) {
      await new Promise((r) => setTimeout(r));
      f.detectChanges();
    }
  };
  const pulsar = (valor: Imagen) => {
    radio(valor)!.click();
    f.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    TestBed.inject(SettingsStore).staffUsuario.set('');
    f = TestBed.createComponent(Anfitrion);
    f.detectChanges();
  });

  afterEach(() => http.verify());

  it('un grupo de radios con su leyenda, la elegida marcada y cada una con su miniatura', () => {
    expect(el().querySelector('fieldset legend')?.textContent?.trim()).toBe('El flyer usa:');
    expect(opcion('FOTO')?.textContent).toContain('Foto subida');
    expect(opcion('FONDO')?.textContent).toContain('Imagen con IA');
    expect(radio('FOTO')!.checked).toBe(true);
    expect(radio('FONDO')!.checked).toBe(false);
    expect(radio('FOTO')!.name).toBe(radio('FONDO')!.name);
    expect(opcion('FOTO')!.querySelector('img')?.getAttribute('src')).toBe(FOTO);
    expect(opcion('FONDO')!.querySelector('img')?.getAttribute('src')).toBe(FONDO);
  });

  it('elegir hace el PUT con quien lo elige y entrega el flyer como queda', async () => {
    TestBed.inject(SettingsStore).staffUsuario.set('  Ana Torres ');
    pulsar('FONDO');
    expect(el().querySelector('fieldset')!.disabled).toBe(true);
    const req = http.expectOne({ method: 'PUT', url: `${BASE}/imagen` });
    expect(req.request.body).toEqual({ imagen: 'FONDO', actor: 'Ana Torres' });
    req.flush({ campanaId: 'c1', imagen: 'FONDO' });
    await asentar();

    expect(f.componentInstance.cambios.at(-1)?.imagen).toBe('FONDO');
    expect(radio('FONDO')!.checked).toBe(true);
    expect(radio('FOTO')!.checked).toBe(false);
    expect(el().querySelector('fieldset')!.disabled).toBe(false);
  });

  it('con el teclado: mientras guarda los radios se desactivan, y al acabar el foco vuelve al marcado (T035)', async () => {
    // El navegador saca el foco de un radio que se desactiva; jsdom no: se hace a mano, antes de
    // pintar (jsdom no deja quitar el foco de algo ya desactivado).
    const pulsarYPerderFoco = (valor: Imagen) => {
      radio(valor)!.focus();
      radio(valor)!.click();
      radio(valor)!.blur();
      f.detectChanges();
    };
    pulsarYPerderFoco('FONDO');
    expect(el().querySelector('fieldset')!.disabled).toBe(true);
    expect(document.activeElement).toBe(document.body);
    http.expectOne(`${BASE}/imagen`).flush({ campanaId: 'c1', imagen: 'FONDO' });
    await asentar();
    expect(document.activeElement).toBe(radio('FONDO'));

    // Si falla, al que sigue en uso.
    pulsarYPerderFoco('FOTO');
    http
      .expectOne(`${BASE}/imagen`)
      .flush({ detail: 'No' }, { status: 409, statusText: 'Conflict' });
    await asentar();
    expect(radio('FONDO')!.checked).toBe(true);
    expect(document.activeElement).toBe(radio('FONDO'));
  });

  it('sin nombre en Ajustes, el actor va nulo (firma «consola»)', async () => {
    pulsar('FONDO');
    const req = http.expectOne(`${BASE}/imagen`);
    expect(req.request.body).toEqual({ imagen: 'FONDO', actor: null });
    req.flush({ campanaId: 'c1', imagen: 'FONDO' });
    await asentar();
  });

  it('si falla, vuelve a marcar la que sigue en uso y dice por qué', async () => {
    pulsar('FONDO');
    http
      .expectOne(`${BASE}/imagen`)
      .flush(
        { detail: 'El flyer no tiene imagen con IA: genérala primero' },
        { status: 422, statusText: 'Unprocessable' },
      );
    await asentar();

    expect(f.componentInstance.cambios).toEqual([]);
    expect(radio('FOTO')!.checked).toBe(true);
    expect(radio('FONDO')!.checked).toBe(false);
    expect(el().querySelector('[role="alert"]')?.textContent).toContain(
      'El flyer no tiene imagen con IA: genérala primero',
    );
  });

  it('la que no existe se ve desactivada y dice qué falta', () => {
    f.componentInstance.hayFondo.set(false);
    f.componentInstance.fondo.set(null);
    f.detectChanges();
    expect(radio('FONDO')!.disabled).toBe(true);
    expect(radio('FOTO')!.disabled).toBe(false);
    expect(opcion('FONDO')!.querySelector('img')).toBeNull();
    expect(texto()).toContain('Aún no hay imagen con IA');

    f.componentInstance.hayFondo.set(true);
    f.componentInstance.hayFoto.set(false);
    f.componentInstance.elegida.set('FONDO');
    f.detectChanges();
    expect(radio('FOTO')!.disabled).toBe(true);
    expect(texto()).toContain('Aún no hay foto');
  });

  it('sin ninguna de las dos no se muestra', () => {
    f.componentInstance.hayFoto.set(false);
    f.componentInstance.hayFondo.set(false);
    f.componentInstance.elegida.set(null);
    f.detectChanges();
    expect(el().querySelector('fieldset')).toBeNull();
  });

  it('elegir la que ya está no llama a nadie', () => {
    radio('FOTO')!.dispatchEvent(new Event('change'));
    f.detectChanges();
    http.expectNone(`${BASE}/imagen`);
  });

  it('con la campaña archivada solo se ve cuál usa', () => {
    f.componentInstance.archivada.set(true);
    f.detectChanges();
    expect(el().querySelector('fieldset')!.disabled).toBe(true);
    expect(radio('FOTO')!.checked).toBe(true);
    expect(texto()).toContain('Campaña archivada: se ve cuál usa, pero no se cambia.');
    radio('FONDO')!.dispatchEvent(new Event('change'));
    f.detectChanges();
    http.expectNone(`${BASE}/imagen`);
  });

  it('los avisos de error', () => {
    const e = (status: number, error: object | null) => new HttpErrorResponse({ status, error });
    expect(avisoDeImagen(e(409, { detail: 'La campaña está archivada' }))).toBe(
      'La campaña está archivada',
    );
    expect(avisoDeImagen(e(0, null))).toContain('No hay conexión');
    expect(avisoDeImagen(e(500, {}))).toBe(
      'No se pudo cambiar la imagen del flyer. Vuelve a intentarlo.',
    );
  });
});
