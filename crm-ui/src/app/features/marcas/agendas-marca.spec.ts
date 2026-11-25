import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { Marca } from '../../core/marcas/marcas';
import { AgendasMarca } from './agendas-marca';

const MARCA: Marca = { id: 'm1', nombre: 'Marca', slug: 'marca', iniciales: 'M', color: '#0f766e', archivada: false, cuentas: 1 };
const AGENDA = { id: 'a1', marcaId: 'm1', nombre: 'Asesoría', responsable: 'Kelin', duracionMin: 30, activa: false };

async function asentar(f: ComponentFixture<unknown>): Promise<void> {
  await f.whenStable();
  await new Promise((r) => setTimeout(r));
  f.detectChanges();
}

describe('AgendasMarca (spec 040, C7)', () => {
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])] });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  async function pintar(lista: unknown[]): Promise<ComponentFixture<AgendasMarca>> {
    const f = TestBed.createComponent(AgendasMarca);
    f.componentRef.setInput('marca', MARCA);
    f.detectChanges();
    TestBed.tick();
    http.expectOne({ method: 'GET', url: '/api/admin/marcas/m1/agendas' }).flush(lista);
    http.expectOne('/api/admin/eventos/numeros-propuestos?marcaId=m1').flush([{ cuentaId: 'c1', nombre: 'Ventas', numeroVisible: '+51 999 111 222' }]);
    await asentar(f);
    return f;
  }
  const el = (f: ComponentFixture<AgendasMarca>) => f.nativeElement as HTMLElement;
  function escribir(f: ComponentFixture<AgendasMarca>, nombre: string, valor: string): void {
    const c = el(f).querySelector<HTMLInputElement>(`[name="${nombre}"]`)!;
    c.value = valor;
    c.dispatchEvent(new Event('input'));
    f.detectChanges();
  }

  it('lista las agendas con su estado y, sin ninguna, lo dice', async () => {
    const f = await pintar([AGENDA]);
    expect(el(f).querySelector('[data-agenda="Asesoría"]')?.textContent).toContain('Sin activar');
    expect(el(f).querySelector('a')?.getAttribute('href')).toBe('/agendas/a1');
    const g = await pintar([]);
    expect(el(g).textContent).toContain('Todavía no hay agendas');
  });

  it('crea una agenda pidiendo lo mínimo y abre su detalle', async () => {
    const f = await pintar([]);
    const ir = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    el(f).querySelector<HTMLButtonElement>('#nueva-agenda')!.click();
    f.detectChanges();
    el(f).querySelector<HTMLButtonElement>('button[type="submit"]')!.click();
    f.detectChanges();
    expect(el(f).querySelector('[role="alert"]')?.textContent).toContain('nombre');
    escribir(f, 'nombre', 'Asesoría');
    escribir(f, 'responsable', 'Kelin');
    const n = el(f).querySelector<HTMLSelectElement>('[name="cuentaId"]')!;
    n.value = 'c1';
    n.dispatchEvent(new Event('change'));
    el(f).querySelector<HTMLButtonElement>('button[type="submit"]')!.click();
    f.detectChanges();
    const r = http.expectOne({ method: 'POST', url: '/api/admin/marcas/m1/agendas' });
    expect(r.request.body).toMatchObject({ nombre: 'Asesoría', responsable: 'Kelin', duracionMin: 30, cuentaId: 'c1', zona: 'America/Lima', diasAdelante: 14, avisoLargoMin: 1440, avisoCortoMin: 60 });
    r.flush({ ...AGENDA });
    await asentar(f);
    expect(ir).toHaveBeenCalledWith(['/agendas', 'a1']);
  });
});
