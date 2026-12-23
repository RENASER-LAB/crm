import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Api } from '../api/api';
import { apiBandejaConversacionesGet } from '../api/fn/operations/api-bandeja-conversaciones-get';
import { apiBandejaConversacionesIdAtencionPost } from '../api/fn/operations/api-bandeja-conversaciones-id-atencion-post';
import { apiBandejaConversacionesIdMarcasPatch } from '../api/fn/operations/api-bandeja-conversaciones-id-marcas-patch';
import { apiBandejaConversacionesIdMensajesGet } from '../api/fn/operations/api-bandeja-conversaciones-id-mensajes-get';
import { apiBandejaConversacionesIdMensajesPost } from '../api/fn/operations/api-bandeja-conversaciones-id-mensajes-post';
import { apiBandejaEstadoGet } from '../api/fn/operations/api-bandeja-estado-get';
import { apiBandejaPendientesGet } from '../api/fn/operations/api-bandeja-pendientes-get';
import { apiBandejaPlantillasGet } from '../api/fn/operations/api-bandeja-plantillas-get';
import { apiBandejaCuentasDeRedesGet } from '../api/fn/operations/api-bandeja-cuentas-de-redes-get';
import type { CambioMarcasBandeja } from '../api/models/cambio-marcas-bandeja';
import type { MarcasBandeja } from '../api/models/marcas-bandeja';
import type { ConversacionBandeja } from '../api/models/conversacion-bandeja';
import type { CuentaDeRed } from '../api/models/cuenta-de-red';
import type { EstadoBandeja } from '../api/models/estado-bandeja';
import type { PaginaBandeja } from '../api/models/pagina-bandeja';
import type { PendientesBandeja } from '../api/models/pendientes-bandeja';
import { nuevoId } from '../../shared/id';
import { nombreDeDescarga } from '../../shared/descarga';
import { firstValueFrom } from 'rxjs';

/**
 * Cliente de la bandeja del bot nuevo dentro de la consola (spec 011, research R2).
 *
 * La consola no habla con el bot: habla con el CRM (`/api/bandeja/**`), que llama al bot con su
 * credencial de servicio en nombre de «Consola del equipo». Por eso aquí no hay segundo inicio de
 * sesión, ni CSRF, ni `account_id`: el CRM pone la cuenta y el responsable.
 *
 * Tres reglas portadas de la bandeja aparte, ya retirada (`api.ts` y `app.ts`):
 * - Toda escritura lleva `Idempotency-Key` (UUIDv7). Se arma una vez con `prepararAtencion` o
 *   `prepararEnvio` y, si la respuesta se pierde, el reintento manda **la misma clave y el mismo
 *   cuerpo**: el bot devuelve lo que ya hizo en vez de tomar o enviar dos veces.
 * - Una respuesta tardía de una consulta vieja no pisa la nueva: `listar` y `mensajes` devuelven
 *   `null` si mientras tanto salió otra consulta del mismo tipo.
 * - Un bot caído o una credencial vencida vuelven como 503/502, nunca 401: la consola avisa en
 *   llano y la sesión del panel sigue abierta.
 */

/**
 * Lo que el CRM agrega a cada conversación con varios números de WhatsApp (spec 025): a qué número llegó
 * (`cuentaId`, `numeroVisible`) y, si el dueño del número le escribió desde su celular, hasta cuándo el bot
 * no contesta (`celular_hasta`). Todo opcional: un CRM sin la spec no lo manda.
 */
export interface DatosDeNumero {
  cuentaId?: string | null;
  numeroVisible?: string | null;
  celular_hasta?: string | null;
}
/** El pase a humano que el bot adelanta en la lista (spec 042): con el motivo basta para el chip; el resumen se pide al abrir. */
export interface PaseEnLista {
  motivo: string;
  motivo_texto?: string | null;
}
export type ConversacionBandejaApi = Omit<ConversacionBandeja, 'ultimo_mensaje'> &
  DatosDeNumero & { pase?: PaseEnLista | null; ultimo_mensaje?: MensajeBandeja | null };
