/**
 * Formas del agente con IA (spec 041, §5.1 del plan). El CRM las publica en `/api/admin`; aquí solo se leen y se editan.
 * Nunca llegan teléfonos, claves ni textos de mensajes ajenos.
 */

export const LIMITE_INSTRUCCIONES = 12000;
export const LIMITE_DOCUMENTO = 4000;
export const LIMITE_TITULO = 120;
export const MAX_PALABRAS = 20;
export const MAX_DOCUMENTOS = 200;
export const LIMITE_COMPLEMENTO = 3000;

/** Los cinco textos fijos del agente (FR-09), con la clave que guarda el CRM. */
export const TEXTOS_AGENTE: readonly { clave: string; etiqueta: string; ejemplo: string }[] = [
  { clave: 'es_asistente', etiqueta: 'Cuando preguntan si es una persona', ejemplo: 'Soy {asistente} de {marca}, un asistente virtual.' },
  { clave: 'pase_humano', etiqueta: 'Cuando pasa la conversación al equipo', ejemplo: 'Te paso con el equipo de {marca}, {nombre}.' },
  { clave: 'sin_dato', etiqueta: 'Cuando no tiene el dato', ejemplo: 'Ese dato no lo tengo a la mano; lo consulto con el equipo.' },
  { clave: 'captura_recibida', etiqueta: 'Cuando llega una captura o un archivo', ejemplo: 'Recibí tu archivo, {nombre}. El equipo lo revisa.' },
  { clave: 'respaldo', etiqueta: 'Cuando el agente no puede responder', ejemplo: 'Te ayudo con estas opciones, {nombre}:' },
];

/** Variables que el CRM acepta en los textos y con qué se ven en la vista previa. */
export const VARIABLES_TEXTO = ['nombre', 'marca', 'asistente'] as const;

export interface VersionAgente {
  version: number;
  creadaPor: string;
  creadaEn: string;
  /** Si nació de «Volver a esta versión», de cuál. */
  restauradaDe: number | null;
}

export interface AgenteMarca {
  /** La vigente; nulo = la marca todavía no tiene agente. */
  version: number | null;
  instrucciones: string;
  textos: Record<string, string>;
  versiones: VersionAgente[];
}

export interface GuardarAgente {
  instrucciones: string;
  textos: Record<string, string>;
  /** La versión que se vio al abrir: si ya no es la vigente, el CRM responde 409. */
  versionBase: number | null;
}

export type TipoDocumento = 'CEREBRO' | 'OBJECION';

export interface Documento {
  id: string;
  tipo: TipoDocumento;
  titulo: string;
  texto: string;
  palabras: string[];
  /** Entra siempre al contexto del agente, sin esperar a que lo pidan las palabras. */
  siempre: boolean;
  activo: boolean;
  revision: number;
}

export interface DocumentoNuevo {
  tipo: TipoDocumento;
  titulo: string;
  texto: string;
  palabras: string[];
  siempre: boolean;
  activo: boolean;
}

/** Estado de un número respecto del agente (lo calcula el CRM con lo que informa el bot). */
export type EstadoAgenteNumero = 'APAGADO' | 'ENCENDIDO' | 'SIN_INSTRUCCIONES' | 'RESPALDO';

export interface EstadoAgente {
  /** El servicio de modelos responde y el agente está en modo real. */
  listo: boolean;
  modo: string | null;
  /** La suscripción de ChatGPT está conectada y vigente. */
  sesionChatgpt: boolean;
  /** Hay una clave de respaldo para cuando se acaba el cupo. */
  respaldoClave: boolean;
  cola: number;
  colaMax?: number;
  /** Si el límite del plan pausó el modelo, hasta cuándo. */
  pausaLimiteHasta: string | null;
  mediciones: { p50Ms: number; p95Ms: number; pctRespaldo: number; pctSaturado: number } | null;
}

export type HerramientaAgente =
  | 'inscribir' | 'ofrecer_vip' | 'enviar_datos_pago' | 'registrar_captura' | 'enviar_grupo'
  | 'calificar' | 'cambiar_etapa' | 'pasar_a_humano' | 'agendar_cita' | 'detener_mensajes' | 'desconocida';

export const ACCIONES_EN_LLANO: Record<string, string> = {
  inscribir: 'inscribió a la persona',
  ofrecer_vip: 'ofreció la entrada VIP',
  enviar_datos_pago: 'envió los datos de pago',
  registrar_captura: 'registró una captura de pago',
  enviar_grupo: 'envió el enlace del grupo',
  calificar: 'calificó el interés',
  cambiar_etapa: 'cambió la etapa',
  pasar_a_humano: 'pasó la conversación al equipo',
  agendar_cita: 'agendó una cita',
  detener_mensajes: 'dejó de escribirle',
};

export const ESTADOS_ACCION: Record<string, string> = { EJECUTADA: 'Hecho', RECHAZADA: 'No se hizo', PENDIENTE: 'Pendiente de revisar' };

/** Lo que el agente calificó de una persona en una marca (aparece en la ficha). */
export interface CalificacionLead {
  marcaId: string;
  marca: string;
  temperatura: 'FRIO' | 'TIBIO' | 'CALIENTE' | null;
  dolor: string | null;
  negocio: string | null;
  notas: string | null;
  origen: 'AGENTE' | 'PANEL';
  actualizadaEn: string;
}
