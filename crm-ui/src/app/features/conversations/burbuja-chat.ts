import { CdkMenuTrigger } from '@angular/cdk/menu';
import { ChangeDetectionStrategy, Component, TemplateRef, computed, input } from '@angular/core';
import type { MensajeBandeja } from '../../core/conversaciones/bandeja-api';
import { Icono, NombreIcono } from '../../shared/icono';
import { MedioMensaje } from './medio-mensaje';
import {
  EstadoEntrega,
  autorMensaje,
  cuerpoMensaje,
  esImportado,
  estadoEntrega,
  horaDeMensaje,
  leyendaDeMedio,
  medioDeMensaje,
  opcionesMensaje,
  partesDeTexto,
  rotuloPlantilla,
} from './presentacion';

export function iconoDeEntrega(e: Pick<EstadoEntrega, 'clave'>): NombreIcono {
  switch (e.clave) {
    case 'enviando':
    case 'sin-confirmar':
      return 'reloj';
    case 'aceptado':
      return 'visto';
    case 'no-salio':
      return 'cerrar';
    default:
      return 'visto-doble';
  }
}

/**
 * Un mensaje del chat, como en WhatsApp: la cola va solo en el primero de los seguidos y la hora, dentro, al final del texto.
 *
 * Una foto, un video o un sticker van sin marco: la imagen llega hasta el borde, con la hora encima (o debajo, en el sticker). Con algo
 * escrito, el texto va en la burbuja, pegado debajo.
 *
 * Lo que manda el equipo no lleva autor; lo del bot, una campaña o el celular del dueño sí, para no confundirlo. Se dice una vez por
 * grupo, y a quien usa lector de pantalla, siempre.
 */
