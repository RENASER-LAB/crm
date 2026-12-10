import { Component, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { Scorecard, ScorecardApi, tramoDelPuntaje } from '../../core/conversaciones/scorecard-api';
import { Etiqueta } from '../../shared/ui/etiqueta';

/**
 * Puntaje del coach de una conversación (spec 043, FR-08): una etiqueta con el número y su tramo en palabras. En el detalle
 * (`detalle`) despliega los criterios, el momento clave y las mejoras. Si el CRM falla no muestra nada: no debe estorbar.
 */
@Component({
  selector: 'app-scorecard-chip',
  imports: [Etiqueta],
  template: `
    @if (datos(); as d) {
      @if (compacto() && d.total === null) {
        <!-- En la lista, lo que no tiene puntaje no se anuncia: sería ruido en cada fila. -->
      } @else if (d.estado === 'COACH_APAGADO') {
        <app-etiqueta texto="Coach apagado" tono="neutro" />
      } @else if (d.estado === 'SIN_CALIFICAR' || d.total === null) {
        <app-etiqueta texto="Sin calificar" tono="neutro" />
      } @else {
        @let t = tramo()!;
        <span data-puntaje>
          <app-etiqueta [texto]="d.total + ' · ' + t.texto" [tono]="t.tono" />
        </span>
        @if (d.veto) { <app-etiqueta texto="Veto" tono="mal" /> }
        @if (detalle()) {
          <div class="detalle">
            <ul data-criterios aria-label="Criterios del puntaje">
              @for (c of d.criterios; track c.clave) {
                <li data-criterio [class.bajo]="c.puntos < c.max">
                  <span>{{ c.etiqueta }}</span>
                  <b class="num">{{ c.puntos }} / {{ c.max }}</b>
                  @if (c.nota) { <small class="muted">{{ c.nota }}</small> }
                </li>
              }
            </ul>
            @if (d.momentoClave) { <p><b>Momento clave:</b> {{ d.momentoClave }}</p> }
            @if (d.mejoras.length) {
              <p><b>Para mejorar</b></p>
              <ul class="mejoras">@for (m of d.mejoras; track m) { <li>{{ m }}</li> }</ul>
            }
          </div>
        }
      }
    }
  `,
  styles: `
    :host { display: inline-flex; flex-wrap: wrap; gap: 0.25rem; align-items: center; max-width: 100%; }
    :host([data-detalle]) { display: flex; flex-direction: column; align-items: stretch; }
    .detalle { display: grid; gap: var(--e-2); font-size: var(--fs-sm); }
    ul { list-style: none; margin: 0; padding: 0; display: grid; gap: 0.15rem; }
    li[data-criterio] { display: grid; grid-template-columns: 1fr auto; gap: 0 var(--e-2); }
    li[data-criterio] small { grid-column: 1 / -1; }
    li.bajo b { color: var(--aviso-texto); }
    .mejoras { list-style: disc; padding-left: 1.2rem; }
    p { margin: 0; }
  `,
  host: { '[attr.data-detalle]': 'detalle() ? "" : null' },
})
export class ScorecardChip {
  private readonly api = inject(ScorecardApi);

  readonly conversacionId = input.required<string>();
  readonly detalle = input(false);
  /** En la lista: solo se muestra si hay puntaje. */
  readonly compacto = input(false);

  protected readonly datos = signal<Scorecard | null>(null);
  protected readonly tramo = computed(() => {
    const t = this.datos()?.total;
    return t == null ? null : tramoDelPuntaje(t);
  });

  constructor() {
    effect(() => {
      const id = this.conversacionId();
      untracked(() => {
        this.datos.set(null);
        this.api.deConversacion(id).then((d) => { if (id === this.conversacionId()) this.datos.set(d); }, () => undefined);
      });
    });
  }
}
