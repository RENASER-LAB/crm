import { Injectable, inject } from '@angular/core';
import { ArchivosApi, DatosDeArchivo } from '../../../core/conversaciones/archivos-api';
import { FalloBandeja, MensajeBandeja, falloDe } from '../../../core/conversaciones/bandeja-api';
import { StickerGuardado, urlDeSticker } from '../../../core/conversaciones/stickers-api';
import { nuevoId } from '../../../shared/id';
import { ConversacionAbierta } from '../conversacion-abierta';
import { EnvioConversacion } from '../envio';
import { textoDeFallo } from '../presentacion';
import type { SesionChat } from '../sesion-chat';
import { ArchivoEnCamino, datosDe } from './en-camino';
import { ArchivosLocales } from './locales';

/** Un archivo listo para subir: revisado y, si es una foto grande, ya achicado. */
export interface ArchivoListo {
  readonly datos: Omit<DatosDeArchivo, 'archivo_id'>;
  readonly contenido: Blob;
  readonly leyenda: string;
}

/** Subir otra vez el mismo archivo no lo duplica: si se corta, se insiste sin preguntar. */
const ESPERAS_MS = [1_000, 3_000, 6_000];
/** Sin respuesta, o el servidor se cansó de esperar los bytes y contestó él (408). */
const CORTADA = new Set([0, 408]);
const PASAJERO = new Set(['subida_en_curso', 'subidas_ocupadas', 'subida_incompleta']);

/**
 * Los archivos que se mandan desde el chat (spec 053). Primero suben al CRM, de uno en uno por chat, y solo entonces salen por la cola de los
 * textos (`envio.ts`): mientras suben se puede seguir escribiendo o pasar a otro chat.
 *
 * Todo trabaja sobre la sesión del chat en que se eligieron, nunca sobre «el chat abierto»: un archivo no puede terminar en el de otra persona.
 */
@Injectable({ providedIn: 'root' })
export class SubidasDeChat {
  private readonly api = inject(ArchivosApi);
  private readonly abierta = inject(ConversacionAbierta);
  private readonly envio = inject(EnvioConversacion);
  private readonly locales = inject(ArchivosLocales);

  private readonly trabajando = new Set<SesionChat>();
  private readonly cortes = new Map<string, AbortController>();
  /** Las pausas entre intentos. */
  esperas = ESPERAS_MS;

  /** `chat`: en cuál se eligieron. Falso si ya no es el que se ve: no se manda nada. */
  mandar(chat: string, listos: readonly ArchivoListo[]): boolean {
    const s = this.abierta.sesion();
    if (s.id !== chat || !listos.length) return false;
    return this.sumar(s, listos.map((l) => {
      const datos: DatosDeArchivo = { archivo_id: nuevoId(), ...l.datos };
      this.locales.poner(datos.archivo_id, l.contenido);
      return nuevo(s, datos, datos.clase === 'audio' ? '' : l.leyenda.trim(), l.contenido);
    }));
  }

  /** Un sticker del equipo (spec 055): es un archivo más, solo que no hay nada que subir. */
  mandarSticker(chat: string, sticker: StickerGuardado): boolean {
    const s = this.abierta.sesion();
    if (s.id !== chat) return false;
    const datos: DatosDeArchivo = {
      archivo_id: nuevoId(), clase: 'sticker', tipo: 'image/webp', nombre: 'sticker.webp', bytes: sticker.bytes, nota_de_voz: false, ancho: 512, alto: 512, sticker_id: sticker.id,
    };
    this.locales.apuntar(datos.archivo_id, urlDeSticker(sticker.id));
    return this.sumar(s, [nuevo(s, datos, '', null)]);
  }

  private sumar(s: SesionChat, nuevos: readonly ArchivoEnCamino[]): boolean {
    if (!s.envioIncierto()) s.errorEnvio.set(null);
    s.archivos.update((c) => [...c, ...nuevos]);
    this.abierta.recordar(s);
    void this.trabajar(s);
    return true;
  }

  /** Mientras sube. Lo que ya está saliendo no se puede parar. */
  cancelar(id: string): void {
    const s = this.abierta.sesion();
    const a = buscar(s, id);
    if (!s.id || !a || a.estado === 'mandando') return;
    s.archivos.update((c) => c.filter((x) => x !== a));
    this.cortes.get(id)?.abort();
    this.locales.quitar(id);
    this.abierta.recordar(s);
    void this.envio.seguirSin(s, id);
    // Si el envío anterior sí salió, el servidor no lo borra.
    void this.api.cancelar(s.id, id);
  }

