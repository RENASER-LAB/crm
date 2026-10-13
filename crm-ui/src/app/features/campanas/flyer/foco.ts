/**
 * El foco en la pantalla del flyer (specs/005, T035; SC-105): nunca se queda en algo que ya no está,
 * que se desactivó o que quedó en pausa. Quien usa el teclado o un lector de pantalla no tiene que
 * volver a empezar desde arriba de la página.
 */

/** Lo que se puede enfocar con Tab dentro de una zona, en el orden de la página. */
const ENFOCABLES =
  'a[href], button, input:not([type="hidden"]), select, textarea, summary, [tabindex]:not([tabindex="-1"])';

/**
 * Si se puede llevar el foco ahí: está en la página, no está desactivado (ni él ni su `fieldset`) y no
 * está en una zona en pausa (`inert`).
 */
export function enfocable(el: Element | null | undefined): el is HTMLElement {
  if (!el?.isConnected || typeof (el as HTMLElement).focus !== 'function') {
    return false;
  }
  // La página entera no es un sitio al que llevar el foco: es donde queda cuando se pierde.
  if (el === el.ownerDocument.body || el === el.ownerDocument.documentElement) {
    return false;
  }
  if ((el as HTMLButtonElement).disabled === true || el.closest('fieldset[disabled], [inert]')) {
    return false;
  }
  return true;
}

/** El foco se perdió: está en `<body>`, en nada, o en algo que ya no se puede enfocar. */
export function focoPerdido(documento: Document): boolean {
  const activo = documento.activeElement;
  return !activo || !enfocable(activo);
}

/**
 * Si el foco se perdió, lo lleva al primero de `candidatos` que se pueda enfocar. Si no se perdió (la
 * persona ya está en otro sitio), no lo toca. Devuelve si lo movió.
 */
export function rescatarFoco(
  documento: Document,
  ...candidatos: (Element | null | undefined)[]
): boolean {
  if (!focoPerdido(documento)) {
    return false;
  }
  const destino = candidatos.find(enfocable);
  destino?.focus();
  return !!destino;
}

/** El primer control de una zona al que se llega con Tab, o null. */
export function primerEnfocable(zona: Element | null | undefined): HTMLElement | null {
  if (!zona) {
    return null;
  }
  return [...zona.querySelectorAll(ENFOCABLES)].find(enfocable) ?? null;
}

/**
 * Si la tecla es un atajo de deshacer o rehacer (Ctrl+Z, Ctrl+Mayús+Z y Ctrl+Y; ⌘ en Mac), cuál. Null
 * si no lo es.
 */
export function atajoDeshacer(e: KeyboardEvent): 'deshacer' | 'rehacer' | null {
  if (!(e.ctrlKey || e.metaKey) || e.altKey) {
    return null;
  }
  const tecla = e.key.length === 1 ? e.key.toLowerCase() : e.key;
  if (tecla === 'z') {
    return e.shiftKey ? 'rehacer' : 'deshacer';
  }
  return tecla === 'y' ? 'rehacer' : null;
}

/**
 * Si el foco está en un campo donde se escribe: ahí Ctrl+Z es el del navegador, que deshace lo escrito,
 * y no el de la maquetación.
 */
export function seEscribeEn(el: EventTarget | null): boolean {
  if (!(el instanceof Element)) {
    return false;
  }
  if (el instanceof HTMLTextAreaElement || (el as HTMLElement).isContentEditable) {
    return true;
  }
  if (el instanceof HTMLInputElement) {
    return !['button', 'checkbox', 'color', 'radio', 'range', 'reset', 'submit', 'file'].includes(
      el.type,
    );
  }
  return false;
}
