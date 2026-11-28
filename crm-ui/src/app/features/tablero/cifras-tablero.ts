import { Component, computed, input } from '@angular/core';
import { FilaTablero, textoCostoPorVenta } from '../../core/tablero/tablero-api';
import { miles, porcentaje } from '../../shared/numeros';

/** Las nueve cifras de una campaña o de un anuncio (spec 043, FR-28), en una cuadrícula que se parte sola: sin tabla ancha en el celular. */
@Component({
  selector: 'app-cifras-tablero',
  template: `
    <dl>
      <div data-cifra="leads"><dt>Leads</dt><dd>{{ n(f().leads) }}</dd></div>
      <div data-cifra="respuesta"><dt>Respuesta</dt><dd>{{ n(f().respuesta) }} <small>{{ pct(f().respuestaPct) }}</small></dd></div>
      <div data-cifra="calientes"><dt>Calientes</dt><dd>{{ n(f().calientes) }}</dd></div>
      <div data-cifra="vip"><dt>VIP</dt><dd>{{ n(f().vip) }}</dd></div>
      <div data-cifra="confirmados"><dt>Confirmados</dt><dd>{{ n(f().confirmados) }}</dd></div>
      <div data-cifra="asistentes"><dt>Asistentes</dt><dd>{{ n(f().asistentes) }}</dd></div>
      <div data-cifra="citas"><dt>Citas</dt><dd>{{ n(f().citas) }}</dd></div>
      <div data-cifra="ventas"><dt>Ventas</dt><dd>{{ n(f().ventas) }}</dd></div>
      <div data-cifra="costo" [class.falta]="falta()"><dt>Costo por venta</dt><dd>{{ costo() }}</dd></div>
    </dl>
  `,
  styles: `
    dl { display: grid; grid-template-columns: repeat(auto-fill, minmax(6.5rem, 1fr)); gap: var(--e-2); margin: 0; }
    div { min-width: 0; }
    dt { font-size: var(--fs-xs); color: var(--texto-sec); }
    dd { margin: 0; font-weight: 600; font-variant-numeric: tabular-nums; overflow-wrap: anywhere; }
    small { font-weight: 400; color: var(--texto-sec); }
    .falta dd { font-weight: 400; color: var(--texto-sec); }
  `,
})
export class CifrasTablero {
  readonly f = input.required<FilaTablero>();
  protected readonly n = miles;
  protected readonly pct = (v: number | null) => (v === null ? '' : porcentaje(Math.round(v)));
  protected readonly costo = computed(() => textoCostoPorVenta(this.f().gasto, this.f().ventas));
  protected readonly falta = computed(() => this.costo().startsWith('sin'));
}
