import { CdkContextMenuTrigger, CdkMenu, CdkMenuItem, CdkMenuTrigger } from '@angular/cdk/menu';
import { ChangeDetectionStrategy, Component, computed, input, output, viewChild } from '@angular/core';
import type { CambioMarcas, ConversacionBandejaApi } from '../../core/conversaciones/bandeja-api';
import { Icono } from '../../shared/icono';
import { Avatar } from '../../shared/ui/avatar';
import { Contador } from '../../shared/ui/contador';
import { Etiqueta } from '../../shared/ui/etiqueta';
import { chipDeRed } from '../redes/automatizaciones/conversacion-red';
import { iconoDeRed } from '../redes/automatizaciones/red-icono';
import { iconoDeEntrega } from './burbuja-chat';
import { CabezaMenu } from './cabeza-menu';
import { estadoDeChat, nombreDeChat, signoDeChat, terminacionDeContacto, telefonoDeChat } from './identidad';
import { Linea, LineaChat } from './linea-chat';
import { AVISO_VENTANA_MIN, duracionCorta, etiquetaPostulante, horaDeLista, minutosDeVentana, vistaPrevia } from './presentacion';

/** Cuánto hay que mantener pulsado un chat en el celular para abrir sus opciones. */
const PULSACION_LARGA_MS = 450;

/**
 * Un chat en la lista (spec 052): nombre, hora, lo último que se dijo, cuántos faltan leer, a qué número llegó y quién lo
 * lleva. Fijar, archivar y marcar como no leído salen del botón que aparece al pasar el puntero, con el clic derecho o
 * manteniendo pulsado.
 */
