import type { TonoEtiqueta } from '../../shared/ui/etiqueta';
import type {
  ConversacionBandejaApi,
  EstadoAtencion,
  EstadoConversacion,
  FalloBandeja,
  MensajeBandeja,
} from '../../core/conversaciones/bandeja-api';

/**
 * Cómo se ve y se dice lo que manda el bot en la pestaña «Bandeja» de Conversaciones.
 *
 * Portado de la bandeja aparte, ya retirada (`presentation.ts`) y pasado a palabras de
 * la consola, para alguien que no sabe qué es un «estado de ejecución». Funciones puras: la vista
 * solo las pinta. El texto de los mensajes se devuelve tal cual y Angular lo pinta como texto:
 * nunca se interpreta como HTML.
 */

/** El máximo de WhatsApp para un mensaje de texto; el bot aplica el mismo. */
export const MAX_TEXTO_BANDEJA = 4096;

// ------------------------------------------------------------------ estado de la conversación

export interface EstadoLegible {
  texto: string;
  tono: TonoEtiqueta;
}

const ESTADOS: Record<EstadoConversacion, EstadoLegible> = {
  AUTOMATICA: { texto: 'Bot', tono: 'neutro' },
  PENDIENTE_HUMANO: { texto: 'Espera', tono: 'aviso' },
  TOMADA: { texto: 'Equipo', tono: 'info' },
  CERRADA: { texto: 'Resuelta', tono: 'ok' },
};

export function estadoConversacion(state: EstadoConversacion, importada = false): EstadoLegible {
  // Traída de Meta y sin mensajes en vivo: el bot no la atiende, aunque su estado diga AUTOMATICA.
  if (importada && state === 'AUTOMATICA') return { texto: 'Importada', tono: 'neutro' };
  return ESTADOS[state] ?? { texto: state, tono: 'neutro' };
}

/**
 * Spec 045: la conversación de un postulante que empezó el bot (EX lo vinculó por el portal sin que escribiera
 * antes) se distingue de un lead y de un postulante que escribió primero.
 */
export function etiquetaPostulante(
  c: Pick<ConversacionBandejaApi, 'postulante' | 'iniciada_por_bot'>,
): string | null {
  if (c.iniciada_por_bot) return 'Postulante · la empezó el bot';
  return c.postulante ? 'Postulante' : null;
}

/** El teléfono como se lee: el bot lo da en dígitos (`51999888777` → `+51 999 888 777`). */
export function telefonoLegible(interlocutor: string): string {
  const d = interlocutor.replace(/\D/g, '');
  if (d.length === 11 && d.startsWith('51')) return `+51 ${d.slice(2, 5)} ${d.slice(5, 8)} ${d.slice(8)}`;
  return d ? `+${d}` : interlocutor;
}

// ------------------------------------------------------------------ mensajes

type Datos = Record<string, unknown>;
const objeto = (v: unknown): Datos | null => (v && typeof v === 'object' && !Array.isArray(v) ? (v as Datos) : null);
const texto = (v: unknown): string | null => (typeof v === 'string' && v.trim() ? v : null);

/** `recordatorio_evento` → `Recordatorio evento`. */
function nombreLegible(nombre: unknown): string {
  const t = typeof nombre === 'string' ? nombre.replace(/[_-]+/g, ' ').trim() : '';
  return t ? t.charAt(0).toUpperCase() + t.slice(1) : 'sin nombre';
}

/**
 * Lo que dice un mensaje. Lo que manda la persona llega como lo da WhatsApp (`text.body`,
 * `interactive.button_reply`…); lo que manda el bot o la consola, con el formato de envío del bot
 * (`body`, `template`…). Lo que no es texto se describe en una frase.
 */
