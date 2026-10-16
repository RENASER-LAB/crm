/**
 * Tipos y palabras de las automatizaciones de redes (spec 014, contracts/redes-feed-y-crm.md, «API de la consola»).
 *
 * Mientras T018 no genere los modelos en `core/api`, estos tipos son la forma que la consola espera. Todo lo que
 * el CRM pueda omitir es opcional: la pantalla muestra «—», nunca inventa un cero.
 */

export type RedAuto = 'instagram' | 'facebook' | 'messenger' | 'tiktok';

/** Las que se conectan pegando (o usando el del servidor) el token de System User. */
export type RedConectable = 'instagram' | 'facebook';

/** Una cuenta para elegir al conectar: nunca lleva token. */
export interface OpcionDeCuenta {
  idExterno: string;
  usuario: string;
  pagina: string;
  conectada: boolean;
}

/** Lo que se ve al conectar: la lista, y si el servidor ya tiene token o hay que pegarlo (`aviso` dice por qué). */
export interface OpcionesConexion {
  tokenDelServidor: boolean;
  usaTokenDelServidor: boolean;
  aviso: string | null;
  cuentas: OpcionDeCuenta[];
}
export const REDES_AUTO: readonly RedAuto[] = ['instagram', 'facebook', 'messenger', 'tiktok'];

export type EstadoCuenta = 'ACTIVA' | 'PAUSADA' | 'LIMITADA' | 'REQUIERE_RECONEXION';

export interface LimitesCuenta {
  privada_h?: number;
  dm_h?: number;
  publica_h?: number;
}

export interface CuentaAuto {
  id: string;
  red: RedAuto;
  usuario: string;
  estado: EstadoCuenta;
  /** Solo responde al equipo. Una cuenta nueva puede venir así; no es un requisito. */
  modo_prueba?: boolean;
  vence_en?: string | null;
  limites?: LimitesCuenta;
  /** Qué sabe hacer la red: `comentarios`, `mensajes`, `respuesta_publica`… Falso = la regla no se puede activar. */
  capacidades?: Record<string, boolean>;
  /** A qué hora vuelve a funcionar una cuenta `LIMITADA`. */
  reanuda_en?: string | null;
  /** El porqué del estado, ya en llano («cambió la contraseña: reconecta»). */
  motivo?: string | null;
  /** Cómo salió la última importación de conversaciones (la automática al conectar o el botón). */
  historial?: HistorialCuenta | null;
  /** «¿Qué hace esta cuenta?» (spec 016). Sin él, o en NINGUNO, la cuenta no contesta mensajes directos. */
  proposito?: PropositoCuenta;
}

/** Lo que una cuenta hace con un mensaje directo que ninguna regla atendió. NINGUNO es el valor por defecto. */
export type TipoProposito = 'NINGUNO' | 'EVENTO' | 'GENERICO' | 'SOLO_ENLACE' | 'HUMANO';

export interface PreguntaFrecuente {
  pregunta: string;
  respuesta: string;
}

export interface PropositoCuenta {
  tipo: TipoProposito;
  campana_id?: string | null;
  campana_nombre?: string | null;
  texto?: string | null;
  boton?: string | null;
  guia?: string | null;
  preguntas: PreguntaFrecuente[];
  /** false: ya no se puede cumplir (p. ej. su campaña se archivó) y la cuenta no contesta. */
  valido: boolean;
  motivo?: string | null;
}

/** Lo que se manda al cambiar el propósito. */
export interface PropositoEntrada {
  tipo: TipoProposito;
  campana_id?: string | null;
  texto?: string | null;
  boton?: string | null;
  guia?: string | null;
  preguntas?: PreguntaFrecuente[];
}

/** De qué campaña es una regla: la de cada cuenta donde actúa, una en especial, o ninguna. */
export type ModoCampana = 'CUENTA' | 'EXPLICITA' | 'NINGUNA';

export interface OpcionDeProposito {
  valor: TipoProposito;
  titulo: string;
  ayuda: string;
}

