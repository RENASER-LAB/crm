import { HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Api } from '../api/api';
import { apiBandejaSeguimientosGet } from '../api/fn/operations/api-bandeja-seguimientos-get';
import { apiBandejaSeguimientosIdPatch } from '../api/fn/operations/api-bandeja-seguimientos-id-patch';
import { apiBandejaSeguimientosPost } from '../api/fn/operations/api-bandeja-seguimientos-post';

/**
 * Seguimientos de una persona (spec 011, T021): lo que el equipo quedó en hacer con ella y para
 * cuándo. La autoridad es el bot (`/v1/seguimientos`); la consola habla con él por el proxy del CRM
 * (`/api/bandeja/seguimientos`), que pone la cuenta y el responsable. Aquí no se guarda copia.
 *
 * Las reglas se portaron de la bandeja aparte (`conversation-ui/src/app/seguimiento/reglas.ts`):
 * reflejan las del bot para no ofrecer botones que terminarían en 422; el bot sigue decidiendo.
 *
 * El responsable, como lo trata el proxy: en la respuesta, `responsable` es el id del bot y
 * `responsable_tipo` dice si es la consola (`CONSOLA`) u otra persona (`OTRA_PERSONA`). Al escribir,
 * `'CONSOLA'` asigna a la consola, `null` deja sin responsable, y al cerrar se repite el que ya tenía.
 * Asignar a otra persona no se puede desde la consola (422 `responsable_no_permitido`).
 */

export type EstadoSeguimiento = 'PENDIENTE' | 'ASIGNADA' | 'RESUELTA' | 'CANCELADA';

/** `Seguimiento` del bot, tal cual lo devuelve el proxy. */
export interface Seguimiento {
  id: string;
  source_operation_id: string;
  conversation_id: string;
  responsable: string | null;
  vencimiento: string;
  evidencia: string;
  estado: EstadoSeguimiento;
  revision: number;
  /** Lo agrega el proxy: quién lo tiene, sin exponer ids. */
  responsable_tipo?: 'CONSOLA' | 'OTRA_PERSONA' | null;
  /**
   * La persona en el CRM, si el proxy la encontró por el teléfono de la conversación (como en
   * `ConversacionBandeja`). Sin ella, Inicio no puede enlazar a la ficha.
   */
  contacto?: { id?: string; nombre?: string } | null;
}

export interface PaginaSeguimientos {
  items: Seguimiento[];
  next_cursor: string | null;
  /**
   * Con `?contacto=`: la conversación del bot de esa persona (el proxy la busca por su teléfono), o
   * `null` si todavía no le escribió. Con ella se programa un seguimiento desde la ficha.
   */
  conversation_id?: string | null;
}

/** `SeguimientoNuevo` del bot sin cuenta: el responsable solo puede ser la consola o nadie. */
export interface SeguimientoNuevo {
  source_operation_id: string;
  conversation_id: string;
  responsable: typeof CONSOLA | null;
  vencimiento: string;
  evidencia: string;
}

/** `SeguimientoCambio` del bot: siempre con la revisión que se vio. */
export interface CambioSeguimiento {
  expected_revision: number;
  responsable: string | null;
  estado: EstadoSeguimiento;
  vencimiento: string;
}

export interface FiltroSeguimientos {
  contacto?: string;
  conversacion?: string;
  /** `true` (lo de siempre): solo pendientes y asignados. */
  abiertos?: boolean;
  cursor?: string;
}

/** El operador «Consola del equipo», como lo nombra el proxy. */
export const CONSOLA = 'CONSOLA';

@Injectable({ providedIn: 'root' })
export class SeguimientosApi {
  private readonly api = inject(Api);

  listar(filtro: FiltroSeguimientos): Promise<PaginaSeguimientos> {
    return this.api
      .invoke(apiBandejaSeguimientosGet, filtro)
      .then((r) => normalizarPagina(r as Partial<PaginaSeguimientos>));
  }

  crear(cuerpo: SeguimientoNuevo, clave: string): Promise<Seguimiento> {
    return this.api.invoke(apiBandejaSeguimientosPost, { 'Idempotency-Key': clave, body: cuerpo }) as Promise<Seguimiento>;
  }

  cambiar(id: string, cuerpo: CambioSeguimiento, clave: string): Promise<Seguimiento> {
    return this.api.invoke(apiBandejaSeguimientosIdPatch, { id, 'Idempotency-Key': clave, body: cuerpo }) as Promise<Seguimiento>;
  }
}

function normalizarPagina(r: Partial<PaginaSeguimientos> | null | undefined): PaginaSeguimientos {
  const pagina: PaginaSeguimientos = { items: Array.isArray(r?.items) ? r.items : [], next_cursor: r?.next_cursor ?? null };
  if (r && 'conversation_id' in r) pagina.conversation_id = r.conversation_id ?? null;
  return pagina;
}

