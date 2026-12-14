import { HttpClient, HttpErrorResponse, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { Dias, DetalleCuenta, Explicacion, Formato, Red, Tablero } from './modelos';

const BASE = '/api/admin/redes/analisis';

/** Lo que responde `POST /lecturas`: 202 la lanzó; 409 `lectura_en_curso` ya había una. */
export type ResultadoLectura = 'LANZADA' | 'EN_CURSO';

/** Un aviso para la pantalla, ya en español de Perú y sin jerga. */
export interface AvisoAnalisis {
  codigo: 'APAGADO' | 'POCAS_PUBLICACIONES' | 'SIN_CONEXION' | 'OTRO';
  texto: string;
}

export const TEXTO_POCAS_PUBLICACIONES = 'Todavía hay pocas publicaciones para sacar conclusiones.';

/** Traduce un error de la API a un aviso. El `detail` del servidor solo se usa si es lo único que hay. */
export function avisoDeErrorAnalisis(error: unknown): AvisoAnalisis {
  if (!(error instanceof HttpErrorResponse)) {
    return { codigo: 'OTRO', texto: 'Algo salió mal al leer el análisis de contenido.' };
  }
  if (error.status === 0) {
    return {
      codigo: 'SIN_CONEXION',
      texto: 'No se pudo contactar con el CRM. Revisa la conexión y vuelve a intentarlo.',
    };
  }
  const cuerpo = (error.error ?? {}) as { codigo?: string; detail?: string };
  if (error.status === 404) {
    return { codigo: 'APAGADO', texto: 'El análisis de contenido no está encendido en este servidor.' };
  }
  if (error.status === 422 && cuerpo.codigo === 'pocas_publicaciones') {
    return { codigo: 'POCAS_PUBLICACIONES', texto: TEXTO_POCAS_PUBLICACIONES };
  }
  return { codigo: 'OTRO', texto: cuerpo.detail || `El servidor respondió ${error.status}.` };
}

/** El segmento de la ruta de la consola (`/analisis-contenido/instagram/…`) → la red de la API. */
export function redDeSegmento(segmento: string | null | undefined): Red | null {
  const s = (segmento ?? '').toLowerCase();
  return s === 'instagram' ? 'INSTAGRAM' : s === 'facebook' ? 'FACEBOOK' : null;
}

export function segmentoDeRed(red: Red): string {
  return red === 'INSTAGRAM' ? 'instagram' : 'facebook';
}

/**
 * El cliente de `/api/admin/redes/analisis` (spec 050). Todo sale de lo guardado en el CRM: abrir la pantalla no
 * consulta a Meta. La clave de Meta nunca llega aquí.
 */
@Injectable({ providedIn: 'root' })
export class AnalisisContenidoApi {
  private readonly http = inject(HttpClient);

  /** `habilitado` falso: el módulo está apagado en el servidor y la entrada del menú no aparece. */
  estado(): Promise<{ habilitado: boolean }> {
    return firstValueFrom(this.http.get<{ habilitado: boolean }>(`${BASE}/estado`));
  }

  tablero(dias: Dias): Promise<Tablero> {
    return firstValueFrom(
      this.http.get<Tablero>(BASE, { params: new HttpParams().set('dias', dias) }),
    );
  }

  detalle(red: Red, cuentaId: string, dias: Dias): Promise<DetalleCuenta> {
    return firstValueFrom(
      this.http.get<DetalleCuenta>(`${BASE}/cuentas/${red}/${encodeURIComponent(cuentaId)}`, {
        params: new HttpParams().set('dias', dias),
      }),
    );
  }

  /** «Actualizar ahora». El 409 no es un error: ya hay una lectura corriendo. */
  async actualizarAhora(): Promise<ResultadoLectura> {
    try {
      await firstValueFrom(this.http.post<unknown>(`${BASE}/lecturas`, {}));
      return 'LANZADA';
    } catch (e) {
      if (e instanceof HttpErrorResponse && e.status === 409) return 'EN_CURSO';
      throw e;
    }
  }

  /** La última explicación de ese formato y ese periodo, o `null` si nunca se pidió (204). */
  explicacion(red: Red, cuentaId: string, formato: Formato, dias: Dias): Promise<Explicacion | null> {
    return firstValueFrom(
      this.http.get<Explicacion | null>(`${BASE}/cuentas/${red}/${encodeURIComponent(cuentaId)}/explicaciones`, {
        params: new HttpParams().set('formato', formato).set('dias', dias),
      }),
    ).then((e) => e ?? null);
  }

  /** 202: queda en la cola. «Volver a generar» manda `regenerar`. 422 `pocas_publicaciones` si hay menos de 8. */
  pedirExplicacion(red: Red, cuentaId: string, formato: Formato, dias: Dias, regenerar: boolean): Promise<Explicacion | null> {
    return firstValueFrom(
      this.http.post<Explicacion | null>(
        `${BASE}/cuentas/${red}/${encodeURIComponent(cuentaId)}/explicaciones`,
        { formato, dias, regenerar },
      ),
    ).then((e) => e ?? null);
  }
}
