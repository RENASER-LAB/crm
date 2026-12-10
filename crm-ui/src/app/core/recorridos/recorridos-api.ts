import { HttpClient, HttpErrorResponse, HttpHeaders } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import type {
  CalendarioContacto,
  CalendarioContactoCambio,
  ConversacionBotCampana,
  ConversacionBotFalta,
  ConversacionBotValidacion,
  ConversacionBotVersion,
  DecisionCalendario,
  PaginaDecisionesCalendario,
  RecorridoDefinicion,
  RecorridoOpcion,
  RecorridoPaso,
  RecorridoPersona,
  RecorridoSeguimiento,
  RecorridoSeguimientoPaso,
} from '../api/models';

export type {
  CalendarioContacto,
  CalendarioContactoCambio,
  ConversacionBotCampana,
  ConversacionBotFalta,
  ConversacionBotValidacion,
  ConversacionBotVersion,
  DecisionCalendario,
  PaginaDecisionesCalendario,
  RecorridoDefinicion,
  RecorridoOpcion,
  RecorridoPaso,
  RecorridoPersona,
  RecorridoSeguimiento,
  RecorridoSeguimientoPaso,
};

/**
 * La conversación del bot por campaña (spec 012). En la pantalla se dice «conversación del bot»: las palabras
 * «recorrido», «nodo» o «versión vigente» no salen del código. Contrato: `specs/012-flujos-por-campana/contracts`.
 *
 * Toda escritura lleva `Idempotency-Key` (UUIDv7, `shared/id.ts`): un reintento lleva la misma clave y el mismo cuerpo.
 */

export type TipoConversacion = 'GRATUITO' | 'PAGADO';
export type AccionTipo = RecorridoOpcion['accion']['tipo'];
export type CampoDato = NonNullable<RecorridoOpcion['accion']['campo']>;

/** Un 409/422 del servidor, con sus palabras y, si vienen, la conversación como está ahora y lo que falta. */
export class ErrorConversacion extends Error {
  constructor(
    readonly status: number,
    readonly codigo: string | null,
    mensaje: string,
    readonly faltas: ConversacionBotFalta[] = [],
    readonly actual: ConversacionBotCampana | null = null,
  ) {
    super(mensaje);
  }
}

/** 409/422 → `ErrorConversacion`; el 502 de la credencial del bot, con su frase; lo demás, tal cual. */
export function traducirErrorConversacion(e: unknown): unknown {
  if (!(e instanceof HttpErrorResponse)) return e;
  const c = (e.error ?? {}) as { detail?: unknown; code?: unknown; codigo?: unknown; faltas?: unknown; actual?: unknown };
  const detalle = typeof c.detail === 'string' ? c.detail : '';
  if (e.status === 502 && (c.code === 'bandeja_credencial' || c.codigo === 'bandeja_credencial' || JSON.stringify(e.error ?? '').includes('bandeja_credencial'))) {
    return new ErrorConversacion(502, 'bandeja_credencial', 'No se pudo guardar: falta un permiso del bot.');
  }
  if (e.status === 409 || e.status === 422) {
    return new ErrorConversacion(
      e.status,
      typeof c.code === 'string' ? c.code : null,
      detalle || (e.status === 409 ? 'Otra persona cambió esto antes. Se cargó lo último.' : 'Revisa lo marcado.'),
      Array.isArray(c.faltas) ? (c.faltas as ConversacionBotFalta[]) : [],
      (c.actual as ConversacionBotCampana | undefined) ?? null,
    );
  }
  return e;
}

function conClave(clave: string): { headers: HttpHeaders } {
  return { headers: new HttpHeaders({ 'Idempotency-Key': clave }) };
}

async function traducido<T>(p: Promise<T>): Promise<T> {
  try {
    return await p;
  } catch (e) {
    throw traducirErrorConversacion(e);
  }
}

@Injectable({ providedIn: 'root' })
export class RecorridosApi {
  private readonly http = inject(HttpClient);

  private base(campanaId: string): string {
    return `/api/admin/campanas/${campanaId}/recorrido`;
  }

  /** `GET …/recorrido/flujo` (el `GET …/recorrido` a secas es el embudo de las landings). */
  flujo(campanaId: string): Promise<ConversacionBotCampana> {
    return firstValueFrom(this.http.get<ConversacionBotCampana>(`${this.base(campanaId)}/flujo`));
  }

