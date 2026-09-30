import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';

/**
 * Lo que contesta el bot de WhatsApp: `/api/admin/bot`.
 *
 * Son mensajes con botones o lista que WhatsApp deja mandar gratis y sin plantilla de Meta, siempre
 * como respuesta a alguien que acaba de escribir. Por eso los límites de abajo son los de WhatsApp:
 * si se pasan, Meta rechaza el mensaje y la persona se queda sin respuesta. El backend aplica los
 * mismos; aquí se repiten para avisar antes de guardar y con palabras de la consola.
 */

export type AccionBot =
  | 'RESPUESTA'
  | 'PROXIMOS_EVENTOS'
  | 'INSCRIBIRME'
  | 'UBICACION'
  | 'HORARIO'
  | 'MI_ENTRADA'
  | 'HABLAR_CON_PERSONA'
  | 'MENU';

export interface BotonBot {
  titulo: string;
  accion: AccionBot;
  /** Solo con `RESPUESTA`: el id de la respuesta que se muestra. */
  destino: string | null;
}

export interface MenuBot {
  saludo: string;
  opciones: BotonBot[];
  /** Nadie lo guardó todavía: es el que trae el CRM. */
  porDefecto: boolean;
}

export interface RespuestaBot {
  id: string;
  /** `null`: general, vale para cualquiera que escriba. */
  eventoId: string | null;
  /**
   * Solo en la ruta de una campaña: el bot la usa con quien llega por esa campaña, en lugar de la
   * del evento. `eventoId` es entonces el de la campaña (lo fija el servidor).
   */
  campanaId?: string | null;
  titulo: string;
  disparadores: string[];
  texto: string;
  botones: BotonBot[];
  activo: boolean;
  orden: number;
  /** Entrada de un flujo: sale como opción en la tarjeta del evento (solo en las de un evento). */
  inicio?: boolean;
  /** Sugerida por «Crear flujos sugeridos» y todavía sin activar. */
  borrador?: boolean;
}

/** El interruptor general del bot. `cambiadoPor`/`cambiadoEn` vienen nulos si nadie lo tocó. */
export interface EstadoBot {
  activo: boolean;
  cambiadoPor: string | null;
  cambiadoEn: string | null;
}

/** Cuerpo de `POST`/`PUT` de una respuesta. */
export interface RespuestaGuardar {
  eventoId: string | null;
  /** Solo para la ruta de una campaña. */
  campanaId?: string | null;
  titulo: string;
  disparadores: string[];
  texto: string;
  botones: BotonBot[];
  activo: boolean;
  /** Solo en las de un evento. Sin él, el servidor deja lo que había. */
  inicio?: boolean;
}

/** Lo que dejó «Crear flujos sugeridos»: todas borrador y apagadas. */
export interface FlujosSugeridos {
  creadas: RespuestaBot[];
  omitidos: string[];
  /** `IA`: la IA redactó los textos; `PLANTILLA`: no contestó y se usaron las plantillas. */
  origen: 'IA' | 'PLANTILLA';
}

export interface BorradoresActivados {
  activadas: RespuestaBot[];
  pendientes: { id: string; titulo: string; motivo: string }[];
}

export const LIMITES = {
  botonesPorRespuesta: 3,
  opcionesDelMenu: 10,
  tituloBoton: 20,
  texto: 1024,
  disparador: 60,
  disparadores: 30,
  titulo: 80,
} as const;

/** Qué puede hacer un botón, dicho como lo diría el equipo. En el orden del desplegable. */
export const ACCIONES: readonly { valor: AccionBot; etiqueta: string }[] = [
  { valor: 'PROXIMOS_EVENTOS', etiqueta: 'Mostrar los próximos eventos' },
  { valor: 'UBICACION', etiqueta: 'Mandar la ubicación del evento' },
  { valor: 'HORARIO', etiqueta: 'Mandar la fecha y hora del evento' },
  { valor: 'INSCRIBIRME', etiqueta: 'Inscribirse al evento' },
  { valor: 'MI_ENTRADA', etiqueta: 'Reenviar su entrada (QR)' },
  { valor: 'HABLAR_CON_PERSONA', etiqueta: 'Pasarle con alguien del equipo' },
  { valor: 'RESPUESTA', etiqueta: 'Mostrar otra respuesta' },
  { valor: 'MENU', etiqueta: 'Volver al menú' },
];

