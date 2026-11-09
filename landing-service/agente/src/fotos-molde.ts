/**
 * Fotos del ponente al estilo del molde ("Que se parezca a esta").
 *
 * Si el molde tiene fotos de una persona en lugares clave (la portada, el bloque de quien dirige), el diseño se
 * parece mucho más cuando la foto del ponente tiene la misma composición: el mismo encuadre, la pose, la luz, el
 * tratamiento del fondo (por ejemplo, recortada sobre negro) y un vestuario del mismo estilo. Aquí:
 *
 * 1. se toman las imágenes grandes que recortó la captura del molde (referencias.ts, `imagenes` de la ficha);
 * 2. Codex las mira (solo lectura, salida estructurada) y dice cuáles muestran a una persona, qué papel cumplen y
 *    cómo es la foto, sin describir a la persona;
 * 3. por cada una de la portada o de quien dirige (hasta RN_FOTOS_MOLDE_MAX, 3 por defecto) se crea una foto del
 *    ponente con la herramienta de imágenes de Codex y la suscripción de ChatGPT (imagenes.ts): sus fotos reales
 *    van como referencia de identidad y el recorte del molde, solo como guía de composición;
 * 4. las fotos quedan en medios/ (grupo «ia», con `molde`) y el prompt del diseño dice dónde va cada una.
 *
 * Reglas: solo ponentes con `ia_autorizada` en marca.json; nunca la cara del molde; testimonios, grupos y galerías
 * del molde no se recrean (serían personas inventadas). Si algo falla (sin sesión, límite del plan, sin fotos del
 * ponente) se avisa y el diseño sigue con las fotos reales. Lo creado se guarda en trabajo/<id>/fotos-molde/ y se
 * reutiliza en los reintentos y en los pedidos de cambios. RN_FOTOS_MOLDE=0 lo apaga. No usa la clave de la API:
 * crear fotos con la clave se paga por foto y eso lo decide la persona desde el panel.
 */
import fs from 'node:fs';
import path from 'node:path';
import sharp from 'sharp';
import type { Preparado } from './brief.ts';
import type { Medio } from './medios.ts';
import type { FichaMolde, ImagenMolde, Referencia } from './referencias.ts';
import type { PedidoImagen, ImagenCreada } from './imagenes.ts';
import { bordesOcupados } from './imagenes.ts';
import type { PedidoJson } from './texto.ts';
import { escribirJson, leerJson, rutas } from './rutas.ts';

export const ROLES = ['portada', 'quien_dirige', 'testimonio', 'galeria', 'grupo', 'otra'] as const;
export type Rol = (typeof ROLES)[number];
export const FONDOS = ['recortado', 'estudio_liso', 'escena', 'otro'] as const;
export type Fondo = (typeof FONDOS)[number];
/** Los papeles que se recrean con el ponente. El resto (testimonios, grupos, galería) serían personas inventadas. */
export const ROLES_RECREABLES: readonly Rol[] = ['portada', 'quien_dirige'];

/** Lo que dice la detección de cada imagen del molde. */
export interface DeteccionImagen {
  indice: number;
  persona: boolean;
  personas: number;
  rol: Rol;
  encuadre: string;
  pose: string;
  iluminacion: string;
  fondo: Fondo;
  color_fondo: string;
  vestuario: string;
  estilo: string;
}

const TEXTO = { type: 'string' };
/** JSON Schema estricto de la detección. */
export const ESQUEMA_DETECCION = {
  type: 'object', additionalProperties: false, required: ['imagenes'],
  properties: {
    imagenes: {
      type: 'array',
      items: {
        type: 'object', additionalProperties: false,
        required: ['indice', 'persona', 'personas', 'rol', 'encuadre', 'pose', 'iluminacion', 'fondo', 'color_fondo', 'vestuario', 'estilo'],
        properties: {
          indice: { type: 'integer' }, persona: { type: 'boolean' }, personas: { type: 'integer' },
          rol: { type: 'string', enum: [...ROLES] }, encuadre: TEXTO, pose: TEXTO, iluminacion: TEXTO,
          fondo: { type: 'string', enum: [...FONDOS] }, color_fondo: TEXTO, vestuario: TEXTO, estilo: TEXTO,
        },
      },
    },
  },
};

