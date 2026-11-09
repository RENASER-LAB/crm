import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { VarianteDetalle, enlaceDelAnuncio, normalizarRutaUrl } from '../../core/campanas/campanas-api';
import { varianteDePrueba } from '../../core/campanas/campanas-prueba';
import { RutaUrl } from './ruta-url';

const SITIO = { numero: 1, bytes: 40_000, sha256: 'b'.repeat(64), subidoPor: 'generador', subidoEn: '2026-10-13T15:00:00Z', sitio: true, url: null };

describe('normalizarRutaUrl', () => {
  it('deja la ruta como la guarda el CRM: sin tildes, en minúsculas y con guiones', () => {
    expect(normalizarRutaUrl('Sistema de Alto Rendimiento')).toBe('sistema-de-alto-rendimiento');
    expect(normalizarRutaUrl('  Ñandú Fest 2026!! ')).toBe('nandu-fest-2026');
    expect(normalizarRutaUrl('sistema/alto__rendimiento')).toBe('sistema-alto-rendimiento');
    expect(normalizarRutaUrl('-?-')).toBe('');
  });
});

describe('enlaceDelAnuncio', () => {
  it('usa la ruta propia si la hay y, si no, /l/<código>/ del CRM', () => {
    expect(enlaceDelAnuncio({ codigo: 'a1b2c3d4', enlacePropio: 'https://eventos.renaser.pe/riqueza' })).toBe('https://eventos.renaser.pe/riqueza');
    expect(enlaceDelAnuncio({ codigo: 'a1b2c3d4', enlacePropio: null }, 'https://crm.renaser.pe')).toBe('https://crm.renaser.pe/l/a1b2c3d4/');
  });
});

