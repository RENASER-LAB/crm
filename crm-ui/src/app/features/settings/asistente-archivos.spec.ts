import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import type { Numero } from '../../core/numeros/numeros-api';
import { AsistenteArchivos, errorDeFoto, errorDeNota } from './asistente-archivos';

const BASE = '/api/admin/numeros-whatsapp/n1';
const NUMERO: Numero = {
  id: 'n1', nombre: 'Renaser', numeroVisible: '51900000001', proposito: 'VENTAS', bienvenida: null, guia: 'x', estado: 'ACTIVO',
  principal: false, coexistencia: false, ultimoAviso: null, revision: 4, asistenteNombre: null, asistenteTono: null,
  asistenteFoto: null, asistenteNotasVoz: [],
};
const nota = (i: number) => ({ id: `x${i}`, etiqueta: `Nota ${i}` });

describe('AsistenteArchivos · foto y notas de voz (spec 038, C3)', () => {
  let http: HttpTestingController;
  let f: ComponentFixture<AsistenteArchivos>;
  const el = () => f.nativeElement as HTMLElement;
  const q = <T extends HTMLElement>(css: string) => el().querySelector<T>(css)!;
  const asentar = async () => {
    await f.whenStable();
    await new Promise((r) => setTimeout(r));
    f.detectChanges();
  };

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  function pintar(n: Partial<Numero> = {}) {
    f = TestBed.createComponent(AsistenteArchivos);
    f.componentRef.setInput('numero', { ...NUMERO, ...n });
    f.detectChanges();
  }
  function elegir(css: string, archivo: File): void {
    const campo = q<HTMLInputElement>(css);
    Object.defineProperty(campo, 'files', { value: [archivo], configurable: true });
    campo.dispatchEvent(new Event('change'));
  }
  const png = () => new File([new Uint8Array(3)], 'a.png', { type: 'image/png' });
  const ogg = () => new File([new Uint8Array(3)], 'a.ogg', { type: 'audio/ogg' });

  it('reglas de tipo y tamaño de la foto y de las notas', () => {
    expect(errorDeFoto({ type: 'image/jpeg', size: 10 })).toBeNull();
    expect(errorDeFoto({ type: 'image/gif', size: 10 })).toContain('PNG o JPG');
    expect(errorDeFoto({ type: 'image/png', size: 6 * 1024 * 1024 })).toContain('5 MB');
    expect(errorDeNota({ type: 'audio/mpeg', size: 10 }, 0)).toBeNull();
    expect(errorDeNota({ type: 'video/mp4', size: 10 }, 0)).toContain('audio');
    expect(errorDeNota({ type: 'audio/ogg', size: 17 * 1024 * 1024 }, 0)).toContain('16 MB');
    expect(errorDeNota({ type: 'audio/ogg', size: 10 }, 5)).toContain('5 notas');
  });

  it('sin foto muestra «Sin foto»; con foto, la imagen con la revisión para no usar la anterior', () => {
    pintar();
    expect(el().querySelector('img')).toBeNull();
    expect(q('.subir-foto').textContent).toContain('Subir foto');
    pintar({ asistenteFoto: { clave: 'k', tipo: 'image/png' } });
    expect(q('img').getAttribute('src')).toBe(`${BASE}/asistente/foto?v=4`);
    expect(q('.subir-foto').textContent).toContain('Cambiar foto');
    expect(q('.quitar-foto')).not.toBeNull();
  });

  it('sube la foto y avisa para recargar; quitarla también', async () => {
    pintar();
    let avisos = 0;
    f.componentInstance.cambiado.subscribe(() => avisos++);
    elegir('input[aria-label="Archivo de la foto"]', png());
    const r = http.expectOne(`${BASE}/asistente/foto`);
    expect(r.request.method).toBe('POST');
    r.flush({ ...NUMERO });
    await asentar();
    expect(avisos).toBe(1);
    expect(el().textContent).toContain('Foto guardada');

    pintar({ asistenteFoto: { clave: 'k' } });
    f.componentInstance.cambiado.subscribe(() => avisos++);
    q<HTMLButtonElement>('.quitar-foto').click();
    const d = http.expectOne(`${BASE}/asistente/foto`);
    expect(d.request.method).toBe('DELETE');
    d.flush(null, { status: 204, statusText: 'No Content' });
    await asentar();
    expect(avisos).toBe(2);
  });

  it('no sube una foto que no sirve', async () => {
    pintar();
    elegir('input[aria-label="Archivo de la foto"]', new File(['x'], 'a.gif', { type: 'image/gif' }));
    await asentar();
    http.expectNone(`${BASE}/asistente/foto`);
    expect(q('[role="alert"]').textContent).toContain('PNG o JPG');
  });

  it('lista las notas con reproductor y botón de quitar, y sube una con su etiqueta', async () => {
    pintar({ asistenteNotasVoz: [nota(1), nota(2)] });
    expect(el().querySelectorAll('li[data-nota]').length).toBe(2);
    expect(q('li[data-nota="x1"] audio').getAttribute('src')).toBe(`${BASE}/asistente/notas-de-voz/x1`);
    expect(el().textContent).toContain('2/5');

    const e = q<HTMLInputElement>('input[name="etiquetaNota"]');
    e.value = 'Saludo';
    e.dispatchEvent(new Event('input'));
    elegir('input[aria-label="Archivo de la nota de voz"]', ogg());
    const r = http.expectOne(`${BASE}/asistente/notas-de-voz`);
    const cuerpo = r.request.body as FormData;
    expect(cuerpo.get('etiqueta')).toBe('Saludo');
    r.flush({ ...NUMERO });
    await asentar();
    expect(el().textContent).toContain('Nota de voz guardada');
  });

  it('quita una nota', async () => {
    pintar({ asistenteNotasVoz: [nota(1)] });
    q<HTMLButtonElement>('li[data-nota="x1"] .quitar-nota').click();
    const d = http.expectOne(`${BASE}/asistente/notas-de-voz/x1`);
    expect(d.request.method).toBe('DELETE');
    d.flush(null, { status: 204, statusText: 'No Content' });
    await asentar();
    expect(el().textContent).toContain('Nota quitada');
  });

  it('con cinco notas no deja subir la sexta: lo dice y no hay botón', () => {
    pintar({ asistenteNotasVoz: [1, 2, 3, 4, 5].map(nota) });
    expect(el().querySelector('.subir-nota')).toBeNull();
    expect(el().textContent).toContain('Ya hay 5 notas de voz');
  });

  it('si el servidor dice demasiadas_notas, lo explica y vuelve a leer', async () => {
    pintar({ asistenteNotasVoz: [1, 2, 3, 4].map(nota) });
    let avisos = 0;
    f.componentInstance.cambiado.subscribe(() => avisos++);
    elegir('input[aria-label="Archivo de la nota de voz"]', ogg());
    http.expectOne(`${BASE}/asistente/notas-de-voz`).flush({ code: 'demasiadas_notas' }, { status: 409, statusText: 'Conflict' });
    await asentar();
    expect(q('[role="alert"]').textContent).toContain('5 notas');
    expect(avisos).toBe(1);
  });

  it('un audio de más de 16 MB o de otro tipo no sale', async () => {
    pintar();
    elegir('input[aria-label="Archivo de la nota de voz"]', new File([new Uint8Array(17 * 1024 * 1024)], 'a.ogg', { type: 'audio/ogg' }));
    await asentar();
    expect(q('[role="alert"]').textContent).toContain('16 MB');
    http.expectNone(`${BASE}/asistente/notas-de-voz`);
  });
});
