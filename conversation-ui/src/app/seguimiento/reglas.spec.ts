import { HttpErrorResponse } from '@angular/common/http';
import { Followup } from '../types';
import { availableActions, buildChange, followupError, futureInstant, isOverdue, responsableLabel } from './reglas';

describe('Reglas de seguimiento', () => {
  const now = Date.parse('2026-10-02T12:00:00Z');
  const task: Followup = { id: 't', source_operation_id: 's', conversation_id: 'c', responsable: null,
    vencimiento: '2026-10-03T12:00:00+00:00', evidencia: 'Llamar', estado: 'PENDIENTE', revision: 3 };

  it('ofrece solo acciones que el servicio acepta', () => {
    expect(availableActions(task, 'rosa', true)).toEqual(['ASIGNARME', 'REPROGRAMAR', 'CANCELAR']);
    expect(availableActions({ ...task, estado: 'ASIGNADA', responsable: 'rosa' }, 'rosa', true)).toEqual(['RESOLVER', 'LIBERAR', 'REPROGRAMAR', 'CANCELAR']);
    expect(availableActions({ ...task, estado: 'ASIGNADA', responsable: 'ana' }, 'rosa', true)).toEqual(['ASIGNARME', 'LIBERAR', 'REPROGRAMAR', 'CANCELAR']);
    expect(availableActions({ ...task, estado: 'RESUELTA' }, 'rosa', true)).toEqual([]);
    expect(availableActions(task, 'rosa', false)).toEqual([]);
  });
  it('envía la revisión vista y no cambia responsable ni vencimiento al cerrar', () => {
    const assigned = { ...task, estado: 'ASIGNADA' as const, responsable: 'rosa' };
    expect(buildChange(task, 'ASIGNARME', 'rosa')).toEqual({ expected_revision: 3, estado: 'ASIGNADA', responsable: 'rosa', vencimiento: task.vencimiento });
    expect(buildChange(assigned, 'RESOLVER', 'rosa')).toEqual({ expected_revision: 3, estado: 'RESUELTA', responsable: 'rosa', vencimiento: task.vencimiento });
    expect(buildChange(assigned, 'CANCELAR', 'rosa').responsable).toBe('rosa');
    expect(buildChange(assigned, 'LIBERAR', 'rosa')).toMatchObject({ estado: 'PENDIENTE', responsable: null });
    expect(buildChange(assigned, 'REPROGRAMAR', 'rosa', '2026-10-09T15:00:00.000Z')).toMatchObject({ estado: 'ASIGNADA', responsable: 'rosa', vencimiento: '2026-10-09T15:00:00.000Z' });
  });
  it('marca vencidos solo los abiertos', () => {
    expect(isOverdue({ ...task, vencimiento: '2026-10-02T11:00:00Z' }, now)).toBe(true);
    expect(isOverdue({ ...task, vencimiento: '2026-10-02T11:00:00Z', estado: 'RESUELTA' }, now)).toBe(false);
    expect(isOverdue(task, now)).toBe(false);
  });
  it('acepta solo vencimientos futuros', () => {
    expect(futureInstant('', now)).toBeNull();
    expect(futureInstant('2020-01-01T10:00', now)).toBeNull();
    expect(futureInstant('2099-01-01T10:00', now)).toMatch(/^2099-01-01T/);
  });
  it('nombra al responsable sin exponer el id completo', () => {
    expect(responsableLabel(task, 'rosa')).toBe('Sin responsable');
    expect(responsableLabel({ ...task, responsable: 'rosa' }, 'rosa')).toBe('Tú');
    expect(responsableLabel({ ...task, responsable: '0199a5c4-1234-7abc-8def-0123456789ab' }, 'rosa')).toBe('Operador 6789ab');
  });
  it('explica el conflicto de revisión y los rechazos de dominio', () => {
    expect(followupError(new HttpErrorResponse({ status: 409, error: { code: 'revision_obsoleta' } }))).toContain('Otra persona cambió');
    expect(followupError(new HttpErrorResponse({ status: 409, error: { code: 'sujeto_suprimido' } }))).toContain('baja');
    expect(followupError(new HttpErrorResponse({ status: 403, error: { code: 'responsable_ajeno' } }))).toContain('Solo el responsable');
    expect(followupError(new HttpErrorResponse({ status: 403 }))).toContain('permiso');
  });
});