export function etiquetaAccion(accion: AccionBot): string {
  return ACCIONES.find((a) => a.valor === accion)?.etiqueta ?? accion;
}

const BASE = '/api/admin/bot';

@Injectable({ providedIn: 'root' })
export class RespuestasBotApi {
  private readonly http = inject(HttpClient);

  estado(): Promise<EstadoBot> {
    return firstValueFrom(this.http.get<EstadoBot>(`${BASE}/estado`));
  }

  /** En pausa no sale ninguna respuesta automática; los mensajes se siguen guardando. */
  cambiarEstado(activo: boolean, staffUsuario: string): Promise<EstadoBot> {
    return firstValueFrom(this.http.put<EstadoBot>(`${BASE}/estado`, { activo, staffUsuario }));
  }

  menu(): Promise<MenuBot> {
    return firstValueFrom(this.http.get<MenuBot>(`${BASE}/menu`));
  }

  guardarMenu(menu: Pick<MenuBot, 'saludo' | 'opciones'>): Promise<MenuBot> {
    return firstValueFrom(this.http.put<MenuBot>(`${BASE}/menu`, menu));
  }

  restablecerMenu(): Promise<MenuBot> {
    return firstValueFrom(this.http.delete<MenuBot>(`${BASE}/menu`));
  }

  /** Sin evento: las generales. Con campaña: la ruta de la campaña. Trae también las apagadas. */
  listar(eventoId: string | null, campanaId: string | null = null): Promise<RespuestaBot[]> {
    const params: Record<string, string> = campanaId ? { campanaId } : eventoId ? { eventoId } : {};
    return firstValueFrom(this.http.get<RespuestaBot[]>(`${BASE}/respuestas`, { params }));
  }

  crear(r: RespuestaGuardar): Promise<RespuestaBot> {
    return firstValueFrom(this.http.post<RespuestaBot>(`${BASE}/respuestas`, r));
  }

  actualizar(id: string, r: RespuestaGuardar): Promise<RespuestaBot> {
    return firstValueFrom(this.http.put<RespuestaBot>(`${BASE}/respuestas/${id}`, r));
  }

  activar(id: string, activo: boolean): Promise<RespuestaBot> {
    return firstValueFrom(this.http.put<RespuestaBot>(`${BASE}/respuestas/${id}/activa`, { activo }));
  }

  reordenar(eventoId: string | null, ids: string[], campanaId: string | null = null): Promise<RespuestaBot[]> {
    const cuerpo = campanaId ? { eventoId, campanaId, ids } : { eventoId, ids };
    return firstValueFrom(this.http.put<RespuestaBot[]>(`${BASE}/respuestas/orden`, cuerpo));
  }

  borrar(id: string): Promise<void> {
    return firstValueFrom(this.http.delete<void>(`${BASE}/respuestas/${id}`));
  }

  /** Crea los flujos sugeridos del evento como borradores apagados. */
  flujosSugeridos(eventoId: string, ia = true): Promise<FlujosSugeridos> {
    return firstValueFrom(
      this.http.post<FlujosSugeridos>(`${BASE}/eventos/${eventoId}/flujos-sugeridos`, null, { params: { ia: String(ia) } }),
    );
  }

  /** Activa los borradores del evento que ya no tienen `[COMPLETAR …]`. */
  activarBorradores(eventoId: string): Promise<BorradoresActivados> {
    return firstValueFrom(this.http.post<BorradoresActivados>(`${BASE}/eventos/${eventoId}/borradores/activar`, null));
  }

  respuestaIa(eventoId: string): Promise<boolean> {
    return firstValueFrom(this.http.get<{ activo: boolean }>(`${BASE}/eventos/${eventoId}/respuesta-ia`)).then((r) => r.activo);
  }

  cambiarRespuestaIa(eventoId: string, activo: boolean): Promise<boolean> {
    return firstValueFrom(this.http.put<{ activo: boolean }>(`${BASE}/eventos/${eventoId}/respuesta-ia`, { activo })).then(
      (r) => r.activo,
    );
  }
}

