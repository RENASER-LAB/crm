import { HttpErrorResponse } from '@angular/common/http';

/**
 * El texto de un error del CRM en llano (spec 040): primero el texto propio del código (`409 horario_ocupado`…), luego el
 * `message` que manda el CRM y, si no hay nada, uno general. Cada pantalla pasa su tabla de códigos.
 */
export function textoDeError(e: unknown, porCodigo: Record<string, string> = {}, general = 'No se pudo completar. Revisa la conexión y vuelve a intentarlo.'): string {
  if (e instanceof HttpErrorResponse) {
    const cuerpo = e.error as { code?: unknown; message?: unknown; detail?: unknown } | null;
    if (typeof cuerpo?.code === 'string' && porCodigo[cuerpo.code]) return porCodigo[cuerpo.code];
    if (typeof cuerpo?.message === 'string' && cuerpo.message) return cuerpo.message;
    if (typeof cuerpo?.detail === 'string' && cuerpo.detail) return cuerpo.detail;
  }
  return general;
}

/** El código del rechazo (`horario_ocupado`…), si el CRM lo mandó. */
export function codigoDeError(e: unknown): string | null {
  const c = e instanceof HttpErrorResponse ? (e.error as { code?: unknown } | null)?.code : null;
  return typeof c === 'string' ? c : null;
}

/** «a, b, c» → ['a','b','c'] sin vacíos ni repetidos. */
export function palabrasDeTexto(texto: string): string[] {
  return [...new Set(texto.split(',').map((p) => p.trim()).filter(Boolean))];
}
