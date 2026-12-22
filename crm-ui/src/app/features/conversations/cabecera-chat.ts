import { CdkMenu, CdkMenuItem, CdkMenuTrigger } from '@angular/cdk/menu';
import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import type { CambioMarcas, ConversacionBandejaApi } from '../../core/conversaciones/bandeja-api';
import { Icono } from '../../shared/icono';
import { NOMBRE_CANAL, canalDe, esDeRed } from '../redes/automatizaciones/conversacion-red';
import { CabezaMenu } from './cabeza-menu';
import { ConversacionAbierta } from './conversacion-abierta';
import type { CuentaChat } from './cuentas';
import { FotoChat } from './foto-chat';
import { nombreDeChat, telefonoDeChat } from './identidad';

/**
 * La cabecera del chat abierto: con quién se habla. Quién responde lo dice la franja de encima del cuadro para escribir.
 *
 * A qué WhatsApp escribió solo se dice donde no se ve la lista de ese WhatsApp: en el celular, que además pinta la cabecera de su
 * color, y en «Todos juntos». Se dice con una frase: «Ventas · +51…» parecería el número de Ventas, y es el de la persona.
 */
@Component({
  selector: 'app-cabecera-chat',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CdkMenu, CdkMenuItem, CdkMenuTrigger, Icono, CabezaMenu, FotoChat],
  host: { '[class.de-color]': 'deColor() && !!cuenta()', '[class.con-lista]': 'conLista()', '[attr.data-cuenta]': 'cuenta()?.color' },
  template: `
    @let c = chat();
    <button type="button" class="redondo volver" (click)="volver.emit()" aria-label="Volver a los chats"><app-icono nombre="volver" /></button>
    <button type="button" class="quien" (click)="ficha.emit()" [attr.aria-expanded]="fichaAbierta()" title="Ver información del contacto">
      <app-foto-chat [chat]="c" />
      <span class="textos">
        <span class="cv-hilo-titulo" role="heading" aria-level="2">{{ nombre() }}</span>
        <span class="donde">
          @if (detalle(); as d) { <span class="telefono">{{ d }}</span>&ngsp;}
          @if (cuenta(); as k) { <span class="de">Te escribe {{ k.red === 'whatsapp' || k.corto.startsWith('@') ? 'a' : 'por' }} <b>{{ k.corto }}</b></span> }
        </span>
      </span>
    </button>
    <button type="button" class="redondo" [cdkMenuTriggerFor]="menu" cdkMenuTriggerTransformOriginOn=".menu-chat" aria-label="Opciones del chat"><app-icono nombre="opciones" /></button>
    <ng-template #menu>
      <div class="menu-chat" cdkMenu>
        <app-cabeza-menu titulo="Opciones del chat" />
        <button type="button" cdkMenuItem (cdkMenuItemTriggered)="ficha.emit()"><app-icono nombre="persona" />Información del contacto</button>
        @if (puedeDevolver()) {
          <button type="button" cdkMenuItem (cdkMenuItemTriggered)="abierta.atender('DEVOLVER')"><app-icono nombre="bot" />Que siga el bot</button>
        }
        @if (puedeTomar()) {
          <button type="button" cdkMenuItem (cdkMenuItemTriggered)="abierta.atender('TOMAR')"><app-icono [nombre]="c.state === 'AUTOMATICA' ? 'silencio' : 'persona'" />{{ tomar() }}</button>
        }
        @if (puedeResolver()) {
          <button type="button" cdkMenuItem (cdkMenuItemTriggered)="resolver.emit()"><app-icono nombre="visto" />Marcar resuelto</button>
        }
        <hr class="aparte" />
        <button type="button" cdkMenuItem (cdkMenuItemTriggered)="marcar.emit({ fijada: !c.fijada })">
          <app-icono nombre="fijar" />{{ c.fijada ? 'Desfijar' : 'Fijar arriba' }}
        </button>
        <button type="button" cdkMenuItem (cdkMenuItemTriggered)="marcar.emit({ leida: false })"><app-icono nombre="chat" />Marcar como no leído</button>
        <button type="button" cdkMenuItem (cdkMenuItemTriggered)="marcar.emit({ archivada: !c.archivada })">
          <app-icono nombre="archivar" />{{ c.archivada ? 'Desarchivar' : 'Archivar' }}
        </button>
      </div>
    </ng-template>
  `,
  styles: `
    :host { display: flex; align-items: center; gap: 0.25rem; flex: none; min-height: 3.75rem; padding: 0.25rem 0.5rem 0.25rem 0.75rem; background: var(--superficie); border-bottom: 1px solid var(--borde); }
    .redondo { display: grid; place-items: center; flex: none; width: 2.75rem; min-height: 2.75rem; padding: 0; border: 0; border-radius: var(--r-full); background: none; color: var(--texto-sec); }
    .redondo app-icono { width: 1.375rem; height: 1.375rem; }
    .volver { display: none; }
    .volver app-icono { width: 1.625rem; height: 1.625rem; }
    .quien { display: flex; align-items: center; gap: 0.75rem; flex: 1; min-width: 0; min-height: 3.125rem; padding: 0 0.25rem; border: 0; border-radius: 0.5rem; background: none; color: inherit; text-align: left; font-weight: 400; }
    app-foto-chat { --foto: 2.5rem; }
    .textos { display: grid; min-width: 0; }
    .cv-hilo-titulo { overflow: hidden; font-size: 1.0625rem; font-weight: 600; line-height: 1.3; text-overflow: ellipsis; white-space: nowrap; }
    .donde { overflow: hidden; font-size: var(--fs-xs); line-height: 1.3; color: var(--texto-sec); text-overflow: ellipsis; white-space: nowrap; }
    .de b { color: var(--cuenta-texto); font-weight: 600; }
    .telefono + .de::before { content: ' · '; }
    .telefono { font-variant-numeric: tabular-nums; }
    /* En el celular la cabecera es del color del WhatsApp que se abrió, como en su lista. */
    :host(.de-color) { border-bottom: 0; background: var(--cuenta); color: #fff; }
    :host(.de-color) :is(.redondo, .donde, .de b) { color: #fff; }
    :host(.de-color) :focus-visible { outline-color: #fff; }
    @container chats (max-width: 700px) {
      :host { gap: 0; padding: 0.25rem; }
      .volver { display: grid; }
      .quien { gap: 0.625rem; padding-inline: 0; }
      /* No caben los dos: su teléfono está a un toque, en la información del contacto. */
      .telefono:has(+ .de) { display: none; }
      .telefono + .de::before { content: none; }
    }
    /* En una tableta la lista de al lado ya dice de qué WhatsApp es. */
    @container chats (min-width: 700.02px) { :host(.con-lista) .de { display: none; } }
    @media (hover: hover) and (pointer: fine) {
      :host(.de-color) button:hover:not(:disabled) { background: rgb(255 255 255 / 0.12); }
    }
  `,
})
export class CabeceraChat {
  protected readonly abierta = inject(ConversacionAbierta);

