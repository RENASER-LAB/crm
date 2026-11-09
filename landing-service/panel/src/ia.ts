/**
 * Las dos llamadas a modelos del panel, las dos a OpenAI: proponer un cuestionario y crear fotos.
 * El cuestionario va con la suscripción de ChatGPT (Codex, ver codex.ts) o con la clave (Responses API).
 * Las fotos van con la herramienta de imágenes de Codex y la suscripción (modo chatgpt) o con la Images API y la
 * clave (modo apikey, y respaldo si la suscripción falla por algo que no es la sesión ni el límite del plan).
 */
import path from 'node:path';
import { randomUUID } from 'node:crypto';
import { promises as fs } from 'node:fs';
import { Cuestionario, TIPOS_PREGUNTA } from '@rn/contratos';
import { ErrorPanel } from './errores.ts';
import { escribirJSON, leerJSON, type Rutas } from './rutas.ts';
import { mensajesZod } from './brief-panel.ts';
import type { MotorCodex } from './codex.ts';

/* ---------- Proponer cuestionario ---------- */

const OPCION = { type: 'object', additionalProperties: false, required: ['texto', 'descalifica', 'puntos'], properties: { texto: { type: 'string' }, descalifica: { type: 'boolean' }, puntos: { type: 'integer' } } };
const PREGUNTA = {
  type: 'object', additionalProperties: false, required: ['id', 'tipo', 'etiqueta', 'requerida', 'opciones', 'palabra'],
  properties: { id: { type: 'string' }, tipo: { type: 'string', enum: [...TIPOS_PREGUNTA] }, etiqueta: { type: 'string' }, requerida: { type: 'boolean' }, opciones: { type: 'array', items: OPCION }, palabra: { anyOf: [{ type: 'string' }, { type: 'null' }] } },
};
/** JSON Schema del Cuestionario para la salida estructurada (todas las claves obligatorias, como pide el modo estricto). */
export const ESQUEMA_CUESTIONARIO = {
  type: 'object', additionalProperties: false, required: ['version', 'titulo', 'intro', 'pasos', 'puntaje_minimo', 'consentimiento_datos'],
  properties: {
    version: { type: 'integer' }, titulo: { type: 'string' },
    intro: { type: 'object', additionalProperties: false, required: ['etiqueta', 'texto'], properties: { etiqueta: { type: 'string' }, texto: { type: 'string' } } },
    pasos: { type: 'array', items: { type: 'object', additionalProperties: false, required: ['titulo', 'preguntas'], properties: { titulo: { type: 'string' }, preguntas: { type: 'array', items: PREGUNTA } } } },
    puntaje_minimo: { anyOf: [{ type: 'integer' }, { type: 'null' }] }, consentimiento_datos: { type: 'boolean' },
  },
};

const SISTEMA = `Armas cuestionarios de registro para los eventos presenciales de Renaser (Kelin Merma; desarrollo personal y de negocios, Arequipa, Perú).
Escribes en español peruano, con frases cortas, directas y cálidas, como los formularios actuales de la marca.
Reglas:
- El paso 1 se llama "Tus datos" y pide el nombre (tipo nombre, id "nombre") y el WhatsApp (tipo whatsapp, id "telefono"). Puedes sumar el correo (email) y "¿Cómo te enteraste del evento?".
- Entre 4 y 8 pasos, con 1 a 3 preguntas cada uno. Una idea por pregunta.
- Si el cuestionario es un filtro, incluye preguntas de compromiso donde alguna opción descalifica (descalifica: true), por ejemplo la autorización de imagen y el compromiso de asistir. Si no es filtro, ninguna opción descalifica.
- Nunca preguntes por salud, enfermedades, religión, datos de tarjetas ni de cuentas bancarias.
- Las preguntas de opción llevan entre 2 y 7 opciones. Las demás llevan "opciones": [].
- "palabra" solo se usa en el tipo palabra_clave (por ejemplo "CONTESTARÉ"); en el resto es null.
- No agregues la casilla de política de privacidad: la pone el sistema.
- version es 1 y consentimiento_datos es true.`;

const PROHIBIDO = /(salud|enfermedad|diagn[oó]stic|medicament|religi|iglesia|tarjeta de cr[eé]dito|tarjeta de d[eé]bito|cvv|cuenta bancaria|n[uú]mero de cuenta)/i;