export type EstadoConversacion = ConversacionBandeja['state'];
export type AccionAtencion = 'TOMAR' | 'DEVOLVER' | 'CERRAR';

/** `MensajeListado` del bot, tal cual. */
export interface MensajeBandeja {
  message_id: string;
  sequence: number;
  direction: 'ENTRANTE' | 'SALIENTE';
  content: Record<string, unknown>;
  occurred_at: string;
  source: string;
  /** Lo que hizo el despachador con un envío: PENDIENTE, DESPACHANDO, ACEPTADO, RECHAZADO, INCIERTO. */
  execution?: string | null;
  /** Lo que dijo WhatsApp después: sent, delivered, read, failed. */
  delivery?: string | null;
  /** Desde cuándo no se sabe si llegó un envío del equipo que detiene el chat (spec 053). Nulo si no lo detiene; un bot anterior no lo manda. */
  dudoso_desde?: string | null;
  /** Lo escribió el dueño del número desde su celular (eco), no el bot ni la consola. */
  eco?: boolean;
  /** Si es una plantilla, lo que leyó la persona (spec 049). Lo agrega el CRM; sin texto guardado, no viene. */
  plantilla?: { texto: string; botones: string[]; cabecera?: string | null } | null;
}

export type CambioMarcas = CambioMarcasBandeja;
/** Una página de la lista, con cada conversación como la manda el CRM. */
export type PaginaDeChats = Omit<PaginaBandeja, 'items'> & { items: ConversacionBandejaApi[] };

export interface PaginaMensajes {
  items: MensajeBandeja[];
  next_cursor?: string | null;
}

/** `SujetoCanal` del bot: el último mensaje de la persona, que acredita a quién se responde. */
export interface SujetoCanal {
  account_id: string;
  conversation_id: string;
  interlocutor: string;
  message_id: string;
  provider_message_id: string;
  occurred_at: string;
  evidence_hash: string;
}

export interface AutorizacionRef {
  id: string;
  revision: number;
}

/** `EstadoAtencion` del bot: lo que devuelve tomar, devolver o resolver. */
export interface EstadoAtencion {
  conversation_id: string;
  state: EstadoConversacion;
  revision: number;
  operador_id?: string | null;
  subject_ref?: SujetoCanal | null;
  authorization_ref?: AutorizacionRef | null;
  window_until?: string | null;
}

export type ContenidoEnvio =
  | { type: 'text'; body: string }
  | { type: 'template'; name: string; language: string; variables?: Record<string, string> }
  /** Un archivo ya subido a ese chat (spec 053). El CRM pone el enlace que baja WhatsApp. */
  | { type: 'archivo'; archivo_id: string; caption?: string };

/** `SolicitudEnvio` del bot sin `account_id` (lo pone el CRM). */
export interface SolicitudEnvio {
  request_id: string;
  origin: 'MANUAL';
  subject_ref: SujetoCanal;
  content: ContenidoEnvio;
  authorization_ref: AutorizacionRef;
  valid_until: string;
  correlation_id: string;
  conversation_id: string;
  expected_revision: number;
}

/** `ResultadoEnvio` del bot. */
export interface ResultadoEnvio {
  envio_id: string;
  execution: 'PENDIENTE' | 'DESPACHANDO' | 'ACEPTADO' | 'RECHAZADO' | 'INCIERTO';
  delivery?: 'sent' | 'delivered' | 'read' | 'failed' | null;
  provider_id?: string | null;
  reason?: string | null;
  revision: number;
}

/** Una plantilla aprobada de servicio, para escribir con la ventana de 24 h cerrada. */
export interface PlantillaDisponible {
  name: string;
  language: string;
  /** Nombres de las variables que hay que llenar, en orden. */
  variables: string[];
  /** Lo que leerá la persona, con sus datos como `{{1}}`; sin texto guardado en el CRM, no viene. */
  texto?: string;
  botones?: string[];
  cabecera?: string | null;
}

