import { HttpErrorResponse } from '@angular/common/http';
import { Component } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { BehaviorSubject } from 'rxjs';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { AnalisisContenidoApi } from '../../core/analisis-contenido/analisis-contenido-api';
import { DetalleCuenta, Explicacion } from '../../core/analisis-contenido/modelos';
import { RedesApi } from '../../core/redes/redes-api';
import { AnalisisCuentaPage } from './analisis-cuenta-page';
import { detalle, detalleFormato, fila, lectura } from './prueba-datos';

@Component({ template: '' })
class Vacia {}

describe('AnalisisCuentaPage', () => {
  const api = {
    detalle: vi.fn<(...a: unknown[]) => Promise<DetalleCuenta>>(),
    explicacion: vi.fn<(...a: unknown[]) => Promise<Explicacion | null>>(),
    pedirExplicacion: vi.fn<(...a: unknown[]) => Promise<Explicacion | null>>(),
  };
  const redes = {
    fichaInstagram: vi.fn(() => new Promise<never>(() => undefined)),
    fichaFacebook: vi.fn(() => new Promise<never>(() => undefined)),
  };
  let params: BehaviorSubject<ReturnType<typeof convertToParamMap>>;
  let f: ComponentFixture<AnalisisCuentaPage>;
  const el = () => f.nativeElement as HTMLElement;
  const texto = () => (el().textContent ?? '').replace(/\s+/g, ' ');
  const asentar = async () => {
    for (let i = 0; i < 4; i++) await Promise.resolve();
    await new Promise((r) => setTimeout(r));
    f.detectChanges();
    await new Promise((r) => setTimeout(r));
    f.detectChanges();
  };
  async function montar(red = 'instagram', cuentaId = '17841400000000001') {
    params.next(convertToParamMap({ red, cuentaId }));
    f = TestBed.createComponent(AnalisisCuentaPage);
    f.detectChanges();
    await asentar();
  }

  beforeEach(() => {
    params = new BehaviorSubject(convertToParamMap({}));
    api.detalle.mockReset().mockResolvedValue(detalle());
    api.explicacion.mockReset().mockResolvedValue(null);
    api.pedirExplicacion.mockReset().mockResolvedValue(null);
    redes.fichaInstagram.mockClear();
    redes.fichaFacebook.mockClear();
    TestBed.configureTestingModule({
      providers: [
        provideRouter([{ path: '**', component: Vacia }]),
        { provide: ActivatedRoute, useValue: { paramMap: params } },
        { provide: AnalisisContenidoApi, useValue: api },
        { provide: RedesApi, useValue: redes },
      ],
    });
  });

  it('pide el detalle de la cuenta de la ruta con el periodo y muestra los bloques en el orden de la maqueta', async () => {
    await montar();
    expect(api.detalle).toHaveBeenCalledWith('INSTAGRAM', '17841400000000001', 365);
    expect(el().querySelector('h1')?.textContent).toBe('@cuenta_uno');
    expect(texto()).toContain('Instagram, últimos 12 meses, 64 publicaciones');
    expect(el().querySelector('a.volver')?.getAttribute('href')).toBe('/analisis-contenido');
    const orden = ['Video contra flyer', 'Interés normal de esta cuenta', 'Ritmo', 'Evolución por mes', 'Mejores y peores', 'Por qué funcionaron estos'];
    const titulos = [...el().querySelectorAll('h2')].map((h) => h.textContent!.trim());
    expect(orden.map((o) => titulos.findIndex((t) => t.startsWith(o)))).toEqual([0, 1, 2, 3, 4, 5]);
  });

  it('la red de Facebook se pide como FACEBOOK y habla de espectadores', async () => {
    api.detalle.mockResolvedValue(detalle({ cuenta: fila({ red: 'FACEBOOK', nombre: 'Página uno', cuentaId: 'p1' }) }));
    await montar('facebook', 'p1');
    expect(api.detalle).toHaveBeenCalledWith('FACEBOOK', 'p1', 365);
    expect(texto()).toContain('Facebook, últimos 12 meses');
    expect(texto()).toContain('Espectadores, valor del medio.');
  });

  it('una red desconocida no pide nada y lo dice', async () => {
    await montar('tiktok');
    expect(api.detalle).not.toHaveBeenCalled();
    expect(texto()).toContain('No conocemos esa red');
  });

  it('empieza por el formato con más publicaciones y el selector cambia la tabla y el porqué', async () => {
    await montar();
    // El detalle de ejemplo trae 28 videos y 36 flyers.
    expect(texto()).toContain('Por qué funcionaron estos flyers');
    expect(api.explicacion).toHaveBeenLastCalledWith('INSTAGRAM', '17841400000000001', 'FLYER', 365);
    const videos = [...el().querySelectorAll('#h-mejores ~ app-selector-segmentado button, .cabeza app-selector-segmentado button')].find((b) => b.textContent?.includes('Videos')) as HTMLButtonElement;
    videos.click();
    await asentar();
    expect(texto()).toContain('Por qué funcionaron estos videos');
    expect(api.explicacion).toHaveBeenLastCalledWith('INSTAGRAM', '17841400000000001', 'VIDEO', 365);
    expect([...el().querySelectorAll('thead th')].some((th) => th.textContent?.includes('Salida a 3 s'))).toBe(true);
  });

  it('el periodo vuelve a pedir el detalle', async () => {
    await montar();
    const noventa = [...el().querySelectorAll('.acciones button')].find((b) => b.textContent?.includes('90 días')) as HTMLButtonElement;
    noventa.click();
    await asentar();
    expect(api.detalle).toHaveBeenLastCalledWith('INSTAGRAM', '17841400000000001', 90);
  });

  it('tocar una publicación abre la ficha que ya existe y al cerrarla el foco vuelve al botón', async () => {
    await montar();
    const boton = el().querySelector('tbody .enlace') as HTMLButtonElement;
    boton.focus();
    boton.click();
    await asentar();
    const ficha = el().querySelector('app-ficha-publicacion');
    expect(ficha).not.toBeNull();
    expect(el().querySelector('.contenido')?.classList).toContain('con-ficha');
    expect(redes.fichaInstagram).toHaveBeenCalledWith('17841400000000001', 'p-1', false);
    (ficha!.querySelector('button.cerrar') as HTMLButtonElement).click();
    await asentar();
    expect(el().querySelector('app-ficha-publicacion')).toBeNull();
    expect(document.activeElement).toBe(boton);
  });

  it('una cuenta sin publicaciones no dibuja gráficos vacíos y dice cuántos días lleva sin publicar', async () => {
    api.detalle.mockResolvedValue(
      detalle({ cuenta: fila({ publicaciones: 0 }), formatos: [], evolucion: [], vecesVideoSobreFlyer: null, ritmo: { porSemana: 0, huecoMasLargoDias: null, diasSinPublicar: 80, diaConMas: null } }),
    );
    await montar();
    expect(texto()).toContain('Esta cuenta no publicó nada en este periodo');
    expect(texto()).toContain('Lleva 80 días sin publicar');
    expect(el().querySelector('app-video-contra-flyer')).toBeNull();
    expect(el().querySelector('table')).toBeNull();
  });

  it('con un solo formato dice que no hay con qué comparar y no ofrece cambiar de formato', async () => {
    api.detalle.mockResolvedValue(detalle({ formatos: [detalleFormato()], vecesVideoSobreFlyer: null }));
    await montar();
    expect(texto()).toContain('no hay con qué comparar');
    expect(el().querySelector('.cabeza app-selector-segmentado')).toBeNull();
  });

  it('una lectura con fallos en esta cuenta lo dice, con la fecha de la última buena', async () => {
    api.detalle.mockResolvedValue(
      detalle({
        lectura: lectura({
          fallos: [
            { red: 'INSTAGRAM', cuentaId: '17841400000000001', nombre: '@cuenta_uno', motivo: 'Meta limitó las consultas', ultimaBuena: '2026-12-13T11:00:00Z' },
            { red: 'INSTAGRAM', cuentaId: 'otra', nombre: '@otra', motivo: 'x', ultimaBuena: null },
          ],
        }),
      }),
    );
    await montar();
    expect(texto()).toContain('Meta limitó las consultas');
    expect(texto()).toContain('13/12/2026');
    expect(texto()).not.toContain('@otra');
  });

  it('si falla ofrece reintentar, y con el módulo apagado lo dice', async () => {
    api.detalle.mockRejectedValueOnce(new HttpErrorResponse({ status: 500, error: { detail: 'Se cayó' } }));
    await montar();
    expect(texto()).toContain('Se cayó');
    (el().querySelector('.mensaje button') as HTMLButtonElement).click();
    await asentar();
    expect(el().querySelector('h1')?.textContent).toBe('@cuenta_uno');

    TestBed.resetTestingModule();
  });

  it('con el módulo apagado (404) lo dice', async () => {
    api.detalle.mockRejectedValue(new HttpErrorResponse({ status: 404 }));
    await montar();
    expect(texto()).toContain('El análisis de contenido está apagado');
  });
});
