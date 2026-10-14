/**
 * Infraestructura de test (setupFiles del builder `@angular/build:unit-test`).
 *
 * Node 25+ define su propio Web Storage en `globalThis`: sin `--localstorage-file`,
 * `localStorage` vale `undefined`, y `sessionStorage` vive fuera de jsdom. Vitest solo
 * copia de jsdom las claves que todavía no existen en `globalThis`, así que el Storage
 * de Node tapa al de jsdom. Aquí ambos vuelven a apuntar a la ventana de jsdom, igual
 * que con Node 24, donde esto no cambia nada.
 */
type GlobalConJsdom = typeof globalThis & { jsdom?: { window: Window } };

const ventanaJsdom = (globalThis as GlobalConJsdom).jsdom?.window;

if (ventanaJsdom) {
  for (const clave of ['localStorage', 'sessionStorage'] as const) {
    let reemplazo: Storage | undefined;
    Object.defineProperty(globalThis, clave, {
      get: () => reemplazo ?? ventanaJsdom[clave],
      set: (valor: Storage) => {
        reemplazo = valor;
      },
      configurable: true,
      enumerable: true,
    });
  }
}
