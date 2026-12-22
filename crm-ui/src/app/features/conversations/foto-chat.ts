import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import type { ConversacionBandejaApi } from '../../core/conversaciones/bandeja-api';
import { Icono } from '../../shared/icono';
import { Avatar } from '../../shared/ui/avatar';
import { nombreDeChat, soloTelefono } from './identidad';

/** La foto de la persona: sus iniciales o, si solo se sabe su teléfono, una silueta, como en WhatsApp. Es decorativa. */
@Component({
  selector: 'app-foto-chat',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Avatar, Icono],
  template: `
    @if (silueta()) { <span class="silueta" aria-hidden="true"><app-icono nombre="persona" /></span> }
    @else { <app-avatar [nombre]="nombre()" /> }
  `,
  styles: `
    :host { --foto: 3.0625rem; display: inline-flex; flex: none; }
    app-avatar, .silueta { --lado: var(--foto); width: var(--lado); height: var(--lado); font-size: calc(var(--foto) * 0.36); font-weight: 550; }
    .silueta { display: grid; place-items: center; border-radius: 50%; background: var(--tono-6-fondo); color: var(--tono-6-texto); }
    .silueta app-icono { width: 58%; height: 58%; }
  `,
})
export class FotoChat {
  readonly chat = input.required<ConversacionBandejaApi>();
  protected readonly nombre = computed(() => nombreDeChat(this.chat()));
  protected readonly silueta = computed(() => soloTelefono(this.chat()));
}
