/**
 * QA visual al terminar el diseño: después de que las páginas pasan la revisión automática, un agente con visión
 * (Codex con la suscripción de ChatGPT, como texto.ts y fotos-molde.ts: solo lectura, salida estructurada) mira las
 * capturas de cada página en celular (390 px) y escritorio (1440 px) y devuelve hallazgos concretos: imágenes
 * recortadas o deformadas, imágenes repetidas, texto desbordado o cortado, casillas e íconos desalineados,
 * contraste ilegible, secciones vacías, animaciones que quedaron quietas y a medias, solapamientos, scroll
 * horizontal. A eso se suman los controles visuales deterministas de la revisión (revisar/visual.ts).
 *
 * Si hay hallazgos que se ven (gravedad alta o media), el agente de diseño hace una ronda de arreglos con esa
 * lista y se vuelve a revisar, hasta RN_QA_VISUAL_RONDAS rondas (2 por defecto). Si una ronda rompe algo que
 * bloquea, se vuelve a lo de antes. RN_QA_VISUAL=0 lo apaga. Sin la suscripción de ChatGPT se salta la parte con
 * IA (con un aviso) y quedan los controles deterministas; nunca hace fallar la generación. En modo simulado y en
 * las pruebas el motor es simulado (no llama a modelos).
 */
import fs from 'node:fs';
import path from 'node:path';
import type { Control } from '@rn/contratos';
import type { PedidoJson } from './texto.ts';
import type { ResultadoDiseno } from './disenar.ts';
import type { Pagina, ResultadoRevision } from './revisar/revisar.ts';
import { escribirJson, rutas } from './rutas.ts';

export const TIPOS_QA = ['imagen_recortada', 'imagen_deformada', 'imagen_repetida', 'texto_desbordado', 'desalineado', 'contraste', 'seccion_vacia', 'animacion_rota', 'solapamiento', 'scroll_horizontal', 'otro'] as const;
export type TipoQa = (typeof TIPOS_QA)[number];
export type Gravedad = 'alta' | 'media' | 'baja';

export interface HallazgoQa {
  pagina: string;
  vista: 'movil' | 'escritorio' | 'ambas';
  tipo: TipoQa;
  gravedad: Gravedad;
  /** Dónde: la sección o el elemento («portada, foto de Kelin»). */
  donde: string;
  detalle: string;
  /** Cómo arreglarlo, en concreto. */
  arreglo: string;
  /** De dónde salió: la revisión determinista o la IA. */
  origen: 'revision' | 'ia';
}

const TEXTO = { type: 'string' };
/** JSON Schema estricto de la respuesta. */
export const ESQUEMA_QA = {
  type: 'object', additionalProperties: false, required: ['hallazgos'],
  properties: {
    hallazgos: {
      type: 'array',
      items: {
        type: 'object', additionalProperties: false,
        required: ['pagina', 'vista', 'tipo', 'gravedad', 'donde', 'detalle', 'arreglo'],
        properties: {
          pagina: TEXTO, vista: { type: 'string', enum: ['movil', 'escritorio', 'ambas'] }, tipo: { type: 'string', enum: [...TIPOS_QA] },
          gravedad: { type: 'string', enum: ['alta', 'media', 'baja'] }, donde: TEXTO, detalle: TEXTO, arreglo: TEXTO,
        },
      },
    },
  },
};

