import { ChangeDetectionStrategy, Component, DestroyRef, computed, effect, inject, input, output, signal, untracked } from '@angular/core';
import { falloDe } from '../../../core/conversaciones/bandeja-api';
import { Dialogo } from '../../../shared/ui/dialogo';
import { CapaDeDialogo } from '../capas';
import { ColeccionStickers, textoDeSticker } from './coleccion';
import { Elegido, Forma, SinSticker, abrirParaSticker, hacerSticker } from './hacer-sticker';

const FORMAS: readonly { forma: Forma; nombre: string }[] = [{ forma: 'completa', nombre: 'Completa' }, { forma: 'recortada', nombre: 'Recortada' }];

/** «Crear sticker» (spec 055): enseña cómo queda la foto, entera o recortada en cuadrado, y lo guarda entre los del equipo. Todo se hace en el navegador. */
@Component({
  selector: 'app-crear-sticker',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Dialogo, CapaDeDialogo],
  // Escape ya cerró el diálogo: el panel de abajo se queda.
  host: { '(keydown.escape)': '$event.stopPropagation()' },
  template: `
    <app-dialogo appCapa titulo="Crear sticker" [hoja]="true" (cerrar)="cerrar.emit()">
      <div class="cuerpo">
        @if (vista() || !error()) {
          <div class="muestra">
            @if (vista(); as v) { <img [src]="v" alt="Así queda el sticker" /> }
            @else { <p role="status">Preparando…</p> }
          </div>
        }
        @if (error(); as e) { <p class="mal" role="alert">{{ e }}</p> }
        @if (talCual()) {
          @if (!noSirve()) { <p class="nota">Ya es un sticker: se guarda tal como está.</p> }
        } @else if (vista()) {
          @if (gif()) { <p class="nota">Un GIF queda quieto: se guarda solo su primera imagen.</p> }
          <div class="formas" role="radiogroup" aria-label="Cómo queda la foto">
            @for (f of formas; track f.forma) {
              <label><input type="radio" name="forma-sticker" [value]="f.forma" [checked]="forma() === f.forma" (change)="forma.set(f.forma)" />{{ f.nombre }}</label>
            }
          </div>
        }
        <div class="botones">
          <button #cancelar type="button" (click)="cerrar.emit()">Cancelar</button>
          <!-- Un solo botón: si el CRM no acepta el sticker, el foco sigue aquí. -->
          <button type="button" class="primary" (click)="noSirve() ? otro.click() : guardar()" [disabled]="!hecho() && !noSirve()" [attr.aria-disabled]="guardando() || null">
            {{ noSirve() ? 'Elegir otra' : guardando() ? 'Guardando…' : 'Guardar' }}
          </button>
          <input #otro type="file" accept="image/*" hidden (change)="alElegir(otro, cancelar)" />
        </div>
      </div>
    </app-dialogo>
  `,
  styles: `
    .cuerpo { display: grid; gap: 0.875rem; padding: 0.375rem 1.125rem 0.375rem; }
    /* Sobre el fondo del chat, que es donde se va a ver. */
    .muestra { display: grid; place-items: center; height: min(15rem, 38dvh); padding: 0.875rem; border-radius: 0.875rem; background: var(--chat-fondo); color: var(--texto-sec); font-size: var(--fs-sm); }
    .muestra img { display: block; height: 100%; min-height: 0; aspect-ratio: 1; object-fit: contain; }
    .formas { display: grid; grid-template-columns: 1fr 1fr; gap: 0.25rem; padding: 0.25rem; border-radius: 0.875rem; background: var(--superficie-2); }
    label { position: relative; display: grid; place-items: center; min-height: 2.75rem; margin: 0; border-radius: 0.625rem; color: var(--texto-sec); font-size: var(--fs-sm); font-weight: 600; cursor: pointer; }
    label:has(:checked) { background: var(--acento-suave); color: var(--acento-texto); }
    label:has(:focus-visible) { outline: 2px solid var(--acento-texto); outline-offset: 1px; }
    label input { position: absolute; inset: 0; width: 100%; height: 100%; min-height: 0; margin: 0; opacity: 0; cursor: pointer; }
    .nota, .mal { margin: 0; font-size: var(--fs-sm); line-height: 1.4; }
    .nota { color: var(--texto-sec); text-align: center; }
    .mal { padding: 0.55rem 0.875rem; border-radius: 0.75rem; background: var(--mal-fondo); color: var(--mal-texto); }
    .botones { display: grid; grid-template-columns: auto 1fr; gap: 0.5rem; }
    .botones button { min-height: 2.875rem; padding: 0 1.25rem; border-radius: var(--r-full); font-weight: 600; transition: transform var(--dur-rapida) var(--ease-out); }
    .botones button:active:not(:disabled) { transform: scale(0.97); }
    .primary, .primary:hover:not(:disabled) { background: var(--acento); border-color: var(--acento); color: var(--sobre-acento); }
    .primary[aria-disabled] { opacity: 0.6; cursor: progress; }
    /* En una pantalla baja, la muestra al lado de lo demás. */
    @media (max-height: 480px) { .cuerpo:has(.muestra) { grid-template-columns: 9rem 1fr; align-items: center; } .muestra { grid-row: 1 / span 4; height: 9rem; } }
  `,
})
export class CrearSticker {
  private readonly coleccion = inject(ColeccionStickers);

