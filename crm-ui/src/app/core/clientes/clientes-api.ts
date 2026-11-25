import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { textoDeError } from '../../shared/error-http';

/**
 * Clientes de una marca (spec 040, C8): quién ya compró algo de la marca y en qué programa. Se marca a mano en la ficha o se
 * importa de una lista; el CRM se lo cuenta al bot, que ya no lo trata como un lead nuevo.
 */
/** De dónde salió: a mano, de un CSV o de un pago confirmado. */
export type OrigenCliente = 'MANUAL' | 'IMPORTACION' | 'PAGO';

export const ETIQUETA_ORIGEN: Record<OrigenCliente, string> = { MANUAL: 'A mano', IMPORTACION: 'CSV', PAGO: 'Pago' };

export interface ClienteDeMarca {
  id: string;
  /** Enmascarado. */
  telefono: string;
  nombre?: string | null;
  programa: string;
  compradoEn: string | null;
  nota?: string | null;
  origen: OrigenCliente;
}

export interface PaginaClientes {
  items: ClienteDeMarca[];
  total: number;
  tamano?: number;
}

export type ResultadoFila = 'ALTA' | 'ACTUALIZACION' | 'DUPLICADA' | 'RECHAZADA';

export interface FilaImportacion {
  fila: number;
  resultado: ResultadoFila;
  motivo?: string | null;
  programa?: string | null;
}

/** Lo que dice el CRM de una lista: en la simulación nada se escribe. */
export interface InformeImportacion {
  simulacion: boolean;
  altas: number;
  actualizaciones: number;
  duplicadas: number;
  rechazadas: number;
  filas: FilaImportacion[];
}

export interface ClienteDePersona {
  id: string;
  marcaId: string;
  marca: string;
  programa: string;
  compradoEn: string | null;
  nota?: string | null;
  origen: OrigenCliente;
}

export interface ClienteNuevo {
  marcaId: string;
  programa: string;
  compradoEn: string | null;
  nota: string | null;
}

export const LIMITES_CLIENTES = { programa: 120, nota: 200, mensaje: 600, filas: 5000 } as const;
export const VARIABLES_MENSAJE = ['{nombre}', '{programa}', '{asistente}'] as const;

export const ETIQUETA_RESULTADO: Record<ResultadoFila, string> = {
  ALTA: 'Alta nueva', ACTUALIZACION: 'Se actualiza', DUPLICADA: 'Repetida en el archivo', RECHAZADA: 'Rechazada',
};

/** Si el archivo no es un CSV, cómo guardarlo (mientras el CRM no lea Excel); nulo si sirve. */
export function errorDeArchivoClientes(archivo: Pick<File, 'name' | 'size'>): string | null {
  if (/\.xlsx?$/i.test(archivo.name)) {
    return 'Por ahora solo se lee CSV. En Excel: Archivo, Guardar como, «CSV UTF-8 (delimitado por comas)», y súbelo de nuevo.';
  }
  if (!/\.csv$/i.test(archivo.name)) return 'Sube un archivo CSV con las columnas telefono, programa, fecha (opcional) y nombre (opcional).';
  if (archivo.size === 0) return 'El archivo está vacío.';
  return null;
}

/** Una fecha `2026-11-03` o su ausencia, no futura (FR-34). */
export function errorDeFechaCompra(fecha: string | null, hoy: string = new Date().toLocaleDateString('en-CA')): string | null {
  if (!fecha) return null;
  return fecha > hoy ? 'La fecha de compra no puede ser futura.' : null;
}

const POR_CODIGO: Record<string, string> = {
  marca_archivada: 'La marca está archivada: restáurala para cambiar sus clientes.',
  demasiadas_filas: `La lista tiene más de ${LIMITES_CLIENTES.filas} filas. Divídela en archivos más chicos.`,
};
export const errorDeClientes = (e: unknown): string => textoDeError(e, POR_CODIGO);

@Injectable({ providedIn: 'root' })
export class ClientesApi {
  private readonly http = inject(HttpClient);

  listar(marcaId: string, q: string, pagina: number): Promise<PaginaClientes> {
    let p = new HttpParams();
    if (q.trim()) p = p.set('q', q.trim());
    if (pagina > 0) p = p.set('pagina', String(pagina));
    return firstValueFrom(this.http.get<PaginaClientes>(`/api/admin/marcas/${marcaId}/clientes`, { params: p }));
  }

  /** Con `simular` el CRM solo informa; sin él, escribe lo válido. */
  importar(marcaId: string, archivo: File, simular: boolean): Promise<InformeImportacion> {
    const cuerpo = new FormData();
    cuerpo.append('archivo', archivo);
    return firstValueFrom(
      this.http.post<InformeImportacion>(`/api/admin/marcas/${marcaId}/clientes/importacion`, cuerpo, { params: { simular: String(simular) } }),
    );
  }

  mensaje(marcaId: string): Promise<{ mensaje: string | null }> {
    return firstValueFrom(this.http.get<{ mensaje: string | null }>(`/api/admin/marcas/${marcaId}/clientes/mensaje`));
  }

  guardarMensaje(marcaId: string, mensaje: string | null): Promise<{ mensaje: string | null }> {
    return firstValueFrom(this.http.put<{ mensaje: string | null }>(`/api/admin/marcas/${marcaId}/clientes/mensaje`, { mensaje }));
  }

  deLaPersona(contactoId: string): Promise<ClienteDePersona[]> {
    return firstValueFrom(this.http.get<ClienteDePersona[]>(`/api/admin/contactos/${contactoId}/clientes`));
  }

  marcar(contactoId: string, c: ClienteNuevo): Promise<ClienteDePersona> {
    return firstValueFrom(this.http.post<ClienteDePersona>(`/api/admin/contactos/${contactoId}/clientes`, c));
  }

  quitar(contactoId: string, id: string): Promise<void> {
    return firstValueFrom(this.http.delete<void>(`/api/admin/contactos/${contactoId}/clientes/${id}`));
  }
}