export const INSTRUCCIONES_QA = `Eres QA visual de landings de eventos. Miras capturas de páginas ya terminadas (celular a 390 px y escritorio a 1440 px; las de página completa vienen cortadas en tramos puestos lado a lado) y buscas SOLO errores visuales que se ven, no gustos de diseño:
- imagen_recortada: una foto de una persona con la cabeza, el pelo o la cara cortados por el borde de su caja (un corte recto que parte la cabeza), o el cuerpo cortado de forma rara.
- imagen_deformada: una foto estirada o aplastada.
- imagen_repetida: la misma foto dos veces en una misma página.
- texto_desbordado: texto que se sale de su caja o de la pantalla, cortado, encimado o que no entra (por ejemplo, un título gigante metido en una caja que lo corta).
- desalineado: casillas, íconos, viñetas o botones que no quedan alineados con su texto (una casilla más abajo que la primera línea de su texto).
- contraste: texto que casi no se lee sobre su fondo.
- seccion_vacia: una sección o caja vacía, o un hueco grande sin contenido.
- animacion_rota: algo que claramente era una animación (una cinta de texto que pasa, un carrusel) y quedó a medias: texto gigante quieto y cortado, una pista con huecos, una caja con borde alrededor de un texto que no entra.
- solapamiento: elementos encimados que tapan texto o fotos.
- scroll_horizontal: algo más ancho que la pantalla.
Reglas: reporta solo lo que veas con claridad en las capturas, con la página y la vista donde está. "gravedad": "alta" si se ve roto, "media" si se nota, "baja" si es un detalle. "arreglo" dice en concreto qué cambiar (en CSS o en la estructura), sin rehacer el diseño. Las capturas se tomaron con las animaciones detenidas: una marquesina bien hecha se ve como una banda a todo el ancho con el texto repetido; eso no es un error. Si todo está bien, responde con la lista vacía. En español.`;

/** Lo que usa la pasada de los modelos. Las pruebas lo reemplazan (nunca llaman a modelos pagos). */
export interface MotorQa {
  /** null si se puede usar; si no, el motivo en palabras simples. */
  disponible(): string | null;
  revisar(p: PedidoJson): Promise<string>;
}

/** El motor real: Codex con la suscripción de ChatGPT (sin clave). Se carga solo cuando hace falta. */
export async function motorQaReal(): Promise<MotorQa> {
  const [{ haySesionChatGPT, modoAuth, SIN_SESION_CHATGPT }, { pedirJson }] = await Promise.all([import('./autenticacion.ts'), import('./texto.ts')]);
  return {
    disponible: () => modoAuth() !== 'chatgpt'
      ? 'el generador usa la clave de la API de OpenAI y esta revisión solo corre con la suscripción de ChatGPT (LANDINGS_AUTH=chatgpt)'
      : haySesionChatGPT() ? null : SIN_SESION_CHATGPT.replace(/\s*y toca «Intentar de nuevo»\.?$/, '').replace(/\.$/, ''),
    revisar: p => pedirJson(p, { modo: 'chatgpt' }),
  };
}

/** Motor simulado (modo simular y pruebas): no encuentra nada. */
export const motorQaSimulado: MotorQa = { disponible: () => null, revisar: async () => JSON.stringify({ hallazgos: [] }) };

/** RN_QA_VISUAL=0 (o no, false, off) apaga la pasada. */
export const qaVisualActivo = (v = process.env.RN_QA_VISUAL) => !/^(0|no|false|off)$/i.test(v?.trim() ?? '');
/** Rondas de arreglos como mucho (RN_QA_VISUAL_RONDAS, de 0 a 3; 2 por defecto). 0 = solo avisa. */
export const rondasQa = (v = process.env.RN_QA_VISUAL_RONDAS) => { const n = Number(v); return v !== undefined && v.trim() !== '' && Number.isInteger(n) && n >= 0 && n <= 3 ? n : 2; };

const limpiar = (v: unknown, n = 300) => (typeof v === 'string' ? v.replace(/\s+/g, ' ').trim().slice(0, n) : '');
export const MAX_HALLAZGOS = 12;

