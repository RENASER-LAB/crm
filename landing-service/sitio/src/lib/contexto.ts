// Astro.locals.rn: lo llena cada ruta y lo leen los componentes del kit (ver contratos/KIT.md).
import type { Cuestionario, Evento, Marca } from '@rn/contratos';
import { cargar } from './carga';
import { medio } from './medios';

export interface Contexto {
  evento: Evento;
  marca: Marca;
  cuestionario: Cuestionario;
  pagina: string;
  base: string;
  medio: typeof medio;
}

export function crearContexto(pagina: string): Contexto {
  const { evento, marca, cuestionario } = cargar();
  const b = import.meta.env.BASE_URL || '/';
  return { evento, marca, cuestionario, pagina, base: b.endsWith('/') ? b : b + '/', medio };
}

/** Lee el contexto desde un componente. Falla claro si el componente se usa fuera de una ruta del sitio. */
export function contexto(astro: { locals: App.Locals }): Contexto {
  const c = astro.locals.rn;
  if (!c) throw new Error('Falta Astro.locals.rn: los componentes del kit solo funcionan dentro de una página del sitio.');
  return c;
}
