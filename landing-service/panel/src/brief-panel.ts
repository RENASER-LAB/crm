/** Del formulario del panel (DatosPanel + archivos subidos) al Brief del contrato. */
import path from 'node:path';
import { promises as fs } from 'node:fs';
import { z } from 'zod';
import { Brief, Cuestionario, Marca, SECCIONES, erroresBrief, eventoDesdeBrief, sugerirSlug, validarContraMarca } from '@rn/contratos';
import { dentroDe, escribirJSON, existe, leerJSON, nombreSeguro, type Rutas } from './rutas.ts';

/** Lo que manda el asistente. Las fotos llegan aparte, como archivos. */
export const DatosPanel = z.object({
  borrador_id: z.string().regex(/^[A-Za-z0-9-]{8,64}$/).optional(),
  /** La variante de campaña del CRM de la que sale esta landing (specs/010 del CRM). */
  crm_variante_id: z.string().regex(/^[0-9a-f-]{36}$/i).optional(),
  campana: z.string().trim().min(1, 'Escribe el nombre del evento'),
  sesiones: z.array(z.object({
    ciudad: z.string().trim(), lugar: z.string().trim(), direccion: z.string().trim().default(''),
    fecha: z.string(), hora_inicio: z.string(), hora_fin: z.string(), hora_registro: z.string().nullable().default(null),
  })).min(1),
  acceso: z.enum(['gratuito', 'pagado']).default('gratuito'),
  cupos: z.number().int().positive().nullable().default(null),
  ponentes: z.array(z.string()).min(1, 'Elige al menos un ponente'),
  modo: z.enum(['corto', 'cuestionario']).default('corto'),
  filtro: z.boolean().default(true),
  corta: z.boolean().default(false),
  cuestionario: z.unknown().nullable().default(null),
  /** Un link suelto (borradores viejos) es inspiración; el modo "modelo" es el molde. */
  referencias: z.array(z.union([z.string(), z.object({ url: z.string(), modo: z.enum(['inspiracion', 'modelo']).default('inspiracion') })])).default([]),
  indicaciones: z.string().default(''),
  secciones: z.array(z.string()).default([...SECCIONES]),
  planes: z.array(z.object({ nombre: z.string().trim(), precio: z.number().nonnegative(), incluye: z.array(z.string()).default([]), link_pago: z.string().nullable().default(null), destacado: z.boolean().default(false) })).default([]),
  grupo_whatsapp: z.string().nullable().default(null),
  pixel_id: z.string().nullable().default(null),
  prefijo_eventos: z.string().nullable().default(null),
  registro_url: z.string().nullable().default(null),
  videos_vimeo: z.array(z.string()).default([]),
  /** Fotos con IA aprobadas (ids dentro de trabajo/_borradores/<borrador_id>/fotos-ia/). */
  ia: z.array(z.object({ id: z.string().regex(/^[A-Za-z0-9-]+\.png$/), ponente: z.string() })).default([]),
  /** Archivos de un evento duplicado (rutas absolutas dentro de trabajo/ o marca/). */
  previos: z.object({ ponentes: z.record(z.array(z.string())).default({}), grupales: z.array(z.string()).default([]), videos: z.array(z.string()).default([]), ia: z.array(z.string()).default([]) }).default({}),
});
export type DatosPanel = z.infer<typeof DatosPanel>;

export interface ArchivoSubido { campo: string; nombre: string; datos: Buffer }

const NOMBRES: Record<string, string> = { campana: 'Nombre del evento', sesiones: 'Fecha', fecha: 'fecha', hora_inicio: 'hora de inicio', hora_fin: 'hora de término', ciudad: 'ciudad', lugar: 'lugar', planes: 'Entrada', ponentes: 'Ponentes', referencias: 'Referencias', registro: 'Registro', cuestionario: 'Cuestionario', gracias: 'Grupo de WhatsApp', seguimiento: 'Opciones avanzadas', embudo: 'Etapa' };
/** Errores de zod en frases simples: "Fecha 1, hora de término: Formato HH:MM". */
export function mensajesZod(e: z.ZodError): string[] {
  return e.issues.map(i => {
    const partes: string[] = [];
    i.path.forEach((p, n) => {
      if (typeof p === 'number') { if (partes.length) partes[partes.length - 1] += ` ${p + 1}`; return; }
      if (n > 0 && typeof i.path[n - 1] !== 'number' && !NOMBRES[p]) return;
      partes.push(NOMBRES[p] ?? p);
    });
    return `${partes.join(', ') || 'Datos'}: ${i.message}`;
  });
}