/** Lo que se pide a la lista. Lo que no viene, no se manda. */
export interface ConsultaBandeja {
  state?: EstadoConversacion;
  pending?: boolean;
  postulantes?: 'excluir' | 'solo' | 'todos';
  noLeidas?: boolean;
  /** `true`, solo las archivadas; `false`, sin ellas; ausente, todas. */
  archivadas?: boolean;
  search?: string;
  /** Filtro de red, en el servidor: `instagram`, `facebook`, `messenger`, `whatsapp`; sin él, todas. */
  red?: string;
  /** Filtro de cuenta, en el servidor: el `id` de una cuenta de `cuentasDeRedes()`; solo con Instagram o Facebook. */
  cuenta?: string;
  /** Filtro por número de WhatsApp: el `id` de un número de `/api/admin/numeros-whatsapp`. Viaja como `cuenta`. */
  numero?: string;
}

/** Una toma, devolución o cierre ya armado: reintentarlo es mandar este mismo objeto. */
export interface IntentoAtencion {
  readonly conversacionId: string;
  readonly clave: string;
  readonly cuerpo: { readonly expected_revision: number; readonly action: AccionAtencion };
}

/** El Excel de contactos ya recibido: el blob y el nombre que mandó el CRM. */
export interface ArchivoExportado {
  blob: Blob;
  nombre: string;
}

/** Cuántas conversaciones trae cada página de la lista. */
export const TAMANO_PAGINA = 30;
/** Cuántos mensajes trae cada página del hilo. */
export const TAMANO_HILO = 50;
/** Vigencia de un envío con la ventana cerrada (plantilla): de sobra para que el bot lo despache. */
export const VIGENCIA_PLANTILLA_MS = 15 * 60_000;

// ------------------------------------------------------------------ errores

/**
 * Un fallo de la bandeja, ya clasificado. `incierto` = no se sabe si el bot lo hizo (sin red,
 * caída, tiempo agotado): se reintenta con la misma clave. `codigo` es el del bot o del CRM
 * (`revision_obsoleta`, `ventana_cerrada`, `bandeja_no_disponible`…); `presentacion.ts` lo
 * traduce a palabras de la consola. Nunca se muestra el `message` del servidor: puede traer
 * detalles internos.
 */
export class FalloBandeja extends Error {
  constructor(
    readonly status: number,
    readonly codigo: string | null,
    readonly incierto: boolean,
    mensaje: string,
  ) {
    super(mensaje);
    this.name = 'FalloBandeja';
  }
}

/** Lo que se dice según cómo falló, cuando el código no dice nada más concreto. */
export function mensajePorEstado(status: number, codigo: string | null = null): string {
  if (codigo === 'bandeja_credencial' || status === 502) {
    return 'La consola perdió el permiso para hablar con el bot. Avisa a quien administra el sistema.';
  }
  if (codigo === 'bandeja_no_disponible' || status === 503 || status === 504) {
    return 'El bot no responde ahora mismo. Lo que escribiste sigue aquí: vuelve a intentarlo en un momento.';
  }
  switch (status) {
    case 0:
      return 'No hay conexión. Revisa el internet de este equipo: lo que escribiste sigue aquí.';
    case 401:
      return 'Tu sesión venció. Vuelve a entrar a la consola.';
    case 403:
      return 'El bot no permitió esta acción.';
    case 404:
      return 'No encontramos esa conversación. Puede que ya no exista.';
    case 409:
      return 'La conversación cambió mientras tanto. Ya la actualizamos: revisa y vuelve a intentarlo.';
    case 422:
      return 'El bot no aceptó la acción tal como se mandó.';
    case 429:
      return 'Hay demasiados envíos seguidos. Espera un momento y vuelve a intentarlo.';
    default:
      return 'No se pudo completar. Vuelve a intentarlo.';
  }
}

