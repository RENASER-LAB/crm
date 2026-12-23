import { ChangeDetectionStrategy, Component, input } from '@angular/core';
import { Icono } from '../../shared/icono';

/** Un mensaje que está saliendo, o que no se sabe si llegó, al final de los mensajes. */
@Component({
  selector: 'app-pendiente-chat',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Icono],
  template: `<p>{{ texto() }}</p><span><app-icono nombre="reloj" />{{ incierto() ? 'No sabemos si llegó' : espera() ? 'En espera' : 'Enviando…' }}</span>`,
  styles: `
    :host { position: relative; display: block; max-width: min(65%, 38rem); padding: 0.375rem 0.5625rem 0.4375rem; border-radius: 0.5rem 0 0.5rem 0.5rem; background: var(--chat-saliente); box-shadow: 0 1px 0.5px rgb(0 0 0 / 0.1); font-size: 0.8875rem; line-height: 1.4; }
    :host::before { content: ''; position: absolute; top: 0; left: 100%; width: 8px; height: 12px; background: inherit; clip-path: path('M0 0H6.2C7.6 0 8.4 1.6 7.4 2.7L0 12Z'); }
    p { display: inline; margin: 0; white-space: pre-wrap; overflow-wrap: anywhere; }
    span { float: right; display: inline-flex; align-items: center; gap: 0.3rem; margin: 0.5rem 0 -0.1875rem 0.75rem; font-size: 0.6875rem; line-height: 1rem; color: var(--chat-sec); }
    app-icono { width: 0.875rem; height: 0.875rem; }
    @container chats (max-width: 700px) { :host { max-width: 82%; font-size: 1rem; } }
  `,
})
export class PendienteChat {
  readonly texto = input.required<string>();
  readonly incierto = input(false);
  /** Va detrás de uno que falta comprobar: todavía no sale. */
  readonly espera = input(false);
}