/** Corrige lo que el modelo suele dejar raro (ids, opciones vacías) y valida con zod. */
export function normalizarPropuesta(crudo: any): { cuestionario: Cuestionario; avisos: string[] } {
  const avisos: string[] = [];
  const usados = new Set<string>();
  const idDe = (q: any) => {
    const fijo = q.tipo === 'nombre' ? 'nombre' : q.tipo === 'whatsapp' ? 'telefono' : q.tipo === 'email' ? 'email' : q.tipo === 'sesion' ? 'sesion' : null;
    let base = fijo ?? (String(q.id || q.etiqueta || 'pregunta').normalize('NFD').replace(/[̀-ͯ]/g, '').toLowerCase().replace(/[^a-z0-9]+/g, '_').replace(/^_+|_+$/g, '').replace(/^(\d)/, 'p_$1').slice(0, 40) || 'pregunta');
    let id = base, n = 2; while (usados.has(id)) id = `${base}_${n++}`; usados.add(id); return id;
  };
  const pasos = (crudo?.pasos ?? []).map((p: any) => ({
    titulo: p.titulo,
    preguntas: (p.preguntas ?? []).filter((q: any) => {
      const malo = PROHIBIDO.test(`${q.etiqueta} ${(q.opciones ?? []).map((o: any) => o.texto).join(' ')}`);
      if (malo) avisos.push(`Quitamos la pregunta "${q.etiqueta}": no se pregunta por salud, religión ni datos de pago.`);
      return !malo;
    }).map((q: any) => {
      const conOpciones = q.tipo === 'opcion_unica' || q.tipo === 'opcion_multiple';
      return { id: idDe(q), tipo: q.tipo, etiqueta: q.etiqueta, requerida: q.requerida !== false, ...(conOpciones ? { opciones: q.opciones } : {}), ...(q.tipo === 'palabra_clave' ? { palabra: q.palabra || 'CONTESTARÉ' } : {}) };
    }),
  })).filter((p: any) => p.preguntas.length);
  const r = Cuestionario.safeParse({ ...crudo, version: 1, pasos, consentimiento_datos: true });
  if (!r.success) throw new ErrorPanel(422, 'La IA armó un cuestionario que no cumple las reglas. Inténtalo otra vez o parte de una plantilla.', mensajesZod(r.error));
  return { cuestionario: r.data, avisos };
}

/** Lo que se usa del cliente de OpenAI (Responses API). Las pruebas pasan uno falso. */
export interface ClienteOpenAI { responses: { create(params: any): Promise<any> } }

/** Modelo y esfuerzo del cuestionario: los mismos MODELO y ESFUERZO del agente diseñador. */
export const modeloTexto = (v = process.env.MODELO) => v?.trim() || 'gpt-6.1-sol';
const ESFUERZOS = ['minimal', 'low', 'medium', 'high', 'xhigh', 'max'];
export const esfuerzoTexto = (v = process.env.ESFUERZO) => (ESFUERZOS.includes(v ?? '') ? v! : 'medium');

/** Errores de la API de OpenAI en palabras simples (sin saldo, clave, límite, saturado, modelo). El resto pasa igual. */
export function errorOpenAI(e: unknown): unknown {
  if (e instanceof ErrorPanel) return e;
  const status = (e as { status?: number })?.status;
  const codigo = String((e as { code?: unknown })?.code ?? '');
  const texto = `${(e as Error)?.message ?? ''} ${codigo} ${JSON.stringify((e as { error?: unknown })?.error ?? '')}`;
  const despues = 'Mientras tanto, parte de una plantilla o de cero.';
  if (/insufficient_quota|exceeded your current quota|billing/i.test(texto)) return new ErrorPanel(402, `Sin saldo en OpenAI: la cuenta se quedó sin créditos o llegó a su tope de gasto. Recarga en platform.openai.com (Billing) para que la IA arme el cuestionario. ${despues}`);
  if (/model_not_found|model.{0,60}(does not exist|not found|do not have access)/i.test(texto)) return new ErrorPanel(502, `El modelo ${modeloTexto()} no está disponible para esta cuenta de OpenAI: revisa MODELO en el .env del servidor. ${despues}`);
  if (status === 401) return new ErrorPanel(502, `La clave de OpenAI no funciona: revisa OPENAI_API_KEY en el .env del servidor. ${despues}`);
  if (status === 403) return new ErrorPanel(502, `La cuenta de OpenAI no tiene permiso para usar este modelo o está desactivada: revísala en platform.openai.com. ${despues}`);
  if (status === 429 || /rate.?limit/i.test(texto)) return new ErrorPanel(503, 'OpenAI frenó las llamadas por el límite de uso de la cuenta. Espera unos minutos y vuelve a intentarlo.');
  if ((status ?? 0) >= 500 || /overloaded/i.test(texto)) return new ErrorPanel(503, 'OpenAI está saturado en este momento. Espera unos minutos y vuelve a intentarlo.');
  return e;
}

