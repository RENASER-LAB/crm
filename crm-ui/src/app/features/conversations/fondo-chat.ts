import { ChangeDetectionStrategy, Component } from '@angular/core';

/** El fondo del chat: un mosaico propio de dibujos sobre RENASER y conversar, quieto detrás de los mensajes. El color sale del tema. */
@Component({
  selector: 'app-fondo-chat',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: '',
  host: { 'aria-hidden': 'true' },
  styles: `
    :host { position: absolute; inset: 0; background: var(--chat-trama); mask: url('/fondo-chats.svg') 0 0 / 40rem; pointer-events: none; z-index: -1; }
  `,
})
export class FondoChat {}
