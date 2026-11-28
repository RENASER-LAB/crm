import { DatePipe } from '@angular/common';
import { Component, input } from '@angular/core';
import { CalificacionLead } from '../../core/agente/agente-modelos';
import { etiquetaTemperatura } from '../../core/interesados/interesados';
import { Etiqueta, TonoEtiqueta } from '../../shared/ui/etiqueta';

const TONO: Record<string, TonoEtiqueta> = { FRIO: 'info', TIBIO: 'aviso', CALIENTE: 'mal' };

/** «Calificación» en la ficha (spec 041, R14): lo que el agente (o el equipo) anotó del interés de la persona, una fila por marca. */
@Component({
  selector: 'app-calificacion-persona',
  imports: [DatePipe, Etiqueta],
  template: `
    <h2 id="t-calificacion">Calificación</h2>
    <ul class="lista" aria-label="Calificación por marca">
      @for (c of calificaciones(); track c.marcaId) {
        <li [attr.data-calificacion]="c.marcaId">
          <div class="cabeza">
            <b>{{ c.marca }}</b>
            @if (c.temperatura; as t) { <app-etiqueta [texto]="temperatura(t)" [tono]="tono(t)" /> }
            <span class="muted peque">{{ c.origen === 'AGENTE' ? 'Lo anotó el agente' : 'Lo anotó el equipo' }} · {{ c.actualizadaEn | date: 'short' }}</span>
          </div>
          @if (c.negocio) { <p><span class="muted">Negocio:</span> {{ c.negocio }}</p> }
          @if (c.dolor) { <p><span class="muted">Lo que le duele:</span> {{ c.dolor }}</p> }
          @if (c.notas) { <p><span class="muted">Notas:</span> {{ c.notas }}</p> }
        </li>
      }
    </ul>
  `,
  styles: `
    :host { display: block; }
    h2 { margin: 0 0 var(--e-2); font-size: var(--fs-md); }
    .lista { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--e-3); }
    .cabeza { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; }
    p { margin: 0.2rem 0 0; overflow-wrap: anywhere; }
    .peque { font-size: var(--fs-sm); }
  `,
})
export class CalificacionPersona {
  readonly calificaciones = input.required<CalificacionLead[]>();
  protected readonly temperatura = etiquetaTemperatura;
  protected tono(t: string): TonoEtiqueta {
    return TONO[t] ?? 'neutro';
  }
}
