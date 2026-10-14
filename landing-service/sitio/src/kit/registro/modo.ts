import type { Evento } from '@rn/contratos';

/**
 * Cómo se muestra el registro en cada página:
 * - "pasos": la página /registro/, con el cuestionario completo.
 * - "corto": el formulario de un paso, en línea. Siempre con modo corto; y en las variantes
 *   (p. ej. "corta") cuando el cuestionario no filtra, porque ahí no hace falta pasar por él.
 * - "enlace": un botón al cuestionario (landing principal con cuestionario, o variante con filtro).
 */
export type ModoRegistro = 'pasos' | 'corto' | 'enlace';
export function modoRegistro(evento: Evento, pagina: string): ModoRegistro {
  if (pagina === 'registro') return 'pasos';
  if (evento.registro.modo === 'corto') return 'corto';
  if (pagina !== 'landing' && !evento.registro.filtro) return 'corto';
  return 'enlace';
}
