/**
 * El panel y el CRM (specs/010-generador-landings del CRM).
 *
 * - Lee los eventos y las campañas del CRM, para crear una landing con sus fechas y su lugar.
 * - Conecta una landing con una variante de campaña: el evento del CRM (slug), el código de la variante (la
 *   atribución del registro y el `(c:código)` de WhatsApp) y el número del bot.
 * - Publica: compila la landing para /l/<código>/v<n>/ y sube el zip como versión nueva de la variante. Después
 *   se revisa y se aprueba en la consola del CRM, como cualquier landing; aprobada, el CRM la sirve en /l/<código>/.
 *   Con el zip va su medición (specs/025 del CRM): el Pixel, si se compiló con el real o el de prueba, el prefijo y las
 *   etapas con su nombre en Meta, para que el CRM compare lo que midió con lo que registró Meta.
 *
 * El CRM se llama por su API de administración (CRM_API). Dentro del servidor es http://app:8080, sin clave; desde
 * otra máquina, la URL pública con CRM_USUARIO y CRM_CLAVE (la clave del panel del CRM).
 */
import os from 'node:os';
import { randomUUID } from 'node:crypto';
import path from 'node:path';
import { promises as fs } from 'node:fs';
import type { FastifyInstance, FastifyRequest } from 'fastify';
import { z } from 'zod';
import { Brief, Evento, Marca, SECCIONES, embudoDelEvento, eventoDesdeBrief, pixelPorDefecto, sugerirSlug, type Sesion } from '@rn/contratos';
import { ErrorPanel } from './errores.ts';
import { escribirJSON, esSlug, existe, leerJSON, type Rutas } from './rutas.ts';
import type { Cola } from './cola.ts';
import type { Exportar } from './exportar.ts';
import { armarBrief, idLibre, mensajesZod, type DatosPanel } from './brief-panel.ts';

/* ---------- cliente ---------- */

export interface ClienteCrm {
  base: string;
  get<T = any>(ruta: string): Promise<T>;
  post<T = any>(ruta: string, json?: unknown, cabeceras?: Record<string, string>): Promise<T>;
  /** POST /api/admin/variantes/{id}/sitios (multipart: archivo + numero y, desde la spec 025 del CRM, medicion). */
  subirSitio<T = any>(varianteId: string, numero: number, zip: Buffer, medicion?: MedicionCrm | null): Promise<T>;
}

/**
 * La medición que el CRM guarda con cada versión publicada (specs/025 del CRM): el Pixel que usa la landing
 * (`seguimiento.pixel_id` o el de la marca por defecto), si se compiló con el Pixel real o con el de prueba
 * (PUBLIC_PIXEL_MODO), el prefijo y las etapas resueltas, con el mismo nombre que reciben el Pixel y el CRM.
 */
export interface MedicionCrm {
  pixelId: string | null;
  modo: 'real' | 'prueba';
  prefijo: string | null;
  etapas: { nombre: string; disparador: string; orden: number; evento: string }[];
}

/** Lo que se manda al CRM al publicar, igual a lo que compila el kit (Seguimiento.astro). */
export function medicionParaCrm(e: Evento, marca: Marca, pixel: 'real' | 'stub'): MedicionCrm {
  const pixelId = e.seguimiento.pixel_id ?? pixelPorDefecto(marca);
  return {
    pixelId,
    // Sin Pixel, el kit compila con el de prueba aunque se pida el real.
    modo: pixel === 'real' && pixelId ? 'real' : 'prueba',
    prefijo: e.seguimiento.prefijo_eventos,
    etapas: embudoDelEvento(e, marca).map(x => ({ nombre: x.nombre, disparador: x.disparador, orden: x.orden, evento: x.evento })),
  };
}

export class ErrorCrm extends Error {
  constructor(public status: number, mensaje: string) { super(mensaje); }
}

