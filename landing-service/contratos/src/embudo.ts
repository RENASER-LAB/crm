import { z } from 'zod';

/*
 * Etapas del embudo: hasta dónde llega cada persona en la landing (KIT.md, «Etapas del embudo»).
 * Cada etapa es un nombre y lo que la dispara. Los disparadores son de los componentes del kit y de las
 * secciones (data-seccion), no de un diseño en particular: la landing puede cambiar y las etapas siguen.
 * Al Pixel van como evento personalizado "Etapa_<prefijo>_<Nombre>" (Etapa_Sistema_Alto_Vio_Precios).
 */

export const MAX_ETAPAS = 7;
/** Meta corta los nombres de eventos personalizados en 50 caracteres. */
export const MAX_NOMBRE_EVENTO = 50;

/**
 * - `entro`: abrió la landing, una variante o el cuestionario.
 * - `seccion:<id>`: vio la sección `data-seccion="<id>"` (estuvo un segundo en el centro de la pantalla).
 * - `bajo:25|50|75|100`: bajó ese porcentaje de la landing.
 * - `clic:registro|whatsapp|pago`: tocó el botón de registro (o una entrada que lleva al registro), de
 *   WhatsApp o de pago.
 * - `formulario`: escribió o eligió algo en el formulario.
 * - `paso:<n>`: terminó el paso n del cuestionario (1 a 99).
 * - `registro`: terminó el registro. `califico`: y calificó.
 */
const DISPARADOR = /^(entro|formulario|registro|califico|clic:(registro|whatsapp|pago)|bajo:(25|50|75|100)|seccion:[a-z0-9_-]+|paso:[1-9][0-9]?)$/;
export const Disparador = z.string().regex(DISPARADOR, 'Disparador de etapa no válido');

/** "Vio los precios" → "Vio_Los_Precios" (sin tildes, para el nombre del evento en Meta). */
export const claveEtapa = (nombre: string) => nombre.normalize('NFD').replace(/[\u0300-\u036f]/g, '')
  .replace(/[^A-Za-z0-9]+/g, ' ').trim().split(' ').filter(Boolean)
  .map(p => p[0]!.toUpperCase() + p.slice(1)).join('_');

export const EtapaEmbudo = z.object({
  nombre: z.string().trim().min(1).max(40).refine(n => claveEtapa(n).length > 0, 'El nombre necesita letras o números'),
  disparador: Disparador,
});

export const Embudo = z.array(EtapaEmbudo).max(MAX_ETAPAS, `Hasta ${MAX_ETAPAS} etapas`).superRefine((etapas, ctx) => {
  const claves = etapas.map(e => claveEtapa(e.nombre));
  if (new Set(claves).size !== claves.length) ctx.addIssue({ code: 'custom', message: 'Hay etapas con el mismo nombre' });
  const disparadores = etapas.map(e => e.disparador);
  if (new Set(disparadores).size !== disparadores.length) ctx.addIssue({ code: 'custom', message: 'Hay etapas con el mismo disparador' });
});

export type EtapaEmbudo = z.infer<typeof EtapaEmbudo>;
export type Embudo = z.infer<typeof Embudo>;

/** El de la marca si no se cambió: sirve para casi cualquier landing. */
export const EMBUDO_POR_DEFECTO: Embudo = [
  { nombre: 'Entró', disparador: 'entro' },
  { nombre: 'Vio ponentes', disparador: 'seccion:ponentes' },
  { nombre: 'Vio precios', disparador: 'seccion:planes' },
  { nombre: 'Empezó formulario', disparador: 'formulario' },
  { nombre: 'Se registró', disparador: 'registro' },
  { nombre: 'Tocó pagar', disparador: 'clic:pago' },
];

/** "Etapa_Sistema_Alto_Vio_Precios" (sin prefijo: "Etapa_Vio_Precios"). */
export const eventoDeEtapa = (prefijo: string | null, nombre: string) => ['Etapa', prefijo, claveEtapa(nombre)].filter(Boolean).join('_');

export interface EtapaResuelta extends EtapaEmbudo { orden: number; evento: string }

/** Las etapas de un evento (las suyas o las de la marca), en orden y con el nombre que va al Pixel. */
export function resolverEmbudo(propio: Embudo | null, deMarca: Embudo, prefijo: string | null): EtapaResuelta[] {
  return (propio ?? deMarca).map((e, i) => ({ ...e, orden: i + 1, evento: eventoDeEtapa(prefijo, e.nombre) }));
}
