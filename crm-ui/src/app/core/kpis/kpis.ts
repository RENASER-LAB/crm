import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';

/**
 * KPIs de ventas y del bot: `GET /api/admin/kpis`.
 *
 * El servidor manda solo cantidades; los porcentajes, etiquetas y la forma del gráfico se sacan
 * aquí con funciones puras, que es lo que se prueba sin navegador.
 */

export interface Conteo {
  clave: string;
  cantidad: number;
}

export interface Opcion {
  id: string;
  titulo: string;
  veces: number;
}

export interface Kpis {
  rango: { desde: string; hasta: string; eventoId: string | null; zona: string };
  embudo: {
    conversacionesIniciadas: number;
    interesados: number;
    inscritos: number;
    inscritosPorCanal: Conteo[];
    confirmados: number;
    asistieron: number;
  };
  bot: {
    mensajesEntrantes: number;
    entrantesTexto: number;
    entrantesBoton: number;
    respuestasPorOrigen: Conteo[];
    respuestasDelBot: number;
    fallbacks: number;
    pidieronPersona: number;
    primeraRespuestaMedianaSeg: number | null;
    conversacionesConRespuesta: number;
    topMenu: Opcion[];
    topRespuestas: Opcion[];
    inscripcionesEmpezadas: number;
    inscripcionesTerminadas: number;
  };
  canal: {
    total: number;
    porEstado: Conteo[];
    topMotivosRechazo: Conteo[];
    plantillasConFallos: { plantilla: string; etiqueta: string; fallos: number; total: number }[];
  };
  serie: { fecha: string; inscritos: number; conversaciones: number }[];
  /** Flujos del bot por evento (V13). Opcional: un backend anterior no lo manda. */
  flujos?: {
    porFlujo: { respuestaId: string; titulo: string; personas: number; inscribirme: number }[];
    iaRespondio: number;
    iaNoSupo: number;
    flujosOfrecidos: number;
  };
}

export interface FiltroKpis {
  eventoId: string | null;
  desde: string;
  hasta: string;
}

@Injectable({ providedIn: 'root' })
export class KpisApi {
  private readonly http = inject(HttpClient);

  leer(f: FiltroKpis): Promise<Kpis> {
    const params: Record<string, string> = { desde: f.desde, hasta: f.hasta };
    if (f.eventoId) params['eventoId'] = f.eventoId;
    return firstValueFrom(this.http.get<Kpis>('/api/admin/kpis', { params }));
  }
}

// ------------------------------------------------------------------ fechas

const ZONA = 'America/Lima';

/** Hoy en Lima como 'AAAA-MM-DD', aunque el navegador esté en otra zona. */
export function hoyEnLima(ahora: Date = new Date()): string {
  // en-CA da justo AAAA-MM-DD.
  return new Intl.DateTimeFormat('en-CA', { timeZone: ZONA }).format(ahora);
}

/** 'AAAA-MM-DD' menos n días, sin pasar por la zona del navegador. */
export function restarDias(fecha: string, dias: number): string {
  const [a, m, d] = fecha.split('-').map(Number);
  const t = new Date(Date.UTC(a, m - 1, d - dias));
  return t.toISOString().slice(0, 10);
}

/** Los últimos `dias` días con hoy incluido. */
export function rangoUltimos(dias: number, hoy: string = hoyEnLima()): { desde: string; hasta: string } {
  return { desde: restarDias(hoy, dias - 1), hasta: hoy };
}

// ------------------------------------------------------------------ números

/** Porcentaje entero, o `null` si no hay base (dividir entre cero no es «0 %»). */
export function porcentaje(parte: number, total: number): number | null {
  if (!total) return null;
  return Math.round((parte / total) * 100);
}

export function textoPorcentaje(p: number | null): string {
  return p === null ? '—' : `${p} %`;
}