export function cuerpoMensaje(m: Pick<MensajeBandeja, 'content' | 'plantilla'>): string {
  const c = objeto(m.content) ?? {};
  const tipo = c['type'];

  const directo = texto(c['body']) ?? texto(objeto(c['text'])?.['body']) ?? texto(c['text']) ?? texto(c['texto']);
  if (directo) return directo;

  const interactivo = objeto(c['interactive']);
  if (interactivo) {
    const eleccion = objeto(interactivo['button_reply']) ?? objeto(interactivo['list_reply']);
    const titulo = texto(eleccion?.['title']);
    if (titulo) return `Eligió: ${titulo}`;
    if (interactivo['type'] === 'nfm_reply') return 'Llenó un formulario';
    return 'Respondió con un botón';
  }
  const boton = objeto(c['button']);
  if (texto(boton?.['text'])) return `Eligió: ${boton!['text']}`;

  if (tipo === 'template') return texto(m.plantilla?.texto) ?? `Plantilla: ${nombreLegible(c['name'])}`;

  const ubicacion = objeto(c['location']) ?? (tipo === 'location' ? c : null);
  if (ubicacion) {
    const partes = [texto(ubicacion['name']), texto(ubicacion['address'])].filter(Boolean);
    return partes.length ? `Ubicación: ${partes.join(' · ')}` : 'Ubicación';
  }

  const leyenda = texto(c['caption']) ?? texto(objeto(c['image'])?.['caption']);
  if (tipo === 'image' || objeto(c['image'])) return leyenda ? `Imagen: ${leyenda}` : 'Imagen';
  if (tipo === 'audio' || objeto(c['audio'])) return 'Audio';
  if (tipo === 'video' || objeto(c['video'])) return leyenda ? `Video: ${leyenda}` : 'Video';
  if (tipo === 'document' || objeto(c['document'])) return 'Documento';
  if (tipo === 'sticker' || objeto(c['sticker'])) return 'Sticker';
  const reaccion = objeto(c['reaction']);
  if (reaccion) return texto(reaccion['emoji']) ? `Reaccionó con ${reaccion['emoji']}` : 'Quitó su reacción';
  if (tipo === 'interactive') return 'Mensaje con botones';
  return 'Mensaje sin texto';
}

/** El nombre de la plantilla, para rotular su texto; `null` si no es una plantilla o si el cuerpo ya dice su nombre. */
export function rotuloPlantilla(m: Pick<MensajeBandeja, 'content' | 'plantilla'>): string | null {
  return texto(m.plantilla?.texto) ? `Plantilla: ${nombreLegible(objeto(m.content)?.['name'])}` : null;
}

/** El texto de un mensaje, para copiarlo: de un archivo, su leyenda. Nulo si no hay nada que copiar. */
export function textoCopiable(m: MensajeBandeja): string | null {
  return (medioDeMensaje(m) ? leyendaDeMedio(m) : cuerpoMensaje(m))?.trim() || null;
}

/** Los botones u opciones que llevaba un mensaje del bot, para verlos debajo del texto. */
export function opcionesMensaje(m: Pick<MensajeBandeja, 'content' | 'plantilla'>): string[] {
  if (m.plantilla?.botones?.length) return m.plantilla.botones;
  const c = objeto(m.content) ?? {};
  const lista = [...(Array.isArray(c['buttons']) ? c['buttons'] : []), ...(Array.isArray(c['rows']) ? c['rows'] : [])];
  return lista.map((b) => texto(objeto(b)?.['title'])).filter((t): t is string => t !== null);
}

/** ¿Lo escribió el dueño del número desde su celular (eco, spec 025)? */
export function esEco(m: Partial<Pick<MensajeBandeja, 'content' | 'eco'>>): boolean {
  return m.eco === true || objeto(m.content)?.['eco'] === true;
}

/** ¿Está «atendida desde el celular»: el dueño escribió y el bot no contesta todavía (`celular_hasta`)? */
export function atendidaDesdeCelular(c: Pick<ConversacionBandejaApi, 'celular_hasta'>, ahora: number): boolean {
  const hasta = c.celular_hasta ? Date.parse(c.celular_hasta) : Number.NaN;
  return Number.isFinite(hasta) && hasta > ahora;
}

/** ¿Viene del historial que se trajo de Meta (no es un mensaje nuevo)? */
export function esImportado(m: Partial<Pick<MensajeBandeja, 'content'>>): boolean {
  return objeto(m.content)?.['importado'] === true;
}