/** Las opciones de «¿Qué hace esta cuenta?», en palabras simples y en el orden en que se ofrecen. */
export const PROPOSITOS: readonly OpcionDeProposito[] = [
  { valor: 'EVENTO', titulo: 'Habla de un evento', ayuda: 'Contesta precio, fechas y lugar de una campaña y, para inscribirse, manda a WhatsApp.' },
  { valor: 'GENERICO', titulo: 'Responde con su propia guía', ayuda: 'Contesta solo con lo que tú escribes aquí: qué hace la cuenta y sus preguntas frecuentes. Si no sabe, pasa a una persona. Nunca inventa precios ni eventos.' },
  { valor: 'SOLO_ENLACE', titulo: 'Solo manda a WhatsApp', ayuda: 'Responde un mensaje fijo con el botón a WhatsApp. No usa inteligencia artificial.' },
  { valor: 'HUMANO', titulo: 'Lo atiende una persona', ayuda: 'Los mensajes quedan en la Bandeja esperando a una persona del equipo.' },
  { valor: 'NINGUNO', titulo: 'No contesta mensajes', ayuda: 'Los mensajes quedan guardados en el Registro, sin respuesta. Es lo más seguro mientras decides.' },
];

export function nombreDeProposito(tipo: TipoProposito | undefined): string {
  switch (tipo) {
    case 'EVENTO':
      return 'Habla de un evento';
    case 'GENERICO':
      return 'Responde con su propia guía';
    case 'SOLO_ENLACE':
      return 'Solo manda a WhatsApp';
    case 'HUMANO':
      return 'Lo atiende una persona';
    default:
      return 'Sin elegir';
  }
}

/** Una frase corta para la fila de la cuenta, con su tono. Un propósito que ya no sirve se dice como tal. */
export function propositoLegible(c: Pick<CuentaAuto, 'proposito'>): Legible {
  const p = c.proposito;
  if (!p || p.tipo === 'NINGUNO') return { texto: 'Sin elegir: no contesta mensajes', tono: 'aviso' };
  if (!p.valido) return { texto: 'No contesta: ' + (p.motivo ?? 'su configuración ya no sirve').replace(/\.$/, ''), tono: 'mal' };
  if (p.tipo === 'EVENTO') return { texto: 'Habla de «' + (p.campana_nombre ?? 'su campaña') + '»', tono: 'ok' };
  return { texto: nombreDeProposito(p.tipo), tono: 'ok' };
}

/** ¿Encenderla así dejaría los mensajes directos sin contestar? */
export function noContestaMensajes(c: Pick<CuentaAuto, 'proposito'>): boolean {
  return !c.proposito || c.proposito.tipo === 'NINGUNO' || !c.proposito.valido;
}

/** Última importación de conversaciones recientes de una cuenta. `aviso` va en lenguaje simple. */
export interface HistorialCuenta {
  estado: 'OK' | 'ERROR';
  en?: string | null;
  conversaciones: number;
  mensajes: number;
  aviso?: string | null;
}

/** Lo que devuelve «Traer conversaciones recientes»: ESPERA = se trajeron hace un momento. */
export interface ResultadoImportacion {
  estado: 'OK' | 'ERROR' | 'ESPERA';
  conversaciones: number;
  mensajesNuevos: number;
  mensajesRepetidos: number;
  aviso: string | null;
}

export type EstadoToken = 'OK' | 'POR_VENCER' | 'VENCIDO' | 'INVALIDO';

export interface Cupo {
  usados: number;
  tope: number;
}

export interface SaludCuenta {
  cuenta_id: string;
  token?: { estado: EstadoToken; vence_en?: string | null };
  webhook?: { suscrito: boolean; ultimo_evento_en?: string | null };
  cola?: { pendientes: number };
  cupo?: { privada?: Cupo; dm?: Cupo; publica?: Cupo; reanuda_en?: string | null };
  ultimo_error?: { texto: string; en?: string | null } | null;
  latido_en?: string | null;
  historial?: HistorialCuenta | null;
  /** `true` si el portero no respondió y esto es lo último que guardó el CRM. */
  desactualizada?: boolean;
}

export type Alcance = 'PUBLICACION' | 'TODAS' | 'PROXIMO' | 'ANUNCIO';
export type Disparador =
  | 'PALABRA_EN_COMENTARIO'
  | 'CUALQUIER_COMENTARIO'
  | 'PALABRA_EN_DM'
  | 'CUALQUIER_DM'
  | 'MENCION_EN_HISTORIA'
  | 'RESPUESTA_A_HISTORIA'
  | 'PALABRA_DE_DERIVACION';
export type ModoCoincidencia = 'PALABRA_EXACTA' | 'CONTIENE' | 'FRASE';

export interface BotonDm {
  titulo: string;
  /** Hoy el botón siempre abre el chat de WhatsApp con el código de la campaña (acción `PASAR_A_WHATSAPP`). */
  destino: 'WHATSAPP';
}

