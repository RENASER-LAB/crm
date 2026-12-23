import { CdkContextMenuTrigger, CdkMenu, CdkMenuItem, CdkMenuTrigger } from '@angular/cdk/menu';
import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import type { CambioMarcas, ConversacionBandejaApi } from '../../core/conversaciones/bandeja-api';
import { Icono } from '../../shared/icono';
import { iconoDeEntrega } from './burbuja-chat';
import { CabezaMenu } from './cabeza-menu';
import type { CuentaChat } from './cuentas';
import { FotoChat } from './foto-chat';
import { nombreDeChat } from './identidad';
import { horaDeLista, vistaPrevia } from './presentacion';
import { PulsacionLarga } from './pulsacion-larga';
import type { EstadoDeEnvio } from './sesion-chat';

/**
 * Un chat en la lista, en dos renglones como en WhatsApp: quién es y cuándo escribió; lo último que se dijo y cuánto falta leer. Lo
 * único que se añade es «Por responder», cuando el bot dejó el chat en manos de una persona.
 *
 * Fijar, archivar y marcar como no leído salen de la flecha que aparece al pasar el ratón, con el clic derecho o manteniendo pulsado.
 */
@Component({
  selector: 'app-fila-chat',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CdkContextMenuTrigger, CdkMenu, CdkMenuItem, CdkMenuTrigger, PulsacionLarga, Icono, FotoChat, CabezaMenu],
  template: `
    @let c = chat();
    <button type="button" class="cv-fila" [class.activa]="activa()" [class.nueva]="sinLeer()" [attr.aria-current]="activa() ? 'true' : null" [attr.tabindex]="enfocable() ? 0 : -1"
            [cdkContextMenuTriggerFor]="menu" cdkContextMenuTriggerTransformOriginOn=".menu-chat" appPulsacionLarga (pulsado)="abrir.emit()">
      <app-foto-chat [chat]="c" />
      <span class="cuerpo">
        <span class="linea">
          <span class="cv-fila-titulo" [title]="nombre()">{{ nombre() }}</span>
          <span class="hora">{{ hora() }}</span>
        </span>
        <span class="linea">
          @if (c.state === 'PENDIENTE_HUMANO') { <span class="por-responder">Por responder</span> }
          @if (cuenta(); as k) { <span class="de" [attr.data-cuenta]="k.color" [title]="k.nombre + ' ' + k.detalle"><span class="sr-only">Te escribe a </span>{{ k.corto }}</span> }
          <span class="previa">
            @if (nota(); as n) { <span class="nota-fila">{{ n }} · </span> }
            @if (envio() === 'sin-confirmar') {
              <b class="falla">No sabemos si llegó tu mensaje</b>
            } @else if (envio() === 'no-salio' && !activa()) {
              <b class="falla">No salió:</b> {{ borrador() || 'mira el chat' }}
            } @else if (envio() === 'enviando' && !activa()) {
              <app-icono class="tic" nombre="reloj" />Enviando…
            } @else if (borrador() && !activa()) {
              <b class="borrador">Borrador:</b> {{ borrador() }}
            } @else if (c.coincidencia) {
              {{ c.coincidencia }}
            } @else if (previa(); as p) {
              @if (p.entrega; as e) {
                <app-icono class="tic" [class.leido]="e.clave === 'leido'" [class.mal]="e.problema" [nombre]="e.icono" /><span class="sr-only">{{ e.texto }}: </span>
              }
              @if (p.bot) { Bot: }{{ p.texto }}
            }
          </span>
          @if (c.fijada) { <app-icono class="fijada" nombre="fijar" /><span class="sr-only">Fijado</span> }
          @if (c.no_leidos; as n) {
            <span class="globo"><span aria-hidden="true">{{ n > 99 ? '99+' : n }}</span><span class="sr-only">{{ n }} sin leer</span></span>
          } @else if (c.marcada_no_leida) {
            <span class="globo punto"><span class="sr-only">Marcado como no leído</span></span>
          }
        </span>
      </span>
    </button>
    <!-- Con el teclado se abren con Mayús+F10 en el chat: así cada chat es una sola parada. -->
    <button type="button" class="opciones" tabindex="-1" [cdkMenuTriggerFor]="menu" cdkMenuTriggerTransformOriginOn=".menu-chat" [attr.aria-label]="'Opciones de ' + nombre()">
      <app-icono nombre="desplegar" />
    </button>
    <ng-template #menu>
      <div class="menu-chat" cdkMenu>
        <app-cabeza-menu [titulo]="nombre()" />
        <button type="button" cdkMenuItem (cdkMenuItemTriggered)="marcar.emit({ archivada: !c.archivada })">
          <app-icono nombre="archivar" />{{ c.archivada ? 'Desarchivar chat' : 'Archivar chat' }}
        </button>
        <button type="button" cdkMenuItem (cdkMenuItemTriggered)="marcar.emit({ fijada: !c.fijada })">
          <app-icono nombre="fijar" />{{ c.fijada ? 'Desfijar chat' : 'Fijar chat' }}
        </button>
        <button type="button" cdkMenuItem (cdkMenuItemTriggered)="marcar.emit({ leida: sinLeer() })">
          <app-icono [nombre]="sinLeer() ? 'visto-doble' : 'chat'" />{{ sinLeer() ? 'Marcar como leído' : 'Marcar como no leído' }}
        </button>      </div>
    </ng-template>
  `,
  styles: `
    :host { position: relative; display: block; padding: 0 0.5rem; }
    .cv-fila { display: flex; align-items: center; gap: 0.875rem; width: 100%; min-height: 4.5rem; padding: 0.5rem 0.625rem; border: 0; border-radius: 0.75rem; background: none; color: inherit; font-weight: 400; text-align: left; transition: none; -webkit-touch-callout: none; user-select: none; }
    .cv-fila.activa, .cv-fila.activa:hover { background: var(--fila-elegida); }
    .cv-fila:active, .cv-fila.activa:active { transform: none; background: var(--fila-pulsada); }
    .cv-fila:focus-visible { outline-offset: -2px; }
    .cuerpo { display: grid; flex: 1; gap: 0.1rem; min-width: 0; }
    .linea { display: flex; align-items: center; gap: 0.4rem; min-width: 0; }
    .cv-fila-titulo { flex: 1; min-width: 0; overflow: hidden; font-size: 1.0625rem; font-weight: 500; line-height: 1.4; text-overflow: ellipsis; white-space: nowrap; }
    .de { flex: 0 1 auto; max-width: 40%; overflow: hidden; color: var(--cuenta-texto); font-size: 0.8125rem; font-weight: 600; text-overflow: ellipsis; white-space: nowrap; }
    .hora { flex: none; color: var(--texto-sec); font-size: 0.75rem; font-variant-numeric: tabular-nums; }
    .previa { flex: 1; min-width: 0; min-height: 1.5em; overflow: hidden; color: var(--texto-sec); font-size: 0.875rem; text-overflow: ellipsis; white-space: nowrap; }
    .por-responder { flex: none; padding: 0 0.5rem; border-radius: var(--r-full); background: var(--aviso-fondo); color: var(--aviso-texto); font-size: 0.75rem; font-weight: 600; line-height: 1.7; }
    .borrador { color: var(--acento-texto); font-weight: 600; }
    .falla { color: var(--mal-texto); font-weight: 600; }
    .tic { width: 1.1rem; height: 1.1rem; margin-right: 0.2rem; vertical-align: -0.2em; }
    .tic.leido { color: var(--chat-leido); }
    .tic.mal { color: var(--mal-texto); }
    .fijada { flex: none; width: 1.1rem; height: 1.1rem; color: var(--texto-sec); }
    .globo { display: grid; place-items: center; flex: none; min-width: 1.25rem; height: 1.25rem; padding: 0 0.3125rem; border-radius: var(--r-full); background: var(--chat-globo); color: var(--sobre-globo); font-size: 0.75rem; font-weight: 600; font-variant-numeric: tabular-nums; }
    .globo.punto { min-width: 0.75rem; width: 0.75rem; height: 0.75rem; margin: 0 0.3rem; padding: 0; }
    /* Lo que falta leer lo dicen la hora verde y el globo: el nombre pesa siempre lo mismo. */
    .nueva .hora { color: var(--acento-texto); font-weight: 600; }

    .opciones { position: absolute; right: 0.875rem; bottom: 0.45rem; display: grid; place-items: center; width: 1.75rem; min-height: 1.75rem; padding: 0; border: 0; border-radius: var(--r-sm); background: none; color: var(--texto-sec); opacity: 0; pointer-events: none; }
    .opciones app-icono { transform: rotate(90deg); }
    .opciones:focus-visible, .opciones[aria-expanded='true'] { opacity: 1; pointer-events: auto; }
    /* Como en WhatsApp: la flecha se hace sitio, no tapa lo que falta leer ni el alfiler. */
    :host(:has(.opciones:is(:focus-visible, [aria-expanded='true']))) .linea:last-child { padding-right: 1.75rem; }
    @container lista (max-width: 380px) { :host { padding: 0 0.25rem; } .cv-fila { gap: 0.75rem; } }
    @media (hover: hover) and (pointer: fine) {
      .cv-fila:hover:not(.activa, :active) { background: var(--fila-encima); }
      :host(:hover) .opciones { opacity: 1; pointer-events: auto; }
      :host(:hover) .linea:last-child { padding-right: 1.75rem; }
    }
  `,
})
export class FilaChat {
  readonly chat = input.required<ConversacionBandejaApi>();
  readonly ahora = input.required<number>();
  readonly activa = input(false);
  /** De qué WhatsApp es. Solo donde hay varios mezclados: dentro de uno, todos son suyos. */
  readonly cuenta = input<CuentaChat | null>(null);
  readonly borrador = input('');
  /** Cómo va lo que se le mandó, aunque se esté mirando otro chat. */
  readonly envio = input<EstadoDeEnvio | null>(null);
  /** De toda la lista, Tab para en uno; las flechas llevan a los demás. */
  readonly enfocable = input(true);
  /** Al buscar salen también los archivados: se dice cuáles son. */
  readonly marcarArchivado = input(false);

  readonly abrir = output<void>();
  readonly marcar = output<CambioMarcas>();

  protected readonly nombre = computed(() => nombreDeChat(this.chat()));
  protected readonly sinLeer = computed(() => !!this.chat().no_leidos || !!this.chat().marcada_no_leida);
  protected readonly hora = computed(() => horaDeLista(this.chat().ultimo_mensaje?.occurred_at ?? this.chat().last_activity, this.ahora()));
  /** Lo que distingue a un chat de los demás. Casi ninguno lo lleva: en los normales manda lo último que se dijo. */
  protected readonly nota = computed(() => {
    const c = this.chat();
    if (c.archivada && this.marcarArchivado()) return 'Archivado';
    if (c.state === 'CERRADA') return 'Resuelto';
    if (c.responsable === 'OTRA_PERSONA') return 'Responde otra persona';
    return c.postulante || c.iniciada_por_bot ? 'Postulante' : null;
  });
  protected readonly previa = computed(() => {
    const p = vistaPrevia(this.chat().ultimo_mensaje);
    return p && { ...p, entrega: p.entrega && { ...p.entrega, icono: iconoDeEntrega(p.entrega) } };
  });
}
