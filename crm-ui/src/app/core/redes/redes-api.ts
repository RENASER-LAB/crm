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
  /**
   * specs/008 (research R5): los nombres de los permisos de la clave, de `debug_token`. Nunca la
   * clave. Nulo o ausente si no se pudo leer (sin clave, o un servidor de antes de la 008).
   */
  permisos?: string[] | null;
  /** specs/008 (FR-020): los permisos de Facebook que faltan, por su nombre. Vacía si no falta ninguno. */
  faltanFacebook?: string[];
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

// ------------------------------------------------------------------ páginas de Facebook (specs/008)

/**
 * El tipo de una publicación de Facebook, del primer adjunto (research R9). `EVENTO` y `OTRO` salen en
 * pantalla como «Evento» y «Otra» (decisión del dueño del 12/10). El lector real no da `REEL` hasta
 * ver uno.
 */
export type TipoFacebook = 'FOTO' | 'VIDEO' | 'REEL' | 'ENLACE' | 'EVENTO' | 'TEXTO' | 'OTRO';

/** Una página de Facebook que la clave puede leer (FR-017). */
export interface PaginaFacebook {
  paginaId: string;
  nombre: string;
  /** URL firmada del CDN de Meta: caduca. */
  foto?: string | null;
  /** La tarea «Estadísticas» (ANALYZE). `false`: la página se ve, pero sin cifras. Nulo si Meta no da `tasks`. */
  puedeVerEstadisticas?: boolean | null;
}

/** Con permisos de Facebook que faltan, `paginas` va vacía y `faltanFacebook` dice cuáles (FR-020). */
export interface Paginas extends Procedencia {
  paginas: PaginaFacebook[];
  faltanFacebook: string[];
}

/** Una fila de Contenido de una página (FR-018). Una cifra que falta es que Meta no la dio: «—». */
export interface PublicacionFacebook {
  id: string;
  tipo: TipoFacebook;
  publicadaEn?: string;
  enlace?: string;
  /** La primera línea, hasta 120 caracteres. Se pinta como texto, nunca como HTML. */
  texto?: string;
  /** Compartida de otra página: Meta no da sus cifras (FR-023). */
  compartida: boolean;
  visualizaciones?: number | null;
  espectadores?: number | null;
  reacciones?: number | null;
  comentarios?: number | null;
  /** 0 si Meta no trae `shares`: lo omite cuando nadie la compartió (sondeo V8, decisión del dueño). */
  compartidos?: number | null;
  /** `post_clicks`: los clics en total. */
  clics?: number | null;
}

/** Las últimas 25 de una página, sin orden: la consola las ordena por fecha o por espectadores. */
export interface PublicacionesPagina extends Procedencia {
  paginaId: string;
  publicaciones: PublicacionFacebook[];
}

/**
 * La ficha de una publicación de Facebook (contracts/redes-fichas-api.yaml, `FichaFacebook`; FR-021 a
 * FR-023). Cada cifra trae su valor o su motivo; una que falta del todo se pinta «—», nunca 0.
 *
 * - En una compartida de otra página (`compartida`), todas las cifras llevan el motivo `COMPARTIDA`.
 * - En una página sin la tarea «Estadísticas», el motivo `PERMISO`; la vista previa se ve igual.
 */
export interface FichaFacebook extends Procedencia {
  red: 'FACEBOOK';
  /** `{paginaId}_{n}`. */
  id: string;
  paginaId: string;
  paginaNombre?: string;
  tipo: TipoFacebook;
  publicadaEn?: string;
  enlace?: string;
  /** Completo. Se pinta como texto, nunca como HTML. */
  texto?: string;
  medios: Medio[];
  compartida: boolean;
  resumen: {
    visualizaciones?: Cifra;
    /** `post_total_media_view_unique` de toda la vida: personas distintas. */
    espectadores?: Cifra;
    /** Reacciones + comentarios + compartidos: Meta no da un total (FR-021). */
    interacciones?: Cifra;
    /** Motivo `SIN_CONFIRMAR` hasta ver el tipo en una respuesta real (sondeo V3). */
    clicsEnlace?: Cifra;
    /** `post_clicks`: los clics en total. */
    clicsTotal?: Cifra;
  };
  /** De dónde vinieron las visualizaciones (`post_media_view` con sus desgloses). */
  publico: {
    /** Partes `seguidores` y `otros`. */
    seguidoresFrenteAOtros?: Desglose;
    /** Partes `organico` y `anuncios`. */
    organicoFrenteAAnuncios?: Desglose;
  };
  interacciones: {
    /** Por tipo: `like`, `love`, `wow`, `haha`, `sorry`, `anger`. */
    reacciones?: Desglose;
    comentarios?: Cifra;
    /** `shares.count`; 0 si Meta no trae `shares` (sondeo V8, decisión del dueño). */
    compartidos?: Cifra;
    /** Siempre motivo `RED`: Meta no lo da en Facebook. */
    guardados?: Cifra;
    /** Siempre motivo `RED`: Meta no lo da en Facebook. */
    seguidores?: Cifra;
  };
  /** Solo videos y reels; nula en los demás. Los tiempos, en milisegundos. */
  reproduccion?: {
    tiempoMedio?: Cifra;
    reproducciones3s?: Cifra;
    tiempoTotal?: Cifra;
    /** Tiempo visto (no visualizaciones), con claves como `F.25-34` (FR-022). */
    tiempoPorEdadYSexo?: Desglose;
    /** Tiempo visto por país (código ISO, como `PE`), los primeros. */
    tiempoPorPais?: Desglose;
  } | null;
  avisos: AvisoFicha[];
}

