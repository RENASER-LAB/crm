import { z } from 'zod';
import { Slug } from './comunes.ts';

/** Cuerpo que el motor manda por POST (JSON) a PUBLIC_REGISTRO_URL. Ver sitio/src/kit/CONTRATO-REGISTRO.md. */
export const EnvioRegistro = z.object({
  registro_id: z.string().uuid(),
  evento: Slug,
  /** "landing", el nombre de la variante o "registro". */
  pagina: z.string().min(1),
  version_cuestionario: z.number().int().positive(),
  paso: z.number().int().min(1),
  completo: z.boolean(),
  /** null mientras no está completo. */
  calificado: z.boolean().nullable(),
  puntaje: z.number().int().nullable(),
  respuestas: z.record(z.union([z.string(), z.array(z.string()), z.boolean()])),
  utm: z.object({ source: z.string(), medium: z.string(), campaign: z.string(), content: z.string(), term: z.string() }).partial(),
  fbclid: z.string().nullable(),
  fbp: z.string().nullable(),
  fbc: z.string().nullable(),
  /** Los mismos eventID que el Pixel usó en el navegador, para que una futura Conversions API deduplique. */
  event_ids: z.object({ lead: z.string().uuid().optional(), complete_registration: z.string().uuid().optional() }),
  enviado_en: z.string().datetime(),
});
export type EnvioRegistro = z.infer<typeof EnvioRegistro>;
