// Estado del evento: "activo" o "pasado". Se calcula en el navegador antes del primer paint;
// aquí está la misma regla para el build y las pruebas.
import { eventoPasado, finDeSesion, proximaSesion, type Evento } from '@rn/contratos';

/** Instante (ms) en que termina la última sesión. */
export const finDelEvento = (e: Evento) => Math.max(...e.sesiones.map(finDeSesion));
export const estadoEvento = (e: Evento, ahora = Date.now()): 'activo' | 'pasado' => (eventoPasado(e, ahora) ? 'pasado' : 'activo');
/** La sesión a mostrar por defecto: la próxima, o la última si ya pasaron todas. */
export const sesionPorDefecto = (e: Evento, ahora = Date.now()) =>
  proximaSesion(e, ahora) ?? [...e.sesiones].sort((a, b) => finDeSesion(a) - finDeSesion(b))[e.sesiones.length - 1];

/** Script inline (sin dependencias) que pone data-rn-estado en <html>. */
export const scriptEstado = (finMs: number) =>
  `(function(){var d=document.documentElement;d.dataset.rnEstado=Date.now()>${finMs}?'pasado':'activo';` +
  `try{if(new URLSearchParams(location.search).get('r')==='nc')d.dataset.rnGracias='nc';}catch(e){}})();`;