/** Quién escribió: la persona, la cuenta (en lo importado), el bot o el equipo. */
export function autorMensaje(m: Pick<MensajeBandeja, 'direction' | 'source'> & Partial<Pick<MensajeBandeja, 'content' | 'eco'>>): string {
  if (m.direction === 'ENTRANTE') return 'La persona';
  if (esEco(m)) return 'Equipo del número';
  if (esImportado(m)) return 'La cuenta';
  switch (m.source) {
    case 'MANUAL':
      return 'El equipo';
    case 'CAMPANA':
      return 'Campaña';
    case 'POSTULACION':
      return 'Aviso de postulación';
    default:
      return 'Bot';
  }
}

// ------------------------------------------------------------------ como en WhatsApp (spec 052)

const LIMA = { timeZone: 'America/Lima' } as const;
const HORA = new Intl.DateTimeFormat('es-PE', { ...LIMA, hour: '2-digit', minute: '2-digit', hour12: false });
const DIA_SEMANA = new Intl.DateTimeFormat('es-PE', { ...LIMA, weekday: 'long' });
const DIA_LARGO = new Intl.DateTimeFormat('es-PE', { ...LIMA, weekday: 'long', day: 'numeric', month: 'long' });
const DIA_CORTO = new Intl.DateTimeFormat('es-PE', { ...LIMA, day: '2-digit', month: '2-digit', year: '2-digit' });
const CLAVE_DIA = new Intl.DateTimeFormat('en-CA', LIMA);

/** El día de Lima de un instante, para comparar: `2026-12-16`. */
export function claveDeDia(instante: string | number): string {
  const d = new Date(instante);
  return Number.isNaN(d.getTime()) ? '' : CLAVE_DIA.format(d);
}

function diasAtras(instante: string, ahora: number): number {
  return Math.round((Date.parse(`${claveDeDia(ahora)}T00:00:00Z`) - Date.parse(`${claveDeDia(instante)}T00:00:00Z`)) / 86_400_000);
}

const mayuscula = (t: string) => t.charAt(0).toUpperCase() + t.slice(1);

/** La hora de un mensaje, en Lima: «10:41». */
export function horaDeMensaje(instante: string | null | undefined): string {
  return instante && claveDeDia(instante) ? HORA.format(new Date(instante)) : '';
}

/** La hora en la lista: «10:41» si es de hoy, «Ayer», el día de la semana o la fecha. */
export function horaDeLista(instante: string | null | undefined, ahora: number): string {
  if (!instante || !claveDeDia(instante)) return '';
  const dias = diasAtras(instante, ahora);
  if (dias <= 0) return HORA.format(new Date(instante));
  if (dias === 1) return 'Ayer';
  return dias < 7 ? mayuscula(DIA_SEMANA.format(new Date(instante))) : DIA_CORTO.format(new Date(instante));
}

/** El separador de días del hilo, como en WhatsApp: «Hoy», «Ayer», «Lunes» o, desde hace una semana, «Lunes, 14 de diciembre». */
export function diaDeMensaje(instante: string, ahora: number): string {
  const dias = diasAtras(instante, ahora);
  if (dias <= 0) return 'Hoy';
  if (dias === 1) return 'Ayer';
  return mayuscula((dias < 7 ? DIA_SEMANA : DIA_LARGO).format(new Date(instante)));
}

/** Desde cuántos minutos antes de que cierre la ventana de 24 h se avisa. */
export const AVISO_VENTANA_MIN = 120;

/** Cuántos minutos quedan para escribir libremente; `null` si la ventana ya cerró o nunca se abrió. */
export function minutosDeVentana(hasta: string | null | undefined, ahora: number): number | null {
  return ventanaAbierta(hasta, ahora) ? Math.max(1, Math.floor((Date.parse(hasta!) - ahora) / 60_000)) : null;
}

/** «52 min» o «23 h». */
export function duracionCorta(minutos: number): string {
  return minutos < 60 ? `${minutos} min` : `${Math.floor(minutos / 60)} h`;
}

export interface VistaPrevia {
  /** «Bot: …»: lo mandó el bot. Lo del equipo lleva solo las palomitas, como en WhatsApp. */
  bot: boolean;
  texto: string;
  entrega: EstadoEntrega | null;
}