/** 42 → '42 s'; 90 → '1 min 30 s'; 3700 → '1 h 1 min'. */
export function duracion(segundos: number | null): string {
  if (segundos === null || segundos === undefined) return '—';
  if (segundos < 60) return `${segundos} s`;
  if (segundos < 3600) {
    const m = Math.floor(segundos / 60);
    const s = segundos % 60;
    return s ? `${m} min ${s} s` : `${m} min`;
  }
  const h = Math.floor(segundos / 3600);
  const m = Math.floor((segundos % 3600) / 60);
  return m ? `${h} h ${m} min` : `${h} h`;
}

/**
 * Qué parte de lo que la gente escribió resolvió el bot solo: lo que no terminó en «le paso tu
 * mensaje al equipo». Es aproximado: un fallback por cada texto que no entendió.
 */
export function atendidoPorElBot(fallbacks: number, entrantesTexto: number): number | null {
  const p = porcentaje(fallbacks, entrantesTexto);
  return p === null ? null : Math.max(0, 100 - p);
}

// ------------------------------------------------------------------ embudo

export interface Paso {
  clave: string;
  etiqueta: string;
  valor: number;
  /** Largo de la barra, 0–100, respecto al paso más grande. */
  ancho: number;
  /** Conversión desde el paso anterior (o la explicada en `nota`). */
  conversion: number | null;
  nota: string;
}

/**
 * Los cinco pasos con su conversión. En «Inscritos» la conversión es la de los interesados que se
 * inscribieron por el chat: quien entra por la página web no pasó por el chat y se sumaría a un
 * porcentaje que no le corresponde.
 */
export function pasosDelEmbudo(e: Kpis['embudo']): Paso[] {
  const porChat = e.inscritosPorCanal.find((c) => c.clave === 'WHATSAPP')?.cantidad ?? 0;
  const max = Math.max(e.conversacionesIniciadas, e.interesados, e.inscritos, e.confirmados, e.asistieron, 0);
  const ancho = (v: number) => (max ? Math.min(100, Math.round((v / max) * 100)) : 0);
  return [
    {
      clave: 'conversaciones', etiqueta: 'Conversaciones nuevas', valor: e.conversacionesIniciadas,
      ancho: ancho(e.conversacionesIniciadas), conversion: null, nota: 'de todos los eventos',
    },
    {
      clave: 'interesados', etiqueta: 'Interesados', valor: e.interesados, ancho: ancho(e.interesados),
      conversion: porcentaje(e.interesados, e.conversacionesIniciadas), nota: 'de las conversaciones nuevas',
    },
    {
      clave: 'inscritos', etiqueta: 'Inscritos', valor: e.inscritos, ancho: ancho(e.inscritos),
      conversion: porcentaje(porChat, e.interesados), nota: 'de los interesados se inscribió por el chat',
    },
    {
      clave: 'confirmados', etiqueta: 'Confirmaron', valor: e.confirmados, ancho: ancho(e.confirmados),
      conversion: porcentaje(e.confirmados, e.inscritos), nota: 'de los inscritos',
    },
    {
      clave: 'asistieron', etiqueta: 'Asistieron', valor: e.asistieron, ancho: ancho(e.asistieron),
      conversion: porcentaje(e.asistieron, e.confirmados), nota: 'de los que confirmaron',
    },
  ];
}

// ------------------------------------------------------------------ gráfico

export interface Grafico {
  barras: { x: number; y: number; ancho: number; alto: number; fecha: string; valor: number }[];
  /** Puntos de la línea de conversaciones, listos para `<polyline points>`. */
  linea: string;
  max: number;
}

/**
 * Barras de inscritos por día y línea de conversaciones, en un lienzo de `ancho` × `alto`. Las dos
 * series comparten escala: son personas en los dos casos y así se comparan a ojo.
 */
