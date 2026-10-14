import { z } from 'zod';
import { Slug, Url } from './comunes.ts';
import { Acceso, Gracias, Plan, Registro, Seguimiento, Sesion, Evento, finDeSesion } from './evento.ts';
import { Cuestionario } from './cuestionario.ts';
import { cifrasAprobadas, testimoniosAprobados, type Marca } from './marca.ts';

export const SECCIONES = ['portada', 'problema', 'para_quien', 'metodo', 'ponentes', 'galeria', 'video', 'cifras', 'testimonios', 'planes', 'ubicacion', 'preguntas', 'registro', 'whatsapp_flotante', 'cuenta_regresiva'] as const;
export type SeccionId = typeof SECCIONES[number];
export const SECCIONES_OBLIGATORIAS: SeccionId[] = ['portada', 'registro'];
export const SECCIONES_CORTA: SeccionId[] = ['portada', 'para_quien', 'galeria', 'registro'];

/**
 * Una referencia: "inspiracion" (se toma el estilo, como siempre) o "modelo" (molde: la página se
 * parece a esta y solo cambia el contenido). Un string suelto es una referencia de inspiración.
 */
export const MODOS_REFERENCIA = ['inspiracion', 'modelo'] as const;
export const Referencia = z.union([
  Url.transform(url => ({ url, modo: 'inspiracion' as const })),
  z.object({ url: Url, modo: z.enum(MODOS_REFERENCIA).default('inspiracion') }),
]);
export type Referencia = z.infer<typeof Referencia>;
export const Referencias = z.array(Referencia).default([]).superRefine((refs, ctx) => {
  if (refs.filter(r => r.modo === 'modelo').length > 1)
    ctx.addIssue({ code: 'custom', message: 'Solo una referencia puede ser "Que se parezca a esta" (modelo)' });
  const urls = refs.map(r => r.url);
  const rep = urls.find((u, i) => urls.indexOf(u) !== i);
  if (rep) ctx.addIssue({ code: 'custom', message: `La referencia ${rep} está repetida` });
});
/** La referencia que hace de molde, o null. */
export const referenciaModelo = (refs: Referencia[]) => refs.find(r => r.modo === 'modelo') ?? null;

export const Brief = z.object({
  evento: Slug,
  campana: z.string().min(1),
  seo: z.object({ titulo: z.string(), descripcion: z.string(), imagen: z.string().nullable() }).partial().optional(),
  sesiones: z.array(Sesion).min(1),
  acceso: Acceso,
  ponentes: z.array(Slug).min(1),
  indicaciones: z.string().default(''),
  variantes: z.array(Slug).min(1).default(['landing']),
  secciones: z.array(z.enum(SECCIONES)).default([...SECCIONES]),
  planes: z.array(Plan).default([]),
  registro: Registro.extend({
    /** Ruta a una plantilla (marca/cuestionarios/x.json) o el cuestionario completo. Solo en modo cuestionario. */
    cuestionario: z.union([z.string(), Cuestionario]).optional(),
  }),
  gracias: Gracias.default({}),
  medios: z.object({
    ponentes: z.record(z.array(z.string())).default({}),
    grupales: z.array(z.string()).default([]),
    videos: z.array(z.string()).default([]),
    videos_vimeo: z.array(Url).default([]),
    ia: z.array(z.string()).default([]),
  }).default({}),
  referencias: Referencias,
  seguimiento: Seguimiento.default({}),
});
export type Brief = z.infer<typeof Brief>;

/** Errores que bloquean (fecha pasada, cuestionario faltante…). */
export function erroresBrief(b: Brief, ahora = Date.now()): string[] {
  const e: string[] = [];
  b.sesiones.forEach(s => { if (finDeSesion(s) < ahora) e.push(`La sesión "${s.id}" (${s.fecha}) ya pasó`); });
  if (b.variantes[0] !== 'landing') e.push('La primera variante debe ser "landing"');
  if (b.registro.modo === 'cuestionario' && !b.registro.cuestionario) e.push('Falta el cuestionario (una plantilla o el cuestionario completo)');
  return e;
}

/**
 * Secciones que sí pueden salir, y avisos de las que se quitaron por falta de datos.
 * `medios` cuenta lo que realmente hay después de preparar los archivos.
 */
export function seccionesPosibles(b: Brief, m: Marca): { secciones: SeccionId[]; avisos: string[] } {
  const avisos: string[] = [];
  const pedidas = new Set<SeccionId>([...b.secciones, ...SECCIONES_OBLIGATORIAS]);
  const quitar = (s: SeccionId, motivo: string) => { if (pedidas.delete(s)) avisos.push(`Quitamos "${s}": ${motivo}.`); };
  if (!cifrasAprobadas(m).length) quitar('cifras', 'no hay cifras aprobadas en la marca');
  if (!testimoniosAprobados(m).length) quitar('testimonios', 'no hay testimonios aprobados en la marca');
  if (!b.planes.length) quitar('planes', 'no hay entradas cargadas');
  if (b.medios.grupales.length < 3 && !b.medios.videos.length && !b.medios.videos_vimeo.length) quitar('galeria', 'hacen falta al menos 3 fotos del público o un video');
  if (!b.medios.videos.length && !b.medios.videos_vimeo.length) quitar('video', 'no hay video propio ni de Vimeo');
  const sinFoto = b.ponentes.filter(id => !(b.medios.ponentes[id]?.length) && !(m.ponentes.find(p => p.id === id)?.fotos.length));
  if (sinFoto.length === b.ponentes.length) quitar('ponentes', 'no hay fotos de los ponentes');
  return { secciones: SECCIONES.filter(s => pedidas.has(s)), avisos };
}

/** evento.json a partir del brief. Lo escribe el código, nunca la IA. */
export function eventoDesdeBrief(b: Brief): Evento {
  return Evento.parse({
    evento: b.evento,
    campana: b.campana,
    seo: { titulo: b.seo?.titulo || b.campana, descripcion: b.seo?.descripcion || `${b.campana} · ${b.sesiones.map(s => s.ciudad).join(', ')}`, imagen: b.seo?.imagen ?? null },
    sesiones: b.sesiones, acceso: b.acceso, ponentes: b.ponentes, planes: b.planes,
    registro: { modo: b.registro.modo, filtro: b.registro.filtro },
    gracias: b.gracias, seguimiento: b.seguimiento, variantes: b.variantes,
  });
}
