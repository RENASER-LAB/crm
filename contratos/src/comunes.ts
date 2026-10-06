import { z } from 'zod';

/** Identificador en kebab-case: "alquimia-aqp-nov-2026". */
export const Slug = z.string().regex(/^[a-z0-9]+(?:-[a-z0-9]+)*$/, 'Usa minúsculas, números y guiones');
/** Identificador de pregunta: "nombre", "fuente_evento". */
export const IdPregunta = z.string().regex(/^[a-z][a-z0-9_]*$/, 'Usa minúsculas, números y guion bajo');
export const Fecha = z.string().regex(/^\d{4}-\d{2}-\d{2}$/, 'Formato AAAA-MM-DD');
export const Hora = z.string().regex(/^([01]\d|2[0-3]):[0-5]\d$/, 'Formato HH:MM');
export const Url = z.string().url();

/** Zona horaria de todos los eventos. */
export const ZONA = 'America/Lima';

/** Nombres que no puede usar una variante, porque son rutas del kit. */
export const RUTAS_RESERVADAS = ['registro', 'gracias', 'privacidad', '_astro', 'medios', '_datos'] as const;

/** Mayúsculas, sin tildes ni espacios sobrantes: para comparar la palabra de confirmación. */
export const normalizar = (s: string) => s.normalize('NFD').replace(/[̀-ͯ]/g, '').trim().replace(/\s+/g, ' ').toUpperCase();

/** "Alquimia para Crear Riqueza" + "2026-11-14" -> "alquimia-para-crear-riqueza-nov-2026" */
export function sugerirSlug(nombre: string, fecha?: string): string {
  const base = nombre.normalize('NFD').replace(/[̀-ͯ]/g, '').toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '').slice(0, 48).replace(/-$/, '');
  if (!fecha) return base || 'evento';
  const [a, m] = fecha.split('-');
  const mes = ['ene', 'feb', 'mar', 'abr', 'may', 'jun', 'jul', 'ago', 'sep', 'oct', 'nov', 'dic'][Number(m) - 1];
  return `${base || 'evento'}-${mes}-${a}`;
}