export const INSTRUCCIONES_DETECCION = `Miras las imágenes grandes de una página web que se usa como molde de diseño. Para cada imagen dices si es la FOTO de una persona real y describes la foto para recrearla después con OTRA persona.
- persona: true solo si es una fotografía donde se ve a una o más personas reales. Logos, íconos, ilustraciones, capturas de pantalla, productos, paisajes o texto: false.
- personas: cuántas personas se ven (0 si no hay).
- rol: el papel de la imagen en la página según dónde está y lo que la rodea: "portada" (la foto principal de la primera pantalla), "quien_dirige" (la persona que dirige, enseña o es dueña de la página, en un bloque "sobre mí" o similar), "testimonio", "galeria", "grupo" (varias personas) u "otra".
- encuadre, pose, iluminacion, fondo, color_fondo, vestuario y estilo: en español, frases cortas y concretas para un fotógrafo. "fondo" es "recortado" si la persona está recortada sobre un color o fondo plano de la página (sin escena detrás), "estudio_liso" si es un fondo de estudio liso, "escena" si hay un lugar detrás.
- Describe la ropa por prenda, color y estilo, sin marcas. Describe la pose por la posición del cuerpo, los brazos, las manos y la mirada.
- Nunca describas la cara, los rasgos, el pelo, la piel, la edad, el género ni la identidad de la persona: solo la composición de la foto.
- Si no es una foto de persona, deja los textos vacíos ("") y rol "otra".
Responde solo con el JSON pedido, con una entrada por cada imagen numerada.`;

/** Lo que usa el módulo de los modelos. Las pruebas lo reemplazan (nunca llaman a modelos pagos). */
export interface MotorFotosMolde {
  /** null si se puede usar; si no, el motivo en palabras simples. */
  disponible(): string | null;
  detectar(p: PedidoJson): Promise<string>;
  crear(p: PedidoImagen): Promise<ImagenCreada>;
}

/** El motor real: Codex con la suscripción de ChatGPT (sin clave). Se carga solo cuando hace falta. */
export async function motorReal(): Promise<MotorFotosMolde> {
  const [{ haySesionChatGPT, modoAuth, SIN_SESION_CHATGPT }, { pedirJson }, { crearImagen }] = await Promise.all([
    import('./autenticacion.ts'), import('./texto.ts'), import('./imagenes.ts'),
  ]);
  return {
    disponible: () => modoAuth() !== 'chatgpt'
      ? 'el generador usa la clave de la API de OpenAI y estas fotos solo se crean con la suscripción de ChatGPT (LANDINGS_AUTH=chatgpt)'
      : haySesionChatGPT() ? null : SIN_SESION_CHATGPT.replace(/\.?\s*Luego toca.*$|\s*y toca «Intentar de nuevo»\.?$/, '').replace(/\.$/, ''),
    detectar: p => pedirJson(p, { modo: 'chatgpt' }),
    crear: p => crearImagen(p),
  };
}

/** RN_FOTOS_MOLDE=0 (o no, false, off) apaga las fotos al estilo del molde. */
export const fotosMoldeActivas = (v = process.env.RN_FOTOS_MOLDE) => !/^(0|no|false|off)$/i.test(v?.trim() ?? '');
/** Cuántas fotos se crean como mucho por landing (RN_FOTOS_MOLDE_MAX, de 1 a 4; 3 por defecto). */
export const maxFotosMolde = (v = process.env.RN_FOTOS_MOLDE_MAX) => { const n = Number(v); return Number.isInteger(n) && n >= 1 && n <= 4 ? n : 3; };

/** Las imágenes del molde que vale la pena mirar: sin miniaturas ni tiras (logos, separadores). */
export function candidatasMolde(ficha: Partial<FichaMolde>): ImagenMolde[] {
  return (ficha.imagenes ?? []).filter(i => {
    if (!i.archivo || !fs.existsSync(i.archivo)) return false;
    const proporcion = i.ancho / Math.max(1, i.alto);
    return i.ancho >= 150 && i.alto >= 150 && i.ancho * i.alto >= 40_000 && proporcion <= 3.2 && proporcion >= 1 / 3.2;
  });
}

const limpiar = (v: unknown, n = 220) => (typeof v === 'string' ? v.replace(/\s+/g, ' ').trim().slice(0, n) : '');

