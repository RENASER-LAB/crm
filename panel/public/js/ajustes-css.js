/* Copia en JS de contratos/src/ajustes.ts para la vista en vivo del editor visual.
   panel/test/ajustes-css.test.ts comprueba que las dos den lo mismo: si cambias una, cambia la otra. */

/** El escritorio empieza en 900 px, igual que en los eventos. */
export const CORTE_ESCRITORIO = 900;
export const DISPOSITIVOS = ['todos', 'celular', 'escritorio'];

/** Lo único que el editor puede tocar. */
export const PROPIEDADES = [
  'font-size', 'font-weight', 'font-style', 'line-height', 'letter-spacing', 'text-align', 'text-transform',
  'color', 'background-color', 'opacity',
  'width', 'max-width', 'height', 'min-height', 'object-fit', 'object-position', 'border-radius',
  'padding-top', 'padding-bottom', 'margin-top', 'margin-bottom',
  'display', 'order', 'flex-direction',
];

const PROHIBIDO = /[;{}<>\\]|\/\*|url\(|expression|@import|javascript:/i;
export const valorValido = v => typeof v === 'string' && v.trim().length > 0 && v.trim().length <= 80 && !PROHIBIDO.test(v);
export const selectorValido = s => typeof s === 'string' && s.trim().length > 0 && s.trim().length <= 400 && !/[{};<\\]|\/\*|@/.test(s);

const MEDIA = {
  todos: null,
  celular: `(max-width: ${CORTE_ESCRITORIO - 0.02}px)`,
  escritorio: `(min-width: ${CORTE_ESCRITORIO}px)`,
};

/** CSS de los ajustes de una página: tema en :root:root, reglas con !important, celular y escritorio aparte. */
export function ajustesCss(a, pagina) {
  const lineas = [];
  const tema = Object.entries(a.tema ?? {});
  if (tema.length) lineas.push(`:root:root{${tema.map(([k, v]) => `${k}:${v}`).join(';')}}`);
  for (const d of DISPOSITIVOS) {
    const reglas = (a.reglas ?? []).filter(r => r.pagina === pagina && (r.dispositivo ?? 'todos') === d);
    if (!reglas.length) continue;
    const cuerpo = reglas.map(r => `${r.selector}{${Object.entries(r.propiedades).map(([k, v]) => `${k}:${v} !important`).join(';')}}`).join('\n');
    lineas.push(MEDIA[d] ? `@media ${MEDIA[d]}{\n${cuerpo}\n}` : cuerpo);
  }
  return lineas.join('\n');
}