export function grafico(serie: Kpis['serie'], ancho = 300, alto = 100): Grafico {
  const max = Math.max(1, ...serie.map((d) => Math.max(d.inscritos, d.conversaciones)));
  const paso = serie.length ? ancho / serie.length : 0;
  const hueco = paso * 0.2;
  const y = (v: number) => alto - (v / max) * alto;
  return {
    max,
    barras: serie.map((d, i) => ({
      x: i * paso + hueco / 2,
      y: y(d.inscritos),
      ancho: Math.max(0, paso - hueco),
      alto: alto - y(d.inscritos),
      fecha: d.fecha,
      valor: d.inscritos,
    })),
    linea: serie.map((d, i) => `${redondear(i * paso + paso / 2)},${redondear(y(d.conversaciones))}`).join(' '),
  };
}

function redondear(n: number): number {
  return Math.round(n * 10) / 10;
}

// ------------------------------------------------------------------ etiquetas

const CANALES: Record<string, string> = {
  LANDING: 'Página web',
  CTWA: 'Anuncio a WhatsApp',
  WHATSAPP: 'Chat de WhatsApp',
  IMPORTACION: 'Importados',
  SIN_DATO: 'Sin dato',
};

const ORIGENES: Record<string, string> = {
  AGENTE: 'Respuesta del bot',
  MENU: 'Menú del bot',
  FALLBACK: 'El bot lo pasó al equipo',
  INSCRIPCION: 'Inscripción por el chat',
  A_PEDIDO: 'Lo pidió la persona (su entrada)',
  AGENDA: 'Mensajes programados',
  CONSOLA: 'Enviado por el equipo',
  SIN_ORIGEN: 'Sin origen',
};

const ESTADOS: Record<string, string> = {
  READ: 'Leído',
  DELIVERED: 'Entregado',
  SENT: 'Enviado, sin confirmar entrega',
  ACEPTADO: 'Aceptado por WhatsApp',
  PENDIENTE: 'En cola',
  DIFERIDO: 'En espera',
  FAILED: 'No llegó',
  RECHAZADO: 'Frenado por nuestras reglas',
  SUPRIMIDO: 'No quiere recibir mensajes',
  SIN_ESTADO: 'Sin estado',
};

const MOTIVOS: Record<string, string> = {
  SIN_CONSENTIMIENTO: 'No dio su permiso',
  SUPRIMIDO: 'Pidió no recibir más mensajes',
  TOPE_DIARIO: 'Ya recibió los mensajes del día',
  VENTANA_CERRADA: 'Pasaron más de 24 h desde que escribió',
  PLANTILLA_NO_APROBADA: 'Plantilla sin aprobar en Meta',
  TIER_EXCEDIDO: 'Límite diario del número',
  SIN_CHANNEL_POLICY: 'Canal sin configurar',
  ASISTENTE_DESCONOCIDO: 'Número que no es de un inscrito',
  SIN_MOTIVO: 'Sin motivo',
};

/** Un código que no conocemos se enseña legible («ALGO_NUEVO» → «Algo nuevo») en vez de romperse. */
function legible(clave: string): string {
  const t = clave.replace(/_/g, ' ').toLowerCase();
  return t.charAt(0).toUpperCase() + t.slice(1);
}

export const etiquetaCanal = (c: string) => CANALES[c] ?? legible(c);
export const etiquetaOrigen = (o: string) => ORIGENES[o] ?? legible(o);
export const etiquetaEstado = (e: string) => ESTADOS[e] ?? legible(e);
export const etiquetaMotivo = (m: string) => MOTIVOS[m] ?? m;

/** Qué tono lleva cada estado de envío en la barra: bien, mal o neutro. */
export function tonoEstado(e: string): 'ok' | 'mal' | 'neutro' {
  if (e === 'READ' || e === 'DELIVERED') return 'ok';
  if (e === 'FAILED' || e === 'RECHAZADO' || e === 'SUPRIMIDO') return 'mal';
  return 'neutro';
}

/** Los orígenes que no son el bot, para separarlos en la lista. */
export const NO_SON_DEL_BOT = new Set(['AGENDA', 'CONSOLA']);
