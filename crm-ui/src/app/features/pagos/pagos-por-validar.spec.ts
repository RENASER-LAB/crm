import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { CapturaPorValidar, PagosPorValidarApi } from '../../core/pagos/pagos-por-validar-api';
import { CapturasPendientes } from '../../core/pagos/capturas-pendientes';
import { PagosPorValidar } from './pagos-por-validar';

const A: CapturaPorValidar = { id: 'k1', marcaId: 'm1', persona: 'Rosa', evento: 'Taller de pago', monto: 30, moneda: 'PEN', recibidaEn: new Date(Date.now() - 12 * 60_000).toISOString(), conImagen: true, ordenId: 'o1' };
const B: CapturaPorValidar = { id: 'k2', marcaId: 'm1', persona: 'Luis', evento: 'Taller de pago', monto: 45.5, moneda: 'PEN', recibidaEn: new Date(Date.now() - 3 * 3_600_000).toISOString(), conImagen: false, ordenId: null };

describe('PagosPorValidar (spec 042, U-04)', () => {
  const api = { listar: vi.fn(), archivo: vi.fn(), validar: vi.fn(), rechazar: vi.fn() };
  const pendientes = { consultar: vi.fn() };

  beforeEach(() => {
    vi.resetAllMocks();
    api.listar.mockResolvedValue([A, B]);
    api.archivo.mockResolvedValue(new Blob(['x'], { type: 'image/png' }));
    api.validar.mockResolvedValue({});
    api.rechazar.mockResolvedValue({});
    URL.createObjectURL = vi.fn(() => 'blob:captura');
    URL.revokeObjectURL = vi.fn();
    TestBed.configureTestingModule({ providers: [{ provide: PagosPorValidarApi, useValue: api }, { provide: CapturasPendientes, useValue: pendientes }] });
  });

  async function pintar(): Promise<{ f: ComponentFixture<PagosPorValidar>; el: HTMLElement }> {
    const f = TestBed.createComponent(PagosPorValidar);
    f.detectChanges();
    await asentar(f);
    return { f, el: f.nativeElement as HTMLElement };
  }
  async function asentar(f: ComponentFixture<unknown>): Promise<void> {
    await f.whenStable();
    await new Promise((r) => setTimeout(r));
    f.detectChanges();
  }
  const fila = (el: HTMLElement, id: string) => el.querySelector<HTMLElement>(`[data-captura="${id}"]`)!;
  const boton = (e: HTMLElement, texto: string) => [...e.querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.trim().startsWith(texto))!;

  it('lista cada captura con primer nombre, evento, monto, antigüedad y vista previa; sin imagen lo dice', async () => {
    const { el } = await pintar();
    const a = fila(el, 'k1');
    expect(a.textContent).toContain('Rosa');
    expect(a.textContent).toContain('Taller de pago');
    expect(a.textContent).toContain('S/ 30.00');
    expect(a.textContent).toContain('hace 12 min');
    expect(a.querySelector('img')?.getAttribute('src')).toBe('blob:captura');
    expect(api.archivo).toHaveBeenCalledWith('k1');
    expect(fila(el, 'k2').querySelector('img')).toBeNull();
    expect(fila(el, 'k2').textContent).toContain('WhatsApp');
    expect(fila(el, 'k2').textContent).toContain('S/ 45.50');
  });

  it('sin capturas dice que no hay nada por validar', async () => {
    api.listar.mockResolvedValue([]);
    const { el } = await pintar();
    expect(el.textContent).toContain('No hay pagos por validar');
  });

  it('«Validar pago» pide confirmar el monto y solo al confirmar valida, con una clave', async () => {
    const { f, el } = await pintar();
    boton(fila(el, 'k1'), 'Validar pago').click();
    f.detectChanges();
    expect(fila(el, 'k1').textContent).toContain('¿Confirmas que S/ 30.00 llegó?');
    expect(api.validar).not.toHaveBeenCalled();
    boton(fila(el, 'k1'), 'Sí, validar').click();
    await asentar(f);
    expect(api.validar).toHaveBeenCalledTimes(1);
    expect(api.validar.mock.calls[0][0]).toBe('k1');
    expect(typeof api.validar.mock.calls[0][1]).toBe('string');
    expect(el.querySelector('[data-captura="k1"]')).toBeNull();
    expect(el.querySelector('[data-captura="k2"]')).not.toBeNull();
    expect(el.textContent).toContain('Pago validado');
    expect(pendientes.consultar).toHaveBeenCalled();
  });

  it('«No» cancela la confirmación sin tocar el pago', async () => {
    const { f, el } = await pintar();
    boton(fila(el, 'k1'), 'Validar pago').click();
    f.detectChanges();
    boton(fila(el, 'k1'), 'No').click();
    f.detectChanges();
    expect(api.validar).not.toHaveBeenCalled();
    expect(boton(fila(el, 'k1'), 'Validar pago')).toBeDefined();
  });

  it('doble clic en «Sí, validar» valida una sola vez', async () => {
    let soltar!: () => void;
    api.validar.mockImplementation(() => new Promise<void>((r) => (soltar = r)));
    const { f, el } = await pintar();
    boton(fila(el, 'k1'), 'Validar pago').click();
    f.detectChanges();
    const si = boton(fila(el, 'k1'), 'Sí, validar');
    si.click();
    si.click();
    f.detectChanges();
    expect(api.validar).toHaveBeenCalledTimes(1);
    soltar();
    await asentar(f);
  });

  it('si falla, reintentar usa la misma clave (no valida dos veces) y el error sale en llano', async () => {
    api.validar.mockRejectedValueOnce(new HttpErrorResponse({ status: 0 }));
    const { f, el } = await pintar();
    boton(fila(el, 'k1'), 'Validar pago').click();
    f.detectChanges();
    boton(fila(el, 'k1'), 'Sí, validar').click();
    await asentar(f);
    expect(fila(el, 'k1').querySelector('[role="alert"]')?.textContent).toContain('conexión');
    boton(fila(el, 'k1'), 'Sí, validar').click();
    await asentar(f);
    expect(api.validar).toHaveBeenCalledTimes(2);
    expect(api.validar.mock.calls[1][1]).toBe(api.validar.mock.calls[0][1]);
  });

  it('sin cupo lo explica y la captura queda para decidir; sin permiso lo dice', async () => {
    api.validar.mockRejectedValueOnce(new HttpErrorResponse({ status: 409, error: { code: 'sin_cupo' } }));
    const { f, el } = await pintar();
    boton(fila(el, 'k1'), 'Validar pago').click();
    f.detectChanges();
    boton(fila(el, 'k1'), 'Sí, validar').click();
    await asentar(f);
    expect(fila(el, 'k1').querySelector('[role="alert"]')?.textContent).toContain('No hay cupo');
    api.validar.mockRejectedValueOnce(new HttpErrorResponse({ status: 403 }));
    boton(fila(el, 'k2'), 'Validar pago').click();
    f.detectChanges();
    boton(fila(el, 'k2'), 'Sí, validar').click();
    await asentar(f);
    expect(fila(el, 'k2').querySelector('[role="alert"]')?.textContent).toContain('permiso');
  });

  it('«Rechazar» pide un motivo, explica qué pasa con la orden y manda el motivo', async () => {
    const { f, el } = await pintar();
    boton(fila(el, 'k1'), 'Rechazar').click();
    f.detectChanges();
    expect(fila(el, 'k1').textContent).toContain('confirma con la pasarela');
    expect(fila(el, 'k1').textContent).toContain('libera el cupo');
    const enviar = boton(fila(el, 'k1'), 'Rechazar captura');
    expect(enviar.disabled).toBe(true);
    const campo = fila(el, 'k1').querySelector<HTMLInputElement>('[name="motivo"]')!;
    campo.value = 'No se ve el monto';
    campo.dispatchEvent(new Event('input'));
    f.detectChanges();
    expect(enviar.disabled).toBe(false);
    enviar.click();
    await asentar(f);
    expect(api.rechazar).toHaveBeenCalledWith('k1', 'No se ve el monto', expect.any(String));
    expect(el.querySelector('[data-captura="k1"]')).toBeNull();
    expect(el.textContent).toContain('Captura rechazada');
  });

  it('si no carga, lo dice con un «Reintentar»', async () => {
    api.listar.mockRejectedValueOnce(new HttpErrorResponse({ status: 503 }));
    const { f, el } = await pintar();
    expect(el.querySelector('[role="alert"]')).not.toBeNull();
    boton(el, 'Reintentar').click();
    await asentar(f);
    expect(el.querySelector('[data-captura="k1"]')).not.toBeNull();
  });
});
