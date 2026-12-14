import { HttpErrorResponse } from '@angular/common/http';
import { Component, signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { AnalisisContenidoApi } from '../../core/analisis-contenido/analisis-contenido-api';
import { DetalleFormato, Explicacion, Publicacion } from '../../core/analisis-contenido/modelos';
import { ExplicacionIa, SONDEO_EXPLICACION_MS } from './explicacion-ia';
import { detalleFormato, explicacion } from './prueba-datos';

@Component({
  imports: [ExplicacionIa],
  template: `@if (visible()) {
    <app-explicacion-ia red="INSTAGRAM" cuentaId="1" [dias]="365" [detalle]="d()" (abrir)="abiertas.push($event)" />
  }`,
})
class Anfitrion {
  readonly d = signal<DetalleFormato>(detalleFormato());
  readonly visible = signal(true);
  readonly abiertas: Publicacion[] = [];
}

describe('ExplicacionIa', () => {
  const api = {
    explicacion: vi.fn<(...a: unknown[]) => Promise<Explicacion | null>>(),
    pedirExplicacion: vi.fn<(...a: unknown[]) => Promise<Explicacion | null>>(),
  };
  let f: ComponentFixture<Anfitrion>;
  const el = () => f.nativeElement as HTMLElement;
  const texto = () => (el().textContent ?? '').replace(/\s+/g, ' ');
  const boton = (t: string) => [...el().querySelectorAll('button')].find((b) => b.textContent?.includes(t)) as HTMLButtonElement | undefined;
  const asentar = async () => {
    for (let i = 0; i < 4; i++) await Promise.resolve();
    await new Promise((r) => setTimeout(r));
    f.detectChanges();
  };
  async function montar(d: DetalleFormato = detalleFormato()) {
    f = TestBed.createComponent(Anfitrion);
    f.componentInstance.d.set(d);
    f.detectChanges();
    await asentar();
  }

  beforeEach(() => {
    api.explicacion.mockReset().mockResolvedValue(null);
    api.pedirExplicacion.mockReset().mockResolvedValue(null);
    TestBed.configureTestingModule({ providers: [{ provide: AnalisisContenidoApi, useValue: api }] });
  });
  afterEach(() => vi.useRealTimers());

  it('pide la última explicación de ese formato y periodo al mostrarse', async () => {
    await montar();
    expect(api.explicacion).toHaveBeenCalledWith('INSTAGRAM', '1', 'FLYER', 365);
    expect(texto()).toContain('Por qué funcionaron estos flyers');
    expect(boton('Explicar por qué')).toBeDefined();
  });

  it('con una explicación lista muestra los tres bloques de la maqueta, la suposición y la fecha', async () => {
    api.explicacion.mockResolvedValue(explicacion());
    await montar();
    const t = texto();
    expect(t).toContain('La IA vio el texto, las cifras y la imagen de 6 flyers. Generado el 14/12/2026');
    expect(t).toContain('Los mejores');
    expect(t).toContain('Los más flojos');
    expect(t).toContain('Qué repetir');
    expect(el().querySelectorAll('ol li').length).toBe(2);
    expect(t).toContain('Suposición: El texto grande de la portada');
    expect(boton('Volver a generar')).toBeDefined();
    expect(boton('Explicar por qué')).toBeUndefined();
  });

  it('cada punto dice en qué publicaciones se apoya, y tocar una abre su ficha', async () => {
    api.explicacion.mockResolvedValue(explicacion());
    await montar();
    const citas = [...el().querySelectorAll('.apoyo .enlace')];
    expect(citas.map((c) => c.textContent?.trim())).toContain('«5 señales de que necesitas un descanso»');
    (citas[0] as HTMLButtonElement).click();
    expect(f.componentInstance.abiertas.map((p) => p.id)).toEqual(['p-1']);
  });

  it('si no pudo ver las imágenes, lo dice', async () => {
    api.explicacion.mockResolvedValue(explicacion({ imagenesVistas: 0 }));
    await montar();
    expect(texto()).toContain('No pudo ver las imágenes.');
    expect(texto()).not.toContain('y la imagen de 6');
  });

  it('si vio solo algunas imágenes, dice cuántas', async () => {
    api.explicacion.mockResolvedValue(explicacion({ imagenesVistas: 4 }));
    await montar();
    expect(texto()).toContain('y la imagen de 4. Las demás imágenes no se pudieron leer.');
  });

  it('con menos de 8 publicaciones no se puede pedir y dice por qué', async () => {
    await montar(detalleFormato({ sePuedeExplicar: false, publicaciones: 7 }));
    expect(texto()).toContain('Todavía hay pocas publicaciones para sacar conclusiones.');
    expect(texto()).toContain('al menos 8 flyers');
    expect(boton('Explicar por qué')!.disabled).toBe(true);
  });

  it('si casi nadie los vio o nadie reaccionó, dice cuál es el motivo (FR-037)', async () => {
    await montar(detalleFormato({ sePuedeExplicar: false, publicaciones: 45, comparables: 1 }));
    expect(texto()).toContain('100 personas alcanzadas; ahora hay 1.');
    await montar(detalleFormato({ sePuedeExplicar: false, publicaciones: 29, comparables: 14 }));
    expect(texto()).toContain('Nadie guardó, compartió ni comentó flyers');
  });

  it('«Explicar por qué» lo encarga y mientras esté pendiente pregunta cada tanto hasta que está listo', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
    f = TestBed.createComponent(Anfitrion);
    f.detectChanges();
    await vi.advanceTimersByTimeAsync(0);
    f.detectChanges();
    api.pedirExplicacion.mockResolvedValue(explicacion({ estado: 'PENDIENTE', generadaEn: null, mejores: [], peores: [], acciones: [], suposiciones: [] }));
    api.explicacion
      .mockResolvedValueOnce(explicacion({ estado: 'EN_CURSO', generadaEn: null }))
      .mockResolvedValue(explicacion());
    boton('Explicar por qué')!.click();
    await vi.advanceTimersByTimeAsync(0);
    f.detectChanges();
    expect(api.pedirExplicacion).toHaveBeenCalledWith('INSTAGRAM', '1', 'FLYER', 365, false);
    expect(texto()).toContain('Estamos preparando el análisis');

    await vi.advanceTimersByTimeAsync(SONDEO_EXPLICACION_MS);
    f.detectChanges();
    expect(texto()).toContain('Estamos preparando el análisis');
    await vi.advanceTimersByTimeAsync(SONDEO_EXPLICACION_MS);
    f.detectChanges();
    expect(texto()).toContain('Los más flojos');
    const llamadas = api.explicacion.mock.calls.length;
    await vi.advanceTimersByTimeAsync(SONDEO_EXPLICACION_MS * 5);
    expect(api.explicacion.mock.calls.length).toBe(llamadas);
  });

  it('deja de preguntar al salir de la pantalla', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
    api.explicacion.mockResolvedValue(explicacion({ estado: 'EN_CURSO', generadaEn: null }));
    f = TestBed.createComponent(Anfitrion);
    f.detectChanges();
    await vi.advanceTimersByTimeAsync(0);
    await vi.advanceTimersByTimeAsync(SONDEO_EXPLICACION_MS);
    const antes = api.explicacion.mock.calls.length;
    expect(antes).toBeGreaterThanOrEqual(2);
    f.componentInstance.visible.set(false);
    f.detectChanges();
    await vi.advanceTimersByTimeAsync(SONDEO_EXPLICACION_MS * 5);
    expect(api.explicacion.mock.calls.length).toBe(antes);
  });

  it('una explicación fallida dice el motivo, no muestra texto y deja intentar de nuevo', async () => {
    api.explicacion.mockResolvedValue(explicacion({ estado: 'FALLIDA', motivo: 'La suscripción de ChatGPT no respondió.' }));
    await montar();
    expect(texto()).toContain('No se pudo generar el análisis: La suscripción de ChatGPT no respondió.');
    expect(texto()).not.toContain('Los más flojos');
    api.pedirExplicacion.mockResolvedValue(explicacion({ estado: 'PENDIENTE', generadaEn: null }));
    boton('Intentar de nuevo')!.click();
    await asentar();
    expect(api.pedirExplicacion).toHaveBeenCalledWith('INSTAGRAM', '1', 'FLYER', 365, true);
  });

  it('una explicación bloqueada no muestra su texto, solo que no se pudo (AC-14)', async () => {
    api.explicacion.mockResolvedValue(explicacion({ estado: 'BLOQUEADA', motivo: 'Traía un número que no sale de las cifras.' }));
    await montar();
    expect(texto()).toContain('No se pudo generar un análisis confiable: Traía un número que no sale de las cifras.');
    expect(texto()).not.toContain('Enseñan algo');
    expect(texto()).not.toContain('Los mejores');
  });

  it('«Volver a generar» manda regenerar y no se queda con la explicación vieja', async () => {
    vi.useFakeTimers({ toFake: ['setTimeout', 'clearTimeout'] });
    const vieja = explicacion();
    api.explicacion.mockResolvedValue(vieja);
    f = TestBed.createComponent(Anfitrion);
    f.detectChanges();
    await vi.advanceTimersByTimeAsync(0);
    f.detectChanges();
    api.pedirExplicacion.mockResolvedValue(null);
    boton('Volver a generar')!.click();
    await vi.advanceTimersByTimeAsync(0);
    f.detectChanges();
    expect(api.pedirExplicacion).toHaveBeenCalledWith('INSTAGRAM', '1', 'FLYER', 365, true);
    expect(texto()).toContain('Estamos preparando el análisis');
    // El servidor todavía devuelve la vieja: se sigue esperando.
    await vi.advanceTimersByTimeAsync(SONDEO_EXPLICACION_MS);
    f.detectChanges();
    expect(texto()).toContain('Estamos preparando el análisis');
    // Cuando aparece la nueva, se muestra.
    api.explicacion.mockResolvedValue(explicacion({ id: 'e2', mejores: [{ texto: 'Texto nuevo de la IA.', publicacionIds: [] }] }));
    await vi.advanceTimersByTimeAsync(SONDEO_EXPLICACION_MS);
    f.detectChanges();
    expect(texto()).toContain('Texto nuevo de la IA.');
  });

  it('el 422 de pocas publicaciones se explica con las palabras de la pantalla', async () => {
    api.pedirExplicacion.mockRejectedValue(new HttpErrorResponse({ status: 422, error: { codigo: 'pocas_publicaciones' } }));
    await montar();
    boton('Explicar por qué')!.click();
    await asentar();
    expect(texto()).toContain('Todavía hay pocas publicaciones para sacar conclusiones.');
  });

  it('si no se puede leer la explicación guardada, lo dice sin tocar el resto', async () => {
    api.explicacion.mockRejectedValue(new HttpErrorResponse({ status: 500, error: { detail: 'El CRM no respondió' } }));
    await montar();
    expect(texto()).toContain('El CRM no respondió');
  });

  it('al cambiar de formato pide la explicación del otro formato', async () => {
    await montar();
    f.componentInstance.d.set(detalleFormato({ formato: 'VIDEO' }));
    f.detectChanges();
    await asentar();
    expect(api.explicacion).toHaveBeenLastCalledWith('INSTAGRAM', '1', 'VIDEO', 365);
    expect(texto()).toContain('Por qué funcionaron estos videos');
  });
});