export function clienteCrm(base: string, op: { usuario?: string; clave?: string; fetchImpl?: typeof fetch } = {}): ClienteCrm {
  const f = op.fetchImpl ?? fetch;
  const raiz = base.replace(/\/+$/, '');
  const auth: Record<string, string> = op.usuario && op.clave ? { authorization: `Basic ${Buffer.from(`${op.usuario}:${op.clave}`).toString('base64')}` } : {};
  const pedir = async (ruta: string, init: RequestInit) => {
    let r: Response;
    try { r = await f(`${raiz}${ruta}`, { ...init, headers: { ...auth, ...(init.headers as Record<string, string> ?? {}) } }); }
    catch { throw new ErrorCrm(0, `No se pudo conectar con el CRM (${raiz}).`); }
    const texto = await r.text();
    let cuerpo: any = null;
    try { cuerpo = texto ? JSON.parse(texto) : null; } catch { cuerpo = { message: texto.slice(0, 300) }; }
    if (!r.ok) throw new ErrorCrm(r.status, cuerpo?.message || cuerpo?.error || cuerpo?.detail || `El CRM respondió ${r.status}.`);
    return cuerpo;
  };
  return {
    base: raiz,
    get: ruta => pedir(ruta, { method: 'GET' }),
    post: (ruta, json, cabeceras = {}) => pedir(ruta, { method: 'POST', headers: { 'content-type': 'application/json', ...cabeceras }, body: JSON.stringify(json ?? {}) }),
    subirSitio: (varianteId, numero, zip, medicion) => {
      const form = new FormData();
      form.append('numero', String(numero));
      if (medicion) form.append('medicion', JSON.stringify(medicion));
      form.append('archivo', new Blob([new Uint8Array(zip)], { type: 'application/zip' }), 'sitio.zip');
      return pedir(`/api/admin/variantes/${encodeURIComponent(varianteId)}/sitios`, { method: 'POST', body: form });
    },
  };
}

/* ---------- del CRM a la landing ---------- */

export interface EventoCrm { id: string; slug: string; nombre: string; sede?: string | null; lugar?: { sede?: string | null; direccion?: string | null; mapsUrl?: string | null } | null; dias: DiaCrm[] }
export interface DiaCrm { id: string; fecha: string; inicio: string; fin?: string | null; sede?: string | null; direccion?: string | null; mapsUrl?: string | null }
export interface CampanaCrm { id: string; eventoId: string; nombre: string; codigo: string; saludoWa?: string | null; dias?: DiaCrm[]; variantes?: VarianteCrm[] }
/** `enlacePropio`: `https://<subdominio de landings>/<ruta>`, si la variante tiene «Ruta URL» (deploy/landings-subdominio.md del CRM). */
export interface VarianteCrm { id: string; nombre: string; codigo: string; etiqueta?: string; saludoWa?: string | null; versionVigente?: number | null; versionAprobada?: number | null; hallazgosAbiertos?: number; campanaId: string; enlacePropio?: string | null }

const hora = (h?: string | null) => (h ?? '').slice(0, 5);
const sumar3 = (h: string) => { const [a, b] = h.split(':').map(Number); const t = Math.min(23 * 60 + 59, a * 60 + b + 180); return `${String(Math.floor(t / 60)).padStart(2, '0')}:${String(t % 60).padStart(2, '0')}`; };

/** Las sesiones de la landing salen de los días de la campaña (o del evento, si la campaña no tiene propios). */
export function sesionesDesdeCrm(evento: EventoCrm, campana?: CampanaCrm | null): Omit<Sesion, 'id'>[] {
  const dias = campana?.dias?.length ? campana.dias : evento.dias;
  const ciudad = evento.lugar?.sede || evento.sede || '';
  return [...dias].sort((a, b) => a.fecha.localeCompare(b.fecha)).map(d => ({
    ciudad,
    lugar: d.sede || evento.lugar?.sede || evento.sede || '',
    direccion: d.direccion || evento.lugar?.direccion || '',
    mapa_url: d.mapsUrl || evento.lugar?.mapsUrl || null,
    fecha: d.fecha,
    hora_inicio: hora(d.inicio),
    hora_fin: d.fin ? hora(d.fin) : sumar3(hora(d.inicio)),
    hora_registro: null,
  }) as Omit<Sesion, 'id'>);
}

/** Lo que la landing guarda del CRM en su brief (seguimiento). */
export function seguimientoCrm(evento: EventoCrm, campana: CampanaCrm, variante: VarianteCrm, numeroWhatsapp: string) {
  return {
    crm_evento: evento.slug,
    crm_campana: { codigo: variante.codigo, whatsapp: numeroWhatsapp.replace(/\D/g, '') || null, saludo: variante.saludoWa || campana.saludoWa || null },
  };
}

