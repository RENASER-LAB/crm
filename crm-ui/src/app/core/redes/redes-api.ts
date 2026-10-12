import { HttpClient, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';

/**
 * Redes sociales desde la consola: `/api/admin/redes` (specs/006, contracts/redes-api.yaml).
 *
 * Lo que Meta no dio no viene en el JSON (el backend omite los nulos), así que casi todo es opcional:
 * la pantalla lo enseña como «—» o «No disponible», nunca como 0 (FR-012). La clave de Meta nunca
 * llega aquí: vive solo en el servidor (FR-005).
 */

export type Clave = 'FALTA' | 'VALIDA' | 'TEMPORAL' | 'INVALIDA';
export type Periodo = 7 | 14 | 30;
export const PERIODOS: readonly Periodo[] = [7, 14, 30];

export interface EstadoRedes {
  modo: 'fake' | 'meta';
  clave: Clave;
  /** Solo si la clave es temporal. */
  venceEn?: string;
}

export interface CuentaInstagram {
  igId: string;
  paginaId?: string;
  paginaNombre?: string;
  usuario: string;
  seguidores?: number;
}

/** Lo que dice si es una copia guardada porque Meta falló (FR-013). */
interface Procedencia {
  generadoEn?: string;
  copia: boolean;
  copiaMotivo?: string;
}

export interface Cuentas extends Procedencia {
  cuentas: CuentaInstagram[];
  porDefecto?: string;
}

/** Los 13 totales. Uno que falta es que Meta no lo dio. */
export interface Totales {
  alcance?: number;
  visualizaciones?: number;
  cuentasQueInteractuaron?: number;
  interacciones?: number;
  visitasPerfil?: number;
  toquesEnlaces?: number;
  clicsSitio?: number;
  meGusta?: number;
  comentarios?: number;
  guardados?: number;
  compartidos?: number;
  respuestas?: number;
  reposts?: number;
}

export interface PuntoSerie {
  /** AAAA-MM-DD */
  fecha: string;
  valor: number;
}

export type TipoPublicacion = 'REEL' | 'CARRUSEL' | 'VIDEO' | 'POST';

export interface Publicacion {
  id: string;
  /** La primera línea, hasta 120 caracteres. Se pinta como texto, nunca como HTML (FR-015). */
  texto?: string;
  tipo: TipoPublicacion;
  publicadaEn?: string;
  enlace?: string;
  alcance?: number;
  visualizaciones?: number;
  guardados?: number;
  compartidos?: number;
  meGusta?: number;
  comentarios?: number;
  interacciones?: number;
  /** Solo reels. */
  segundosMedios?: number;
}

// ------------------------------------------------------------------ fichas (specs/008)

/**
 * Por qué una cifra de la ficha no tiene valor (data-model «Motivo»). El texto para la pantalla lo
 * pone `core/redes/ficha.ts`.
 */
export type Motivo =
  | 'TIPO'
  | 'RED'
  | 'ANTIGUEDAD'
  | 'PERMISO'
  | 'MINIMO_PERSONAS'
  | 'FALLO_META'
  | 'COMPARTIDA'
  | 'PERIODO'
  | 'SIN_DATO'
  | 'SIN_CONFIRMAR';

/**
 * Una cifra de la ficha: un valor **o** un motivo, nunca los dos ni ninguno (FR-005). Los tiempos
 * llegan en milisegundos y los porcentajes como los da Meta (83.3 es el 83.3 %).
 */
export interface Cifra {
  valor?: number;
  /** Solo Instagram (FR-015): el total con la promoción, si es distinto del orgánico. */
  conPromocion?: number;
  motivo?: Motivo;
  /** El mensaje de Meta sin la clave, o qué falta. Solo con motivo. */
  detalle?: string;
}

/** Una cifra repartida por partes (acciones en el perfil, reacciones…), de mayor a menor. */
export interface Desglose {
  partes?: { clave: string; valor: number }[];
  /** Si no hay partes porque Meta no las dio. Sin partes y sin motivo: Meta dio una lista vacía. */
  motivo?: Motivo;
  detalle?: string;
}

/** Una imagen o un video de la publicación. Las URL las firma Meta y caducan. */
export interface Medio {
  tipo: 'IMAGEN' | 'VIDEO';
  /** Nula si Meta no la da (derechos de autor). */
  url?: string;
  /** Solo videos. */
  miniatura?: string;
}

/** Los avisos que el servidor pone en una ficha; la consola los explica en una línea cada uno. */
export type AvisoFicha =
  | 'ANTIGUA_SIN_ESTADISTICAS'
  | 'COMPARTIDA'
  | 'SIN_PERMISO_ESTADISTICAS'
  | 'ME_GUSTA_OCULTOS'
  | 'IMAGEN_NO_DISPONIBLE'
  | 'REEL_SIN_PERMISO_DE_GESTION';

/**
 * La ficha de una publicación de Instagram (contracts/redes-fichas-api.yaml, `FichaInstagram`). Cada
 * cifra trae su valor o su motivo; una que falta del todo se pinta «—», nunca 0.
 */
export interface FichaInstagram extends Procedencia {
  red: 'INSTAGRAM';
  id: string;
  igId: string;
  usuario?: string;
  tipo: TipoPublicacion;
  publicadaEn?: string;
  enlace?: string;
  /** Completo. Se pinta como texto, nunca como HTML. */
  texto?: string;
  medios: Medio[];
  resumen: {
    visualizaciones?: Cifra;
    alcance?: Cifra;
    interacciones?: Cifra;
    toquesEnlaceBio?: Cifra;
    seguidores?: Cifra;
    /**
     * `facebook_views`, en imágenes, carruseles y reels (decisión del dueño del 12/10). Con el
     * «Fatal» de Meta, motivo SIN_DATO: no se publicó también en Facebook.
     */
    vistasEnFacebook?: Cifra;
  };
  interacciones: {
    meGusta?: Cifra;
    comentarios?: Cifra;
    compartidos?: Cifra;
    guardados?: Cifra;
    reposts?: Cifra;
  };
  /** En reels, motivo TIPO: Meta no lo da. */
  perfil: { visitas?: Cifra; acciones?: Desglose };
  /** Solo reels; nula en los demás. */
  reproduccion?: {
    tiempoMedio?: Cifra;
    tiempoTotal?: Cifra;
    /** `reels_skip_rate`, en porcentaje. */
    saltadoEn3s?: Cifra;
  } | null;
  avisos: AvisoFicha[];
}

export interface ResumenCuenta extends Procedencia {
  periodo: { dias: Periodo; desde: string; hasta: string };
  cuenta: {
    igId: string;
    paginaId?: string;
    paginaNombre?: string;
    usuario?: string;
    nombre?: string;
    seguidores?: number;
    publicaciones?: number;
    /** URL firmada del CDN de Meta: caduca. Si no carga, iniciales. */
    foto?: string;
  };
  totales: Totales;
  /** Los totales del periodo anterior. Sin ellos no hay variación. */
  anterior?: Totales;
  /** No existe con menos de 100 seguidores. */
  crecimientoSeguidores?: {
    nuevos: number;
    seFueron: number;
    neto: number;
    nuevosPorDia: PuntoSerie[];
  };
  serieAlcance: PuntoSerie[];
  alcancePorFormato: { tipo: string; valor: number }[];
  publicaciones: Publicacion[];
  conversaciones: { cantidad?: number; motivo?: string };
}

const BASE = '/api/admin/redes';

function conActualizar(actualizar: boolean, params = new HttpParams()): HttpParams {
  return actualizar ? params.set('actualizar', 'true') : params;
}

@Injectable({ providedIn: 'root' })
export class RedesApi {
  private readonly http = inject(HttpClient);

  estado(actualizar = false): Promise<EstadoRedes> {
    return firstValueFrom(
      this.http.get<EstadoRedes>(`${BASE}/estado`, { params: conActualizar(actualizar) }),
    );
  }

  cuentas(actualizar = false): Promise<Cuentas> {
    return firstValueFrom(
      this.http.get<Cuentas>(`${BASE}/cuentas`, { params: conActualizar(actualizar) }),
    );
  }

  resumen(igId: string, dias: Periodo, actualizar = false): Promise<ResumenCuenta> {
    const params = conActualizar(actualizar, new HttpParams().set('dias', dias));
    return firstValueFrom(
      this.http.get<ResumenCuenta>(`${BASE}/cuentas/${encodeURIComponent(igId)}/resumen`, {
        params,
      }),
    );
  }

  /**
   * La ficha de una publicación de Instagram (specs/008, historia 1). Con `actualizar`, el servidor
   * la pide de nuevo a Meta (FR-007). Si la publicación ya no existe, 404 con `PUBLICACION_NO_EXISTE`.
   */
  fichaInstagram(igId: string, mediaId: string, actualizar = false): Promise<FichaInstagram> {
    return firstValueFrom(
      this.http.get<FichaInstagram>(
        `${BASE}/cuentas/${encodeURIComponent(igId)}/publicaciones/${encodeURIComponent(mediaId)}`,
        { params: conActualizar(actualizar) },
      ),
    );
  }
}

// ------------------------------------------------------------------ errores

export type CodigoAviso =
  | 'SIN_CLAVE'
  | 'CLAVE_INVALIDA'
  | 'META_NO_DISPONIBLE'
  | 'PUBLICACION_NO_EXISTE'
  | 'SIN_CONEXION'
  | 'OTRO';

export interface AvisoRedes {
  codigo: CodigoAviso;
  texto: string;
}

const TEXTOS: Record<Exclude<CodigoAviso, 'OTRO'>, string> = {
  SIN_CLAVE:
    'Falta la clave de Meta en el servidor. Mientras tanto, el pipeline, el calendario y el generador funcionan.',
  CLAVE_INVALIDA:
    'La clave de Meta venció o no es válida: hay que generar una nueva y ponerla en el servidor.',
  META_NO_DISPONIBLE: 'Meta no respondió y no hay una copia guardada para enseñar.',
  // Meta da el mismo error si falta un permiso: no se afirma más de lo que se sabe (research R7).
  PUBLICACION_NO_EXISTE: 'Esta publicación ya no existe en la red o la clave ya no puede leerla.',
  SIN_CONEXION: 'No se pudo contactar con el CRM. Revisa la conexión y vuelve a intentarlo.',
};

/**
 * Traduce un error de la API a un aviso para la pantalla: el `codigo` del 502/503 de Meta
 * (`ProblemaRedes`), la falta de conexión, o el `detail` del servidor para lo demás.
 */
export function avisoDeError(error: unknown): AvisoRedes {
  if (!(error instanceof HttpErrorResponse))
    return { codigo: 'OTRO', texto: 'Algo salió mal al leer Redes sociales.' };
  if (error.status === 0) return { codigo: 'SIN_CONEXION', texto: TEXTOS.SIN_CONEXION };
  const cuerpo = (error.error ?? {}) as { codigo?: string; detail?: string };
  if (cuerpo.codigo === 'PUBLICACION_NO_EXISTE')
    return { codigo: cuerpo.codigo, texto: TEXTOS.PUBLICACION_NO_EXISTE };
  if (
    cuerpo.codigo === 'SIN_CLAVE' ||
    cuerpo.codigo === 'CLAVE_INVALIDA' ||
    cuerpo.codigo === 'META_NO_DISPONIBLE'
  ) {
    const codigo = cuerpo.codigo;
    // El detalle de Meta ya llega sin la clave; se añade solo si dice algo más que el texto propio.
    const detalle = codigo === 'META_NO_DISPONIBLE' && cuerpo.detail ? ` (${cuerpo.detail})` : '';
    return { codigo, texto: TEXTOS[codigo] + detalle };
  }
  return { codigo: 'OTRO', texto: cuerpo.detail || `El servidor respondió ${error.status}.` };
}
