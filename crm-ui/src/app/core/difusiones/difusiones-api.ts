import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { textoDeError } from '../../shared/error-http';

/**
 * Difusión con plantilla (spec 046): importar una lista de personas que aceptaron recibir mensajes y enviarles una
 * plantilla aprobada de WhatsApp. El CRM decide quién queda fuera (baja, postulante, no aceptó, repetido).
 */

export type ResultadoFilaLista = 'ACEPTO' | 'NO_ACEPTO' | 'DUPLICADO' | 'INVALIDO' | 'BAJA';

export interface FilaLista {
  fila: number;
  resultado: ResultadoFilaLista;
  motivo?: string | null;
}

/** Lo que dice el CRM del archivo. En la simulación no se guarda nada y `listaId` es nulo. */
export interface InformeLista {
  simulacion: boolean;
  listaId: string | null;
  filas: number;
  aceptaron: number;
  noAceptaron: number;
  duplicados: number;
  invalidos: number;
  conBaja: number;
  detalle: FilaLista[];
}

export interface ListaImportada {
  id: string;
  nombre: string;
  archivo: string;
  aceptaron: number;
  creadoEn: string;
}

/** Una plantilla aprobada de la cuenta. `variables` es cuántos {{n}} tiene el cuerpo. */
export interface PlantillaAprobada {
  nombre: string;
  idioma: string;
  categoria: string;
  cuerpo: string;
  variables: number;
  botones: string[];
}

export interface PedidoDifusion {
  marcaId: string;
  cuentaId: string;
  plantilla: string;
  idioma: string;
  /** «1» → «{nombre}» (la persona) o un texto fijo. */
  variables: Record<string, string>;
  /** Lo que se escribe cuando falta el nombre. */
  respaldoNombre: string;
  fuentes: { listas: string[]; inscritosAnteriores: boolean };
  /** Solo con la plantilla `invitacion_evento`: a qué evento se invita (obligatorio con ella). */
  eventoId?: string;
}

/** La plantilla que invita a un evento y por eso pide cuál. */
export const PLANTILLA_INVITACION = 'invitacion_evento';

export interface QuienesQuedanFuera {
  baja: number;
  postulante: number;
  noAcepto: number;
  repetidos: number;
  /** Ya inscritos en el evento al que se invita (solo con `invitacion_evento`). */
  inscritos?: number;
}

export interface VistaPreviaDifusion {
  publico: number;
  fuera: QuienesQuedanFuera;
  ejemplo: string;
}

export type EstadoDifusion = 'PENDIENTE' | 'EN_CURSO' | 'ENVIANDO' | 'TERMINADA' | 'CANCELADA' | string;

export interface ResumenDifusion {
  id: string;
  plantilla: string;
  creadoEn: string;
  estado: EstadoDifusion;
  publico: number;
  enviados: number;
  noEnviados: number;
  enEspera: number;
  /** Nulo si la plantilla no tiene un botón ligado a una respuesta (solo las invitaciones a un evento cuentan). */
  respondieron: number | null;
}

export interface DetalleDifusion extends ResumenDifusion {
  /** Por qué no salió, con cuántas personas cada uno. */
  motivos: Record<string, number>;
}

/** Hay más por salir: el resultado se refresca solo. */
export function sigueEnCurso(d: Pick<ResumenDifusion, 'estado' | 'enEspera'>): boolean {
  return d.enEspera > 0 || d.estado === 'PENDIENTE' || d.estado === 'EN_CURSO' || d.estado === 'ENVIANDO';
}

/** El texto de un fallo del CRM: su mensaje, o uno general. */
export function errorDeDifusion(e: unknown, general = 'No se pudo completar. Revisa la conexión y vuelve a intentarlo.'): string {
  return textoDeError(e, {}, general);
}

const BASE = '/api/admin/difusiones';

@Injectable({ providedIn: 'root' })
export class DifusionesApi {
  private readonly http = inject(HttpClient);

  /** Simular (`simular=true`) no guarda nada; con `false` guarda la lista. */
  importarLista(marcaId: string, nombre: string, archivo: File, simular: boolean): Promise<InformeLista> {
    const cuerpo = new FormData();
    cuerpo.append('archivo', archivo);
    const params = new HttpParams().set('marcaId', marcaId).set('nombre', nombre).set('simular', String(simular));
    return firstValueFrom(this.http.post<InformeLista>(`${BASE}/listas`, cuerpo, { params }));
  }

  listas(marcaId: string): Promise<ListaImportada[]> {
    return firstValueFrom(this.http.get<ListaImportada[]>(`${BASE}/listas`, { params: new HttpParams().set('marcaId', marcaId) }));
  }

  plantillas(cuentaId: string): Promise<PlantillaAprobada[]> {
    return firstValueFrom(this.http.get<PlantillaAprobada[]>(`${BASE}/plantillas`, { params: new HttpParams().set('cuentaId', cuentaId) }));
  }

  vistaPrevia(pedido: PedidoDifusion): Promise<VistaPreviaDifusion> {
    return firstValueFrom(this.http.post<VistaPreviaDifusion>(`${BASE}/vista-previa`, pedido));
  }

  /** Confirma y envía. Con la misma `clave` un reintento no duplica la difusión. */
  confirmar(pedido: PedidoDifusion, clave: string): Promise<{ id: string; publico: number }> {
    return firstValueFrom(this.http.post<{ id: string; publico: number }>(BASE, pedido, { headers: { 'Idempotency-Key': clave } }));
  }

  listar(marcaId: string): Promise<ResumenDifusion[]> {
    return firstValueFrom(this.http.get<ResumenDifusion[]>(BASE, { params: new HttpParams().set('marcaId', marcaId) }));
  }

  consultar(id: string): Promise<DetalleDifusion> {
    return firstValueFrom(this.http.get<DetalleDifusion>(`${BASE}/${encodeURIComponent(id)}`));
  }
}