const slugDe = (s: string, usados: Set<string>) => {
  let base = sugerirSlug(s) || 'item', id = base, n = 2;
  while (usados.has(id)) id = `${base}-${n++}`;
  usados.add(id); return id;
};

export async function idLibre(r: Rutas, campana: string, fecha?: string) {
  const base = sugerirSlug(campana, /^\d{4}-\d{2}-\d{2}$/.test(fecha ?? '') ? fecha : undefined);
  let id = base, n = 2;
  while (await existe(path.join(r.trabajo, id)) || await existe(path.join(r.eventos, id))) id = `${base}-${n++}`;
  return id;
}

/** Arma el Brief. Devuelve errores en palabras simples si algo no cuadra. */
export async function armarBrief(r: Rutas, d: DatosPanel, evento: string, archivos: ArchivoSubido[], ahora = Date.now()): Promise<{ brief?: Brief; errores: string[] }> {
  const marca = Marca.parse(await leerJSON(r.marca));
  const dir = path.join(r.trabajo, evento, 'subidas');
  const medios = { ponentes: {} as Record<string, string[]>, grupales: [] as string[], videos: [] as string[], videos_vimeo: d.videos_vimeo.filter(Boolean), ia: [] as string[] };
  const guardar = async (sub: string, nombre: string, datos: Buffer) => {
    const destino = path.join(dir, sub);
    await fs.mkdir(destino, { recursive: true });
    const p = path.join(destino, `${String((await fs.readdir(destino)).length + 1).padStart(2, '0')}-${nombreSeguro(nombre)}`);
    await fs.writeFile(p, datos); return p;
  };
  for (const a of archivos) {
    if (a.campo.startsWith('ponente__')) { const pid = a.campo.slice(9); if (!d.ponentes.includes(pid)) continue; (medios.ponentes[pid] ??= []).push(await guardar(path.join('ponentes', nombreSeguro(pid)), a.nombre, a.datos)); }
    else if (a.campo === 'grupales') medios.grupales.push(await guardar('grupales', a.nombre, a.datos));
    else if (a.campo === 'videos') medios.videos.push(await guardar('videos', a.nombre, a.datos));
  }
  // Archivos de un evento duplicado: solo si están dentro del repositorio.
  const permitido = (p: string) => dentroDe(r.trabajo, p) || dentroDe(path.join(r.raiz, 'marca'), p);
  const copiarPrevio = async (sub: string, p: string) => (permitido(p) && await existe(p)) ? guardar(sub, path.basename(p).replace(/^\d+-/, ''), await fs.readFile(p)) : null;
  for (const [pid, lista] of Object.entries(d.previos.ponentes)) for (const p of lista) { const c = await copiarPrevio(path.join('ponentes', nombreSeguro(pid)), p); if (c && d.ponentes.includes(pid)) (medios.ponentes[pid] ??= []).push(c); }
  for (const p of d.previos.grupales) { const c = await copiarPrevio('grupales', p); if (c) medios.grupales.push(c); }
  for (const p of d.previos.videos) { const c = await copiarPrevio('videos', p); if (c) medios.videos.push(c); }
  for (const p of d.previos.ia) { const c = await copiarPrevio('ia', p); if (c) medios.ia.push(c); }
  // Fotos con IA aprobadas en el borrador.
  if (d.borrador_id) {
    const origen = path.join(r.trabajo, '_borradores', d.borrador_id);
    for (const f of d.ia) {
      const p = path.join(origen, 'fotos-ia', f.id);
      if (await existe(p)) medios.ia.push(await guardar('ia', `${nombreSeguro(f.ponente)}-${f.id}`, await fs.readFile(p)));
    }
    const costo = await leerJSON<unknown[]>(path.join(origen, 'fotos-ia.json'));
    if (costo) await escribirJSON(path.join(r.trabajo, evento, 'fotos-ia.json'), costo);
  }

  const sesionesUsadas = new Set<string>(), planesUsados = new Set<string>();
  let cuestionario: Cuestionario | undefined;
  const errores: string[] = [];
  if (d.modo === 'cuestionario') {
    const c = Cuestionario.safeParse(d.cuestionario);
    if (c.success) cuestionario = c.data; else errores.push(...mensajesZod(c.error).map(m => `Cuestionario: ${m.replace(/^[^:]*: /, '')}`));
  }
  const crudo = {
    evento, campana: d.campana,
    sesiones: d.sesiones.map(s => ({ ...s, id: slugDe(s.ciudad || 'sesion', sesionesUsadas), hora_registro: s.hora_registro || null, mapa_url: null })),
    acceso: { tipo: d.acceso, cupos: d.cupos }, ponentes: d.ponentes, indicaciones: d.indicaciones,
    variantes: ['landing', ...(d.corta ? ['corta'] : [])],
    secciones: d.secciones.filter(s => (SECCIONES as readonly string[]).includes(s)),
    planes: d.planes.filter(p => p.nombre).map(p => ({ ...p, id: slugDe(p.nombre, planesUsados), moneda: 'PEN', link_pago: p.link_pago || null, incluye: p.incluye.filter(Boolean) })),
    registro: { modo: d.modo, filtro: d.modo === 'cuestionario' ? d.filtro : false, ...(cuestionario ? { cuestionario } : {}) },
    gracias: { grupo_whatsapp: d.grupo_whatsapp || null, video_vimeo: null, redes: true },
    medios, referencias: d.referencias.map(x => typeof x === 'string' ? { url: x.trim(), modo: 'inspiracion' as const } : { url: x.url.trim(), modo: x.modo }).filter(x => x.url),
    seguimiento: { pixel_id: d.pixel_id || null, prefijo_eventos: d.prefijo_eventos || null },
  };
  const b = Brief.safeParse(crudo);
  if (!b.success) return { errores: [...errores, ...mensajesZod(b.error)] };
  errores.push(...erroresBrief(b.data, ahora));
  try { errores.push(...validarContraMarca(eventoDesdeBrief(b.data), marca)); } catch (e) { if (Array.isArray((e as z.ZodError)?.issues)) errores.push(...mensajesZod(e as z.ZodError)); else throw e; } // contratos trae su propio zod: instanceof no sirve
  return errores.length ? { errores } : { brief: b.data, errores };
}

