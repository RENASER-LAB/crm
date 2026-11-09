/**
 * Fotos con la suscripción de ChatGPT: la herramienta de imágenes que trae Codex (`image_gen.imagegen`, feature
 * `image_generation`). La usa el panel para las «Fotos con IA» cuando LANDINGS_AUTH=chatgpt; en modo apikey el
 * panel sigue con la Images API y la clave (panel/src/ia.ts).
 *
 * Lo que hace Codex (visto en el binario de @openai/codex-sdk 0.167.0, sin llamadas reales):
 * - La herramienta recibe `prompt`, `transparent_background` y `referenced_image_paths` (rutas locales de las
 *   fotos a editar). No tiene tamaño: el tamaño lo elige el modelo, así que aquí se recorta a `ancho`×`alto`.
 * - Llama a `images/generations` o `images/edits` del mismo backend que el resto de Codex: con la sesión de
 *   ChatGPT, el de la suscripción. No hace falta OPENAI_API_KEY.
 * - Guarda el PNG en CODEX_HOME/generated_images/… y, si el plan llegó a su límite, falla con `usageLimitExceeded`.
 *
 * El hilo corre en una carpeta temporal con las referencias, en sandbox de solo lectura, sin red para comandos, sin
 * búsqueda web y sin shell: solo puede mirar las fotos y llamar a la herramienta de imágenes.
 */
import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import sharp from 'sharp';
import { Codex, type ThreadOptions, type TurnOptions, type Input } from '@openai/codex-sdk';
import { codexHome, haySesionChatGPT, modoAuth, type ModoAuth } from './autenticacion.ts';
import { ERRORES_API, configBaseCodex, entornoCodex, errorDeTexto, lineaUtil, modelo } from './disenar.ts';
import { ErrorCodex } from './texto.ts';

export interface PedidoImagen {
  /** Lo que se pide (la guarda de identidad ya va dentro). */
  prompt: string;
  /** Fotos de referencia: la herramienta las edita. */
  referencias: { nombre: string; datos: Buffer }[];
  /** Tamaño final del PNG (se recorta al centro de atención si el modelo devuelve otra proporción). */
  ancho: number;
  alto: number;
  /** Fondo transparente (la persona recortada). Por defecto, no. */
  transparente?: boolean;
  signal?: AbortSignal;
}

export interface ImagenCreada { png: Buffer; /** El prompt que usó la herramienta, si Codex lo informa. */ prompt?: string }

/** Lo que hace falta de un hilo de Codex. Las pruebas lo reemplazan. */
export interface HiloImagen {
  readonly id: string | null;
  run(input: Input, opciones?: TurnOptions): Promise<{ finalResponse: string; items: unknown[] }>;
}
export type CrearHiloImagen = (c: { codex: ConstructorParameters<typeof Codex>[0]; hilo: ThreadOptions }) => HiloImagen;

const crearHiloCodex: CrearHiloImagen = c => new Codex(c.codex).startThread(c.hilo);

/**
 * Error de las fotos con la suscripción. `sinRespaldo`: la sesión no está o venció, o se llegó al límite del plan;
 * el panel lo dice y no pasa a la clave (gastaría sin que nadie lo decida). En los demás casos puede usar la clave.
 */
export class ErrorImagen extends ErrorCodex {
  constructor(mensaje: string, causa: string | undefined, readonly sinRespaldo: boolean) { super(mensaje, causa); this.name = 'ErrorImagen'; }
}

const INSTRUCCIONES = `Creas una sola foto por pedido con la herramienta de imágenes (image_gen.imagegen).
- Llama a la herramienta una sola vez, con el prompt del pedido tal cual, transparent_background en true solo si el pedido dice «Fondo transparente: sí» (si no, en false) y referenced_image_paths con TODAS las rutas de fotos de referencia que trae el pedido.
- No corras comandos, no escribas archivos y no preguntes nada.
- Si la herramienta falla o no está disponible, responde solo «ERROR: » y el motivo que dio. Si funcionó, responde solo «LISTO».`;

/** Opciones de Codex para crear una imagen. Nunca lleva clave: solo se usa con la sesión de ChatGPT. */
export function opcionesImagen(carpeta: string) {
  const base = configBaseCodex();
  return {
    codex: {
      env: entornoCodex(codexHome()),
      config: {
        ...base,
        // Solo la herramienta de imágenes y ver las fotos: sin shell ni nada más.
        features: { ...base.features, image_generation: true, view_image: true, shell_tool: false, unified_exec: false },
        developer_instructions: INSTRUCCIONES,
        project_doc_max_bytes: 0,
      },
    },
    hilo: {
      model: modelo(), modelReasoningEffort: 'low', workingDirectory: carpeta, skipGitRepoCheck: true,
      sandboxMode: 'read-only', networkAccessEnabled: false, webSearchMode: 'disabled', approvalPolicy: 'never',
    } satisfies ThreadOptions,
  };
}

