import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { Sesion } from '../../core/auth/sesion';
import { Cambio, CoachApi, Informe } from '../../core/coach/coach-api';
import { InformesNuevos } from '../../core/coach/informes-nuevos';
import { InformesPage } from './informes-page';

const cambio = (id: string, estado: Cambio['estado'] = 'PROPUESTO'): Cambio => ({
  id, tipo: 'INSTRUCCIONES_DEL_AGENTE', titulo: 'Cambio ' + id, antes: 'a', despues: 'b', cifra: 'cifra', estado,
});
const informe = (i: Partial<Informe> = {}): Informe => ({
  id: 'i1', marcaId: 'm1', marcaNombre: 'Escuela Renaser', semana: '2026-11-23', estado: 'LISTO', resumen: 'La respuesta subió 5 puntos.',
  nuevo: false, cambios: [cambio('c1'), cambio('c2'), cambio('c3')], ...i,
});

async function asentar(f: ComponentFixture<unknown>): Promise<void> {
  await f.whenStable();
  await new Promise((r) => setTimeout(r));
  f.detectChanges();
}

describe('InformesPage (spec 043, U-04)', () => {
  const api = { informes: vi.fn(), informe: vi.fn(), regenerar: vi.fn() };
  const nuevos = { consultar: vi.fn(async () => undefined) };
  beforeEach(() => {
    vi.resetAllMocks();
    nuevos.consultar.mockResolvedValue(undefined);
    TestBed.configureTestingModule({ providers: [{ provide: CoachApi, useValue: api }, { provide: InformesNuevos, useValue: nuevos }] });
  });

  let fixture: ComponentFixture<InformesPage>;
  async function pintar(items: Informe[]): Promise<HTMLElement> {
    api.informes.mockResolvedValue(items);
    fixture = TestBed.createComponent(InformesPage);
    fixture.detectChanges();
    await asentar(fixture);
    return fixture.nativeElement as HTMLElement;
  }

  it('muestra el informe más reciente con sus 3 cambios y el resumen', async () => {
    const el = await pintar([informe()]);
    expect(el.textContent).toContain('Escuela Renaser');
    expect(el.textContent).toContain('La respuesta subió 5 puntos.');
    expect(el.querySelectorAll('app-cambio-card').length).toBe(3);
  });

  it('el resto de semanas queda plegado', async () => {
    const el = await pintar([informe(), informe({ id: 'i0', semana: '2026-11-16' })]);
    expect(el.querySelectorAll('details[data-anterior]').length).toBe(1);
  });

  it('sin modelo muestra las cifras y dice que no hay cambios', async () => {
    const el = await pintar([informe({ estado: 'SIN_MODELO', cambios: [] })]);
    expect(el.textContent).toContain('Sin cambios esta semana');
    expect(el.querySelectorAll('app-cambio-card').length).toBe(0);
  });

  it('al abrir marca como leído lo nuevo y avisa al globo del menú', async () => {
    api.informe.mockResolvedValue(informe({ nuevo: false }));
    await pintar([informe({ nuevo: true })]);
    expect(api.informe).toHaveBeenCalledWith('i1');
    expect(nuevos.consultar).toHaveBeenCalled();
  });

  it('sin informes explica cuándo llega el primero', async () => {
    const el = await pintar([]);
    expect(el.textContent).toContain('Todavía no hay informes');
    expect(el.textContent).toContain('lunes');
  });

  it('pedir otro informe de la semana lo reemplaza', async () => {
    api.regenerar.mockResolvedValue(informe({ resumen: 'Nuevo resumen' }));
    const el = await pintar([informe()]);
    [...el.querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.includes('Pedir otro informe'))!.click();
    await asentar(fixture);
    expect(api.regenerar).toHaveBeenCalledTimes(1);
    expect(el.textContent).toContain('Nuevo resumen');
  });
});
describe('InformesNuevos (spec 043, A-08: el aviso es solo en la consola)', () => {
  it('cuenta los informes sin abrir', async () => {
    const api = { informes: vi.fn(async () => [informe({ nuevo: true }), informe({ id: 'i2', nuevo: false })]) };
    TestBed.configureTestingModule({ providers: [{ provide: CoachApi, useValue: api }, { provide: Sesion, useValue: { activa: signal(true) } }] });
    const n = TestBed.inject(InformesNuevos);
    await n.consultar();
    expect(n.total()).toBe(1);
  });
});
