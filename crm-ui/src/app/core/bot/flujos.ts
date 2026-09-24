import { BotonBot, RespuestaBot } from './respuestas-bot';

/**
 * Cómo se enlazan las respuestas de un evento: de dónde se entra, a dónde lleva cada botón, y
 * qué queda suelto. Es lo que dibuja «Flujos del evento» en `/bot`.
 *
 * - **Entrada**: una respuesta marcada `inicio` (sale en la tarjeta del evento) o a la que lleva
 *   una opción del menú.
 * - **Se llega tocando**: desde una entrada, siguiendo botones «Mostrar otra respuesta».
 * - **Solo por palabras**: activa pero sin camino de botones desde ninguna entrada. Funciona si la
 *   persona escribe una de sus palabras, pero nadie la descubre tocando.
 * - **Sin salida**: al leerla, la persona no tiene ningún botón que funcione: la conversación
 *   se corta ahí. Un botón de acción (Inscribirme, Menú, Hablar con alguien…) sí es salida.
 * - **Botón roto**: lleva a una respuesta que ya no existe o que está apagada (el bot manda el
 *   menú en su lugar).
 *
 * Pura: sin HTTP ni Angular, para probarla sola.
 */

export interface NodoFlujo {
  respuesta: RespuestaBot;
  /** El texto del botón que lleva aquí desde el padre (vacío en la raíz). */
  via: string;
  hijos: NodoFlujo[];
  /** Ya apareció más arriba en esta rama: no se vuelve a abrir (evita dibujar un ciclo sin fin). */
  repetida: boolean;
}

export interface BotonRoto {
  desde: RespuestaBot;
  boton: BotonBot;
  motivo: 'no-existe' | 'apagada';
}

export interface AnalisisFlujos {
  entradas: RespuestaBot[];
  arboles: NodoFlujo[];
  /** Ids a los que se llega tocando desde alguna entrada (incluidas las entradas). */
  alcanzables: Set<string>;
  soloPorPalabras: RespuestaBot[];
  sinSalida: RespuestaBot[];
  rotos: BotonRoto[];
}

/**
 * @param respuestas las del evento (activas, apagadas y borradores), en el orden de la lista
 * @param otras      las que sus botones también pueden mostrar (las generales)
 * @param idsDelMenu respuestas a las que lleva una opción del menú
 */
export function analizarFlujos(
  respuestas: readonly RespuestaBot[],
  otras: readonly RespuestaBot[] = [],
  idsDelMenu: readonly string[] = [],
): AnalisisFlujos {
  const porId = new Map<string, RespuestaBot>();
  for (const r of [...otras, ...respuestas]) porId.set(r.id, r);
  const delMenu = new Set(idsDelMenu);

  const entradas = respuestas.filter((r) => r.inicio || delMenu.has(r.id));
  const alcanzables = new Set<string>();
  const arboles = entradas.map((e) => arbol(e, '', porId, new Set(), alcanzables));

  const rotos: BotonRoto[] = [];
  for (const r of respuestas) {
    for (const b of r.botones) {
      if (b.accion !== 'RESPUESTA') continue;
      const destino = b.destino ? porId.get(b.destino) : undefined;
      if (!destino) rotos.push({ desde: r, boton: b, motivo: 'no-existe' });
      else if (!destino.activo && r.activo) rotos.push({ desde: r, boton: b, motivo: 'apagada' });
    }
  }

  return {
    entradas,
    arboles,
    alcanzables,
    soloPorPalabras: respuestas.filter((r) => r.activo && !alcanzables.has(r.id)),
    sinSalida: respuestas.filter((r) => !tieneSalida(r, porId)),
    rotos,
  };
}

/** ¿Tiene al menos un botón que lleve a algún lado? Uno de acción siempre lleva. */
export function tieneSalida(r: RespuestaBot, porId: ReadonlyMap<string, RespuestaBot>): boolean {
  return r.botones.some((b) => b.accion !== 'RESPUESTA' || (!!b.destino && porId.has(b.destino)));
}

function arbol(
  r: RespuestaBot,
  via: string,
  porId: ReadonlyMap<string, RespuestaBot>,
  rama: Set<string>,
  alcanzables: Set<string>,
): NodoFlujo {
  alcanzables.add(r.id);
  if (rama.has(r.id)) return { respuesta: r, via, hijos: [], repetida: true };
  const conEsta = new Set(rama).add(r.id);
  const hijos: NodoFlujo[] = [];
  for (const b of r.botones) {
    if (b.accion !== 'RESPUESTA' || !b.destino) continue;
    const destino = porId.get(b.destino);
    if (destino) hijos.push(arbol(destino, b.titulo, porId, conEsta, alcanzables));
  }
  return { respuesta: r, via, hijos, repetida: false };
}

/** Los botones que no llevan a otra respuesta, dichos cortos para el árbol: «✍️ Inscribirme». */
export function salidas(r: RespuestaBot): string[] {
  return r.botones.filter((b) => b.accion !== 'RESPUESTA').map((b) => b.titulo);
}
