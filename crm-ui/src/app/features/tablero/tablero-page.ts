import { Component, computed, inject, resource, signal } from '@angular/core';
import { hoyEnLima, rangoUltimos } from '../../core/kpis/kpis';
import { MarcasApi } from '../../core/marcas/marcas';
import { TableroApi } from '../../core/tablero/tablero-api';
import { EstadoVacio } from '../../shared/ui/estado-vacio';
import { CifrasTablero } from './cifras-tablero';
import { GastoForm } from './gasto-form';

export const RANGOS: readonly number[] = [7, 30, 90];

/** Qué cuenta cada cifra (spec 043, Q-D1 a Q-D3 y A-06): a la vista, para que nadie tenga que adivinar. */
export const DEFINICIONES: readonly { clave: string; texto: string }[] = [
  { clave: 'Lead', texto: 'persona distinta que llegó por la campaña o el anuncio: escribió con el enlace o se registró en la landing.' },
  { clave: 'Respuesta', texto: 'leads que contestaron al menos una vez, y su porcentaje.' },
  { clave: 'Calientes', texto: 'leads con temperatura caliente.' },
  { clave: 'VIP', texto: 'quienes pagaron la entrada de pago.' },
  { clave: 'Confirmados / Asistentes / Citas', texto: 'confirmados en el evento, con escaneo en la puerta, y con cita agendada o realizada.' },
  { clave: 'Venta', texto: 'persona con una orden pagada o en etapa Cliente, contada una sola vez; los ingresos son los de las órdenes pagadas.' },
  { clave: 'Costo por venta', texto: 'gasto cargado entre ventas. Sin gasto o sin ventas, no se calcula.' },
];

/**
 * `/tablero`: por campaña y por anuncio, las nueve cifras de un rango (spec 043, FR-28, FR-30 y FR-31). Anuncio = cada variante
 * de la campaña. El gasto se carga a mano, en soles.
 */
@Component({
  selector: 'app-tablero-page',
  imports: [CifrasTablero, GastoForm, EstadoVacio],
  template: `
    <header class="page-head"><h1>Tablero de campañas</h1></header>
    <div class="filtros card">
      @if (marcas.hasValue() && marcas.value().length > 1) {
        <label>Marca
          <select name="marca" [value]="marcaId()" (change)="elegida.set($any($event.target).value)">
            @for (m of marcas.value(); track m.id) { <option [value]="m.id">{{ m.nombre }}</option> }
          </select>
        </label>
      }
      <div class="rapidos" role="group" aria-label="Rango rápido">
        @for (d of rangos; track d) { <button type="button" [attr.aria-pressed]="dias() === d" (click)="elegir(d)">{{ d }} días</button> }
      </div>
      <label>Desde <input type="date" name="desde" [value]="desde()" (change)="fijar('desde', $any($event.target).value)" /></label>
      <label>Hasta <input type="date" name="hasta" [value]="hasta()" (change)="fijar('hasta', $any($event.target).value)" /></label>
    </div>

    @if (tablero.error() && !tablero.hasValue()) {
      <div class="card fila"><p role="alert">No pudimos cargar el tablero.</p><button type="button" (click)="tablero.reload()">Reintentar</button></div>
    } @else if (!tablero.hasValue()) {
      <p class="card vacio" role="status">Cargando el tablero…</p>
    } @else {
      @for (c of tablero.value().campanas; track c.id) {
        <section class="card campana" [attr.data-campana]="c.id">
          <h2>{{ c.nombre }}</h2>
          <app-cifras-tablero [f]="c" />
          @if (c.anuncios?.length) {
            <details>
              <summary>{{ c.anuncios!.length }} anuncios</summary>
              @for (a of c.anuncios; track a.id) {
                <div class="anuncio" data-anuncio>
                  <p><b>{{ a.nombre }}</b> @if (a.codigo) { <small class="muted">({{ '(c:' + a.codigo + ')' }})</small> }</p>
                  <app-cifras-tablero [f]="a" />
                </div>
              }
            </details>
          }
        </section>
      } @empty {
        <app-estado-vacio titulo="Todavía no hay campañas" texto="Cuando una campaña de esta marca tenga leads en el rango, aparece aquí con sus cifras." />
      }
      @if (tablero.value().campanas.length) {
        <section class="card gasto"><h2>Gasto</h2><app-gasto-form [campanas]="tablero.value().campanas" (guardado)="tablero.reload()" /></section>
      }
    }

    <details class="card definiciones" data-definiciones open>
      <summary>Qué cuenta cada cifra</summary>
      <dl>@for (d of definiciones; track d.clave) { <dt>{{ d.clave }}</dt><dd>{{ d.texto }}</dd> }</dl>
    </details>
  `,
  styles: `
    :host { display: grid; gap: var(--e-3); min-width: 0; }
    h1, h2, p { margin: 0; }
    h2 { font-size: 1.05rem; }
    .filtros { display: flex; flex-wrap: wrap; gap: var(--e-3); align-items: end; padding: var(--e-3); }
    label { display: grid; gap: 0.2rem; font-size: var(--fs-sm); }
    .rapidos { display: flex; gap: var(--e-1, 0.25rem); }
    .campana, .gasto, .fila { display: grid; gap: var(--e-3); padding: var(--e-4); }
    .fila { display: flex; align-items: center; }
    .anuncio { display: grid; gap: var(--e-2); padding: var(--e-3) 0; border-top: 1px solid var(--borde); }
    summary { cursor: pointer; font-weight: 550; }
    .definiciones { padding: var(--e-3); font-size: var(--fs-sm); }
    .definiciones dl { margin: var(--e-2) 0 0; display: grid; gap: 0.15rem; }
    .definiciones dt { font-weight: 600; }
    .definiciones dd { margin: 0 0 var(--e-1, 0.25rem); color: var(--texto-sec); }
  `,
})
export class TableroPage {
  private readonly api = inject(TableroApi);
  private readonly apiMarcas = inject(MarcasApi);

  protected readonly rangos = RANGOS;
  protected readonly definiciones = DEFINICIONES;
  protected readonly dias = signal<number | null>(30);
  protected readonly desde = signal(rangoUltimos(30).desde);
  protected readonly hasta = signal(hoyEnLima());
  protected readonly elegida = signal<string | null>(null);

  protected readonly marcas = resource({ loader: async () => (await this.apiMarcas.listar()).filter((m) => !m.archivada) });
  protected readonly marcaId = computed(() => this.elegida() ?? this.marcas.value()?.[0]?.id ?? '');

  protected readonly tablero = resource({
    params: () => (this.marcaId() ? { marcaId: this.marcaId(), desde: this.desde(), hasta: this.hasta() } : undefined),
    loader: ({ params }) => this.api.leer(params),
  });

  protected elegir(dias: number): void {
    const r = rangoUltimos(dias);
    this.dias.set(dias);
    this.desde.set(r.desde);
    this.hasta.set(r.hasta);
  }

  protected fijar(campo: 'desde' | 'hasta', valor: string): void {
    if (!valor) return;
    this.dias.set(null);
    (campo === 'desde' ? this.desde : this.hasta).set(valor);
  }
}