/** Un error de Codex (suscripción de ChatGPT) en el panel. El mensaje ya viene en palabras simples. */
export function errorCodex(e: unknown): ErrorPanel {
  if (e instanceof ErrorPanel) return e;
  const causa = (e as { causa?: string })?.causa;
  const mensaje = (e as Error)?.message || 'La IA no pudo responder.';
  const despues = 'Mientras tanto, parte de una plantilla o de cero.';
  if (causa === 'saturado') return new ErrorPanel(503, mensaje);
  if (causa === 'sin_saldo') return new ErrorPanel(402, `${mensaje} ${despues}`);
  if (causa === 'clave') return new ErrorPanel(503, `${mensaje} ${despues}`);
  return new ErrorPanel(502, `${mensaje} ${despues}`);
}

export interface PedidoPropuesta { campana: string; indicaciones?: string; filtro?: boolean; acceso?: string; ciudad?: string }

/** El cliente de la Responses API (modo apikey) o Codex (modo chatgpt). */
export async function proponerCuestionario(cliente: ClienteOpenAI | MotorCodex, pedido: PedidoPropuesta, plantillas: Cuestionario[]) {
  const ejemplos = plantillas.slice(0, 2).map((p, i) => `Ejemplo ${i + 1}:\n${JSON.stringify(p)}`).join('\n\n');
  const entrada = `Evento: ${pedido.campana}${pedido.ciudad ? ` (${pedido.ciudad})` : ''}.
Acceso: ${pedido.acceso === 'pagado' ? 'de pago' : 'gratuito'}. ${pedido.filtro === false ? 'El cuestionario es solo para conocerlos: nadie queda fuera.' : 'El cuestionario es un filtro: ellos eligen quién entra.'}
${pedido.indicaciones ? `Indicaciones del equipo: ${pedido.indicaciones}\n` : ''}
${ejemplos ? `Cuestionarios actuales de la marca, como referencia de tono y estructura:\n\n${ejemplos}` : ''}

Arma el cuestionario para este evento.`;
  const texto = 'pedirJson' in cliente
    ? await cliente.pedirJson({ instrucciones: `${SISTEMA}\nResponde solo con el JSON del cuestionario.`, entrada, esquema: ESQUEMA_CUESTIONARIO }).catch(e => { throw errorCodex(e); })
    : await textoResponses(cliente, entrada);
  let crudo: unknown;
  try { crudo = JSON.parse(texto); } catch { throw new ErrorPanel(502, 'La IA respondió algo que no se pudo leer. Inténtalo otra vez.'); }
  const filtrado = normalizarPropuesta(crudo);
  if (pedido.filtro === false) filtrado.cuestionario.pasos.forEach(p => p.preguntas.forEach(q => q.opciones?.forEach(o => (o.descalifica = false))));
  return filtrado;
}

/** Modo apikey: la Responses API con salida estructurada estricta. */
async function textoResponses(cliente: ClienteOpenAI, entrada: string): Promise<string> {
  const resp = await cliente.responses.create({
    model: modeloTexto(),
    reasoning: { effort: esfuerzoTexto() },
    max_output_tokens: 16000,
    store: false,
    text: { format: { type: 'json_schema', name: 'cuestionario', strict: true, schema: ESQUEMA_CUESTIONARIO } },
    instructions: SISTEMA,
    input: entrada,
  }).catch(e => { throw errorOpenAI(e); });
  const partes = (resp.output ?? []).flatMap((o: any) => (o.type === 'message' ? o.content ?? [] : []));
  if (partes.some((c: any) => c.type === 'refusal') || resp.incomplete_details?.reason === 'content_filter')
    throw new ErrorPanel(422, 'La IA no pudo armar este cuestionario. Prueba con otras indicaciones o parte de una plantilla.');
  if (resp.status === 'incomplete') throw new ErrorPanel(502, 'La respuesta de la IA quedó cortada. Inténtalo otra vez.');
  return resp.output_text ?? partes.filter((c: any) => c.type === 'output_text').map((c: any) => c.text).join('');
}

