import { z } from 'zod';

/**
 * Ajustes manuales del editor visual (specs/fase-4-editor-visual.md). Viven en
 * sitio/src/eventos/<id>/ajustes.json, solo los escribe el panel y el kit los pinta encima del diseño
 * del agente como CSS. Los textos y las fotos no van aquí: el editor los cambia en el código del evento.
 */

/** El escritorio empieza en 900 px, igual que en los eventos. */
export const CORTE_ESCRITORIO = 900;
export const DISPOSITIVOS = ['todos', 'celular', 'escritorio'] as const;

/** Lo único que el editor puede tocar. Nada de url(), así que no puede cargar nada de afuera. */
export const PROPIEDADES = [
  'font-size', 'font-weight', 'font-style', 'line-height', 'letter-spacing', 'text-align', 'text-transform',
  'color', 'background-color', 'opacity',
  'width', 'max-width', 'height', 'min-height', 'object-fit', 'object-position', 'border-radius',
  'padding-top', 'padding-bottom', 'margin-top', 'margin-bottom',
  'display', 'order', 'flex-direction',
] as const;
export type Propiedad = (typeof PROPIEDADES)[number];

const PROHIBIDO = /[;{}<>\\]|\/\*|url\(|expression|@import|javascript:/i;
/** Un valor de CSS simple: "42px", "#ff6a00", "clamp(2rem, 6vw, 4rem)", "60% 30%". */
export const ValorCss = z.string().trim().min(1).max(80).refine(v => !PROHIBIDO.test(v), 'Valor de CSS no permitido');
/** Selector generado por el editor, anclado a una sección o a un componente del kit. */
export const SelectorCss = z.string().trim().min(1).max(400).refine(v => !/[{};<\\]|\/\*|@/.test(v), 'Selector no permitido');
export const VariableCss = z.string().regex(/^--[a-z0-9-]+$/, 'Variable de CSS no válida');

export const Ajuste = z.object({
  /** Estable, lo crea el editor: sirve para editar o quitar este ajuste. */
  id: z.string().regex(/^[a-z0-9-]{1,40}$/),
  /** "landing", una variante ("corta"), "registro" o "gracias". */
  pagina: z.string().regex(/^[a-z0-9]+(?:-[a-z0-9]+)*$/),
  dispositivo: z.enum(DISPOSITIVOS).default('todos'),
  selector: SelectorCss,
  /** Para la lista del panel: 'Título "Crea tu reino"'. */
  etiqueta: z.string().max(120).optional(),
  propiedades: z.record(z.enum(PROPIEDADES), ValorCss).refine(p => Object.keys(p).length > 0, 'El ajuste no cambia nada'),
}).strict();
export type Ajuste = z.infer<typeof Ajuste>;

export const Ajustes = z.object({
  version: z.literal(1).default(1),
  /** Variables de :root (colores, tamaños) que valen para todas las páginas del evento. */
  tema: z.record(VariableCss, ValorCss).default({}),
  reglas: z.array(Ajuste).max(800).default([]),
}).strict();
export type Ajustes = z.infer<typeof Ajustes>;

export const ajustesVacios = (): Ajustes => ({ version: 1, tema: {}, reglas: [] });

const MEDIA: Record<(typeof DISPOSITIVOS)[number], string | null> = {
  todos: null,
  celular: `(max-width: ${CORTE_ESCRITORIO - 0.02}px)`,
  escritorio: `(min-width: ${CORTE_ESCRITORIO}px)`,
};

/**
 * CSS de los ajustes de una página. Va sin capa y con !important para quedar encima del tema y de los
 * estilos de las secciones. Copia en JS para la vista en vivo: panel/public/js/ajustes-css.js (una
 * prueba del panel compara las dos).
 */
export function ajustesCss(a: Ajustes, pagina: string): string {
  const lineas: string[] = [];
  const tema = Object.entries(a.tema);
  if (tema.length) lineas.push(`:root:root{${tema.map(([k, v]) => `${k}:${v}`).join(';')}}`);
  for (const d of DISPOSITIVOS) {
    const reglas = a.reglas.filter(r => r.pagina === pagina && r.dispositivo === d);
    if (!reglas.length) continue;
    const cuerpo = reglas.map(r => `${r.selector}{${Object.entries(r.propiedades).map(([k, v]) => `${k}:${v} !important`).join(';')}}`).join('\n');
    lineas.push(MEDIA[d] ? `@media ${MEDIA[d]}{\n${cuerpo}\n}` : cuerpo);
  }
  return lineas.join('\n');
}
