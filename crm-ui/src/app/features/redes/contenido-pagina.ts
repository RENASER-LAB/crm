import { ChangeDetectionStrategy, Component, computed, input, output, signal } from '@angular/core';
import { fechaLima } from '../../core/redes/formato';
import {
  PaginaFacebook,
  Periodo,
  PublicacionFacebook,
  PublicacionesPagina,
  TipoFacebook,
} from '../../core/redes/redes-api';
import { miles } from '../../shared/numeros';
import {
  CLAVE_ORDEN_FACEBOOK,
  OrdenContenido,
  guardarOrden,
  idFila,
  ordenGuardado,
  porFecha,
} from './contenido-redes';

/** El nombre de cada tipo de Facebook. `EVENTO` y `OTRO`: «Evento» y «Otra» (dueño, 12/10). */
export const TIPOS_FACEBOOK: Record<TipoFacebook, string> = {
  FOTO: 'Foto',
  VIDEO: 'Video',
  REEL: 'Reel',
  ENLACE: 'Enlace',
  EVENTO: 'Evento',
  TEXTO: 'Texto',
  OTRO: 'Otra',
};

/** De más a menos espectadores; las que no tienen la cifra, al final y en el orden en que llegaron. */
export function porEspectadores(
  publicaciones: readonly PublicacionFacebook[],
): PublicacionFacebook[] {
  return [...publicaciones].sort((a, b) => (b.espectadores ?? -1) - (a.espectadores ?? -1));
}

const DIA_MS = 24 * 60 * 60 * 1000;

/**
 * El inicio del periodo de una página: los `dias` elegidos antes de la lectura de Meta (`generadoEn`),
 * así una copia guardada marca lo mismo que cuando se leyó. Nulo sin `generadoEn`: entonces no se
 * marca ninguna, en vez de inventar el periodo.
 */
export function inicioDelPeriodo(generadoEn: string | undefined, dias: Periodo): Date | null {
  const t = generadoEn ? Date.parse(generadoEn) : NaN;
  return Number.isNaN(t) ? null : new Date(t - dias * DIA_MS);
}

/** Si se publicó dentro del periodo. */
export function dentroDelPeriodoDePagina(p: PublicacionFacebook, desde: Date | null): boolean {
  if (!desde || !p.publicadaEn) return false;
  const t = Date.parse(p.publicadaEn);
  return !Number.isNaN(t) && t >= desde.getTime();
}

/**
 * Contenido de una página de Facebook (specs/008, historia 2; FR-018): sus últimas 25 publicaciones,
 * con su tipo, su fecha, sus cifras y la marca de las publicadas en el periodo (los días elegidos
 * antes de la lectura de Meta). Lo que Meta no dio es «—», nunca 0. El texto viene de Facebook y se
 * pinta como texto.
 *
 * - **El orden** (FR-035; dueño, 13/10): de la más nueva a la más antigua, y con «Más espectadores»,
 *   de más a menos espectadores, con las que no tienen la cifra al final. La elección se recuerda en
 *   este navegador (`CLAVE_ORDEN_FACEBOOK`), aparte de la de Instagram.
 * - **Sin la tarea «Estadísticas»** (ANALYZE): la lista sin columnas de cifras, de la más nueva a la
 *   más antigua y sin el control del orden, y un aviso que dice por qué y qué hace el dueño.
 * - **El tipo y la fecha** van bajo el texto, no en columnas: a 1366 px el texto conserva su ancho.
 * - **`compacta`** (con la ficha abierta al lado): solo el texto, con su tipo y su fecha, y los
 *   espectadores, con cualquier orden. Se ocultan las demás columnas con CSS, sin volver a pintar las filas (SC-004).
 * - **Las filas abren la ficha** de Facebook (historia 3, T040), como en Instagram: el texto es un
 *   botón con `id` estable (`idFila`) que emite `abrir`, y la elegida lleva `aria-current`. El enlace
 *   a Facebook está dentro de la ficha. Elegir otra fila solo cambia atributos (SC-004).
 */
