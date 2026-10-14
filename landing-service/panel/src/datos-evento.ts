/**
 * Datos del evento editables sin la IA: nombre, SEO, fechas y horas, lugar, acceso y cupos, entradas,
 * página de gracias y Pixel. La fuente de verdad es trabajo/<id>/brief.json (el agente vuelve a armar
 * evento.json desde el brief en cada corrida), así que se cambia el brief, se escribe evento.json con
 * eventoDesdeBrief y se vuelve a exportar. También las etapas del recorrido (seguimiento.embudo): las de la marca
 * o propias del evento. No cambian el slug, las variantes, el modo de registro, los
 * ponentes ni las secciones: eso es diseño. El nombre de los eventos del Pixel (prefijo_eventos)
 * tampoco: cambiarlo corta las métricas que ya se juntaron con el nombre anterior.
 */
import path from 'node:path';
import { promises as fs } from 'node:fs';
import type { FastifyInstance, FastifyRequest } from 'fastify';
import { z } from 'zod';
import { Brief, Embudo, Evento, MAX_ETAPAS, MAX_NOMBRE_EVENTO, Marca, embudoDelEvento, erroresBrief, eventoDesdeBrief, finDeSesion, sugerirSlug, validarContraMarca } from '@rn/contratos';
import { escribirJSON, esSlug, existe, leerJSON, type Rutas } from './rutas.ts';
import { ErrorPanel } from './errores.ts';
import { mensajesZod } from './brief-panel.ts';
import type { Cola } from './cola.ts';
import type { Exportar } from './exportar.ts';
import { disparadores, landingDe } from './etapas.ts';

const texto = z.string().trim();
/** "" y null valen lo mismo: no hay dato. */
const opcional = z.string().trim().nullable().default(null).transform(v => v || null);

/** Lo que manda y recibe el formulario. Las sesiones y entradas que ya existían traen su id. */
export const DatosEvento = z.object({
  campana: texto.min(1, 'Escribe el nombre del evento'),
  /** Vacíos = se arman solos con el nombre y las ciudades. */
  seo: z.object({ titulo: texto.default(''), descripcion: texto.default('') }).default({}),
  sesiones: z.array(z.object({
    id: z.string().optional(),
    ciudad: texto, lugar: texto, direccion: texto.default(''),
    fecha: z.string(), hora_inicio: z.string(), hora_fin: z.string(),
    hora_registro: opcional, mapa_url: opcional,
  })).min(1, 'Tiene que haber al menos una fecha'),
  acceso: z.object({ tipo: z.enum(['gratuito', 'pagado']), cupos: z.number().int().positive().nullable().default(null) }),
  planes: z.array(z.object({
    id: z.string().optional(),
    nombre: texto, precio: z.number().nonnegative(), moneda: z.enum(['PEN', 'USD']).default('PEN'),
    incluye: z.array(z.string()).default([]), link_pago: opcional, destacado: z.boolean().default(false),
  })).default([]),
  gracias: z.object({ titulo: opcional, grupo_whatsapp: opcional, video_vimeo: opcional, redes: z.boolean().default(true) }).default({}),
  pixel_id: opcional,
  /** Slug del evento en el CRM (seguimiento.crm_evento): el registro va a su /api/intake. */
  crm_evento: opcional,
  /** Las etapas del recorrido. null = las de la marca. Sin el campo, quedan como estaban. */
  embudo: Embudo.nullable().optional(),
}).strict();
export type DatosEvento = z.infer<typeof DatosEvento>;

