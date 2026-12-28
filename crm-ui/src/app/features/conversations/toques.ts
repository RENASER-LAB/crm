/** Cuánto después del primer clic puede llegar el segundo de un doble clic. */
export const DOBLE_CLIC_MS = 500;

function tragar(e: Event): void {
  e.preventDefault();
  e.stopImmediatePropagation();
}

/**
 * Hasta el próximo toque, ningún clic ni `contextmenu` cuenta: son los que manda el navegador al soltar una pulsación larga.
 * Se corta con el siguiente `pointerdown`, así que un toque de verdad, por rápido que sea, siempre funciona.
 */
export function ignorarLaSoltura(): void {
  const parar = () => {
    document.removeEventListener('click', tragar, true);
    document.removeEventListener('contextmenu', tragar, true);
    document.removeEventListener('pointerdown', parar, true);
  };
  document.addEventListener('click', tragar, true);
  document.addEventListener('contextmenu', tragar, true);
  document.addEventListener('pointerdown', parar, true);
}

/** El segundo clic de un doble clic no cae en lo que el primero acaba de abrir (el fondo de una pregunta la cerraría). */
export function ignorarElDobleClic(): void {
  const segundo = (e: MouseEvent) => e.detail > 1 && tragar(e);
  document.addEventListener('click', segundo, true);
  setTimeout(() => document.removeEventListener('click', segundo, true), DOBLE_CLIC_MS);
}

/** Con un menú abierto, el primer clic fuera solo lo cierra: no pulsa además lo que haya debajo. Devuelve cómo dejar de hacerlo. */
export function soloCerrarAlPulsarFuera(dentro: HTMLElement, cerrar: () => void): () => void {
  const alPulsar = (e: MouseEvent) => {
    // El de un campo de archivos lo da el propio menú, al elegir «Fotos y videos»: tragárselo no abriría la ventana.
    if (dentro.contains(e.target as Node) || (e.target as HTMLInputElement).type === 'file') return;
    tragar(e);
    cerrar();
  };
  document.addEventListener('click', alPulsar, true);
  return () => document.removeEventListener('click', alPulsar, true);
}
