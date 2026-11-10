import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';

/**
 * Propuestas para atraer más gente: `/api/admin/agentes/propuestas` (specs/032).
 *
 * Salen del reporte semanal de una marca, cada una con el dato del CRM que la respalda. Aprobar una NO la ejecuta: queda
 * como tarea del equipo con responsable y fecha, y cuando se marca hecha el CRM mide a los 7 y 14 días si funcionó.
 */

export type TipoPropuesta = 'CUENTA_O_DIA' | 'MENSAJE_O_LANDING' | 'RECUPERAR_INTERESADOS';
export type EstadoPropuesta = 'PENDIENTE' | 'APROBADA' | 'HECHA' | 'DESCARTADA';
export type Veredicto = 'FUNCIONO' | 'NO_FUNCIONO' | 'SIN_EVIDENCIA';
export type ResultadoValidador = 'AUTOMATICO' | 'REVISION' | 'BLOQUEADO';

export interface ValidacionPropuesta {
  resultado: ResultadoValidador;
  regla: string;
  reglaTexto?: string | null;
  detalle?: string | null;
}

export interface LineaBase {
  cifra?: string;
  valor?: number;
  desde?: string;
  hasta?: string;
}

export interface ResultadoDePropuesta {
  plazoDias: 7 | 14;
  medidoEl?: string | null;
  veredicto: Veredicto;
  mejoraPct?: number | null;
  valorAntes?: number | null;
  valorDespues?: number | null;
}

export interface PropuestaDeMejora {
  id: string;
  reporteId: string;
  marcaId: string;
  marca: string;
  semanaDesde?: string;
  semanaHasta?: string;
  tipo: TipoPropuesta;
  tipoTexto: string;
  cambio: string;
  dato: { cifra: string; valor: number };
  cifraObjetivo?: string | null;
  resultadoEsperado: string;
  pocaEvidencia: boolean;
  validacion?: ValidacionPropuesta | null;
  estado: EstadoPropuesta;
  responsable?: string | null;
  fechaLimite?: string | null;
  decididaPor?: string | null;
  decididaEn?: string | null;
  hechaEn?: string | null;
  lineaBase?: LineaBase | null;
  resultados: ResultadoDePropuesta[];
  creadaEn: string;
}

export interface AciertoPorTipo {
  tipo: TipoPropuesta;
  tipoTexto: string;
  medidas: number;
  funcionaron: number;
  noFuncionaron: number;
  sinEvidencia: number;
  aciertoPct?: number | null;
}

export interface TareaDePropuesta {
  responsable: string;
  fechaLimite: string;
}

export interface CambioDePropuesta {
  cambio: string;
  resultadoEsperado: string;
}

const BASE = '/api/admin/agentes/propuestas';

@Injectable({ providedIn: 'root' })
export class PropuestasApi {
  private readonly http = inject(HttpClient);

  /** De la más reciente a la más antigua; `estado` filtra. */
  listar(marcaId: string, estado?: EstadoPropuesta): Promise<PropuestaDeMejora[]> {
    const params: Record<string, string> = { marcaId };
    if (estado) params['estado'] = estado;
    return firstValueFrom(this.http.get<PropuestaDeMejora[]>(BASE, { params }));
  }

  resumen(marcaId: string): Promise<AciertoPorTipo[]> {
    return firstValueFrom(this.http.get<AciertoPorTipo[]>(`${BASE}/resumen`, { params: { marcaId } }));
  }

  detalle(id: string): Promise<PropuestaDeMejora> {
    return firstValueFrom(this.http.get<PropuestaDeMejora>(`${BASE}/${id}`));
  }

  editar(id: string, cambio: CambioDePropuesta): Promise<PropuestaDeMejora> {
    return firstValueFrom(this.http.put<PropuestaDeMejora>(`${BASE}/${id}`, cambio));
  }

  aprobar(id: string, tarea: TareaDePropuesta): Promise<PropuestaDeMejora> {
    return firstValueFrom(this.http.post<PropuestaDeMejora>(`${BASE}/${id}/aprobar`, tarea));
  }

  descartar(id: string): Promise<PropuestaDeMejora> {
    return firstValueFrom(this.http.post<PropuestaDeMejora>(`${BASE}/${id}/descartar`, {}));
  }

  cambiarTarea(id: string, tarea: TareaDePropuesta): Promise<PropuestaDeMejora> {
    return firstValueFrom(this.http.put<PropuestaDeMejora>(`${BASE}/${id}/tarea`, tarea));
  }

  marcarHecha(id: string): Promise<PropuestaDeMejora> {
    return firstValueFrom(this.http.post<PropuestaDeMejora>(`${BASE}/${id}/hecha`, {}));
  }

  /** Mide ahora lo que ya venció (la misma medición corre sola cada día). */
  medirAhora(): Promise<{ medidos: number }> {
    return firstValueFrom(this.http.post<{ medidos: number }>(`${BASE}/medir`, {}));
  }
}

// ------------------------------------------------------------------ textos

