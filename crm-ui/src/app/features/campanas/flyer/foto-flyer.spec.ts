import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { By } from '@angular/platform-browser';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import type { FlyerVista } from '../../../core/api/models';
import {
  FotoFlyer,
  MEDIR_IMAGEN,
  avisoDeResolucion,
  errorDeFoto,
  errorDeSubidaFoto,
} from './foto-flyer';

const BASE = '/api/admin/campanas/c1/flyer';
const FOTO: FlyerVista['foto'] = { tipo: 'image/jpeg', foco: 'CENTRO', bytes: 2_000_000 };

@Component({
  imports: [FotoFlyer],
  template: `<app-foto-flyer
    campanaId="c1"
    [foto]="foto()"
    [archivada]="archivada()"
    (cambio)="cambios.push($event)"
    (imagen)="imagenes.push($event)"
  />`,
})
class Anfitrion {
  readonly foto = signal<FlyerVista['foto']>(null);
  readonly archivada = signal(false);
  readonly cambios: FlyerVista[] = [];
  readonly imagenes: (string | null)[] = [];
}

describe('FotoFlyer', () => {
  let http: HttpTestingController;
  let f: ComponentFixture<Anfitrion>;
  let medidas = { ancho: 2000, alto: 3000 };
  const el = () => f.nativeElement as HTMLElement;
  const texto = () => el().textContent ?? '';
  const hijo = () => f.debugElement.query(By.directive(FotoFlyer)).componentInstance as FotoFlyer;
  const asentar = async () => {
    for (let i = 0; i < 3; i++) {
      await new Promise((r) => setTimeout(r));
      f.detectChanges();
    }
  };
  const servirFoto = async () => {
    const req = http.expectOne(`${BASE}/foto`);
    expect(req.request.responseType).toBe('blob');
    req.flush(new Blob(['jpeg'], { type: 'image/jpeg' }));
    await asentar();
  };

  beforeEach(() => {
    medidas = { ancho: 2000, alto: 3000 };
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: MEDIR_IMAGEN, useValue: async () => medidas },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    f = TestBed.createComponent(Anfitrion);
  });

  afterEach(() => http.verify());

  it('sin foto invita a subirla y no pide nada', async () => {
    f.detectChanges();
    await asentar();
    expect(texto()).toContain('Sube la foto de quien da la sesión');
    expect(el().querySelector<HTMLInputElement>('input[type="file"]')?.accept).toBe(
      'image/png,image/jpeg,image/webp',
    );
    expect(f.componentInstance.imagenes).toEqual([]);
  });

  it('con foto la carga, la entrega en data: para la vista previa y enseña sus medidas', async () => {
    f.componentInstance.foto.set(FOTO);
    f.detectChanges();
    await servirFoto();
    expect(el().querySelector('img.miniatura')?.getAttribute('src')).toMatch(
      /^data:image\/jpeg;base64,/,
    );
    expect(f.componentInstance.imagenes.at(-1)).toMatch(/^data:image\/jpeg;base64,/);
    expect(texto()).toContain('2000 × 3000 px');
    expect(texto()).toContain('JPEG');
    expect(texto()).not.toContain('borrosa');
    expect(texto()).toContain('Cambiar la foto');
  });

  it('una foto pequeña se acepta, pero avisa de que puede verse borrosa', async () => {
    medidas = { ancho: 640, alto: 480 };
    f.componentInstance.foto.set(FOTO);
    f.detectChanges();
    await servirFoto();
    expect(el().querySelector('[role="status"]')?.textContent).toContain(
      'La foto mide 640 × 480 px: en el flyer puede verse borrosa',
    );
  });

  it('más de 7 MB se dice antes de subir y no se gasta la subida', async () => {
    f.detectChanges();
    await asentar();
    const grande = new File(['x'], 'retrato.jpg', { type: 'image/jpeg' });
    Object.defineProperty(grande, 'size', { value: 7_340_033 });
    await hijo()['subir'](grande);
    f.detectChanges();
    expect(el().querySelector('[role="alert"]')?.textContent).toContain('el máximo es 7 MB');
  });

  it('subir manda el archivo, entrega el flyer nuevo y vuelve a pedir la foto', async () => {
    f.detectChanges();
    await asentar();
    const subida = hijo()['subir'](new File(['png'], 'retrato.png', { type: 'image/png' }));
    const req = http.expectOne({ method: 'PUT', url: `${BASE}/foto` });
    expect((req.request.body as FormData).get('archivo')).toBeInstanceOf(Blob);
    req.flush({ campanaId: 'c1', foto: { tipo: 'image/png', foco: 'CENTRO', bytes: 3 } });
    await new Promise((r) => setTimeout(r));
    http.expectOne(`${BASE}/foto`).flush(new Blob(['png'], { type: 'image/png' }));
    await subida;
    expect(f.componentInstance.cambios).toHaveLength(1);
    expect(f.componentInstance.cambios[0].foto?.tipo).toBe('image/png');
    // Al repintar con la foto nueva, no se pide otra vez.
    f.componentInstance.foto.set({ tipo: 'image/png', foco: 'CENTRO', bytes: 3 });
    await asentar();
  });

  it('un rechazo del servidor se dice con su motivo', async () => {
    f.detectChanges();
    await asentar();
    const subida = hijo()['subir'](new File(['%PDF'], 'retrato.png', { type: 'image/png' }));
    http
      .expectOne(`${BASE}/foto`)
      .flush(
        { detail: 'Es un PDF, no una foto. Sube la foto en PNG, JPEG o WebP' },
        { status: 415, statusText: 'No' },
      );
    await subida;
    f.detectChanges();
    expect(el().querySelector('[role="alert"]')?.textContent).toContain('Es un PDF, no una foto');
  });

  it('el encuadre cambia sin volver a subir ni a pedir la foto', async () => {
    f.componentInstance.foto.set(FOTO);
    f.detectChanges();
    await servirFoto();
    const derecha = [...el().querySelectorAll('button')].find(
      (b) => b.textContent?.trim() === 'Derecha',
    )!;
    expect(derecha.getAttribute('aria-pressed')).toBe('false');
    derecha.click();
    const req = http.expectOne({ method: 'PUT', url: `${BASE}/foto/foco` });
    expect(req.request.body).toEqual({ foco: 'DERECHA' });
    req.flush({ campanaId: 'c1', foto: { ...FOTO, foco: 'DERECHA' } });
    await asentar();
    f.componentInstance.foto.set({ ...FOTO!, foco: 'DERECHA' });
    await asentar();
    expect(f.componentInstance.cambios.at(-1)?.foto?.foco).toBe('DERECHA');
    expect(
      [...el().querySelectorAll('button')]
        .find((b) => b.textContent?.trim() === 'Derecha')!
        .getAttribute('aria-pressed'),
    ).toBe('true');
  });

  it('el foco no se pierde: el encuadre pulsado sigue enfocable mientras guarda, y tras subir vuelve al campo de archivo (T035)', async () => {
    f.componentInstance.foto.set(FOTO);
    f.detectChanges();
    await servirFoto();
    const izquierda = () =>
      [...el().querySelectorAll('button')].find((b) => b.textContent?.trim() === 'Izquierda')!;
    izquierda().focus();
    izquierda().click();
    f.detectChanges();
    expect(izquierda().getAttribute('aria-disabled')).toBe('true');
    expect(document.activeElement).toBe(izquierda());
    http
      .expectOne({ method: 'PUT', url: `${BASE}/foto/foco` })
      .flush({ campanaId: 'c1', foto: { ...FOTO, foco: 'IZQUIERDA' } });
    await asentar();
    expect(izquierda().getAttribute('aria-disabled')).toBeNull();
    expect(document.activeElement).toBe(izquierda());

    // El campo de archivo, invisible, se ve enfocado en su zona; tras subir, el foco vuelve a él.
    const campo = el().querySelector<HTMLInputElement>('input[type="file"]')!;
    campo.focus();
    const subida = hijo()['subir'](new File(['png'], 'retrato.png', { type: 'image/png' }));
    // El navegador saca el foco del campo que se desactiva; jsdom no: se hace a mano.
    campo.blur();
    f.detectChanges();
    expect(campo.disabled).toBe(true);
    expect(document.activeElement).toBe(document.body);
    http
      .expectOne({ method: 'PUT', url: `${BASE}/foto` })
      .flush({ campanaId: 'c1', foto: { tipo: 'image/png', foco: 'CENTRO', bytes: 3 } });
    await new Promise((r) => setTimeout(r));
    http.expectOne(`${BASE}/foto`).flush(new Blob(['png'], { type: 'image/png' }));
    await subida;
    await asentar();
    expect(campo.disabled).toBe(false);
    expect(document.activeElement).toBe(campo);
  });

  it('con la campaña archivada se ve la foto, pero no se sube ni se encuadra', async () => {
    f.componentInstance.foto.set(FOTO);
    f.componentInstance.archivada.set(true);
    f.detectChanges();
    await servirFoto();
    expect(el().querySelector('input[type="file"]')).toBeNull();
    expect(el().querySelector('[aria-label="Encuadre de la foto"]')).toBeNull();
    expect(el().querySelector('img.miniatura')).not.toBeNull();
  });
});

