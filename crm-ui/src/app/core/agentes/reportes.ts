import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';

/**
 * Reportes con IA: `/api/admin/agentes/reportes` (specs/028).
 *
 * Pedir un reporte solo deja la tarea en la cola y responde 202: un trabajo del CRM la procesa y la pantalla se
 * refresca hasta que cambie de estado. Las cifras las calcula el CRM; la IA solo redacta, y el Validador revisa el texto.
 */

export type EstadoReporte = 'PENDIENTE' | 'EN_CURSO' | 'LISTA' | 'FALLIDA' | 'PAUSADA_POR_TOPE';
export type ResultadoValidacion = 'AUTOMATICO' | 'REVISION' | 'BLOQUEADO';

export interface ValidacionReporte {
  resultado: ResultadoValidacion;
  regla: string;
  /** La regla dicha para personas. */
  reglaTexto: string;
  detalle?: string | null;
}

export interface DecisionReporte {
  quien: string;
  accion: 'APROBADA' | 'DESCARTADA';
  decididaEn: string;
}

export interface PropuestaReporte {
  id: string;
  texto: string;
  /** Texto libre: SUSCRIPCION, CLAVE_API, NINGUNO, FALSO… */
  proveedor: string;
  modelo?: string | null;
  esfuerzo?: string | null;
  tokensEntrada?: number | null;
  tokensSalida?: number | null;
  costoUsd: number;
  creadaEn: string;
  validacion?: ValidacionReporte | null;
  decision?: DecisionReporte | null;
}

export interface Reporte {
  id: string;
  alcanceTipo: string;
  alcanceId: string;
  alcanceNombre: string;
  /** Lunes. */
  desde: string;
  /** Domingo. */
  hasta: string;
  estado: EstadoReporte;
  motivo?: string | null;
  intentos: number;
  creadaEn: string;
  actualizadaEn: string;
  propuesta?: PropuestaReporte | null;
}

const BASE = '/api/admin/agentes/reportes';

@Injectable({ providedIn: 'root' })
export class ReportesApi {
  private readonly http = inject(HttpClient);

  /** Los reportes del evento, de la semana más reciente a la más antigua. */
  listar(eventoId: string): Promise<Reporte[]> {
    return firstValueFrom(this.http.get<Reporte[]>(BASE, { params: { eventoId } }));
  }

  detalle(id: string): Promise<Reporte> {
    return firstValueFrom(this.http.get<Reporte>(`${BASE}/${id}`));
  }

  /** Deja la tarea en la cola; pedir lo mismo otra vez devuelve la misma tarea (y reintenta si falló). */
  pedir(eventoId: string, semana: string): Promise<Reporte> {
    return firstValueFrom(this.http.post<Reporte>(BASE, { eventoId, semana }));
  }

  /** Los reportes de la marca (spec 032), de la semana más reciente a la más antigua. */
  deLaMarca(marcaId: string): Promise<Reporte[]> {
    return firstValueFrom(this.http.get<Reporte[]>(BASE, { params: { marcaId } }));
  }

  /** Pide el reporte de la marca con sus propuestas (spec 032); igual que `pedir`, repetirlo devuelve la misma tarea. */
  pedirDeMarca(marcaId: string, semana: string): Promise<Reporte> {
    return firstValueFrom(this.http.post<Reporte>(BASE, { marcaId, semana }));
  }

  regenerar(id: string): Promise<Reporte> {
    return firstValueFrom(this.http.post<Reporte>(`${BASE}/${id}/regenerar`, {}));
  }

  decidir(id: string, accion: 'APROBADA' | 'DESCARTADA'): Promise<Reporte> {
    return firstValueFrom(this.http.post<Reporte>(`${BASE}/${id}/decision`, { accion }));
  }
}

// ------------------------------------------------------------------ semanas

function aIso(d: Date): string {
  const mm = String(d.getMonth() + 1).padStart(2, '0');
  const dd = String(d.getDate()).padStart(2, '0');
  return `${d.getFullYear()}-${mm}-${dd}`;
}

/** El lunes de la semana de `d` (lunes a domingo), como AAAA-MM-DD. */
export function lunesDe(d: Date): string {
  const copia = new Date(d.getFullYear(), d.getMonth(), d.getDate());
  const dia = (copia.getDay() + 6) % 7; // lunes = 0
  copia.setDate(copia.getDate() - dia);
  return aIso(copia);
}