export type AccionRegla =
  | { tipo: 'RESPONDER_PUBLICO' }
  | { tipo: 'ENVIAR_DM'; texto: string; boton?: BotonDm | null }
  | { tipo: 'PASAR_A_WHATSAPP' }
  | { tipo: 'ETIQUETAR' }
  | { tipo: 'IGNORAR' }
  | { tipo: 'DERIVAR_HUMANO' };

export interface ParametrosRegla {
  palabras: string[];
  modo: ModoCoincidencia;
  excluir: string[];
}

export interface Regla {
  id: string;
  cuenta_id: string | null;
  alcance: Alcance;
  publicacion_externa?: string | null;
  publicacion_titulo?: string | null;
  disparador: Disparador;
  parametros: ParametrosRegla;
  acciones: AccionRegla[];
  prioridad: number;
  campana_id?: string | null;
  campana_nombre?: string | null;
  /** De qué campaña es (spec 016). Sin él: una en especial si hay `campana_id`, y si no, ninguna. */
  campana_modo?: ModoCampana;
  etiqueta?: string | null;
  variaciones: string[];
  activa: boolean;
}

/** Lo que se manda al crear o cambiar una regla: la regla sin lo que pone el CRM. */
export type ReglaNueva = Omit<Regla, 'id' | 'campana_nombre'>;

export interface Publicacion {
  id: string;
  titulo: string;
  tipo?: 'reel' | 'foto' | 'video' | 'carrusel' | 'historia' | string;
  publicada_en?: string | null;
}

export type ResultadoInteraccion = 'COINCIDIO' | 'NO_COINCIDIO' | 'IGNORADO' | 'DERIVADO';
export type PiernaPrivada = 'NA' | 'PENDIENTE' | 'ENVIADA' | 'FALLIDA' | 'INCIERTA' | 'SALTADA' | 'VENCIDA' | 'OMITIDA';
export type PiernaPublica = 'NA' | 'PENDIENTE' | 'ENVIADA' | 'FALLIDA' | 'INCIERTA' | 'SALTADA' | 'OMITIDA';

export interface Interaccion {
  id: string;
  ocurrio_en: string;
  cuenta_id?: string;
  /** `COMENTARIO`, `DM`… */
  tipo?: string;
  /** Texto de un tercero: se pinta siempre como texto. */
  texto?: string | null;
  publicacion_externa?: string | null;
  /** Título o texto corto de la publicación, si se conoce. */
  publicacion_titulo?: string | null;
  /** Usuario público de quien escribió (nunca el nombre real). */
  usuario?: string | null;
  regla_id?: string | null;
  resultado: ResultadoInteraccion;
  /** Código del porqué (`EXCLUIDO`…) o ya una frase. */
  motivo?: string | null;
  pierna_publica?: PiernaPublica;
  pierna_privada?: PiernaPrivada;
}

export interface FiltroInteracciones {
  cuenta?: string;
  publicacion?: string;
  q?: string;
  resultado?: ResultadoInteraccion | '';
}

export type TipoEvento = 'comentario' | 'mensaje';

export interface Decision {
  paso: string;
  resultado: string;
  motivo?: string | null;
}

/** Qué campaña ofrecería una cuenta y de dónde sale (de la regla o de la cuenta). */
export interface OfreceCampana {
  codigo: string;
  nombre?: string | null;
  origen: 'REGLA' | 'CUENTA';
}

export interface SimulacionDeCuenta {
  cuenta_id: string;
  usuario: string;
  red: string;
  proposito: TipoProposito;
  ofrece: OfreceCampana | null;
  aviso?: string | null;
}

export interface SimulacionDeMensaje {
  cuenta_id: string;
  usuario: string;
  red: string;
  proposito: TipoProposito;
  que_hace: string;
  ofrece: OfreceCampana | null;
}

/** El simulador completo: lo de la regla, lo de cada cuenta y qué pasa con un mensaje directo sin regla. */
export interface SimulacionCompleta {
  decisiones: Decision[];
  por_cuenta: SimulacionDeCuenta[];
  mensaje_directo: SimulacionDeMensaje[];
}

export interface EtapaEmbudo {
  etapa: 'COMENTARIO' | 'DM' | 'WHATSAPP' | 'INSCRIPCION' | 'ASISTENCIA' | string;
  personas: number | null;
}

export interface EmbudoPublicacion {
  id: string;
  titulo?: string | null;
  etapas: EtapaEmbudo[];
}

export interface Embudo {
  /** Las etapas sumadas de todas las publicaciones que vinieron. */
  etapas: EtapaEmbudo[];
  publicaciones: EmbudoPublicacion[];
}

