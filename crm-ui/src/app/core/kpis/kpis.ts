import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { Api } from '../api/api';
import { apiBandejaMetricasGet } from '../api/fn/operations/api-bandeja-metricas-get';

/**
 * KPIs de ventas: `GET /api/admin/kpis`. Y, desde la spec 011, las métricas del bot nuevo
 * (`GET /api/bandeja/metricas`, proxy de `/v1/metricas`) para la sección «El bot».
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
  /**
   * Del chat del bot antiguo, congelado desde el 13/10: ya no se muestra. «El bot» lee las métricas
   * del bot nuevo (`metricasBot`, spec 011, R6). Opcional para no depender de que el servidor lo mande.
   */
  bot?: {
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

/**
 * `Metricas` del bot nuevo, tal cual las pasa el proxy. Son de toda la cuenta de WhatsApp, no de un
 * evento. Un costo desconocido llega como `total_cost: null` con `unknown_cost_executions > 0`.
 */
export interface MetricasBot {
  as_of: string;
  period_from?: string | null;
  period_to?: string | null;
  conversations?: number;
  captured: number;
  confirmed_conversions: number;
  confirmed_operations?: Record<string, number>;
  pending: number;
  pending_detail?: { human: number; business_operations: number; capture_sync: number; media: number } | null;
  derived_to_human?: number;
  failed_sends?: number;
  uncertain_sends?: number;
  latency?: { samples: number; p50_ms: number | null; p95_ms: number | null } | null;
  known_cost: number;
  unknown_cost_executions: number;
  total_cost?: number | null;
  executions_by_model?: Record<string, number>;
  budgets?: {
    resource: string;
    currency: string;
    limit: number;
    used: number;
    percent: number;
    stopped: boolean;
    alerts?: number[];
  }[];
}

@Injectable({ providedIn: 'root' })
export class KpisApi {
  private readonly http = inject(HttpClient);
  private readonly api = inject(Api);

  leer(f: FiltroKpis): Promise<Kpis> {
    const params: Record<string, string> = { desde: f.desde, hasta: f.hasta };
    if (f.eventoId) params['eventoId'] = f.eventoId;
    return firstValueFrom(this.http.get<Kpis>('/api/admin/kpis', { params }));
  }

  /** Métricas del bot para los días `desde`–`hasta` de Lima, ambos incluidos. */
  metricasBot(desde: string, hasta: string): Promise<MetricasBot> {
    return this.api.invoke(apiBandejaMetricasGet, periodoDelBot(desde, hasta)) as Promise<MetricasBot>;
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

/**
 * Días de Lima (ambos incluidos) → el periodo `[desde, hasta)` en instantes que pide el bot: de la
 * medianoche del primero a la del día siguiente al último. Perú no cambia de hora: siempre UTC-5.
 */
export function periodoDelBot(desde: string, hasta: string): { desde: string; hasta: string } {
  const instante = (fecha: string) => new Date(`${fecha}T00:00:00-05:00`).toISOString();
  return { desde: instante(desde), hasta: instante(restarDias(hasta, -1)) };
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

// ------------------------------------------------------------------ métricas del bot (portadas de la bandeja aparte)

/** Lo que se muestra cuando el bot no tiene la cifra: nunca un 0 que parezca un resultado. */
export const SIN_DATO = 'sin dato';

export function conteoBot(valor: number | null | undefined): string {
  return valor === null || valor === undefined ? SIN_DATO : valor.toLocaleString('es-PE');
}

export function dinero(valor: number): string {
  return valor.toLocaleString('es-PE', { minimumFractionDigits: 2, maximumFractionDigits: 4 });
}

/** La moneda de los presupuestos del bot (hoy USD); sin presupuestos no se inventa una. */
export function monedaBot(m: MetricasBot): string | null {
  return m.budgets?.[0]?.currency ?? null;
}

/** Costo total: si hubo ejecuciones sin costo registrado, el total no se conoce. Nunca 0. */
export function costoTotalBot(m: MetricasBot): string {
  if (m.unknown_cost_executions > 0 || m.total_cost === null || m.total_cost === undefined) return SIN_DATO;
  const moneda = monedaBot(m);
  return moneda ? `${dinero(m.total_cost)} ${moneda}` : dinero(m.total_cost);
}

export function notaCostoBot(m: MetricasBot): string {
  if (m.unknown_cost_executions <= 0) return 'Todas las respuestas tienen su costo registrado.';
  const n = m.unknown_cost_executions;
  return `${n} ${n === 1 ? 'respuesta' : 'respuestas'} sin costo registrado. Lo conocido hasta ahora es ${dinero(m.known_cost)}, pero no es el total.`;
}

/** 850 → «850 ms»; 2500 → «2,5 s»; sin muestras → «sin dato». */
export function latenciaBot(ms: number | null | undefined): string {
  if (ms === null || ms === undefined) return SIN_DATO;
  return ms < 1000 ? `${ms} ms` : `${(ms / 1000).toLocaleString('es-PE', { maximumFractionDigits: 1 })} s`;
}

const OPERACIONES: Record<string, string> = { INSCRIBIR: 'Inscripciones', CONSULTAR: 'Consultas', CANCELAR: 'Cancelaciones' };
const RECURSOS: Record<string, string> = { modelo: 'IA que escribe las respuestas', transcripcion: 'IA que escucha los audios' };

export const etiquetaOperacion = (o: string) => OPERACIONES[o] ?? legible(o);
export const etiquetaRecurso = (r: string) => RECURSOS[r] ?? legible(r);

/** Un registro `clave → cantidad` como lista ordenada de mayor a menor. */
export function deMayorAMenor(registro: Record<string, number> | null | undefined): [string, number][] {
  return Object.entries(registro ?? {}).sort((a, b) => b[1] - a[1] || a[0].localeCompare(b[0]));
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
export const etiquetaEstado = (e: string) => ESTADOS[e] ?? legible(e);
export const etiquetaMotivo = (m: string) => MOTIVOS[m] ?? m;

/** Qué tono lleva cada estado de envío en la barra: bien, mal o neutro. */
export function tonoEstado(e: string): 'ok' | 'mal' | 'neutro' {
  if (e === 'READ' || e === 'DELIVERED') return 'ok';
  if (e === 'FAILED' || e === 'RECHAZADO' || e === 'SUPRIMIDO') return 'mal';
  return 'neutro';
}
