import { errorCode, errorMessage } from '../presentation';
import { Followup, FollowupChange, FollowupState } from '../types';

/**
 * Reglas visibles de seguimiento (T035). Reflejan las del servicio para no ofrecer botones que
 * terminarían en 422; el servicio sigue siendo quien decide.
 */

export const followupLabels: Record<FollowupState, string> = {
  PENDIENTE: 'Sin responsable', ASIGNADA: 'Asignado', RESUELTA: 'Resuelto', CANCELADA: 'Cancelado',
};

export type FollowupAction = 'ASIGNARME' | 'LIBERAR' | 'RESOLVER' | 'CANCELAR' | 'REPROGRAMAR';

export const actionLabels: Record<FollowupAction, string> = {
  ASIGNARME: 'Asignármelo', LIBERAR: 'Quitar responsable', RESOLVER: 'Marcar resuelto', CANCELAR: 'Cancelar seguimiento',
  REPROGRAMAR: 'Cambiar vencimiento',
};

export function isOpen(task: Followup): boolean {
  return task.estado === 'PENDIENTE' || task.estado === 'ASIGNADA';
}

/** Acciones que el operador puede intentar sobre la tarea. */
export function availableActions(task: Followup, operadorId: string, canWrite: boolean): FollowupAction[] {
  if (!canWrite || !isOpen(task)) return [];
  const actions: FollowupAction[] = [];
  if (task.responsable !== operadorId) actions.push('ASIGNARME');
  if (task.estado === 'ASIGNADA' && task.responsable === operadorId) actions.push('RESOLVER');
  if (task.estado === 'ASIGNADA') actions.push('LIBERAR');
  actions.push('REPROGRAMAR', 'CANCELAR');
  return actions;
}

/**
 * Cuerpo completo del PATCH con la revisión que el operador vio. Al cerrar no se cambia
 * responsable ni vencimiento: se reenvían tal como llegaron.
 */
export function buildChange(task: Followup, action: FollowupAction, operadorId: string, vencimiento?: string): FollowupChange {
  const base = { expected_revision: task.revision, responsable: task.responsable, vencimiento: task.vencimiento };
  switch (action) {
    case 'ASIGNARME': return { ...base, estado: 'ASIGNADA', responsable: operadorId };
    case 'LIBERAR': return { ...base, estado: 'PENDIENTE', responsable: null };
    case 'RESOLVER': return { ...base, estado: 'RESUELTA' };
    case 'CANCELAR': return { ...base, estado: 'CANCELADA' };
    case 'REPROGRAMAR': return { ...base, estado: task.estado, vencimiento: vencimiento ?? task.vencimiento };
  }
}

export function isOverdue(task: Followup, now: number): boolean {
  return isOpen(task) && Date.parse(task.vencimiento) <= now;
}

/** `datetime-local` (hora del navegador) → instante UTC; null si está vacío o no es futuro. */
export function futureInstant(local: string, now: number): string | null {
  if (!local) return null;
  const at = Date.parse(local);
  return Number.isNaN(at) || at <= now ? null : new Date(at).toISOString();
}

/** Valor para un `datetime-local` a partir de un instante, en la hora del navegador. */
export function toLocalInput(iso: string): string {
  const date = new Date(iso);
  const pad = (n: number) => String(n).padStart(2, '0');
  return `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}T${pad(date.getHours())}:${pad(date.getMinutes())}`;
}

export function responsableLabel(task: Followup, operadorId: string): string {
  if (!task.responsable) return 'Sin responsable';
  return task.responsable === operadorId ? 'Tú' : `Operador ${task.responsable.slice(-6)}`;
}

/** Mensaje específico por código de dominio; el resto usa el texto general de la bandeja. */
export function followupError(error: unknown): string {
  switch (errorCode(error)) {
    case 'revision_obsoleta': return 'Otra persona cambió este seguimiento. Se actualizó la lista; revisa antes de volver a intentarlo.';
    case 'seguimiento_cerrado': return 'Este seguimiento ya estaba resuelto o cancelado.';
    case 'idempotencia_conflicto': return 'Esta solicitud ya se usó con otros datos. Actualiza la lista e inténtalo de nuevo.';
    case 'sujeto_suprimido': return 'La persona pidió la baja: no se puede crear un seguimiento.';
    case 'vencimiento_invalido': return 'El vencimiento debe ser una fecha futura.';
    case 'responsable_no_habilitado': return 'Ese responsable no puede atender seguimientos de esta cuenta.';
    case 'responsable_ajeno': return 'Solo el responsable puede marcar el seguimiento como resuelto.';
    case 'transicion_invalida': return 'Primero asigna el seguimiento a un responsable.';
    case 'seguimiento_no_disponible': return 'El seguimiento ya no está disponible.';
    default: return errorMessage(error);
  }
}