/** Lee la respuesta de la detección. Lo que no se entiende se descarta; si no es JSON, lanza. */
export function interpretarDeteccion(texto: string, candidatas: ImagenMolde[]): DeteccionImagen[] {
  const crudo = JSON.parse(texto) as { imagenes?: unknown[] };
  const indices = new Set(candidatas.map(c => c.indice));
  const vistos = new Set<number>();
  const salida: DeteccionImagen[] = [];
  for (const x of (crudo?.imagenes ?? []) as Record<string, unknown>[]) {
    const indice = Number(x?.indice);
    if (!indices.has(indice) || vistos.has(indice)) continue;
    vistos.add(indice);
    const rol = (ROLES as readonly string[]).includes(String(x.rol)) ? (x.rol as Rol) : 'otra';
    const fondo = (FONDOS as readonly string[]).includes(String(x.fondo)) ? (x.fondo as Fondo) : 'otro';
    const personas = Math.max(0, Math.min(50, Math.trunc(Number(x.personas) || 0)));
    salida.push({
      indice, persona: x.persona === true && personas > 0, personas, rol, fondo,
      encuadre: limpiar(x.encuadre), pose: limpiar(x.pose), iluminacion: limpiar(x.iluminacion), color_fondo: limpiar(x.color_fondo, 80),
      vestuario: limpiar(x.vestuario), estilo: limpiar(x.estilo),
    });
  }
  return salida.sort((a, b) => a.indice - b.indice);
}

/** Las que se recrean: una sola persona, en la portada o en el bloque de quien dirige; primero la portada, luego las más grandes. */
export function elegirParaRecrear(detectadas: DeteccionImagen[], candidatas: ImagenMolde[], max = maxFotosMolde()): DeteccionImagen[] {
  const area = (d: DeteccionImagen) => { const c = candidatas.find(x => x.indice === d.indice); return c ? c.ancho * c.alto : 0; };
  return detectadas
    .filter(d => d.persona && d.personas === 1 && ROLES_RECREABLES.includes(d.rol))
    .sort((a, b) => ROLES_RECREABLES.indexOf(a.rol) - ROLES_RECREABLES.indexOf(b.rol) || area(b) - area(a))
    .slice(0, max)
    .sort((a, b) => a.indice - b.indice);
}

/** Tamaño de la foto con la proporción con que se ve en el molde: lado largo 1536, múltiplos de 16, entre 1:2 y 2:1. */
export function tamanoPara(ancho: number, alto: number): { ancho: number; alto: number } {
  const r = Math.min(2, Math.max(0.5, ancho / Math.max(1, alto)));
  const corto = (x: number) => Math.max(512, Math.round((1536 * x) / 16) * 16);
  return r >= 1 ? { ancho: 1536, alto: corto(1 / r) } : { ancho: corto(r), alto: 1536 };
}

/** El prompt de una foto. La guarda de identidad va primero; el molde, solo como composición. */
export function promptFotoMolde(d: DeteccionImagen, nIdentidad: number): string {
  const ultima = nIdentidad + 1;
  const fondo = d.fondo === 'recortado'
    ? 'Fondo: transparente, con la persona recortada limpia (sin piso, sin sombra proyectada y sin halo en el borde), lista para ponerla sobre el fondo de la página.'
    : d.fondo === 'estudio_liso'
      ? `Fondo: liso de estudio${d.color_fondo ? `, ${d.color_fondo}` : ''}, como en la guía.`
      : `Fondo: ${d.color_fondo || 'parecido al de la guía'}, en el mismo estilo que la guía, sin elementos reconocibles, sin carteles y sin texto.`;
  return [
    `Retrato fotográfico de la misma persona de las fotos de referencia 1 a ${nIdentidad}. Mantén exactamente su cara, sus facciones, su piel, su pelo, su edad y su cuerpo. No la embellezcas, no la adelgaces ni la rejuvenezcas, y no inventes a otra persona.`,
    `La referencia ${ultima} (la última) es de otra persona y es solo una guía de composición: copia de ella el encuadre, la pose, la luz, el tratamiento del fondo y el estilo de la ropa. Nunca copies su cara, su cuerpo, su pelo, su piel ni su identidad: en la foto final solo aparece la persona de las referencias 1 a ${nIdentidad}.`,
    d.encuadre && `Encuadre: ${d.encuadre}.`,
    d.pose && `Pose: ${d.pose}.`,
    d.iluminacion && `Luz: ${d.iluminacion}.`,
    d.vestuario && `Ropa: ${d.vestuario}, en el mismo estilo y colores, adaptada con naturalidad a la persona.`,
    fondo,
    d.fondo === 'recortado'
      ? 'Encuadre seguro: la cabeza y el pelo completos, con aire arriba (al menos un 8 % del alto libre sobre la cabeza); nada de la persona cortado por el borde de arriba ni por los lados. El cuerpo puede terminar en el borde de abajo, con un corte limpio.'
      : 'Encuadre seguro: la cabeza y el pelo completos, con aire arriba (al menos un 8 % del alto sobre la cabeza); que el borde de arriba no corte la cabeza.',
    d.estilo && `Estilo: ${d.estilo}.`,
    'Fotografía realista y nítida. La persona aparece sola, sin texto, sin logos y sin marcas de agua.',
  ].filter(Boolean).join(' ');
}

