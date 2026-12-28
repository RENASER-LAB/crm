import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { Sesion } from '../auth/sesion';
import { FalloBandeja, falloDe, mensajePorEstado } from './bandeja-api';

/** Lo que WhatsApp deja mandar, con sus nombres en la API. */
export type ClaseDeArchivo = 'image' | 'video' | 'audio' | 'document' | 'sticker';

export interface DatosDeArchivo {
  /** UUIDv7 que pone el navegador: el mismo en cada reintento. */
  readonly archivo_id: string;
  readonly clase: ClaseDeArchivo;
  readonly tipo: string;
  readonly nombre: string;
  readonly bytes: number;
  readonly nota_de_voz: boolean;
  readonly ancho?: number;
  readonly alto?: number;
  readonly segundos?: number;
  /** Un sticker del equipo: no se sube, el CRM lo copia al chat (spec 055). */
  readonly sticker_id?: string;
}
export type EstadoDeSubida = 'SUBIENDO' | 'LISTO';

/**
 * Subir al CRM los archivos que se mandan por WhatsApp (spec 053). Está escrito a mano, como `exportarContactos`: el cliente generado no manda
 * bytes ni dice cuánto va. El navegador nunca recibe un enlace: solo el identificador, atado a su chat.
 */
@Injectable({ providedIn: 'root' })
export class ArchivosApi {
  private readonly http = inject(HttpClient);
  private readonly sesion = inject(Sesion);

  /** Lo anota en su chat, si a esa persona se le puede mandar ahora. Repetirlo dice cómo va. */
  async registrar(chat: string, archivo: DatosDeArchivo): Promise<EstadoDeSubida> {
    try {
      const r = await firstValueFrom(this.http.post<{ estado: EstadoDeSubida }>(ruta(chat), archivo));
      return r.estado;
    } catch (e) {
      throw falloDe(e);
    }
  }

  /**
   * Los bytes, tal cual. Con XMLHttpRequest: es lo único que dice cuánto se lleva subido. `ngsw-bypass` la aparta del service worker, que ni
   * guarda estos archivos ni deja ver el avance.
   */
  subir(chat: string, id: string, contenido: Blob, alAvanzar: (parte: number) => void, corte: AbortSignal): Promise<void> {
    return new Promise((listo, falla) => {
      const x = new XMLHttpRequest();
      const cortar = () => x.abort();
      const fin = (hacer: () => void) => () => {
        corte.removeEventListener('abort', cortar);
        hacer();
      };
      x.open('PUT', `${ruta(chat)}/${encodeURIComponent(id)}`);
      const clave = this.sesion.cabecera();
      if (clave) x.setRequestHeader('Authorization', clave);
      x.setRequestHeader('Content-Type', 'application/octet-stream');
      x.setRequestHeader('ngsw-bypass', 'true');
      x.upload.onprogress = (e) => e.lengthComputable && alAvanzar(e.loaded / e.total);
      x.onload = fin(() => {
        if (x.status >= 200 && x.status < 300) return listo();
        if (x.status === 401) this.sesion.expirada();
        falla(falloDeRespuesta(x.status, x.responseText));
      });
      x.onerror = x.ontimeout = fin(() => falla(new FalloBandeja(0, null, true, mensajePorEstado(0))));
      x.onabort = fin(() => falla(new FalloBandeja(0, 'cancelado', false, '')));
      if (corte.aborted) return falla(new FalloBandeja(0, 'cancelado', false, ''));
      corte.addEventListener('abort', cortar);
      x.send(contenido);
    });
  }

  /** Lo que se subió y ya no se va a mandar. Si falla no importa: el servidor lo borra solo a las 24 horas. */
  async cancelar(chat: string, id: string): Promise<void> {
    await firstValueFrom(this.http.delete(`${ruta(chat)}/${encodeURIComponent(id)}`)).catch(() => undefined);
  }
}

const ruta = (chat: string) => `/api/bandeja/conversaciones/${encodeURIComponent(chat)}/archivos`;

function falloDeRespuesta(status: number, texto: string): FalloBandeja {
  let codigo: string | null = null;
  try {
    const c = (JSON.parse(texto) as { code?: unknown } | null)?.code;
    codigo = typeof c === 'string' ? c : null;
  } catch {
    // Lo contestó otro (Caddy, por ejemplo): solo se sabe el estado.
  }
  return new FalloBandeja(status, codigo, status >= 500, mensajePorEstado(status, codigo));
}