describe('textos de la foto', () => {
  it('lo que se dice antes de subir', () => {
    expect(errorDeFoto({ name: 'a.jpg', size: 0 })).toBe('«a.jpg» está vacío.');
    expect(errorDeFoto({ name: 'a.jpg', size: 7_340_033 })).toContain('el máximo es 7 MB');
    expect(errorDeFoto({ name: 'a.jpg', size: 7_340_032 })).toBeNull();
  });

  it('el aviso de foto pequeña mira el lado corto', () => {
    expect(avisoDeResolucion(1080, 1350)).toBeNull();
    expect(avisoDeResolucion(4000, 1000)).toContain('4000 × 1000 px');
  });

  it('los rechazos del servidor, en claro', () => {
    const e = (status: number, detail?: string) =>
      new HttpErrorResponse({ status, error: detail ? { detail } : null });
    expect(errorDeSubidaFoto(e(413, 'La foto pesa 7.1 MB y el máximo es 7 MB.'))).toContain(
      '7.1 MB',
    );
    expect(
      errorDeSubidaFoto(e(413, 'El archivo es demasiado grande: el servidor acepta hasta 8 MB')),
    ).toBe('La foto pasa de 7 MB. Redúcela o expórtala en JPEG.');
    expect(errorDeSubidaFoto(e(415))).toBe('No es una imagen PNG, JPEG ni WebP.');
    expect(errorDeSubidaFoto(e(502))).toContain('almacén');
    expect(errorDeSubidaFoto(new Error('x'))).toContain('No se pudo subir');
  });
});
