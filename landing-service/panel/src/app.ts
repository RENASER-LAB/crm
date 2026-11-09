/** El servidor del panel: API, páginas generadas (/vista/) y el frontend (public/). */
import path from 'node:path';
import { promises as fs } from 'node:fs';
import { fileURLToPath } from 'node:url';
import Fastify, { type FastifyReply, type FastifyRequest } from 'fastify';
import fastifyStatic from '@fastify/static';
import fastifyMultipart from '@fastify/multipart';
import OpenAI from 'openai';
import { Brief, Cuestionario, EMBUDO_POR_DEFECTO, MAX_ETAPAS, Marca, finDeSesion, inicioDeSesion, type Generar } from '@rn/contratos';
import { rutasDesde, RAIZ_REPO, esSlug, esIdSeguro, existe, leerJSON, escribirJSON, nombreSeguro, dentroDe, type Rutas } from './rutas.ts';
import { ETAPAS_EN_CURSO, NOMBRE_PAGINA, TERMINADAS, TEXTO_ETAPA, leerEstado, listarEventos, marcarInterrumpidos, type EstadoEvento } from './estado.ts';
import { Cola } from './cola.ts';
import { obtenerGenerador } from './generador.ts';
import { exportadorReal, type Exportar } from './exportar.ts';
import { DatosPanel, armarBrief, datosDesdeBrief, idLibre, mensajesZod, type ArchivoSubido } from './brief-panel.ts';
import { crearFotos, proponerCuestionario, type ClienteOpenAI } from './ia.ts';
import { ErrorPanel } from './errores.ts';
import { cargarMotorCodex, type EstadoAuth, type MotorCodex } from './codex.ts';
import { comprimir } from './zip.ts';
import { rutasEditor } from './editor/rutas.ts';
import { rutasDatos } from './datos-evento.ts';
import { disparadores, etapasLargasCon } from './etapas.ts';
import { clienteCrm, resolverVinculo, rutasCrm, ErrorCrm, type ClienteCrm } from './crm.ts';

export interface OpcionesApp {
  raiz?: string;
  /** El CRM (specs/010 del CRM). Por defecto, CRM_API del entorno; null = sin CRM. Para pruebas, uno falso. */
  crm?: ClienteCrm | null;
  /** RN_CRM_URL: la dirección pública del CRM, donde se publican las landings. */
  crmPublico?: string;
  generar?: Generar;
  exportar?: Exportar;
  /** Para pruebas: un cliente de OpenAI falso para el cuestionario. */
  openai?: ClienteOpenAI | null;
  /** Codex con la suscripción de ChatGPT (codex.ts). Por defecto, el del agente; null = sin Codex. Para pruebas, uno falso. */
  codex?: MotorCodex | null;
  fetch?: typeof fetch;
  claves?: { openai?: string | null };
  log?: boolean;
  msSimulador?: number;
}

const PUBLICO = path.join(path.dirname(fileURLToPath(import.meta.url)), '..', 'public');