// ------------------------------------------------------------------ utilidades puras

/** Caracteres como los cuenta una persona: un emoji es uno (así cuenta también el backend). */
export function largo(texto: string): number {
  return [...texto].length;
}

/** Sin mayúsculas, tildes ni signos: «¿Cuánto CUESTA?» y «cuanto cuesta» son la misma palabra. */
export function normalizar(texto: string): string {
  return texto
    .normalize('NFD')
    .replace(/\p{M}/gu, '')
    .toLowerCase()
    .replace(/[^\p{L}\p{N}]+/gu, ' ')
    .trim();
}

/**
 * Añade a la lista lo que se escribió, separado por comas. Sin vacíos ni repetidos (comparados
 * como los compara el bot); se guardan como los escribió el equipo.
 */
export function agregarDisparadores(lista: readonly string[], escrito: string): string[] {
  const resultado = [...lista];
  const vistos = new Set(lista.map(normalizar));
  for (const parte of escrito.split(',')) {
    const t = parte.trim().replace(/\s+/g, ' ');
    if (!t || vistos.has(normalizar(t))) continue;
    vistos.add(normalizar(t));
    resultado.push(t);
  }
  return resultado;
}

/**
 * El saludo como lo leerá la persona. `{nombre}` se cambia por un espacio y el primer nombre
 * (« Ana») si se sabe y por nada si no: «¡Hola{nombre}!» queda «¡Hola Ana!» o «¡Hola!». Es la
 * misma regla que aplica el bot.
 */
export function saludoCon(saludo: string, nombre: string | null): string {
  const primero = nombre?.trim().split(/\s+/)[0] ?? '';
  return saludo.split('{nombre}').join(primero ? ` ${primero}` : '');
}

export interface VistaMensaje {
  texto: string;
  /** Hasta 3: salen como botones debajo del mensaje. */
  botones: string[];
  /** Más de 3: salen como una lista que se abre con «Ver opciones». */
  lista: string[];
}

/** Cómo lo ve la persona en WhatsApp: hasta 3 opciones son botones; más, una lista. */
export function vistaPrevia(texto: string, botones: readonly Pick<BotonBot, 'titulo'>[]): VistaMensaje {
  const titulos = botones.map((b) => b.titulo.trim() || '(sin texto)');
  return titulos.length <= LIMITES.botonesPorRespuesta
    ? { texto, botones: titulos, lista: [] }
    : { texto, botones: [], lista: titulos };
}

/** Los problemas de una lista de botones, con el nombre que usa la pantalla («Botón», «Opción»). */
function erroresDeBotones(
  botones: readonly BotonBot[],
  nombre: string,
  respuestas: readonly Pick<RespuestaBot, 'id'>[],
  propio: string | null,
): string[] {
  const errores: string[] = [];
  const vistos = new Set<string>();
  botones.forEach((b, i) => {
    const t = b.titulo.trim();
    const quien = `${nombre} ${i + 1}`;
    if (!t) errores.push(`${quien}: escribe el texto que se ve en el botón.`);
    else if (largo(t) > LIMITES.tituloBoton) {
      errores.push(`${quien}: «${t}» tiene ${largo(t)} caracteres; WhatsApp acepta hasta ${LIMITES.tituloBoton}.`);
    } else if (vistos.has(normalizar(t))) errores.push(`${quien}: ya hay otro que dice «${t}».`);
    vistos.add(normalizar(t));
    if (b.accion === 'RESPUESTA') {
      if (!b.destino) errores.push(`${quien}: elige qué respuesta mostrar.`);
      else if (b.destino === propio) errores.push(`${quien}: no puede mostrar la misma respuesta.`);
      else if (!respuestas.some((r) => r.id === b.destino)) errores.push(`${quien}: la respuesta elegida ya no existe.`);
    }
  });
  return errores;
}