// ------------------------------------------------------------------ reglas (portadas de reglas.ts)

export type AccionSeguimiento = 'TOMAR' | 'SOLTAR' | 'HECHO' | 'CANCELAR' | 'CAMBIAR_FECHA';

/** Lo que se lee en cada botón. Verbo corto, como lo diría alguien del equipo. */
export const TEXTO_ACCION: Record<AccionSeguimiento, string> = {
  TOMAR: 'Lo atiendo yo',
  SOLTAR: 'Dejar sin responsable',
  HECHO: 'Marcar como hecho',
  CANCELAR: 'Cancelar',
  CAMBIAR_FECHA: 'Cambiar fecha',
};

/** El verbo en curso, al instante de pulsar (R13, regla 2). */
export const TEXTO_ACCION_EN_CURSO: Record<AccionSeguimiento, string> = {
  TOMAR: 'Asignando…',
  SOLTAR: 'Quitando…',
  HECHO: 'Guardando…',
  CANCELAR: 'Cancelando…',
  CAMBIAR_FECHA: 'Guardando fecha…',
};

/** Cerrar no se deshace: se confirma dentro de la página (R13, regla 13). */
export const PIDE_CONFIRMACION: ReadonlySet<AccionSeguimiento> = new Set(['HECHO', 'CANCELAR']);

export function estaAbierto(s: Seguimiento): boolean {
  return s.estado === 'PENDIENTE' || s.estado === 'ASIGNADA';
}

export function esDeLaConsola(s: Seguimiento): boolean {
  return s.responsable_tipo === 'CONSOLA' || s.responsable === CONSOLA;
}

/** Lo tiene alguien que no es la consola (un operador de la bandeja aparte). */
export function esDeOtraPersona(s: Seguimiento): boolean {
  return !!s.responsable && !esDeLaConsola(s);
}

/**
 * Acciones que el bot y el proxy aceptarían. Marcar como hecho solo si lo tiene la consola (el bot lo
 * exige); a lo que tiene otra persona no se le cambia la fecha (el proxy solo asigna a la consola).
 */
export function accionesDisponibles(s: Seguimiento): AccionSeguimiento[] {
  if (!estaAbierto(s)) return [];
  const acciones: AccionSeguimiento[] = [];
  if (!esDeLaConsola(s)) acciones.push('TOMAR');
  if (s.estado === 'ASIGNADA' && esDeLaConsola(s)) acciones.push('HECHO');
  if (s.estado === 'ASIGNADA') acciones.push('SOLTAR');
  if (!esDeOtraPersona(s)) acciones.push('CAMBIAR_FECHA');
  acciones.push('CANCELAR');
  return acciones;
}

/**
 * Cuerpo completo del cambio con la revisión vista. Al cerrar no cambian ni el responsable ni el
 * vencimiento: el bot exige que lleguen tal como estaban.
 */
export function construirCambio(s: Seguimiento, accion: AccionSeguimiento, vencimiento?: string): CambioSeguimiento {
  const base = { expected_revision: s.revision, responsable: s.responsable, vencimiento: s.vencimiento };
  switch (accion) {
    case 'TOMAR':
      return { ...base, estado: 'ASIGNADA', responsable: CONSOLA };
    case 'SOLTAR':
      return { ...base, estado: 'PENDIENTE', responsable: null };
    case 'HECHO':
      return { ...base, estado: 'RESUELTA' };
    case 'CANCELAR':
      return { ...base, estado: 'CANCELADA' };
    case 'CAMBIAR_FECHA':
      return { ...base, estado: s.estado, vencimiento: vencimiento ?? s.vencimiento };
  }
}

/** Vencido = abierto y con la fecha ya pasada. Lo resuelto o cancelado nunca está vencido. */
export function estaVencido(s: Seguimiento, ahora: number): boolean {
  return estaAbierto(s) && Date.parse(s.vencimiento) <= ahora;
}

/** Los vencidos, del más atrasado al más reciente. */
export function vencidos(items: readonly Seguimiento[], ahora: number): Seguimiento[] {
  return items
    .filter((s) => estaVencido(s, ahora))
    .sort((a, b) => Date.parse(a.vencimiento) - Date.parse(b.vencimiento) || a.id.localeCompare(b.id));
}

/** `datetime-local` (hora del navegador) → instante UTC; `null` si está vacío o no es futuro. */
export function instanteFuturo(local: string, ahora: number): string | null {
  if (!local) return null;
  const t = Date.parse(local);
  return Number.isNaN(t) || t <= ahora ? null : new Date(t).toISOString();
}