/** Las fechas de la landing que no están entre los días del evento del CRM (la revisión del CRM las bloquearía). */
export function fechasQueNoEstan(b: Brief, evento: EventoCrm): string[] {
  const dias = new Set(evento.dias.map(d => d.fecha));
  return b.sesiones.filter(s => !dias.has(s.fecha)).map(s => s.fecha);
}

/** De una variante del CRM: lo que va al seguimiento del brief y el vínculo que se guarda en panel.json. */
export async function resolverVinculo(crm: ClienteCrm, varianteId: string, whatsapp: string) {
  const v = await crm.get<VarianteCrm>(`/api/admin/variantes/${encodeURIComponent(varianteId)}`);
  const k = await crm.get<CampanaCrm>(`/api/admin/campanas/${encodeURIComponent(v.campanaId)}`);
  const ev = await crm.get<EventoCrm>(`/api/admin/eventos/${encodeURIComponent(k.eventoId)}`);
  const vinculo: VinculoCrm = { eventoId: ev.id, eventoSlug: ev.slug, campanaId: k.id, varianteId: v.id, codigo: v.codigo, campana: k.nombre, variante: v.nombre };
  return { seguimiento: seguimientoCrm(ev, k, v, whatsapp), vinculo, evento: ev };
}

/* ---------- una landing pedida por el CRM (specs/011 del CRM, T046) ---------- */

/**
 * Lo que manda el CRM al crear una campaña con «Preparar con IA»: todo sale de la campaña y su evento. Las
 * fechas, el lugar y los precios son datos fijos: la IA no los escribe ni los cambia (FR-021).
 */
export const PedidoCrm = z.object({
  crm_variante_id: z.string().regex(/^[0-9a-f-]{36}$/i, 'Falta la landing del CRM'),
  campana: z.string().trim().min(1, 'Falta el nombre del evento'),
  programa: z.string().nullable().default(null),
  quien_dirige: z.string().trim().nullable().default(null),
  quien_dirige_rol: z.string().trim().nullable().default(null),
  sesiones: z.array(z.object({
    ciudad: z.string().trim().default(''), lugar: z.string().trim().default(''), direccion: z.string().trim().default(''),
    mapa_url: z.string().nullable().default(null), fecha: z.string(), hora_inicio: z.string(), hora_fin: z.string(),
    hora_registro: z.string().nullable().default(null),
  })).min(1, 'La campaña no tiene fechas'),
  acceso: z.enum(['gratuito', 'pagado']).default('gratuito'),
  cupos: z.number().int().positive().nullable().default(null),
  modalidad: z.string().nullable().default(null),
  planes: z.array(z.object({
    nombre: z.string().trim().min(1), precio: z.number().nonnegative(), moneda: z.string().default('PEN'),
    link_pago: z.string().nullable().default(null),
  })).default([]),
});
export type PedidoCrm = z.infer<typeof PedidoCrm>;

const sinTildes = (t: string) => t.normalize('NFD').replace(/[\u0300-\u036f]/g, '').toLowerCase().replace(/\s+/g, ' ').trim();

/**
 * El ponente de la landing para quien dirige en el CRM: el de la marca con ese nombre (sin mirar tildes ni
 * mayúsculas) o, si no está, uno nuevo sin foto, que se agrega a la marca. Quien dirige es texto libre en el
 * CRM: la landing sale igual, sin la sección de ponentes si nadie tiene foto. Sin quién dirige, el primero.
 */
export async function ponenteDesdeCrm(r: Rutas, nombre: string | null, rol: string | null): Promise<string> {
  const marca = Marca.parse(await leerJSON(r.marca));
  if (!nombre?.trim()) return marca.ponentes[0].id;
  const buscado = sinTildes(nombre);
  const igual = marca.ponentes.find(p => sinTildes(p.nombre) === buscado)
    ?? marca.ponentes.find(p => sinTildes(p.nombre).includes(buscado) || buscado.includes(sinTildes(p.nombre)));
  if (igual) return igual.id;
  const usados = new Set(marca.ponentes.map(p => p.id));
  const base = sugerirSlug(nombre) || 'ponente';
  let id = base;
  for (let n = 2; usados.has(id); n++) id = `${base}-${n}`;
  const crudo = (await leerJSON<{ ponentes: unknown[] }>(r.marca))!;
  crudo.ponentes.push({ id, nombre: nombre.trim(), cargo: rol?.trim() ?? '', bio: '', fotos: [], ia_autorizada: false });
  await escribirJSON(r.marca, Marca.parse(crudo));
  return id;
}