describe('RutaUrl', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  function pintar(v: VarianteDetalle) {
    const f = TestBed.createComponent(RutaUrl);
    const guardadas: VarianteDetalle[] = [];
    f.componentInstance.guardada.subscribe((x) => guardadas.push(x));
    f.componentRef.setInput('variante', v);
    f.detectChanges();
    return { f, el: f.nativeElement as HTMLElement, guardadas };
  }

  const escribir = (el: HTMLElement, texto: string) => {
    const input = el.querySelector<HTMLInputElement>('input')!;
    input.value = texto;
    input.dispatchEvent(new Event('input'));
  };
  const boton = (el: HTMLElement, texto: string) =>
    [...el.querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.includes(texto));

  it('muestra el subdominio delante, cómo quedará la ruta y la guarda normalizada', async () => {
    const { f, el, guardadas } = pintar(varianteDePrueba({ versiones: [SITIO], versionAprobada: 1, dominioLandings: 'eventos.renaser.pe' }));
    expect(el.querySelector('.prefijo')?.textContent).toBe('https://eventos.renaser.pe/');
    expect(el.textContent).toContain('/l/7k2m9qxa/');

    escribir(el, 'Riqueza con Propósito');
    f.detectChanges();
    expect(el.textContent).toContain('Se guardará como riqueza-con-proposito');
    boton(el, 'Guardar ruta')!.click();
    const req = http.expectOne('/api/admin/variantes/v1/ruta-url');
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual({ rutaUrl: 'riqueza-con-proposito' });
    req.flush(varianteDePrueba({ versiones: [SITIO], versionAprobada: 1, dominioLandings: 'eventos.renaser.pe',
      rutaUrl: 'riqueza-con-proposito', enlacePropio: 'https://eventos.renaser.pe/riqueza-con-proposito' }));
    await f.whenStable();
    f.detectChanges();
    expect(guardadas[0]?.enlacePropio).toBe('https://eventos.renaser.pe/riqueza-con-proposito');
    expect(el.textContent).toContain('Ruta guardada: https://eventos.renaser.pe/riqueza-con-proposito');
  });

  it('con la ruta guardada ofrece copiar y abrir el link; vaciarla ofrece quitarla', () => {
    const { f, el } = pintar(varianteDePrueba({ versiones: [SITIO], versionAprobada: 1, dominioLandings: 'eventos.renaser.pe',
      rutaUrl: 'riqueza', enlacePropio: 'https://eventos.renaser.pe/riqueza' }));
    expect(boton(el, 'Copiar enlace')).toBeTruthy();
    expect(el.querySelector<HTMLAnchorElement>('a[target="_blank"]')?.href).toBe('https://eventos.renaser.pe/riqueza');

    escribir(el, '');
    f.detectChanges();
    boton(el, 'Quitar ruta')!.click();
    expect(http.expectOne('/api/admin/variantes/v1/ruta-url').request.body).toEqual({ rutaUrl: null });
  });

  it('sin subdominio conectado deja guardarla y avisa que todavía no se abre', () => {
    const { el } = pintar(varianteDePrueba({ versiones: [SITIO], versionAprobada: 1, rutaUrl: 'riqueza' }));
    expect(el.querySelector('.prefijo')?.textContent).toContain('subdominio-por-conectar');
    expect(el.textContent).toContain('Se abrirá en cuanto se conecte el subdominio');
  });

  it('una ruta ocupada se explica tal como la dice el CRM', async () => {
    const { f, el } = pintar(varianteDePrueba({ versiones: [SITIO], versionAprobada: 1, dominioLandings: 'eventos.renaser.pe' }));
    escribir(el, 'riqueza');
    f.detectChanges();
    boton(el, 'Guardar ruta')!.click();
    http.expectOne('/api/admin/variantes/v1/ruta-url').flush(
      { codigo: 'ruta_ocupada', detail: 'La ruta «riqueza» ya la usa otra landing: elige otra' },
      { status: 409, statusText: 'Conflict' });
    await f.whenStable();
    f.detectChanges();
    expect(el.textContent).toContain('ya la usa otra landing');
  });

  it('una landing pegada y aprobada también se abre en su ruta, con el aviso de lo propio de Systeme.io', () => {
    const { el } = pintar(varianteDePrueba({ versionAprobada: 1, dominioLandings: 'eventos.renaser.pe',
      rutaUrl: 'riqueza', enlacePropio: 'https://eventos.renaser.pe/riqueza' }));
    expect(el.textContent).toContain('se abre la misma página final que copias para');
    expect(el.textContent).toContain('puede no funcionar aquí');
    expect(el.textContent).not.toContain('solo abre las landings hechas con el generador');
    expect(el.querySelector<HTMLAnchorElement>('a.boton-enlace')?.href).toBe('https://eventos.renaser.pe/riqueza');
    expect(el.querySelector<HTMLInputElement>('input')?.disabled).toBe(false);
  });

  it('un sitio del generador no lleva el aviso de las landings hechas afuera', () => {
    const { el } = pintar(varianteDePrueba({ versiones: [SITIO], versionAprobada: 1, dominioLandings: 'eventos.renaser.pe' }));
    expect(el.textContent).not.toContain('Esta landing se hizo afuera');
  });

  it('con varios dominios elige el dominio y lo manda al guardar', async () => {
    const dominios = ['eventos.escuelarenaser.com', 'renaser.pe', 'eventos.paraisorenaser.com'];
    const { f, el, guardadas } = pintar(varianteDePrueba({ versiones: [SITIO], versionAprobada: 1,
      dominioLandings: 'eventos.escuelarenaser.com', dominiosLandings: dominios,
      rutaUrl: 'riqueza', enlacePropio: 'https://eventos.escuelarenaser.com/riqueza' }));
    const select = el.querySelector<HTMLSelectElement>('select.prefijo')!;
    expect([...select.options].map((o) => o.textContent)).toEqual(dominios.map((d) => `https://${d}/`));
    expect(select.value).toBe('eventos.escuelarenaser.com');
    expect(boton(el, 'Guardar ruta')).toBeFalsy();

    // Cambiar solo el dominio de una ruta guardada también se guarda.
    select.value = 'renaser.pe';
    select.dispatchEvent(new Event('change'));
    f.detectChanges();
    boton(el, 'Guardar ruta')!.click();
    const req = http.expectOne('/api/admin/variantes/v1/ruta-url');
    expect(req.request.body).toEqual({ rutaUrl: 'riqueza', dominio: 'renaser.pe' });
    req.flush(varianteDePrueba({ versiones: [SITIO], versionAprobada: 1, dominioLandings: 'renaser.pe', dominiosLandings: dominios,
      rutaUrl: 'riqueza', enlacePropio: 'https://renaser.pe/riqueza' }));
    await f.whenStable();
    expect(guardadas[0]?.enlacePropio).toBe('https://renaser.pe/riqueza');
  });
});
