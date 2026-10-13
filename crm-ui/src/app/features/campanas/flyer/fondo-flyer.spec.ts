import { HttpErrorResponse, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import type { FlyerVista } from '../../../core/api/models';
import {
  ESCENA_GENERICA,
  FondoFlyer,
  avisoDeEscena,
  avisoDeFondo,
  escenaDelEvento,
} from './fondo-flyer';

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
    [programa]="programa()"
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
  readonly programa = signal<string | null>(null);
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
  const generar = (etiqueta = 'Generar la imagen') => {
    boton(etiqueta)!.click();
    f.detectChanges();
    boton('Sí, generar la imagen')!.click();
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
    expect(texto()).toContain('Sin foto ni imagen con IA, el flyer va a texto completo.');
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
    boton('Generar la imagen')!.click();
    f.detectChanges();
    expect(texto()).toContain('llama al servicio de imágenes y tiene costo');
    http.expectNone(`${BASE}/fondo`);
    boton('Cancelar')!.click();
    f.detectChanges();
    expect(boton('Sí, generar la imagen')).toBeUndefined();

    generar();
    expect(
      boton('Generando la imagen… puede tardar un minuto')?.getAttribute('aria-disabled'),
    ).toBe('true');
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
    expect(texto()).toContain('Imagen con IA puesta');
    expect(texto()).toContain(`«${DIRECCION}»`);
    expect(boton('Generar otra imagen')).toBeDefined();
  });

  it('el foco no se pierde: la pregunta se lo lleva, Esc y Cancelar lo devuelven, y al pedir queda en «Generando…» (T035)', async () => {
    boton('Generar la imagen')!.focus();
    boton('Generar la imagen')!.click();
    await asentar();
    const pregunta = el().querySelector('.pedir [role="group"]')!;
    expect(pregunta.getAttribute('aria-labelledby')).toBe(pregunta.querySelector('p')!.id);
    expect(document.activeElement).toBe(boton('Sí, generar la imagen'));

    pregunta.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    await asentar();
    expect(boton('Sí, generar la imagen')).toBeUndefined();
    expect(document.activeElement).toBe(boton('Generar la imagen'));

    boton('Generar la imagen')!.click();
    await asentar();
    boton('Cancelar')!.click();
    await asentar();
    expect(document.activeElement).toBe(boton('Generar la imagen'));

    boton('Generar la imagen')!.click();
    await asentar();
    boton('Sí, generar la imagen')!.click();
    await asentar();
    const generando = boton('Generando la imagen… puede tardar un minuto')!;
    expect(document.activeElement).toBe(generando);
    // Mientras genera no vuelve a preguntar.
    generando.click();
    f.detectChanges();
    expect(boton('Sí, generar la imagen')).toBeUndefined();
    http.expectOne(`${BASE}/fondo`).flush({}, { status: 0, statusText: 'Sin red' });
    await asentar();
    expect(document.activeElement).toBe(boton('Generar la imagen'));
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
    expect(boton('Generar la imagen')?.disabled).toBe(false);

    expect(avisoDeEscena('')).toBeNull();
    expect(avisoDeEscena(DIRECCION)).toBeNull();
  });

  it('quitar el fondo y entregar el flyer de nuevo', async () => {
    f.componentInstance.fondo.set({ escena: DIRECCION });
    f.detectChanges();
    await asentar();
    http.expectOne(`${BASE}/fondo`).flush(new Blob(['png'], { type: 'image/png' }));
    await asentar();

    boton('Quitar la imagen')!.focus();
    boton('Quitar la imagen')!.click();
    f.detectChanges();
    // Mientras quita, el botón lo dice y sigue enfocable.
    expect(boton('Quitando…')?.getAttribute('aria-disabled')).toBe('true');
    expect(document.activeElement).toBe(boton('Quitando…'));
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
    expect(texto()).toContain('Sin foto ni imagen con IA');
    // «Quitar la imagen» se fue con el fondo: el foco pasa a «Generar la imagen» (T035).
    expect(document.activeElement).toBe(boton('Generar la imagen'));
  });

  it('sin el servicio configurado lo dice y no ofrece generar', () => {
    f.componentInstance.disponible.set(false);
    f.detectChanges();
    expect(el().querySelector('[role="status"]')?.textContent).toContain(
      'El fondo con IA no está disponible: el servicio de imágenes no está configurado. Todo lo demás del flyer funciona igual.',
    );
    expect(boton('Generar la imagen')).toBeUndefined();
    expect(escena()).toBeNull();
  });

  it('con foto también se genera (FR-130): lo dice, deja pedirlo y entrega el fondo nuevo', async () => {
    f.componentInstance.hayFoto.set(true);
    f.detectChanges();
    expect(texto()).not.toContain('Hay foto');
    expect(texto()).toContain('aunque haya foto: se conservan las dos y eliges arriba');
    expect(escena()!.value).toBe(DIRECCION);

    generar();
    http.expectOne({ method: 'POST', url: `${BASE}/fondo` }).flush({
      campanaId: 'c1',
      foto: { tipo: 'image/png' },
      fondo: { escena: DIRECCION },
      imagen: 'FONDO',
    });
    await asentar();
    http.expectOne(`${BASE}/fondo`).flush(new Blob(['png'], { type: 'image/png' }));
    await asentar();
    expect(f.componentInstance.cambios.at(-1)?.imagen).toBe('FONDO');
    expect(f.componentInstance.imagenes.at(-1)).toMatch(/^data:image\/png;base64,/);
  });

  it('con foto, el fondo de antes se carga igual (para elegirlo) y se puede quitar', async () => {
    f.componentInstance.hayFoto.set(true);
    f.componentInstance.fondo.set({ escena: DIRECCION });
    f.detectChanges();
    await asentar();
    http.expectOne(`${BASE}/fondo`).flush(new Blob(['png'], { type: 'image/png' }));
    await asentar();
    expect(texto()).toContain('Imagen con IA puesta');
    expect(boton('Quitar la imagen')).toBeDefined();
    expect(boton('Generar otra imagen')).toBeDefined();
    expect(f.componentInstance.imagenes.at(-1)).toMatch(/^data:image\/png;base64,/);
  });

  it('la escena nace con el nombre del evento y la dirección de foto, y se puede editar (FR-130)', () => {
    f.componentInstance.programa.set('Sistema de alto rendimiento');
    f.detectChanges();
    expect(escena()!.value).toBe(`Para el evento «Sistema de alto rendimiento»: ${DIRECCION}`);
    expect(texto()).toContain('Viene del nombre del evento y de la dirección de foto');

    f.componentInstance.descripcion.set(null);
    f.detectChanges();
    expect(escena()!.value).toContain('Para el evento «Sistema de alto rendimiento»: un espacio');
    expect(escena()!.value).toContain('sin texto y sin personas reconocibles');

    escribir('Una terraza al atardecer con sillas');
    f.componentInstance.descripcion.set(DIRECCION);
    f.detectChanges();
    expect(escena()!.value).toBe('Una terraza al atardecer con sillas');
  });

  it('escenaDelEvento: evento y dirección, solo uno de los dos, ninguno, y nunca más de 500', () => {
    expect(escenaDelEvento('Taller', 'Una sala con luz cálida')).toBe(
      'Para el evento «Taller»: Una sala con luz cálida',
    );
    expect(escenaDelEvento(null, '  Una sala con luz cálida ')).toBe('Una sala con luz cálida');
    expect(escenaDelEvento('  ', null)).toBe(ESCENA_GENERICA);
    expect(escenaDelEvento(null, '')).toBe(ESCENA_GENERICA);
    expect(escenaDelEvento('Taller', '')).toMatch(/^Para el evento «Taller»: un espacio amplio/);
    expect(avisoDeEscena(escenaDelEvento('Taller', null))).toBeNull();

    // Con el evento no cabe: solo la dirección; y si la dirección sola tampoco, recortada.
    const larga = 'Una sala '.repeat(54).trim();
    expect(larga.length).toBeLessThanOrEqual(500);
    expect(escenaDelEvento('Un evento con un nombre largo', larga)).toBe(larga);
    const muyLarga = 'x'.repeat(600);
    const recortada = escenaDelEvento('Taller', muyLarga);
    expect(Array.from(recortada)).toHaveLength(500);
    expect(recortada.endsWith('…')).toBe(true);
    expect(avisoDeEscena(recortada)).toBeNull();
  });

  it('con la campaña archivada se ve el fondo, pero no se pide ni se quita', async () => {
    f.componentInstance.archivada.set(true);
    f.componentInstance.fondo.set({ escena: DIRECCION });
    f.detectChanges();
    await asentar();
    http.expectOne(`${BASE}/fondo`).flush(new Blob(['png'], { type: 'image/png' }));
    await asentar();
    expect(texto()).toContain('Imagen con IA puesta');
    expect(boton('Quitar la imagen')).toBeUndefined();
    expect(boton('Generar otra imagen')).toBeUndefined();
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
