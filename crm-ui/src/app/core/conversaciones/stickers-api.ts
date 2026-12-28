import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, firstValueFrom } from 'rxjs';
import { falloDe } from './bandeja-api';

/** Un sticker de los del equipo (spec 055). */
export interface StickerGuardado {
  readonly id: string;
  /** SHA-256 de su archivo: con ella se sabe si uno que llegó ya está guardado. */
  readonly huella: string;
  readonly animado: boolean;
  readonly bytes: number;
}

const RUTA = '/api/bandeja/stickers';

/** Su imagen. Nunca cambia: el navegador la pide una sola vez. */
export const urlDeSticker = (id: string) => `${RUTA}/${encodeURIComponent(id)}/medio`;

/** La colección de stickers del equipo, en el CRM. Escrita a mano, como `archivos-api.ts`. Mandar uno es `ArchivosApi.registrar` y el envío de siempre. */
@Injectable({ providedIn: 'root' })
export class StickersApi {
  private readonly http = inject(HttpClient);

  /** El último guardado, primero. */
  async todos(): Promise<StickerGuardado[]> {
    return (await pedir(this.http.get<{ items: StickerGuardado[] }>(RUTA))).items;
  }

  crear(contenido: Blob): Promise<StickerGuardado> {
    return pedir(this.http.post<StickerGuardado>(RUTA, contenido, { headers: { 'Content-Type': 'image/webp' } }));
  }

  /** El de un mensaje: lo busca el servidor. `delEquipo`: lo mandó el equipo desde aquí. */
  guardar(chat: string, mensaje: string, delEquipo: boolean): Promise<StickerGuardado> {
    const ruta = `/api/bandeja/conversaciones/${encodeURIComponent(chat)}/mensajes/${encodeURIComponent(mensaje)}/sticker`;
    return pedir(this.http.post<StickerGuardado>(ruta + (delEquipo ? '?archivo=true' : ''), null));
  }

  quitar(id: string): Promise<unknown> {
    return pedir(this.http.delete(`${RUTA}/${encodeURIComponent(id)}`));
  }

  /** Deshacer. */
  recuperar(id: string): Promise<unknown> {
    return pedir(this.http.post(`${RUTA}/${encodeURIComponent(id)}/recuperar`, null));
  }
}

async function pedir<T>(o: Observable<T>): Promise<T> {
  try {
    return await firstValueFrom(o);
  } catch (e) {
    throw falloDe(e);
  }
}