@Component({
  selector: 'app-burbuja-chat',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CdkMenuTrigger, Icono, MedioMensaje],
  host: { class: 'cv-burbuja', '[class.saliente]': "mensaje().direction === 'SALIENTE'", '[class.primera]': 'primera()', '[class.problema]': 'entrega()?.problema', '[class.sola]': 'sola()' },
  template: `
    @let m = mensaje();
    @if (rotulado() && primera()) {
      <span class="autor">@if (bot()) { <app-icono nombre="bot" /> }{{ autor() }}</span>
    } @else {
      <span class="sr-only">{{ autor() }}:</span>
    }
    <!-- En una foto o un audio, el clic derecho es el del navegador: ahí está «Guardar». -->
    <app-medio-mensaje [conversacionId]="conversacionId()" [mensaje]="m" [leyenda]="leyenda()" (contextmenu)="$event.stopPropagation()"><ng-content /></app-medio-mensaje>
    @if (rotulo(); as r) { <span class="plantilla"><app-icono nombre="plantillas" />{{ r }}</span> }
    @if (conArchivo()) { <span class="sr-only">{{ cuerpo() }}</span> }
    <div class="final">
      @if (partes().length) {
        <span class="cv-texto">@for (p of partes(); track $index) {@switch (p.tipo) {@case ('enlace') {<a [href]="p.texto" target="_blank" rel="noopener noreferrer" (contextmenu)="$event.stopPropagation()">{{ p.texto }}</a>}@case ('negrita') {<b>{{ p.texto }}</b>}@case ('cursiva') {<i>{{ p.texto }}</i>}@default {{{ p.texto }}}}}</span>
      }
      <span class="hora">
        @if (importado()) { <span class="importado" title="Es historia traída de Meta: no es un mensaje nuevo y el bot no lo atiende.">importado</span> }
        {{ hora() }}
        @if (entrega(); as e) {
          <span class="entrega" [attr.data-entrega]="e.clave" [title]="e.ayuda">
            <app-icono [nombre]="icono(e)" /><span [class.sr-only]="!e.problema">{{ e.texto }}</span>
          </span>
        }
      </span>
    </div>
    @if (opciones().length) {
      <ul class="botones" aria-label="Botones del mensaje">@for (o of opciones(); track $index) { <li>{{ o }}</li> }</ul>
    }
    @if (copiable(); as texto) {
      <button type="button" class="opciones" [cdkMenuTriggerFor]="menu()" cdkMenuTriggerTransformOriginOn=".menu-chat" [cdkMenuTriggerData]="{ texto }" aria-label="Opciones del mensaje"><app-icono nombre="desplegar" /></button>
    }
  `,
  styles: `
    :host { position: relative; display: block; min-width: 5.5rem; max-width: min(65%, 38rem); padding: 0.4375rem 0.6875rem 0.5rem; border-radius: 1rem; background: var(--chat-entrante); box-shadow: 0 1px 0.5px rgb(0 0 0 / 0.1); font-size: 0.8875rem; line-height: 1.4; }
    :host(.saliente) { --texto-sec: var(--chat-sec); background: var(--chat-saliente); }
    /* La cola. */
    :host(.primera) { border-start-start-radius: 0; }
    :host(.primera.saliente) { border-start-start-radius: 1rem; border-start-end-radius: 0; }
    :host(.primera)::before { content: ''; position: absolute; top: 0; right: 100%; width: 8px; height: 12px; background: inherit; clip-path: path('M8 0H1.8C.4 0-.4 1.6.6 2.7L8 12Z'); }
    :host(.primera.saliente)::before { right: auto; left: 100%; clip-path: path('M0 0H6.2C7.6 0 8.4 1.6 7.4 2.7L0 12Z'); }
    /* Lo que no salió va con borde, y sin cola, que no lo tiene. */
    :host(.problema.saliente) { outline: 1px solid var(--chat-mal); border-start-end-radius: 1rem; }
    :host(.problema)::before { display: none; }

    .autor { display: flex; align-items: center; gap: 0.3rem; margin-bottom: 0.1rem; color: var(--texto-sec); font-size: 0.75rem; font-weight: 500; line-height: 1.4; }
    .autor app-icono, .plantilla app-icono { width: 1rem; height: 1rem; }
    .plantilla { display: flex; align-items: center; gap: 0.3rem; margin-bottom: 0.15rem; color: var(--texto-sec); font-size: 0.8125rem; }
    /* La hora flota al final: se queda en el último renglón si cabe y, si no, baja a uno propio. */
    .final { display: flow-root; }

    /* Una foto o un video llegan hasta el borde de la burbuja, que no lleva cola. */
    :host(:has(> .a-la-vista)) { padding: 0; border-radius: 1rem; }
    :host(:has(> .a-la-vista))::before, :host(:has(> .suelto))::before { display: none; }
    .a-la-vista { border-radius: 1rem 1rem 0 0; }
    .autor:has(~ .a-la-vista) { padding: 0.375rem 0.6875rem 0.125rem; }
    .autor ~ .a-la-vista { border-radius: 0; }
    .a-la-vista ~ .plantilla { padding: 0.375rem 0.6875rem 0; }
    /* Lo escrito al pie ocupa el ancho de la foto, no la ensancha. */
    .a-la-vista ~ .final { width: 0; min-width: 100%; padding: 0.375rem 0.6875rem 0.5rem; }
    .a-la-vista ~ .botones { margin: 0; }
    /* Sin nada escrito, la imagen es todo el mensaje: la hora va encima, sobre una sombra que la deja leer en una foto clara. */
    :host(.sola:has(> .a-la-vista)) { background: none; }
    :host(.sola) .a-la-vista { border-radius: 1rem; }
    :host(.sola) .a-la-vista ~ .final { --texto-sec: #fff; --chat-leido: #6fcdf5; position: absolute; inset: auto 0 0 auto; width: auto; min-width: 0; padding: 1.25rem 0.6875rem 0.5rem 2.75rem; border-radius: 0 0 1rem; background: radial-gradient(farthest-side at 100% 100%, rgb(0 0 0 / 0.6), rgb(0 0 0 / 0.46) 45%, rgb(0 0 0 / 0.18) 75%, transparent); text-shadow: 0 0 3px rgb(0 0 0 / 0.6); pointer-events: none; }
    :host(.sola) .a-la-vista ~ .final .hora { margin-top: 0; }
    /* El sticker, igual, con la hora debajo en su propia pastilla. */
    :host(:has(> .suelto)) { padding: 0; border-radius: 0; background: none; box-shadow: none; }
    :host(.problema:has(> .suelto)) { border-radius: 0.75rem; outline-offset: 0.25rem; }
    .suelto ~ .final .hora { height: 1.375rem; margin: 0.125rem 0 0; padding: 0 0.5rem; border-radius: var(--r-full); background: var(--chat-entrante); box-shadow: 0 1px 0.5px rgb(0 0 0 / 0.1); }
    :host(.saliente) .suelto ~ .final .hora { background: var(--chat-saliente); }
    .cv-texto { white-space: pre-wrap; overflow-wrap: anywhere; }
    .cv-texto a { color: var(--chat-enlace); text-decoration: underline color-mix(in srgb, currentColor 35%, transparent); text-underline-offset: 2px; }
    .cv-texto a:hover { text-decoration-color: currentColor; }
    .hora { float: right; display: inline-flex; align-items: center; gap: 0.25rem; height: 1rem; margin: 0.4rem 0 -0.25rem 0.75rem; color: var(--texto-sec); font-size: 0.6875rem; font-variant-numeric: tabular-nums; line-height: 1rem; }
    .importado { font-style: italic; }
    .entrega { display: inline-flex; align-items: center; gap: 0.25rem; }
    .entrega app-icono { width: 1.0625rem; height: 1.0625rem; }
    .entrega[data-entrega='leido'] { color: var(--chat-leido); }
    .entrega[data-entrega='no-salio'] { color: var(--chat-mal); font-weight: 650; }
    .entrega[data-entrega='sin-confirmar'] { color: var(--aviso-texto); font-weight: 650; }
    .botones { display: grid; margin: 0.45rem -0.6875rem -0.5rem; padding: 0; list-style: none; color: var(--chat-enlace); font-size: var(--fs-sm); font-weight: 500; text-align: center; }
    .botones li { padding: 0.45rem 0.75rem; border-top: 1px solid color-mix(in srgb, var(--texto) 10%, transparent); overflow-wrap: anywhere; }

    /* La flecha sale dentro de la burbuja al pasar el ratón; en el celular se mantiene pulsado el mensaje. */
    .opciones { position: absolute; top: 0; right: 0; display: grid; place-items: center end; width: 3.25rem; min-height: 1.75rem; padding: 0 0.375rem 0 0; border: 0; border-radius: inherit; background: linear-gradient(to right, transparent, var(--chat-entrante) 45%); color: var(--texto-sec); opacity: 0; pointer-events: none; }
    :host(.saliente) .opciones { background: linear-gradient(to right, transparent, var(--chat-saliente) 45%); }
    :host .a-la-vista ~ .opciones { background: linear-gradient(to left, rgb(0 0 0 / 0.55), transparent); color: #fff; }
    .opciones app-icono { width: 1.125rem; height: 1.125rem; transform: rotate(90deg); }
    .opciones:focus-visible, .opciones[aria-expanded='true'] { opacity: 1; pointer-events: auto; }
    @media (hover: hover) and (pointer: fine) { :host(:hover) .opciones { opacity: 1; pointer-events: auto; } }
    @media (pointer: coarse) {
      :host { -webkit-touch-callout: none; user-select: none; }
      /* Con el dedo no está: queda solo para el lector de pantalla. */
      .opciones { width: 1px; min-height: 1px; padding: 0; overflow: hidden; clip-path: inset(50%); }
    }
    @container chats (max-width: 700px) { :host { max-width: 82%; font-size: 1rem; } }
  `,
})
export class BurbujaChat {
  readonly mensaje = input.required<MensajeBandeja>();
  readonly conversacionId = input.required<string>();
  /** La primera de varias seguidas de quien habla: lleva la cola y, si no es del equipo, de quién es. */
  readonly primera = input(true);
  /** El texto que se copia; nulo si no tiene. */
  readonly copiable = input<string | null>(null);
  readonly menu = input<TemplateRef<unknown> | null>(null);

