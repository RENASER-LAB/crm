import { CdkMenu, CdkMenuItem, CdkMenuTrigger } from '@angular/cdk/menu';
import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import type { CambioMarcas, ConversacionBandejaApi } from '../../core/conversaciones/bandeja-api';
import { Icono } from '../../shared/icono';
import { Avatar } from '../../shared/ui/avatar';
import { Etiqueta } from '../../shared/ui/etiqueta';
import { chipDeRed, esDeRed } from '../redes/automatizaciones/conversacion-red';
import { iconoDeRed } from '../redes/automatizaciones/red-icono';
import { AtencionConversacion } from './atencion';
import { CabezaMenu } from './cabeza-menu';
import { ConversacionAbierta } from './conversacion-abierta';
import { estadoDeChat, nombreDeChat, signoDeChat, telefonoDeChat } from './identidad';
import { AVISO_VENTANA_MIN, duracionCorta, minutosDeVentana } from './presentacion';

/** La cabecera del chat abierto (spec 052): quién es, a qué número escribió, cuánto queda para escribirle y quién lo lleva. */
@Component({
  selector: 'app-cabecera-chat',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: { '[class.con-ficha]': 'fichaAbierta()' },
  imports: [CdkMenu, CdkMenuItem, CdkMenuTrigger, Icono, Avatar, Etiqueta, CabezaMenu, AtencionConversacion],
  template: `
    @let c = chat();
    <button type="button" class="redondo volver" (click)="volver.emit()" aria-label="Volver a los chats"><app-icono nombre="volver" /></button>
    <button type="button" class="quien" (click)="ficha.emit()" [attr.aria-expanded]="fichaAbierta()" title="Ver la ficha del contacto">
      <app-avatar [nombre]="nombre()" [signo]="signo()" />
      <span class="textos">
        <span class="cv-hilo-titulo" role="heading" aria-level="2">{{ nombre() }}</span>
        <span class="donde">
          @if (red(); as r) { <app-etiqueta [texto]="r.texto" tono="acento" [icono]="icono(r.canal)" /> }
          @if (numero(); as n) { <span class="punto" [attr.data-color]="color()" aria-hidden="true"></span><span class="numero-chat">{{ n }}</span> }
          @if (telefono() !== nombre()) { <span class="telefono">{{ telefono() }}</span> }
        </span>
      </span>
    </button>
    <div class="mando">
      @if (c.state === 'CERRADA' || c.importada) { <app-etiqueta [texto]="estado().texto" [tono]="estado().tono" /> }
      @if (quedan(); as q) {
        <span class="quedan" [class.pocas]="q.pocas" title="Se le puede escribir con normalidad hasta 24 horas después de su último mensaje"><app-icono nombre="reloj" />{{ q.texto }}</span>
      }
      <app-atencion />
    </div>
    <button type="button" class="redondo" [cdkMenuTriggerFor]="menu" aria-label="Opciones del chat"><app-icono nombre="opciones" /></button>
    <ng-template #menu>
      <div class="menu-chat" cdkMenu>
        <app-cabeza-menu titulo="Opciones del chat" />
        @if (puedeDevolver()) {
          <button type="button" cdkMenuItem (cdkMenuItemTriggered)="abierta.atender('DEVOLVER')"><app-icono nombre="bot" />Devolver al bot</button>
        }
        @if (puedeTomar()) {
          <button type="button" cdkMenuItem (cdkMenuItemTriggered)="abierta.atender('TOMAR')"><app-icono nombre="asistentes" />Atender yo</button>
        }
        @if (puedeResolver()) {
          <button type="button" cdkMenuItem (cdkMenuItemTriggered)="resolver.emit()"><app-icono nombre="visto" />Resolver</button>
        }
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
    :host {
      display: flex; align-items: center; gap: 0.625rem; min-height: 4rem; padding: 0.375rem 0.875rem;
      background: var(--superficie); border-bottom: 1px solid var(--borde);
    }
    .redondo { display: grid; place-items: center; flex: none; width: 2.75rem; min-height: 2.75rem; padding: 0; border: 0; border-radius: var(--r-full); background: none; color: var(--texto-sec); }
    .redondo app-icono { width: 1.375rem; height: 1.375rem; }
    .volver { display: none; }
    .volver app-icono { width: 1.625rem; height: 1.625rem; }
    .quien { display: flex; align-items: center; gap: 0.7rem; flex: 1; min-width: 0; min-height: 3rem; padding: 2px 4px; border: 0; background: none; text-align: left; font-weight: 400; }
    .quien app-avatar { --lado: 2.625rem; }
    .textos { display: grid; min-width: 0; }
    .cv-hilo-titulo { font-size: 1.0625rem; font-weight: 600; line-height: 1.3; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    .donde { display: flex; align-items: center; gap: 0.4rem; min-width: 0; overflow: hidden; white-space: nowrap; font-size: var(--fs-xs); color: var(--texto-sec); }
    .punto { flex: none; width: 0.5rem; height: 0.5rem; border-radius: 50%; background: var(--marca-numero, var(--borde-fuerte)); }
    .numero-chat + .telefono::before { content: '·'; margin-right: 0.4rem; }
    .telefono { font-variant-numeric: tabular-nums; }
    /* Con la ficha al lado hay poco sitio, y el teléfono ya está en ella. */
    :host(.con-ficha) .numero-chat + .telefono { display: none; }
    :host(.con-ficha) .mando { --atencion-lado: 0.65rem; gap: 2px; }
    .mando { display: flex; align-items: center; gap: var(--e-3); flex: none; }
    .quedan { display: inline-flex; align-items: center; gap: 0.3rem; padding: 2px 0.55rem; border-radius: 0.625rem; font-size: var(--fs-xs); font-weight: 500; color: var(--texto-sec); white-space: nowrap; }
    .quedan.pocas { background: var(--aviso-fondo); color: var(--aviso-texto); }
    .quedan app-icono { width: 1rem; height: 1rem; }
    @container chats (max-width: 1080px) {
      :host { flex-wrap: wrap; }
      .mando { order: 1; flex-basis: 100%; flex-direction: row-reverse; justify-content: flex-end; }
    }
    /* Con la ficha al lado, una portátil deja al chat el ancho de un celular. */
    @container chats (max-width: 1350px) {
      :host(.con-ficha) { flex-wrap: wrap; }
      :host(.con-ficha) .mando { order: 1; flex-basis: 100%; flex-direction: row-reverse; justify-content: flex-end; }
    }
    @container chats (max-width: 700px) {
      :host { padding: 0; gap: 0 2px; min-height: 0; }
      .volver { display: grid; margin-left: 4px; }
      .redondo:last-of-type { margin-right: 4px; }
      .quien { margin-block: 0.4rem; }
      .numero-chat + .telefono { display: none; }
      .mando { justify-content: space-between; gap: var(--e-2); padding: 0.375rem 0.75rem; border-top: 1px solid var(--borde); }
    }
  `,
})
export class CabeceraChat {
  protected readonly abierta = inject(ConversacionAbierta);

