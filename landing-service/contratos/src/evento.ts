import { z } from 'zod';
import { Fecha, Hora, Slug, Url, RUTAS_RESERVADAS, ZONA } from './comunes.ts';
import type { Marca } from './marca.ts';
import { Embudo, MAX_NOMBRE_EVENTO, resolverEmbudo } from './embudo.ts';

export const Sesion = z.object({
  id: Slug,
  ciudad: z.string().min(1),
  lugar: z.string().min(1),
  direccion: z.string().default(''),
  fecha: Fecha,
  hora_registro: Hora.nullable().default(null),
  hora_inicio: Hora,
  hora_fin: Hora,
  mapa_url: Url.nullable().default(null),
}).refine(s => s.hora_fin > s.hora_inicio, { message: 'La hora de fin debe ser después del inicio', path: ['hora_fin'] });

export const Plan = z.object({
  id: Slug,
  nombre: z.string().min(1),
  precio: z.number().nonnegative(),
  moneda: z.enum(['PEN', 'USD']).default('PEN'),
  incluye: z.array(z.string()).default([]),
  /**
   * Link de pago (checkout de Hotmart o de Niubiz). Sin link, el botón va a WhatsApp con el plan en el
   * mensaje. Al de Hotmart el kit le suma el evento, la campaña y el fbclid (sitio/src/lib/link-pago.ts).
   */
  link_pago: Url.nullable().default(null),
  destacado: z.boolean().default(false),
});

export const Acceso = z.object({ tipo: z.enum(['gratuito', 'pagado']), cupos: z.number().int().positive().nullable().default(null) });
export const Registro = z.object({
  modo: z.enum(['corto', 'cuestionario']),
  /** Solo con cuestionario: true = las respuestas que descalifican dejan fuera a la persona. */
  filtro: z.boolean().default(true),
});
export const Gracias = z.object({
  titulo: z.string().nullable().default(null),
  grupo_whatsapp: Url.nullable().default(null),
  video_vimeo: Url.nullable().default(null),
  redes: z.boolean().default(true),
});
export const Seguimiento = z.object({
  pixel_id: z.string().regex(/^\d{10,20}$/).nullable().default(null),
  prefijo_eventos: z.string().regex(/^[A-Za-z0-9_]+$/).nullable().default(null),
  /** URL a la que el formulario envía los registros (PUBLIC_REGISTRO_URL). null = modo demo. `--registro-url` la pisa. */
  registro_url: z.string().url().nullable().default(null),
  /**
   * Slug del evento en el CRM (vault/eventos/<slug>.md). Con esto y PUBLIC_CRM_URL, el registro también
   * va a <CRM>/api/intake, y en un evento de pago el link de Hotmart lleva este slug en `src` para que el
   * webhook del CRM sepa de qué evento es la compra. null = el CRM no se entera.
   */
  crm_evento: z.string().regex(/^[a-z0-9]+(?:-[a-z0-9]+)*$/, 'El evento del CRM va en minúsculas y con guiones').nullable().default(null),
  /**
   * La variante de campaña del CRM a la que pertenece esta landing (specs/010 del CRM). Con esto el registro
   * lleva `origen.campana` (atribución) y los botones de WhatsApp van al número del bot con su saludo y el
   * código `(c:<código>)`, que el bot reconoce. null = landing suelta, sin campaña.
   */
  crm_campana: z.object({
    codigo: z.string().regex(/^[0-9a-hjkmnp-tv-z]{8}$/, 'El código de la variante del CRM tiene 8 letras y números'),
    whatsapp: z.string().regex(/^\d{8,15}$/).nullable().default(null),
    saludo: z.string().trim().max(300).nullable().default(null),
  }).nullable().default(null),
  /** Las etapas del embudo de este evento. null = las de la marca (marca.embudo). */
  embudo: Embudo.nullable().default(null),
});

