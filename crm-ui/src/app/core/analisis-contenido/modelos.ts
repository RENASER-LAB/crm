/**
 * Formas de `/api/admin/redes/analisis` (spec 050), tal como las fija `specs/Draft/050-analisis-videos-flyers/contracts/consola.ts`.
 * `null` = Meta no dio el dato: la consola dice «No disponible», nunca 0.
 */
export type Red = 'INSTAGRAM' | 'FACEBOOK';
export type Formato = 'VIDEO' | 'FLYER';
export type Dias = 365 | 90 | 30;
export const PERIODOS_ANALISIS: readonly { dias: Dias; etiqueta: string }[] = [
  { dias: 365, etiqueta: '12 meses' },
  { dias: 90, etiqueta: '90 días' },
  { dias: 30, etiqueta: '30 días' },
];

/** Una mediana con cuántas publicaciones se calculó. */
export interface Medida {
  valor: number | null;
  muestra: number;
  muestraChica: boolean;
}

export interface EstadoLectura {
  enCurso: boolean;
  /** La última lectura en la que se leyeron todas las cuentas. */
  ultimaCompleta: string | null;
  fallos: { red: Red; cuentaId: string; nombre: string; motivo: string; ultimaBuena: string | null }[];
  /** Por qué el último intento no leyó nada (falta la clave, no vale, Meta caída). */
  problema?: string | null;
  /** La clave vale, pero vence o le falta un permiso. */
  avisoClave?: string | null;
}

export interface FilaCuenta {
  red: Red;
  cuentaId: string;
  nombre: string;
  marca: { id: string; nombre: string } | null;
  seguidores: number | null;
  publicaciones: number;
  interesVideo: Medida;
  interesFlyer: Medida;
  /** Alcance en Instagram; espectadores en Facebook. */
  alcanceVideo: Medida;
  alcanceFlyer: Medida;
  /** Vistas por video (mediana). */
  vistasVideo?: Medida;
  diasSinPublicar: number | null;
}

export interface Tablero {
  dias: Dias;
  lectura: EstadoLectura;
  cuentas: FilaCuenta[];
}

export interface Publicacion {
  id: string;
  formato: Formato;
  tipo: 'REEL' | 'VIDEO' | 'IMAGEN' | 'CARRUSEL';
  publicadaEn: string;
  primeraLinea: string;
  enlace: string | null;
  imagen: string | null;
  interes: number | null;
  vecesLoNormal: number | null;
  alcance: number | null;
  vistas: number | null;
  guardados: number | null;
  compartidos: number | null;
  comentarios: number | null;
  /** Solo reels. */
  multiploVistas: number | null;
  salida3s: number | null;
  segundosVistos: number | null;
  reciente: boolean;
  pocaGente: boolean;
  yaNoEsta: boolean;
}

export interface DetalleFormato {
  formato: Formato;
  publicaciones: number;
  interes: Medida;
  alcance: Medida;
  mejores: Publicacion[];
  peores: Publicacion[];
  todas: Publicacion[];
  /** Falso con menos de 8 publicaciones: no se puede pedir la explicación. */
  /** Con 3 días o más y 100 personas alcanzadas o más: las únicas que se comparan. */
  comparables?: number;
  sePuedeExplicar: boolean;
}

export interface DetalleCuenta {
  dias: Dias;
  lectura: EstadoLectura;
  cuenta: FilaCuenta;
  /** Alcance mediano del video ÷ el del flyer; null si falta uno. */
  vecesVideoSobreFlyer: number | null;
  formatos: DetalleFormato[];
  ritmo: {
    porSemana: number;
    huecoMasLargoDias: number | null;
    diasSinPublicar: number | null;
    diaConMas: string | null;
    porFormato?: { formato: Formato; porSemana: number; porMes: number }[];
  };
  evolucion: { mes: string; reels: number; medianaVistas: number | null }[];
}

export interface Explicacion {
  id: string;
  formato: Formato;
  dias: Dias;
  estado: 'PENDIENTE' | 'EN_CURSO' | 'LISTA' | 'FALLIDA' | 'BLOQUEADA';
  /** Dicho para personas, si está FALLIDA o BLOQUEADA. */
  motivo: string | null;
  generadaEn: string | null;
  publicaciones: number;
  imagenesVistas: number;
  mejores: Punto[];
  peores: Punto[];
  acciones: Punto[];
  suposiciones: string[];
}

export interface Punto {
  texto: string;
  publicacionIds: string[];
}
