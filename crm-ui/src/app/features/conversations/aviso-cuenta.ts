import { ChangeDetectionStrategy, Component, computed, effect, input, output, signal } from '@angular/core';
import type { ConversacionBandejaApi } from '../../core/conversaciones/bandeja-api';
import { Icono } from '../../shared/icono';
import { iconoDeRed } from '../redes/automatizaciones/red-icono';
import type { CuentaChat } from './cuentas';
import { nombreDeChat } from './identidad';

/** Cuánto dura: hay que leer un nombre y decidir. */
export const DURA_LLAMADO_MS = 8_000;

export interface LlamadoDeOtra {
  chat: ConversacionBandejaApi;
  cuenta: CuentaChat;
}

/**
 * «Patricia te espera en Eventos»: suena otro de los celulares. Sale una vez, cuando alguien empieza a esperar en un WhatsApp que no
 * se está mirando, y se va solo; lo que queda a la vista es el «1 por responder» de la columna.
 *
 * La tarjeta no se quita del documento: entra y sale con una transición, y otro aviso la puede reemplazar a medio camino.
 */
@Component({
  selector: 'app-aviso-cuenta',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Icono],
  host: {
    role: 'status', '[class.visible]': 'visible()',
    '(mouseenter)': 'encima.set(true)', '(mouseleave)': 'encima.set(false)', '(focusin)': 'encima.set(true)', '(focusout)': 'encima.set(false)',
  },
  template: `
    @if (llamado(); as l) {
      <div class="tarjeta" [attr.data-cuenta]="l.cuenta.color" [attr.inert]="visible() ? null : ''">
        <span class="celular"><app-icono [nombre]="icono()" /></span>
        <span class="texto"><b>{{ nombre() }}</b> te espera en {{ l.cuenta.corto }}</span>
        <button type="button" (click)="ver.emit()">Ver</button>
        <button type="button" class="cerrar" (click)="cerrar.emit()" aria-label="Cerrar el aviso"><app-icono nombre="cerrar" /></button>
      </div>
    }
  `,
  styles: `
    :host { position: absolute; z-index: 3; pointer-events: none; }
    .tarjeta {
      display: flex; align-items: center; gap: 0.75rem; min-height: 3.75rem; padding: 0.5rem 0.375rem 0.5rem 0.75rem; border: 1px solid var(--borde); border-radius: 0.875rem;
      background: var(--superficie); box-shadow: var(--sombra-2);
      opacity: 0; transform: translateY(var(--desde, 0.75rem)); transition: opacity 150ms var(--ease-out), transform 150ms var(--ease-out);
    }
    :host(.visible) .tarjeta { opacity: 1; transform: none; pointer-events: auto; transition-duration: 250ms; }
    .celular { display: grid; place-items: center; flex: none; width: 2.25rem; height: 2.25rem; border-radius: 0.625rem; background: var(--cuenta); color: #fff; }
    .celular app-icono { width: 1.25rem; height: 1.25rem; }
    .texto { flex: 1; min-width: 0; font-size: var(--fs-sm); line-height: 1.35; overflow-wrap: anywhere; }
    button { flex: none; min-height: 2.75rem; padding: 0 0.875rem; border: 0; border-radius: var(--r-full); background: none; color: var(--acento-texto); font-weight: 650; }
    .cerrar { display: grid; place-items: center; width: 2.75rem; margin-left: -0.5rem; padding: 0; color: var(--texto-sec); }
    .cerrar app-icono { width: 1.125rem; height: 1.125rem; }
  `,
})
export class AvisoCuenta {
  /** El último: se conserva mientras la tarjeta se va. */
  readonly llamado = input<LlamadoDeOtra | null>(null);
  readonly visible = input(false);
  readonly ver = output<void>();
  readonly cerrar = output<void>();

  /** Con el ratón o el foco encima no se va: se está leyendo o a punto de pulsar. */
  protected readonly encima = signal(false);

  constructor() {
    effect((alLimpiar) => {
      if (!this.llamado() || !this.visible() || this.encima()) return;
      const t = setTimeout(() => this.cerrar.emit(), DURA_LLAMADO_MS);
      alLimpiar(() => clearTimeout(t));
    });
  }

  protected readonly nombre = computed(() => (this.llamado() ? nombreDeChat(this.llamado()!.chat) : ''));
  protected readonly icono = computed(() => (this.llamado()?.cuenta.red === 'whatsapp' ? 'celular' : iconoDeRed(this.llamado()?.cuenta.red)));
}