  readonly archivo = input.required<File>();
  readonly cerrar = output<void>();
  /** Se eligió otra, porque esta no servía. */
  readonly otra = output<File>();

  protected readonly formas = FORMAS;
  protected readonly forma = signal<Forma>('completa');
  private readonly elegido = signal<Elegido | null>(null);
  protected readonly hecho = signal<Blob | null>(null);
  protected readonly vista = signal<string | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly guardando = signal(false);
  protected readonly noSirve = computed(() => !!this.error() && !this.hecho());
  protected readonly talCual = computed(() => {
    const e = this.elegido();
    return !!e && 'talCual' in e;
  });
  protected readonly gif = computed(() => {
    const e = this.elegido();
    return !!e && 'foto' in e && e.gif;
  });

  constructor() {
    let cerrada = false;
    inject(DestroyRef).onDestroy(() => {
      cerrada = true;
      this.soltar();
    });
    effect((alLimpiar) => {
      const archivo = this.archivo();
      let vale = true;
      alLimpiar(() => (vale = false));
      untracked(() => this.soltar());
      this.error.set(null);
      void abrirParaSticker(archivo).then((e) => {
        if (vale) this.elegido.set(e);
        else if ('foto' in e) e.foto.close();
      }, (e) => vale && this.fallar(e));
    });
    effect((alLimpiar) => {
      const e = this.elegido();
      const forma = this.forma();
      if (!e) return;
      let vale = true;
      alLimpiar(() => (vale = false));
      // Mientras se rehace no se puede guardar el de antes.
      this.hecho.set(null);
      void ('talCual' in e ? Promise.resolve(e.talCual) : hacerSticker(e.foto, forma)).then((b) => {
        if (!vale || cerrada) return;
        this.hecho.set(b);
        this.ensenar(b);
      }, (x) => vale && !cerrada && this.fallar(x));
    });
  }

  private soltar(): void {
    const e = this.elegido();
    if (e && 'foto' in e) e.foto.close();
    this.elegido.set(null);
    this.hecho.set(null);
    this.ensenar(null);
  }

  protected alElegir(campo: HTMLInputElement, foco: HTMLElement): void {
    const archivo = campo.files?.[0];
    campo.value = '';
    if (!archivo) return;
    // El botón que se pulsó queda apagado mientras se prepara: el foco no se va del diálogo.
    foco.focus();
    this.otra.emit(archivo);
  }

  private ensenar(b: Blob | null): void {
    const antes = this.vista();
    if (antes) URL.revokeObjectURL(antes);
    this.vista.set(b && URL.createObjectURL(b));
  }

  private fallar(e: unknown): void {
    this.error.set(e instanceof SinSticker ? e.message : 'No se pudo abrir esa foto. Elige otra.');
  }

  protected async guardar(): Promise<void> {
    const b = this.hecho();
    if (!b || this.guardando()) return;
    this.guardando.set(true);
    this.error.set(null);
    try {
      await this.coleccion.crear(b);
      this.cerrar.emit();
    } catch (e) {
      const f = falloDe(e);
      this.error.set(textoDeSticker('No se pudo guardar.', f));
      // El servidor no lo acepta: repetirlo no cambia nada, hay que elegir otra.
      if (f.status === 422) this.hecho.set(null);
    } finally {
      this.guardando.set(false);
    }
  }
}