/** Una foto creada al estilo del molde (en fotos-molde.json y en el informe). */
export interface FotoMolde {
  /** Nombre en medios/ (molde-kelin-1.webp). */
  nombre: string;
  indice: number;
  rol: Rol;
  seccion: number | null;
  transparente: boolean;
  /** Bordes a los que llega la persona (solo con fondo transparente). */
  toca?: ('arriba' | 'abajo')[];
  ancho: number;
  alto: number;
  prompt: string;
}

interface Registro { url: string | null; ponente: string; deteccion: DeteccionImagen[] | null; fotos: FotoMolde[] }

/** Lo que va en informe.json. */
export interface InformeFotosMolde {
  /** Con qué se crearon: la suscripción de ChatGPT, o null si no se creó ninguna en este intento. */
  via: 'chatgpt' | null;
  ponente: string | null;
  candidatas: number;
  con_personas: number;
  creadas: number;
  reutilizadas: number;
  fallidas: number;
  /** Por qué no se hizo, si no se hizo. */
  omitido?: string;
  fotos: { nombre: string; indice: number; rol: Rol; transparente: boolean }[];
}

export interface OpcionesFotosMolde {
  id: string;
  prep: Preparado;
  molde: Referencia;
  /** Los medios ya preparados (para tomar las fotos del ponente en el evento). */
  medios: Medio[];
  avisos: string[];
  /** Pedido de cambios: solo se reutiliza lo que ya hay, no se crea nada nuevo. */
  soloReutilizar?: boolean;
  motor?: MotorFotosMolde;
  alProgreso?: (texto: string) => void;
  signal?: AbortSignal;
}

const vacio = (extra: Partial<InformeFotosMolde> = {}): InformeFotosMolde => ({ via: null, ponente: null, candidatas: 0, con_personas: 0, creadas: 0, reutilizadas: 0, fallidas: 0, fotos: [], ...extra });

/** El ponente principal del evento con la IA autorizada (o el primero, para avisar). */
function ponenteDelEvento(prep: Preparado) {
  const delEvento = prep.brief.ponentes.map(id => prep.marca.ponentes.find(p => p.id === id)).filter(Boolean) as Preparado['marca']['ponentes'];
  return { autorizado: delEvento.find(p => p.ia_autorizada) ?? null, primero: delEvento[0] ?? null };
}

/** Fotos de identidad: hasta 4, mezclando las de la marca y las subidas al evento. */
export function fotosDeIdentidad(prep: Preparado, ponente: string, medios: Medio[]): string[] {
  const r = rutas(prep.brief.evento);
  const marca = (prep.marca.ponentes.find(p => p.id === ponente)?.fotos ?? []).map(f => path.join(r.raiz, f)).filter(f => fs.existsSync(f));
  const evento = medios.filter(m => m.tipo === 'imagen' && m.grupo === 'ponente' && m.ponente === ponente).map(m => path.join(r.evento, 'medios', m.nombre)).filter(f => fs.existsSync(f));
  const out: string[] = [];
  for (let i = 0; out.length < 4 && (i < marca.length || i < evento.length); i++) {
    if (marca[i]) out.push(marca[i]);
    if (evento[i] && out.length < 4) out.push(evento[i]);
  }
  return out;
}

const orientacion = (w: number, h: number): Medio['orientacion'] => (Math.abs(w - h) / Math.max(w, h, 1) < 0.08 ? 'cuadrada' : h > w ? 'vertical' : 'horizontal');

/** El Medio de una foto del molde. */
const medioDe = (f: FotoMolde, ponente: string): Medio => ({
  nombre: f.nombre, tipo: 'imagen', grupo: 'ia', ponente, ancho: f.ancho, alto: f.alto, orientacion: orientacion(f.ancho, f.alto),
  molde: { indice: f.indice, rol: f.rol, seccion: f.seccion, transparente: f.transparente, ...(f.toca?.length ? { toca: f.toca } : {}) },
});