/** Convierte lo que tire HttpClient en un `FalloBandeja`. */
export function falloDe(error: unknown): FalloBandeja {
  if (error instanceof FalloBandeja) return error;
  if (!(error instanceof HttpErrorResponse)) return new FalloBandeja(0, null, true, mensajePorEstado(0));
  const cuerpo: unknown = error.error;
  const codigo =
    cuerpo && typeof cuerpo === 'object' && 'code' in cuerpo && typeof cuerpo.code === 'string' ? cuerpo.code : null;
  const incierto = error.status === 0 || error.status >= 500;
  return new FalloBandeja(error.status, codigo, incierto, mensajePorEstado(error.status, codigo));
}

// ------------------------------------------------------------------ armar escrituras

/** Arma una toma, devolución o cierre con su clave. Se arma UNA vez por intento del usuario. */
export function prepararAtencion(
  conversacion: Pick<ConversacionBandeja, 'conversation_id' | 'revision'>,
  accion: AccionAtencion,
): IntentoAtencion {
  return Object.freeze({
    conversacionId: conversacion.conversation_id,
    clave: nuevoId(),
    cuerpo: Object.freeze({ expected_revision: conversacion.revision, action: accion }),
  });
}

/**
 * Hasta cuándo vale un envío. Con la ventana abierta, hasta que se cierre (como la bandeja aparte).
 * Con la ventana cerrada (solo plantilla) la autorización dura 24 h desde la toma: basta un margen
 * corto para que el bot lo despache.
 */
export function vigenciaDelEnvio(ventanaHasta: string | null | undefined, ahora: number): string {
  const ventana = ventanaHasta ? Date.parse(ventanaHasta) : Number.NaN;
  if (Number.isFinite(ventana) && ventana > ahora + 60_000) return new Date(ventana).toISOString();
  return new Date(ahora + VIGENCIA_PLANTILLA_MS).toISOString();
}

/**
 * Arma la respuesta con la prueba de la última toma. `null` si la toma no trae la prueba que exige
 * el bot (sujeto y autorización): sin ella el bot la rechazaría.
 */
export function prepararEnvio(
  atencion: EstadoAtencion,
  contenido: ContenidoEnvio,
  ahora: number = Date.now(),
): SolicitudEnvio | null {
  if (!atencion.subject_ref || !atencion.authorization_ref) return null;
  const clave = nuevoId(ahora);
  return Object.freeze({
    request_id: clave,
    origin: 'MANUAL',
    subject_ref: atencion.subject_ref,
    content: contenido,
    authorization_ref: atencion.authorization_ref,
    valid_until: vigenciaDelEnvio(atencion.window_until, ahora),
    correlation_id: nuevoId(ahora),
    conversation_id: atencion.conversation_id,
    expected_revision: atencion.revision,
  }) as SolicitudEnvio;
}

// ------------------------------------------------------------------ cliente

@Injectable({ providedIn: 'root' })
export class BandejaApi {
  private readonly api = inject(Api);
  private readonly http = inject(HttpClient);
  /** Turno de la última consulta de cada tipo: la que llega con un turno viejo se descarta. */
  private readonly turnos = new Map<string, number>();

  /** Estado del canal para el lateral: si el bot está pausado o no responde. */
  async estado(): Promise<EstadoBandeja> {
    return this.llamar(() => this.api.invoke(apiBandejaEstadoGet));
  }

  /** Cuántas esperan a una persona (máx. 100, `hayMas` = «100+») y las `muestra` más recientes. */
  async pendientes(muestra = 5): Promise<PendientesBandeja> {
    return this.llamar(() => this.api.invoke(apiBandejaPendientesGet, { muestra }));
  }

  /** Las cuentas de Instagram y Facebook conectadas, para el selector «Cuenta». */
  async cuentasDeRedes(): Promise<CuentaDeRed[]> {
    const r = await this.llamar(() => this.api.invoke(apiBandejaCuentasDeRedesGet));
    return r.items;
  }

