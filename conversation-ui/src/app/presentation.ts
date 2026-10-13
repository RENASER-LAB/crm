import { HttpErrorResponse } from '@angular/common/http';
import { Attention, AttentionState, Message, Session } from './types';

export const stateLabels: Record<AttentionState, string> = {
  AUTOMATICA: 'Bot activo', PENDIENTE_HUMANO: 'Pendiente de atención', TOMADA: 'Atención humana', CERRADA: 'Cerrada',
};
export function canSend(session: Session | null, attention: Attention | null, draft: string, now: number): boolean {
  const length = Array.from(draft.trim()).length;
  return !!session && session.scopes.includes('chat:send') && !!attention && attention.state === 'TOMADA'
    && attention.operador_id === session.operador_id && !!attention.subject_ref && !!attention.authorization_ref
    && !!attention.window_until && Date.parse(attention.window_until) > now && length > 0 && length <= 4096;
}
export function errorMessage(error: unknown): string {
  if (!(error instanceof HttpErrorResponse)) return 'No se pudo completar la acción. Inténtalo de nuevo.';
  switch (error.status) {
    case 0: return 'No hay conexión con la bandeja. Los datos visibles pueden estar desactualizados.';
    case 401: return 'Tu sesión terminó. Vuelve a ingresar.';
    case 403: return 'Tu usuario no tiene permiso para esta acción o cuenta.';
    case 409: return 'La conversación cambió o ya está asignada. Se actualizará antes de continuar.';
    case 422: return 'Revisa los datos: la solicitud no cumple las reglas de la bandeja.';
    case 429: return 'Se alcanzó el límite de solicitudes. Espera un momento.';
    case 503: return 'El servicio está temporalmente indisponible. Conservamos tu mensaje en esta pantalla.';
    default: return 'El servicio no pudo completar la acción. Inténtalo de nuevo.';
  }
}
export function messageBody(message: Message): string {
  const content = message.content;
  for (const key of ['body', 'text', 'texto', 'caption']) {
    const value = content[key];
    if (typeof value === 'string' && value) return value;
    if (value && typeof value === 'object' && 'body' in value && typeof value.body === 'string') return value.body;
  }
  if (content['type'] === 'location') return `Ubicación: ${content['name'] ?? ''} · ${content['address'] ?? ''}`;
  if (content['type'] === 'template') return `Plantilla: ${content['name'] ?? ''}`;
  if (content['type'] === 'image') return 'Imagen adjunta';
  if (content['type'] === 'audio') return 'Audio recibido';
  if (content['type'] === 'interactive') return 'Respuesta interactiva';
  return 'Mensaje sin texto';
}
export function deliveryLabel(value: string | null): string {
  const names: Record<string, string> = {
    PENDIENTE: 'En cola', DESPACHANDO: 'Enviando', ACEPTADO: 'Aceptado por el canal', RECHAZADO: 'Rechazado',
    INCIERTO: 'Resultado incierto', sent: 'Enviado', delivered: 'Entregado', read: 'Leído', failed: 'Falló la entrega',
  };
  return value ? names[value] ?? value : '';
}
/** Código estable del error de dominio (`ErrorEstandar.code`); nunca el mensaje interno. */
export function errorCode(error: unknown): string | null {
  if (!(error instanceof HttpErrorResponse)) return null;
  const body: unknown = error.error;
  if (body && typeof body === 'object' && 'code' in body && typeof body.code === 'string') return body.code;
  return null;
}
/** Sin respuesta del servidor o caída: el resultado es incierto y se reintenta con la misma clave. */
export function isUncertain(error: unknown): boolean {
  return error instanceof HttpErrorResponse && (error.status === 0 || error.status >= 500);
}
export function hasScope(session: Session | null, scope: string): boolean {
  return session?.scopes.includes(scope) ?? false;
}