/** Carpeta donde Codex deja las imágenes generadas. */
export const carpetaGeneradas = (home = codexHome()) => path.join(home, 'generated_images');

const ES_IMAGEN = /\.(png|jpe?g|webp)$/i;

/** Todas las imágenes de una carpeta (recursivo), con su fecha. */
function listarImagenes(dir: string): Map<string, number> {
  const out = new Map<string, number>();
  const visitar = (d: string) => {
    let entradas: fs.Dirent[];
    try { entradas = fs.readdirSync(d, { withFileTypes: true }); } catch { return; }
    for (const e of entradas) {
      const p = path.join(d, e.name);
      if (e.isDirectory()) visitar(p);
      else if (e.isFile() && ES_IMAGEN.test(e.name)) { try { out.set(p, fs.statSync(p).mtimeMs); } catch { /* se borró */ } }
    }
  };
  visitar(dir);
  return out;
}

/** Imágenes ya tomadas por otro pedido en curso (dos pedidos a la vez ven la misma carpeta). */
const tomadas = new Set<string>();

/**
 * La imagen que dejó el hilo: la ruta que informa Codex (`saved_path`) si la trae; si no, la imagen nueva en
 * generated_images que esté en la carpeta del hilo o, a falta de eso, la más reciente que nadie haya tomado.
 */
export function imagenDelHilo(items: unknown[], antes: Map<string, number>, idHilo: string | null, home = codexHome()): string | null {
  for (const it of items as Record<string, unknown>[]) {
    const p = it?.saved_path ?? it?.savedPath;
    if (typeof p === 'string' && ES_IMAGEN.test(p) && fs.existsSync(p) && !tomadas.has(p)) return p;
  }
  const nuevas = [...listarImagenes(carpetaGeneradas(home))].filter(([p, t]) => !tomadas.has(p) && antes.get(p) !== t);
  if (!nuevas.length) return null;
  const delHilo = idHilo ? nuevas.filter(([p]) => p.includes(idHilo)) : [];
  const candidatas = (delHilo.length ? delHilo : nuevas).sort((a, b) => b[1] - a[1]);
  return candidatas[0][0];
}

/** Un fallo de las fotos en palabras simples, con si puede pasar a la clave. */
export function errorImagen(texto: string): ErrorImagen {
  if (/usage.?limit|usageLimitExceeded|hit your usage/i.test(texto)) return new ErrorImagen(ERRORES_API.limite_suscripcion.mensaje, 'saturado', true);
  const corte = errorDeTexto(texto, modelo(), 'chatgpt');
  if (corte === ERRORES_API.sesion_vencida) return new ErrorImagen(corte.mensaje, corte.causa, true);
  if (corte === ERRORES_API.limite_suscripcion) return new ErrorImagen(corte.mensaje, corte.causa, true);
  return new ErrorImagen(corte?.mensaje ?? `La suscripción de ChatGPT no pudo crear la foto: ${lineaUtil(texto) || 'error desconocido'}.`, corte?.causa, false);
}

const orientacionDe = (ancho: number, alto: number) => (Math.abs(ancho - alto) / Math.max(ancho, alto) < 0.08 ? 'cuadrada' : alto > ancho ? 'vertical' : 'horizontal');

/**
 * Escala al tamaño pedido (como `size` de la Images API) y lo deja en PNG, sin cortar la cabeza de nadie:
 * - con fondo transparente (la persona recortada) no se recorta nada: se encaja entera y el espacio que sobra queda
 *   transparente, con la persona apoyada abajo (así el corte del busto coincide con el borde de abajo);
 * - si la foto vino más alta que lo pedido, se recorta solo por abajo (la cabeza queda entera: antes el recorte
 *   «de atención» podía partir la cabeza con un corte recto arriba);
 * - si vino más ancha, se recorta a los lados, hacia donde está lo importante.
 */
export async function ajustarTamano(datos: Buffer, ancho: number, alto: number, o: { transparente?: boolean } = {}): Promise<Buffer> {
  const { data, info } = await sharp(datos).rotate().png().toBuffer({ resolveWithObject: true });
  if (o.transparente && info.channels === 4 && !(await sharp(data).stats()).isOpaque) {
    return sharp(data).resize(ancho, alto, { fit: 'contain', position: 'south', background: { r: 0, g: 0, b: 0, alpha: 0 } }).png().toBuffer();
  }
  const masAlta = info.width / Math.max(1, info.height) < ancho / Math.max(1, alto);
  return sharp(data).resize(ancho, alto, { fit: 'cover', position: masAlta ? 'north' : sharp.strategy.attention }).png().toBuffer();
}

