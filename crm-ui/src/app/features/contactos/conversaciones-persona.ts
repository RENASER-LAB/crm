import { DatePipe } from '@angular/common';
import { Component, effect, inject, input, signal, untracked } from '@angular/core';
import { RouterLink } from '@angular/router';
import { errorLegible } from '../../core/eventos/gestion-eventos';
import {
  DecisionCalendario,
  RecorridoPersona,
  RecorridosApi,
  cierreLlano,
  etapaLlana,
  motivoCalendarioLlano,
} from '../../core/recorridos/recorridos-api';
import { Etiqueta } from '../../shared/ui/etiqueta';

/**
 * «Conversaciones por campaña» en la ficha (spec 012, historia 5): en qué punto está esta persona en cada campaña
 * por la que escribió, con palabras que no prometen de más (hacer clic en pagar no es haber pagado), si la
 * conversación sigue abierta y, si se cerró, por qué.
 */
@Component({
  selector: 'app-conversaciones-persona',
  imports: [Etiqueta, RouterLink],
  template: `
    <h2 id="t-conv-persona">Conversaciones por campaña</h2>
    @if (cargando()) {
      <p class="muted">Cargando las conversaciones…</p>
    } @else if (error(); as e) {
      <p class="muted">{{ e }} <button type="button" class="enlace" (click)="cargar()">Reintentar</button></p>
    } @else {
      @for (r of lista(); track r.campanaId) {
        <article class="conv" [attr.data-campana]="r.campanaId">
          <div class="fila">
            <b class="campana" [title]="r.campana">{{ r.campana }}</b>
            @if (r.abierto) { <app-etiqueta texto="Conversación abierta" tono="info" /> }
            @else { <app-etiqueta texto="Cerrada" tono="neutro" /> }
          </div>
          <p class="etapa">{{ etapa(r.estadoCanonico) }}</p>
          @if (!r.abierto && motivoCierre(r); as m) { <p class="muted peque">{{ m }}</p> }
          <p class="muted peque">Versión {{ r.version }}</p>
        </article>
      } @empty {
        <p class="muted">Todavía no habló con el bot por ninguna campaña.</p>
      }
    }
  `,
  styles: `
    :host { display: block; }
    h2 { margin: 0 0 var(--e-3); font-size: var(--fs-md); }
    .conv { padding: var(--e-2) 0; border-top: 1px solid var(--borde); }
    .conv:first-of-type { border-top: 0; padding-top: 0; }
    .fila { display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-2); }
    .campana { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; max-width: 100%; }
    .conv p { margin: var(--e-1) 0 0; }
    .etapa { font-weight: 600; }
    .peque { font-size: var(--fs-sm); }
  `,
})
export class ConversacionesPersona {
  private readonly api = inject(RecorridosApi);

  readonly contactoId = input.required<string>();

  protected readonly lista = signal<RecorridoPersona[]>([]);
  protected readonly cargando = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly etapa = etapaLlana;

  constructor() {
    effect(() => {
      this.contactoId();
      untracked(() => void this.cargar());
    });
  }

  protected motivoCierre(r: RecorridoPersona): string | null {
    return cierreLlano(r.motivoCierre);
  }

  async cargar(): Promise<void> {
    this.cargando.set(true);
    try {
      this.lista.set(await this.api.deContacto(this.contactoId()));
      this.error.set(null);
    } catch (e) {
      this.error.set(errorLegible(e, 'No se pudieron cargar las conversaciones.'));
    } finally {
      this.cargando.set(false);
    }
  }
}

/**
 * «Mensajes que no se enviaron» (spec 012, historia 6): lo que el calendario de contacto retuvo o dejó de mandar a
 * esta persona, con el motivo en llano. Si el bot no responde, la tarjeta lo dice sin tapar el resto de la ficha.
 */
@Component({
  selector: 'app-mensajes-no-enviados',
  imports: [DatePipe, RouterLink],
  template: `
    <h2 id="t-no-enviados">Mensajes que no se enviaron</h2>
    @if (cargando()) {
      <p class="muted">Cargando…</p>
    } @else if (error(); as e) {
      <p class="muted">{{ e }} <button type="button" class="enlace" (click)="cargar()">Reintentar</button></p>
    } @else {
      <ul>
        @for (d of lista(); track d.id ?? $index) {
          <li>
            <b>{{ d.decision === 'REPROGRAMADO' ? 'Se enviará más tarde' : 'No se envió' }}</b>
            <span class="muted peque"> · {{ clase(d) }}@if (d.en) { · {{ d.en | date: 'short' }} }</span>
            <p class="peque">{{ motivo(d) }}@if (d.decision === 'REPROGRAMADO' && d.retry_after) { Saldrá el {{ d.retry_after | date: 'short' }}. }</p>
          </li>
        } @empty {
          <li class="muted">No hay mensajes retenidos: todo lo que se quiso mandar salió.</li>
        }
      </ul>
      <a class="peque" routerLink="/ajustes">Ver el calendario de contacto</a>
    }
  `,
  styles: `
    :host { display: block; }
    h2 { margin: 0 0 var(--e-3); font-size: var(--fs-md); }
    ul { list-style: none; margin: 0 0 var(--e-2); padding: 0; display: grid; gap: var(--e-2); }
    li p { margin: var(--e-1) 0 0; }
    .peque { font-size: var(--fs-sm); }
  `,
})
export class MensajesNoEnviados {
  private readonly api = inject(RecorridosApi);

  readonly contactoId = input.required<string>();

  protected readonly lista = signal<DecisionCalendario[]>([]);
  protected readonly cargando = signal(false);
  protected readonly error = signal<string | null>(null);

  constructor() {
    effect(() => {
      this.contactoId();
      untracked(() => void this.cargar());
    });
  }

  protected clase(d: DecisionCalendario): string {
    return d.clase === 'TRANSACCIONAL' ? 'Aviso del evento' : 'Invitación';
  }

  protected motivo(d: DecisionCalendario): string {
    return motivoCalendarioLlano(d.motivo);
  }

  async cargar(): Promise<void> {
    this.cargando.set(true);
    try {
      const p = await this.api.decisiones(this.contactoId());
      this.lista.set(p.items.filter((d) => d.decision !== 'PERMITIDO'));
      this.error.set(null);
    } catch (e) {
      this.error.set(errorLegible(e, 'No se pudo cargar lo que el calendario retuvo.'));
    } finally {
      this.cargando.set(false);
    }
  }
}
