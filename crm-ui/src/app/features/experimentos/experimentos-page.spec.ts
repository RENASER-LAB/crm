import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { Experimento } from '../../core/experimentos/experimentos-api';
import { ExperimentosPage } from './experimentos-page';

const A = (e: Partial<Experimento> = {}): Experimento => ({
  id: 'e1', nombre: 'Saludo del paso 2', paso: 'Paso 2',
  variantes: [
    { clave: 'A', texto: 'Hola, ¿te cuento del evento?', envios: 100, medidos: 100, avanzaron: 20, tasa: 20 },
    { clave: 'B', texto: 'Hola {nombre}, ¿vienes?', envios: 100, medidos: 98, avanzaron: 40, tasa: 40.8 },
  ],
  veredicto: { estado: 'GANADORA', ganadora: 'B', faltan: 0 },
  ...e,
});

async function asentar(f: ComponentFixture<unknown>): Promise<void> {
  await f.whenStable();
  await new Promise((r) => setTimeout(r));
  f.detectChanges();
}

describe('ExperimentosPage (spec 043, U-03)', () => {
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  async function pintar(items: Experimento[] | 'error'): Promise<HTMLElement> {
    const f = TestBed.createComponent(ExperimentosPage);
    f.detectChanges();
    TestBed.tick();
    const r = http.expectOne('/api/admin/experimentos');
    if (items === 'error') r.flush({}, { status: 500, statusText: 'x' });
    else r.flush({ items });
    await asentar(f);
    return f.nativeElement as HTMLElement;
  }

  it('muestra por variante envíos, medidos, avanzaron y tasa, y marca la ganadora con palabras', async () => {
    const el = await pintar([A()]);
    const filas = el.querySelectorAll('[data-variante]');
    expect(filas.length).toBe(2);
    const b = el.querySelector('[data-variante="B"]')!;
    expect(b.textContent).toContain('100');
    expect(b.textContent).toContain('98');
    expect(b.textContent).toContain('40');
    expect(b.textContent).toContain('40.8%');
    expect(b.textContent).toContain('Ganadora');
    expect(el.querySelector('[data-variante="A"]')!.textContent).not.toContain('Ganadora');
    expect(el.querySelector('[data-veredicto]')!.textContent).toContain('Gana la variante B');
  });

  it('con pocos envíos dice cuántos faltan y no marca ganadora', async () => {
    const el = await pintar([A({ veredicto: { estado: 'EN_CURSO', ganadora: null, faltan: 1 } })]);
    expect(el.querySelector('[data-veredicto]')!.textContent).toContain('Faltan 1 envío por variante');
    expect(el.textContent).not.toContain('Ganadora');
  });

  it('una variante sin medidos muestra «—» en la tasa, nunca 0 %', async () => {
    const el = await pintar([A({ variantes: [{ clave: 'A', texto: 'x', envios: 5, medidos: 0, avanzaron: 0, tasa: null }, { clave: 'B', texto: 'y', envios: 5, medidos: 0, avanzaron: 0, tasa: null }] })]);
    expect(el.querySelector('[data-variante="A"]')!.textContent).toContain('—');
  });

  it('sin experimentos explica cómo se arma uno', async () => {
    const el = await pintar([]);
    expect(el.textContent).toContain('Todavía no hay pruebas A/B');
  });

  it('si falla, lo dice y deja reintentar', async () => {
    const el = await pintar('error');
    expect(el.querySelector('[role="alert"]')).not.toBeNull();
    expect(el.textContent).toContain('Reintentar');
  });
});