/** Del brief al formulario. */
export function datosDe(b: Brief): DatosEvento {
  return {
    campana: b.campana,
    seo: { titulo: b.seo?.titulo ?? '', descripcion: b.seo?.descripcion ?? '' },
    sesiones: b.sesiones.map(s => ({ id: s.id, ciudad: s.ciudad, lugar: s.lugar, direccion: s.direccion, fecha: s.fecha, hora_inicio: s.hora_inicio, hora_fin: s.hora_fin, hora_registro: s.hora_registro, mapa_url: s.mapa_url })),
    acceso: { tipo: b.acceso.tipo, cupos: b.acceso.cupos },
    planes: b.planes.map(p => ({ id: p.id, nombre: p.nombre, precio: p.precio, moneda: p.moneda, incluye: p.incluye, link_pago: p.link_pago, destacado: p.destacado })),
    gracias: { titulo: b.gracias.titulo, grupo_whatsapp: b.gracias.grupo_whatsapp, video_vimeo: b.gracias.video_vimeo, redes: b.gracias.redes },
    pixel_id: b.seguimiento.pixel_id,
    crm_evento: b.seguimiento.crm_evento,
    embudo: b.seguimiento.embudo,
  };
}

/**
 * Ids de sesiones y entradas: las que ya existían conservan el suyo, porque el diseño puede nombrarlas
 * (<Dato sesion="arequipa">, <BotonPlan plan="vip">). Las nuevas reciben uno libre.
 */
function conIds<T extends { id?: string }>(lista: T[], previos: string[], base: (x: T) => string): (T & { id: string })[] {
  const usados = new Set<string>();
  const conservados = lista.map(x => (x.id && previos.includes(x.id) && !usados.has(x.id) ? (usados.add(x.id), x.id) : null));
  return lista.map((x, i) => {
    let id = conservados[i];
    if (!id) { const b = sugerirSlug(base(x)) || 'item'; id = b; for (let n = 2; usados.has(id); n++) id = `${b}-${n}`; usados.add(id); }
    return { ...x, id };
  });
}

/** El brief con los datos nuevos, o los errores en palabras simples. Las fechas pasadas son avisos. */
export function briefConDatos(b: Brief, d: DatosEvento, marca: Marca, ahora = Date.now()): { brief?: Brief; evento?: Evento; errores: string[]; avisos: string[] } {
  const seo: Record<string, unknown> = { ...(b.seo ?? {}) };
  delete seo.titulo; delete seo.descripcion;
  if (d.seo.titulo) seo.titulo = d.seo.titulo;
  if (d.seo.descripcion) seo.descripcion = d.seo.descripcion;
  const crudo = {
    ...b,
    campana: d.campana,
    seo: Object.keys(seo).length ? seo : undefined,
    sesiones: conIds(d.sesiones, b.sesiones.map(s => s.id), s => s.ciudad || 'sesion'),
    acceso: d.acceso,
    planes: conIds(d.planes.filter(p => p.nombre), b.planes.map(p => p.id), p => p.nombre).map(p => ({ ...p, incluye: p.incluye.map(x => x.trim()).filter(Boolean) })),
    gracias: { ...b.gracias, ...d.gracias },
    seguimiento: { ...b.seguimiento, pixel_id: d.pixel_id, crm_evento: d.crm_evento ?? null, ...(d.embudo !== undefined ? { embudo: d.embudo } : {}) },
  };
  const nb = Brief.safeParse(crudo);
  if (!nb.success) return { errores: mensajesZod(nb.error), avisos: [] };
  // Con ahora = 0 ninguna sesión "ya pasó": eso aquí es un aviso, no un error.
  const errores = erroresBrief(nb.data, 0);
  let evento: Evento | undefined;
  try { evento = eventoDesdeBrief(nb.data); errores.push(...validarContraMarca(evento, marca)); }
  // Duck typing: el zod de contratos puede ser otra copia que el del panel, y ahí instanceof falla.
  catch (e) { if (Array.isArray((e as z.ZodError)?.issues)) errores.push(...mensajesZod(e as z.ZodError)); else throw e; }
  if (errores.length) return { errores, avisos: [] };
  return { brief: nb.data, evento, errores, avisos: avisos(nb.data, ahora) };
}