/* ---------- Fotos con IA ---------- */

export const MODELO_FOTOS = 'gpt-image-2.5-sunburst';
const VARIACIONES = [
  'de cintura para arriba, mirando a cámara con una sonrisa serena',
  'de tres cuartos, de medio muslo para arriba, explicando algo con una mano',
  'de cintura para arriba, con las manos juntas a la altura del pecho, expresión segura',
  'de rodillas para arriba, mirada lateral pensativa',
];
const CAMBIOS: Record<string, string> = {
  ropa: 'Puede cambiar la ropa por otra elegante y sobria.',
  pose: 'Puede cambiar la pose.',
  fondo: 'Puede cambiar el fondo por uno liso de estudio o por un escenario con luces suaves.',
  encuadre: 'Puede cambiar el encuadre.',
};

/** La guarda de identidad va siempre primero. */
export function promptFoto(cambios: string[], texto: string, i: number) {
  const pedidos = cambios.map(c => CAMBIOS[c.toLowerCase()]).filter(Boolean);
  return [
    'Retrato fotográfico de la misma persona de las fotos de referencia. Mantén exactamente su cara, sus facciones, su piel, su pelo, su edad y su cuerpo. No la embellezcas, no la adelgaces ni la rejuvenezcas.',
    ...pedidos,
    'Lo que no se pide cambiar se queda como en sus fotos.',
    texto.trim() ? `Indicaciones: ${texto.trim()}.` : '',
    `Encuadre: ${VARIACIONES[i % VARIACIONES.length]}. Nunca de cuerpo entero.`,
    'La persona aparece sola, sin texto, sin logos y sin marcas de agua.',
  ].filter(Boolean).join(' ');
}

export interface Referencia { nombre: string; datos: Buffer; tipo: string }
export interface PedidoFotos { borrador: string; ponente: string; referencias: Referencia[]; cambios: string[]; texto: string }

/** Tamaño de las fotos (vertical 2:3), igual con la clave que con la suscripción. */
export const TAMANO_FOTO = { ancho: 1024, alto: 1536 } as const;
/** Lo que queda en fotos-ia.json como modelo de las fotos hechas con la suscripción. */
export const MODELO_FOTOS_CHATGPT = 'codex image_gen (suscripción de ChatGPT)';

export type ViaFotos = 'chatgpt' | 'apikey';
export interface MotoresFotos {
  /** Con la suscripción de ChatGPT (codex.ts). Si está, va primero. */
  codex?: NonNullable<MotorCodex['crearImagen']> | null;
  /** La clave de la API: modo apikey, o respaldo de la suscripción. */
  apiKey?: string | null;
  fetch: typeof fetch;
}

/** Un fallo de las fotos con la suscripción, en el panel. */
export function errorFotosCodex(e: unknown): ErrorPanel {
  if (e instanceof ErrorPanel) return e;
  const causa = (e as { causa?: string })?.causa;
  const mensaje = (e as Error)?.message || 'La suscripción de ChatGPT no pudo crear las fotos.';
  if (causa === 'saturado' || causa === 'clave') return new ErrorPanel(503, mensaje);
  if (causa === 'sin_saldo') return new ErrorPanel(402, mensaje);
  return new ErrorPanel(502, mensaje);
}

