import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import type { FlyerVista } from '../../../core/api/models';
import { FondoFlyer, avisoDeEscena, avisoDeFondo } from './fondo-flyer';

const BASE = '/api/admin/campanas/c1/flyer';
const DIRECCION = 'Una sala con luz de tarde y sillas vacías mirando a una ventana';

@Component({
  imports: [FondoFlyer],
  template: `<app-fondo-flyer
    campanaId="c1"
    [fondo]="fondo()"
    [hayFoto]="hayFoto()"
    [disponible]="disponible()"
    [archivada]="archivada()"
    [descripcion]="descripcion()"
    (cambio)="cambios.push($event)"
    (imagen)="imagenes.push($event)"
  />`,
})
class Anfitrion {
  readonly fondo = signal<FlyerVista['fondo']>(null);
  readonly hayFoto = signal(false);
  readonly disponible = signal(true);
  readonly archivada = signal(false);
  readonly descripcion = signal<string | null>(DIRECCION);
  readonly cambios: FlyerVista[] = [];
  readonly imagenes: (string | null)[] = [];
}

/** El fondo con IA del flyer (specs/003, US5, T044). */
describe('FondoFlyer', () => {
  let http: HttpTestingController;
  let f: ComponentFixture<Anfitrion>;
  const el = () => f.nativeElement as HTMLElement;
  const texto = () => (el().textContent ?? '').replace(/\s+/g, ' ');
  const boton = (etiqueta: string) =>
    [...el().querySelectorAll('button')].find((b) => b.textContent?.trim() === etiqueta);
  const escena = () => el().querySelector<HTMLTextAreaElement>('#f-escena');
  const escribir = (valor: string) => {
    escena()!.value = valor;
    escena()!.dispatchEvent(new Event('input'));
    f.detectChanges();
  };
  const asentar = async () => {
    for (let i = 0; i < 3; i++) {
      await new Promise((r) => setTimeout(r));
      f.detectChanges();
    }
  };
  /** Pulsa «Generar…» y confirma en la fila: así se pide de verdad. */
  const generar = (etiqueta = 'Generar el fondo') => {
    boton(etiqueta)!.click();
    f.detectChanges();
    boton('Sí, generar el fondo')!.click();
    f.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
    f = TestBed.createComponent(Anfitrion);
    f.detectChanges();
  });

  afterEach(() => http.verify());

  it('sin foto ni fondo: la descripción viene de la dirección de foto, con su contador', () => {
    expect(texto()).toContain('Sin foto ni fondo, el flyer va a texto completo.');
    expect(escena()!.value).toBe(DIRECCION);
    expect(el().querySelector('#c-escena')?.textContent?.trim()).toBe(`${DIRECCION.length}/500`);
    expect(texto()).toContain('sin texto, sin logos y sin personas reconocibles');

    // Abrir otra versión cambia la descripción mientras no se haya tocado; después manda lo escrito.
    f.componentInstance.descripcion.set('Un parque al amanecer con bancos de madera');
    f.detectChanges();
    expect(escena()!.value).toBe('Un parque al amanecer con bancos de madera');
    escribir('Una cocina luminosa con plantas');
    f.componentInstance.descripcion.set('Otra dirección cualquiera de otra versión');
    f.detectChanges();
    expect(escena()!.value).toBe('Una cocina luminosa con plantas');
  });

  it('pedirlo se confirma en la fila; al confirmar manda la escena y enseña el fondo', async () => {
    boton('Generar el fondo')!.click();
    f.detectChanges();
    expect(texto()).toContain('llama al servicio de imágenes y tiene costo');
    http.expectNone(`${BASE}/fondo`);
    boton('Cancelar')!.click();
    f.detectChanges();
    expect(boton('Sí, generar el fondo')).toBeUndefined();

    generar();
    expect(boton('Generando el fondo… puede tardar un minuto')?.disabled).toBe(true);
    const req = http.expectOne({ method: 'POST', url: `${BASE}/fondo` });
    expect(req.request.body).toEqual({ idPeticion: expect.any(String), escena: DIRECCION });
    req.flush({ campanaId: 'c1', fondo: { escena: DIRECCION } });
    await asentar();
    http.expectOne(`${BASE}/fondo`).flush(new Blob(['png'], { type: 'image/png' }));
    await asentar();
    expect(f.componentInstance.cambios.at(-1)?.fondo?.escena).toBe(DIRECCION);
    expect(f.componentInstance.imagenes.at(-1)).toMatch(/^data:image\/png;base64,/);

    // La pantalla repinta con el fondo puesto: no lo pide otra vez y ofrece otro.
    f.componentInstance.fondo.set({ escena: DIRECCION });
    f.detectChanges();
    await asentar();
    expect(el().querySelector('img.miniatura')?.getAttribute('src')).toMatch(/^data:image\/png/);
    expect(texto()).toContain('Fondo puesto');
    expect(texto()).toContain(`«${DIRECCION}»`);
    expect(boton('Generar otro fondo')).toBeDefined();
  });

  it('tras un fallo, reintentar la misma escena repite el idPeticion; cambiarla pide uno nuevo', async () => {
    generar();
    const primera = http.expectOne(`${BASE}/fondo`);
    const id = primera.request.body.idPeticion;
    primera.flush(
      {
        detail: 'El fondo con IA no está disponible ahora: El servicio de imágenes no respondió',
        motivo: 'El servicio de imágenes no respondió',
      },
      { status: 503, statusText: 'No disponible' },
    );
    await asentar();
    expect(el().querySelector('[role="alert"]')?.textContent).toContain(
      'No se pudo generar el fondo: el servicio de imágenes no respondió. El resto del flyer funciona igual.',
    );

    generar();
    const reintento = http.expectOne(`${BASE}/fondo`);
    expect(reintento.request.body.idPeticion).toBe(id);
    reintento.flush(
      { detail: 'Ya se está generando un fondo para esta campaña' },
      { status: 409, statusText: 'Conflict' },
    );
    await asentar();
    expect(el().querySelector('[role="alert"]')?.textContent).toContain(
      'Ya se está generando un fondo para esta campaña',
    );

    escribir('Una cocina luminosa con plantas');
    generar();
    const otra = http.expectOne(`${BASE}/fondo`);
    expect(otra.request.body.idPeticion).not.toBe(id);
    expect(otra.request.body.escena).toBe('Una cocina luminosa con plantas');
    otra.flush({}, { status: 0, statusText: 'Sin red' });
    await asentar();
    expect(el().querySelector('[role="alert"]')?.textContent).toContain('No hay conexión');
  });

  it('la escena de 10 a 500 caracteres: fuera de rango avisa, sin impedir pedir', () => {
    escribir('Sala');
    expect(el().querySelector('#m-escena')?.textContent).toContain('al menos 10 caracteres');
    expect(el().querySelector('#c-escena')?.classList).toContain('pasa');
    escribir('x'.repeat(501));
    expect(el().querySelector('#m-escena')?.textContent).toContain('Tiene 501 caracteres');
    expect(boton('Generar el fondo')?.disabled).toBe(false);

    expect(avisoDeEscena('')).toBeNull();
    expect(avisoDeEscena(DIRECCION)).toBeNull();
  });

  it('quitar el fondo y entregar el flyer de nuevo', async () => {
    f.componentInstance.fondo.set({ escena: DIRECCION });
    f.detectChanges();
    await asentar();
    http.expectOne(`${BASE}/fondo`).flush(new Blob(['png'], { type: 'image/png' }));
    await asentar();

    boton('Quitar el fondo')!.click();
    http.expectOne({ method: 'DELETE', url: `${BASE}/fondo` }).flush(null, {
      status: 204,
      statusText: 'No Content',
    });
    await asentar();
    http.expectOne({ method: 'GET', url: BASE }).flush({ campanaId: 'c1', fondo: null });
    await asentar();
    expect(f.componentInstance.cambios.at(-1)?.fondo).toBeNull();

    f.componentInstance.fondo.set(null);
    f.detectChanges();
    await asentar();
    expect(f.componentInstance.imagenes.at(-1)).toBeNull();
    expect(texto()).toContain('Sin foto ni fondo');
  });

  it('sin el servicio configurado lo dice y no ofrece generar', () => {
    f.componentInstance.disponible.set(false);
    f.detectChanges();
    expect(el().querySelector('[role="status"]')?.textContent).toContain(
      'El fondo con IA no está disponible: el servicio de imágenes no está configurado. Todo lo demás del flyer funciona igual.',
    );
    expect(boton('Generar el fondo')).toBeUndefined();
    expect(escena()).toBeNull();
  });

  it('con foto no deja pedirlo, ni pide el fondo de antes; ese se puede quitar', async () => {
    f.componentInstance.hayFoto.set(true);
    f.componentInstance.fondo.set({ escena: DIRECCION });
    f.detectChanges();
    await asentar();
    http.expectNone(`${BASE}/fondo`);
    expect(texto()).toContain('Hay foto: el flyer usa la foto, que siempre manda sobre el fondo.');
    expect(texto()).toContain('Queda un fondo de antes');
    expect(escena()).toBeNull();
    expect(boton('Generar el fondo')).toBeUndefined();
    expect(boton('Quitar el fondo')).toBeDefined();
    // Nunca entrega un fondo para componer: la foto manda.
    expect(f.componentInstance.imagenes.filter(Boolean)).toEqual([]);
  });

  it('con la campaña archivada se ve el fondo, pero no se pide ni se quita', async () => {
    f.componentInstance.archivada.set(true);
    f.componentInstance.fondo.set({ escena: DIRECCION });
    f.detectChanges();
    await asentar();
    http.expectOne(`${BASE}/fondo`).flush(new Blob(['png'], { type: 'image/png' }));
    await asentar();
    expect(texto()).toContain('Fondo puesto');
    expect(boton('Quitar el fondo')).toBeUndefined();
    expect(boton('Generar otro fondo')).toBeUndefined();
    expect(escena()).toBeNull();
  });

  it('los avisos de error del fondo', () => {
    const e = (status: number, error: object) => new HttpErrorResponse({ status, error });
    expect(avisoDeFondo(e(503, {})).texto).toBe(
      'No se pudo generar el fondo: el servicio de imágenes no respondió. El resto del flyer funciona igual.',
    );
    expect(avisoDeFondo(e(422, { detail: 'La escena tiene de 10 a 500 caracteres' })).texto).toBe(
      'La escena tiene de 10 a 500 caracteres',
    );
    expect(avisoDeFondo(e(500, {})).tono).toBe('mal');
  });
});
