import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { Marca } from '../../core/marcas/marcas';
import { CoachMarca } from './coach-marca';

const MARCA: Marca = { id: 'm1', nombre: 'Marca de prueba', slug: 'marca', iniciales: 'MP', color: '#0f766e', archivada: false, cuentas: 0 };
const URL = '/api/admin/marcas/m1/coach';

async function asentar(f: ComponentFixture<unknown>): Promise<void> {
  await f.whenStable();
  await new Promise((r) => setTimeout(r));
  f.detectChanges();
}

describe('CoachMarca (spec 043, U-05)', () => {
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  async function pintar(datos: object, marca: Marca = MARCA): Promise<{ f: ComponentFixture<CoachMarca>; el: HTMLElement }> {
    const f = TestBed.createComponent(CoachMarca);
    f.componentRef.setInput('marca', marca);
    f.detectChanges();
    TestBed.tick();
    http.expectOne({ method: 'GET', url: URL }).flush(datos);
    await asentar(f);
    return { f, el: f.nativeElement as HTMLElement };
  }
  const casilla = (el: HTMLElement, n: string) => el.querySelector<HTMLInputElement>(`[name="${n}"]`)!;

  it('nacen apagados y avisa que el modelo solo se usa si Ricardo lo enciende', async () => {
    const { el } = await pintar({ califica: false, informe: false });
    expect(casilla(el, 'califica').checked).toBe(false);
    expect(casilla(el, 'informe').checked).toBe(false);
    expect(el.textContent).toContain('solo si Ricardo lo enciende');
  });

  it('guardar queda deshabilitado hasta cambiar algo y manda los dos interruptores', async () => {
    const { f, el } = await pintar({ califica: false, informe: false });
    const guardar = el.querySelector<HTMLButtonElement>('button.primary')!;
    expect(guardar.disabled).toBe(true);
    casilla(el, 'califica').click();
    f.detectChanges();
    expect(guardar.disabled).toBe(false);
    guardar.click();
    const r = http.expectOne({ method: 'PUT', url: URL });
    expect(r.request.body).toEqual({ califica: true, informe: false });
    r.flush({ califica: true, informe: false });
    await asentar(f);
    expect(el.textContent).toContain('Guardado');
    expect(guardar.disabled).toBe(true);
  });

  it('una marca archivada no se puede cambiar', async () => {
    const { el } = await pintar({ califica: true, informe: true }, { ...MARCA, archivada: true });
    expect(casilla(el, 'califica').disabled).toBe(true);
  });

  it('si no tiene permiso lo dice en llano', async () => {
    const { f, el } = await pintar({ califica: false, informe: false });
    casilla(el, 'informe').click();
    f.detectChanges();
    el.querySelector<HTMLButtonElement>('button.primary')!.click();
    http.expectOne({ method: 'PUT', url: URL }).flush({}, { status: 403, statusText: 'x' });
    await asentar(f);
    expect(el.querySelector('[role="alert"]')!.textContent).toContain('permiso');
  });
});