/** Lo que impide guardar el menú. `respuestas`: las que puede mostrar (las generales). */
export function validarMenu(
  menu: Pick<MenuBot, 'saludo' | 'opciones'>,
  respuestas: readonly Pick<RespuestaBot, 'id'>[],
): string[] {
  const errores: string[] = [];
  const saludo = menu.saludo.trim();
  if (!saludo) errores.push('Escribe el saludo.');
  else if (largo(saludo) > LIMITES.texto) errores.push(`El saludo va hasta ${LIMITES.texto} caracteres.`);
  if (menu.opciones.length === 0) errores.push('El menú necesita al menos una opción.');
  if (menu.opciones.length > LIMITES.opcionesDelMenu) {
    errores.push(`El menú lleva hasta ${LIMITES.opcionesDelMenu} opciones.`);
  }
  return [...errores, ...erroresDeBotones(menu.opciones, 'Opción', respuestas, null)];
}

/**
 * Lo que impide guardar una respuesta. `respuestas`: las que sus botones pueden mostrar;
 * `propio`: su id si ya existe (un botón no puede mostrarla a ella misma).
 */
export function validarRespuesta(
  r: RespuestaGuardar,
  respuestas: readonly Pick<RespuestaBot, 'id'>[],
  propio: string | null,
): string[] {
  const errores: string[] = [];
  const titulo = r.titulo.trim();
  if (!titulo) errores.push('Ponle un título para reconocerla en la lista.');
  else if (largo(titulo) > LIMITES.titulo) errores.push(`El título va hasta ${LIMITES.titulo} caracteres.`);
  if (r.disparadores.length === 0) errores.push('Añade al menos una palabra que la active (ej.: precio).');
  if (r.disparadores.length > LIMITES.disparadores) {
    errores.push(`Hasta ${LIMITES.disparadores} palabras que la activan.`);
  }
  for (const d of r.disparadores) {
    if (largo(d) > LIMITES.disparador) errores.push(`«${d.slice(0, 20)}…» es muy larga: hasta ${LIMITES.disparador} caracteres.`);
  }
  const texto = r.texto.trim();
  if (!texto) errores.push('Escribe el mensaje que manda el bot.');
  else if (largo(texto) > LIMITES.texto) {
    errores.push(`El mensaje tiene ${largo(texto)} caracteres; WhatsApp acepta hasta ${LIMITES.texto}.`);
  }
  if (r.botones.length > LIMITES.botonesPorRespuesta) {
    errores.push(`Hasta ${LIMITES.botonesPorRespuesta} botones por respuesta.`);
  }
  return [...errores, ...erroresDeBotones(r.botones, 'Botón', respuestas, propio)];
}

/** Botones listos para el servidor: recortados y con `destino` solo donde vale. */
export function botonesParaGuardar(botones: readonly BotonBot[]): BotonBot[] {
  return botones.map((b) => ({
    titulo: b.titulo.trim(),
    accion: b.accion,
    destino: b.accion === 'RESPUESTA' ? b.destino : null,
  }));
}

/** El cuerpo de `POST`/`PUT`, con lo escrito en el campo de palabras que aún no se añadió. */
export function cuerpoRespuesta(r: RespuestaGuardar, palabraPendiente = ''): RespuestaGuardar {
  const cuerpo: RespuestaGuardar = {
    eventoId: r.eventoId,
    titulo: r.titulo.trim(),
    disparadores: agregarDisparadores(r.disparadores, palabraPendiente),
    texto: r.texto.trim(),
    botones: botonesParaGuardar(r.botones),
    activo: r.activo,
  };
  // Solo las de un evento pueden ser entrada de flujo; sin el campo, el servidor deja lo que había.
  if (r.eventoId && r.inicio !== undefined) cuerpo.inicio = r.inicio;
  // La ruta de una campaña: sin el campo, la respuesta es del evento (o general), como siempre.
  if (r.campanaId) cuerpo.campanaId = r.campanaId;
  return cuerpo;
}

/** Una respuesta en blanco para el formulario. Con `campanaId`, de la ruta de esa campaña. */
export function respuestaVacia(eventoId: string | null, campanaId: string | null = null): RespuestaGuardar {
  const vacia: RespuestaGuardar = { eventoId, titulo: '', disparadores: [], texto: '', botones: [], activo: true };
  return campanaId ? { ...vacia, campanaId } : vacia;
}