/** Las últimas `n` semanas, la actual primero. */
export function ultimasSemanas(hoy: Date, n: number): string[] {
  const lunes = new Date(lunesDe(hoy) + 'T00:00:00');
  return Array.from({ length: n }, (_, i) => {
    const d = new Date(lunes.getFullYear(), lunes.getMonth(), lunes.getDate() - 7 * i);
    return aIso(d);
  });
}

const MES = new Intl.DateTimeFormat('es-PE', { day: 'numeric', month: 'short' });

/** `2026-11-02` → `2 nov – 8 nov`. */
export function etiquetaSemana(lunes: string): string {
  const [a, m, d] = lunes.split('-').map(Number);
  const ini = new Date(a, m - 1, d);
  const fin = new Date(a, m - 1, d + 6);
  return `${MES.format(ini)} – ${MES.format(fin)}`;
}

// ------------------------------------------------------------------ estados y textos

export function etiquetaEstado(e: EstadoReporte): string {
  switch (e) {
    case 'PENDIENTE':
      return 'En la cola';
    case 'EN_CURSO':
      return 'Redactando…';
    case 'LISTA':
      return 'Listo';
    case 'FALLIDA':
      return 'Falló';
    case 'PAUSADA_POR_TOPE':
      return 'Pausado por el tope de gasto';
  }
}

export function enProceso(e: EstadoReporte): boolean {
  return e === 'PENDIENTE' || e === 'EN_CURSO';
}

export function etiquetaValidacion(r: ResultadoValidacion): string {
  switch (r) {
    case 'AUTOMATICO':
      return 'Pasó el Validador';
    case 'REVISION':
      return 'Pide revisión';
    case 'BLOQUEADO':
      return 'Bloqueado';
  }
}

export function etiquetaProveedor(p: string): string {
  switch (p) {
    case 'SUSCRIPCION':
      return 'Suscripción de ChatGPT';
    case 'CLAVE_API':
      return 'Clave de API';
    case 'FALSO':
    case 'NINGUNO':
      return 'Texto de prueba';
    default:
      return p;
  }
}

/** USD con los decimales que haga falta: la suscripción cuesta 0 y una clave de API, centésimas. */
export function formatoCosto(usd: number): string {
  if (!usd) return 'US$ 0.00';
  return `US$ ${usd < 0.01 ? usd.toFixed(4) : usd.toFixed(2)}`;
}

export function mensajeDeError(e: unknown): string {
  if (e instanceof HttpErrorResponse) {
    if (e.status === 404 && !e.error?.detail) return 'Los reportes con IA no están encendidos en este servidor.';
    const detalle = (e.error as { detail?: unknown } | null)?.detail;
    if (typeof detalle === 'string' && detalle) return detalle;
  }
  return 'No se pudo completar. Revisa la conexión y vuelve a intentarlo.';
}

// ------------------------------------------------------------------ markdown simple

export interface Parte {
  texto: string;
  negrita: boolean;
}

export interface Bloque {
  tipo: 'titulo' | 'parrafo' | 'item';
  partes: Parte[];
}

function partes(linea: string): Parte[] {
  return linea
    .split(/(\*\*[^*]+\*\*)/g)
    .filter((t) => t !== '')
    .map((t) => (t.startsWith('**') && t.endsWith('**') && t.length > 4 ? { texto: t.slice(2, -2), negrita: true } : { texto: t, negrita: false }));
}

/**
 * Markdown simple (títulos con #, listas con - o *, **negrita** y párrafos) a bloques, sin HTML: la pantalla los pinta
 * con plantillas, así el texto de la IA nunca se interpreta como código.
 */
export function bloquesDeMarkdown(texto: string): Bloque[] {
  const bloques: Bloque[] = [];
  let parrafo: string[] = [];
  const cerrar = () => {
    if (parrafo.length) bloques.push({ tipo: 'parrafo', partes: partes(parrafo.join(' ')) });
    parrafo = [];
  };
  for (const cruda of texto.split(/\r?\n/)) {
    const linea = cruda.trim();
    const titulo = /^#{1,6}\s+(.*)$/.exec(linea);
    const item = /^[-*]\s+(.*)$/.exec(linea);
    if (!linea) cerrar();
    else if (titulo) {
      cerrar();
      bloques.push({ tipo: 'titulo', partes: partes(titulo[1]) });
    } else if (item) {
      cerrar();
      bloques.push({ tipo: 'item', partes: partes(item[1]) });
    } else parrafo.push(linea);
  }
  cerrar();
  return bloques;
}