/** Una foto con la Images API y la clave. */
async function fotoApi(fetchImpl: typeof fetch, apiKey: string, prompt: string, referencias: Referencia[], i: number) {
  const form = new FormData();
  form.append('model', MODELO_FOTOS);
  form.append('prompt', prompt);
  form.append('n', '1');
  form.append('size', `${TAMANO_FOTO.ancho}x${TAMANO_FOTO.alto}`);
  for (const ref of referencias) form.append('image[]', new Blob([new Uint8Array(ref.datos)], { type: ref.tipo || 'image/jpeg' }), ref.nombre);
  const resp = await fetchImpl('https://api.openai.com/v1/images/edits', { method: 'POST', headers: { Authorization: `Bearer ${apiKey}` }, body: form });
  const json: any = await resp.json().catch(() => ({}));
  if (!resp.ok) throw new ErrorPanel(502, `No se pudo crear la foto ${i + 1}: ${json?.error?.message ?? `OpenAI respondió ${resp.status}`}`);
  const b64 = json?.data?.[0]?.b64_json;
  if (!b64) throw new ErrorPanel(502, `OpenAI no devolvió la foto ${i + 1}.`);
  return { png: Buffer.from(b64, 'base64'), uso: json.usage ?? null };
}

/**
 * Crea `cantidad` fotos. Con `codex`, usa la suscripción de ChatGPT; si falla por algo que no es la sesión ni el
 * límite del plan y hay clave, sigue con la clave (y lo avisa). Sin `codex`, la Images API con la clave.
 */
export async function crearFotos(r: Rutas, motores: MotoresFotos, pedido: PedidoFotos, cantidad = 4) {
  const dir = path.join(r.trabajo, '_borradores', pedido.borrador, 'fotos-ia');
  await fs.mkdir(dir, { recursive: true });
  const costoUnidad = Number(process.env.RN_COSTO_FOTO_IA ?? 0.0825);
  const referencias = pedido.referencias.slice(0, 4);
  const fotos: { id: string; url: string }[] = [];
  const usos: unknown[] = [];
  let via: ViaFotos = motores.codex ? 'chatgpt' : 'apikey';
  let conClave = 0;
  let aviso: string | null = null;
  for (let i = 0; i < cantidad; i++) {
    const prompt = promptFoto(pedido.cambios, pedido.texto, i);
    let png: Buffer | null = null;
    if (via === 'chatgpt') {
      try {
        const hecha = await motores.codex!({ prompt, referencias: referencias.map(f => ({ nombre: f.nombre, datos: f.datos })), ...TAMANO_FOTO });
        png = hecha.png;
        usos.push({ via: 'chatgpt', ...(hecha.prompt ? { prompt_revisado: hecha.prompt } : {}) });
      } catch (e) {
        if ((e as { sinRespaldo?: boolean })?.sinRespaldo || !motores.apiKey) throw errorFotosCodex(e);
        via = 'apikey';
        aviso = `La suscripción de ChatGPT no pudo crear las fotos (${((e as Error)?.message ?? '').replace(/\.$/, '')}), así que se crearon con la clave de la API de OpenAI (≈ ${costoUnidad.toFixed(2).replace('.', ',')} USD cada una).`;
      }
    }
    if (!png) {
      if (!motores.apiKey) throw new ErrorPanel(503, 'Falta la clave de OpenAI (OPENAI_API_KEY) en el servidor, así que no se pueden crear fotos con IA.');
      const hecha = await fotoApi(motores.fetch, motores.apiKey, prompt, referencias, i);
      png = hecha.png;
      usos.push(hecha.uso);
      conClave++;
    }
    const id = `${randomUUID()}.png`;
    await fs.writeFile(path.join(dir, id), png);
    fotos.push({ id, url: `/api/fotos-ia/${pedido.borrador}/${id}` });
  }
  const registro = path.join(r.trabajo, '_borradores', pedido.borrador, 'fotos-ia.json');
  const previo = (await leerJSON<unknown[]>(registro)) ?? [];
  const costo_usd = Math.round(costoUnidad * conClave * 10000) / 10000;
  const modelo = conClave === 0 ? MODELO_FOTOS_CHATGPT : conClave === fotos.length ? MODELO_FOTOS : `${MODELO_FOTOS_CHATGPT} + ${MODELO_FOTOS}`;
  await escribirJSON(registro, [...previo, { en: new Date().toISOString(), ponente: pedido.ponente, modelo, via, fotos: fotos.map(f => f.id), costo_usd, costo_estimado: true, uso: usos }]);
  return { fotos, costo_usd, via: conClave === 0 ? 'chatgpt' as const : 'apikey' as const, ...(aviso ? { aviso } : {}) };
}
