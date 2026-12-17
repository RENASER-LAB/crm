import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import type { MensajeBandeja } from '../../core/conversaciones/bandeja-api';
import { Icono, NombreIcono } from '../../shared/icono';
import { Etiqueta } from '../../shared/ui/etiqueta';
import { MedioMensaje } from './medio-mensaje';
import {
  EstadoEntrega,
  autorMensaje,
  cuerpoMensaje,
  esEco,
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
 * Un mensaje del chat. Lo que manda el equipo no lleva autor, como lo propio en WhatsApp; lo del bot, una campaña o el celular
 * del dueño sí, para no confundirlo. Para quien usa lector de pantalla se dice siempre quién habla.
 */
@Component({
  selector: 'app-burbuja-chat',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Icono, Etiqueta, MedioMensaje],
  host: { class: 'cv-burbuja', '[class.saliente]': "mensaje().direction === 'SALIENTE'", '[class.problema]': 'entrega()?.problema' },
  template: `
    @let m = mensaje();
    @if (rotulado()) {
      <span class="autor">@if (bot()) { <app-icono nombre="bot" /> }{{ autor() }}@if (eco()) { <app-etiqueta class="eco" texto="desde el celular" tono="info" /> }</span>
    } @else {
      <span class="sr-only">{{ autor() }}:</span>
    }
    <app-medio-mensaje [conversacionId]="conversacionId()" [mensaje]="m" [leyenda]="leyenda()" />
    @if (rotulo(); as r) { <app-etiqueta class="plantilla" [texto]="r" tono="info" /> }
    @if (conArchivo()) { <span class="sr-only">{{ cuerpo() }}</span> }
    <div class="final">
    @if (partes().length) {
      <p class="cv-texto">@for (p of partes(); track $index) {@switch (p.tipo) {@case ('enlace') {<a [href]="p.texto" target="_blank" rel="noopener noreferrer">{{ p.texto }}</a>}@case ('negrita') {<b>{{ p.texto }}</b>}@case ('cursiva') {<i>{{ p.texto }}</i>}@default {{{ p.texto }}}}}</p>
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
  `,
  styles: `
    :host {
      display: block; max-width: 31.25rem; min-width: 5.75rem; padding: 0.5rem 0.75rem 0.4rem; border-radius: 0.875rem 0.875rem 0.875rem 0.25rem;
      background: var(--chat-entrante); box-shadow: 0 1px 1px rgb(15 27 61 / 0.12); font-size: var(--fs-base); line-height: 1.4;
    }
    :host(.saliente) { border-radius: 0.875rem 0.875rem 0.25rem 0.875rem; background: var(--chat-saliente); }
    :host(.problema) { outline: 1px solid var(--mal-texto); }
    .autor { display: flex; align-items: center; gap: 0.35rem; margin-bottom: 0.15rem; font-size: var(--fs-xs); font-weight: 600; color: var(--acento-texto); }
    .autor app-icono { width: 1rem; height: 1rem; }
    /* La hora va al lado si el mensaje cabe en una línea; si no, debajo. */
    .final { display: flex; flex-wrap: wrap; align-items: flex-end; justify-content: flex-end; column-gap: 0.75rem; }
    .cv-texto { flex: 1 1 auto; min-width: 0; margin: 0; white-space: pre-wrap; overflow-wrap: anywhere; }
    .cv-texto a { color: var(--acento-texto); text-decoration: underline; }
    .plantilla { display: flex; width: fit-content; margin: 0.15rem 0; }
    .botones { display: grid; gap: 1px; margin: 0.35rem 0 0; padding: 0; list-style: none; text-align: center; font-size: var(--fs-sm); font-weight: 550; color: var(--acento-texto); }
    .botones li { padding: 0.35rem 0.5rem; border-top: 1px solid color-mix(in srgb, var(--texto) 12%, transparent); }
    .hora { display: inline-flex; align-items: center; gap: 0.35rem; font-size: var(--fs-xs); color: var(--texto-sec); font-variant-numeric: tabular-nums; }
    .importado { font-style: italic; }
    .entrega { display: inline-flex; align-items: center; gap: 0.25rem; }
    .entrega app-icono { width: 1.1rem; height: 1.1rem; }
    .entrega[data-entrega='leido'] { color: var(--chat-leido); }
    .entrega[data-entrega='no-salio'] { color: var(--mal-texto); font-weight: 650; }
    .entrega[data-entrega='sin-confirmar'] { color: var(--aviso-texto); font-weight: 650; }
    @container chats (max-width: 700px) { :host { max-width: 17rem; } }
  `,
})
export class BurbujaChat {
  readonly mensaje = input.required<MensajeBandeja>();
  readonly conversacionId = input.required<string>();

  protected readonly autor = computed(() => autorMensaje(this.mensaje()));
  protected readonly rotulado = computed(() => this.mensaje().direction === 'SALIENTE' && this.mensaje().source !== 'MANUAL');
  protected readonly bot = computed(() => this.autor() === 'Bot');
  protected readonly eco = computed(() => esEco(this.mensaje()));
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

  protected icono(e: EstadoEntrega) {
    return iconoDeEntrega(e);
  }
}
