/**
 * Rutas del editor visual (specs/fase-4-editor-visual.md §3): datos para abrirlo, la vista con marcas de
 * sitio/dist/, fotos, guardar (textos, fotos y ajustes) con copia previa, y restaurar una copia.
 */
import path from 'node:path';
import { createHash } from 'node:crypto';
import { createRequire } from 'node:module';
import { promises as fs } from 'node:fs';
import type { FastifyInstance, FastifyReply, FastifyRequest } from 'fastify';
import { z } from 'zod';
import { Ajustes, ajustesVacios } from '@rn/contratos';
import { RAIZ_REPO, dentroDe, escribirJSON, esSlug, existe, leerJSON, nombreSeguro, type Rutas } from '../rutas.ts';
import { NOMBRE_PAGINA } from '../estado.ts';
import { ErrorPanel } from '../errores.ts';
import { mensajesZod } from '../brief-panel.ts';
import type { Cola } from '../cola.ts';
import type { Exportar } from '../exportar.ts';
import { aplicarCambios, pistasConFormato } from './codigo.ts';

interface Contexto { r: Rutas; cola: Cola; exportar: Exportar }

const IMAGEN = /\.(jpe?g|png|webp|avif)$/i;
const TIPOS_IMAGEN: Record<string, string> = { jpg: 'image/jpeg', jpeg: 'image/jpeg', png: 'image/png', webp: 'image/webp', avif: 'image/avif' };
const MAX_FOTO = 25 * 1024 * 1024;
/** Archivos del evento que no son código del diseño: no se buscan, no se copian, no se restauran. */
const FUERA = (rel: string) => rel === 'evento.json' || /^(medios|fuentes|registro)(\/|$)/.test(rel);
/** Donde puede estar un texto o el src de una foto. */
const BUSCABLE = /\.(astro|ts|js|mjs|json)$/;

const Cambio = z.object({ antes: z.string().max(4000), despues: z.string().max(4000), pista: z.string().max(300).optional(), todas: z.boolean().optional(), dato: z.literal('campana').optional() });
/** Un texto con formato (negrita, saltos) reemplaza el contenido del elemento de su pista: la pista es obligatoria. */
const CambioTexto = Cambio.extend({ html: z.string().max(8000).optional() })
  .refine(c => c.html === undefined || !!c.pista, { message: 'Un texto con formato necesita la pista (data-rn-src) de su elemento.', path: ['pista'] });
const CuerpoGuardar = z.object({ textos: z.array(CambioTexto).max(200).default([]), imagenes: z.array(Cambio).max(50).default([]), ajustes: Ajustes.optional() });