export interface Puente {
  enlace: string;
  /** PNG en base64, sin el prefijo `data:`. */
  qr_png?: string | null;
  /** Cuántas personas entraron por este enlace (el CRM aún no lo manda: sale «sin conteo»). */
  entradas?: number | null;
}

// ------------------------------------------------------------------ palabras llanas

export const NOMBRE_RED: Record<RedAuto, string> = {
  instagram: 'Instagram',
  facebook: 'Facebook',
  messenger: 'Messenger',
  tiktok: 'TikTok',
};

export function nombreRed(red: string | null | undefined): string {
  return NOMBRE_RED[(red ?? '') as RedAuto] ?? (red ? red.charAt(0).toUpperCase() + red.slice(1) : 'Red');
}

export interface Legible {
  texto: string;
  tono: 'neutro' | 'ok' | 'info' | 'aviso' | 'mal';
}

export function estadoDeCuenta(e: EstadoCuenta): Legible {
  switch (e) {
    case 'ACTIVA':
      return { texto: 'Funciona', tono: 'ok' };
    case 'PAUSADA':
      return { texto: 'Apagada', tono: 'neutro' };
    case 'LIMITADA':
      return { texto: 'Descansando', tono: 'aviso' };
    case 'REQUIERE_RECONEXION':
      return { texto: 'Pide volver a conectarla', tono: 'mal' };
    default:
      return { texto: String(e), tono: 'neutro' };
  }
}

/** ¿Está encendida? `LIMITADA` sigue encendida: solo descansa un rato. */
export const estaEncendida = (e: EstadoCuenta): boolean => e === 'ACTIVA' || e === 'LIMITADA';

export function estadoDeToken(e: EstadoToken | undefined): Legible {
  switch (e) {
    case 'OK':
      return { texto: 'Vigente', tono: 'ok' };
    case 'POR_VENCER':
      return { texto: 'Vence pronto', tono: 'aviso' };
    case 'VENCIDO':
      return { texto: 'Venció', tono: 'mal' };
    case 'INVALIDO':
      return { texto: 'Ya no sirve', tono: 'mal' };
    default:
      return { texto: 'Sin dato', tono: 'neutro' };
  }
}

export const MODOS: readonly { valor: ModoCoincidencia; etiqueta: string; ayuda: string }[] = [
  { valor: 'PALABRA_EXACTA', etiqueta: 'La palabra sola', ayuda: 'Responde si la palabra aparece sola: «catálogo», «CATÁLOGO!!», «catálogo 😍».' },
  { valor: 'CONTIENE', etiqueta: 'Que la contenga', ayuda: 'Responde si el texto incluye la palabra, aunque venga dentro de otras: «catalogos».' },
  { valor: 'FRASE', etiqueta: 'La frase completa', ayuda: 'Responde solo si aparece la frase tal cual, con las palabras en ese orden.' },
];

export function etiquetaModo(m: ModoCoincidencia): string {
  return MODOS.find((x) => x.valor === m)?.etiqueta ?? m;
}

const RESULTADOS: Record<ResultadoInteraccion, Legible> = {
  COINCIDIO: { texto: 'Respondió', tono: 'ok' },
  NO_COINCIDIO: { texto: 'No era para una regla', tono: 'neutro' },
  IGNORADO: { texto: 'No respondió', tono: 'aviso' },
  DERIVADO: { texto: 'Pasó a una persona', tono: 'info' },
};

export function resultadoLegible(r: ResultadoInteraccion): Legible {
  return RESULTADOS[r] ?? { texto: String(r), tono: 'neutro' };
}

/** Los códigos de motivo que da el portero, en palabras de la consola. */
const MOTIVOS: Record<string, string> = {
  COINCIDIO: 'El comentario tenía la palabra de la regla.',
  SIN_COINCIDENCIA: 'El comentario no tenía ninguna de las palabras de la regla.',
  NO_COINCIDE: 'El comentario no tenía ninguna de las palabras de la regla.',
  EXCLUIDO: 'Tenía una de las palabras que la regla pide no atender.',
  SIN_REGLA: 'No había ninguna regla activa para esta publicación.',
  PROPIO: 'Lo escribió la propia cuenta, así que no se responde.',
  ECO: 'Era el eco de un mensaje que la cuenta ya había enviado.',
  ELIMINADO: 'La persona borró el comentario antes de que pudiéramos responder.',
  YA_RESPONDIDO: 'Ya se le había respondido a este comentario.',
  CUPO_AGOTADO: 'La cuenta llegó a su tope de mensajes por hora. Responde cuando vuelva a tener cupo.',
  CUENTA_PAUSADA: 'La cuenta estaba apagada.',
  MODO_PRUEBA: 'La cuenta solo responde al equipo y esta persona no es del equipo.',
  VENTANA_CERRADA: 'Pasó el plazo que la red da para escribir a esta persona.',
  BAJA: 'La persona pidió no recibir más mensajes.',
  PERMISO: 'La red no dejó enviar el mensaje. Hay que volver a conectar la cuenta.',
  TOKEN_INVALIDO: 'La red no dejó enviar el mensaje. Hay que volver a conectar la cuenta.',
  RECHAZADO: 'La red rechazó el mensaje.',
  INCIERTO: 'No sabemos si el mensaje salió: la red no lo confirmó.',
};