  protected readonly autor = computed(() => autorMensaje(this.mensaje()));
  protected readonly rotulado = computed(() => this.mensaje().direction === 'SALIENTE' && this.mensaje().source !== 'MANUAL');
  protected readonly bot = computed(() => this.autor() === 'Bot');
  protected readonly importado = computed(() => esImportado(this.mensaje()));
  protected readonly conArchivo = computed(() => medioDeMensaje(this.mensaje()) !== null);
  protected readonly leyenda = computed(() => leyendaDeMedio(this.mensaje()));
  protected readonly cuerpo = computed(() => cuerpoMensaje(this.mensaje()));
  protected readonly rotulo = computed(() => rotuloPlantilla(this.mensaje()));
  protected readonly opciones = computed(() => opcionesMensaje(this.mensaje()));
  protected readonly entrega = computed(() => estadoEntrega(this.mensaje()));
  protected readonly hora = computed(() => horaDeMensaje(this.mensaje().occurred_at));
  /** Con el archivo a la vista, debajo va solo su leyenda. */
  protected readonly partes = computed(() => partesDeTexto((this.conArchivo() ? this.leyenda() : this.cuerpo()) ?? ''));

  /** Solo la foto, el video o el sticker, sin nada que decir además: ni texto, ni autor, ni un problema al enviarlo. */
  protected readonly sola = computed(
    () => ['imagen', 'video', 'sticker'].includes(medioDeMensaje(this.mensaje())?.tipo ?? '')
      && !this.partes().length && !this.rotulo() && !this.opciones().length && !this.entrega()?.problema && !(this.rotulado() && this.primera()),
  );

  protected icono(e: EstadoEntrega) {
    return iconoDeEntrega(e);
  }
}