  crearDesdePlantilla(campanaId: string, tipo: TipoConversacion, clave: string): Promise<ConversacionBotCampana> {
    return traducido(
      firstValueFrom(this.http.post<ConversacionBotCampana>(`${this.base(campanaId)}/plantilla`, { tipo }, conClave(clave))),
    );
  }

  guardarBorrador(
    campanaId: string,
    borradorRevision: number,
    definicion: RecorridoDefinicion,
    clave: string,
  ): Promise<ConversacionBotCampana> {
    return traducido(
      firstValueFrom(
        this.http.put<ConversacionBotCampana>(`${this.base(campanaId)}/borrador`, { borradorRevision, definicion }, conClave(clave)),
      ),
    );
  }

  validacion(campanaId: string): Promise<ConversacionBotValidacion> {
    return firstValueFrom(this.http.get<ConversacionBotValidacion>(`${this.base(campanaId)}/validacion`));
  }

  publicar(campanaId: string, motivo: string | null, clave: string): Promise<ConversacionBotVersion> {
    return traducido(
      firstValueFrom(
        this.http.post<ConversacionBotVersion>(`${this.base(campanaId)}/publicaciones`, motivo ? { motivo } : {}, conClave(clave)),
      ),
    );
  }

  /** «Volver a la versión anterior»: solo mueve cuál usa el bot; el motivo es obligatorio. */
  volverA(campanaId: string, version: number, motivo: string, clave: string): Promise<ConversacionBotCampana> {
    return traducido(
      firstValueFrom(this.http.put<ConversacionBotCampana>(`${this.base(campanaId)}/vigente`, { version, motivo }, conClave(clave))),
    );
  }

  /** «Que el bot responda como siempre»: quita la conversación propia. */
  quitar(campanaId: string, motivo: string, clave: string): Promise<void> {
    return traducido(
      firstValueFrom(this.http.delete<void>(`${this.base(campanaId)}/vigente`, { ...conClave(clave), params: { motivo } })),
    );
  }

  /** La ficha: las conversaciones de la persona, una por campaña. */
  deContacto(contactoId: string): Promise<RecorridoPersona[]> {
    return firstValueFrom(this.http.get<RecorridoPersona[]>(`/api/admin/contactos/${contactoId}/recorridos`));
  }

  calendario(): Promise<CalendarioContacto> {
    return firstValueFrom(this.http.get<CalendarioContacto>('/api/bandeja/calendario'));
  }

  guardarCalendario(cambio: CalendarioContactoCambio, clave: string): Promise<CalendarioContacto> {
    return traducido(firstValueFrom(this.http.put<CalendarioContacto>('/api/bandeja/calendario', cambio, conClave(clave))));
  }

  /** Envíos que el calendario retuvo o canceló para esta persona. */
  decisiones(contactoId: string): Promise<PaginaDecisionesCalendario> {
    return firstValueFrom(
      this.http.get<PaginaDecisionesCalendario>('/api/bandeja/calendario/decisiones', { params: { contacto: contactoId } }),
    );
  }
}

// ------------------------------------------------------------------ palabras en llano

/** Lo que dice cada etapa de una persona; el cobro solo se afirma con la confirmación de Hotmart. */
export const ETAPA_LLANA: Record<string, string> = {
  INTERES: 'Mostró interés',
  INSCRIPCION: 'Se inscribió',
  CONFIRMACION: 'Confirmó su asistencia',
  CHECKIN: 'Llegó al evento',
  EXPERIENCIA: 'Vivió el evento',
  SIGUIENTE_PASO: 'Ya tiene un siguiente paso',
  CONDICIONES: 'Vio las condiciones',
  CHECKOUT: 'Hizo clic en pagar, sin pago aún',
  PAGO_CONFIRMADO: 'Pagó · confirmado por Hotmart',
  PREPARACION: 'Preparándose para el evento',
};

export function etapaLlana(estado: string): string {
  return ETAPA_LLANA[estado] ?? 'En la conversación';
}

export const CIERRE_LLANO: Record<string, string> = {
  CAMBIO_DE_CAMPANA: 'Entró por otra campaña',
  TERMINADO: 'Terminó la conversación',
  BAJA: 'Pidió no recibir más mensajes',
  CAMPANA_RETIRADA: 'La campaña se retiró',
  VENCIDO: 'Pasó mucho tiempo sin responder',
};