@Component({
  selector: 'app-fila-chat',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CdkContextMenuTrigger, CdkMenu, CdkMenuItem, CdkMenuTrigger, Icono, Avatar, Contador, Etiqueta, CabezaMenu, LineaChat],
  template: `
    @let c = chat();
    <button type="button" class="cv-fila" [class.activa]="activa()" [attr.aria-current]="activa() ? 'true' : null"
            [cdkContextMenuTriggerFor]="menu" (click)="pulsar()" (contextmenu)="suelta()"
            (pointerdown)="empieza($event)" (pointermove)="suelta()" (pointerup)="suelta()" (pointercancel)="suelta()">
      @if (activa() && linea(); as n) { <span class="franja" [attr.data-color]="n.color" aria-hidden="true"></span> }
      <app-avatar [nombre]="nombre()" [signo]="signo()" tamano="lg" />
      <span class="cuerpo">
        <span class="linea">
          <span class="cv-fila-titulo" [title]="nombre()">{{ nombre() }}</span>
          @if (terminacion(); as t) { <span class="terminacion" [title]="telefono()"><span class="sr-only">Celular terminado en </span>· {{ t }}</span> }
          <span class="hora" [class.nueva]="sinLeer()">{{ hora() }}</span>
        </span>
        <span class="linea">
          <span class="previa">
            @if (borrador() && !activa()) {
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
          @if (c.no_leidos) {
            <app-contador [valor]="c.no_leidos" tipo="info" etiqueta="sin leer" />
          } @else if (c.marcada_no_leida) {
            <span class="marca-sin-leer"><span class="sr-only">Marcado como no leído</span></span>
          }
        </span>
        <span class="pie">
          @if (red(); as r) { <app-etiqueta class="red" [texto]="r.texto" tono="acento" [icono]="icono(r.canal)" /> }
          @if (linea(); as n) { <app-linea-chat [linea]="n" /> }
          <app-etiqueta class="estado" [texto]="estado().texto" [tono]="estado().tono" />
          @if (quedan(); as q) { <app-etiqueta class="quedan" [texto]="'Quedan ' + q" tono="aviso" /> }
          @if (postulante(); as po) { <app-etiqueta class="postulante" [texto]="po" tono="info" /> }
          @if (c.archivada && marcarArchivado()) { <app-etiqueta texto="Archivado" tono="neutro" /> }
        </span>
      </span>
    </button>
    <button type="button" class="opciones" [cdkMenuTriggerFor]="menu" [attr.aria-label]="'Opciones de ' + nombre()">
      <app-icono nombre="desplegar" />
    </button>
    <ng-template #menu>
      <div class="menu-chat" cdkMenu>
        <app-cabeza-menu [titulo]="nombre()" />
        <button type="button" cdkMenuItem (cdkMenuItemTriggered)="marcar.emit({ fijada: !c.fijada })">
          <app-icono nombre="fijar" />{{ c.fijada ? 'Desfijar' : 'Fijar arriba' }}
        </button>
        <button type="button" cdkMenuItem (cdkMenuItemTriggered)="marcar.emit({ leida: sinLeer() })">
          <app-icono nombre="visto-doble" />{{ sinLeer() ? 'Marcar como leído' : 'Marcar como no leído' }}
        </button>
        <button type="button" cdkMenuItem (cdkMenuItemTriggered)="marcar.emit({ archivada: !c.archivada })">
          <app-icono nombre="archivar" />{{ c.archivada ? 'Desarchivar' : 'Archivar' }}
        </button>
      </div>
    </ng-template>
  `,
  styles: `
    :host { position: relative; display: block; border-bottom: 1px solid var(--borde); }
    .cv-fila {
      display: flex; align-items: center; gap: 0.75rem; width: 100%; padding: 0.625rem 0.875rem;
      border: 0; border-radius: 0; background: none; color: inherit; font-weight: 400; text-align: left;
      -webkit-touch-callout: none; user-select: none;
    }
    .cv-fila:active { transform: none; background: var(--superficie-2); }
    .cv-fila.activa, .cv-fila.activa:hover { background: var(--acento-suave); }
    .cv-fila:focus-visible { outline-offset: -2px; }
    .franja { position: absolute; inset: 0.5rem auto 0.5rem 0; width: 4px; border-radius: 0 3px 3px 0; background: var(--marca-numero); }
    .cv-fila app-avatar { --lado: 2.875rem; font-size: 1.05rem; }
    app-contador { --contador-lado: 1.375rem; }
    .pie app-etiqueta { padding: 0.1rem 0.5rem; font-weight: 600; }
    .pie app-etiqueta.neutro { background: var(--chat-campo); color: var(--texto-sec); }
    .pie app-etiqueta.info { background: var(--acento-suave); color: var(--acento-texto); }
    .cuerpo { flex: 1; min-width: 0; display: grid; gap: 0.1rem; }
    .linea { display: flex; align-items: center; gap: var(--e-2); min-width: 0; }
    .cv-fila-titulo { min-width: 0; font-size: var(--fs-base); font-weight: 600; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    .terminacion, .hora { flex: none; font-size: var(--fs-xs); color: var(--texto-sec); font-variant-numeric: tabular-nums; }
    .terminacion { font-weight: 550; }
    .hora { margin-left: auto; }
    .hora.nueva { color: var(--acento-texto); font-weight: 650; }
    .previa { flex: 1; min-width: 0; min-height: 1.5em; font-size: var(--fs-sm); color: var(--texto-sec); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    .borrador { color: var(--ok-texto); font-weight: 600; }
    .tic { width: 1.1rem; height: 1.1rem; vertical-align: -0.2em; margin-right: 0.2rem; }
    .tic.leido { color: var(--chat-leido); }
    .tic.mal { color: var(--mal-texto); }
    .fijada { width: 1.1rem; height: 1.1rem; color: var(--texto-sec); }
    .marca-sin-leer { flex: none; width: 0.8rem; height: 0.8rem; margin: 0 0.35rem; border-radius: 50%; background: var(--azul); }
    .pie { display: flex; flex-wrap: wrap; align-items: center; gap: 2px 0.5rem; min-width: 0; overflow: hidden; white-space: nowrap; font-size: var(--fs-xs); color: var(--texto-sec); }
    .cv-fila:has(.hora.nueva) .previa { font-weight: 550; color: var(--texto); }
    .estado, .quedan { flex: none; }
    .red { min-width: 0; }

    .opciones {
      position: absolute; top: 50%; right: 0.5rem; transform: translateY(-50%); display: grid; place-items: center; width: 1.75rem; min-height: 2.25rem; padding: 0;
      border: 0; border-radius: var(--r-sm); background: none; color: var(--texto-sec); opacity: 0; pointer-events: none;
    }
    .opciones app-icono { transform: rotate(90deg); }
    .opciones:focus-visible, .opciones[aria-expanded='true'] { opacity: 1; pointer-events: auto; }
    /* Como en WhatsApp: el botón se hace sitio, no tapa los no leídos ni el alfiler. */
    :host(:has(.opciones:is(:focus-visible, [aria-expanded='true']))) .previa ~ :last-child, :host(:has(.opciones:is(:focus-visible, [aria-expanded='true']))) .previa:last-child { margin-right: 1.4rem; }
    @container chats (max-width: 700px) {
      .cv-fila { padding-inline: 1rem; }
      .cv-fila app-avatar { --lado: 3.125rem; font-size: 1.125rem; }
    }
    @media (hover: hover) and (pointer: fine) {
      .cv-fila:hover:not(.activa) { background: var(--superficie-2); }
      :host(:hover) .opciones { opacity: 1; pointer-events: auto; }
      :host(:hover) .previa ~ :last-child, :host(:hover) .previa:last-child { margin-right: 1.4rem; }
    }
  `,
})
export class FilaChat {
  readonly chat = input.required<ConversacionBandejaApi>();
  readonly ahora = input.required<number>();
  readonly activa = input(false);
  readonly linea = input<Linea | null>(null);
  readonly borrador = input('');
  /** Al buscar salen también los archivados: se dice cuáles son. */
  readonly marcarArchivado = input(false);