const hora = (iso: string) => new Date(iso).toLocaleString('es-PE', { timeZone: 'America/Lima', day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit', hour12: false });

async function recorrer(dir: string, base = dir): Promise<string[]> {
  let nombres: import('node:fs').Dirent[] = [];
  try { nombres = await fs.readdir(dir, { withFileTypes: true }); } catch { return []; }
  const lista: string[] = [];
  for (const n of nombres) {
    const p = path.join(dir, n.name);
    if (n.isDirectory()) lista.push(...await recorrer(p, base));
    else if (n.isFile()) lista.push(path.relative(base, p).split(path.sep).join('/'));
  }
  return lista.sort((a, b) => a.localeCompare(b, 'es', { numeric: true }));
}

/** sharp viene con Astro en sitio/; si no está, las miniaturas son la foto original. */
let sharp: Promise<any> | null = null;
const cargarSharp = () => (sharp ??= Promise.resolve().then(() => createRequire(path.join(RAIZ_REPO, 'sitio', 'package.json'))('sharp')).catch(() => null));

/** En el editor el Pixel queda en modo stub: window.rn sigue funcionando, pero nada llega a Meta. */
export const sinPixel = (html: string) => html.replace(/(<script\b[^>]*data-kit="seguimiento"[^>]*>\s*\(function\(\)\{\s*var C=\{"modo":)"real"/, '$1"stub"');

export function rutasEditor(app: FastifyInstance, { r, cola, exportar }: Contexto) {
  const carpeta = (id: string) => path.join(r.eventos, id);
  const dist = (id: string) => path.join(r.sitio, 'dist', id);
  const dirEdiciones = (id: string) => path.join(r.trabajo, id, 'ediciones');
  const evento = async (req: FastifyRequest) => {
    const id = (req.params as { evento?: string }).evento;
    if (!esSlug(id) || !(await existe(path.join(carpeta(id), 'evento.json')))) throw new ErrorPanel(404, 'Ese evento no existe.');
    return id;
  };
  const registroUrl = async (id: string) => (await leerJSON<{ registro_url?: string | null }>(path.join(r.trabajo, id, 'panel.json')))?.registro_url ?? null;
  const reexportar = async (id: string) => exportar(id, { registroUrl: await registroUrl(id), pixel: 'real' });

  const leerAjustes = async (id: string) => {
    const crudo = await leerJSON(path.join(carpeta(id), 'ajustes.json'));
    const a = crudo ? Ajustes.safeParse(crudo) : null;
    return a?.success ? a.data : ajustesVacios();
  };

  /** Lo último que cambió en el código del evento (o en la marca), para saber si dist/ quedó viejo. */
  const ultimoCambio = async (id: string) => {
    let max = (await fs.stat(r.marca).catch(() => null))?.mtimeMs ?? 0;
    const entradas = await fs.readdir(carpeta(id), { recursive: true, withFileTypes: true }).catch(() => []);
    for (const e of entradas) if (e.isFile()) max = Math.max(max, (await fs.stat(path.join(e.parentPath, e.name)).catch(() => null))?.mtimeMs ?? 0);
    return max;
  };

  /**
   * dist/ tiene que existir, estar exportado con base "/" (la revisión del agente exporta también con
   * /prueba/) y ser más nuevo que el código del evento (alguien pudo editarlo a mano).
   */
  const distListo = async (id: string) => {
    const archivo = path.join(dist(id), 'index.html');
    const html = await fs.readFile(archivo, 'utf8').catch(() => null);
    if (!html || !/(?:href|src)="\/_astro\//.test(html)) return false;
    return (await fs.stat(archivo)).mtimeMs >= await ultimoCambio(id);
  };

  const paginas = async (id: string) => {
    const e = await leerJSON<{ variantes?: string[] }>(path.join(carpeta(id), 'evento.json'));
    const lista: { id: string; nombre: string; ruta: string }[] = [];
    for (const v of [...(e?.variantes ?? ['landing']), 'registro', 'gracias']) {
      const rel = v === 'landing' ? '' : `${v}/`;
      if (await existe(path.join(dist(id), rel, 'index.html'))) lista.push({ id: v, nombre: NOMBRE_PAGINA(v), ruta: `/editor-vista/${id}/${rel}` });
    }
    return lista;
  };

  /** data-rn-src de los elementos escritos directo en la plantilla: ahí se puede usar negrita y saltos. */
  const formato = async (id: string) => {
    const contenidos = new Map<string, string>();
    for (const rel of await recorrer(carpeta(id))) if (!FUERA(rel) && rel.endsWith('.astro')) contenidos.set(rel, await fs.readFile(path.join(carpeta(id), rel), 'utf8'));
    return pistasConFormato(contenidos);
  };

  const medios = async (id: string) => ({
    evento: (await recorrer(path.join(carpeta(id), 'medios'))).filter(n => IMAGEN.test(n)),
    marca: (await recorrer(r.fotosMarca)).filter(n => IMAGEN.test(n)).map(n => `marca/fotos/${n}`),
  });

  const ediciones = async (id: string) => {
    const lista: { id: number; en: string; etiqueta: string }[] = [];
    for (const n of await fs.readdir(dirEdiciones(id)).catch(() => [] as string[])) {
      const m = await leerJSON<{ id: number; en: string; etiqueta: string }>(path.join(dirEdiciones(id), n, 'edicion.json'));
      if (m && Number(n) === m.id) lista.push({ id: m.id, en: m.en, etiqueta: m.etiqueta });
    }
    return lista.sort((a, b) => a.id - b.id);
  };

  /** Copia del código del evento (sin datos ni fotos) en trabajo/<id>/ediciones/<n>/codigo/. */
  const copiar = async (id: string, motivo: 'guardar' | 'restaurar') => {
    const previas = await ediciones(id);
    const n = (previas.at(-1)?.id ?? 0) + 1, en = new Date().toISOString();
    const destino = path.join(dirEdiciones(id), String(n));
    await fs.mkdir(path.join(destino, 'codigo'), { recursive: true });
    for (const rel of await recorrer(carpeta(id))) {
      if (FUERA(rel)) continue;
      await fs.mkdir(path.dirname(path.join(destino, 'codigo', rel)), { recursive: true });
      await fs.copyFile(path.join(carpeta(id), rel), path.join(destino, 'codigo', rel));
    }
    const etiqueta = motivo === 'restaurar' ? `Antes de restaurar · ${hora(en)}` : n === 1 ? `Versión original, antes de editar a mano · ${hora(en)}` : `Antes de la edición · ${hora(en)}`;
    // El nombre del evento también se edita desde aquí: se guarda para poder volver a él.
    const ev = await leerJSON<{ campana?: string; seo?: unknown }>(path.join(carpeta(id), 'evento.json'));
    await escribirJSON(path.join(destino, 'edicion.json'), { id: n, en, etiqueta, motivo, ...(ev?.campana ? { campana: ev.campana, seo: ev.seo } : {}) });
    return n;
  };

  /** Cambia el nombre del evento en evento.json (también en el SEO, donde estaba el nombre viejo) y en el brief. */
  const renombrar = async (id: string, campana: string, seo?: { titulo: string; descripcion: string; imagen?: string | null }) => {
    const archivo = path.join(carpeta(id), 'evento.json');
    const ev = await leerJSON<{ campana: string; seo: { titulo: string; descripcion: string; imagen?: string | null } }>(archivo);
    if (!ev || ev.campana === campana) return;
    const viejo = ev.campana;
    ev.seo = seo ?? { ...ev.seo, titulo: ev.seo.titulo.split(viejo).join(campana), descripcion: ev.seo.descripcion.split(viejo).join(campana) };
    ev.campana = campana;
    await escribirJSON(archivo, ev);
    const brief = path.join(r.trabajo, id, 'brief.json');
    const b = await leerJSON<{ campana?: string }>(brief);
    if (b) await escribirJSON(brief, { ...b, campana });
  };

  /** Deja el código del evento como en la copia n (datos, fotos y preguntas no se tocan). */
  const restaurar = async (id: string, n: number) => {
    const datos = await leerJSON<{ campana?: string; seo?: { titulo: string; descripcion: string; imagen?: string | null } }>(path.join(dirEdiciones(id), String(n), 'edicion.json'));
    if (datos?.campana) await renombrar(id, datos.campana, datos.seo);
    const origen = path.join(dirEdiciones(id), String(n), 'codigo');
    for (const rel of await recorrer(carpeta(id))) if (!FUERA(rel)) await fs.rm(path.join(carpeta(id), rel), { force: true });
    for (const rel of await recorrer(origen)) {
      if (FUERA(rel)) continue;
      await fs.mkdir(path.dirname(path.join(carpeta(id), rel)), { recursive: true });
      await fs.copyFile(path.join(origen, rel), path.join(carpeta(id), rel));
    }
  };

  /** Exporta; si falla, vuelve a la copia, exporta otra vez y borra la copia (no quedó ningún cambio). */
  const exportarOVolver = async (id: string, copia: number) => {
    const res = await reexportar(id);
    if (res.ok) return null;
    await restaurar(id, copia);
    await reexportar(id);
    await fs.rm(path.join(dirEdiciones(id), String(copia)), { recursive: true, force: true });
    return res.salida.slice(-1500);
  };

  const ocupado = () => new ErrorPanel(409, 'Este evento se está creando o guardando. Espera a que termine.');

  /* ---------- abrir el editor ---------- */

  app.get('/api/eventos/:evento/editor', async req => {
    const id = await evento(req);
    if (!cola.ocupado(id) && !(await distListo(id))) {
      const res = await reexportar(id);
      if (!res.ok) throw new ErrorPanel(500, 'No pude preparar la página para editarla.', [res.salida.slice(-800)]);
    }
    return { evento: id, paginas: await paginas(id), ajustes: await leerAjustes(id), medios: await medios(id), ediciones: await ediciones(id), ocupado: cola.ocupado(id), formato: await formato(id) };
  });

  /* ---------- la página con marcas, desde sitio/dist/ ---------- */

  const servir = async (reply: FastifyReply, id: string, rel: string) => {
    const base = dist(id);
    let p = path.join(base, rel);
    if (p !== base && !dentroDe(base, p)) return reply.code(404).send('No existe.');
    if ((await fs.stat(p).catch(() => null))?.isDirectory()) p = path.join(p, 'index.html');
    if (!(await existe(p))) return reply.code(404).type('text/html').send('<p style="font-family:system-ui">Esta página todavía no existe.</p>');
    reply.header('Cache-Control', 'no-store');
    // Los recursos /_astro/… salen de la salida, como en /vista/.
    reply.header('Set-Cookie', `rn_vista=${id}; Path=/; SameSite=Lax`);
    if (p.endsWith('.html')) return reply.type('text/html; charset=utf-8').send(sinPixel(await fs.readFile(p, 'utf8')));
    return reply.sendFile(path.relative(base, p), base);
  };
  app.get('/editor-vista/:evento', async (req, reply) => reply.redirect(`/editor-vista/${(req.params as { evento: string }).evento}/`));
  app.get('/editor-vista/:evento/*', async (req, reply) => {
    const id = await evento(req);
    return servir(reply, id, decodeURIComponent((req.params as { '*': string })['*'] || ''));
  });

  /* ---------- fotos ---------- */

  app.get('/api/eventos/:evento/medios/*', async (req, reply) => {
    const id = await evento(req);
    const nombre = decodeURIComponent((req.params as { '*': string })['*'] || '');
    const deMarca = nombre.startsWith('marca/fotos/');
    const base = deMarca ? r.fotosMarca : path.join(carpeta(id), 'medios');
    const p = path.join(base, deMarca ? nombre.slice('marca/fotos/'.length) : nombre);
    if (!IMAGEN.test(p) || !dentroDe(base, p) || !(await existe(p))) throw new ErrorPanel(404, 'Esa foto no existe.');
    const ancho = Math.min(1200, Math.max(80, Number((req.query as { ancho?: string }).ancho) || 360));
    const st = await fs.stat(p);
    const cache = path.join(r.trabajo, id, 'miniaturas', `${createHash('sha1').update(`${p}:${st.mtimeMs}:${ancho}`).digest('hex').slice(0, 20)}.webp`);
    reply.header('Cache-Control', 'private, max-age=300');
    if (!(await existe(cache))) {
      const s = await cargarSharp();
      if (!s) return reply.type(TIPOS_IMAGEN[p.split('.').pop()!.toLowerCase()]).send(await fs.readFile(p));
      try {
        await fs.mkdir(path.dirname(cache), { recursive: true });
        await s(p).rotate().resize({ width: ancho, withoutEnlargement: true }).webp({ quality: 70 }).toFile(cache);
      } catch { return reply.type(TIPOS_IMAGEN[p.split('.').pop()!.toLowerCase()]).send(await fs.readFile(p)); }
    }
    return reply.type('image/webp').send(await fs.readFile(cache));
  });

  app.post('/api/eventos/:evento/medios', async (req, reply) => {
    const id = await evento(req);
    if (cola.ocupado(id)) throw ocupado();
    const dir = path.join(carpeta(id), 'medios');
    const nombres: string[] = [];
    for await (const parte of req.parts()) {
      if (parte.type !== 'file') continue;
      const datos = await parte.toBuffer();
      const original = nombreSeguro(parte.filename || 'foto.jpg');
      if (!IMAGEN.test(original) || !/^image\//.test(parte.mimetype)) throw new ErrorPanel(400, `"${parte.filename}" no es una foto (JPG, PNG, WEBP o AVIF).`);
      if (datos.length > MAX_FOTO) throw new ErrorPanel(413, `"${parte.filename}" pesa más de 25 MB.`);
      await fs.mkdir(dir, { recursive: true });
      let nombre = original;
      for (let i = 2; await existe(path.join(dir, nombre)); i++) nombre = original.replace(/(\.[^.]+)$/, `-${i}$1`);
      await fs.writeFile(path.join(dir, nombre), datos);
      nombres.push(nombre);
    }
    if (!nombres.length) throw new ErrorPanel(400, 'No llegó ninguna foto.');
    return reply.code(201).send({ nombre: nombres[0], nombres });
  });

  /* ---------- guardar ---------- */

  app.post('/api/eventos/:evento/editor/guardar', async (req, reply) => {
    const id = await evento(req);
    const cuerpo = CuerpoGuardar.safeParse(req.body ?? {});
    if (!cuerpo.success) throw new ErrorPanel(400, 'Revisa los cambios.', mensajesZod(cuerpo.error));
    const { textos, imagenes, ajustes } = cuerpo.data;
    const res = await cola.conBloqueo(id, async () => {
      // 1. Todo en memoria: si algo no se puede, no se escribe nada.
      const contenidos = new Map<string, string>();
      for (const rel of await recorrer(carpeta(id))) {
        if (FUERA(rel) || rel === 'ajustes.json' || !BUSCABLE.test(rel)) continue;
        contenidos.set(rel, await fs.readFile(path.join(carpeta(id), rel), 'utf8'));
      }
      const m = await medios(id);
      const campana = (await leerJSON<{ campana?: string }>(path.join(carpeta(id), 'evento.json')))?.campana;
      const cambios = await aplicarCambios(contenidos, textos, imagenes, new Set([...m.evento, ...m.marca]), campana);
      if (cambios.errores.length) return { codigo: 422, cuerpo: { error: 'Algunos cambios no se pudieron aplicar.', detalles: cambios.errores.map(e => e.mensaje), errores: cambios.errores } };
      if (cambios.ambiguos.length || cambios.porConfirmar.length) {
        const n = cambios.ambiguos[0]?.ocurrencias;
        const error = !cambios.ambiguos.length ? 'Ese texto es el nombre del evento: confirma que quieres cambiarlo.'
          : cambios.ambiguos.length === 1 ? `Este cambio aparece ${n} veces en el evento.` : 'Algunos cambios aparecen varias veces en el evento.';
        return { codigo: 409, cuerpo: { error, detalles: [], ambiguos: cambios.ambiguos, datos: cambios.porConfirmar } };
      }
      // 2. Copia, escribir y exportar.
      const copia = await copiar(id, 'guardar');
      for (const [rel, contenido] of cambios.archivos) await fs.writeFile(path.join(carpeta(id), rel), contenido);
      if (cambios.campana) await renombrar(id, cambios.campana);
      if (ajustes) {
        const destino = path.join(carpeta(id), 'ajustes.json');
        if (!Object.keys(ajustes.tema).length && !ajustes.reglas.length) await fs.rm(destino, { force: true });
        else await escribirJSON(destino, ajustes);
      }
      const fallo = await exportarOVolver(id, copia);
      if (fallo !== null) return { codigo: 422, cuerpo: { error: 'La página no compiló con estos cambios, así que no se guardaron.', detalles: [fallo] } };
      return { codigo: 200, cuerpo: { ok: true, edicion: copia, archivos: [...cambios.archivos.keys()], mensaje: 'Cambios guardados. El HTML ya está actualizado.' } };
    });
    if (!res) throw ocupado();
    return reply.code(res.codigo).send(res.cuerpo);
  });

  /* ---------- restaurar una copia ---------- */

  app.post('/api/eventos/:evento/editor/restaurar', async (req, reply) => {
    const id = await evento(req);
    const n = Number((req.body as { edicion?: unknown } | null)?.edicion);
    if (!Number.isInteger(n) || n < 1 || !(await existe(path.join(dirEdiciones(id), String(n), 'edicion.json')))) throw new ErrorPanel(404, 'Esa copia no existe.');
    const res = await cola.conBloqueo(id, async () => {
      const copia = await copiar(id, 'restaurar');
      await restaurar(id, n);
      const fallo = await exportarOVolver(id, copia);
      if (fallo !== null) return { codigo: 422, cuerpo: { error: 'Esa copia no compiló, así que se dejó todo como estaba.', detalles: [fallo] } };
      return { codigo: 200, cuerpo: { ok: true, edicion: copia, mensaje: 'Listo: la página volvió a esa versión.' } };
    });
    if (!res) throw ocupado();
    return reply.code(res.codigo).send(res.cuerpo);
  });
}