export function cierreLlano(motivo: string | null | undefined): string | null {
  return motivo ? (CIERRE_LLANO[motivo] ?? 'Se cerró') : null;
}

/** Cada acción de un botón, con su nombre y lo que hace, en palabras de todos los días. */
export const ACCIONES: Record<AccionTipo, { nombre: string; que: string }> = {
  IR_A_PASO: { nombre: 'Pasar a otro mensaje', que: 'El bot manda el mensaje que elijas.' },
  DATO_EVENTO: { nombre: 'Dar un dato del evento', que: 'El bot responde con el dato que elijas, tal como está en la campaña.' },
  INSCRIBIR: { nombre: 'Inscribirla', que: 'Pide la inscripción. El bot solo dice «inscrita» cuando el CRM la confirma.' },
  ENLACE_PAGO: { nombre: 'Mandar el enlace de pago', que: 'Envía el enlace. Que haga clic no cuenta como pago: se confirma desde Hotmart.' },
  UNIRSE_GRUPO: { nombre: 'Invitar al grupo de WhatsApp', que: 'Envía el enlace del grupo. Unirse al grupo no es inscribirse.' },
  REENVIAR_QR: { nombre: 'Reenviar su entrada (QR)', que: 'Vuelve a mandar su entrada si ya está inscrita.' },
  DERIVAR: { nombre: 'Pasar con una persona del equipo', que: 'La conversación queda para que alguien del equipo conteste.' },
  TERMINAR: { nombre: 'Terminar la conversación', que: 'El bot se despide y cierra esta conversación.' },
};

export const CAMPOS: Record<CampoDato, string> = {
  fecha: 'la fecha',
  hora: 'la hora',
  lugar: 'el lugar',
  como_llegar: 'cómo llegar',
  precio: 'el precio',
  quien_dirige: 'quién dirige',
};

/** Acciones que se pueden elegir según el tipo: el enlace de pago solo existe en la de pago. */
export function accionesDe(tipo: TipoConversacion): AccionTipo[] {
  const todas = Object.keys(ACCIONES) as AccionTipo[];
  return tipo === 'PAGADO' ? todas : todas.filter((a) => a !== 'ENLACE_PAGO');
}

/** Frase de «¿Qué hace?» para un botón ya armado. */
export function queHace(o: RecorridoOpcion, pasos: readonly RecorridoPaso[]): string {
  const a = o.accion;
  if (a.tipo === 'IR_A_PASO') {
    const destino = pasos.find((p) => p.id === a.paso);
    return destino ? `Manda el mensaje «${destino.titulo}».` : 'Falta elegir a qué mensaje pasa.';
  }
  if (a.tipo === 'DATO_EVENTO') return a.campo ? `Responde con ${CAMPOS[a.campo]} del evento.` : 'Falta elegir qué dato da.';
  return ACCIONES[a.tipo].que;
}

/** Los datos que se pueden insertar en un mensaje; `{{precio}}` y `{{enlace_pago}}` solo si la campaña es de pago. */
export function marcadoresDe(tipo: TipoConversacion): { marca: string; texto: string }[] {
  const base = [
    { marca: 'evento', texto: 'nombre del evento' },
    { marca: 'fecha', texto: 'fecha' },
    { marca: 'hora', texto: 'hora' },
    { marca: 'lugar', texto: 'lugar' },
    { marca: 'como_llegar', texto: 'cómo llegar' },
    { marca: 'quien_dirige', texto: 'quién dirige' },
    { marca: 'grupo', texto: 'enlace del grupo' },
    { marca: 'enlace', texto: 'enlace de la sesión en línea' },
  ];
  return tipo === 'PAGADO' ? [...base, { marca: 'precio', texto: 'precio' }, { marca: 'enlace_pago', texto: 'enlace de pago' }] : base;
}

export const MAX_TEXTO = 1024;
export const MAX_BOTON = 20;
export const MAX_BOTON_LISTA = 24;

/** El mensaje como lo vería la persona: cada marcador cambiado por el dato de la campaña (o «[dato]» si falta). */
export function vistaPrevia(texto: string, datos: Record<string, string | null | undefined>): string {
  return texto.replace(/\{\{\s*([a-z_]+)\s*\}\}/g, (_m, k: string) => datos[k] || `[${k.replace('_', ' ')}]`);
}