/**
 * Crea (o reutiliza) las fotos del ponente al estilo del molde y las deja en medios/. Nunca lanza: lo que falla
 * va a `avisos` y el diseño sigue con las fotos reales.
 */
export async function fotosDelMolde(o: OpcionesFotosMolde): Promise<{ medios: Medio[]; informe: InformeFotosMolde }> {
  const r = rutas(o.id);
  const dir = path.join(r.trabajo, 'fotos-molde');
  const fRegistro = path.join(dir, 'fotos-molde.json');
  const dirMedios = path.join(r.evento, 'medios');
  let ficha: Partial<FichaMolde> = {};
  try { ficha = leerJson<FichaMolde>(o.molde.fichaMolde!); } catch { /* sin ficha no hay imágenes */ }
  const candidatas = candidatasMolde(ficha);
  if (!candidatas.length) return { medios: [], informe: vacio({ omitido: 'el molde no tiene imágenes grandes' }) };
  if (!fotosMoldeActivas()) return { medios: [], informe: vacio({ candidatas: candidatas.length, omitido: 'apagado (RN_FOTOS_MOLDE=0)' }) };

  const { autorizado, primero } = ponenteDelEvento(o.prep);
  if (!autorizado) {
    const motivo = primero ? `${primero.nombre} no autorizó fotos con IA (se activa en Marca)` : 'el evento no tiene ponentes';
    if (primero) o.avisos.push(`No se crearon fotos al estilo del molde: ${motivo}. El diseño usa las fotos reales.`);
    return { medios: [], informe: vacio({ candidatas: candidatas.length, omitido: motivo }) };
  }
  const nombre = autorizado.nombre.split(' ')[0];
  let registro: Registro | null = null;
  try { registro = leerJson<Registro>(fRegistro); } catch { /* primera vez */ }
  if (registro && (registro.url !== o.molde.url || registro.ponente !== autorizado.id)) registro = null;
  // Lo ya creado se reutiliza (reintentos y cambios): se vuelve a copiar a medios/ por si se limpió.
  const previas = (registro?.fotos ?? []).filter(f => fs.existsSync(path.join(dir, f.nombre)));
  fs.mkdirSync(dirMedios, { recursive: true });
  for (const f of previas) fs.copyFileSync(path.join(dir, f.nombre), path.join(dirMedios, f.nombre));
  const base = { ponente: autorizado.id, candidatas: candidatas.length, reutilizadas: previas.length };
  const terminar = (fotos: FotoMolde[], extra: Partial<InformeFotosMolde>) => {
    const informe = vacio({ ...base, ...extra, fotos: fotos.map(f => ({ nombre: f.nombre, indice: f.indice, rol: f.rol, transparente: f.transparente })) });
    return { medios: fotos.map(f => medioDe(f, autorizado.id)), informe };
  };
  if (o.soloReutilizar) return terminar(previas, { con_personas: registro?.deteccion ? elegirParaRecrear(registro.deteccion, candidatas).length : 0, ...(previas.length ? {} : { omitido: 'pedido de cambios: no se crean fotos nuevas' }) });

  const motor = o.motor ?? await motorReal();
  const guardar = (deteccion: DeteccionImagen[] | null, fotos: FotoMolde[]) => {
    fs.mkdirSync(dir, { recursive: true });
    escribirJson(fRegistro, { url: o.molde.url, ponente: autorizado.id, deteccion, fotos } satisfies Registro);
  };

  // 1. Qué imágenes del molde muestran a una persona (una sola vez por molde).
  let deteccion = registro?.deteccion ?? null;
  if (!deteccion) {
    const noDisponible = motor.disponible();
    if (noDisponible) {
      o.avisos.push(`No se crearon fotos de ${nombre} al estilo del molde: ${noDisponible}. El diseño usa sus fotos reales.`);
      return terminar(previas, { omitido: noDisponible });
    }
    o.alProgreso?.('Mirando si el molde tiene fotos de personas');
    const contexto = candidatas.map(c => {
      const s = c.seccion !== null ? ficha.secciones?.[c.seccion] : undefined;
      return `- Imagen ${c.indice}: ${c.ancho}×${c.alto} px en la página, a ${c.y} px del inicio${s ? `, en la sección ${c.seccion! + 1} (${s.tipo}${s.titulo ? ` «${s.titulo}»` : ''})` : ''}${c.alt ? `, alt «${c.alt}»` : ''}.`;
    });
    const pantalla = o.molde.pantallas?.escritorio[0];
    try {
      const texto = await motor.detectar({
        instrucciones: INSTRUCCIONES_DETECCION, esquema: ESQUEMA_DETECCION, esfuerzo: 'low', signal: o.signal,
        entrada: `Página molde: ${o.molde.url ?? '(sin url)'}. Alto total ${ficha.alto_total ?? '?'} px.\n${pantalla ? 'La primera imagen adjunta es la primera pantalla de la página, para que veas el contexto; las siguientes son las imágenes numeradas, en este orden:\n' : 'Las imágenes adjuntas son las numeradas, en este orden:\n'}${contexto.join('\n')}`,
        imagenes: [...(pantalla && fs.existsSync(pantalla) ? [pantalla] : []), ...candidatas.map(c => c.archivo)],
      });
      deteccion = interpretarDeteccion(texto, candidatas);
      guardar(deteccion, previas);
    } catch (e) {
      o.avisos.push(`No se pudo ver si el molde tiene fotos de personas (${((e as Error)?.message ?? 'error').replace(/\.$/, '')}): el diseño usa las fotos reales.`);
      return terminar(previas, { omitido: 'falló la detección' });
    }
  }
  const elegidas = elegirParaRecrear(deteccion, candidatas);
  const conPersonas = elegidas.length;
  const faltan = elegidas.filter(d => !previas.some(f => f.indice === d.indice));
  if (!faltan.length) return terminar(previas, { con_personas: conPersonas, ...(conPersonas ? {} : { omitido: 'el molde no tiene fotos de una persona en la portada ni en quien dirige' }) });

  // 2. Las fotos del ponente que faltan.
  const noDisponible = motor.disponible();
  if (noDisponible) {
    o.avisos.push(`No se crearon fotos de ${nombre} al estilo del molde: ${noDisponible}. El diseño usa sus fotos reales.`);
    return terminar(previas, { con_personas: conPersonas, omitido: noDisponible });
  }
  const identidad = fotosDeIdentidad(o.prep, autorizado.id, o.medios);
  if (!identidad.length) {
    o.avisos.push(`No se crearon fotos de ${nombre} al estilo del molde: no hay fotos suyas en Marca ni en el evento para tomar su cara. El diseño usa las fotos que haya.`);
    return terminar(previas, { con_personas: conPersonas, omitido: 'sin fotos del ponente' });
  }
  const refs = await Promise.all(identidad.map(async (f, i) => ({ nombre: `identidad-${i + 1}.jpg`, datos: await sharp(f).rotate().resize({ width: 1536, height: 1536, fit: 'inside', withoutEnlargement: true }).flatten({ background: '#808080' }).jpeg({ quality: 88 }).toBuffer() })));
  const fotos = [...previas];
  let creadas = 0, fallidas = 0;
  for (const [n, d] of faltan.entries()) {
    if (o.signal?.aborted) break;
    const c = candidatas.find(x => x.indice === d.indice)!;
    o.alProgreso?.(`Creando la foto ${n + 1} de ${faltan.length} de ${nombre} al estilo del molde`);
    const tam = tamanoPara(c.ancho, c.alto);
    const transparente = d.fondo === 'recortado';
    const prompt = promptFotoMolde(d, refs.length);
    try {
      const hecha = await motor.crear({ prompt, referencias: [...refs, { nombre: 'composicion.jpg', datos: fs.readFileSync(c.archivo) }], ...tam, transparente, signal: o.signal });
      const archivo = `molde-${autorizado.id}-${d.indice}.webp`;
      fs.mkdirSync(dir, { recursive: true });
      const info = await sharp(hecha.png).webp({ quality: 86, alphaQuality: 90 }).toFile(path.join(dir, archivo));
      const conAlfa = transparente && !(await sharp(path.join(dir, archivo)).stats()).isOpaque;
      // Una persona recortada que llega al borde de arriba quedó con la cabeza cortada: se avisa y el prompt del
      // diseño dice cómo ponerla. La que llega abajo (el busto) va apoyada en el borde inferior de su bloque.
      const bordes = conAlfa ? await bordesOcupados(hecha.png).catch(() => null) : null;
      const toca = bordes ? (['arriba', 'abajo'] as const).filter(b => bordes[b] > 0.02) : [];
      if (toca.includes('arriba')) o.avisos.push(`La foto de ${nombre} para la imagen ${d.indice} del molde llega al borde de arriba (la cabeza puede verse cortada): revísala antes de publicar.`);
      fs.copyFileSync(path.join(dir, archivo), path.join(dirMedios, archivo));
      fotos.push({ nombre: archivo, indice: d.indice, rol: d.rol, seccion: c.seccion, transparente: conAlfa, ...(toca.length ? { toca: [...toca] } : {}), ancho: info.width, alto: info.height, prompt });
      creadas++;
      guardar(deteccion, fotos);
    } catch (e) {
      fallidas++;
      const msg = ((e as Error)?.message ?? 'error desconocido').replace(/\.$/, '');
      if ((e as { sinRespaldo?: boolean })?.sinRespaldo) {
        o.avisos.push(`No se pudieron crear ${faltan.length - n === 1 ? 'la foto' : `${faltan.length - n} fotos`} de ${nombre} al estilo del molde: ${msg}. El diseño usa sus fotos reales${fotos.length ? ' donde faltan' : ''}.`);
        break;
      }
      o.avisos.push(`No se pudo crear la foto de ${nombre} para la imagen ${d.indice} del molde (${msg}): ahí va una foto real.`);
    }
  }
  return terminar(fotos.sort((a, b) => a.indice - b.indice), { via: creadas ? 'chatgpt' : null, con_personas: conPersonas, creadas, fallidas });
}