  readonly chat = input.required<ConversacionBandejaApi>();
  /** A qué WhatsApp escribió, si hace falta decirlo. */
  readonly cuenta = input<CuentaChat | null>(null);
  /** Pintada del color de esa cuenta. */
  readonly deColor = input(false);
  /** Al lado está la lista de esa cuenta, si caben las dos. */
  readonly conLista = input(false);
  readonly fichaAbierta = input(false);

  readonly volver = output<void>();
  readonly ficha = output<void>();
  readonly marcar = output<CambioMarcas>();
  readonly resolver = output<void>();

  protected readonly nombre = computed(() => nombreDeChat(this.chat()));
  /** Su teléfono o, si no hay nada que añadir al nombre, por qué. En una red no hay teléfono: se dice cuál es. */
  protected readonly detalle = computed(() => {
    const c = this.chat();
    if (esDeRed(c)) return this.cuenta() ? null : `Te escribe por ${NOMBRE_CANAL[canalDe(c)] ?? 'una red'}`;
    const telefono = telefonoDeChat(c);
    return telefono === this.nombre() ? 'Sin nombre guardado' : telefono;
  });
  private readonly libre = computed(() => this.chat().responsable !== 'OTRA_PERSONA' && !this.abierta.ocupada());
  protected readonly puedeDevolver = computed(() => this.libre() && this.chat().state !== 'AUTOMATICA');
  /** Escribir ya lo toma; esto es para quien lo resuelve sin escribir (con una llamada, por ejemplo) o quiere callar al bot antes. */
  protected readonly puedeTomar = computed(() => this.libre() && this.chat().state !== 'TOMADA');
  protected readonly tomar = computed(() => {
    const c = this.chat();
    if (c.state === 'CERRADA') return 'Volver a abrirlo';
    return c.state === 'PENDIENTE_HUMANO' || c.importada ? 'Lo atiendo yo' : 'Pausar el bot aquí';
  });
  protected readonly puedeResolver = computed(() => {
    const c = this.chat();
    return this.libre() && (c.state === 'TOMADA' || c.state === 'PENDIENTE_HUMANO');
  });
}
