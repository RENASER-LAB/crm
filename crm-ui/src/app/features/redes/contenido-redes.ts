import { ChangeDetectionStrategy, Component, computed, input, output } from '@angular/core';
import { fechaLima } from '../../core/redes/formato';
import { Publicacion, ResumenCuenta, TipoPublicacion } from '../../core/redes/redes-api';
import { miles } from '../../shared/numeros';

/** El nombre de cada formato, como en Instagram. */
export const TIPOS: Record<TipoPublicacion, string> = {
  REEL: 'Reel',
  CARRUSEL: 'Carrusel',
  VIDEO: 'Video',
  POST: 'Post',
};

/** Las publicaciones por alcance, de mayor a menor; las que no lo tienen, al final (`renderMedia`). */
export function porAlcance(publicaciones: readonly Publicacion[]): Publicacion[] {
  return [...publicaciones].sort((a, b) => (b.alcance ?? -1) - (a.alcance ?? -1));
}

/** El `id` estable del botón de una fila: la página le devuelve el foco al cerrar la ficha. */
export function idFila(publicacionId: string): string {
  return `ficha-fila-${publicacionId}`;
}

/** Si se publicó dentro del periodo que se mira. */
export function dentroDelPeriodo(p: Publicacion, desde: string): boolean {
  return !!p.publicadaEn && p.publicadaEn >= desde;
}

/**
 * La pestaña Contenido (specs/006, historia 2; FR-011 y FR-015): las últimas 25 publicaciones de la
 * cuenta, por alcance, con sus métricas y la marca de las que salieron dentro del periodo. El texto de
 * cada una viene de Instagram y se pinta como texto: Angular escapa la interpolación, así que un `<b>` se
 * ve tal cual y nunca se ejecuta.
 *
 * Tocar una fila abre su ficha (specs/008, FR-001; sustituye a la 006, historia 2, escenario 3): el
 * texto es un botón con `id` estable que emite `abrir`, y la elegida lleva `aria-current`. El enlace a
 * Instagram está dentro de la ficha. Elegir otra fila solo cambia atributos: la lista no se vuelve a
 * pintar ni pierde el desplazamiento (SC-004).
 */
@Component({
  selector: 'app-contenido-redes',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="card panel" aria-labelledby="t-contenido">
      <h2 id="t-contenido">Contenido por alcance</h2>
      <p class="sub">
        Últimas {{ filas().length }} publicaciones, de más a menos cuentas alcanzadas.
        <span class="punto" aria-hidden="true">●</span> publicada dentro del periodo.
      </p>
      @if (filas().length) {
        <div class="tabla">
          <table>
            <caption class="sr-only">
              Publicaciones de la cuenta, ordenadas por alcance
            </caption>
            <thead>
              <tr>
                <th scope="col">Publicación</th>
                <th scope="col">Formato</th>
                <th scope="col">Fecha</th>
                <th scope="col" class="n">Alcance</th>
                <th scope="col" class="n">Vistas</th>
                <th scope="col" class="n">Guardados</th>
                <th scope="col" class="n">Compartidos</th>
                <th scope="col" class="n">Interacciones</th>
                <th scope="col" class="n">Vis. media</th>
              </tr>
            </thead>
            <tbody>
              @for (p of filas(); track p.id) {
                <tr [class.elegida]="p.id === elegida()" (click)="abrir.emit(p)">
                  <td class="texto">
                    <button
                      type="button"
                      class="abrir"
                      [id]="idFila(p.id)"
                      [attr.aria-label]="(p.texto || '(sin texto)') + ' (abre su ficha)'"
                      [attr.aria-current]="p.id === elegida() ? 'true' : null"
                    >
                      {{ p.texto || '(sin texto)' }}
                    </button>
                    @if (dentro(p)) {
                      <span class="punto" aria-hidden="true">{{ ' ' }}●</span>
                      <span class="sr-only">{{ ' ' }}(dentro del periodo)</span>
                    }
                  </td>
                  <td>
                    <span class="formato">{{ tipo(p.tipo) }}</span>
                  </td>
                  <td class="fecha">{{ fecha(p.publicadaEn) }}</td>
                  <td class="n num">{{ miles(p.alcance) }}</td>
                  <td class="n num">{{ miles(p.visualizaciones) }}</td>
                  <td class="n num">{{ miles(p.guardados) }}</td>
                  <td class="n num">{{ miles(p.compartidos) }}</td>
                  <td class="n num">{{ miles(p.interacciones) }}</td>
                  <td class="n num">
                    {{ p.segundosMedios != null ? p.segundosMedios + ' s' : '—' }}
                  </td>
                </tr>
              }
            </tbody>
          </table>
        </div>
      } @else {
        <p class="vacio">Esta cuenta no tiene publicaciones que enseñar.</p>
      }
    </section>
  `,
  styles: `
    :host {
      display: block;
    }
    .panel {
      padding: var(--e-4) var(--e-5);
    }
    .panel h2 {
      margin: 0;
      font-size: var(--fs-md);
    }
    .sub {
      margin: var(--e-1) 0 var(--e-3);
      font-size: var(--fs-sm);
      color: var(--texto-sec);
    }
    .tabla table {
      min-width: 56rem;
      font-size: var(--fs-sm);
    }
    .n {
      text-align: right;
    }
    .texto {
      max-width: 26rem;
    }
    .fecha {
      white-space: nowrap;
    }
    tbody tr {
      cursor: pointer;
    }
    /* La fila de la ficha abierta: fondo y una raya del acento, no solo el color. */
    tbody tr.elegida td {
      background: var(--acento-suave);
    }
    tbody tr.elegida td:first-child {
      box-shadow: inset 3px 0 0 var(--acento);
    }
    .abrir {
      display: inline-block;
      max-width: 100%;
      min-height: 2.5rem;
      padding: var(--e-1) 0;
      border: 0;
      background: none;
      color: var(--texto);
      font: inherit;
      font-weight: 550;
      text-align: left;
      text-underline-offset: 3px;
      overflow-wrap: anywhere;
    }
    .abrir:hover:not(:disabled) {
      background: none;
      text-decoration: underline;
    }
    .abrir[aria-current='true'] {
      text-decoration: underline;
      text-decoration-thickness: 2px;
    }
    @media (pointer: coarse) {
      .abrir {
        min-height: 2.75rem;
      }
    }
    .punto {
      color: var(--acento-texto);
      font-size: var(--fs-xs);
    }
    .formato {
      display: inline-block;
      padding: 0.1rem 0.5rem;
      border-radius: var(--r-sm);
      background: var(--acento-suave);
      color: var(--acento-texto);
      font-size: var(--fs-xs);
      font-weight: 600;
      white-space: nowrap;
    }
    .sr-only {
      position: absolute;
      width: 1px;
      height: 1px;
      padding: 0;
      margin: -1px;
      overflow: hidden;
      clip-path: inset(50%);
      white-space: nowrap;
    }
  `,
})
export class ContenidoRedes {
  readonly resumen = input.required<ResumenCuenta>();
  /** El id de la publicación cuya ficha está abierta. */
  readonly elegida = input<string | null>(null);
  readonly abrir = output<Publicacion>();

  protected readonly filas = computed(() => porAlcance(this.resumen().publicaciones));
  protected readonly miles = miles;
  protected readonly fecha = fechaLima;
  protected readonly idFila = idFila;

  protected tipo(t: TipoPublicacion): string {
    return TIPOS[t] ?? t;
  }

  protected dentro(p: Publicacion): boolean {
    return dentroDelPeriodo(p, this.resumen().periodo.desde);
  }
}