  /** Una página de la lista. `null` si mientras tanto se pidió otra (llegó tarde). */
  async listar(consulta: ConsultaBandeja, cursor?: string | null): Promise<PaginaDeChats | null> {
    const params = {
      ...(consulta.state ? { state: consulta.state } : {}),
      ...(consulta.pending ? { pending: true } : {}),
      ...(consulta.postulantes && consulta.postulantes !== 'excluir' ? { postulantes: consulta.postulantes } : {}),
      ...(consulta.noLeidas ? { noLeidas: true } : {}),
      ...(consulta.archivadas === undefined ? {} : { archivadas: consulta.archivadas }),
      ...(consulta.search?.trim() ? { search: consulta.search.trim() } : {}),
      ...(consulta.red ? { red: consulta.red.toUpperCase() as 'WHATSAPP' | 'INSTAGRAM' | 'FACEBOOK' | 'MESSENGER' | 'TIKTOK' } : {}),
      ...(consulta.cuenta || consulta.numero ? { cuenta: (consulta.cuenta || consulta.numero) as string } : {}),
      ...(cursor ? { cursor } : {}),
      limit: TAMANO_PAGINA,
    };
    return this.ultima('lista', () => this.api.invoke(apiBandejaConversacionesGet, params) as Promise<PaginaDeChats>);
  }

  /** El principal antiguo puede tener el teléfono solo en la configuración del CRM, que enriquece los chats. */
  async numeroDeCuenta(cuenta: string): Promise<string | null> {
    const pagina = await this.llamar(() =>
      this.api.invoke(apiBandejaConversacionesGet, { cuenta, limit: 1, postulantes: 'todos' }),
    );
    const chat = (pagina as PaginaDeChats).items[0];
    return chat?.cuentaId === cuenta ? chat.numeroVisible ?? null : null;
  }

  /** Consulta independiente del filtro de la bandeja. No cancela la carga de la lista. */
  async porTelefono(telefono: string): Promise<ConversacionBandejaApi[]> {
    const pagina = await this.llamar(() =>
      this.api.invoke(apiBandejaConversacionesGet, { search: telefono, limit: TAMANO_PAGINA, postulantes: 'todos' }),
    );
    return (pagina as PaginaDeChats).items;
  }

  /** Una conversación por su id, buscándola por teléfono en el bot (no hay lectura de una sola). */
  async buscar(id: string, telefono: string): Promise<ConversacionBandejaApi | null> {
    return (await this.porTelefono(telefono)).find((c) => c.conversation_id === id) ?? null;
  }

  /**
   * Encuentra una conversación por su id cuando solo se tiene eso (un enlace `?id=` de la campana o
   * de Inicio). Con el teléfono, lo busca; sin él, mira primero entre las que esperan y las tomadas,
   * que es de donde vienen esos enlaces, y después en la primera página de todas y de postulantes.
   */
  async localizar(id: string, telefono?: string | null): Promise<ConversacionBandejaApi | null> {
    const digitos = telefono?.replace(/\D/g, '') ?? '';
    if (digitos) return this.buscar(id, digitos);
    const consultas: ConsultaBandeja[] = [{ pending: true }, { state: 'TOMADA' }, {}, { postulantes: 'solo' }];
    for (const consulta of consultas) {
      const pagina = await this.llamar(() =>
        this.api.invoke(apiBandejaConversacionesGet, {
          ...(consulta.pending ? { pending: true } : {}),
          ...(consulta.state ? { state: consulta.state } : {}),
          ...(consulta.postulantes === 'solo' ? { postulantes: 'solo' as const } : {}),
          limit: 100,
        }),
      );
      const encontrada = (pagina as PaginaDeChats).items.find((c) => c.conversation_id === id);
      if (encontrada) return encontrada;
    }
    return null;
  }

  /** Una página del hilo (los más recientes; con `cursor`, los anteriores). `null` si llegó tarde. */
  async mensajes(id: string, cursor?: string | null): Promise<PaginaMensajes | null> {
    return this.ultima('hilo', async () => {
      const r = (await this.api.invoke(apiBandejaConversacionesIdMensajesGet, {
        id,
        limit: TAMANO_HILO,
        ...(cursor ? { cursor } : {}),
      })) as Partial<PaginaMensajes> | null;
      return { items: Array.isArray(r?.items) ? r.items : [], next_cursor: r?.next_cursor ?? null };
    });
  }

