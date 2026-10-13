import { HttpClient, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { DOCUMENT, Injectable, InjectionToken, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { Periodo } from './redes-api';

/**
 * TikTok desde la consola: `/api/admin/redes/tiktok` (specs/007, contracts/redes-tiktok-api.yaml).
 *
 * Lo que TikTok no dio no viene en el JSON, así que casi todo es opcional: la pantalla lo enseña como
 * «—» o «No disponible», nunca como 0 (FR-015). Ningún permiso de la cuenta ni el secreto de la app
 * llegan aquí: viven solo en el servidor (FR-003). La única URL de TikTok que ve la consola es la de
 * autorización, que lleva la clave de cliente porque OAuth lo exige.
 */

export type ModoTiktok = 'fake' | 'tiktok' | 'apagado';
export type AppTiktok = 'LISTA' | 'FALTA';
export type ConexionTiktok = 'SIN_CONECTAR' | 'ACTIVA' | 'RECONECTAR';

/** La cuenta conectada. `foto` es el avatar de TikTok: caduca, y si no carga van las iniciales. */
export interface CuentaTiktok {
  /** `username`, sin @. */
  usuario: string;
  nombre?: string;
  foto?: string;
  seguidores?: number;
}

/** `GET …/estado`: no llama a TikTok; sale de la configuración y de la conexión guardada. */
export interface EstadoTiktok {
  modo: ModoTiktok;
  app: AppTiktok;
  conexion: ConexionTiktok;
  /** Por qué hay que reconectar, para la persona. */
  motivo?: string;
  cuenta?: CuentaTiktok;
  conectadaPor?: string;
  conectadaEn?: string;
  /** Los nombres de los permisos concedidos; nunca un permiso de acceso. */
  permisos?: string[];
  faltanPermisos?: string[];
  /** Solo si al permiso de renovación le quedan menos de 30 días. */
  renovacionVenceEn?: string;
  /** AAAA-MM-DD: el día de la última foto de la cuenta. */
  ultimaFoto?: string;
}

/** Las cuatro cifras de la cuenta. Una que falta es que TikTok no la dio. */
export interface Cifras {
  seguidores?: number;
  seguidos?: number;
  meGusta?: number;
  videos?: number;
}

export interface PuntoSerieTiktok {
  /** AAAA-MM-DD, día de Lima. */
  fecha: string;
  valor: number;
}

/** Lo que TikTok no da para una cuenta que no es de Empresa (FR-015). */
export type NoDisponibleTiktok =
  'ALCANCE' | 'TIEMPO_DE_VISIONADO' | 'FUENTES_DE_TRAFICO' | 'AUDIENCIA';

/** El periodo de las lecturas de TikTok: días de Lima, sin hora. */
export interface PeriodoTiktok {
  dias: Periodo;
  /** AAAA-MM-DD. */
  desde: string;
  /** AAAA-MM-DD. */
  hasta: string;
}

/** Si es la última foto guardada porque TikTok falló (FR-010). */
interface Procedencia {
  generadoEn?: string;
  copia: boolean;
  copiaMotivo?: string;
}

export interface ResumenTiktok extends Procedencia {
  periodo: PeriodoTiktok;
  cuenta: CuentaTiktok;
  ahora: Cifras;
  /** Ausente con menos de dos puntos en el periodo. */
  cambio?: {
    /** AAAA-MM-DD: la primera foto del periodo, contra la que se mide. */
    desdeFecha: string;
    cifras: Cifras;
  };
  /** AAAA-MM-DD: la primera foto que existe, para decir desde cuándo hay evolución. */
  datosDesde?: string;
  /** Solo los días con foto; los demás no vienen y la gráfica deja el hueco. */
  serieSeguidores: PuntoSerieTiktok[];
  noDisponibles: NoDisponibleTiktok[];
}

export interface VideoTiktok {
  id: string;
  /** Texto plano: la consola nunca lo pinta como HTML (FR-011). */
  titulo?: string;
  publicadoEn?: string;
  duracionS?: number;
  /** `share_url`. */
  enlace?: string;
  /** Caduca a las 6 horas; ausente en la copia. */
  portada?: string;
  vistas?: number;
  meGusta?: number;
  comentarios?: number;
  compartidos?: number;
  /** Ausente sin foto del vídeo en el periodo. */
  vistasGanadas?: number;
  /** Publicado dentro del periodo. */
  enPeriodo: boolean;
}

export interface VideosTiktok extends Procedencia {
  periodo: PeriodoTiktok;
  videos: VideoTiktok[];
}

const BASE = '/api/admin/redes/tiktok';

function lectura(dias: Periodo, actualizar: boolean): HttpParams {
  const params = new HttpParams().set('dias', dias);
  return actualizar ? params.set('actualizar', 'true') : params;
}

@Injectable({ providedIn: 'root' })
export class TiktokApi {
  private readonly http = inject(HttpClient);

  /** El modo, si la app está lista y la conexión. Responde 200 también sin app o apagado. */
  estado(): Promise<EstadoTiktok> {
    return firstValueFrom(this.http.get<EstadoTiktok>(`${BASE}/estado`));
  }

  /**
   * Empieza a conectar: el servidor crea un `state` de un solo uso y devuelve la URL de TikTok (en
   * modo fake, la propia dirección de vuelta). `staffUsuario` va a la auditoría.
   */
  async iniciarConexion(staffUsuario: string): Promise<string> {
    const r = await firstValueFrom(
      this.http.post<{ urlAutorizacion: string }>(`${BASE}/conexion`, { staffUsuario }),
    );
    return r.urlAutorizacion;
  }

  /** Retira el permiso en TikTok y borra los guardados. Idempotente; las fotos se conservan. */
  desconectar(staffUsuario: string): Promise<void> {
    return firstValueFrom(
      this.http.delete<void>(`${BASE}/conexion`, {
        params: new HttpParams().set('staffUsuario', staffUsuario),
      }),
    );
  }

  /** Cifras de ahora (caché de 10 minutos en el servidor), su cambio en el periodo y la serie. */
  resumen(dias: Periodo, actualizar = false): Promise<ResumenTiktok> {
    return firstValueFrom(
      this.http.get<ResumenTiktok>(`${BASE}/resumen`, { params: lectura(dias, actualizar) }),
    );
  }

  /** Los vídeos recientes (40 como mucho), con las vistas ganadas en el periodo. */
  videos(dias: Periodo, actualizar = false): Promise<VideosTiktok> {
    return firstValueFrom(
      this.http.get<VideosTiktok>(`${BASE}/videos`, { params: lectura(dias, actualizar) }),
    );
  }
}

/**
 * Cómo la consola sale hacia TikTok para autorizar: `location.assign`, la misma pestaña. Es un token
 * para que las pruebas lo cambien (jsdom no navega).
 */
export const IR_A_URL = new InjectionToken<(url: string) => void>('IR_A_URL', {
  providedIn: 'root',
  factory: () => {
    const documento = inject(DOCUMENT);
    return (url: string) => documento.location.assign(url);
  },
});

// ------------------------------------------------------------------ errores

export type CodigoTiktok =
  'SIN_APP' | 'SIN_CONEXION' | 'RECONECTAR' | 'TIKTOK_NO_DISPONIBLE' | 'LIMITE_DE_LLAMADAS';

export interface AvisoTiktok {
  /** El `codigo` del problema, `SIN_RED` si no se llegó al CRM y `OTRO` para lo demás. */
  codigo: CodigoTiktok | 'SIN_RED' | 'OTRO';
  texto: string;
}

export const TEXTOS_TIKTOK: Record<CodigoTiktok | 'SIN_RED', string> = {
  SIN_APP:
    'TikTok no está disponible todavía: falta configurar la app de TikTok en el servidor. Instagram y Facebook siguen igual.',
  SIN_CONEXION: 'TikTok no está conectado. Pulsa «Conectar TikTok» para empezar.',
  RECONECTAR: 'Hay que volver a conectar TikTok: pulsa «Reconectar TikTok».',
  TIKTOK_NO_DISPONIBLE: 'TikTok no respondió y no hay una foto guardada para enseñar.',
  LIMITE_DE_LLAMADAS:
    'TikTok pidió esperar por demasiadas lecturas seguidas, y no hay una foto guardada para enseñar. Vuelve a intentarlo en unos minutos.',
  SIN_RED: 'No se pudo contactar con el CRM. Revisa la conexión y vuelve a intentarlo.',
};

const CODIGOS = Object.keys(TEXTOS_TIKTOK) as (CodigoTiktok | 'SIN_RED')[];

/**
 * Traduce un error de las rutas de TikTok a un aviso para la pantalla: el `codigo` de
 * `ProblemaTiktok`, la falta de red o el `detail` del servidor para lo demás. El `detail` ya llega sin
 * secretos (FR-003); con TikTok caído se añade si dice algo más que el texto propio.
 */
export function avisoDeErrorTiktok(error: unknown): AvisoTiktok {
  if (!(error instanceof HttpErrorResponse))
    return { codigo: 'OTRO', texto: 'Algo salió mal al leer TikTok.' };
  if (error.status === 0) return { codigo: 'SIN_RED', texto: TEXTOS_TIKTOK.SIN_RED };
  const cuerpo = (error.error ?? {}) as { codigo?: string; detail?: string };
  const codigo = CODIGOS.find((c) => c === cuerpo.codigo && c !== 'SIN_RED');
  if (codigo) {
    const detalle =
      (codigo === 'TIKTOK_NO_DISPONIBLE' || codigo === 'LIMITE_DE_LLAMADAS') && cuerpo.detail
        ? ` (${cuerpo.detail})`
        : '';
    return { codigo, texto: TEXTOS_TIKTOK[codigo] + detalle };
  }
  return { codigo: 'OTRO', texto: cuerpo.detail || `El servidor respondió ${error.status}.` };
}