/** La segunda línea de cada chat: lo último que se dijo. */
export function vistaPrevia(m: MensajeBandeja | null | undefined): VistaPrevia | null {
  if (!m) return null;
  const propio = m.direction === 'SALIENTE';
  const equipo = m.source === 'MANUAL' || esEco(m) || esImportado(m);
  const cuerpo = cuerpoMensaje(m).replace(/\s+/g, ' ');
  return { bot: propio && !equipo, texto: cuerpo === 'Audio' && m.content['type'] === 'audio' ? 'Nota de voz' : cuerpo, entrega: propio && equipo ? estadoEntrega(m) : null };
}

/** Un trozo de un mensaje: texto, enlace, o el *negrita* y _cursiva_ de WhatsApp. */
export interface ParteDeTexto {
  tipo: 'texto' | 'enlace' | 'negrita' | 'cursiva';
  texto: string;
}

const FORMATO = /(https?:\/\/[^\s<>"]+[^\s<>".,;:!?)\]'»*_])|(?<![\p{L}\p{N}*])\*(?=\S)([^*\n]+?)(?<=\S)\*(?![\p{L}\p{N}*])|(?<![\p{L}\p{N}_])_(?=\S)([^_\n]+?)(?<=\S)_(?![\p{L}\p{N}_])/gu;

/** El texto en trozos, para pintarlo sin interpretar HTML. Solo `http` y `https` son enlaces. */
export function partesDeTexto(entero: string): ParteDeTexto[] {
  const partes: ParteDeTexto[] = [];
  let desde = 0;
  for (const m of entero.matchAll(FORMATO)) {
    if (m.index > desde) partes.push({ tipo: 'texto', texto: entero.slice(desde, m.index) });
    partes.push(m[1] ? { tipo: 'enlace', texto: m[1] } : m[2] ? { tipo: 'negrita', texto: m[2] } : { tipo: 'cursiva', texto: m[3] });
    desde = m.index + m[0].length;
  }
  if (desde < entero.length) partes.push({ tipo: 'texto', texto: entero.slice(desde) });
  return partes;
}

/** El color de un número (1 a 6): siempre el mismo mientras no cambie la lista de números. */
export function colorDeNumero(numeros: readonly { id: string }[], cuentaId: string | null | undefined): number | null {
  const i = numeros.findIndex((n) => n.id === cuentaId);
  return i < 0 ? null : (i % 6) + 1;
}

/** Dos letras para el cuadro de un número: «Kelin Merma» → «KM», «Ventas» → «VE». */
export function siglasDeNumero(nombre: string | null | undefined): string {
  const palabras = (nombre ?? '').trim().split(/\s+/).filter((p) => /[\p{L}\p{N}]/u.test(p));
  if (!palabras.length) return '#';
  return (palabras.length === 1 ? palabras[0].slice(0, 2) : palabras[0][0] + palabras[1][0]).toLocaleUpperCase('es-PE');
}

// ------------------------------------------------------------------ estado de entrega

export type ClaveEntrega = 'enviando' | 'aceptado' | 'entregado' | 'leido' | 'no-salio' | 'sin-confirmar';

export interface EstadoEntrega {
  clave: ClaveEntrega;
  texto: string;
  /** Va SIEMPRE junto al texto: nunca solo el color ni solo las palomitas. */
  simbolo: string;
  tono: TonoEtiqueta;
  /** Para `title`: qué quiere decir, en una frase. */
  ayuda: string;
  /** El envío no llegó o no se sabe: se marca distinto en el hilo. */
  problema: boolean;
}