// ------------------------------------------------------------------ resumen de una página (specs/008)

/**
 * Un indicador del resumen de una página: la cifra del periodo y la del anterior de la misma duración
 * (FR-027). Cada una trae su valor o su motivo; sin `anterior.valor` no hay variación.
 */
export interface ParIndicador {
  actual: Cifra;
  anterior: Cifra;
}

/** Los avisos del resumen de una página: sin la tarea «Estadísticas», no hay cifras (FR-034). */
export type AvisoResumenPagina = 'SIN_PERMISO_ESTADISTICAS';

/** Un día de la serie de seguidores. Un lado nulo es que Meta no lo dio ese día, no un 0. */
export interface DiaSeguidores {
  /** AAAA-MM-DD, el día como lo da Meta. */
  fecha: string;
  ganados?: number | null;
  perdidos?: number | null;
}

/**
 * El resumen de una página de Facebook en un periodo (contracts/redes-fichas-api.yaml,
 * `ResumenPagina`; historia 4, FR-027 a FR-034).
 *
 * - `espectadores` solo trae valor con 7 días; con 14 y 30, el motivo `PERIODO` (FR-029): son personas
 *   distintas y nunca se suman días.
 * - `seguidoresNeto` solo trae valor si están ganados y perdidos.
 * - `reacciones` sin partes y sin motivo: Meta respondió que no hubo reacciones (los días `{}`).
 * - `seguidoresPorPais` vacío en Meta: motivo `SIN_DATO` («Meta no da este dato para esta página»).
 * - Sin la tarea ANALYZE, el aviso `SIN_PERMISO_ESTADISTICAS` y ninguna cifra; la cabecera sí.
 */
export interface ResumenPagina extends Procedencia {
  pagina: {
    paginaId: string;
    nombre?: string;
    /** URL firmada del CDN de Meta: caduca. */
    foto?: string | null;
    /** El total de hoy (`followers_count`), sin variación. Nulo si Meta no lo da. */
    seguidores?: number | null;
  };
  periodo: { dias: Periodo; desde: string; hasta: string };
  indicadores: {
    visualizaciones?: ParIndicador;
    espectadores?: ParIndicador;
    interacciones?: ParIndicador;
    visitas?: ParIndicador;
    reproducciones3s?: ParIndicador;
    /** En milisegundos. */
    tiempoVideo?: ParIndicador;
    clicsAcciones?: ParIndicador;
    seguidoresGanados?: ParIndicador;
    seguidoresPerdidos?: ParIndicador;
    seguidoresNeto?: ParIndicador;
  };
  /** Los días de Meta del periodo. */
  serieVisualizaciones: PuntoSerie[];
  serieSeguidores: DiaSeguidores[];
  /** Por tipo: `like`, `love`, `wow`, `haha`, `sorry`, `anger`. */
  reacciones: Desglose;
  publico: {
    /** Partes `seguidores` y `otros`. */
    seguidoresFrenteAOtros?: Desglose;
    /** Partes `organico` y `anuncios`. */
    organicoFrenteAAnuncios?: Desglose;
  };
  /** Los 10 primeros, por código ISO (`PE`). */
  seguidoresPorPais: Desglose;
  avisos: AvisoResumenPagina[];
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

  /**
   * Las páginas de Facebook que la clave lee (specs/008, historia 2). Si faltan permisos de Facebook,
   * responde 200 con la lista vacía y `faltanFacebook` relleno: no es un error.
   */
  paginas(actualizar = false): Promise<Paginas> {
    return firstValueFrom(
      this.http.get<Paginas>(`${BASE}/paginas`, { params: conActualizar(actualizar) }),
    );
  }

  /** Las últimas 25 publicaciones de una página (FR-018). 404 si la clave no lee esa página. */
  publicacionesPagina(paginaId: string, actualizar = false): Promise<PublicacionesPagina> {
    return firstValueFrom(
      this.http.get<PublicacionesPagina>(
        `${BASE}/paginas/${encodeURIComponent(paginaId)}/publicaciones`,
        { params: conActualizar(actualizar) },
      ),
    );
  }

  /**
   * La ficha de una publicación de Facebook (specs/008, historia 3). El `postId` empieza por
   * `{paginaId}_`; si no, o si ya no existe, 404 (`PUBLICACION_NO_EXISTE` en el segundo caso). Con
   * `actualizar`, el servidor la pide de nuevo a Meta (FR-007).
   */
  fichaFacebook(paginaId: string, postId: string, actualizar = false): Promise<FichaFacebook> {
    return firstValueFrom(
      this.http.get<FichaFacebook>(
        `${BASE}/paginas/${encodeURIComponent(paginaId)}/publicaciones/${encodeURIComponent(postId)}`,
        { params: conActualizar(actualizar) },
      ),
    );
  }

  /**
   * El resumen de una página en un periodo (specs/008, historia 4). Cacheado 10 minutos en el
   * servidor; con `actualizar`, lo pide de nuevo a Meta (FR-034). Sin la tarea «Estadísticas»,
   * responde 200 con el aviso `SIN_PERMISO_ESTADISTICAS`. 404 si la clave no lee esa página.
   */
  resumenPagina(paginaId: string, dias: Periodo, actualizar = false): Promise<ResumenPagina> {
    const params = conActualizar(actualizar, new HttpParams().set('dias', dias));
    return firstValueFrom(
      this.http.get<ResumenPagina>(`${BASE}/paginas/${encodeURIComponent(paginaId)}/resumen`, {
        params,
      }),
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
