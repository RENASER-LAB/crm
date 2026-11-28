import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { nuevoId } from '../../shared/id';
import type { EstadoAgenteNumero } from '../agente/agente-modelos';

/**
 * Números de WhatsApp del negocio (spec 025). La consola habla con el CRM (`/api/admin/numeros-whatsapp`) y
 * el CRM con el bot, que es quien guarda los tokens: aquí nunca llega ni se muestra un token.
 */

export type EstadoNumero = 'POR_CONECTAR' | 'ACTIVO' | 'PAUSADO' | 'DESCONECTADO';
export type PropositoNumero = 'VENTAS' | 'EVENTOS' | 'SEGUIMIENTO' | 'SOPORTE';

/** Los cuatro propósitos, en el orden en que se ofrecen. */
export const PROPOSITOS: readonly { valor: PropositoNumero; etiqueta: string; ayuda: string }[] = [
  { valor: 'VENTAS', etiqueta: 'Ventas', ayuda: 'Conversa y orienta a quien quiere comprar.' },
  { valor: 'EVENTOS', etiqueta: 'Eventos', ayuda: 'Inscribe y vende los eventos.' },
  { valor: 'SEGUIMIENTO', etiqueta: 'Seguimiento', ayuda: 'Acompaña a quien ya se inscribió o compró.' },
  { valor: 'SOPORTE', etiqueta: 'Soporte', ayuda: 'Resuelve dudas y problemas.' },
];

/** Todos menos «Eventos» conversan con su guía y por eso la exigen. */
export function exigeGuia(p: PropositoNumero): boolean {
  return p !== 'EVENTOS';
}

export function etiquetaProposito(p: PropositoNumero | string): string {
  return PROPOSITOS.find((x) => x.valor === p)?.etiqueta ?? String(p);
}

export const LIMITES_ASISTENTE = { nombre: 40, tono: 60, etiquetaNota: 60, notas: 5 } as const;
export const LIMITE_FOTO_BYTES = 5 * 1024 * 1024;
export const LIMITE_NOTA_BYTES = 16 * 1024 * 1024;
export const TIPOS_FOTO = ['image/png', 'image/jpeg'] as const;
export const TIPOS_NOTA = ['audio/ogg', 'audio/mpeg', 'audio/mp4', 'audio/aac', 'audio/amr'] as const;

export interface FotoAsistente {
  clave?: string;
  tipo?: string;
}

export interface NotaDeVoz {
  id: string;
  etiqueta?: string | null;
  tipo?: string;
  bytes?: number;
}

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
  /** El asistente del número (spec 038): cómo se presenta. Sin nombre se dice «el asistente». */
  asistenteNombre?: string | null;
  asistenteTono?: string | null;
  asistenteFoto?: FotoAsistente | null;
  asistenteNotasVoz?: NotaDeVoz[] | null;
  /** El agente con IA del número (spec 041). Apagado por defecto; sin estos campos el CRM aún no lo ofrece. */
  agenteIa?: boolean;
  /** Lo calcula el CRM: apagado, encendido, encendido sin instrucciones en la marca, o en respaldo por un fallo reciente. */
  agenteEstado?: EstadoAgenteNumero;
  agenteMotivoRespaldo?: string | null;
  /** Segundos que espera antes de contestar, para juntar mensajes seguidos (3 a 15). */
  agenteEsperaS?: number;
  /** Respuestas por día antes de pasar a una persona (1 a 100). */
  agenteTopeDia?: number;
  /** Complemento de las instrucciones de la marca, solo para este número (hasta 3 000). */
  agenteInstrucciones?: string | null;
  /** `false` si quien mira no tiene el permiso `agente:encender`. */
  agentePuedeEncender?: boolean;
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
  asistenteNombre?: string | null;
  asistenteTono?: string | null;
  estado?: 'ACTIVO' | 'PAUSADO';
  agenteIa?: boolean;
  agenteEsperaS?: number;
  agenteTopeDia?: number;
  agenteInstrucciones?: string | null;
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
  proposito_sin_guia: 'Este propósito necesita su guía: escribe qué debe contestar el bot.',
  marca_sin_guia: 'Este propósito necesita su guía: escribe qué debe contestar el bot.',
  demasiadas_notas: 'Ya hay 5 notas de voz: quita una para subir otra.',
  archivo_invalido: 'Ese archivo no sirve: revisa que sea del tipo y del tamaño permitidos.',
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

  /** Foto del asistente (PNG o JPG, ≤5 MB). Devuelve el número ya actualizado. */
  subirFoto(id: string, archivo: File): Promise<Numero> {
    const cuerpo = new FormData();
    cuerpo.append('archivo', archivo);
    return firstValueFrom(this.http.post<Numero>(`${BASE}/${id}/asistente/foto`, cuerpo));
  }

  quitarFoto(id: string): Promise<void> {
    return firstValueFrom(this.http.delete<void>(`${BASE}/${id}/asistente/foto`));
  }

  urlFoto(id: string, version?: string | number): string {
    return `${BASE}/${id}/asistente/foto${version === undefined ? '' : `?v=${encodeURIComponent(String(version))}`}`;
  }

  /** Nota de voz (≤16 MB, máximo 5 por número) con su etiqueta. */
  subirNota(id: string, archivo: File, etiqueta: string): Promise<Numero> {
    const cuerpo = new FormData();
    cuerpo.append('archivo', archivo);
    if (etiqueta.trim()) cuerpo.append('etiqueta', etiqueta.trim());
    return firstValueFrom(this.http.post<Numero>(`${BASE}/${id}/asistente/notas-de-voz`, cuerpo));
  }

  quitarNota(id: string, notaId: string): Promise<void> {
    return firstValueFrom(this.http.delete<void>(`${BASE}/${id}/asistente/notas-de-voz/${notaId}`));
  }

  urlNota(id: string, notaId: string): string {
    return `${BASE}/${id}/asistente/notas-de-voz/${notaId}`;
  }

  comprobar(id: string): Promise<Comprobacion> {
    return firstValueFrom(this.http.post<Comprobacion>(`${BASE}/${id}/comprobar`, {}));
  }
}
