import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { nuevoId } from '../../shared/id';

/**
 * Números de WhatsApp del negocio (spec 025). La consola habla con el CRM (`/api/admin/numeros-whatsapp`) y
 * el CRM con el bot, que es quien guarda los tokens: aquí nunca llega ni se muestra un token.
 */

export type EstadoNumero = 'POR_CONECTAR' | 'ACTIVO' | 'PAUSADO' | 'DESCONECTADO';
export type PropositoNumero = 'EVENTOS' | 'MARCA';

export interface Numero {
  id: string;
  nombre: string | null;
  /** Solo dígitos con prefijo de país: `51969485100`. */
  numeroVisible: string | null;
  proposito: PropositoNumero;
  bienvenida: string | null;
  guia: string | null;
  estado: EstadoNumero;
  principal: boolean;
  coexistencia: boolean;
  ultimoAviso: string | null;
  revision: number;
}

/** Datos públicos para abrir la ventana de Meta (sin secretos). */
export interface ConfigRegistro {
  habilitado: boolean;
  appId?: string;
  configId?: string;
  graphVersion?: string;
  /** Perfil dev: no se carga el SDK y se usa un `code` falso. */
  falso?: boolean;
}

export interface Conexion {
  code: string;
  wabaId: string;
  phoneNumberId?: string;
}

export type ClavePunto = 'token' | 'app_suscrita' | 'conectado' | 'coexistencia' | 'calidad' | 'plantillas' | 'ultimo_aviso';

export interface PuntoComprobado {
  clave: ClavePunto;
  ok: boolean;
  detalle: string;
}

export interface Comprobacion {
  listo: boolean;
  puntos: PuntoComprobado[];
}

/** Lo que se puede cambiar de un número (en camelCase); `estado` solo pausa o reanuda. */
export interface CambioNumero {
  nombre?: string;
  numeroVisible?: string;
  proposito?: PropositoNumero;
  bienvenida?: string | null;
  guia?: string | null;
  estado?: 'ACTIVO' | 'PAUSADO';
}

const BASE = '/api/admin/numeros-whatsapp';

/** 51969485100 → «+51 969 485 100». Lo que no tiene ese formato se muestra con «+» o tal cual. */
export function numeroLegible(numero: string | null | undefined): string {
  const d = (numero ?? '').replace(/\D/g, '');
  if (!d) return numero?.trim() || 'Sin número visible';
  if (d.length === 11 && d.startsWith('51')) return `+51 ${d.slice(2, 5)} ${d.slice(5, 8)} ${d.slice(8)}`;
  return `+${d}`;
}

/** «Kelin Merma · +51 969 485 100», o solo el número si no tiene nombre. */
export function etiquetaNumero(n: Pick<Numero, 'nombre' | 'numeroVisible'>): string {
  const nombre = n.nombre?.trim();
  return nombre ? `${nombre} · ${numeroLegible(n.numeroVisible)}` : numeroLegible(n.numeroVisible);
}

/** Un fallo del CRM, ya traducido. `revisionVieja` = alguien lo cambió mientras se editaba (409). */
export class FalloNumero extends Error {
  constructor(
    mensaje: string,
    readonly status: number,
    readonly codigo: string | null,
  ) {
    super(mensaje);
    this.name = 'FalloNumero';
  }
  get revisionVieja(): boolean {
    return this.status === 409 && this.codigo === 'revision_desactualizada';
  }
}

const POR_CODIGO: Record<string, string> = {
  revision_desactualizada: 'Alguien más cambió este número mientras lo editabas. Ya lo recargamos: revisa y vuelve a guardar.',
  marca_sin_guia: 'Un número de marca necesita su guía: escribe qué debe contestar el bot.',
  no_se_puede_activar: 'No se puede activar todavía: pulsa «Comprobar conexión» y arregla los puntos en rojo.',
  varios_numeros_en_la_cuenta: 'Esa cuenta de WhatsApp Business tiene varios números. Vuelve a conectar y elige uno en la ventana de Meta.',
  numero_de_otro_ambito: 'Ese número ya está conectado en otro ambiente (pruebas o producción).',
  code_invalido: 'Meta no aceptó el permiso o ya venció. Vuelve a pulsar «Conectar número».',
  sin_numeros: 'La cuenta de WhatsApp Business no tiene ningún número para conectar.',
  meta_rechazo: 'Meta rechazó la conexión. Revisa que el número esté en la app WhatsApp Business y vuelve a intentar.',
  meta_no_disponible: 'Meta no responde ahora mismo. Vuelve a intentarlo en unos minutos.',
  bot_no_disponible: 'El bot no responde ahora mismo. Vuelve a intentarlo en un momento.',
};

/** Traduce el error del CRM. Nunca muestra el `message` crudo del servidor: puede traer detalles internos. */
export function falloNumero(e: unknown, porDefecto: string): FalloNumero {
  if (e instanceof FalloNumero) return e;
  if (e instanceof HttpErrorResponse) {
    const cuerpo = e.error as { code?: unknown; codigo?: unknown } | null;
    const crudo = cuerpo?.code ?? cuerpo?.codigo;
    const codigo = typeof crudo === 'string' ? crudo : null;
    if (codigo && POR_CODIGO[codigo]) return new FalloNumero(POR_CODIGO[codigo], e.status, codigo);
    if (e.status === 0) return new FalloNumero('No hay conexión con el servidor.', 0, codigo);
    if (e.status === 503) return new FalloNumero(POR_CODIGO['bot_no_disponible'], 503, codigo);
    if (e.status === 409) return new FalloNumero('El número cambió mientras tanto. Ya lo recargamos: revisa y vuelve a intentar.', 409, codigo);
    return new FalloNumero(porDefecto, e.status, codigo);
  }
  return new FalloNumero(porDefecto, -1, null);
}

@Injectable({ providedIn: 'root' })
export class NumerosApi {
  private readonly http = inject(HttpClient);

  listar(): Promise<Numero[]> {
    return firstValueFrom(this.http.get<Numero[]>(BASE));
  }

  registroIntegrado(): Promise<ConfigRegistro> {
    return firstValueFrom(this.http.get<ConfigRegistro>(`${BASE}/registro-integrado`));
  }

  /** Reintentar = pasar la MISMA `clave`: el CRM devuelve lo que ya hizo en vez de conectar dos veces. */
  conectar(conexion: Conexion, clave: string = nuevoId()): Promise<Numero> {
    return firstValueFrom(
      this.http.post<Numero>(`${BASE}/conectar`, conexion, { headers: { 'Idempotency-Key': clave } }),
    );
  }

  actualizar(id: string, revision: number, cambio: CambioNumero): Promise<Numero> {
    return firstValueFrom(
      this.http.patch<Numero>(`${BASE}/${id}`, cambio, { headers: { 'If-Match': String(revision) } }),
    );
  }

  comprobar(id: string): Promise<Comprobacion> {
    return firstValueFrom(this.http.post<Comprobacion>(`${BASE}/${id}/comprobar`, {}));
  }
}