  readonly abrir = output<void>();
  readonly marcar = output<CambioMarcas>();

  private readonly menu = viewChild.required(CdkContextMenuTrigger);
  private pulsacion: ReturnType<typeof setTimeout> | undefined;
  /** Dónde se mantuvo pulsado, para abrir las opciones ahí al soltar. */
  private larga: { x: number; y: number } | null = null;

  protected readonly nombre = computed(() => nombreDeChat(this.chat()));
  protected readonly terminacion = computed(() => terminacionDeContacto(this.chat()));
  protected readonly telefono = computed(() => telefonoDeChat(this.chat()));
  protected readonly signo = computed(() => signoDeChat(this.chat()));
  protected readonly sinLeer = computed(() => !!this.chat().no_leidos || !!this.chat().marcada_no_leida);
  protected readonly hora = computed(() => horaDeLista(this.chat().ultimo_mensaje?.occurred_at ?? this.chat().last_activity, this.ahora()));
  protected readonly estado = computed(() => estadoDeChat(this.chat(), this.ahora()));
  protected readonly red = computed(() => chipDeRed(this.chat()));
  protected readonly postulante = computed(() => etiquetaPostulante(this.chat()));
  protected readonly previa = computed(() => {
    const p = vistaPrevia(this.chat().ultimo_mensaje);
    return p && { ...p, entrega: p.entrega && { ...p.entrega, icono: iconoDeEntrega(p.entrega) } };
  });
  /** Lo que falta para que cierre la ventana de 24 h, si lo lleva el equipo y queda poco. */
  protected readonly quedan = computed(() => {
    const c = this.chat();
    const m = minutosDeVentana(c.window_until, this.ahora());
    return m !== null && m <= AVISO_VENTANA_MIN && (c.state === 'TOMADA' || c.state === 'PENDIENTE_HUMANO') ? duracionCorta(m) : null;
  });

  protected icono(canal: string) {
    return iconoDeRed(canal);
  }

  protected pulsar(): void {
    const donde = this.larga;
    this.larga = null;
    if (!donde) this.abrir.emit();
    // Después de este clic: si no, el mismo clic cerraría el menú por caer fuera de él.
    else setTimeout(() => this.menu().open(donde));
  }

  protected empieza(e: PointerEvent): void {
    this.larga = null;
    if (e.pointerType !== 'touch') return;
    this.suelta();
    // Android avisa solo de la pulsación larga (`contextmenu`); el iPhone no.
    this.pulsacion = setTimeout(() => (this.larga = { x: e.clientX, y: e.clientY }), PULSACION_LARGA_MS);
  }

  protected suelta(): void {
    clearTimeout(this.pulsacion);
  }
}
