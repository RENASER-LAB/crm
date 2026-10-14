import { z } from 'zod';
import { Slug, Url } from './comunes.ts';
import { EMBUDO_POR_DEFECTO, Embudo } from './embudo.ts';

export const Ponente = z.object({
  id: Slug,
  nombre: z.string().min(1),
  cargo: z.string().default(''),
  bio: z.string().default(''),
  /** Rutas relativas a la raíz del repositorio (marca/fotos/...). */
  fotos: z.array(z.string()).default([]),
  ia_autorizada: z.boolean().default(false),
});
export const Cifra = z.object({ valor: z.string().min(1), etiqueta: z.string().min(1), aprobada: z.boolean().default(false) });
export const Testimonio = z.object({
  nombre: z.string().min(1),
  texto: z.string().min(1),
  video_vimeo: Url.nullable().default(null),
  aprobado: z.boolean().default(false),
});
export const Pixel = z.object({ id: z.string().regex(/^\d{10,20}$/), nombre: z.string().default(''), por_defecto: z.boolean().default(false) });

export const Marca = z.object({
  ponentes: z.array(Ponente).min(1),
  cifras: z.array(Cifra).default([]),
  testimonios: z.array(Testimonio).default([]),
  pixels: z.array(Pixel).default([]),
  /** Las etapas del embudo de todos los eventos; un evento las puede cambiar (seguimiento.embudo). */
  embudo: Embudo.default(EMBUDO_POR_DEFECTO),
  whatsapp: z.object({ consultas: z.string().default(''), mensaje: z.string().default('') }).default({}),
  redes: z.object({ instagram: z.string().optional(), tiktok: z.string().optional(), youtube: z.string().optional(), facebook: z.string().optional() }).default({}),
  dominios_propios: z.array(z.string()).default(['escuelarenaser.com']),
  /** Si `url` es null, el kit genera la página privacidad/ con `texto`. */
  privacidad: z.object({ url: Url.nullable().default(null), texto: z.string().min(1), borrador: z.boolean().default(true) }),
}).superRefine((m, ctx) => {
  const ids = m.ponentes.map(p => p.id);
  if (new Set(ids).size !== ids.length) ctx.addIssue({ code: 'custom', message: 'Hay ponentes con el mismo id', path: ['ponentes'] });
  if (m.pixels.filter(p => p.por_defecto).length > 1) ctx.addIssue({ code: 'custom', message: 'Solo un Pixel puede ser el por defecto', path: ['pixels'] });
});

export type Marca = z.infer<typeof Marca>;
export type Ponente = z.infer<typeof Ponente>;

export const cifrasAprobadas = (m: Marca) => m.cifras.filter(c => c.aprobada);
export const testimoniosAprobados = (m: Marca) => m.testimonios.filter(t => t.aprobado);
export const pixelPorDefecto = (m: Marca) => (m.pixels.find(p => p.por_defecto) ?? m.pixels[0])?.id ?? null;
