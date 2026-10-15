import { HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Api } from '../api/api';
import { apiAdminCampanasCampanaIdGrupoWhatsappGet } from '../api/fn/operations/api-admin-campanas-campana-id-grupo-whatsapp-get';
import { apiAdminCampanasCampanaIdGrupoWhatsappPut } from '../api/fn/operations/api-admin-campanas-campana-id-grupo-whatsapp-put';
import { apiAdminEventosEventoIdGrupoWhatsappGet } from '../api/fn/operations/api-admin-eventos-evento-id-grupo-whatsapp-get';
import { apiAdminEventosEventoIdGrupoWhatsappPut } from '../api/fn/operations/api-admin-eventos-evento-id-grupo-whatsapp-put';
import { apiAdminGruposWhatsappGet } from '../api/fn/operations/api-admin-grupos-whatsapp-get';
import { apiAdminGruposWhatsappIdDelete } from '../api/fn/operations/api-admin-grupos-whatsapp-id-delete';
import { apiAdminGruposWhatsappIdPut } from '../api/fn/operations/api-admin-grupos-whatsapp-id-put';
import { apiAdminGruposWhatsappPost } from '../api/fn/operations/api-admin-grupos-whatsapp-post';
import type { AsignacionGrupo } from '../api/models/asignacion-grupo';
import type { GrupoNuevo } from '../api/models/grupo-nuevo';
import type { GrupoWhatsapp } from '../api/models/grupo-whatsapp';

export type { AsignacionGrupo, GrupoNuevo, GrupoWhatsapp };

/**
 * Los grupos de WhatsApp por zona (spec 013): la lista de Ajustes y el grupo de una campaña o de un evento.
 * Se guardan en el CRM (`/api/admin/grupos-whatsapp`) y el CRM los publica al bot por su feed en un minuto
 * como mucho; aquí no se habla con el bot.
 */
@Injectable({ providedIn: 'root' })
export class GruposApi {
  private readonly api = inject(Api);

  listar(): Promise<GrupoWhatsapp[]> {
    return this.api.invoke(apiAdminGruposWhatsappGet).then((r) => r ?? []);
  }

  /** `clave` es la Idempotency-Key: repetir con la misma y el mismo cuerpo no crea otro. */
  crear(cuerpo: GrupoNuevo, clave: string): Promise<GrupoWhatsapp> {
    return this.api.invoke(apiAdminGruposWhatsappPost, { 'Idempotency-Key': clave, body: cuerpo });
  }

  /** Con la revisión que se vio: si otra persona guardó antes, 409 `revision_obsoleta`. */
  cambiar(id: string, cuerpo: GrupoNuevo, revisionVista: number, activo?: boolean): Promise<GrupoWhatsapp> {
    return this.api.invoke(apiAdminGruposWhatsappIdPut, { id, body: { ...cuerpo, activo, expectedRevision: revisionVista } });
  }

  /** Sin uso se borra; si una campaña o un evento lo tiene, se desactiva. */
  async quitar(id: string): Promise<'BORRADO' | 'DESACTIVADO'> {
    const r = await this.api.invoke(apiAdminGruposWhatsappIdDelete, { id });
    return r.resultado;
  }

  deCampana(id: string): Promise<AsignacionGrupo> {
    return this.api.invoke(apiAdminCampanasCampanaIdGrupoWhatsappGet, { campanaId: id });
  }

  asignarACampana(id: string, grupoId: string | null): Promise<AsignacionGrupo> {
    return this.api.invoke(apiAdminCampanasCampanaIdGrupoWhatsappPut, { campanaId: id, body: { grupoWhatsappId: grupoId } });
  }

  deEvento(id: string): Promise<AsignacionGrupo> {
    return this.api.invoke(apiAdminEventosEventoIdGrupoWhatsappGet, { eventoId: id });
  }

  asignarAEvento(id: string, grupoId: string | null): Promise<AsignacionGrupo> {
    return this.api.invoke(apiAdminEventosEventoIdGrupoWhatsappPut, { eventoId: id, body: { grupoWhatsappId: grupoId } });
  }
}

// ------------------------------------------------------------------ reglas de la pantalla

export const LIMITES = { nombre: 80, enlace: 200, ciudades: 50, ciudad: 60 } as const;

/**
 * Lo que se escribe en «Ciudades que cubre» → la lista: separadas por comas, punto y coma o renglones, sin
 * espacios de más y sin repetir (sin distinguir mayúsculas ni tildes). Lo mismo hace el CRM al guardar.
 */
