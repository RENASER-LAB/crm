import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { Icono } from '../../shared/icono';

/** El botón redondo para volver al último mensaje, como en WhatsApp: sale al subir y lleva cuántos llegaron mientras se lee arriba. */
@Component({
  selector: 'app-bajar-chat',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Icono],
  template: `
    <button type="button" class="nuevos" (click)="bajar.emit()" title="Bajar al último mensaje" [attr.aria-label]="nuevos() ? null : 'Bajar al último mensaje'">
      <app-icono nombre="desplegar" />
      @if (nuevos(); as n) { <span class="globo" aria-hidden="true">{{ n > 99 ? '99+' : n }}</span><span class="sr-only">{{ texto() }}. Bajar a verlos</span> }
    </button>
    <!-- Quien usa lector de pantalla se entera sin buscar el botón. -->
    <span class="sr-only" role="status">{{ nuevos() ? texto() : '' }}</span>
  `,
  styles: `
    :host { position: absolute; right: 1rem; bottom: 1rem; z-index: 1; }
    .nuevos { position: relative; display: grid; place-items: center; width: 2.625rem; min-height: 2.625rem; padding: 0; border: 0; border-radius: 50%; background: var(--chat-entrante); color: var(--texto-sec); box-shadow: 0 1px 1px rgb(0 0 0 / 0.08), 0 2px 6px rgb(0 0 0 / 0.16); }
    /* Se ve de 42 px, pero se toca en 48. */
    .nuevos::after { content: ''; position: absolute; inset: -3px; }
    app-icono { width: 1.375rem; height: 1.375rem; transform: rotate(90deg); }
    .globo { position: absolute; top: -0.5rem; left: 50%; display: grid; place-items: center; min-width: 1.25rem; height: 1.25rem; padding: 0 0.3125rem; border-radius: var(--r-full); background: var(--chat-globo); color: var(--sobre-globo); font-size: 0.75rem; font-weight: 600; font-variant-numeric: tabular-nums; transform: translateX(-50%); }
  `,
})
export class BajarChat {
  /** Cuántos llegaron sin verse. */
  readonly nuevos = input(0);
  readonly bajar = output<void>();
  protected readonly texto = computed(() => (this.nuevos() === 1 ? '1 mensaje nuevo' : `${this.nuevos()} mensajes nuevos`));
}