  /** El mismo archivo, con su mismo identificador: si ya hubiera salido, el bot no lo manda otra vez. */
  reintentar(id: string): void {
    const s = this.abierta.sesion();
    const a = buscar(s, id);
    if (a?.estado !== 'fallo') return;
    // Al final, que es donde va a salir.
    s.archivos.update((c) => [...c.filter((x) => x !== a), { ...a, estado: 'espera', avance: 0, motivo: null, desde: s.mensajes().at(-1)?.sequence ?? a.desde }]);
    this.abierta.recordar(s);
    void this.trabajar(s);
  }

  /** «Reintentar» en un mensaje del hilo que WhatsApp no entregó: ya está en el CRM, no hay que elegirlo ni subirlo otra vez. */
  reenviar(m: MensajeBandeja): void {
    const s = this.abierta.sesion();
    const datos = datosDe(m);
    if (!datos || !s.mensajes().includes(m) || buscar(s, datos.archivo_id)) return;
    const leyenda = typeof m.content['caption'] === 'string' ? m.content['caption'] : '';
    s.archivos.update((c) => [...c, {
      datos, leyenda, contenido: null, desde: s.mensajes().at(-1)?.sequence ?? 0, clave: nuevoId(), estado: 'espera', avance: 1, motivo: null,
    }]);
    void this.trabajar(s);
  }

  private async trabajar(s: SesionChat): Promise<void> {
    if (this.trabajando.has(s)) return;
    this.trabajando.add(s);
    try {
      for (let a = siguiente(s); a; a = siguiente(s)) await this.subir(s, a.datos.archivo_id);
    } finally {
      this.trabajando.delete(s);
      this.abierta.terminar(s);
    }
  }

  private async subir(s: SesionChat, id: string): Promise<void> {
    const chat = s.id!;
    const { datos, contenido } = buscar(s, id)!;
    const corte = new AbortController();
    this.cortes.set(id, corte);
    cambiar(s, id, { estado: 'subiendo' });
    try {
      for (let i = 0; contenido || datos.sticker_id; i++) {
        try {
          if ((await this.api.registrar(chat, datos)) === 'SUBIENDO' && contenido && !corte.signal.aborted) {
            await this.api.subir(chat, id, contenido, (avance) => {
              // Se cerró la sesión: no se sigue subiendo.
              if (s.olvidada) corte.abort();
              else cambiar(s, id, { avance });
            }, corte.signal);
          }
          break;
        } catch (e) {
          const f = falloDe(e);
          if (corte.signal.aborted || s.olvidada) return;
          if (i >= this.esperas.length || !(CORTADA.has(f.status) || PASAJERO.has(f.codigo ?? ''))) throw f;
          cambiar(s, id, { avance: 0 });
          await new Promise((r) => setTimeout(r, this.esperas[i]));
          if (corte.signal.aborted) return;
        }
      }
      const a = buscar(s, id);
      if (!a || corte.signal.aborted || s.olvidada) return;
      cambiar(s, id, { estado: 'mandando', avance: 1 });
      // Sin esperar: el que sigue ya puede ir subiendo.
      void this.envio.mandarArchivo(s, a);
    } catch (e) {
      const f = falloDe(e);
      if (f.codigo === 'ventana_cerrada') s.venceVentana();
      cambiar(s, id, { estado: 'fallo', motivo: porQue(f) });
      this.abierta.recordar(s);
      void this.envio.seguirSin(s, id);
    } finally {
      this.cortes.delete(id);
    }
  }
}

const nuevo = (s: SesionChat, datos: DatosDeArchivo, leyenda: string, contenido: Blob | null): ArchivoEnCamino =>
  ({ datos, leyenda, contenido, desde: s.mensajes().at(-1)?.sequence ?? 0, clave: nuevoId(), estado: 'espera', avance: 0, motivo: null });
const buscar = (s: SesionChat, id: string) => s.archivos().find((a) => a.datos.archivo_id === id);
const siguiente = (s: SesionChat) => s.archivos().find((a) => a.estado === 'espera');

function cambiar(s: SesionChat, id: string, cambio: Partial<ArchivoEnCamino>): void {
  s.archivos.update((c) => c.map((a) => (a.datos.archivo_id === id ? { ...a, ...cambio } : a)));
}

function porQue(f: FalloBandeja): string {
  return CORTADA.has(f.status) ? 'Se cortó la conexión y no terminó de subir.' : textoDeFallo(f);
}