export function ciudadesDesde(texto: string): string[] {
  const unicas = new Map<string, string>();
  for (const trozo of texto.split(/[,;\n]+/)) {
    const limpia = trozo.trim().replace(/\s+/g, ' ');
    const clave = normalizar(limpia);
    if (clave && !unicas.has(clave)) unicas.set(clave, limpia);
  }
  return [...unicas.values()];
}

export function textoDeCiudades(ciudades: readonly string[]): string {
  return ciudades.join(', ');
}

/** Sin tildes, en minúsculas y con un espacio: igual que en el CRM y en el bot. */
export function normalizar(texto: string): string {
  return texto
    .normalize('NFD')
    .replace(/\p{M}+/gu, '')
    .toLowerCase()
    .replace(/[^\p{L}\p{N}]+/gu, ' ')
    .trim();
}

export type CampoGrupo = 'nombre' | 'enlace' | 'ciudades' | 'fueraDelPeru' | 'grupoWhatsappId';

/** Lo que salió mal al guardar, listo para mostrar junto a cada campo. */
export interface ErrorGrupo {
  mensaje: string;
  campos: Partial<Record<CampoGrupo, string>>;
  codigo: string | null;
  /** En un 409 `revision_obsoleta`: el grupo como lo dejó la otra persona. */
  actual: GrupoWhatsapp | null;
  /** Sin respuesta o con el servidor caído: no se sabe si se guardó; se repite igual. */
  incierto: boolean;
}

export function leerErrorGrupo(e: unknown): ErrorGrupo {
  const vacio: ErrorGrupo = { mensaje: 'No se pudo guardar. Vuelve a intentarlo.', campos: {}, codigo: null, actual: null, incierto: false };
  if (!(e instanceof HttpErrorResponse)) return vacio;
  const cuerpo = (e.error ?? {}) as { detail?: unknown; campos?: Record<string, unknown>; code?: unknown; actual?: GrupoWhatsapp };
  if (e.status === 0 || e.status >= 500) {
    return { ...vacio, incierto: true, mensaje: 'No sabemos si se guardó. «Verificar» lo intenta otra vez sin repetirlo.' };
  }
  const campos: ErrorGrupo['campos'] = {};
  for (const campo of ['nombre', 'enlace', 'ciudades', 'fueraDelPeru', 'grupoWhatsappId'] as const) {
    const m = cuerpo.campos?.[campo];
    if (typeof m === 'string') campos[campo] = m;
  }
  const detalle = typeof cuerpo.detail === 'string' && cuerpo.detail.trim() ? cuerpo.detail : null;
  const codigo = typeof cuerpo.code === 'string' ? cuerpo.code : null;
  if (e.status === 422) return { ...vacio, campos, mensaje: detalle ?? 'Revisa lo marcado: no se guardó nada.' };
  if (e.status === 404) return { ...vacio, codigo: 'no_existe', mensaje: 'Ese grupo ya no existe. Recargamos la lista.' };
  if (e.status === 409) {
    return { ...vacio, codigo, actual: cuerpo.actual ?? null, mensaje: detalle ?? 'Otra persona lo cambió. Recarga para ver sus cambios.' };
  }
  return { ...vacio, mensaje: detalle ?? vacio.mensaje };
}

/** Lo que se lee junto a cada grupo: a quiénes les toca. */
export function resumen(g: Pick<GrupoWhatsapp, 'ciudades' | 'fueraDelPeru'>): string {
  if (g.fueraDelPeru) return g.ciudades?.length ? `Fuera del Perú · ${g.ciudades.join(', ')}` : 'Fuera del Perú';
  return g.ciudades?.length ? `Ciudades: ${g.ciudades.join(', ')}` : 'Sin ciudades: solo por campaña o evento';
}

/** Dónde se usa, en llano. */
export function usoEnLlano(g: Pick<GrupoWhatsapp, 'enUso'>): string {
  const { campanas, eventos } = g.enUso;
  const partes: string[] = [];
  if (campanas) partes.push(campanas === 1 ? '1 campaña' : `${campanas} campañas`);
  if (eventos) partes.push(eventos === 1 ? '1 evento' : `${eventos} eventos`);
  return partes.length ? `Lo usan ${partes.join(' y ')}` : 'Nadie lo usa todavía';
}