/** Para "Duplicar": el brief guardado vuelve a ser datos del asistente, sin fechas. */
export async function datosDesdeBrief(r: Rutas, b: Brief): Promise<DatosPanel> {
  let cuestionario: unknown = null;
  const c = b.registro.cuestionario;
  if (typeof c === 'string') cuestionario = await leerJSON(path.isAbsolute(c) ? c : path.join(r.raiz, c)); else if (c) cuestionario = c;
  return DatosPanel.parse({
    campana: b.campana,
    sesiones: b.sesiones.map(s => ({ ciudad: s.ciudad, lugar: s.lugar, direccion: s.direccion, fecha: '', hora_inicio: s.hora_inicio, hora_fin: s.hora_fin, hora_registro: s.hora_registro })),
    acceso: b.acceso.tipo, cupos: b.acceso.cupos, ponentes: b.ponentes, modo: b.registro.modo, filtro: b.registro.filtro,
    corta: b.variantes.includes('corta'), cuestionario, referencias: b.referencias, indicaciones: b.indicaciones, secciones: b.secciones,
    planes: b.planes.map(p => ({ nombre: p.nombre, precio: p.precio, incluye: p.incluye, link_pago: p.link_pago, destacado: p.destacado })),
    grupo_whatsapp: b.gracias.grupo_whatsapp, pixel_id: b.seguimiento.pixel_id, prefijo_eventos: b.seguimiento.prefijo_eventos,
    videos_vimeo: b.medios.videos_vimeo,
    previos: { ponentes: b.medios.ponentes, grupales: b.medios.grupales, videos: b.medios.videos, ia: b.medios.ia },
  });
}
