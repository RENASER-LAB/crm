import { HttpErrorResponse } from '@angular/common/http';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it, vi } from 'vitest';
import { CONSOLA, Seguimiento, SeguimientosApi } from '../../core/seguimientos/seguimientos-api';
import { SeguimientosPersona } from './seguimientos-persona';

/**
 * Casos portados de `conversation-ui/src/app/seguimiento/seguimiento.spec.ts` (spec 011, R1):
 * 409 recarga sin reintentar, «Verificar» con la misma clave y cuerpo, alta repetida sin duplicar.
 */
describe('SeguimientosPersona', () => {
  const futuro = '2099-10-03T12:00:00+00:00';
  const tarea: Seguimiento = {
    id: 't1', source_operation_id: 's', conversation_id: 'c1', responsable: CONSOLA,
    vencimiento: futuro, evidencia: 'Llamar a Rosa', estado: 'ASIGNADA', revision: 2,
  };
  const api = { listar: vi.fn(), crear: vi.fn(), cambiar: vi.fn(), conversacionDe: vi.fn() };
  let fixture: ComponentFixture<SeguimientosPersona>;
  let cmp: SeguimientosPersona;
  let el: HTMLElement;

  async function montar(entradas: Record<string, unknown> = {}) {
    TestBed.configureTestingModule({ providers: [{ provide: SeguimientosApi, useValue: api }] });
    fixture = TestBed.createComponent(SeguimientosPersona);
    fixture.componentRef.setInput('contactoId', 'k1');
    fixture.componentRef.setInput('telefono', '+51911000001');
    for (const [k, v] of Object.entries(entradas)) fixture.componentRef.setInput(k, v);
    cmp = fixture.componentInstance;
    el = fixture.nativeElement as HTMLElement;
    fixture.detectChanges();
    await fixture.whenStable();
    fixture.detectChanges();
  }

  const texto = () => el.textContent ?? '';
  const boton = (t: string) =>
    [...el.querySelectorAll('button')].find((b) => b.textContent?.trim() === t) as HTMLButtonElement | undefined;

  beforeEach(() => {
    vi.resetAllMocks();
    api.listar.mockResolvedValue({ items: [tarea], next_cursor: null });
    api.conversacionDe.mockResolvedValue({ conversation_id: 'c1', interlocutor: '51911000001', state: 'AUTOMATICA', revision: 1 });
  });

  it('lista lo pendiente del contacto y marca vencidos solo los abiertos', async () => {
    api.listar.mockResolvedValue({
      items: [
        { ...tarea, id: 'v', vencimiento: '2020-01-01T10:00:00Z', estado: 'PENDIENTE', responsable: null, evidencia: 'Atrasado' },
        { ...tarea, id: 'r', vencimiento: '2020-01-01T10:00:00Z', estado: 'RESUELTA', evidencia: 'Ya hecho' },
        tarea,
      ],
      next_cursor: null,
    });
    await montar();
    expect(api.listar).toHaveBeenCalledWith({ contacto: 'k1', abiertos: true, cursor: undefined });
    expect(texto()).toContain('1 vencido');
    expect(texto()).toContain('Venció el');
    expect(texto()).toContain('Lo atiende la consola');
    // Lo cerrado no se ve mientras se piden solo los pendientes.
    expect(texto()).not.toContain('Ya hecho');
    expect(el.querySelectorAll('li.vencido')).toHaveLength(1);
  });

  it('ante 409 recarga y no reintenta', async () => {
    await montar();
    api.cambiar.mockRejectedValueOnce(new HttpErrorResponse({ status: 409, error: { code: 'revision_obsoleta' } }));
    api.listar.mockResolvedValueOnce({ items: [{ ...tarea, revision: 3, responsable: 'otro' }], next_cursor: null });
    await cmp.actuar(tarea, 'HECHO', true);
    fixture.detectChanges();
    expect(api.cambiar).toHaveBeenCalledTimes(1);
    expect(api.cambiar.mock.calls[0]![1]).toMatchObject({ expected_revision: 2, estado: 'RESUELTA', responsable: CONSOLA });
    expect(texto()).toContain('Otra persona cambió');
    expect(texto()).toContain('Lo atiende otra persona');
    expect(boton('Verificar')).toBeUndefined();
  });

  it('verifica un cambio incierto con la misma clave y cuerpo, y no deja hacer otra cosa', async () => {
    await montar();
    api.cambiar.mockRejectedValueOnce(new HttpErrorResponse({ status: 503, error: { code: 'bandeja_no_disponible' } }));
    await cmp.actuar(tarea, 'SOLTAR');
    fixture.detectChanges();
    const primera = api.cambiar.mock.calls[0]!;
    expect(texto()).toContain('No sabemos si el cambio llegó');
    // Otra acción mientras tanto no sale.
    await cmp.actuar(tarea, 'CANCELAR', true);
    expect(api.cambiar).toHaveBeenCalledTimes(1);
    api.cambiar.mockResolvedValueOnce({ ...tarea, estado: 'PENDIENTE', responsable: null, revision: 3 });
    boton('Verificar')!.click();
    await fixture.whenStable();
    fixture.detectChanges();
    expect(api.cambiar.mock.calls[1]).toEqual(primera);
    expect(texto()).toContain('Quedó sin responsable');
    expect(texto()).toContain('Sin responsable');
  });

  it('cerrar pide confirmación dentro de la página, sin confirm() del navegador', async () => {
    const confirmar = vi.spyOn(window, 'confirm');
    await montar();
    boton('Marcar como hecho')!.click();
    fixture.detectChanges();
    expect(api.cambiar).not.toHaveBeenCalled();
    expect(texto()).toContain('¿Ya está hecho? No se puede deshacer.');
    api.cambiar.mockResolvedValueOnce({ ...tarea, estado: 'RESUELTA', revision: 3 });
    boton('Sí, está hecho')!.click();
    await fixture.whenStable();
    fixture.detectChanges();
    expect(api.cambiar).toHaveBeenCalledTimes(1);
    expect(confirmar).not.toHaveBeenCalled();
    expect(texto()).toContain('Marcado como hecho');
  });

  it('crea desde la conversación de la URL y repite la misma operación si se perdió la respuesta', async () => {
    api.listar.mockResolvedValue({ items: [], next_cursor: null });
    await montar({ conversacionId: 'c9', abrirAlInicio: true });
    expect(api.conversacionDe).not.toHaveBeenCalled();
    const area = el.querySelector('textarea')!;
    area.value = 'Confirmar sede';
    area.dispatchEvent(new Event('input'));
    fixture.detectChanges();
    api.crear.mockRejectedValueOnce(new HttpErrorResponse({ status: 0 }));
    await cmp.crear();
    fixture.detectChanges();
    const primera = api.crear.mock.calls[0]!;
    expect(primera[0]).toMatchObject({ conversation_id: 'c9', responsable: CONSOLA, evidencia: 'Confirmar sede' });
    expect(primera[0].vencimiento).toMatch(/^\d{4}-\d{2}-\d{2}T/);
    expect(texto()).toContain('No sabemos si el seguimiento se guardó');
    api.crear.mockResolvedValueOnce({ ...tarea, id: 't2', conversation_id: 'c9', evidencia: 'Confirmar sede' });
    await cmp.crear();
    fixture.detectChanges();
    expect(api.crear.mock.calls[1]).toEqual(primera);
    expect(texto()).toContain('Confirmar sede');
    expect(texto()).toContain('Seguimiento guardado');
  });

  it('sin «Lo atiende la consola» se crea sin responsable', async () => {
    api.listar.mockResolvedValue({ items: [], next_cursor: null });
    await montar({ abrirAlInicio: true });
    const area = el.querySelector('textarea')!;
    area.value = 'Escribirle el lunes';
    area.dispatchEvent(new Event('input'));
    const casilla = el.querySelector<HTMLInputElement>('input[type=checkbox]')!;
    casilla.checked = false;
    casilla.dispatchEvent(new Event('change'));
    boton('En una semana')!.click();
    api.crear.mockResolvedValueOnce({ ...tarea, id: 't3', responsable: null, estado: 'PENDIENTE' });
    await cmp.crear();
    expect(api.crear.mock.calls[0]![0]).toMatchObject({ conversation_id: 'c1', responsable: null });
  });

  it('si la persona no le escribió al bot, explica que no se puede programar todavía', async () => {
    api.conversacionDe.mockResolvedValue(null);
    api.listar.mockRejectedValue(new HttpErrorResponse({ status: 404 }));
    await montar();
    expect(boton('Programar seguimiento')).toBeUndefined();
    expect(texto()).toContain('todavía no le escribió al bot');
    expect(texto()).toContain('Nada pendiente con esta persona');
  });

  it('cambiar la fecha solo acepta una futura', async () => {
    await montar();
    boton('Cambiar fecha')!.click();
    fixture.detectChanges();
    const campo = el.querySelector<HTMLInputElement>('.reprogramar input')!;
    campo.value = '2020-01-01T10:00';
    campo.dispatchEvent(new Event('input'));
    boton('Guardar fecha')!.click();
    await fixture.whenStable();
    fixture.detectChanges();
    expect(api.cambiar).not.toHaveBeenCalled();
    expect(texto()).toContain('todavía no haya pasado');
  });
});