/**
 * Qué parte de cada borde de una imagen con transparencia está ocupada (fracción de píxeles con alfa > 128 en la
 * primera/última fila y columna). Una persona recortada que llega al borde de arriba quedó con la cabeza cortada;
 * que llegue al de abajo es lo normal (el busto). Sin transparencia devuelve null.
 */
export async function bordesOcupados(datos: Buffer): Promise<{ arriba: number; abajo: number; izquierda: number; derecha: number } | null> {
  if ((await sharp(datos).stats()).isOpaque) return null;
  const { data, info } = await sharp(datos).ensureAlpha().raw().toBuffer({ resolveWithObject: true });
  const { width: w, height: h, channels: c } = info;
  const alfa = (x: number, y: number) => data[(y * w + x) * c + c - 1];
  let arriba = 0, abajo = 0, izquierda = 0, derecha = 0;
  for (let x = 0; x < w; x++) { if (alfa(x, 0) > 128) arriba++; if (alfa(x, h - 1) > 128) abajo++; }
  for (let y = 0; y < h; y++) { if (alfa(0, y) > 128) izquierda++; if (alfa(w - 1, y) > 128) derecha++; }
  return { arriba: arriba / w, abajo: abajo / w, izquierda: izquierda / h, derecha: derecha / h };
}

/**
 * Crea una foto con la herramienta de imágenes de Codex y la suscripción de ChatGPT. Lanza ErrorImagen con el
 * motivo en palabras simples. La imagen que deja Codex en CODEX_HOME se borra después de leerla.
 */
export async function crearImagen(p: PedidoImagen, op: { crearHilo?: CrearHiloImagen; home?: string } = {}): Promise<ImagenCreada> {
  const home = op.home ?? codexHome();
  if (!op.crearHilo) {
    const modo: ModoAuth = modoAuth();
    if (modo !== 'chatgpt' || !haySesionChatGPT(home)) throw new ErrorImagen(ERRORES_API.sin_sesion.mensaje, 'clave', true);
  }
  fs.mkdirSync(home, { recursive: true });
  const carpeta = fs.mkdtempSync(path.join(os.tmpdir(), 'rn-foto-'));
  let elegida: string | null = null;
  try {
    const rutas = p.referencias.map((r, i) => {
      const destino = path.join(carpeta, `referencia-${i + 1}${path.extname(r.nombre).toLowerCase() || '.jpg'}`);
      fs.writeFileSync(destino, r.datos);
      return destino;
    });
    const antes = listarImagenes(carpetaGeneradas(home));
    const hilo = (op.crearHilo ?? crearHiloCodex)(opcionesImagen(carpeta));
    const texto = `Pedido de foto.
Fotos de referencia (referenced_image_paths):
${rutas.map(r => `- ${r}`).join('\n')}
Formato: ${orientacionDe(p.ancho, p.alto)}, ${p.ancho}×${p.alto} (proporción ${p.ancho}:${p.alto}).
Fondo transparente: ${p.transparente ? 'sí' : 'no'}.
Prompt:
${p.prompt}`;
    let r: { finalResponse: string; items: unknown[] };
    try {
      r = await hilo.run([{ type: 'text', text: texto }, ...rutas.map(path => ({ type: 'local_image' as const, path }))], p.signal ? { signal: p.signal } : {});
    } catch (e) {
      throw errorImagen((e as Error)?.message ?? String(e));
    }
    elegida = imagenDelHilo(r.items ?? [], antes, hilo.id, home);
    if (!elegida) {
      const motivo = r.finalResponse?.replace(/^ERROR:\s*/i, '').trim();
      if (motivo && /usage.?limit|usageLimitExceeded/i.test(motivo)) throw errorImagen(motivo);
      throw new ErrorImagen(`La suscripción de ChatGPT no devolvió la foto${motivo && !/^LISTO$/i.test(motivo) ? `: ${lineaUtil(motivo)}` : ''}.`, undefined, false);
    }
    tomadas.add(elegida);
    const png = await ajustarTamano(fs.readFileSync(elegida), p.ancho, p.alto, { transparente: p.transparente });
    const revisado = (r.items as Record<string, unknown>[]).find(i => typeof i?.revised_prompt === 'string')?.revised_prompt as string | undefined;
    return { png, ...(revisado ? { prompt: revisado } : {}) };
  } finally {
    fs.rmSync(carpeta, { recursive: true, force: true });
    // Son fotos de una persona: no se dejan copias en CODEX_HOME.
    if (elegida) { fs.rmSync(elegida, { force: true }); tomadas.delete(elegida); }
  }
}