export const Evento = z.object({
  evento: Slug,
  campana: z.string().min(1),
  seo: z.object({ titulo: z.string().min(1), descripcion: z.string().min(1), imagen: z.string().nullable().default(null) }),
  sesiones: z.array(Sesion).min(1),
  acceso: Acceso,
  ponentes: z.array(Slug).min(1),
  planes: z.array(Plan).default([]),
  registro: Registro,
  gracias: Gracias.default({}),
  seguimiento: Seguimiento.default({}),
  /** La primera siempre es "landing" (va en la raíz); las demás van en /<variante>/. */
  variantes: z.array(Slug).min(1).default(['landing']),
}).superRefine((e, ctx) => {
  if (e.variantes[0] !== 'landing') ctx.addIssue({ code: 'custom', message: 'La primera variante debe ser "landing"', path: ['variantes'] });
  const res = e.variantes.find(v => (RUTAS_RESERVADAS as readonly string[]).includes(v));
  if (res) ctx.addIssue({ code: 'custom', message: `"${res}" es una ruta reservada`, path: ['variantes'] });
  if (e.acceso.tipo === 'pagado' && !e.planes.length) ctx.addIssue({ code: 'custom', message: 'Un evento de pago necesita al menos una entrada', path: ['planes'] });
  const ids = e.sesiones.map(s => s.id);
  if (new Set(ids).size !== ids.length) ctx.addIssue({ code: 'custom', message: 'Hay sesiones con el mismo id', path: ['sesiones'] });
});

export type Evento = z.infer<typeof Evento>;
export type Sesion = z.infer<typeof Sesion>;
export type Plan = z.infer<typeof Plan>;

/** Errores que dependen de la marca (ponentes que no existen, etc.). */
export function validarContraMarca(e: Evento, m: Marca): string[] {
  const errores: string[] = [];
  for (const id of e.ponentes) if (!m.ponentes.some(p => p.id === id)) errores.push(`El ponente "${id}" no está en marca.json`);
  if (e.seguimiento.pixel_id && m.pixels.length && !m.pixels.some(p => p.id === e.seguimiento.pixel_id)) errores.push(`El Pixel ${e.seguimiento.pixel_id} no está en marca.json`);
  for (const x of embudoDelEvento(e, m)) if (x.evento.length > MAX_NOMBRE_EVENTO) errores.push(`La etapa «${x.nombre}» va al Pixel como ${x.evento}, que pasa de ${MAX_NOMBRE_EVENTO} caracteres: acorta su nombre o el prefijo`);
  return errores;
}

/** Es de pago y tiene al menos una entrada con link de pago (donde se puede «tocar pagar»). */
export const tienePago = (e: Evento) => e.acceso.tipo === 'pagado' && e.planes.some(p => p.link_pago);

/**
 * Las etapas del embudo del evento, con el nombre de cada una en el Pixel. De las de la marca no van las que
 * este evento no puede tener: los precios sin entradas y el pago sin link de pago. Las propias van todas.
 */
export function embudoDelEvento(e: Evento, m: Marca) {
  const conPago = tienePago(e);
  const deMarca = m.embudo.filter(x => (x.disparador !== 'clic:pago' || conPago) && (x.disparador !== 'seccion:planes' || e.planes.length > 0));
  return resolverEmbudo(e.seguimiento.embudo, deMarca, e.seguimiento.prefijo_eventos);
}

/** Instante (ms) en que termina una sesión, en hora de Lima (UTC-5, sin horario de verano). */
export const finDeSesion = (s: Sesion) => Date.parse(`${s.fecha}T${s.hora_fin}:00-05:00`);
export const inicioDeSesion = (s: Sesion) => Date.parse(`${s.fecha}T${s.hora_inicio}:00-05:00`);
/** El evento ya pasó cuando terminó su última sesión. */
export const eventoPasado = (e: Evento, ahora = Date.now()) => Math.max(...e.sesiones.map(finDeSesion)) < ahora;
export const proximaSesion = (e: Evento, ahora = Date.now()) => [...e.sesiones].sort((a, b) => inicioDeSesion(a) - inicioDeSesion(b)).find(s => finDeSesion(s) >= ahora) ?? null;
export { ZONA };