export function motivoLegible(motivo: string | null | undefined): string {
  const m = (motivo ?? '').trim();
  if (!m) return 'Sin más detalle.';
  if (MOTIVOS[m]) return MOTIVOS[m];
  // Un texto ya escrito en llano (tiene espacios) se deja tal cual; un código desconocido no se enseña crudo.
  return /\s/.test(m) ? m : 'Sin más detalle.';
}

export function piernaPrivadaLegible(p: PiernaPrivada | undefined): Legible | null {
  switch (p) {
    case 'ENVIADA':
      return { texto: 'Mensaje privado enviado', tono: 'ok' };
    case 'PENDIENTE':
      return { texto: 'Mensaje privado en cola', tono: 'info' };
    case 'FALLIDA':
      return { texto: 'El mensaje privado no salió', tono: 'mal' };
    case 'INCIERTA':
      return { texto: 'No sabemos si el mensaje privado salió', tono: 'aviso' };
    case 'SALTADA':
    case 'OMITIDA':
      return { texto: 'Mensaje privado omitido', tono: 'neutro' };
    case 'VENCIDA':
      return { texto: 'El mensaje privado llegó tarde', tono: 'aviso' };
    default:
      return null;
  }
}

export function piernaPublicaLegible(p: PiernaPublica | undefined): Legible | null {
  switch (p) {
    case 'ENVIADA':
      return { texto: 'Respuesta pública publicada', tono: 'ok' };
    case 'PENDIENTE':
      return { texto: 'Respuesta pública en cola', tono: 'info' };
    case 'FALLIDA':
      return { texto: 'La respuesta pública no salió', tono: 'mal' };
    case 'INCIERTA':
      return { texto: 'No sabemos si la respuesta pública salió', tono: 'aviso' };
    case 'SALTADA':
    case 'OMITIDA':
      return { texto: 'Respuesta pública omitida', tono: 'neutro' };
    default:
      return null;
  }
}

/**
 * Qué puede hacer la persona del equipo. Nunca hay «reenviar»: si no sabemos si salió (`INCIERTA`) o ya salió,
 * volver a mandarlo duplicaría el mensaje (data-model: «INCIERTA y ENVIADA no se reenvían»).
 */
export function accionSugerida(i: Pick<Interaccion, 'resultado' | 'pierna_privada' | 'pierna_publica' | 'motivo'>): string | null {
  if (i.pierna_privada === 'INCIERTA') {
    return 'Mira en la app de la red si la persona recibió el mensaje. No lo reenviamos solos para no mandarlo dos veces.';
  }
  if (i.pierna_privada === 'FALLIDA') {
    return 'Escríbele tú desde la Bandeja o desde la app de la red. Si pasa con varias personas, revisa la cuenta en «Salud».';
  }
  if (i.pierna_privada === 'VENCIDA') {
    return 'Ya pasó el plazo para escribirle en privado. Si te interesa, respóndele en el comentario.';
  }
  if (i.motivo === 'CUPO_AGOTADO') return 'Se atenderá sola cuando la cuenta vuelva a tener cupo.';
  if (i.motivo === 'PERMISO' || i.motivo === 'TOKEN_INVALIDO') return 'Vuelve a conectar la cuenta en «Cuentas».';
  if (i.resultado === 'IGNORADO' && i.motivo === 'EXCLUIDO') {
    return 'Si querías atenderlo, quita esa palabra de «No responder si dice» en la regla.';
  }
  return null;
}

export const ETAPAS_EMBUDO: Record<string, string> = {
  COMENTARIO: 'Comentaron',
  DM: 'Les escribimos en privado',
  WHATSAPP: 'Pasaron a WhatsApp',
  INSCRIPCION: 'Se inscribieron',
  ASISTENCIA: 'Asistieron',
};