const ROL_TEXTO: Record<Rol, string> = { portada: 'la portada', quien_dirige: 'el bloque de quien dirige', testimonio: 'un testimonio', galeria: 'la galería', grupo: 'una foto de grupo', otra: 'otra imagen' };

/** Las líneas del prompt del diseño sobre las fotos al estilo del molde. */
export function seccionFotosMolde(medios: Medio[], ficha: Partial<FichaMolde> | null): string[] {
  const del = medios.filter(m => m.molde);
  if (!del.length) return [];
  const L = ['## Fotos del ponente al estilo del molde', '',
    'Se crearon con IA, a partir de las fotos reales del ponente, con la composición, la pose, la luz y el fondo de las fotos de personas del molde. **Van en el lugar de esa foto del molde** en vez de una foto del evento:'];
  for (const m of del) {
    const s = m.molde!.seccion !== null && m.molde!.seccion !== undefined ? ficha?.secciones?.[m.molde!.seccion] : undefined;
    const toca = m.molde!.toca ?? [];
    L.push(`- \`${m.nombre}\` → ${ROL_TEXTO[m.molde!.rol]}: la imagen ${m.molde!.indice} del molde${s ? `, en su sección ${m.molde!.seccion! + 1} (${s.tipo}${s.titulo ? ` «${s.titulo}»` : ''})` : ''}. ${m.orientacion}, ${m.ancho}×${m.alto}${m.molde!.transparente ? ', **fondo transparente** (la persona recortada)' : ''}.`
      + (toca.includes('abajo') ? ' La persona llega al borde de abajo: apóyala en el borde inferior de su bloque (sin espacio debajo) para que el corte del busto no se vea.' : '')
      + (toca.includes('arriba') ? ' **Ojo: llega al borde de arriba** (la cabeza puede verse cortada): nunca la pongas con fondo o espacio visible encima; que su borde de arriba coincida con el de la sección o cúbrelo con un degradado al color del fondo.' : ''));
  }
  L.push('- Si tiene fondo transparente, ponla directamente sobre el fondo de la sección, como en el molde: sin marco, sin caja de color detrás y sin `object-fit: cover` que la corte de más (usa `object-fit: contain; object-position: bottom` o su tamaño natural). El velo o filtro solo si el molde lo tiene.',
    '- **Nunca la recortes de forma visible** (ver «Fotos de personas» en tus instrucciones): cabeza y pelo completos, con aire arriba, en celular y en escritorio. Cada foto va una sola vez por página.',
    '- Usa como `alt` el nombre del ponente (por ejemplo «Kelin Merma»). Son fotos de IA: nunca en la galería ni como foto de un evento pasado.',
    '- Las demás fotos de personas del molde (testimonios, grupos, galería) van con fotos reales del evento.', '');
  return L;
}