export async function crearApp(op: OpcionesApp = {}) {
  const r: Rutas = rutasDesde(op.raiz ?? RAIZ_REPO);
  const app = Fastify({ logger: op.log ?? false, bodyLimit: 5 * 1024 * 1024 });
  const log = (m: string) => app.log.info(m);
  await fs.mkdir(r.trabajo, { recursive: true });
  await marcarInterrumpidos(r);

  let simulado = false;
  let generador: Generar | null = op.generar ?? null;
  const obtenerGenerar = async () => {
    if (!generador) { const g = await obtenerGenerador(r, log, op.msSimulador); generador = g.generar; simulado = g.simulado; }
    return generador;
  };
  if (!op.generar) await obtenerGenerar();
  const exportar = op.exportar ?? exportadorReal(r.sitio);
  const cola = new Cola(r, obtenerGenerar, exportar, log);
  const crm = op.crm !== undefined ? op.crm
    : process.env.CRM_API ? clienteCrm(process.env.CRM_API, { usuario: process.env.CRM_USUARIO, clave: process.env.CRM_CLAVE }) : null;
  const crmPublico = (op.crmPublico ?? process.env.RN_CRM_URL ?? '').replace(/\/+$/, '');
  const whatsappBot = process.env.RENASER_CAMPANAS_WHATSAPP_NUMERO || '51928439930';
  const claveOpenAI = op.claves?.openai !== undefined ? op.claves.openai : process.env.OPENAI_API_KEY || null;
  const motorCodex = op.codex !== undefined ? op.codex : await cargarMotorCodex(r.raiz, log);
  /** Con qué se identifica la IA (LANDINGS_AUTH) y si está lista. Se mira en cada pedido: copiar auth.json basta, sin reiniciar. */
  const estadoIA = (): EstadoAuth => {
    const e = motorCodex?.estado();
    if (e?.modo === 'chatgpt') return e;
    return { modo: 'apikey', lista: !!claveOpenAI, mensaje: claveOpenAI ? null : 'Falta la clave de OpenAI (OPENAI_API_KEY) o iniciar sesión con ChatGPT en el generador (deploy/landings.md).' };
  };
  /**
   * Las fotos con IA: en modo chatgpt, la herramienta de imágenes de Codex con la suscripción (la clave, si hay,
   * queda de respaldo); en modo apikey, la Images API con la clave.
   */
  const estadoFotos = (): EstadoAuth & { respaldo: boolean } => {
    const e = estadoIA();
    if (e.modo === 'chatgpt' && motorCodex?.crearImagen) return { ...e, respaldo: !!claveOpenAI };
    return claveOpenAI ? { modo: 'apikey', lista: true, mensaje: null, respaldo: false }
      : { modo: 'apikey', lista: false, mensaje: 'Falta la clave de OpenAI (OPENAI_API_KEY) en el servidor o iniciar sesión con ChatGPT en el generador, así que no se pueden crear fotos con IA.', respaldo: false };
  };
  /** El cuestionario: Codex con la suscripción de ChatGPT, o la Responses API con la clave. */
  const clienteCuestionario = (): ClienteOpenAI | MotorCodex => {
    if (op.openai) return op.openai;
    const e = estadoIA();
    if (e.modo === 'chatgpt') {
      if (!e.lista || !motorCodex) throw new ErrorPanel(503, `${e.mensaje ?? 'Falta iniciar sesión con ChatGPT en el generador.'} Mientras tanto, parte de una plantilla o de cero.`);
      return motorCodex;
    }
    if (!claveOpenAI) throw new ErrorPanel(503, 'Falta la clave de OpenAI (OPENAI_API_KEY) en el servidor, o iniciar sesión con ChatGPT en el generador, así que la IA no puede armar el cuestionario. Parte de una plantilla o de cero.');
    return new OpenAI({ apiKey: claveOpenAI }) as unknown as ClienteOpenAI;
  };

  await app.register(fastifyMultipart, { limits: { fileSize: 110 * 1024 * 1024, files: 80, fields: 20, fieldSize: 2 * 1024 * 1024 } });
  await app.register(fastifyStatic, { root: PUBLICO, prefix: '/', index: ['index.html'], wildcard: false });

  app.setErrorHandler((err, _req, reply) => {
    if (err instanceof ErrorPanel) return reply.code(err.codigo).send({ error: err.message, detalles: err.detalles });
    const codigo = (err as { statusCode?: number }).statusCode ?? 500;
    if (codigo === 413) return reply.code(413).send({ error: 'Un archivo es demasiado grande (máximo 100 MB).' });
    app.log.error(err);
    return reply.code(codigo >= 400 && codigo < 500 ? codigo : 500).send({ error: codigo < 500 ? (err as Error).message : 'Algo falló en el servidor. Revisa la consola del servidor.' });
  });

  /* ---------- utilidades ---------- */
  const evento = (req: FastifyRequest) => { const id = (req.params as { evento?: string }).evento; if (!esSlug(id)) throw new ErrorPanel(400, 'Ese evento no existe.'); return id; };
  const leerBrief = async (id: string) => { const b = await leerJSON(path.join(r.trabajo, id, 'brief.json')); if (!b) throw new ErrorPanel(404, 'Ese evento no existe.'); return Brief.parse(b); };
  const leerMarca = async () => Marca.parse(await leerJSON(r.marca));
  const multipart = async (req: FastifyRequest) => {
    const campos: Record<string, string[]> = {}, archivos: ArchivoSubido[] = [];
    for await (const parte of req.parts()) {
      if (parte.type === 'file') archivos.push({ campo: parte.fieldname, nombre: parte.filename || 'archivo', datos: await parte.toBuffer() });
      else (campos[parte.fieldname] ??= []).push(String(parte.value));
    }
    return { campos, archivos };
  };
  const paginas = async (id: string, b: Brief) => {
    const lista = [...b.variantes, ...(b.registro.modo === 'cuestionario' ? ['registro'] : []), 'gracias'];
    const hay: { id: string; nombre: string; ruta: string }[] = [];
    for (const v of lista) {
      const rel = v === 'landing' ? '' : `${v}/`;
      if (await existe(path.join(r.salida, id, rel, 'index.html'))) hay.push({ id: v, nombre: NOMBRE_PAGINA(v), ruta: `/vista/${id}/${rel}` });
    }
    return hay;
  };
  const versiones = async (id: string) => { try { return (await fs.readdir(path.join(r.trabajo, id, 'versiones-salida'))).map(Number).filter(n => n > 0).sort((a, b) => a - b); } catch { return []; } };
  const avance = (e: EstadoEvento | null) => !e ? 0 : e.etapa === 'listo' ? 100 : e.etapa === 'en_cola' ? 0 : Math.max(0, Math.round(((ETAPAS_EN_CURSO.indexOf(e.etapa as never) + 0.5) / ETAPAS_EN_CURSO.length) * 100));
  const proxima = (b: Brief) => { const orden = [...b.sesiones].sort((a, c) => inicioDeSesion(a) - inicioDeSesion(c)); return orden.find(s => finDeSesion(s) >= Date.now()) ?? orden[orden.length - 1]; };
  const resumen = async (id: string) => {
    const b = await leerBrief(id), e = await leerEstado(r, id), s = proxima(b);
    return {
      evento: id, campana: b.campana, proxima_sesion: { fecha: s.fecha, hora_inicio: s.hora_inicio, ciudad: s.ciudad, lugar: s.lugar },
      etapa: e?.etapa ?? 'interrumpido', mensaje: e?.mensaje ?? '', causa: e?.etapa === 'fallo' ? e.informe?.causa ?? null : null,
      avance: avance(e), version: e?.version ?? 0, trabajo_id: e?.trabajo_id ?? null,
      tiene_cuestionario: b.registro.modo === 'cuestionario', actualizado_en: e?.actualizado_en ?? null,
    };
  };

  /* ---------- API ---------- */
  app.get('/api/estado', async () => ({ simulado, claves: { openai: !!claveOpenAI }, ia: estadoIA(), fotos: estadoFotos() }));

  app.get('/api/eventos', async () => {
    const ids = await listarEventos(r);
    const lista = await Promise.all(ids.map(id => resumen(id).catch(() => null)));
    return { eventos: lista.filter(Boolean).sort((a, b) => String(b!.actualizado_en).localeCompare(String(a!.actualizado_en))) };
  });

  app.get('/api/eventos/:evento', async req => {
    const id = evento(req), b = await leerBrief(id), e = await leerEstado(r, id);
    return { ...(await resumen(id)), sesiones: b.sesiones, registro: { modo: b.registro.modo, filtro: b.registro.filtro }, paginas: await paginas(id, b), versiones: await versiones(id), informe: e?.informe ?? null, historial: e?.historial ?? [], cambios: e?.cambios ?? null };
  });

  app.post('/api/eventos', async (req, reply) => {
    const { campos, archivos } = await multipart(req);
    let crudo: unknown;
    try { crudo = JSON.parse(campos.datos?.[0] ?? ''); } catch { throw new ErrorPanel(400, 'No llegaron los datos del evento.'); }
    const d = DatosPanel.safeParse(crudo);
    if (!d.success) throw new ErrorPanel(400, 'Revisa los datos del evento.', mensajesZod(d.error));
    const id = await idLibre(r, d.data.campana, d.data.sesiones[0]?.fecha);
    // Desde una campaña del CRM: el vínculo va antes de encolar, así el diseño ya sale con su código y su WhatsApp.
    let crmVinculo: Awaited<ReturnType<typeof resolverVinculo>> | null = null;
    if (d.data.crm_variante_id) {
      if (!crm) throw new ErrorPanel(503, 'El panel no está conectado al CRM (falta CRM_API).');
      try { crmVinculo = await resolverVinculo(crm, d.data.crm_variante_id, whatsappBot); }
      catch (e) { throw new ErrorPanel(502, `CRM: ${e instanceof ErrorCrm ? e.message : (e as Error).message}`); }
    }
    const armado = await armarBrief(r, d.data, id, archivos);
    const brief = armado.brief && crmVinculo ? Brief.parse({ ...armado.brief, seguimiento: { ...armado.brief.seguimiento, ...crmVinculo.seguimiento } }) : armado.brief;
    if (!brief) { await fs.rm(path.join(r.trabajo, id), { recursive: true, force: true }); throw new ErrorPanel(400, 'Revisa los datos del evento.', armado.errores); }
    await escribirJSON(path.join(r.trabajo, id, 'brief.json'), brief);
    await escribirJSON(path.join(r.trabajo, id, 'panel.json'), { registro_url: d.data.registro_url || null, borrador_id: d.data.borrador_id ?? null, creado_en: new Date().toISOString(), ...(crmVinculo ? { crm: crmVinculo.vinculo } : {}) });
    if (d.data.borrador_id) await fs.rm(path.join(r.trabajo, '_borradores', d.data.borrador_id), { recursive: true, force: true });
    const trabajo_id = await cola.encolar(id, 'crear', brief);
    return reply.code(201).send({ evento: id, trabajo_id });
  });

  app.post('/api/eventos/:evento/reintentar', async (req, reply) => {
    const id = evento(req), b = await leerBrief(id), e = await leerEstado(r, id);
    if (cola.ocupado(id)) throw new ErrorPanel(409, 'Este evento ya se está creando.');
    const cambios = e?.cambios;
    const tipo = cambios || e?.version ? 'cambios' : 'crear';
    // Una creación que no terminó (sin saldo, tope, servidor reiniciado) sigue con lo que quedó escrito.
    const trabajo_id = await cola.encolar(id, tipo, b, cambios ? { cambios: cambios.texto, pagina: cambios.pagina } : tipo === 'crear' ? { retomar: true } : {});
    return reply.code(202).send({ evento: id, trabajo_id });
  });

  app.post('/api/eventos/:evento/cambios', async (req, reply) => {
    const id = evento(req), b = await leerBrief(id);
    const { texto, pagina } = (req.body ?? {}) as { texto?: string; pagina?: string };
    if (!texto?.trim()) throw new ErrorPanel(400, 'Escribe qué quieres cambiar.');
    if (cola.ocupado(id)) throw new ErrorPanel(409, 'Este evento ya se está creando. Espera a que termine.');
    const e = await leerEstado(r, id);
    if (!e?.version) throw new ErrorPanel(409, 'Todavía no hay páginas para cambiar.');
    const trabajo_id = await cola.encolar(id, 'cambios', b, { cambios: texto.trim(), ...(pagina && pagina !== 'todas' ? { pagina } : {}) });
    return reply.code(202).send({ evento: id, trabajo_id });
  });

  app.post('/api/eventos/:evento/duplicar', async req => ({ borrador: await datosDesdeBrief(r, await leerBrief(evento(req))) }));

  app.get('/api/eventos/:evento/cuestionario', async req => {
    const id = evento(req), b = await leerBrief(id);
    const delSitio = await leerJSON(path.join(r.eventos, id, 'registro', 'cuestionario.json'));
    const c = delSitio ?? (typeof b.registro.cuestionario === 'string' ? await leerJSON(path.join(r.raiz, b.registro.cuestionario)) : b.registro.cuestionario);
    if (!c) throw new ErrorPanel(404, 'Este evento no tiene cuestionario.');
    return { cuestionario: Cuestionario.parse(c), filtro: b.registro.filtro };
  });

  app.put('/api/eventos/:evento/cuestionario', async req => {
    const id = evento(req), b = await leerBrief(id);
    if (cola.ocupado(id)) throw new ErrorPanel(409, 'Este evento se está creando. Espera a que termine para cambiar las preguntas.');
    if (b.registro.modo !== 'cuestionario') throw new ErrorPanel(400, 'Este evento usa el formulario corto, no un cuestionario.');
    const c = Cuestionario.safeParse((req.body as { cuestionario?: unknown })?.cuestionario);
    if (!c.success) throw new ErrorPanel(400, 'Revisa las preguntas.', mensajesZod(c.error));
    const anterior = await leerJSON<{ version?: number }>(path.join(r.eventos, id, 'registro', 'cuestionario.json'));
    const version = Math.max(c.data.version, ((anterior?.version ?? (typeof b.registro.cuestionario === 'object' ? b.registro.cuestionario.version : 0)) || 0) + 1);
    const nuevo = { ...c.data, version };
    await escribirJSON(path.join(r.trabajo, id, 'brief.json'), { ...b, registro: { ...b.registro, cuestionario: nuevo } });
    if (!(await existe(path.join(r.eventos, id)))) return { ok: true, exportado: false, mensaje: 'Preguntas guardadas. Se usarán cuando se creen las páginas.' };
    await escribirJSON(path.join(r.eventos, id, 'registro', 'cuestionario.json'), nuevo);
    const panel = await leerJSON<{ registro_url?: string | null }>(path.join(r.trabajo, id, 'panel.json'));
    const res = await exportar(id, { registroUrl: panel?.registro_url ?? null, pixel: 'real' });
    if (!res.ok) throw new ErrorPanel(500, 'Las preguntas se guardaron, pero no se pudo preparar el HTML de nuevo.', [res.salida.slice(-800)]);
    return { ok: true, exportado: true, mensaje: 'Preguntas guardadas. El HTML ya está actualizado.' };
  });

  app.delete('/api/eventos/:evento', async req => {
    const id = evento(req);
    if (cola.ocupado(id)) throw new ErrorPanel(409, 'No se puede borrar mientras se está creando.');
    if (!(await existe(path.join(r.trabajo, id)))) throw new ErrorPanel(404, 'Ese evento no existe.');
    for (const p of [path.join(r.trabajo, id), path.join(r.salida, id), path.join(r.salida, `${id}.zip`), path.join(r.eventos, id)]) await fs.rm(p, { recursive: true, force: true });
    return { ok: true };
  });

  app.get('/api/eventos/:evento/descargar', async (req, reply) => {
    const id = evento(req), dir = path.join(r.salida, id), zip = path.join(r.salida, `${id}.zip`);
    if (!(await existe(path.join(dir, 'index.html')))) throw new ErrorPanel(404, 'Todavía no hay HTML para descargar.');
    const [sz, sd] = await Promise.all([fs.stat(zip).catch(() => null), fs.stat(path.join(dir, 'index.html'))]);
    if (!sz || sz.mtimeMs < sd.mtimeMs) await comprimir(dir, zip);
    reply.header('Content-Disposition', `attachment; filename="${id}.zip"`);
    return reply.type('application/zip').send((await import('node:fs')).createReadStream(zip));
  });

  app.get('/api/trabajos/:id', async req => {
    const tid = (req.params as { id: string }).id;
    if (!esIdSeguro(tid)) throw new ErrorPanel(400, 'Trabajo no válido.');
    let id = cola.trabajos.get(tid);
    if (!id) for (const ev of await listarEventos(r)) if ((await leerEstado(r, ev))?.trabajo_id === tid) { id = ev; break; }
    const e = id ? await leerEstado(r, id) : null;
    if (!e || e.trabajo_id !== tid) throw new ErrorPanel(404, 'Ese trabajo no existe.');
    return { trabajo_id: tid, evento: e.evento, tipo: e.tipo, etapa: e.etapa, mensaje: e.mensaje, causa: e.etapa === 'fallo' ? e.informe?.causa ?? null : null, terminado: TERMINADAS.includes(e.etapa), avance: avance(e), historial: e.historial, informe: e.etapa === 'listo' || e.etapa === 'fallo' ? e.informe ?? null : null };
  });

  /* ---------- Cuestionarios ---------- */
  const plantillas = async () => {
    let archivos: string[] = [];
    try { archivos = (await fs.readdir(r.cuestionarios)).filter(f => f.endsWith('.json')).sort(); } catch { return []; }
    const lista = [];
    for (const f of archivos) {
      const c = Cuestionario.safeParse(await leerJSON(path.join(r.cuestionarios, f)));
      if (c.success) lista.push({ id: f.replace(/\.json$/, ''), nombre: f.startsWith('alto-rendimiento') ? 'Alto Rendimiento' : f.startsWith('alquimia') ? 'Alquimia' : c.data.titulo, cuestionario: c.data });
    }
    return lista;
  };
  app.get('/api/cuestionarios/plantillas', async () => ({ plantillas: await plantillas() }));
  app.post('/api/cuestionarios/proponer', async req => {
    const body = (req.body ?? {}) as { campana?: string; indicaciones?: string; filtro?: boolean; acceso?: string; ciudad?: string };
    if (!body.campana?.trim()) throw new ErrorPanel(400, 'Primero escribe el nombre del evento (paso 1).');
    const cliente = clienteCuestionario();
    return proponerCuestionario(cliente, { campana: body.campana.trim(), indicaciones: body.indicaciones, filtro: body.filtro, acceso: body.acceso, ciudad: body.ciudad }, (await plantillas()).map(p => p.cuestionario));
  });

  /* ---------- Fotos con IA ---------- */
  app.post('/api/fotos-ia', async req => {
    const ef = estadoFotos();
    if (!ef.lista) throw new ErrorPanel(503, ef.modo === 'chatgpt' ? `${ef.mensaje ?? 'Falta iniciar sesión con ChatGPT en el generador.'} Sin eso no se pueden crear fotos con IA.` : ef.mensaje!);
    const { campos, archivos } = await multipart(req);
    const borrador = campos.borrador_id?.[0], pid = campos.ponente?.[0];
    if (!esIdSeguro(borrador) || !esSlug(pid)) throw new ErrorPanel(400, 'Faltan datos para crear las fotos.');
    const ponente = (await leerMarca()).ponentes.find(p => p.id === pid);
    if (!ponente) throw new ErrorPanel(404, 'Ese ponente no está en Marca.');
    if (!ponente.ia_autorizada) throw new ErrorPanel(403, `${ponente.nombre} no autorizó crear fotos con IA. Se activa en Marca.`);
    if (campos.consentimiento?.[0] !== 'true') throw new ErrorPanel(400, `Marca la casilla: "${ponente.nombre} aprobó que se creen fotos suyas con IA".`);
    const refs = archivos.filter(a => a.campo === 'referencias' && /\.(jpe?g|png|webp)$/i.test(a.nombre)).map(a => ({ nombre: nombreSeguro(a.nombre), datos: a.datos, tipo: a.nombre.toLowerCase().endsWith('.png') ? 'image/png' : a.nombre.toLowerCase().endsWith('.webp') ? 'image/webp' : 'image/jpeg' }));
    for (const rel of campos.referencias_marca ?? []) {
      const p = path.join(r.raiz, rel);
      if (!dentroDe(r.fotosMarca, p) || !ponente.fotos.includes(rel) || !(await existe(p))) continue;
      refs.push({ nombre: path.basename(p), datos: await fs.readFile(p), tipo: p.endsWith('.png') ? 'image/png' : 'image/jpeg' });
    }
    if (refs.length < 2) throw new ErrorPanel(400, `Hacen falta al menos 2 fotos reales de ${ponente.nombre.split(' ')[0]} para crear fotos con IA.`);
    const motores = { codex: ef.modo === 'chatgpt' ? motorCodex?.crearImagen?.bind(motorCodex) : null, apiKey: claveOpenAI, fetch: op.fetch ?? fetch };
    return crearFotos(r, motores, { borrador, ponente: pid, referencias: refs.slice(0, 4), cambios: (campos.cambios?.[0] ?? '').split(',').map(s => s.trim()).filter(Boolean), texto: campos.texto?.[0] ?? '' });
  });
  const fotoIA = (req: FastifyRequest) => {
    const { borrador, archivo } = req.params as { borrador: string; archivo: string };
    if (!esIdSeguro(borrador) || !/^[A-Za-z0-9-]+\.png$/.test(archivo)) throw new ErrorPanel(400, 'Foto no válida.');
    return { dir: path.join(r.trabajo, '_borradores', borrador, 'fotos-ia'), archivo };
  };
  app.get('/api/fotos-ia/:borrador/:archivo', async (req, reply) => { const f = fotoIA(req); if (!(await existe(path.join(f.dir, f.archivo)))) throw new ErrorPanel(404, 'Esa foto ya no existe.'); return reply.sendFile(f.archivo, f.dir); });
  app.delete('/api/fotos-ia/:borrador/:archivo', async req => { const f = fotoIA(req); await fs.rm(path.join(f.dir, f.archivo), { force: true }); return { ok: true }; });

  /* ---------- Marca ---------- */
  /** Con la marca, lo del editor de etapas: los disparadores del kit y las etapas de siempre. */
  app.get('/api/marca', async () => ({ marca: await leerMarca(), etapas: { disparadores: disparadores(null), por_defecto: EMBUDO_POR_DEFECTO, max: MAX_ETAPAS } }));
  app.put('/api/marca', async req => {
    const m = Marca.safeParse((req.body as { marca?: unknown })?.marca);
    if (!m.success) throw new ErrorPanel(400, 'Revisa los datos de la marca.', mensajesZod(m.error));
    const largas = await etapasLargasCon(r, m.data);
    if (largas.length) throw new ErrorPanel(400, 'Revisa las etapas del recorrido.', largas);
    await escribirJSON(r.marca, m.data);
    return { marca: m.data };
  });
  const fotoMarca = (req: FastifyRequest) => {
    const { ponente, archivo } = req.params as { ponente: string; archivo?: string };
    if (!esSlug(ponente) || (archivo !== undefined && archivo !== nombreSeguro(archivo))) throw new ErrorPanel(400, 'Foto no válida.');
    return { ponente, archivo, dir: path.join(r.fotosMarca, ponente) };
  };
  app.get('/api/marca/fotos/:ponente/:archivo', async (req, reply) => { const f = fotoMarca(req); if (!(await existe(path.join(f.dir, f.archivo!)))) throw new ErrorPanel(404, 'Esa foto ya no existe.'); return reply.sendFile(f.archivo!, f.dir); });
  app.post('/api/marca/fotos/:ponente', async req => {
    const f = fotoMarca(req), m = await leerMarca(), p = m.ponentes.find(x => x.id === f.ponente);
    if (!p) throw new ErrorPanel(404, 'Ese ponente no está en Marca.');
    const { archivos } = await multipart(req);
    await fs.mkdir(f.dir, { recursive: true });
    for (const a of archivos.filter(a => /\.(jpe?g|png|webp)$/i.test(a.nombre))) {
      let nombre = nombreSeguro(a.nombre), n = 2;
      while (await existe(path.join(f.dir, nombre))) nombre = nombreSeguro(a.nombre).replace(/(\.[a-z]+)$/i, `-${n++}$1`);
      await fs.writeFile(path.join(f.dir, nombre), a.datos);
      p.fotos.push(`marca/fotos/${f.ponente}/${nombre}`);
    }
    await escribirJSON(r.marca, Marca.parse(m));
    return { marca: m };
  });
  app.delete('/api/marca/fotos/:ponente/:archivo', async req => {
    const f = fotoMarca(req), m = await leerMarca(), p = m.ponentes.find(x => x.id === f.ponente);
    if (!p) throw new ErrorPanel(404, 'Ese ponente no está en Marca.');
    p.fotos = p.fotos.filter(x => x !== `marca/fotos/${f.ponente}/${f.archivo}`);
    await fs.rm(path.join(f.dir, f.archivo!), { force: true });
    await escribirJSON(r.marca, m);
    return { marca: m };
  });

  /* ---------- Editor visual (fase 4) ---------- */
  rutasEditor(app, { r, cola, exportar });
  rutasDatos(app, { r, cola, exportar });
  rutasCrm(app, { r, cola, exportar, crm, publico: crmPublico, whatsapp: whatsappBot });

  /* ---------- Páginas generadas ----------
   * Se exportan con base "/", así que sus recursos piden "/_astro/…". La primera visita a
   * /vista/<evento>/ deja una cookie y las rutas absolutas que no son del panel se resuelven
   * dentro de esa salida. <evento>@<n> muestra la versión n guardada antes de un cambio.
   */
  const dirVista = (clave: string) => {
    const m = /^([a-z0-9]+(?:-[a-z0-9]+)*)(?:@(\d+))?$/.exec(clave);
    if (!m) return null;
    return m[2] ? path.join(r.trabajo, m[1], 'versiones-salida', m[2]) : path.join(r.salida, m[1]);
  };
  const servirVista = async (reply: FastifyReply, base: string, rel: string) => {
    let p = path.join(base, rel);
    if (p !== base && !dentroDe(base, p)) return reply.code(404).send('No existe.');
    const st = await fs.stat(p).catch(() => null);
    if (st?.isDirectory()) p = path.join(p, 'index.html');
    if (!(await existe(p))) return reply.code(404).type('text/html').send('<p style="font-family:system-ui">Esta página todavía no existe.</p>');
    reply.header('Cache-Control', 'no-store');
    return reply.sendFile(path.relative(base, p), base);
  };
  app.get('/vista/:clave', async (req, reply) => reply.redirect(`/vista/${(req.params as { clave: string }).clave}/`));
  app.get('/vista/:clave/*', async (req, reply) => {
    const { clave, '*': resto } = req.params as { clave: string; '*': string };
    const base = dirVista(clave);
    if (!base) return reply.code(404).send('No existe.');
    reply.header('Set-Cookie', `rn_vista=${clave}; Path=/; SameSite=Lax`);
    return servirVista(reply, base, decodeURIComponent(resto || ''));
  });
  app.setNotFoundHandler(async (req, reply) => {
    const clave = /(?:^|;\s*)rn_vista=([^;]+)/.exec(req.headers.cookie ?? '')?.[1];
    const base = clave && req.method === 'GET' && !req.url.startsWith('/api/') ? dirVista(clave) : null;
    if (base) return servirVista(reply, base, decodeURIComponent(req.url.split('?')[0]));
    return reply.code(404).send({ error: 'No existe.' });
  });

  app.addHook('onClose', async () => { cola.detener(); });
  return { app, cola, rutas: r, esSimulado: () => simulado };
}
