import { Injectable, inject, signal } from '@angular/core';
import { FalloBandeja, falloDe } from '../../../core/conversaciones/bandeja-api';
import { StickerGuardado, StickersApi } from '../../../core/conversaciones/stickers-api';
import { textoDeFallo } from '../presentacion';

export const CLAVE_STICKERS = 'crm.chats.stickers';
/** Dos renglones del panel. */
const MAX_RECIENTES = 8;

/** Los últimos que se mandaron desde este navegador. Sin almacenamiento o con basura, ninguno. */
export function stickersRecientes(): string[] {
  try {
    const guardados: unknown = JSON.parse(localStorage.getItem(CLAVE_STICKERS) ?? '[]');
    return Array.isArray(guardados) ? guardados.filter((x) => typeof x === 'string').slice(0, MAX_RECIENTES) : [];
  } catch {
    return [];
  }
}

export function recordarSticker(id: string): void {
  try {
    localStorage.setItem(CLAVE_STICKERS, JSON.stringify([id, ...stickersRecientes().filter((x) => x !== id)].slice(0, MAX_RECIENTES)));
  } catch {
    // Sin almacenamiento no hay recientes: lo demás funciona igual.
  }
}

/** Por qué no se pudo guardar o quitar uno. Aquí nadie ha escrito nada que se pueda perder. */
export function textoDeSticker(que: string, fallo: FalloBandeja): string {
  const texto = textoDeFallo(fallo);
  return texto !== fallo.message || [401, 403].includes(fallo.status) ? texto : `${que} Revisa el internet y vuelve a intentarlo.`;
}

/** Los stickers del equipo (spec 055), los mismos en el panel y al tocar uno del chat. */
@Injectable({ providedIn: 'root' })
export class ColeccionStickers {
  private readonly api = inject(StickersApi);

  /** El último guardado, primero. Nulo: todavía no se han pedido. */
  readonly lista = signal<readonly StickerGuardado[] | null>(null);
  readonly fallo = signal<FalloBandeja | null>(null);
  /** Los que se quitaron seguidos desde el panel, para deshacerlo: siguen aquí aunque se pase a los emojis. */
  readonly quitados = signal<readonly string[]>([]);
  /** El último que se creó ya estaba guardado: en la lista no cambia nada. */
  readonly yaEstaba = signal(false);
  /** Lo que cambió mientras se pedían: esa respuesta ya no vale. */
  private cambios = 0;

  /** Los avisos son de lo que se acaba de hacer. */
  sinAvisos(): void {
    this.quitados.set([]);
    this.yaEstaba.set(false);
  }

  /** Cada vez que se abre: otra persona pudo guardar o quitar alguno. Mientras, se ven los que ya había. */
  async cargar(): Promise<void> {
    this.fallo.set(null);
    const cambios = this.cambios;
    try {
      const lista = await this.api.todos();
      if (cambios === this.cambios) this.lista.set(lista);
      else if (!this.lista()) return this.cargar();
    } catch (e) {
      this.fallo.set(falloDe(e));
    }
  }

  async crear(contenido: Blob): Promise<StickerGuardado> {
    const s = await this.api.crear(contenido);
    this.yaEstaba.set(!!this.lista()?.some((x) => x.id === s.id));
    return this.sumar(s);
  }

  async guardar(chat: string, mensaje: string, delEquipo: boolean): Promise<StickerGuardado> {
    return this.sumar(await this.api.guardar(chat, mensaje, delEquipo));
  }

  /** Se va al instante; si no se pudo, vuelve a su sitio. Lo demás que haya cambiado mientras tanto se queda como está. */
  async quitar(id: string): Promise<void> {
    const antes = this.lista() ?? [];
    this.cambiar((l) => l.filter((s) => s.id !== id));
    try {
      await this.api.quitar(id);
    } catch (e) {
      const i = antes.findIndex((s) => s.id === id);
      const seguian = antes.slice(i + 1);
      this.cambiar((l) => {
        if (i < 0 || l.some((s) => s.id === id)) return l;
        const donde = l.findIndex((s) => seguian.some((x) => x.id === s.id));
        return donde < 0 ? [...l, antes[i]] : [...l.slice(0, donde), antes[i], ...l.slice(donde)];
      });
      throw e;
    }
  }

  async recuperar(ids: readonly string[]): Promise<void> {
    const hechos = await Promise.allSettled(ids.map((id) => this.api.recuperar(id)));
    this.cambios++;
    await this.cargar();
    const fallo = hechos.find((h) => h.status === 'rejected');
    if (fallo) throw fallo.reason;
  }

  private sumar(s: StickerGuardado): StickerGuardado {
    // El que ya estaba se queda en su sitio.
    this.cambiar((l) => (l.some((x) => x.id === s.id) ? l : [s, ...l]));
    return s;
  }

  private cambiar(como: (l: readonly StickerGuardado[]) => readonly StickerGuardado[]): void {
    this.cambios++;
    this.lista.update((l) => l && como(l));
  }
}