/**
 * En una landing vinculada al CRM, las fechas, el lugar, el acceso y los precios son los de la campaña: se
 * quedan como están en el brief aunque el formulario mande otros, y se avisa dónde se cambian.
 */
export function conFijosDelCrm(d: DatosEvento, b: Brief): { datos: DatosEvento; aviso: string | null } {
  const actuales = datosDe(b);
  const mismos = JSON.stringify([d.sesiones, d.acceso, d.planes]) === JSON.stringify([actuales.sesiones, actuales.acceso, actuales.planes]);
  return {
    datos: { ...d, sesiones: actuales.sesiones, acceso: actuales.acceso, planes: actuales.planes },
    aviso: mismos ? null : 'Las fechas, el lugar y los precios vienen de la campaña del CRM: se cambian allí y esta página los toma de ahí.',
  };
}

export function avisos(b: Brief, ahora = Date.now()): string[] {
  const lista = b.sesiones.filter(s => finDeSesion(s) < ahora).map(s => `La fecha del ${s.fecha} en ${s.ciudad} ya pasó: la página muestra "Este encuentro ya se realizó".`);
  if (b.planes.length && !b.secciones.includes('planes')) lista.push('El diseño no tiene la sección de entradas y precios: los precios solo se ven donde el diseño ya los muestra. Para agregar la sección, pídeselo a la IA.');
  return lista;
}

interface Contexto { r: Rutas; cola: Cola; exportar: Exportar }