export function etiquetaTipo(t: TipoPropuesta): string {
  switch (t) {
    case 'CUENTA_O_DIA':
      return 'Cuenta o día del anuncio';
    case 'MENSAJE_O_LANDING':
      return 'Mensaje o landing';
    case 'RECUPERAR_INTERESADOS':
      return 'Recuperar interesados';
  }
}

export function etiquetaEstadoPropuesta(e: EstadoPropuesta): string {
  switch (e) {
    case 'PENDIENTE':
      return 'Por decidir';
    case 'APROBADA':
      return 'Aprobada: por hacer';
    case 'HECHA':
      return 'Hecha';
    case 'DESCARTADA':
      return 'Descartada';
  }
}

export function etiquetaVeredicto(v: Veredicto): string {
  switch (v) {
    case 'FUNCIONO':
      return 'Funcionó';
    case 'NO_FUNCIONO':
      return 'No funcionó';
    case 'SIN_EVIDENCIA':
      return 'Sin evidencia';
  }
}

export function etiquetaResultadoValidador(r: ResultadoValidador): string {
  switch (r) {
    case 'AUTOMATICO':
      return 'Pasó el Validador';
    case 'REVISION':
      return 'Pide revisión de una persona';
    case 'BLOQUEADO':
      return 'Bloqueada por el Validador';
  }
}

const REGLAS: Record<string, string> = {
  OK: 'Pasó todas las reglas',
  TIPO_NO_PERMITIDO: 'El tipo de propuesta no está permitido',
  SIN_DATO: 'No trae un dato que la respalde',
  DATO_NO_EN_CONTEXTO: 'El dato que cita no está en las cifras del CRM',
  POCA_EVIDENCIA: 'Hay muy pocos datos para asegurarlo',
  IMPLICA_ACCION_DE_PERSONA: 'La tiene que ejecutar una persona',
  DATO_PERSONAL: 'Menciona datos personales',
  LARGO_EXCEDIDO: 'Es demasiado larga',
  TEXTO_VACIO: 'Está vacía',
};

/** La regla en español: usa el texto que manda el CRM y, si falta, el de la tabla. */
export function etiquetaRegla(regla: string, reglaTexto?: string | null): string {
  return reglaTexto || REGLAS[regla] || regla;
}

/** El motivo de un rechazo del CRM (422 por campo, 409 o 404) en llano; si no hay, uno genérico. */
export function mensajeDePropuesta(e: unknown): string {
  if (e instanceof HttpErrorResponse) {
    const cuerpo = e.error as { detail?: unknown; campos?: Record<string, unknown> } | null;
    const campos = cuerpo?.campos ? Object.values(cuerpo.campos).filter((v): v is string => typeof v === 'string') : [];
    if (campos.length) return campos.join(' ');
    if (typeof cuerpo?.detail === 'string' && cuerpo.detail) return cuerpo.detail;
    if (e.status === 404) return 'Esa propuesta ya no existe o las propuestas con IA no están encendidas en este servidor.';
    if (e.status === 409) return 'La propuesta cambió mientras la mirabas. Se actualizó la lista.';
  }
  return 'No se pudo completar. Revisa la conexión y vuelve a intentarlo.';
}

/** `12.5` → `+12,5 %`. */
export function formatoPct(p: number): string {
  const n = Math.round(p * 10) / 10;
  return `${n > 0 ? '+' : ''}${n.toLocaleString('es-PE', { maximumFractionDigits: 1 })} %`;
}

/** `2026-11-05` → `5 nov`. */
export function etiquetaFecha(iso: string): string {
  const [a, m, d] = iso.slice(0, 10).split('-').map(Number);
  return new Intl.DateTimeFormat('es-PE', { day: 'numeric', month: 'short' }).format(new Date(a, m - 1, d));
}

/** Hoy como AAAA-MM-DD en la hora local, para el `min` del campo de fecha. */
export function hoyIso(hoy = new Date()): string {
  return `${hoy.getFullYear()}-${String(hoy.getMonth() + 1).padStart(2, '0')}-${String(hoy.getDate()).padStart(2, '0')}`;
}

/** Los plazos de medición de una propuesta hecha: el resultado si ya llegó o la fecha en que se mide. */
export interface PlazoMedido {
  plazoDias: 7 | 14;
  resultado: ResultadoDePropuesta | null;
  /** AAAA-MM-DD en que se mide, si todavía no llegó. */
  seMideEl: string | null;
}

export function plazosDe(p: PropuestaDeMejora): PlazoMedido[] {
  return ([7, 14] as const).map((plazoDias) => {
    const resultado = p.resultados.find((r) => r.plazoDias === plazoDias) ?? null;
    let seMideEl: string | null = null;
    if (!resultado && p.hechaEn) {
      const h = new Date(p.hechaEn);
      h.setDate(h.getDate() + plazoDias);
      seMideEl = hoyIso(h);
    }
    return { plazoDias, resultado, seMideEl };
  });
}