const ENTREGA: Record<ClaveEntrega, EstadoEntrega> = {
  enviando: {
    clave: 'enviando', texto: 'Enviando', simbolo: '…', tono: 'neutro', problema: false,
    ayuda: 'El bot lo está mandando a WhatsApp.',
  },
  aceptado: {
    clave: 'aceptado', texto: 'Aceptado', simbolo: '✓', tono: 'neutro', problema: false,
    ayuda: 'WhatsApp lo recibió. Todavía no confirma que llegó a su teléfono.',
  },
  entregado: {
    clave: 'entregado', texto: 'Entregado', simbolo: '✓✓', tono: 'ok', problema: false,
    ayuda: 'Llegó a su teléfono.',
  },
  leido: {
    clave: 'leido', texto: 'Leído', simbolo: '✓✓', tono: 'info', problema: false,
    ayuda: 'Lo abrió y lo leyó.',
  },
  'no-salio': {
    clave: 'no-salio', texto: 'No salió', simbolo: '!', tono: 'mal', problema: true,
    ayuda: 'WhatsApp no lo entregó. Puedes volver a escribirle.',
  },
  'sin-confirmar': {
    clave: 'sin-confirmar', texto: 'Sin confirmar', simbolo: '?', tono: 'aviso', problema: true,
    ayuda: 'No sabemos si salió. No se reenvía solo: revisa antes de volver a escribir.',
  },
};

/**
 * El estado de un mensaje que salió. «Aceptado» no es «Entregado»: lo primero solo dice que
 * WhatsApp lo recibió para mandarlo. Manda lo que dijo WhatsApp (`delivery`) sobre lo que hizo el
 * bot (`execution`), porque es más reciente. Los mensajes de la persona no tienen estado.
 */
export function estadoEntrega(m: Pick<MensajeBandeja, 'direction' | 'execution' | 'delivery'>): EstadoEntrega | null {
  if (m.direction !== 'SALIENTE') return null;
  switch (m.delivery) {
    case 'read':
      return ENTREGA.leido;
    case 'delivered':
      return ENTREGA.entregado;
    case 'failed':
      return ENTREGA['no-salio'];
    case 'sent':
      return ENTREGA.aceptado;
  }
  switch (m.execution) {
    case 'PENDIENTE':
    case 'DESPACHANDO':
      return ENTREGA.enviando;
    case 'ACEPTADO':
      return ENTREGA.aceptado;
    case 'RECHAZADO':
      return ENTREGA['no-salio'];
    case 'INCIERTO':
      return ENTREGA['sin-confirmar'];
    default:
      return null;
  }
}

// ------------------------------------------------------------------ responder

/** ¿La ventana de 24 h sigue abierta? Sin fecha (nunca escribió) cuenta como cerrada. */
export function ventanaAbierta(ventanaHasta: string | null | undefined, ahora: number): boolean {
  if (!ventanaHasta) return false;
  const hasta = Date.parse(ventanaHasta);
  return Number.isFinite(hasta) && hasta > ahora;
}

/** La toma vale para responder: es nuestra, está tomada, trae la prueba y no cambió nada desde entonces. */
export function tomaVigente(
  conversacion: Pick<ConversacionBandejaApi, 'state' | 'revision' | 'responsable'>,
  atencion: EstadoAtencion | null,
): boolean {
  return (
    !!atencion &&
    conversacion.state === 'TOMADA' &&
    conversacion.responsable !== 'OTRA_PERSONA' &&
    atencion.state === 'TOMADA' &&
    atencion.revision === conversacion.revision &&
    !!atencion.subject_ref &&
    !!atencion.authorization_ref
  );
}

/** Caracteres como los cuenta WhatsApp (un emoji es uno), sin los espacios de los bordes. */
export function largoTexto(borrador: string): number {
  return Array.from(borrador.trim()).length;
}

// ------------------------------------------------------------------ errores

