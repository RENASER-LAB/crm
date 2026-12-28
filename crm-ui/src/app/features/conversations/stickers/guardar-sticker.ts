import { ChangeDetectionStrategy, Component, computed, effect, inject, input, signal } from '@angular/core';
import { falloDe } from '../../../core/conversaciones/bandeja-api';
import { ColeccionStickers, textoDeSticker } from './coleccion';

/** Debajo de un sticker del chat, visto en grande (spec 055): guardarlo entre los del equipo o, si ya está, quitarlo. */
@Component({
  selector: 'app-guardar-sticker',
  changeDetection: ChangeDetectionStrategy.OnPush,
  // Un toque aquí no cierra lo que lo enseña.
  host: { '(click)': '$event.stopPropagation()' },
  template: `
    @if (error(); as e) { <p role="alert">{{ e }}</p> }
    <span class="sr-only" role="status">{{ dicho() }}</span>
    @if (guardado(); as s) {
      <button type="button" (click)="quitar(s.id)" [attr.aria-disabled]="ocupado() || null">Quitar de tus stickers</button>
    } @else {
      <button type="button" class="si" (click)="guardar()" [disabled]="!sabe()" [attr.aria-disabled]="ocupado() || null">{{ ocupado() ? 'Guardando…' : 'Guardar sticker' }}</button>
    }
  `,
  styles: `
    :host { display: grid; justify-items: center; gap: 0.75rem; padding: 1rem 0.5rem calc(1rem + env(safe-area-inset-bottom)); }
    p { max-width: 24rem; margin: 0; color: #ffc9c2; font-size: var(--fs-sm); line-height: 1.4; text-align: center; }
    button, button:hover:not(:disabled) { min-width: 14rem; min-height: 3rem; padding: 0 1.5rem; border: 0; border-radius: var(--r-full); background: rgb(255 255 255 / 0.14); color: #fff; font-size: var(--fs-base); font-weight: 600; transition: transform var(--dur-rapida) var(--ease-out); }
    button:active:not(:disabled) { transform: scale(0.97); }
    .si, .si:hover:not(:disabled) { background: #25d366; color: #0a0a0a; }
    [aria-disabled] { opacity: 0.6; cursor: progress; }
    :focus-visible { outline-color: #fff; }
  `,
})
export class GuardarSticker {
  private readonly coleccion = inject(ColeccionStickers);

  readonly chat = input.required<string>();
  /** El del mensaje o, si lo mandó el equipo, el de su archivo. */
  readonly mensaje = input.required<string>();
  readonly delEquipo = input(false);
  /** Dónde se está viendo. */
  readonly url = input.required<string>();

  private readonly huella = signal<string | null>(null);
  /** Ya se sabe si está guardado, o no se puede saber desde aquí y lo dirá el servidor. */
  protected readonly sabe = signal(false);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly dicho = signal('');
  protected readonly guardado = computed(() => this.coleccion.lista()?.find((s) => s.huella === this.huella()) ?? null);

  constructor() {
    effect(() => {
      const url = this.url();
      void Promise.all([huellaDe(url), this.coleccion.lista() ? null : this.coleccion.cargar()]).then(([h]) => {
        this.huella.update((ya) => ya ?? h);
        this.sabe.set(true);
      });
    });
  }

  protected guardar(): Promise<void> {
    return this.hacer('No se pudo guardar.', 'Sticker guardado', async () => {
      const s = await this.coleccion.guardar(this.chat(), this.mensaje(), this.delEquipo());
      this.huella.set(s.huella);
      if (!this.coleccion.lista()) await this.coleccion.cargar();
    });
  }

  protected quitar(id: string): Promise<void> {
    return this.hacer('No se pudo quitar.', 'Sticker quitado', () => this.coleccion.quitar(id));
  }

  private async hacer(siFalla: string, dicho: string, que: () => Promise<void>): Promise<void> {
    if (this.ocupado()) return;
    this.ocupado.set(true);
    this.error.set(null);
    try {
      await que();
      this.dicho.set(dicho);
    } catch (e) {
      this.error.set(textoDeSticker(siFalla, falloDe(e)));
    } finally {
      this.ocupado.set(false);
    }
  }
}

/** El SHA-256 de su archivo, como lo calcula el servidor. Nulo si no se pudo bajar o el navegador no lo sabe hacer (sin HTTPS). */
async function huellaDe(url: string): Promise<string | null> {
  try {
    const r = await fetch(url);
    if (!r.ok) return null;
    const b = new Uint8Array(await crypto.subtle.digest('SHA-256', await r.arrayBuffer()));
    return Array.from(b, (n) => n.toString(16).padStart(2, '0')).join('');
  } catch {
    return null;
  }
}
