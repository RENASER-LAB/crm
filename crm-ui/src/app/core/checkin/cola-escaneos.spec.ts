// IndexedDB real, no una simulación: estas pruebas ejercitan el mismo camino
// que corre en el celular de la puerta.
import 'fake-indexeddb/auto';

import { TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { Api } from '../api/api';
import { apiCheckinScanLotePost } from '../api/fn/operations/api-checkin-scan-lote-post';
import { ScanResult } from '../api/models/scan-result';
import { ColaEscaneos } from './cola-escaneos';
import { abrirDb } from './db';

const DISPOSITIVO = 'puerta-1';

function resultado(token: string, r: ScanResult['resultado'] = 'VALIDO'): ScanResult {
  return { token, resultado: r };
}

describe('ColaEscaneos', () => {
  let cola: ColaEscaneos;
  let invoke: ReturnType<typeof vi.fn>;

  /** Instancia nueva contra la MISMA base: equivale a reabrir la aplicación. */
  async function reabrirLaApp(): Promise<ColaEscaneos> {
    TestBed.resetTestingModule();
    TestBed.configureTestingModule({ providers: [{ provide: Api, useValue: { invoke } }] });
    const nueva = TestBed.inject(ColaEscaneos);
    await nueva.iniciar();
    return nueva;
  }

  beforeEach(async () => {
    const db = await abrirDb();
    await db.clear('cola');
    await db.clear('escaneados');

    invoke = vi.fn();
    Object.defineProperty(navigator, 'onLine', { configurable: true, get: () => true });
    cola = await reabrirLaApp();
  });

  it('persiste en el dispositivo', () => {
    expect(cola.persiste()).toBe(true);
  });

  it('cuenta lo que queda por enviar', async () => {
    await cola.encolar('a.1', DISPOSITIVO, '2026-09-16T10:00:00Z');
    await cola.encolar('b.2', DISPOSITIVO, '2026-09-16T10:01:00Z');
    expect(cola.pendientes()).toBe(2);
  });

  it('cerrar la aplicación a mitad de la cola no pierde ingresos', async () => {
    // Es el cuarto criterio de terminado de P3, y ahora lo comprueba una
    // prueba en vez de alguien acordándose de hacerlo a mano en un celular.
    Object.defineProperty(navigator, 'onLine', { configurable: true, get: () => false });
    await cola.encolar('a.1', DISPOSITIVO, '2026-09-16T10:00:00Z');

    const trasReabrir = await reabrirLaApp();

    expect(trasReabrir.pendientes()).toBe(1);
  });

  it('sin red no intenta sincronizar', async () => {
    Object.defineProperty(navigator, 'onLine', { configurable: true, get: () => false });
    await cola.encolar('a.1', DISPOSITIVO, '2026-09-16T10:00:00Z');

    expect(await cola.sincronizar()).toEqual([]);
    expect(invoke).not.toHaveBeenCalled();
    expect(cola.pendientes()).toBe(1);
  });

  it('envía la hora del escaneo, no la del envío', async () => {
    // Es lo que hace que un ingreso registrado sin red conserve la hora real
    // en que la persona pasó por la puerta.
    await cola.encolar('a.1', DISPOSITIVO, '2026-09-16T10:00:00Z');
    invoke.mockResolvedValueOnce([resultado('a.1')]);

    await cola.sincronizar();

    const [, params] = invoke.mock.calls[0];
    expect(params.body[0].escaneadoEn).toBe('2026-09-16T10:00:00Z');
    expect(params.body[0].dispositivoId).toBe(DISPOSITIVO);
  });

  it('usa el endpoint de lote al sincronizar', async () => {
    await cola.encolar('a.1', DISPOSITIVO, '2026-09-16T10:00:00Z');
    invoke.mockResolvedValueOnce([resultado('a.1')]);

    await cola.sincronizar();

    expect(invoke.mock.calls[0][0]).toBe(apiCheckinScanLotePost);
  });

  it('correlaciona por token aunque el servidor conteste en otro orden', async () => {
    await cola.encolar('a.1', DISPOSITIVO, '2026-09-16T10:00:00Z');
    await cola.encolar('b.2', DISPOSITIVO, '2026-09-16T10:01:00Z');
    // Si se correlacionara por posición, esto daría por enviado el equivocado.
    invoke.mockResolvedValueOnce([resultado('b.2'), resultado('a.1')]);

    await cola.sincronizar();

    expect(cola.pendientes()).toBe(0);
  });

  it('cae al orden del arreglo si el servidor omite el token', async () => {
    // `ScanResult.token` es opcional en el contrato. Pedido abierto a P2 para
    // volverlo obligatorio; mientras tanto este camino tiene que funcionar.
    await cola.encolar('a.1', DISPOSITIVO, '2026-09-16T10:00:00Z');
    await cola.encolar('b.2', DISPOSITIVO, '2026-09-16T10:01:00Z');
    invoke.mockResolvedValueOnce([{ resultado: 'VALIDO' }, { resultado: 'YA_ESCANEADO' }]);

    await cola.sincronizar();

    expect(cola.pendientes()).toBe(0);
  });

  it('conserva lo que el servidor no confirmó', async () => {
    // Si el lote vuelve incompleto, ese ingreso no puede darse por enviado.
    await cola.encolar('a.1', DISPOSITIVO, '2026-09-16T10:00:00Z');
    await cola.encolar('b.2', DISPOSITIVO, '2026-09-16T10:01:00Z');
    invoke.mockResolvedValueOnce([resultado('a.1')]);

    await cola.sincronizar();

    expect(cola.pendientes()).toBe(1);
  });

  it('si el envío falla, nada se pierde', async () => {
    await cola.encolar('a.1', DISPOSITIVO, '2026-09-16T10:00:00Z');
    invoke.mockRejectedValueOnce(new Error('red caída'));

    expect(await cola.sincronizar()).toEqual([]);
    expect(cola.pendientes()).toBe(1);
  });

  describe('lista local de ya escaneados', () => {
    it('recuerda un ticket y su hora de entrada', async () => {
      await cola.registrarLocal({ ticketId: 't-1', escaneadoEn: '2026-09-16T10:00:00Z' });
      expect((await cola.escaneoLocalDe('t-1'))?.escaneadoEn).toBe('2026-09-16T10:00:00Z');
    });

    it('sobrevive a reabrir la aplicación', async () => {
      // De aquí sale el amarillo con hora cuando alguien vuelve a pasar el
      // mismo código y no hay red.
      await cola.registrarLocal({ ticketId: 't-1', escaneadoEn: '2026-09-16T10:00:00Z' });
      const trasReabrir = await reabrirLaApp();
      expect((await trasReabrir.escaneoLocalDe('t-1'))?.escaneadoEn).toBe('2026-09-16T10:00:00Z');
    });

    it('un ticket desconocido no devuelve nada', async () => {
      expect(await cola.escaneoLocalDe('nunca-visto')).toBeUndefined();
    });

    it('guarda el nombre cuando el servidor lo entrega', async () => {
      // El token no lleva PII, así que el nombre solo llega del servidor. Una
      // vez guardado, un segundo escaneo sin red ya puede mostrarlo.
      await cola.registrarLocal({ ticketId: 't-1', escaneadoEn: '2026-09-16T10:00:00Z', nombre: 'Ana Quispe' });
      expect((await cola.escaneoLocalDe('t-1'))?.nombre).toBe('Ana Quispe');
    });
  });
});
