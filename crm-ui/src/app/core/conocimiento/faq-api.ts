import { HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Api } from '../api/api';
import { apiAdminConocimientoFaqGet } from '../api/fn/operations/api-admin-conocimiento-faq-get';
import { apiAdminConocimientoFaqIdDelete } from '../api/fn/operations/api-admin-conocimiento-faq-id-delete';
import { apiAdminConocimientoFaqIdPut } from '../api/fn/operations/api-admin-conocimiento-faq-id-put';
import { apiAdminConocimientoFaqPost } from '../api/fn/operations/api-admin-conocimiento-faq-post';
import type { Faq } from '../api/models/faq';
import type { FaqNueva } from '../api/models/faq-nueva';

export type { Faq, FaqNueva };

/**
 * «Lo que el bot sabe en general» (spec 011, T027): preguntas frecuentes que no son de un evento. Se
 * guardan en el CRM (`/api/admin/conocimiento/faq`) y el CRM las publica al bot por su feed en un
 * minuto como mucho; aquí no se habla con el bot.
 */
@Injectable({ providedIn: 'root' })
export class FaqApi {
  private readonly api = inject(Api);

  /** Sin `marcaId`: las generales. Con él: solo el cerebro de esa marca (spec 038). */
  listar(marcaId?: string): Promise<Faq[]> {
    return this.api.invoke(apiAdminConocimientoFaqGet, marcaId ? { marcaId } : {}).then((r) => r ?? []);
  }

  /** `clave` es la Idempotency-Key: repetir con la misma y el mismo cuerpo no crea otra. */
  crear(cuerpo: FaqNueva, clave: string): Promise<Faq> {
    return this.api.invoke(apiAdminConocimientoFaqPost, { 'Idempotency-Key': clave, body: cuerpo });
  }

  /** Con la revisión que se vio: si otra persona guardó antes, 409 `revision_obsoleta`. */
  cambiar(id: string, cuerpo: FaqNueva, revisionVista: number): Promise<Faq> {
    return this.api.invoke(apiAdminConocimientoFaqIdPut, { id, body: { ...cuerpo, expectedRevision: revisionVista } });
  }

  retirar(id: string): Promise<void> {
    return this.api.invoke(apiAdminConocimientoFaqIdDelete, { id });
  }
}

// ------------------------------------------------------------------ reglas de la pantalla

export const LIMITES = { pregunta: 300, palabras: 100, palabra: 60, respuesta: 2000 } as const;

/** «Para quién» (spec 014): las de postulantes solo las usa el bot con quienes postularon por EX. */
export type Publico = NonNullable<FaqNueva['publico']>;

export const PUBLICOS: readonly { valor: Publico; etiqueta: string }[] = [
  { valor: 'GENERAL', etiqueta: 'Todos' },
  { valor: 'POSTULANTES', etiqueta: 'Postulantes de EX' },
];

/** Sin el campo (las que existían antes) es para todos. */
export function publicoDe(f: Pick<Faq, 'publico'>): Publico {
  return f.publico === 'POSTULANTES' ? 'POSTULANTES' : 'GENERAL';
}

/**
 * Lo que se escribe en «Cuándo responde» → la lista: separadas por comas, punto y coma o renglones,
 * sin espacios de más y sin repetir (sin distinguir mayúsculas). Lo mismo hace el CRM al guardar.
 */
export function palabrasDesde(texto: string): string[] {
  const unicas = new Map<string, string>();
  for (const trozo of texto.split(/[,;\n]+/)) {
    const limpia = trozo.trim().replace(/\s+/g, ' ');
    if (limpia && !unicas.has(limpia.toLowerCase())) unicas.set(limpia.toLowerCase(), limpia);
  }
  return [...unicas.values()];
}

export function textoDePalabras(palabras: readonly string[]): string {
  return palabras.join(', ');
}

export type CampoFaq = 'pregunta' | 'palabras' | 'respuesta' | 'publico';

/** Lo que salió mal al guardar, listo para mostrar junto a cada campo. */
export interface ErrorFaq {
  mensaje: string;
  campos: Partial<Record<CampoFaq, string>>;
  codigo: string | null;
  /** En un 409 `revision_obsoleta`: la pregunta como la dejó la otra persona. */
  actual: Faq | null;
  /** Sin respuesta o con el servidor caído: no se sabe si se guardó; se repite igual. */
  incierto: boolean;
}

export function leerErrorFaq(e: unknown): ErrorFaq {
  const vacio: ErrorFaq = { mensaje: 'No se pudo guardar. Vuelve a intentarlo.', campos: {}, codigo: null, actual: null, incierto: false };
  if (!(e instanceof HttpErrorResponse)) return vacio;
  const cuerpo = (e.error ?? {}) as { detail?: unknown; campos?: Record<string, unknown>; code?: unknown; actual?: Faq };
  if (e.status === 0 || e.status >= 500) {
    return { ...vacio, incierto: true, mensaje: 'No sabemos si se guardó. «Verificar» lo intenta otra vez sin repetirlo.' };
  }
  const campos: ErrorFaq['campos'] = {};
  for (const campo of ['pregunta', 'palabras', 'respuesta', 'publico'] as const) {
    const m = cuerpo.campos?.[campo];
    if (typeof m === 'string') campos[campo] = m;
  }
  const detalle = typeof cuerpo.detail === 'string' && cuerpo.detail.trim() ? cuerpo.detail : null;
  const codigo = typeof cuerpo.code === 'string' ? cuerpo.code : null;
  if (e.status === 422) return { ...vacio, campos, mensaje: detalle ?? 'Revisa lo marcado: no se guardó nada.' };
  if (e.status === 409 && codigo === 'marca_archivada') {
    return { ...vacio, codigo, mensaje: 'La marca está archivada: restáurala para agregar preguntas a su cerebro.' };
  }
  if (e.status === 404) return { ...vacio, codigo: 'no_existe', mensaje: 'Esa pregunta ya no existe. Recargamos la lista.' };
  if (e.status === 409) {
    return { ...vacio, codigo, actual: cuerpo.actual ?? null, mensaje: detalle ?? 'Otra persona la cambió. Recarga para ver sus cambios.' };
  }
  return { ...vacio, mensaje: detalle ?? vacio.mensaje };
}

export type TonoEstadoFaq = 'ok' | 'aviso' | 'neutro';

/** Lo que se lee junto a cada pregunta: si el bot ya la usa, la está aprendiendo o la dejó. */
export function estadoEnElBot(f: Pick<Faq, 'retirada' | 'elBotLaConoce'>): { texto: string; tono: TonoEstadoFaq } {
  if (f.retirada) {
    return f.elBotLaConoce
      ? { texto: 'Retirada · el bot ya no la usa', tono: 'neutro' }
      : { texto: 'Retirada · el bot la deja en un minuto', tono: 'aviso' };
  }
  return f.elBotLaConoce
    ? { texto: 'El bot ya la conoce', tono: 'ok' }
    : { texto: 'El bot la aprende en un minuto', tono: 'aviso' };
}