export function rutasDatos(app: FastifyInstance, { r, cola, exportar }: Contexto) {
  const archivos = (id: string) => ({ brief: path.join(r.trabajo, id, 'brief.json'), evento: path.join(r.eventos, id, 'evento.json') });
  const evento = (req: FastifyRequest) => {
    const id = (req.params as { evento?: string }).evento;
    if (!esSlug(id)) throw new ErrorPanel(404, 'Ese evento no existe.');
    return id;
  };
  const leerBrief = async (id: string) => {
    const crudo = await leerJSON(archivos(id).brief);
    if (!crudo) throw new ErrorPanel(404, 'Ese evento no existe o no se creó desde el panel.');
    const b = Brief.safeParse(crudo);
    if (!b.success) throw new ErrorPanel(422, 'Los datos guardados de este evento no se pueden leer.', mensajesZod(b.error));
    return b.data;
  };
  const panel = async (id: string) => await leerJSON<{ registro_url?: string | null; crm?: unknown }>(path.join(r.trabajo, id, 'panel.json'));
  const registroUrl = async (id: string) => (await panel(id))?.registro_url ?? null;
  /** Vinculada a una landing del CRM: sus fechas, lugar y precios son los de la campaña (specs/011 del CRM, FR-021). */
  const delCrm = async (id: string) => !!(await panel(id))?.crm;
  /** El evento.json armado (o, si todavía no hay, el que sale del brief). */
  const eventoDe = async (id: string, b: Brief) => {
    const e = Evento.safeParse(await leerJSON(archivos(id).evento));
    if (e.success) return e.data;
    try { return eventoDesdeBrief(b); } catch { return null; }
  };
  const reexportar = async (id: string) => exportar(id, { registroUrl: await registroUrl(id), pixel: 'real' });

  /**
   * Para el editor de etapas: las de la marca, los disparadores de esta landing (con lo que le falta a cada uno
   * para dispararse) y los topes. Las de la marca que no van en este evento las filtra el formulario, con lo
   * que se está editando (embudoDelEvento).
   */
  const etapasDe = async (id: string, b: Brief, marca: Marca) => {
    const e = await eventoDe(id, b);
    const landing = e ? await landingDe(r, id, e) : null;
    return {
      marca: marca.embudo,
      disparadores: disparadores(landing, [...marca.embudo, ...(b.seguimiento.embudo ?? [])]),
      armada: !!landing?.secciones,
      max: MAX_ETAPAS, max_evento: MAX_NOMBRE_EVENTO,
      en_crm: await delCrm(id),
    };
  };

  app.get('/api/eventos/:evento/datos', async req => {
    const id = evento(req), b = await leerBrief(id);
    const marca = Marca.parse(await leerJSON(r.marca));
    let auto = { titulo: b.campana, descripcion: '' };
    try { auto = eventoDesdeBrief({ ...b, seo: { imagen: b.seo?.imagen ?? null } }).seo; } catch { /* el brief viejo no valida contra Evento: se muestra el nombre */ }
    return {
      evento: id, datos: datosDe(b), avisos: avisos(b), ocupado: cola.ocupado(id),
      /** Lo que se usa si los campos de SEO quedan vacíos (se muestra de ejemplo). */
      automatico: { seo: { titulo: auto.titulo, descripcion: auto.descripcion } },
      pixels: marca.pixels, prefijo_eventos: b.seguimiento.prefijo_eventos,
      tiene_planes: b.secciones.includes('planes'),
      /** Fechas, lugar, acceso y precios vienen de la campaña del CRM: se muestran sin poder cambiarse aquí. */
      fijos_del_crm: await delCrm(id),
      etapas: await etapasDe(id, b, marca),
    };
  });

  app.put('/api/eventos/:evento/datos', async (req, reply) => {
    const id = evento(req), b = await leerBrief(id);
    const d = DatosEvento.safeParse(req.body ?? {});
    if (!d.success) throw new ErrorPanel(422, 'Revisa los datos.', mensajesZod(d.error));
    const marca = Marca.parse(await leerJSON(r.marca));
    const { datos: pedidos, aviso } = (await delCrm(id)) ? conFijosDelCrm(d.data, b) : { datos: d.data, aviso: null };
    const nuevo = briefConDatos(b, pedidos, marca);
    if (aviso) nuevo.avisos.unshift(aviso);
    if (!nuevo.brief || !nuevo.evento) throw new ErrorPanel(422, 'Revisa los datos.', nuevo.errores);
    if (JSON.stringify(nuevo.brief) === JSON.stringify(b)) return { ok: true, sin_cambios: true, mensaje: 'No había nada que cambiar.', avisos: nuevo.avisos, datos: datosDe(b) };

    const a = archivos(id);
    if (!(await existe(a.evento))) throw new ErrorPanel(409, 'Este evento todavía no tiene páginas. Créalas primero.');
    const etapasAntes = await eventoDe(id, b).then(e => (e ? JSON.stringify(embudoDelEvento(e, marca)) : null));
    if (etapasAntes !== JSON.stringify(embudoDelEvento(nuevo.evento, marca)) && (await delCrm(id))) {
      nuevo.avisos.push('Las etapas cambiaron: la landing de la campaña del CRM las mide cuando la vuelvas a publicar y la apruebes.');
    }
    const res = await cola.conBloqueo(id, async () => {
      const antes = { brief: await fs.readFile(a.brief, 'utf8'), evento: await fs.readFile(a.evento, 'utf8') };
      await escribirJSON(a.brief, nuevo.brief);
      await escribirJSON(a.evento, nuevo.evento);
      const exp = await reexportar(id);
      if (exp.ok) return { codigo: 200, cuerpo: { ok: true, mensaje: 'Datos guardados. El HTML ya está actualizado.', avisos: nuevo.avisos, datos: datosDe(nuevo.brief!) } };
      // No compiló: se deja todo como estaba.
      await fs.writeFile(a.brief, antes.brief);
      await fs.writeFile(a.evento, antes.evento);
      await reexportar(id);
      return { codigo: 422, cuerpo: { error: 'La página no compiló con estos datos, así que se dejó todo como estaba.', detalles: [exp.salida.slice(-1500)] } };
    });
    if (!res) throw new ErrorPanel(409, 'Este evento se está creando o guardando. Espera a que termine.');
    return reply.code(res.codigo).send(res.cuerpo);
  });
}