/** Lee la respuesta. Lo que no se entiende se descarta; si no es JSON, lanza. */
export function interpretarQa(texto: string, paginas: string[]): HallazgoQa[] {
  const crudo = JSON.parse(texto) as { hallazgos?: unknown[] };
  const salida: HallazgoQa[] = [];
  for (const x of (crudo?.hallazgos ?? []) as Record<string, unknown>[]) {
    const detalle = limpiar(x?.detalle);
    if (!detalle) continue;
    const pagina = limpiar(x.pagina, 40);
    salida.push({
      pagina: paginas.includes(pagina) ? pagina : paginas[0] ?? pagina,
      vista: x.vista === 'movil' || x.vista === 'escritorio' ? x.vista : 'ambas',
      tipo: (TIPOS_QA as readonly string[]).includes(String(x.tipo)) ? (x.tipo as TipoQa) : 'otro',
      gravedad: x.gravedad === 'alta' || x.gravedad === 'baja' ? x.gravedad : 'media',
      donde: limpiar(x.donde, 120), detalle, arreglo: limpiar(x.arreglo), origen: 'ia',
    });
  }
  return salida.slice(0, MAX_HALLAZGOS);
}

/** Los controles visuales deterministas de la revisión que fallaron, como hallazgos. */
const DE_CONTROL: Record<string, TipoQa> = {
  imagenes_repetidas: 'imagen_repetida', fotos_recortadas: 'imagen_recortada', texto_cortado: 'texto_desbordado',
  casillas: 'desalineado', escritorio_scroll: 'scroll_horizontal', movil_scroll: 'scroll_horizontal',
};
export function hallazgosDeRevision(controles: Control[]): HallazgoQa[] {
  return controles.filter(c => !c.ok && DE_CONTROL[c.id]).map(c => ({
    pagina: c.detalle?.match(/^([a-z0-9-]+)[ :(]/)?.[1] ?? 'landing', vista: 'ambas', tipo: DE_CONTROL[c.id], gravedad: 'alta',
    donde: c.nombre, detalle: c.detalle ?? c.nombre, arreglo: 'Ver el detalle del control en la revisión.', origen: 'revision',
  }));
}

export interface CapturaQa { archivo: string; pagina: string; vista: 'movil' | 'escritorio'; tipo: 'pantalla' | 'completa' }

/**
 * Las capturas que mira la IA, como mucho `max`: de cada página, la primera pantalla y la página completa (en
 * tramos) en las dos vistas; primero las landings, después el cuestionario y gracias (de esas, solo la primera
 * pantalla si no alcanza).
 */
export function capturasParaQa(capturas: string[], paginas: Pagina[], max = 14): CapturaQa[] {
  const de = (p: string, vista: 'movil' | 'escritorio') => {
    const base = (f: string) => path.basename(f);
    const pantalla = capturas.filter(f => base(f) === `${p}-${vista}.png`).map(archivo => ({ archivo, pagina: p, vista, tipo: 'pantalla' as const }));
    const completa = capturas.filter(f => new RegExp(`^${p}-${vista}-\\d+\\.jpg$`).test(base(f))).map(archivo => ({ archivo, pagina: p, vista, tipo: 'completa' as const }));
    return { pantalla, completa };
  };
  const landings = paginas.filter(p => p.pagina !== 'registro' && p.pagina !== 'gracias');
  const otras = paginas.filter(p => p.pagina === 'registro' || p.pagina === 'gracias');
  const lista: CapturaQa[] = [];
  for (const p of landings) for (const v of ['escritorio', 'movil'] as const) { const x = de(p.pagina, v); lista.push(...x.pantalla, ...x.completa); }
  for (const p of otras) for (const v of ['movil', 'escritorio'] as const) lista.push(...de(p.pagina, v).pantalla);
  for (const p of otras) for (const v of ['movil', 'escritorio'] as const) lista.push(...de(p.pagina, v).completa);
  return lista.filter(c => fs.existsSync(c.archivo)).slice(0, max);
}

/** Lo que va en informe.json. */
export interface InformeQa {
  ia: boolean;
  omitido?: string;
  rondas: number;
  hallazgos_iniciales: number;
  pendientes: HallazgoQa[];
  revertida?: boolean;
}

export interface OpcionesQa {
  id: string;
  rev: ResultadoRevision;
  motor: MotorQa;
  /** La ronda de arreglos: una sesión del agente de diseño con este prompt. */
  corregir: (prompt: string) => Promise<ResultadoDiseno>;
  /** Vuelve a correr la revisión completa. */
  revisar: () => Promise<ResultadoRevision>;
  rondas?: number;
  avisos: string[];
  alProgreso?: (texto: string) => void;
  signal?: AbortSignal;
}

const graves = (hs: HallazgoQa[]) => hs.filter(h => h.gravedad !== 'baja');
const VISTA: Record<HallazgoQa['vista'], string> = { movil: 'celular', escritorio: 'escritorio', ambas: 'celular y escritorio' };

/** El prompt de una ronda de arreglos. */
export function promptArreglosQa(id: string, hallazgos: HallazgoQa[], ronda: number, total: number): string {
  const r = rutas(id);
  return [
    `# Evento: ${id}`, '',
    `## Arreglos de la revisión visual (ronda ${ronda} de ${total})`, '',
    `Las páginas ya están diseñadas en ${r.evento}/ y pasan la revisión automática. Una revisión visual de las capturas (celular 390 px y escritorio 1440 px) encontró esto:`, '',
    ...hallazgos.map((h, i) => `${i + 1}. [${h.pagina} · ${VISTA[h.vista]} · ${h.tipo}${h.gravedad === 'alta' ? ' · se ve roto' : ''}] ${h.donde ? `${h.donde}: ` : ''}${h.detalle}${h.arreglo ? ` → ${h.arreglo}` : ''}`),
    '',
    '- **Corrige solo esto**, sin rehacer el diseño ni cambiar textos, secciones o colores que no tienen que ver.',
    '- Sigue las reglas de «Fotos de personas», «Cada imagen, una sola vez por página» y «Textos grandes y marquesinas» de tus instrucciones.',
    `- Mira primero las capturas en ${path.join(r.trabajo, 'capturas')} (como mucho 3: las de la página y la vista del primer hallazgo).`,
    `- Después \`npm run revisar -- ${id}\` y mira que pase, que los controles imagenes_repetidas, fotos_recortadas, texto_cortado, casillas y escritorio_scroll estén en ✓, y una captura de lo que cambiaste.`,
    '- Cierra con un resumen de 2 a 4 líneas: qué cambiaste y qué no se pudo.',
  ].join('\n');
}

/** Copia la carpeta del evento (para volver atrás si la ronda rompe algo). */
function respaldar(id: string): string {
  const r = rutas(id);
  const destino = path.join(r.trabajo, 'qa-respaldo');
  fs.rmSync(destino, { recursive: true, force: true });
  fs.cpSync(r.evento, destino, { recursive: true });
  return destino;
}
function restaurar(id: string, respaldo: string) {
  const r = rutas(id);
  fs.rmSync(r.evento, { recursive: true, force: true });
  fs.cpSync(respaldo, r.evento, { recursive: true });
}

/**
 * La pasada de QA visual con sus rondas de arreglos. Nunca lanza: lo que falla va a `avisos`. Devuelve la revisión
 * final (la de la última ronda que pasó), el informe y los diseños de las rondas (para sumar tokens y costo).
 */
export async function pasadaQa(o: OpcionesQa): Promise<{ rev: ResultadoRevision; informe: InformeQa; disenos: ResultadoDiseno[] }> {
  const total = o.rondas ?? rondasQa();
  const disenos: ResultadoDiseno[] = [];
  let rev = o.rev;
  const noDisponible = o.motor.disponible();
  if (noDisponible) o.avisos.push(`La revisión visual con IA se saltó: ${noDisponible}. Quedan los controles visuales automáticos.`);
  const informe: InformeQa = { ia: !noDisponible, ...(noDisponible ? { omitido: noDisponible } : {}), rondas: 0, hallazgos_iniciales: 0, pendientes: [] };
  const fQa = path.join(rutas(o.id).trabajo, 'qa-visual.json');
  let iaViva = !noDisponible;

  const mirar = async (): Promise<HallazgoQa[]> => {
    const hs = hallazgosDeRevision(rev.controles);
    if (!iaViva || o.signal?.aborted) return hs;
    const capturas = capturasParaQa(rev.capturas, rev.paginas);
    if (!capturas.length) return hs;
    o.alProgreso?.('Revisión visual con IA (celular y escritorio)');
    try {
      const texto = await o.motor.revisar({
        instrucciones: INSTRUCCIONES_QA, esquema: ESQUEMA_QA, esfuerzo: 'low', signal: o.signal,
        entrada: [
          `Páginas: ${rev.paginas.map(p => p.pagina).join(', ')}. Las imágenes adjuntas van en este orden:`,
          ...capturas.map((c, i) => `${i + 1}. ${c.pagina} · ${c.vista === 'movil' ? 'celular 390 px' : 'escritorio 1440 px'} · ${c.tipo === 'pantalla' ? 'primera pantalla' : 'página completa en tramos lado a lado'}`),
          ...(hs.length ? ['', 'La revisión automática ya marcó (confírmalo o descártalo mirando, y suma lo que falte):', ...hs.map(h => `- ${h.detalle}`)] : []),
        ].join('\n'),
        imagenes: capturas.map(c => c.archivo),
      });
      return [...hs, ...interpretarQa(texto, rev.paginas.map(p => p.pagina))];
    } catch (e) {
      iaViva = false;
      o.avisos.push(`La revisión visual con IA no pudo terminar (${((e as Error)?.message ?? 'error').replace(/\.$/, '')}): quedan los controles visuales automáticos.`);
      return hs;
    }
  };

  let hallazgos = await mirar();
  informe.hallazgos_iniciales = hallazgos.length;
  for (let ronda = 1; ; ronda++) {
    escribirJson(fQa, { ...informe, hallazgos });
    if (!graves(hallazgos).length || o.signal?.aborted) break;
    if (ronda > total) {
      o.avisos.push(`La revisión visual dejó ${graves(hallazgos).length} detalle(s) sin corregir: ${graves(hallazgos).slice(0, 3).map(h => `${h.pagina}: ${h.detalle}`).join('; ')}${graves(hallazgos).length > 3 ? '…' : ''}`);
      break;
    }
    o.alProgreso?.(`Corrigiendo lo que encontró la revisión visual (ronda ${ronda} de ${total})`);
    let respaldo: string;
    try { respaldo = respaldar(o.id); } catch (e) { o.avisos.push(`No se pudo respaldar el diseño antes de los arreglos (${(e as Error).message}).`); break; }
    const d = await o.corregir(promptArreglosQa(o.id, graves(hallazgos), ronda, total)).catch(e => ({ ok: false, mensaje: (e as Error).message, escrituras: 0 }) as ResultadoDiseno);
    if ('tokens' in d) disenos.push(d);
    informe.rondas = ronda;
    if (!d.escrituras) {
      o.avisos.push(`La ronda ${ronda} de arreglos visuales no cambió nada${d.ok ? '' : ` (${d.mensaje})`}.`);
      fs.rmSync(respaldo, { recursive: true, force: true });
      break;
    }
    o.alProgreso?.('Revisando los arreglos');
    const nueva = await o.revisar().catch(() => null);
    if (!nueva?.ok) {
      // La ronda rompió algo que bloquea: se vuelve a lo de antes y se revisa de nuevo para que las capturas y los
      // controles sean los de esa versión.
      restaurar(o.id, respaldo);
      fs.rmSync(respaldo, { recursive: true, force: true });
      informe.revertida = true;
      o.avisos.push(`La ronda ${ronda} de arreglos visuales rompió algo que bloquea${nueva ? ` (${nueva.controles.filter(c => c.bloquea && !c.ok).map(c => c.nombre.toLowerCase()).join(', ')})` : ''}: se dejó el diseño anterior.`);
      rev = await o.revisar().catch(() => rev);
      hallazgos = hallazgosDeRevision(rev.controles);
      break;
    }
    fs.rmSync(respaldo, { recursive: true, force: true });
    rev = nueva;
    hallazgos = await mirar();
  }
  informe.pendientes = graves(hallazgos);
  escribirJson(fQa, { ...informe, hallazgos });
  return { rev, informe, disenos };
}