/** Del pedido del CRM a los datos del asistente del panel: formulario corto y sin cuestionario. */
export function datosDesdeCrm(p: PedidoCrm, ponente: string): DatosPanel {
  const dirige = p.quien_dirige ? `Lo dirige ${p.quien_dirige}${p.quien_dirige_rol ? ` (${p.quien_dirige_rol})` : ''}.` : '';
  const modalidad = p.modalidad === 'VIRTUAL' ? 'Es virtual.' : p.modalidad === 'MIXTA' ? 'Es presencial y virtual.' : '';
  return {
    crm_variante_id: p.crm_variante_id,
    campana: p.campana,
    sesiones: p.sesiones.map(s => ({ ciudad: s.ciudad, lugar: s.lugar, direccion: s.direccion, fecha: s.fecha, hora_inicio: s.hora_inicio, hora_fin: s.hora_fin, hora_registro: s.hora_registro })),
    acceso: p.acceso, cupos: p.cupos, ponentes: [ponente], modo: 'corto', filtro: false, corta: false, cuestionario: null,
    referencias: [], indicaciones: [p.programa?.trim() ?? '', dirige, modalidad].filter(Boolean).join('\n'),
    secciones: [...SECCIONES],
    planes: p.planes.map(x => ({ nombre: x.nombre, precio: x.precio, incluye: [], link_pago: x.link_pago, destacado: false })),
    grupo_whatsapp: null, pixel_id: null, prefijo_eventos: null, registro_url: null, videos_vimeo: [], ia: [],
    previos: { ponentes: {}, grupales: [], videos: [], ia: [] },
  };
}

/* ---------- rutas ---------- */

interface ContextoCrm { r: Rutas; cola: Cola; exportar: Exportar; crm: ClienteCrm | null; publico: string; whatsapp: string }
export interface VinculoCrm { eventoId: string; eventoSlug: string; campanaId: string; varianteId: string; codigo: string; campana: string; variante: string }