/** Avisos que se pueden dar al instante, sin esperar al servidor. */
export function avisosLocales(p: RecorridoPaso): string[] {
  const out: string[] = [];
  const t = p.mensaje.texto;
  if (t !== undefined && !t.trim()) out.push('Escribe el mensaje de este paso.');
  if (t !== undefined && t.length > MAX_TEXTO) out.push(`El mensaje es muy largo para WhatsApp: ${t.length} de ${MAX_TEXTO}.`);
  const tope = p.presentacion === 'LISTA' ? MAX_BOTON_LISTA : MAX_BOTON;
  for (const o of p.opciones) {
    if (!o.texto.trim()) out.push('Hay un botón sin texto.');
    else if (o.texto.length > tope) out.push(`El botón «${o.texto}» pasa de ${tope} letras.`);
    if (o.accion.tipo === 'IR_A_PASO' && !o.accion.paso) out.push(`El botón «${o.texto}» no dice a qué mensaje pasa.`);
    if (o.accion.tipo === 'DATO_EVENTO' && !o.accion.campo) out.push(`El botón «${o.texto}» no dice qué dato da.`);
  }
  return out;
}

/** Un id nuevo para un botón: `o` + número libre. */
export function idDeOpcion(p: RecorridoPaso): string {
  let n = p.opciones.length + 1;
  while (p.opciones.some((o) => o.id === `o${n}`)) n++;
  return `o${n}`;
}

/** Cuántos botones caben en el paso. */
export function maxBotones(p: RecorridoPaso): number {
  return p.presentacion === 'LISTA' ? 10 : 3;
}

export function iguales(a: RecorridoDefinicion | null | undefined, b: RecorridoDefinicion | null | undefined): boolean {
  return JSON.stringify(a ?? null) === JSON.stringify(b ?? null);
}

/** Motivos del calendario en palabras. */
export function motivoCalendarioLlano(m: string | null | undefined): string {
  switch (m) {
    case 'calendario_fuera_de_horario':
      return 'Era fuera del horario de contacto.';
    case 'calendario_tope_persona':
      return 'Ya había recibido el máximo de invitaciones.';
    case 'calendario_tope_transaccional':
      return 'Ya había recibido el máximo de avisos del evento.';
    default:
      return 'El calendario de contacto lo detuvo.';
  }
}

// ------------------------------------------------------------------ seguimiento si no responde (spec 036)

export const MAX_PASOS_SEGUIMIENTO = 5;
export const MAX_VARIANTES_SEGUIMIENTO = 3;

/** El seguimiento con que arranca «Agregar seguimiento»: apagado, hasta que Kelin confirme los textos. */
export function seguimientoSugerido(): RecorridoSeguimiento {
  return {
    activo: false,
    pasos: [
      { tras_minutos: 15, tipo: 'TEXTO', variantes: ['{nombre}, ¿te llegaron bien los detalles? 😊', '{nombre}, ¿pudiste ver la info del {{fecha}}?'] },
      { tras_minutos: 180, tipo: 'TEXTO', variantes: ['Te guardé tu lugar para el {{fecha}}. ¿Te lo confirmo?'] },
      { tras_minutos: 1200, tipo: 'TEXTO', variantes: ['{nombre}, ¿te ayudo con algo para que no te pierdas *{{evento}}*?'] },
      { tras_minutos: 2880, tipo: 'PLANTILLA', plantilla: 'invitacion_evento' },
      { tras_minutos: 5760, tipo: 'PLANTILLA', plantilla: 'ultimo_aviso_evento' },
    ],
  };
}

/** «15 min», «3 h», «20 h», «Día 2», «Día 4». */
export function tiempoLlano(min: number): string {
  if (min >= 1440 && min % 1440 === 0) return `Día ${min / 1440}`;
  if (min < 60) return `${min} min`;
  const h = Math.floor(min / 60);
  const m = min % 60;
  return m ? `${h} h ${m} min` : `${h} h`;
}

/** La burbuja del seguimiento: `{nombre}` por un nombre de ejemplo y los datos de la campaña. */
export function vistaSeguimiento(texto: string, datos: Record<string, string | null | undefined>): string {
  return vistaPrevia(texto.replace(/\{nombre\}/g, 'María'), datos);
}
