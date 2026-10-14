import { z } from 'zod';
import { IdPregunta, normalizar } from './comunes.ts';

export const TIPOS_PREGUNTA = ['nombre', 'email', 'whatsapp', 'texto_corto', 'texto_largo', 'opcion_unica', 'opcion_multiple', 'sesion', 'consentimiento', 'palabra_clave'] as const;
export const TipoPregunta = z.enum(TIPOS_PREGUNTA);

export const Opcion = z.object({
  texto: z.string().min(1),
  /** Quien la elige no pasa el filtro (solo cuenta si registro.filtro es true). */
  descalifica: z.boolean().default(false),
  puntos: z.number().int().default(0),
});

export const Pregunta = z.object({
  id: IdPregunta,
  tipo: TipoPregunta,
  etiqueta: z.string().min(1),
  requerida: z.boolean().default(true),
  ayuda: z.string().optional(),
  placeholder: z.string().optional(),
  opciones: z.array(Opcion).optional(),
  /** Solo palabra_clave: la palabra exacta (se compara sin tildes ni mayúsculas). */
  palabra: z.string().optional(),
}).superRefine((p, ctx) => {
  if ((p.tipo === 'opcion_unica' || p.tipo === 'opcion_multiple') && (p.opciones?.length ?? 0) < 2)
    ctx.addIssue({ code: 'custom', message: `"${p.etiqueta}" necesita al menos 2 opciones`, path: ['opciones'] });
  if (p.tipo === 'palabra_clave' && !p.palabra?.trim())
    ctx.addIssue({ code: 'custom', message: `"${p.etiqueta}" necesita la palabra de confirmación`, path: ['palabra'] });
});

export const Paso = z.object({ titulo: z.string().min(1), preguntas: z.array(Pregunta).min(1) });

export const Cuestionario = z.object({
  version: z.number().int().positive().default(1),
  titulo: z.string().min(1),
  intro: z.object({ etiqueta: z.string().default(''), texto: z.string().default('') }).optional(),
  pasos: z.array(Paso).min(1),
  puntaje_minimo: z.number().int().nullable().default(null),
  /** El motor agrega solo, al final del último paso, la casilla de política de privacidad. */
  consentimiento_datos: z.boolean().default(true),
}).superRefine((c, ctx) => {
  const tipos1 = c.pasos[0]?.preguntas.map(p => p.tipo) ?? [];
  if (!tipos1.includes('nombre') || !tipos1.includes('whatsapp'))
    ctx.addIssue({ code: 'custom', message: 'El paso 1 debe pedir el nombre y el WhatsApp', path: ['pasos', 0] });
  const ids = c.pasos.flatMap(p => p.preguntas.map(q => q.id));
  const rep = ids.find((id, i) => ids.indexOf(id) !== i);
  if (rep) ctx.addIssue({ code: 'custom', message: `El id de pregunta "${rep}" está repetido`, path: ['pasos'] });
});

export type Cuestionario = z.infer<typeof Cuestionario>;
export type Pregunta = z.infer<typeof Pregunta>;

/** Respuesta: texto (una opción, texto, email…), lista (varias opciones) o booleano (consentimiento). */
export type Respuesta = string | string[] | boolean;
export type Respuestas = Record<string, Respuesta>;

/** Cuestionario de un paso que usa el modo `corto`. */
export function cuestionarioCorto(variasSesiones: boolean): Cuestionario {
  return Cuestionario.parse({
    titulo: 'Reserva tu lugar',
    pasos: [{ titulo: 'Tus datos', preguntas: [
      { id: 'nombre', tipo: 'nombre', etiqueta: 'Nombre completo' },
      { id: 'telefono', tipo: 'whatsapp', etiqueta: 'Tu número de WhatsApp' },
      ...(variasSesiones ? [{ id: 'sesion', tipo: 'sesion', etiqueta: '¿A qué fecha vienes?' }] : []),
    ] }],
  });
}

export interface Calificacion { calificado: boolean; puntaje: number; descalificado_por: string | null }

/**
 * Calificado = ninguna opción elegida con `descalifica` y puntaje >= puntaje_minimo.
 * Con `filtro` en false (o en modo corto) todo registro completo califica.
 */
export function calificar(c: Cuestionario, r: Respuestas, filtro: boolean): Calificacion {
  let puntaje = 0, descalificado_por: string | null = null;
  for (const q of c.pasos.flatMap(p => p.preguntas)) {
    if (!q.opciones) continue;
    const elegidas = ([] as string[]).concat((r[q.id] as string | string[] | undefined) ?? []);
    for (const o of q.opciones) if (elegidas.includes(o.texto)) {
      puntaje += o.puntos;
      if (o.descalifica && !descalificado_por) descalificado_por = q.id;
    }
  }
  if (!filtro) return { calificado: true, puntaje, descalificado_por: null };
  const minimo = c.puntaje_minimo;
  return { calificado: !descalificado_por && (minimo == null || puntaje >= minimo), puntaje, descalificado_por };
}

/** Error de validación de una pregunta, en palabras simples, o null. */
export function validarRespuesta(q: Pregunta, v: Respuesta | undefined): string | null {
  const vacio = v == null || v === '' || v === false || (Array.isArray(v) && v.length === 0);
  if (vacio) return q.requerida ? 'Este dato es obligatorio.' : null;
  if (q.tipo === 'email' && !/^[^\s@]+@[^\s@]+\.[^\s@]+$/.test(String(v))) return 'Revisa el correo: falta algo.';
  if (q.tipo === 'whatsapp' && String(v).replace(/\D/g, '').replace(/^51/, '').length !== 9) return 'El WhatsApp debe tener 9 dígitos.';
  if (q.tipo === 'palabra_clave' && normalizar(String(v)) !== normalizar(q.palabra ?? '')) return `Escribe exactamente: ${q.palabra}`;
  return null;
}

/** "987 654 321" -> "51987654321" */
export const telefonoE164 = (v: string) => { const d = v.replace(/\D/g, ''); return d.startsWith('51') && d.length === 11 ? d : `51${d.slice(-9)}`; };
