import { Component, input, signal } from '@angular/core';
import { VistaMensaje } from '../../core/bot/respuestas-bot';

/**
 * Cómo le llega el mensaje a la persona: la burbuja y, debajo, sus botones (hasta 3) o el botón
 * «Ver opciones» que abre la lista (más de 3). Es lo que WhatsApp hace con cada caso, así que el
 * equipo ve de antemano si el menú quedará como botones o como lista.
 */
@Component({
  selector: 'app-vista-whatsapp',
  template: `
    @let v = vista();
    <div class="whatsapp" aria-label="Vista previa en WhatsApp">
      <div class="burbuja">
        <p>{{ v.texto || '…' }}</p>
      </div>
      @for (b of v.botones; track $index) {
        <div class="boton-wa">{{ b }}</div>
      }
      @if (v.lista.length) {
        <button type="button" class="boton-wa lista" (click)="abierta.set(!abierta())" [attr.aria-expanded]="abierta()">
          ☰ Ver opciones
        </button>
        @if (abierta()) {
          <ul class="filas">
            @for (f of v.lista; track $index) { <li>{{ f }}</li> }
          </ul>
        }
      }
    </div>
  `,
  styles: `
    :host { display: block; }
    .whatsapp {
      max-width: 22rem; padding: var(--e-3);
      background: #efeae2; border-radius: var(--r-md);
      display: flex; flex-direction: column; gap: 0.25rem;
    }
    .burbuja { background: #fff; border-radius: 8px; padding: var(--e-2) var(--e-3); box-shadow: var(--sombra-1); }
    .burbuja p { margin: 0; white-space: pre-line; font-size: 0.875rem; line-height: 1.4; color: #111b21; overflow-wrap: anywhere; }
    .boton-wa {
      background: #fff; border-radius: 8px; text-align: center; padding: 0.4rem;
      color: #027eb5; font-size: 0.875rem; border: none; font-weight: 500;
    }
    button.lista { cursor: pointer; }
    .filas { list-style: none; margin: 0; padding: 0; background: #fff; border-radius: 8px; }
    .filas li { padding: 0.45rem var(--e-3); font-size: 0.875rem; color: #111b21; border-top: 1px solid #e9edef; }
    .filas li:first-child { border-top: none; }
  `,
})
export class VistaWhatsApp {
  readonly vista = input.required<VistaMensaje>();
  protected readonly abierta = signal(true);
}