export function rutasCrm(app: FastifyInstance, c: ContextoCrm) {
  const { r, cola, exportar } = c;
  const crm = () => { if (!c.crm) throw new ErrorPanel(503, 'El panel no está conectado al CRM (falta CRM_API).'); return c.crm; };
  const traducir = (e: unknown): never => {
    if (e instanceof ErrorCrm) throw new ErrorPanel(e.status === 409 ? 409 : e.status === 404 ? 404 : 502, `CRM: ${e.message}`);
    throw e;
  };
  const deCrm = async <T>(fn: () => Promise<T>) => { try { return await fn(); } catch (e) { return traducir(e); } };
  const evento = (req: FastifyRequest) => { const id = (req.params as { evento?: string }).evento; if (!esSlug(id)) throw new ErrorPanel(404, 'Ese evento no existe.'); return id; };
  const archivos = (id: string) => ({ brief: path.join(r.trabajo, id, 'brief.json'), evento: path.join(r.eventos, id, 'evento.json'), panel: path.join(r.trabajo, id, 'panel.json') });
  const leerBrief = async (id: string) => {
    const b = Brief.safeParse(await leerJSON(archivos(id).brief));
    if (!b.success) throw new ErrorPanel(404, 'Ese evento no existe o no se creó desde el panel.', mensajesZod(b.error));
    return b.data;
  };
  const panel = async (id: string) => (await leerJSON<{ registro_url?: string | null; crm?: VinculoCrm | null }>(archivos(id).panel)) ?? {};
  const variante = (vid: string) => deCrm(() => crm().get<VarianteCrm>(`/api/admin/variantes/${encodeURIComponent(vid)}`));

  /** El brief con lo del CRM (o sin él), su evento.json y la salida normal vuelta a exportar. Se deshace si no compila. */
  const guardarSeguimiento = async (id: string, b: Brief, seguimiento: Partial<Brief['seguimiento']>) => {
    const nb = Brief.safeParse({ ...b, seguimiento: { ...b.seguimiento, ...seguimiento } });
    if (!nb.success) throw new ErrorPanel(422, 'No se pudo guardar lo del CRM.', mensajesZod(nb.error));
    const a = archivos(id);
    const hayPaginas = await existe(a.evento);
    const res = await cola.conBloqueo(id, async () => {
      const antes = { brief: await fs.readFile(a.brief, 'utf8'), evento: hayPaginas ? await fs.readFile(a.evento, 'utf8') : null };
      await escribirJSON(a.brief, nb.data);
      if (!hayPaginas) return { ok: true };
      await escribirJSON(a.evento, eventoDesdeBrief(nb.data));
      const exp = await exportar(id, { registroUrl: (await panel(id)).registro_url ?? null, pixel: 'real' });
      if (exp.ok) return { ok: true };
      await fs.writeFile(a.brief, antes.brief);
      await fs.writeFile(a.evento, antes.evento!);
      return { ok: false, salida: exp.salida };
    });
    if (!res) throw new ErrorPanel(409, 'Este evento se está creando o guardando. Espera a que termine.');
    if (!res.ok) throw new ErrorPanel(422, 'La página no compiló con lo del CRM, así que se dejó como estaba.', [String((res as { salida?: string }).salida ?? '').slice(-1200)]);
    return nb.data;
  };

  /** La medición del evento tal como se compila: su evento.json o, si no se puede leer, el de su brief. */
  const medicionDe = async (id: string, pixel: 'real' | 'stub'): Promise<MedicionCrm | null> => {
    const marca = Marca.safeParse(await leerJSON(r.marca));
    if (!marca.success) return null;
    const e = Evento.safeParse(await leerJSON(archivos(id).evento));
    if (e.success) return medicionParaCrm(e.data, marca.data, pixel);
    const b = Brief.safeParse(await leerJSON(archivos(id).brief));
    return b.success ? medicionParaCrm(eventoDesdeBrief(b.data), marca.data, pixel) : null;
  };

  app.get('/api/crm', async () => ({ conectado: !!c.crm, publico: c.publico || null }));

  /**
   * El CRM pide una landing para una de sus campañas (specs/011 del CRM): se arma con sus datos fijos, se
   * conecta con su landing del CRM y entra en la cola. El CRM sigue el trabajo y, al terminar, la publica en
   * su landing; ahí pasa por la revisión y la aprobación de siempre.
   */
  app.post('/api/crm/landings', async (req, reply) => {
    const p = PedidoCrm.safeParse(req.body ?? {});
    if (!p.success) throw new ErrorPanel(400, 'Revisa los datos de la campaña.', mensajesZod(p.error));
    const pedido = p.data;
    const vinc = await deCrm(() => resolverVinculo(crm(), pedido.crm_variante_id, c.whatsapp));
    const ponente = await ponenteDesdeCrm(r, pedido.quien_dirige, pedido.quien_dirige_rol);
    const datos = datosDesdeCrm(pedido, ponente);
    const id = await idLibre(r, datos.campana, datos.sesiones[0]?.fecha);
    const armado = await armarBrief(r, datos, id, []);
    if (!armado.brief) {
      await fs.rm(path.join(r.trabajo, id), { recursive: true, force: true });
      throw new ErrorPanel(400, 'Revisa los datos de la campaña.', armado.errores);
    }
    // El mapa de cada día también viene de la campaña.
    const sesiones = armado.brief.sesiones.map((s, i) => ({ ...s, mapa_url: pedido.sesiones[i]?.mapa_url || s.mapa_url }));
    const brief = Brief.parse({ ...armado.brief, sesiones, seguimiento: { ...armado.brief.seguimiento, ...vinc.seguimiento } });
    await escribirJSON(path.join(r.trabajo, id, 'brief.json'), brief);
    await escribirJSON(path.join(r.trabajo, id, 'panel.json'), { registro_url: null, borrador_id: null, creado_en: new Date().toISOString(), origen: 'crm', crm: vinc.vinculo });
    const trabajo_id = await cola.encolar(id, 'crear', brief);
    return reply.code(201).send({ evento: id, trabajo_id });
  });

  app.get('/api/crm/eventos', async () => {
    const hoy = new Date().toISOString().slice(0, 10);
    const lista = await deCrm(() => crm().get<any[]>('/api/admin/eventos'));
    return { eventos: (Array.isArray(lista) ? lista : []).map(e => ({ id: e.id, slug: e.slug, nombre: e.nombre, primerDia: e.primerDia ?? null, ultimoDia: e.ultimoDia ?? null, pasado: !!e.ultimoDia && e.ultimoDia < hoy })) };
  });

  app.get('/api/crm/eventos/:id', async req => {
    const eid = encodeURIComponent((req.params as { id: string }).id);
    const ev = await deCrm(() => crm().get<EventoCrm>(`/api/admin/eventos/${eid}`));
    const resumen = await deCrm(() => crm().get<any[]>(`/api/admin/eventos/${eid}/campanas`));
    const campanas = await Promise.all((Array.isArray(resumen) ? resumen : []).filter(x => x.estado !== 'ARCHIVADA')
      .map(x => deCrm(() => crm().get<CampanaCrm>(`/api/admin/campanas/${encodeURIComponent(x.id)}`))));
    return {
      evento: { id: ev.id, slug: ev.slug, nombre: ev.nombre, dias: ev.dias },
      campanas: campanas.map(k => ({ id: k.id, nombre: k.nombre, codigo: k.codigo, variantes: (k.variantes ?? []).filter((v: any) => v.estado !== 'ARCHIVADA').map((v: any) => ({ id: v.id, nombre: v.nombre, codigo: v.codigo, etiqueta: v.etiqueta })), sesiones: sesionesDesdeCrm(ev, k) })),
      sesiones: sesionesDesdeCrm(ev, null),
    };
  });

  /** Una variante con su campaña, su evento y las sesiones que le tocan (el link «Crear con el generador» de la consola). */
  app.get('/api/crm/variantes/:id', async req => {
    const vid = (req.params as { id: string }).id;
    if (!/^[0-9a-f-]{36}$/i.test(vid)) throw new ErrorPanel(400, 'Esa variante no existe.');
    const v = await variante(vid);
    const k = await deCrm(() => crm().get<CampanaCrm>(`/api/admin/campanas/${encodeURIComponent(v.campanaId)}`));
    const ev = await deCrm(() => crm().get<EventoCrm>(`/api/admin/eventos/${encodeURIComponent(k.eventoId)}`));
    return {
      evento: { id: ev.id, slug: ev.slug, nombre: ev.nombre },
      campana: { id: k.id, nombre: k.nombre },
      variante: { id: v.id, nombre: v.nombre, codigo: v.codigo },
      sesiones: sesionesDesdeCrm(ev, k),
    };
  });

  app.post('/api/crm/campanas/:id/variantes', async req => {
    const nombre = String((req.body as { nombre?: string } | null)?.nombre ?? '').trim() || 'Generador';
    // Desde la spec 011 del CRM, crear una landing pide su Idempotency-Key; aquí no se le pide borrador a la IA
    // del CRM: la landing la hace este mismo panel.
    const v = await deCrm(() => crm().post<VarianteCrm>(`/api/admin/campanas/${encodeURIComponent((req.params as { id: string }).id)}/variantes`,
      { nombre, prepararConIA: false }, { 'Idempotency-Key': randomUUID() }));
    return { variante: { id: v.id, nombre: v.nombre, codigo: v.codigo } };
  });

  /** El vínculo de la landing con el CRM y cómo va su variante (revisión, aprobación, dirección pública). */
  app.get('/api/eventos/:evento/crm', async req => {
    const id = evento(req);
    const v = (await panel(id)).crm ?? null;
    if (!v) return { conectado: !!c.crm, vinculo: null };
    let estado: VarianteCrm | null = null, error: string | null = null;
    try { estado = c.crm ? await c.crm.get<VarianteCrm>(`/api/admin/variantes/${encodeURIComponent(v.varianteId)}`) : null; } catch (e) { error = (e as Error).message; }
    return {
      conectado: !!c.crm, vinculo: v, error,
      variante: estado && { etiqueta: estado.etiqueta, versionVigente: estado.versionVigente ?? null, versionAprobada: estado.versionAprobada ?? null, hallazgos: estado.hallazgosAbiertos ?? 0 },
      urls: {
        consola: c.publico ? `${c.publico}/variantes/${v.varianteId}` : null,
        publica: estado?.versionAprobada ? estado.enlacePropio || (c.publico ? `${c.publico}/l/${v.codigo}/` : null) : null,
        vista: estado?.versionVigente && c.publico ? `${c.publico}/l/${v.codigo}/v${estado.versionVigente}/?rn_vista=1` : null,
      },
    };
  });

  app.put('/api/eventos/:evento/crm', async req => {
    const id = evento(req);
    const vid = String((req.body as { varianteId?: string } | null)?.varianteId ?? '');
    if (!/^[0-9a-f-]{36}$/i.test(vid)) throw new ErrorPanel(400, 'Elige una variante de campaña.');
    const b = await leerBrief(id);
    const { seguimiento, vinculo, evento: ev } = await deCrm(() => resolverVinculo(crm(), vid, c.whatsapp));
    const nb = await guardarSeguimiento(id, b, seguimiento);
    await escribirJSON(archivos(id).panel, { ...(await panel(id)), crm: vinculo });
    const faltan = fechasQueNoEstan(nb, ev);
    return {
      ok: true, vinculo,
      avisos: faltan.length ? [`Estas fechas de la landing no están en el evento del CRM: ${faltan.join(', ')}. La revisión del CRM no la dejará aprobar hasta que coincidan.`] : [],
    };
  });

  app.delete('/api/eventos/:evento/crm', async () => { throw new ErrorPanel(405, 'Para soltar la campaña, conecta otra o pídelo en el CRM.'); });

  /** Compila la landing para /l/<código>/v<n>/ y la sube como versión nueva de su variante. */
  app.post('/api/eventos/:evento/crm/publicar', async req => {
    const id = evento(req);
    const p = await panel(id);
    const v = p.crm;
    if (!v) throw new ErrorPanel(409, 'Primero conecta esta landing con una campaña del CRM.');
    if (!c.publico) throw new ErrorPanel(503, 'Falta RN_CRM_URL: la dirección pública del CRM, donde se publica la landing.');
    if (!(await existe(archivos(id).evento))) throw new ErrorPanel(409, 'Este evento todavía no tiene páginas. Créalas primero.');
    const res = await cola.conBloqueo(id, async () => {
      const medicion = await medicionDe(id, 'real');
      for (let intento = 0; intento < 2; intento++) {
        const actual = await variante(v.varianteId);
        const numero = (actual.versionVigente ?? 0) + 1;
        // La compilación va en el mismo disco que el sitio (Astro mueve archivos con rename): dist/<id>--crm, que
        // no choca con ningún evento (un id no lleva "--") ni con dist/<id>, que usa el editor visual.
        const tmp = await fs.mkdtemp(path.join(os.tmpdir(), 'rn-crm-'));
        const dist = path.join(r.sitio, 'dist', `${id}--crm`);
        try {
          const exp = await exportar(id, { pixel: 'real', base: `/l/${v.codigo}/v${numero}/`, crmUrl: c.publico, registroUrl: p.registro_url ?? null, dist, salida: tmp });
          if (!exp.ok) throw new ErrorPanel(422, 'La landing no compiló para el CRM.', [exp.salida.slice(-1500)]);
          const zip = await fs.readFile(path.join(tmp, `${id}.zip`));
          try {
            const subida = await crm().subirSitio<VarianteCrm>(v.varianteId, numero, zip, medicion);
            return { numero, enlacePropio: subida.enlacePropio ?? null, variante: { etiqueta: subida.etiqueta, hallazgos: subida.hallazgosAbiertos ?? 0 } };
          } catch (e) {
            // Otra versión se subió entre medio: se vuelve a compilar con el número nuevo.
            if (e instanceof ErrorCrm && e.status === 409 && intento === 0) continue;
            traducir(e);
          }
        } finally {
          await fs.rm(tmp, { recursive: true, force: true });
          await fs.rm(dist, { recursive: true, force: true });
        }
      }
      throw new ErrorPanel(409, 'Otra versión se subió a la vez. Vuelve a intentarlo.');
    });
    if (!res) throw new ErrorPanel(409, 'Este evento se está creando o guardando. Espera a que termine.');
    // Con «Ruta URL» en el CRM, el link de los anuncios es el del subdominio de las landings.
    const { enlacePropio, ...resto } = res;
    const publica = enlacePropio || `${c.publico}/l/${v.codigo}/`;
    return {
      ok: true, ...resto,
      mensaje: `Subida como v${res.numero}. Revísala y apruébala en el CRM; aprobada, queda publicada en ${enlacePropio || `/l/${v.codigo}/`}.`,
      urls: { consola: `${c.publico}/variantes/${v.varianteId}`, vista: `${c.publico}/l/${v.codigo}/v${res.numero}/?rn_vista=1`, publica },
    };
  });
}
