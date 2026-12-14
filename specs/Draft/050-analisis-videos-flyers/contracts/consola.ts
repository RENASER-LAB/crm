// Formas de /api/admin/redes/analisis (spec 050). `null` = Meta no dio el dato: la consola dice «No disponible», nunca 0.
export type Red = 'INSTAGRAM' | 'FACEBOOK';
export type Formato = 'VIDEO' | 'FLYER';
export type Dias = 365 | 90 | 30;

/** Una mediana con cuántas publicaciones se calculó. */
export interface Medida { valor: number | null; muestra: number; muestraChica: boolean }

export interface EstadoLectura {
  enCurso: boolean;
  /** La última lectura en la que se leyeron todas las cuentas. */
  ultimaCompleta: string | null;
  fallos: { red: Red; cuentaId: string; nombre: string; motivo: string; ultimaBuena: string | null }[];
  /**
   * Por qué el último intento falló entero (sin clave, clave que no vale, Meta caída), dicho para personas y sin la clave.
   * Null si el último intento leyó algo. Sale también si ya hay datos guardados (FR-029).
   */
  problema: string | null;
  /**
   * Que la clave falta, no vale, es temporal (y cuándo vence) o le falta un permiso necesario (read_insights,
   * instagram_manage_insights, pages_read_engagement). Se guarda al hacer la lectura: la pantalla nunca consulta a Meta (FR-030).
   */
  avisoClave: string | null;
}

export interface FilaCuenta {
  red: Red; cuentaId: string; nombre: string;
  marca: { id: string; nombre: string } | null;
  seguidores: number | null;
  publicaciones: number;
  interesVideo: Medida; interesFlyer: Medida;
  /** Alcance en Instagram; espectadores en Facebook. */
  alcanceVideo: Medida; alcanceFlyer: Medida;
  /** Vistas por video (mediana): FR-018 y AC-02 la piden en el tablero. Se agregó al contrato al construir la API. */
  vistasVideo: Medida;
  diasSinPublicar: number | null;
}

export interface Tablero { dias: Dias; lectura: EstadoLectura; cuentas: FilaCuenta[] }

export interface Publicacion {
  id: string; formato: Formato; tipo: 'REEL' | 'VIDEO' | 'IMAGEN' | 'CARRUSEL';
  publicadaEn: string; primeraLinea: string; enlace: string | null; imagen: string | null;
  interes: number | null; vecesLoNormal: number | null;
  alcance: number | null; vistas: number | null;
  guardados: number | null; compartidos: number | null; comentarios: number | null;
  /** Solo reels. */
  multiploVistas: number | null; salida3s: number | null; segundosVistos: number | null;
  reciente: boolean; pocaGente: boolean; yaNoEsta: boolean;
}

export interface DetalleFormato {
  formato: Formato; publicaciones: number; interes: Medida; alcance: Medida;
  mejores: Publicacion[]; peores: Publicacion[]; todas: Publicacion[];
  /** Con 3 días o más y 100 personas alcanzadas o más: las únicas que se comparan. */
  comparables: number;
  /** Falso con menos de 8 comparables, o si ninguna tuvo interés. */
  sePuedeExplicar: boolean;
}

export interface DetalleCuenta {
  dias: Dias; lectura: EstadoLectura; cuenta: FilaCuenta;
  /** Alcance mediano del video ÷ el del flyer; null si falta uno. */
  vecesVideoSobreFlyer: number | null;
  formatos: DetalleFormato[];
  ritmo: {
    porSemana: number; huecoMasLargoDias: number | null; diasSinPublicar: number | null; diaConMas: string | null;
    /** FR-023: publicaciones por semana y por mes de cada formato (un mes son 30 días); 0 si no publicó ese formato. */
    porFormato: { formato: Formato; porSemana: number; porMes: number }[];
  };
  evolucion: { mes: string; reels: number; medianaVistas: number | null }[];
}

export interface Explicacion {
  id: string; formato: Formato; dias: Dias;
  estado: 'PENDIENTE' | 'EN_CURSO' | 'LISTA' | 'FALLIDA' | 'BLOQUEADA';
  /** Dicho para personas, si está FALLIDA o BLOQUEADA. */
  motivo: string | null;
  generadaEn: string | null;
  publicaciones: number; imagenesVistas: number;
  mejores: Punto[]; peores: Punto[]; acciones: Punto[]; suposiciones: string[];
}
export interface Punto { texto: string; publicacionIds: string[] }