/** Valor para un `datetime-local` a partir de un instante, en la hora del navegador. */
export function aEntradaLocal(iso: string | Date): string {
  const d = typeof iso === 'string' ? new Date(iso) : iso;
  const dos = (n: number) => String(n).padStart(2, '0');
  return `${d.getFullYear()}-${dos(d.getMonth() + 1)}-${dos(d.getDate())}T${dos(d.getHours())}:${dos(d.getMinutes())}`;
}

/** Atajos de fecha para no pelear con el calendario: «Mañana a las 9» y «En una semana». */
export function mananaALas9(ahora: Date): string {
  const d = new Date(ahora);
  d.setDate(d.getDate() + 1);
  d.setHours(9, 0, 0, 0);
  return aEntradaLocal(d);
}

export function enUnaSemana(ahora: Date): string {
  const d = new Date(ahora);
  d.setDate(d.getDate() + 7);
  d.setHours(9, 0, 0, 0);
  return aEntradaLocal(d);
}

export const TEXTO_ESTADO: Record<EstadoSeguimiento, string> = {
  PENDIENTE: 'Sin responsable',
  ASIGNADA: 'Asignado',
  RESUELTA: 'Hecho',
  CANCELADA: 'Cancelado',
};

/** Quién lo atiende, sin mostrar ids: «Consola del equipo», «Otra persona» o «Sin responsable». */
export function responsableLegible(s: Seguimiento): string {
  if (!s.responsable) return 'Sin responsable';
  return esDeLaConsola(s) ? 'Consola del equipo' : 'Otra persona';
}

// ------------------------------------------------------------------ errores

/** Código estable del bot o del proxy (`{code, message}`); nunca el mensaje interno. */
export function codigoError(e: unknown): string | null {
  if (!(e instanceof HttpErrorResponse)) return null;
  const cuerpo: unknown = e.error;
  return cuerpo && typeof cuerpo === 'object' && 'code' in cuerpo && typeof cuerpo.code === 'string' ? cuerpo.code : null;
}

/**
 * Sin respuesta o con el bot caído: no se sabe si el cambio llegó. Se reintenta con la misma clave
 * y el mismo cuerpo («Verificar»), y el bot no lo duplica. El rechazo de la credencial (502
 * `bandeja_credencial`) no es incierto: el bot no hizo nada.
 */
export function esIncierto(e: unknown): boolean {
  if (!(e instanceof HttpErrorResponse)) return false;
  if (codigoError(e) === 'bandeja_credencial') return false;
  return e.status === 0 || e.status >= 500;
}

/** El mensaje para la persona, en llano. */
export function errorSeguimiento(e: unknown): string {
  switch (codigoError(e)) {
    case 'revision_obsoleta':
      return 'Otra persona cambió este seguimiento. Ya ves cómo quedó; revísalo antes de volver a intentarlo.';
    case 'seguimiento_cerrado':
      return 'Este seguimiento ya estaba hecho o cancelado.';
    case 'idempotencia_conflicto':
      return 'Esa solicitud ya se usó con otros datos. Vuelve a intentarlo.';
    case 'sujeto_suprimido':
      return 'Esta persona pidió no recibir más mensajes: no se le programa un seguimiento.';
    case 'vencimiento_invalido':
      return 'Elige una fecha que todavía no haya pasado.';
    case 'responsable_no_habilitado':
      return 'La consola del equipo no puede atender seguimientos de este número.';
    case 'responsable_ajeno':
      return 'Solo quien lo tiene asignado puede marcarlo como hecho. Primero pulsa «Lo atiendo yo».';
    case 'transicion_invalida':
      return 'Primero alguien tiene que tomar el seguimiento.';
    case 'seguimiento_no_disponible':
      return 'Ese seguimiento ya no existe.';
    case 'responsable_no_permitido':
      return 'Desde la consola, un seguimiento queda sin responsable o a cargo de la consola.';
    case 'bandeja_credencial':
      return 'El bot no aceptó la clave del CRM. Avísale a quien administra el sistema.';
    case 'bandeja_no_disponible':
      return 'Sin conexión con el bot. Lo que ves puede no estar al día; vuelve a intentarlo en un momento.';
  }
  if (e instanceof HttpErrorResponse) {
    const mensaje = (e.error as { message?: unknown } | null)?.message;
    if (typeof mensaje === 'string' && mensaje.trim()) return mensaje;
    if (e.status === 0) return 'No hay conexión con el servidor.';
    if (e.status === 404) return 'Esa conversación o ese seguimiento ya no está.';
    if (e.status >= 500) return 'Sin conexión con el bot. Vuelve a intentarlo en un momento.';
  }
  return 'No se pudo completar. Vuelve a intentarlo.';
}
