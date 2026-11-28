import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { FilaTablero, Tablero } from '../../core/tablero/tablero-api';
import { TableroPage } from './tablero-page';

const fila = (f: Partial<FilaTablero> = {}): FilaTablero => ({
  id: 'c1', nombre: 'Campaña de noviembre', leads: 20, respuesta: 14, respuestaPct: 70, calientes: 6, vip: 3, confirmados: 5, asistentes: 4,
  citas: 2, ventas: 2, ingresos: 300, gasto: 400, ...f,
});
const TABLERO: Tablero = {
  desde: '2026-10-27', hasta: '2026-11-26',
  campanas: [
    fila({ anuncios: [fila({ id: 'v1', nombre: 'Anuncio A', codigo: 'abc12', leads: 12, ventas: 1, gasto: 250 }), fila({ id: 'v2', nombre: 'Anuncio B', codigo: 'def34', leads: 8, ventas: 1, gasto: 150 })] }),
    fila({ id: 'c2', nombre: 'Campaña sin gasto', gasto: null, anuncios: [] }),
    fila({ id: 'c3', nombre: 'Campaña sin ventas', ventas: 0, ingresos: 0, anuncios: [] }),
  ],
};

/** Deja correr los `resource`: no usa `whenStable`, que espera para siempre una petición abierta. */
async function asentar(f: ComponentFixture<unknown>): Promise<void> {
  for (let i = 0; i < 3; i++) {
    await new Promise((r) => setTimeout(r));
    TestBed.tick();
    f.detectChanges();
  }
}

describe('TableroPage (spec 043, U-06)', () => {
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  async function pintar(tablero: Tablero = TABLERO): Promise<{ f: ComponentFixture<TableroPage>; el: HTMLElement }> {
    const f = TestBed.createComponent(TableroPage);
    f.detectChanges();
    TestBed.tick();
    http.expectOne('/api/admin/marcas').flush([{ id: 'm1', nombre: 'Escuela Renaser', slug: 'e', iniciales: 'ER', color: '#000', archivada: false, cuentas: 0 }]);
    await asentar(f);
    TestBed.tick();
    http.expectOne((q) => q.url === '/api/admin/tablero' && q.params.get('marcaId') === 'm1').flush(tablero);
    await asentar(f);
    return { f, el: f.nativeElement as HTMLElement };
  }

  it('una fila por campaña con las 9 cifras', async () => {
    const { el } = await pintar();
    const c = el.querySelector('[data-campana="c1"]')!;
    for (const k of ['leads', 'respuesta', 'calientes', 'vip', 'confirmados', 'asistentes', 'citas', 'ventas', 'costo']) {
      expect(c.querySelector(`[data-cifra="${k}"]`), k).not.toBeNull();
    }
    expect(c.querySelector('[data-cifra="leads"]')!.textContent).toContain('20');
    expect(c.querySelector('[data-cifra="respuesta"]')!.textContent).toContain('14');
    expect(c.querySelector('[data-cifra="respuesta"]')!.textContent).toContain('70%');
    expect(c.querySelector('[data-cifra="costo"]')!.textContent).toContain('S/ 200.00');
  });

  it('los anuncios de la campaña se despliegan con su código y las mismas cifras', async () => {
    const { el } = await pintar();
    const anuncios = el.querySelectorAll('[data-campana="c1"] [data-anuncio]');
    expect(anuncios.length).toBe(2);
    expect(anuncios[0].textContent).toContain('abc12');
    expect(anuncios[0].querySelector('[data-cifra="costo"]')!.textContent).toContain('S/ 250.00');
  });

  it('dice «sin gasto» y «sin ventas» en vez de inventar un costo', async () => {
    const { el } = await pintar();
    expect(el.querySelector('[data-campana="c2"] [data-cifra="costo"]')!.textContent).toContain('sin gasto');
    expect(el.querySelector('[data-campana="c3"] [data-cifra="costo"]')!.textContent).toContain('sin ventas');
  });

  it('las definiciones de las cifras están a la vista', async () => {
    const { el } = await pintar();
    const d = el.querySelector('[data-definiciones]')!;
    expect(d.textContent).toContain('Lead');
    expect(d.textContent).toContain('Venta');
    expect(d.textContent).toMatch(/pagada.*etapa Cliente|etapa Cliente.*pagada/);   // A-06: órdenes pagadas y etapa Cliente
    expect(d.textContent).toContain('Costo por venta');
  });

  it('cambiar el rango vuelve a pedir el tablero con las fechas', async () => {
    const { f, el } = await pintar();
    [...el.querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.trim() === '7 días')!.click();
    await asentar(f);
    const r = http.expectOne((q) => q.url === '/api/admin/tablero');
    expect(r.request.params.get('hasta')! >= r.request.params.get('desde')!).toBe(true);
    r.flush({ ...TABLERO, campanas: [] });
    await asentar(f);
    expect(el.textContent).toContain('Todavía no hay campañas');
  });

  it('cargar gasto manda campaña, día y monto en soles y refresca el tablero', async () => {
    const { f, el } = await pintar();
    const set = (n: string, v: string) => {
      const c = el.querySelector<HTMLInputElement | HTMLSelectElement>(`[name="${n}"]`)!;
      c.value = v;
      c.dispatchEvent(new Event(c instanceof HTMLSelectElement ? 'change' : 'input'));
    };
    set('gasto-objetivo', 'c1|');
    set('gasto-dia', '2026-11-20');
    set('gasto-monto', '120.5');
    f.detectChanges();
    el.querySelector<HTMLButtonElement>('[data-cargar-gasto]')!.click();
    const r = http.expectOne({ method: 'PUT', url: '/api/admin/tablero/gasto' });
    expect(r.request.body).toEqual({ campanaId: 'c1', varianteId: null, dia: '2026-11-20', monto: 120.5 });
    r.flush(r.request.body);
    await asentar(f);
    http.expectOne((q) => q.url === '/api/admin/tablero').flush(TABLERO);
    await asentar(f);
    expect(el.textContent).toContain('Gasto guardado');
  });

  it('un monto vacío o negativo no se manda', async () => {
    const { f, el } = await pintar();
    const m = el.querySelector<HTMLInputElement>('[name="gasto-monto"]')!;
    m.value = '-5';
    m.dispatchEvent(new Event('input'));
    f.detectChanges();
    expect(el.querySelector<HTMLButtonElement>('[data-cargar-gasto]')!.disabled).toBe(true);
  });

  it('en móvil no hay tabla ancha: las cifras van en cuadrícula que se parte', async () => {
    const { el } = await pintar();
    expect(el.querySelector('table')).toBeNull();
  });
});