const POR_CODIGO: Record<string, string> = {
  revision_obsoleta:
    'La conversación cambió mientras tanto (llegó un mensaje o alguien hizo algo). Ya la actualizamos: revisa y vuelve a intentarlo.',
  responsable_ajeno: 'La tiene otra persona del equipo. No se envió nada.',
  operador_no_responsable: 'Primero toma la conversación para poder responder.',
  responsable_requerido: 'Primero toma la conversación.',
  despacho_pendiente: 'Hay un mensaje saliendo ahora mismo. Espera unos segundos y vuelve a intentarlo.',
  idempotencia_conflicto: 'Esa acción ya se había hecho con otros datos. Actualiza la conversación y vuelve a intentarlo.',
  ventana_cerrada:
    'Pasaron más de 24 horas desde su último mensaje: WhatsApp solo deja escribirle con una plantilla aprobada.',
  plantilla_no_aprobada: 'Esa plantilla ya no está aprobada por WhatsApp. Elige otra.',
  finalidad_plantilla_invalida: 'Esa plantilla es de campañas, no sirve para responder. Elige una de atención.',
  variables_plantilla_invalidas: 'Faltan datos de la plantilla. Llena todos los campos.',
  sin_autorizacion: 'El permiso para responder venció. Ya actualizamos la conversación: vuelve a pulsar «Enviar».',
  autorizacion_caducada: 'El permiso para responder venció. Ya actualizamos la conversación: vuelve a pulsar «Enviar».',
  autorizacion_obsoleta: 'El permiso para responder cambió. Ya actualizamos la conversación: vuelve a pulsar «Enviar».',
  sujeto_no_acreditado: 'La persona escribió algo nuevo. Léelo y vuelve a pulsar «Enviar».',
  solicitud_caducada: 'El envío tardó demasiado y venció. Vuelve a intentarlo.',
  vigencia_invalida: 'El envío tardó demasiado y venció. Vuelve a intentarlo.',
  baja: 'Esta persona pidió no recibir más mensajes. No se le puede escribir.',
  tope: 'Ya se le enviaron muchos mensajes en la última hora. Espera un rato antes de escribirle otra vez.',
  cuenta_pausada: 'El bot está pausado para este número.',
  otro_dueno: 'Este número no lo atiende el bot nuevo ahora mismo.',
  conversacion_no_disponible: 'Esa conversación ya no existe.',
  contenido_invalido: 'El mensaje no tiene un formato que WhatsApp acepte.',
};

/** El fallo en palabras de la consola: por el código del bot si se conoce, si no por cómo falló. */
export function textoDeFallo(fallo: Pick<FalloBandeja, 'codigo' | 'message'>): string {
  return (fallo.codigo && POR_CODIGO[fallo.codigo]) || fallo.message;
}

// ------------------------------------------------------------------ archivos (spec 048)

export type TipoMedio = 'imagen' | 'sticker' | 'video' | 'audio' | 'documento';

export interface MedioMensaje {
  tipo: TipoMedio;
  /** El nombre del archivo, solo en los documentos. */
  nombre: string | null;
}

const CLAVES_MEDIO: readonly [string, TipoMedio][] = [
  ['image', 'imagen'], ['sticker', 'sticker'], ['video', 'video'], ['audio', 'audio'], ['document', 'documento'],
];

/**
 * El archivo que trae un mensaje ENTRANTE (imagen, sticker, video, audio o documento), o `null` si no trae ninguno o si lo
 * mandó el bot o el equipo (de esos no hay nada que bajar de Meta).
 */
export function medioDeMensaje(m: Pick<MensajeBandeja, 'content' | 'direction'>): MedioMensaje | null {
  if (m.direction !== 'ENTRANTE') return null;
  const c = objeto(m.content) ?? {};
  for (const [clave, tipo] of CLAVES_MEDIO) {
    if (c['type'] === clave || objeto(c[clave])) {
      return { tipo, nombre: tipo === 'documento' ? (texto(objeto(c[clave])?.['filename']) ?? texto(c['filename'])) : null };
    }
  }
  return null;
}

/** La leyenda que acompaña a un archivo, si la hay. */
export function leyendaDeMedio(m: Pick<MensajeBandeja, 'content'>): string | null {
  const c = objeto(m.content) ?? {};
  for (const [clave] of CLAVES_MEDIO) {
    const l = texto(objeto(c[clave])?.['caption']);
    if (l) return l;
  }
  return texto(c['caption']);
}

/** Dónde el CRM sirve el archivo de un mensaje entrante (la misma sesión: sirve en `<img>` y `<video>`). */
export function urlDeMedio(conversacionId: string, mensajeId: string): string {
  return `/api/bandeja/conversaciones/${encodeURIComponent(conversacionId)}/mensajes/${encodeURIComponent(mensajeId)}/medio`;
}
