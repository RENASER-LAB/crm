import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { nuevoId } from '../../shared/id';
import { AgenteMarca, Documento, DocumentoNuevo, EstadoAgente, GuardarAgente } from './agente-modelos';

/**
 * Agente con IA (spec 041): instrucciones por marca con sus versiones, documentos del segundo cerebro y estado del modelo.
 * La consola habla con el CRM (`/api/admin`); el CRM habla con el bot y con el servicio de modelos.
 */

const POR_CODIGO: Record<string, string> = {
  version_desactualizada: 'Alguien guardó otra versión mientras editabas. Ya cargamos la vigente: revisa y vuelve a guardar.',
  revision_obsoleta: 'Alguien cambió este documento mientras lo editabas. Ya lo recargamos: revisa y vuelve a guardar.',
  variable_desconocida: 'Un texto usa una variable que no existe. Usa solo {nombre}, {marca} o {asistente}.',
  marca_archivada: 'La marca está archivada: restáurala para cambiar su agente.',
  demasiados_documentos: 'Ya hay 200 documentos: quita uno para agregar otro.',
  sin_permiso: 'No tienes permiso para encender o apagar el agente.',
};

/** Un fallo del CRM ya en llano; `conflicto` = alguien se adelantó (409). Nunca muestra el `message` crudo. */
export class ErrorAgente extends Error {
  constructor(
    mensaje: string,
    readonly status: number,
    readonly codigo: string | null,
  ) {
    super(mensaje);
    this.name = 'ErrorAgente';
  }
  get conflicto(): boolean {
    return this.status === 409;
  }
}

export function leerErrorAgente(e: unknown, porDefecto = 'No se pudo completar. Revisa la conexión y vuelve a intentarlo.'): ErrorAgente {
  if (e instanceof ErrorAgente) return e;
  if (e instanceof HttpErrorResponse) {
    const cuerpo = e.error as { code?: unknown; codigo?: unknown } | null;
    const crudo = cuerpo?.code ?? cuerpo?.codigo;
    const codigo = typeof crudo === 'string' ? crudo : null;
    if (codigo && POR_CODIGO[codigo]) return new ErrorAgente(POR_CODIGO[codigo], e.status, codigo);
    if (e.status === 0) return new ErrorAgente('No hay conexión con el servidor.', 0, codigo);
    if (e.status === 403) return new ErrorAgente(POR_CODIGO['sin_permiso'], 403, codigo);
    if (e.status === 409) return new ErrorAgente(POR_CODIGO['version_desactualizada'], 409, codigo);
    if (e.status === 422) return new ErrorAgente('Revisa los largos y las variables: el CRM no aceptó los datos.', 422, codigo);
    return new ErrorAgente(porDefecto, e.status, codigo);
  }
  return new ErrorAgente(porDefecto, -1, null);
}

@Injectable({ providedIn: 'root' })
export class AgenteApi {
  private readonly http = inject(HttpClient);

  private base(marcaId: string): string {
    return `/api/admin/marcas/${encodeURIComponent(marcaId)}`;
  }

  instrucciones(marcaId: string): Promise<AgenteMarca> {
    return firstValueFrom(this.http.get<AgenteMarca>(`${this.base(marcaId)}/agente`));
  }

  guardar(marcaId: string, cuerpo: GuardarAgente): Promise<AgenteMarca> {
    return firstValueFrom(this.http.put<AgenteMarca>(`${this.base(marcaId)}/agente`, cuerpo));
  }

  /** Crea una versión nueva que es copia de la `n`; la historia no se borra. */
  restaurar(marcaId: string, n: number): Promise<AgenteMarca> {
    return firstValueFrom(this.http.post<AgenteMarca>(`${this.base(marcaId)}/agente/versiones/${n}/restaurar`, {}));
  }

  async documentos(marcaId: string): Promise<Documento[]> {
    // El CRM responde {items, total} (contrato DocumentosDeMarca); se acepta también un arreglo suelto.
    const r = await firstValueFrom(this.http.get<Documento[] | { items: Documento[] }>(`${this.base(marcaId)}/documentos`));
    return Array.isArray(r) ? r : (r.items ?? []);
  }

  /** Reintentar con la misma `clave` no crea otro documento. */
  crearDocumento(marcaId: string, cuerpo: DocumentoNuevo, clave: string = nuevoId()): Promise<Documento> {
    return firstValueFrom(this.http.post<Documento>(`${this.base(marcaId)}/documentos`, cuerpo, { headers: { 'Idempotency-Key': clave } }));
  }

  cambiarDocumento(marcaId: string, id: string, cuerpo: DocumentoNuevo, revision: number): Promise<Documento> {
    return firstValueFrom(this.http.put<Documento>(`${this.base(marcaId)}/documentos/${id}`, { ...cuerpo, revision }));
  }

  quitarDocumento(marcaId: string, id: string): Promise<void> {
    return firstValueFrom(this.http.delete<void>(`${this.base(marcaId)}/documentos/${id}`));
  }

  estado(): Promise<EstadoAgente> {
    return firstValueFrom(this.http.get<EstadoAgente>('/api/admin/agente/estado'));
  }
}
