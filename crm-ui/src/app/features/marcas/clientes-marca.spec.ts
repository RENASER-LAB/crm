import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { Marca } from '../../core/marcas/marcas';
import { ClientesMarca } from './clientes-marca';

const MARCA: Marca = { id: 'm1', nombre: 'Marca', slug: 'marca', iniciales: 'M', color: '#0f766e', archivada: false, cuentas: 1 };
const CLIENTE = { id: 'k1', telefono: '+51 999 ••• 222', nombre: 'Ana', programa: 'Curso A', compradoEn: '2026-10-03', origen: 'IMPORTACION' };
const INFORME = {
  simulacion: true, altas: 1, actualizaciones: 0, duplicadas: 1, rechazadas: 2,
  filas: [
    { fila: 2, resultado: 'ALTA', programa: 'Curso A' },
    { fila: 3, resultado: 'DUPLICADA', motivo: 'Repetida en la fila 2' },
    { fila: 4, resultado: 'RECHAZADA', motivo: 'Teléfono inválido' },
    { fila: 5, resultado: 'RECHAZADA', motivo: 'Fecha mal escrita' },
  ],
};
const RUTA = '/api/admin/marcas/m1/clientes';

async function asentar(f: ComponentFixture<unknown>): Promise<void> {
  await f.whenStable();
  await new Promise((r) => setTimeout(r));
  f.detectChanges();
}

describe('ClientesMarca (spec 040, C8)', () => {
  let http: HttpTestingController;
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  async function pintar(items: object[] = [CLIENTE], mensaje: string | null = 'Hola {nombre}', marca: Marca = MARCA): Promise<ComponentFixture<ClientesMarca>> {
    const f = TestBed.createComponent(ClientesMarca);
    f.componentRef.setInput('marca', marca);
    f.detectChanges();
    TestBed.tick();
    http.expectOne({ method: 'GET', url: RUTA }).flush({ items, total: items.length, tamano: 20 });
    http.expectOne({ method: 'GET', url: `${RUTA}/mensaje` }).flush({ mensaje });
    await asentar(f);
    return f;
  }
  const el = (f: ComponentFixture<ClientesMarca>) => f.nativeElement as HTMLElement;
  async function subir(f: ComponentFixture<ClientesMarca>, archivo: File): Promise<void> {
    const campo = el(f).querySelector<HTMLInputElement>('[name="lista"]')!;
    Object.defineProperty(campo, 'files', { value: [archivo], configurable: true });
    campo.dispatchEvent(new Event('change'));
    f.detectChanges();
  }

  it('lista a los clientes con el teléfono enmascarado y, sin ninguno, lo dice', async () => {
    const f = await pintar();
    expect(el(f).querySelector('[data-cliente="k1"]')?.textContent).toContain('+51 999 ••• 222');
    expect(el(f).querySelector('[data-cliente="k1"]')?.textContent).toContain('Importación');
    const g = await pintar([]);
    expect(el(g).textContent).toContain('Todavía no hay clientes');
  });

  it('simula primero, muestra el informe por fila con lo rechazado arriba y no escribe hasta confirmar', async () => {
    const f = await pintar();
    await subir(f, new File(['telefono,programa\n'], 'lista.csv', { type: 'text/csv' }));
    const r = http.expectOne({ method: 'POST', url: `${RUTA}/importacion?simular=true` });
    expect((r.request.body as FormData).get('archivo')).toBeInstanceOf(File);
    r.flush(INFORME);
    await asentar(f);
    const informe = el(f).querySelector('#informe-importacion')!;
    expect(informe.textContent).toContain('todavía no se escribió nada');
    expect(informe.textContent).toContain('1 nuevas · 0 para actualizar · 1 repetidas · 2 rechazadas');
    const filas = [...informe.querySelectorAll('tbody tr')].map((t) => t.getAttribute('data-fila'));
    expect(filas).toEqual(['4', '5', '3', '2']);
    expect(informe.querySelector('[data-fila="4"]')?.textContent).toContain('Teléfono inválido');
  });

  it('confirmar escribe lo válido y recarga la lista', async () => {
    const f = await pintar();
    await subir(f, new File(['x'], 'lista.csv', { type: 'text/csv' }));
    http.expectOne({ method: 'POST', url: `${RUTA}/importacion?simular=true` }).flush(INFORME);
    await asentar(f);
    el(f).querySelector<HTMLButtonElement>('#confirmar-importacion')!.click();
    f.detectChanges();
    http.expectOne({ method: 'POST', url: `${RUTA}/importacion?simular=false` }).flush({ ...INFORME, simulacion: false });
    await asentar(f);
    expect(el(f).querySelector('#informe-importacion')?.textContent).toContain('Listo, esto se escribió');
    TestBed.tick();
    http.expectOne({ method: 'GET', url: RUTA }).flush({ items: [CLIENTE], total: 1 });
    await asentar(f);
  });

  it('con todo rechazado no deja confirmar', async () => {
    const f = await pintar();
    await subir(f, new File(['x'], 'lista.csv', { type: 'text/csv' }));
    http.expectOne({ method: 'POST', url: `${RUTA}/importacion?simular=true` }).flush({ ...INFORME, altas: 0, duplicadas: 0, filas: [INFORME.filas[2]] });
    await asentar(f);
    expect(el(f).querySelector<HTMLButtonElement>('#confirmar-importacion')!.disabled).toBe(true);
  });

  it('un .xlsx no se manda y dice cómo guardarlo como CSV', async () => {
    const f = await pintar();
    await subir(f, new File(['x'], 'lista.xlsx'));
    expect(el(f).querySelector('[role="alert"]')?.textContent).toContain('CSV UTF-8');
  });

  it('más de 5 000 filas se explica con la respuesta del CRM', async () => {
    const f = await pintar();
    await subir(f, new File(['x'], 'lista.csv', { type: 'text/csv' }));
    http.expectOne({ method: 'POST', url: `${RUTA}/importacion?simular=true` }).flush({ code: 'demasiadas_filas' }, { status: 422, statusText: 'Unprocessable' });
    await asentar(f);
    expect(el(f).querySelector('[role="alert"]')?.textContent).toContain('más de 5000 filas');
  });

  it('guarda el mensaje para clientes; vacío vuelve al saludo neutro', async () => {
    const f = await pintar();
    const t = el(f).querySelector<HTMLTextAreaElement>('[name="mensajeCliente"]')!;
    expect(t.value).toBe('Hola {nombre}');
    t.value = '';
    t.dispatchEvent(new Event('input'));
    el(f).querySelector<HTMLButtonElement>('#guardar-mensaje')!.click();
    f.detectChanges();
    const r = http.expectOne({ method: 'PUT', url: `${RUTA}/mensaje` });
    expect(r.request.body).toEqual({ mensaje: null });
    r.flush({ mensaje: null });
    await asentar(f);
    expect(el(f).textContent).toContain('Guardado.');
  });

  it('busca por texto pidiendo la lista de nuevo', async () => {
    const f = await pintar();
    const q = el(f).querySelector<HTMLInputElement>('#c-q')!;
    q.value = 'curso';
    q.dispatchEvent(new Event('change'));
    f.detectChanges();
    TestBed.tick();
    http.expectOne({ method: 'GET', url: `${RUTA}?q=curso` }).flush({ items: [], total: 0 });
    await asentar(f);
  });
});
