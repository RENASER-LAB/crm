import { Component, effect, inject, input, signal } from '@angular/core';
import { CampanasApi, Embudo, EmbudoCampana } from '../../core/campanas/campanas-api';
import { errorLegible } from '../../core/eventos/gestion-eventos';

/** Los cuatro pasos del embudo, en orden. Como el CRM no sirve la landing, no hay «visitas». */
export const PASOS: readonly { clave: keyof Embudo; etiqueta: string }[] = [
  { clave: 'registros', etiqueta: 'Registros' },
  { clave: 'pidioEntrada', etiqueta: 'Pidió la entrada' },
  { clave: 'confirmados', etiqueta: 'Confirmados' },
  { clave: 'asistieron', etiqueta: 'Asistieron' },
];

/** 12 de 40 → «30 %». Sin base, nada. */
export function tasa(parte: number, base: number): string {
  return base > 0 ? `${Math.round((parte / base) * 100)} %` : '';
}

/**
 * El embudo de una campaña (FR-020): registros → pidió la entrada → confirmados → asistieron, en
 * total y por variante, y lo que trajo el bot (entradas a la ruta e inscritos por chat). Sirve para
 * saber qué landing trae gente que de verdad asiste.
 */
@Component({
  selector: 'app-embudo-campana',
  template: `
    <div class="cabecera">
      <h3>Resultados</h3>
      <button type="button" class="enlace" (click)="cargar()" [disabled]="cargando()">Actualizar</button>
    </div>
    @if (error()) {
      <p class="caja mal">{{ error() }}</p>
    } @else if (embudo(); as e) {
      @if (e.total.registros === 0 && !(e.bot?.entradas)) {
        <p class="ayuda">Todavía no hay registros de esta campaña.</p>
      } @else {
        <ol class="pasos" aria-label="Embudo total">
          @for (p of pasos; track p.clave) {
            <li>
              <span class="num cifra">{{ e.total[p.clave] }}</span>
              <span class="etiqueta">{{ p.etiqueta }}</span>
              <span class="barra"><span [style.width.%]="ancho(e.total[p.clave], e.total.registros)"></span></span>
              <small class="muted">{{ $first ? '' : tasa(e.total[p.clave], e.total.registros) }}</small>
            </li>
          }
        </ol>
        @if (e.porVariante.length > 1) {
          <div class="tabla">
            <table>
              <thead><tr><th>Variante</th>@for (p of pasos; track p.clave) { <th class="num">{{ p.etiqueta }}</th> }</tr></thead>
              <tbody>
                @for (v of e.porVariante; track v.varianteId) {
                  <tr><td>{{ v.nombre }}</td>@for (p of pasos; track p.clave) { <td class="num">{{ v[p.clave] }}</td> }</tr>
                }
              </tbody>
            </table>
          </div>
        }
        @if (e.bot; as b) {
          <p class="ayuda">Bot: {{ b.entradas }} entraron por el enlace de WhatsApp · {{ b.inscritosPorChat }} se inscribieron en el chat.</p>
        }
      }
    } @else {
      <p class="ayuda">Cargando…</p>
    }
  `,
  styleUrl: './campanas.css',
  styles: `
    :host { display: flex; flex-direction: column; gap: var(--e-2); }
    .pasos { list-style: none; margin: 0; padding: 0; display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 8rem), 1fr)); gap: var(--e-3); }
    .pasos li { display: flex; flex-direction: column; gap: 0.15rem; }
    .cifra { font-size: 1.35rem; font-weight: 650; }
    .barra { display: block; height: 0.35rem; border-radius: var(--r-full); background: var(--c-100); overflow: hidden; }
    .barra span { display: block; height: 100%; background: var(--tinta); }
    table { width: 100%; font-size: 0.875rem; border-collapse: collapse; }
    th, td { padding: var(--e-1) var(--e-2); text-align: left; border-bottom: 1px solid var(--borde); }
    th.num, td.num { text-align: right; }
  `,
})
export class EmbudoCampanaVista {
  private readonly api = inject(CampanasApi);

  readonly campanaId = input.required<string>();

  protected readonly pasos = PASOS;
  protected readonly tasa = tasa;
  protected readonly embudo = signal<EmbudoCampana | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly cargando = signal(false);

  constructor() {
    effect(() => {
      this.campanaId();
      void this.cargar();
    });
  }

  protected ancho(valor: number, base: number): number {
    return base > 0 ? Math.min(100, (valor / base) * 100) : 0;
  }

  protected async cargar(): Promise<void> {
    const id = this.campanaId();
    this.cargando.set(true);
    this.error.set(null);
    try {
      const e = await this.api.embudo(id);
      if (id === this.campanaId()) this.embudo.set(e);
    } catch (e) {
      this.error.set(errorLegible(e, 'No se pudieron cargar los resultados.'));
    } finally {
      this.cargando.set(false);
    }
  }
}
