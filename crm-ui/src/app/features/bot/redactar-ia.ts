import { Component, inject, input, output, signal } from '@angular/core';
import { errorLegible } from '../../core/eventos/gestion-eventos';
import { AsistenteIaApi, RespuestaRedactada } from '../../core/ia/asistente-ia';

/** Lo que se puede escribir en la descripción (lo mismo que acepta el backend). */
export const MAX_DESCRIPCION = 500;

/**
 * «✨ Redactar con IA» en el editor de una respuesta del bot: se describe en una línea qué debe
 * contestar y la IA propone título, palabras, mensaje y botones.
 *
 * Solo emite el borrador (`redactada`): quien lo usa llena el formulario y la persona revisa y
 * guarda con el botón de siempre. Aquí no se guarda nada.
 */
@Component({
  selector: 'app-redactar-ia',
  template: `
    <div class="ia" role="group" aria-label="Redactar con IA">
      <label class="etiqueta" for="ia-descripcion">✨ Redactar con IA</label>
      <div class="fila">
        <input id="ia-descripcion" [value]="descripcion()" (input)="escribir($event)"
               (keydown.enter)="$event.preventDefault(); redactar()" [attr.maxlength]="max"
               placeholder="Ej.: el precio de la entrada y que se paga el día del evento" />
        <button type="button" (click)="redactar()" [disabled]="cargando() || !descripcion().trim()">
          {{ cargando() ? 'Redactando…' : 'Redactar' }}
        </button>
      </div>
      @if (error(); as e) {
        <small class="error" role="alert">{{ e }}</small>
      } @else if (listo()) {
        <small class="ok">Listo: revisa el formulario y completa lo marcado. Todavía no se guardó nada.</small>
      } @else {
        <small class="muted">Describe en una línea qué debe responder el bot. Lo que la IA no sepa lo deja marcado para que lo completes.</small>
      }
    </div>
  `,
  styles: `
    .ia { display: flex; flex-direction: column; gap: var(--e-1); padding: var(--e-3); border: 1px dashed var(--borde-fuerte, var(--borde)); border-radius: var(--r-md); background: var(--superficie-2, transparent); }
    .fila { display: flex; flex-wrap: wrap; gap: var(--e-2); }
    .fila input { flex: 1 1 14rem; min-width: 0; }
    input::placeholder { font-style: italic; color: var(--texto-ter); opacity: 1; }
    small { font-size: 0.875rem; }
    .error { color: var(--peligro); }
    .ok { color: var(--ok-texto); }
  `,
})
export class RedactarIa {
  private readonly api = inject(AsistenteIaApi);

  /** `null`: respuesta general. Con evento, el backend le pasa a la IA sus datos. */
  readonly eventoId = input<string | null>(null);
  readonly redactada = output<RespuestaRedactada>();

  protected readonly max = MAX_DESCRIPCION;
  protected readonly descripcion = signal('');
  protected readonly cargando = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly listo = signal(false);

  protected escribir(e: Event): void {
    this.descripcion.set((e.target as HTMLInputElement).value);
    this.listo.set(false);
  }

  protected async redactar(): Promise<void> {
    const texto = this.descripcion().trim();
    if (!texto || this.cargando()) return;
    this.cargando.set(true);
    this.error.set(null);
    this.listo.set(false);
    try {
      this.redactada.emit(await this.api.redactar(texto, this.eventoId()));
      this.listo.set(true);
    } catch (e) {
      this.error.set(errorLegible(e, 'No se pudo redactar la respuesta.'));
    } finally {
      this.cargando.set(false);
    }
  }
}
