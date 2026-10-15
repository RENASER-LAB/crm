import { HttpClient, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import {
  CuentaAuto,
  Decision,
  Embudo,
  FiltroInteracciones,
  Interaccion,
  Publicacion,
  Puente,
  RedAuto,
  Regla,
  ReglaNueva,
  SaludCuenta,
  TipoEvento,
} from './tipos';

export * from './tipos';

const BASE = '/api/admin/redes/automatizaciones';

/** Un fallo ya en palabras de la consola. Nunca se enseña el `message` del servidor: puede traer detalles internos. */
export class FalloRedesAuto extends Error {
  constructor(
    readonly status: number,
    readonly codigo: string | null,
    mensaje: string,
  ) {
    super(mensaje);
    this.name = 'FalloRedesAuto';
  }
}

export function mensajeDeFallo(status: number, codigo: string | null = null): string {
  if (codigo === 'capacidad_ausente') return 'Esta red no permite esa acción, así que la regla no se puede activar.';
  switch (status) {
    case 0:
      return 'No hay conexión. Revisa el internet de este equipo y vuelve a intentarlo.';
    case 400:
    case 422:
      return 'Hay algo en el formulario que el sistema no aceptó. Revisa los campos marcados.';
    case 401:
      return 'Tu sesión venció. Vuelve a entrar a la consola.';
    case 404:
      return 'Ya no existe. Puede que otra persona lo haya quitado.';
    case 409:
      return 'Otra persona cambió esto mientras tanto. Ya lo actualizamos: revisa y vuelve a intentarlo.';
    case 502:
    case 503:
    case 504:
      return 'El servicio de redes no responde ahora mismo. Vuelve a intentarlo en un momento.';
    default:
      return 'No se pudo completar. Vuelve a intentarlo.';
  }
}

export function falloDe(error: unknown): FalloRedesAuto {
  if (error instanceof FalloRedesAuto) return error;
  if (!(error instanceof HttpErrorResponse)) return new FalloRedesAuto(0, null, mensajeDeFallo(0));
  const cuerpo: unknown = error.error;
  const codigo =
    cuerpo && typeof cuerpo === 'object' && 'code' in cuerpo && typeof cuerpo.code === 'string' ? cuerpo.code : null;
  return new FalloRedesAuto(error.status, codigo, mensajeDeFallo(error.status, codigo));
}

/**
 * Cliente de la consola para las automatizaciones de redes: `/api/admin/redes/automatizaciones`
 * (spec 014, contracts/redes-feed-y-crm.md). La consola habla con el CRM, nunca con el portero.
 */
@Injectable({ providedIn: 'root' })
export class RedesAutoApi {
  private readonly http = inject(HttpClient);

  private pedir<T>(promesa: Promise<T>): Promise<T> {
    return promesa.catch((e) => {
      throw falloDe(e);
    });
  }

  // ---------------------------------------------------------------- cuentas
  cuentas(): Promise<CuentaAuto[]> {
    return this.pedir(firstValueFrom(this.http.get<CuentaAuto[]>(`${BASE}/cuentas`))).then((r) => r ?? []);
  }

  /** Empieza la conexión: el CRM da la dirección de la red a la que hay que ir a dar permiso. */
  iniciarConexion(red: RedAuto): Promise<{ url: string }> {
    return this.pedir(firstValueFrom(this.http.post<{ url: string }>(`${BASE}/cuentas/${red}/oauth/inicio`, {})));
  }

  pausar(id: string): Promise<CuentaAuto> {
    return this.pedir(firstValueFrom(this.http.post<CuentaAuto>(`${BASE}/cuentas/${enc(id)}/pausar`, {})));
  }

  reanudar(id: string): Promise<CuentaAuto> {
    return this.pedir(firstValueFrom(this.http.post<CuentaAuto>(`${BASE}/cuentas/${enc(id)}/reanudar`, {})));
  }

  desconectar(id: string): Promise<void> {
    return this.pedir(firstValueFrom(this.http.post<void>(`${BASE}/cuentas/${enc(id)}/desconectar`, {})));
  }

  salud(id: string): Promise<SaludCuenta> {
    return this.pedir(firstValueFrom(this.http.get<SaludCuenta>(`${BASE}/cuentas/${enc(id)}/salud`)));
  }

  // ---------------------------------------------------------------- reglas
  reglas(): Promise<Regla[]> {
    return this.pedir(firstValueFrom(this.http.get<Regla[]>(`${BASE}/reglas`))).then((r) => r ?? []);
  }

  crearRegla(cuerpo: ReglaNueva): Promise<Regla> {
    return this.pedir(firstValueFrom(this.http.post<Regla>(`${BASE}/reglas`, cuerpo)));
  }

  cambiarRegla(id: string, cuerpo: ReglaNueva): Promise<Regla> {
    return this.pedir(firstValueFrom(this.http.put<Regla>(`${BASE}/reglas/${enc(id)}`, cuerpo)));
  }

  borrarRegla(id: string): Promise<void> {
    return this.pedir(firstValueFrom(this.http.delete<void>(`${BASE}/reglas/${enc(id)}`)));
  }

  activarRegla(id: string, activa: boolean): Promise<Regla> {
    const accion = activa ? 'activar' : 'desactivar';
    return this.pedir(firstValueFrom(this.http.post<Regla>(`${BASE}/reglas/${enc(id)}/${accion}`, {})));
  }

  /** Prueba sin enviar nada: la regla (guardada o borrador) contra un comentario o mensaje de ejemplo. */
  simular(regla: ReglaNueva | { id: string }, evento: { tipo: TipoEvento; texto: string; usuario?: string }): Promise<Decision[]> {
    const cuerpo = 'id' in regla ? { id: regla.id, evento } : { regla, evento };
    return this.pedir(
      firstValueFrom(this.http.post<{ decisiones: Decision[] }>(`${BASE}/reglas/simular`, cuerpo)),
    ).then((r) => r?.decisiones ?? []);
  }

  publicaciones(cuenta: string): Promise<Publicacion[]> {
    const params = new HttpParams().set('cuenta', cuenta);
    return this.pedir(firstValueFrom(this.http.get<Publicacion[]>(`${BASE}/publicaciones`, { params }))).then((r) => r ?? []);
  }

  // ---------------------------------------------------------------- registro, embudo y puente
  interacciones(f: FiltroInteracciones): Promise<Interaccion[]> {
    let params = new HttpParams();
    if (f.cuenta) params = params.set('cuenta', f.cuenta);
    if (f.publicacion) params = params.set('publicacion', f.publicacion);
    if (f.q?.trim()) params = params.set('q', f.q.trim());
    if (f.resultado) params = params.set('resultado', f.resultado);
    return this.pedir(firstValueFrom(this.http.get<Interaccion[]>(`${BASE}/interacciones`, { params }))).then((r) => r ?? []);
  }

  embudo(publicacion: string | null, desde: string, hasta: string): Promise<Embudo> {
    let params = new HttpParams().set('desde', desde).set('hasta', hasta);
    if (publicacion) params = params.set('publicacion', publicacion);
    return this.pedir(firstValueFrom(this.http.get<Embudo>(`${BASE}/embudo`, { params })));
  }

  puente(campana: string, red: RedAuto | string): Promise<Puente> {
    const params = new HttpParams().set('campana', campana).set('red', red);
    return this.pedir(firstValueFrom(this.http.get<Puente>(`${BASE}/puente`, { params })));
  }
}

const enc = encodeURIComponent;