  /** Leída, no leída, archivada o fijada, para todo el equipo. Repetirla deja lo mismo. */
  async marcar(id: string, cambio: CambioMarcas): Promise<MarcasBandeja> {
    return this.llamar(() => this.api.invoke(apiBandejaConversacionesIdMarcasPatch, { id, body: cambio }));
  }

  /** Plantillas aprobadas de servicio, para la ventana cerrada. Cada número tiene las suyas: `cuenta` es la del chat. */
  async plantillas(cuenta?: string | null): Promise<PlantillaDisponible[]> {
    const r = (await this.llamar(() => this.api.invoke(apiBandejaPlantillasGet, cuenta ? { cuenta } : {}))) as { items?: unknown } | null;
    return Array.isArray(r?.items) ? (r.items as PlantillaDisponible[]) : [];
  }

  /** Tomar, devolver o resolver. Reintentar = volver a llamar con el MISMO `intento`. */
  async atencion(intento: IntentoAtencion): Promise<EstadoAtencion> {
    const r = await this.llamar(() =>
      this.api.invoke(apiBandejaConversacionesIdAtencionPost, {
        id: intento.conversacionId,
        'Idempotency-Key': intento.clave,
        body: { expected_revision: intento.cuerpo.expected_revision, action: intento.cuerpo.action },
      }),
    );
    return r as EstadoAtencion;
  }

  /** Responder. Reintentar = volver a llamar con la MISMA `solicitud` (su `request_id` es la clave). */
  async enviar(solicitud: SolicitudEnvio): Promise<ResultadoEnvio> {
    const r = await this.llamar(() =>
      this.api.invoke(apiBandejaConversacionesIdMensajesPost, {
        id: solicitud.conversation_id,
        'Idempotency-Key': solicitud.request_id,
        body: solicitud,
      }),
    );
    return r as ResultadoEnvio;
  }

  /** Dejar de esperar la confirmación de un mensaje (spec 053). No lo manda otra vez, y repetirlo deja lo mismo. */
  async seguirSinEsperar(id: string, mensajeId: string): Promise<void> {
    await this.llamar(() => firstValueFrom(this.http.post(`/api/bandeja/conversaciones/${encodeURIComponent(id)}/mensajes/${encodeURIComponent(mensajeId)}/seguir`, null)));
  }

  /**
   * El Excel de los números que le escribieron al bot (spec 024): de todos los chats o de un evento, y (spec 025)
   * solo de un número de WhatsApp (`cuentaId`).
   * `null` si no hay nadie (204): no se descarga un archivo vacío. No usa el cliente generado
   * porque es una descarga binaria con nombre en la cabecera.
   */
  async exportarContactos(eventoId?: string | null, cuentaId?: string | null): Promise<ArchivoExportado | null> {
    const r = await this.llamar(() =>
      firstValueFrom(
        this.http.get('/api/bandeja/contactos/excel', {
          responseType: 'blob',
          observe: 'response',
          ...(eventoId || cuentaId ? { params: { ...(eventoId ? { eventoId } : {}), ...(cuentaId ? { cuentaId } : {}) } } : {}),
        }),
      ),
    );
    if (r.status === 204 || !r.body) return null;
    const nombre = nombreDeDescarga(r.headers.get('Content-Disposition')) ?? 'contactos-bot.xlsx';
    return { blob: r.body, nombre };
  }

  private async llamar<T>(peticion: () => Promise<T>): Promise<T> {
    try {
      return await peticion();
    } catch (e) {
      throw falloDe(e);
    }
  }

  /** La última consulta de su tipo gana; la que llega tarde (bien o mal) se descarta con `null`. */
  private async ultima<T>(tipo: string, peticion: () => Promise<T>): Promise<T | null> {
    const turno = (this.turnos.get(tipo) ?? 0) + 1;
    this.turnos.set(tipo, turno);
    try {
      const r = await peticion();
      return this.turnos.get(tipo) === turno ? r : null;
    } catch (e) {
      if (this.turnos.get(tipo) !== turno) return null;
      throw falloDe(e);
    }
  }
}
