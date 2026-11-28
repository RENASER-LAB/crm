import { TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { CapturasPendientes } from './capturas-pendientes';
import { PagosPorValidarApi } from './pagos-por-validar-api';
import { Sesion } from '../auth/sesion';
import { signal } from '@angular/core';

describe('CapturasPendientes (spec 042, U-06)', () => {
  const api = { listar: vi.fn() };
  const activa = signal(true);
  beforeEach(() => {
    vi.resetAllMocks();
    activa.set(true);
    TestBed.configureTestingModule({ providers: [{ provide: PagosPorValidarApi, useValue: api }, { provide: Sesion, useValue: { activa } }] });
  });

  it('cuenta las capturas por validar para el contador del menú', async () => {
    api.listar.mockResolvedValue([{ id: 'a' }, { id: 'b' }]);
    const c = TestBed.inject(CapturasPendientes);
    await c.consultar();
    expect(c.total()).toBe(2);
  });

  it('si el CRM no responde, el número se queda como estaba (no inventa un cero)', async () => {
    api.listar.mockResolvedValueOnce([{ id: 'a' }]).mockRejectedValueOnce(new Error('caído'));
    const c = TestBed.inject(CapturasPendientes);
    await c.consultar();
    await c.consultar();
    expect(c.total()).toBe(1);
  });

  it('sin sesión no pregunta y vuelve a cero', async () => {
    api.listar.mockResolvedValue([{ id: 'a' }]);
    const c = TestBed.inject(CapturasPendientes);
    await c.consultar();
    activa.set(false);
    await c.consultar();
    expect(c.total()).toBe(0);
    expect(api.listar).toHaveBeenCalledTimes(1);
  });
});
