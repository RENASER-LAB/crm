import { Component, inject, resource } from '@angular/core';
import { ExperimentosApi, textoDelVeredicto } from '../../core/experimentos/experimentos-api';
import { porcentaje } from '../../shared/numeros';
import { Etiqueta } from '../../shared/ui/etiqueta';
import { EstadoVacio } from '../../shared/ui/estado-vacio';

/**
 * `/experimentos`: las pruebas A/B de los pasos de texto (spec 043, FR-15). Por variante: envíos, medidos (los que ya cumplieron
 * 48 h), cuántos avanzaron de etapa y la tasa. La ganadora solo sale con el mínimo de envíos y una diferencia clara; antes, «faltan N».
 */
@Component({
  selector: 'app-experimentos-page',
  imports: [Etiqueta, EstadoVacio],
  template: `
    <header class="page-head"><h1>Pruebas A/B</h1><p class="muted">Avanzó = pasó a una etapa más avanzada a las 48 h del envío.</p></header>
    @if (lista.error() && !lista.hasValue()) {
      <div class="card fila"><p role="alert">No pudimos cargar las pruebas.</p><button type="button" (click)="lista.reload()">Reintentar</button></div>
    } @else if (!lista.hasValue()) {
      <p class="card vacio" role="status">Cargando las pruebas…</p>
    } @else {
      @for (e of lista.value(); track e.id) {
        <section class="card prueba" [attr.data-experimento]="e.id">
          <h2>{{ e.nombre }} @if (e.paso) { <small class="muted">· {{ e.paso }}</small> }</h2>
          <p data-veredicto [class.ok]="e.veredicto.estado === 'GANADORA'">{{ veredicto(e.veredicto) }}</p>
          <div class="tabla-ancha">
            <table>
              <thead><tr><th>Variante</th><th class="n">Envíos</th><th class="n">Medidos</th><th class="n">Avanzaron</th><th class="n">Tasa</th></tr></thead>
              <tbody>
                @for (v of e.variantes; track v.clave) {
                  <tr [attr.data-variante]="v.clave">
                    <td>
                      <b>{{ v.clave }}</b>
                      @if (v.clave === e.veredicto.ganadora) { <app-etiqueta texto="Ganadora" tono="ok" /> }
                      <small class="muted texto">{{ v.texto }}</small>
                    </td>
                    <td class="n">{{ v.envios }}</td><td class="n">{{ v.medidos }}</td><td class="n">{{ v.avanzaron }}</td>
                    <td class="n">{{ v.tasa === null ? '—' : pct(v.tasa) }}</td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
        </section>
      } @empty {
        <app-estado-vacio titulo="Todavía no hay pruebas A/B" texto="Marca un paso de texto de un flujo o recorrido con dos redacciones y aquí verás cuál avanza más gente." />
      }
    }
  `,
  styles: `
    :host { display: grid; gap: var(--e-3); }
    .prueba { display: grid; gap: var(--e-2); padding: var(--e-4); }
    h1, h2, p { margin: 0; }
    h2 { font-size: 1.05rem; }
    .ok { color: var(--ok-texto); font-weight: 600; }
    .fila { display: flex; gap: var(--e-2); align-items: center; padding: var(--e-4); }
    .tabla-ancha { overflow-x: auto; }
    table { width: 100%; border-collapse: collapse; }
    th, td { padding: var(--e-2); border-top: 1px solid var(--borde); text-align: left; vertical-align: top; }
    thead th { border-top: 0; font-size: var(--fs-xs); color: var(--texto-sec); }
    .n { text-align: right; font-variant-numeric: tabular-nums; white-space: nowrap; }
    .texto { display: block; max-width: 38ch; overflow-wrap: anywhere; }
  `,
})
export class ExperimentosPage {
  private readonly api = inject(ExperimentosApi);
  protected readonly lista = resource({ loader: () => this.api.listar() });
  protected readonly veredicto = textoDelVeredicto;
  protected readonly pct = porcentaje;
}