  readonly chat = input.required<ConversacionBandejaApi>();
  readonly ahora = input.required<number>();
  readonly numero = input<string | null>(null);
  readonly color = input<number | null>(null);
  readonly fichaAbierta = input(false);

  readonly volver = output<void>();
  readonly ficha = output<void>();
  readonly marcar = output<CambioMarcas>();
  readonly resolver = output<void>();

  protected readonly nombre = computed(() => nombreDeChat(this.chat()));
  protected readonly signo = computed(() => signoDeChat(this.chat()));
  protected readonly telefono = computed(() => telefonoDeChat(this.chat()));
  protected readonly estado = computed(() => estadoDeChat(this.chat(), this.ahora()));
  protected readonly red = computed(() => chipDeRed(this.chat()));
  /** «Quedan 23 h», o «Solo plantillas» si ya pasaron las 24 horas. En una red no hay plantillas: lo dice el pie. */
  protected readonly quedan = computed(() => {
    const hasta = this.abierta.atencion()?.window_until ?? this.chat().window_until;
    const m = minutosDeVentana(hasta, this.ahora());
    if (m !== null) return { texto: `Quedan ${duracionCorta(m)}`, pocas: m <= AVISO_VENTANA_MIN };
    return hasta && !esDeRed(this.chat()) ? { texto: 'Solo plantillas', pocas: true } : null;
  });
  private readonly libre = computed(() => this.chat().responsable !== 'OTRA_PERSONA' && !this.abierta.ocupada());
  protected readonly puedeDevolver = computed(() => this.libre() && this.chat().state !== 'AUTOMATICA');
  protected readonly puedeTomar = computed(() => this.libre() && this.chat().state !== 'TOMADA' && this.chat().state !== 'PENDIENTE_HUMANO');
  protected readonly puedeResolver = computed(() => {
    const c = this.chat();
    return this.libre() && (c.state === 'TOMADA' || c.state === 'PENDIENTE_HUMANO');
  });

  protected icono(canal: string) {
    return iconoDeRed(canal);
  }
}