@Component({
  selector: 'app-contenido-pagina',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <section class="card panel" aria-labelledby="t-contenido-pagina">
      <div class="cabeza">
        <h2 id="t-contenido-pagina">
          {{ porCifra() ? 'Publicaciones con más espectadores' : 'Publicaciones más recientes' }}
        </h2>
        @if (!sinEstadisticas() && filas().length) {
          <div class="orden" role="group" aria-labelledby="t-orden-facebook">
            <span id="t-orden-facebook" class="orden-etiqueta">Ordenar</span>
            <button
              type="button"
              class="chip"
              [class.activo]="!porCifra()"
              [attr.aria-pressed]="!porCifra()"
              (click)="ordenar('fecha')"
            >
              Más recientes
            </button>
            <button
              type="button"
              class="chip"
              [class.activo]="porCifra()"
              [attr.aria-pressed]="porCifra()"
              (click)="ordenar('cifra')"
            >
              Más espectadores
            </button>
          </div>
        }
      </div>
      @if (sinEstadisticas()) {
        <p class="aviso" role="note">
          Meta no da las cifras de esta página: la clave la ve, pero no tiene la tarea
          «Estadísticas» (ANALYZE) en ella. Para verlas, el dueño asigna esa tarea al usuario del
          sistema en la configuración del negocio de Meta, en «Asignar activos».
        </p>
      }
      <p class="sub">
        Últimas {{ filas().length }} publicaciones,
        {{
          porCifra()
            ? 'de más a menos espectadores; las que no tienen cifras van al final.'
            : 'de la más nueva a la más antigua.'
        }}
        @if (desde()) {
          <span class="punto" aria-hidden="true">●</span> publicada en los {{ dias() }} días hasta
          el {{ fecha(publicaciones().generadoEn) }}.
        }
      </p>
      @if (filas().length) {
        <div class="tabla">
          <table [class.compacta]="compacta()" [class.sin-cifras]="sinEstadisticas()">
            <caption class="sr-only">
              {{
                porCifra()
                  ? 'Publicaciones de la página, ordenadas por espectadores'
                  : 'Publicaciones de la página, de la más nueva a la más antigua'
              }}
            </caption>
            <thead>
              <tr>
                <th scope="col">Publicación</th>
                @if (!sinEstadisticas()) {
                  <th scope="col" class="n" [attr.aria-sort]="porCifra() ? 'descending' : null">
                    Espectadores
                  </th>
                  <th scope="col" class="n secundaria">Vistas</th>
                  <th scope="col" class="n secundaria">Reacciones</th>
                  <th scope="col" class="n secundaria">Comentarios</th>
                  <th scope="col" class="n secundaria">Compartidos</th>
                  <th scope="col" class="n secundaria">Clics</th>
                }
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
                    <!-- Los espacios explícitos separan las partes para el lector de pantalla; en flex no se ven. -->
                    <span class="meta"
                      >{{ ' ' }}<span class="formato">{{ tipo(p.tipo) }}</span
                      >{{ ' ' }}<span class="fecha">{{ fecha(p.publicadaEn) }}</span>
                      @if (p.compartida) {
                        {{ ' ' }}<span class="compartida">Compartida de otra página</span>
                      }
                    </span>
                  </td>
                  @if (!sinEstadisticas()) {
                    <td class="n num">{{ miles(p.espectadores) }}</td>
                    <td class="n num secundaria">{{ miles(p.visualizaciones) }}</td>
                    <td class="n num secundaria">{{ miles(p.reacciones) }}</td>
                    <td class="n num secundaria">{{ miles(p.comentarios) }}</td>
                    <td class="n num secundaria">{{ miles(p.compartidos) }}</td>
                    <td class="n num secundaria">{{ miles(p.clics) }}</td>
                  }
                </tr>
              }
            </tbody>
          </table>
        </div>
      } @else {
        <p class="vacio">Esta página no tiene publicaciones que enseñar.</p>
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
    /* El título a la izquierda y el orden a la derecha; con la ficha al lado, el orden baja. */
    .cabeza {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      justify-content: space-between;
      gap: var(--e-2) var(--e-4);
    }
    .orden {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--e-2);
    }
    .orden-etiqueta {
      font-size: var(--fs-sm);
      color: var(--texto-sec);
    }
    .sub {
      margin: var(--e-1) 0 var(--e-3);
      font-size: var(--fs-sm);
      color: var(--texto-sec);
    }
    .aviso {
      margin: var(--e-3) 0 0;
      padding: var(--e-3) var(--e-4);
      border: 1px solid currentColor;
      border-radius: var(--r-md);
      background: var(--aviso-fondo);
      color: var(--aviso-texto);
      font-size: var(--fs-sm);
    }
    .tabla table {
      min-width: 44rem;
      font-size: var(--fs-sm);
    }
    .tabla table.sin-cifras,
    .tabla table.compacta {
      min-width: 0;
    }
    .n {
      text-align: right;
    }
    /* El texto nunca baja de 16 rem (15 con la ficha al lado): a 1366 px con la ficha abierta se
       partía cada dos o tres palabras. */
    .texto {
      min-width: 16rem;
    }
    .compacta .texto {
      min-width: 15rem;
    }
    .compacta .secundaria {
      display: none;
    }
    tbody tr {
      cursor: pointer;
    }
    tbody tr.elegida td {
      background: var(--acento-suave);
    }
    tbody tr.elegida td:first-child {
      box-shadow: inset 3px 0 0 var(--acento);
    }
    .abrir {
      color: var(--texto);
      overflow-wrap: anywhere;
      display: inline-block;
      max-width: 100%;
      min-height: 2.5rem;
      padding: var(--e-1) 0;
      border: 0;
      background: none;
      font: inherit;
      font-weight: 550;
      text-align: left;
      text-underline-offset: 3px;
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
    .meta {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--e-1) var(--e-2);
      margin-top: var(--e-1);
      font-size: var(--fs-xs);
      color: var(--texto-sec);
    }
    .fecha {
      white-space: nowrap;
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
    .compartida {
      font-style: italic;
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
export class ContenidoPagina {
  readonly publicaciones = input.required<PublicacionesPagina>();
  /** La página elegida: dice si la clave tiene la tarea «Estadísticas» en ella. */
  readonly pagina = input<PaginaFacebook | null>(null);
  readonly dias = input<Periodo>(30);
  /**
   * Con la ficha abierta al lado: solo el texto, con su tipo y su fecha debajo, y los espectadores.
   * Por fecha, la única cifra sigue siendo la de los espectadores.
   */
  readonly compacta = input(false);
  /** El id de la publicación cuya ficha está abierta. */
  readonly elegida = input<string | null>(null);
  readonly abrir = output<PublicacionFacebook>();

  /** Sin ANALYZE no hay cifras. Nulo (Meta no dio `tasks`) se intenta leer como si las hubiera. */
  protected readonly sinEstadisticas = computed(
    () => this.pagina()?.puedeVerEstadisticas === false,
  );
  /** Por fecha (por defecto) o por espectadores; recordado en este navegador. */
  protected readonly orden = signal<OrdenContenido>(ordenGuardado(CLAVE_ORDEN_FACEBOOK));
  /** Sin cifras no hay orden por espectadores, aunque se eligiera en otra página. */
  protected readonly porCifra = computed(() => !this.sinEstadisticas() && this.orden() === 'cifra');
  protected readonly filas = computed(() =>
    this.porCifra()
      ? porEspectadores(this.publicaciones().publicaciones)
      : porFecha(this.publicaciones().publicaciones),
  );
  protected readonly desde = computed(() =>
    inicioDelPeriodo(this.publicaciones().generadoEn, this.dias()),
  );
  protected readonly miles = miles;
  protected readonly fecha = fechaLima;
  protected readonly idFila = idFila;

  protected ordenar(orden: OrdenContenido): void {
    this.orden.set(orden);
    guardarOrden(CLAVE_ORDEN_FACEBOOK, orden);
  }

  protected tipo(t: TipoFacebook): string {
    return TIPOS_FACEBOOK[t] ?? t;
  }

  protected dentro(p: PublicacionFacebook): boolean {
    return dentroDelPeriodoDePagina(p, this.desde());
  }
}
