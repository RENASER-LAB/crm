import { ChangeDetectionStrategy, Component, computed, input, output, signal } from '@angular/core';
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

/**
 * De la más nueva a la más antigua (Instagram y Facebook); las que no tienen fecha, al final. A
 * igual fecha, en el orden en que llegaron.
 */
export function porFecha<T extends { publicadaEn?: string }>(publicaciones: readonly T[]): T[] {
  const t = (p: T) => {
    const v = p.publicadaEn ? Date.parse(p.publicadaEn) : NaN;
    return Number.isNaN(v) ? -Infinity : v;
  };
  return [...publicaciones].sort((a, b) => (t(a) === t(b) ? 0 : t(b) > t(a) ? 1 : -1));
}

/**
 * Cómo se ordena Contenido (dueño, 13/10): `fecha`, la más nueva arriba (por defecto), o `cifra`, de
 * más a menos en la cifra principal de la red (alcance en Instagram, espectadores en Facebook).
 */
export type OrdenContenido = 'fecha' | 'cifra';

/** Comodidades de cada navegador, una por red, como las de `redes-page.ts`. */
export const CLAVE_ORDEN_INSTAGRAM = 'crm.redes.orden.instagram';
export const CLAVE_ORDEN_FACEBOOK = 'crm.redes.orden.facebook';

/** El orden recordado en este navegador; sin él (o sin almacenamiento), por fecha. */
export function ordenGuardado(clave: string): OrdenContenido {
  try {
    return localStorage.getItem(clave) === 'cifra' ? 'cifra' : 'fecha';
  } catch {
    return 'fecha'; // modo privado o almacenamiento bloqueado
  }
}

export function guardarOrden(clave: string, orden: OrdenContenido): void {
  try {
    localStorage.setItem(clave, orden);
  } catch {
    /* sin almacenamiento: el orden vale hasta salir de la pestaña, solo no se recuerda */
  }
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
 * cuenta, con sus métricas y la marca de las que salieron dentro del periodo. El texto de cada una
 * viene de Instagram y se pinta como texto: Angular escapa la interpolación, así que un `<b>` se ve
 * tal cual y nunca se ejecuta.
 *
 * El orden (specs/008, FR-035; dueño, 13/10): de la más nueva a la más antigua, y con «Más alcance»,
 * de más a menos cuentas alcanzadas (el de la 006). La elección se recuerda en este navegador
 * (`CLAVE_ORDEN_INSTAGRAM`). Cambiar de orden mueve las filas, no las vuelve a crear.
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
      <div class="cabeza">
        <h2 id="t-contenido">
          {{ porCifra() ? 'Publicaciones con más alcance' : 'Publicaciones más recientes' }}
        </h2>
        @if (filas().length) {
          <div class="orden" role="group" aria-labelledby="t-orden-instagram">
            <span id="t-orden-instagram" class="orden-etiqueta">Ordenar</span>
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
              Más alcance
            </button>
          </div>
        }
      </div>
      <p class="sub">
        Últimas {{ filas().length }} publicaciones,
        {{
          porCifra()
            ? 'de más a menos cuentas alcanzadas; las que no tienen alcance van al final.'
            : 'de la más nueva a la más antigua.'
        }}
        <span class="punto" aria-hidden="true">●</span> publicada dentro del periodo.
      </p>
      @if (filas().length) {
        <div class="tabla">
          <table [class.compacta]="compacta()">
            <caption class="sr-only">
              {{
                porCifra()
                  ? 'Publicaciones de la cuenta, ordenadas por alcance'
                  : 'Publicaciones de la cuenta, de la más nueva a la más antigua'
              }}
            </caption>
            <thead>
              <tr>
                <th scope="col">Publicación</th>
                <th scope="col" class="secundaria">Formato</th>
                <th
                  scope="col"
                  class="secundaria"
                  [attr.aria-sort]="porCifra() ? null : 'descending'"
                >
                  Fecha
                </th>
                <th scope="col" class="n" [attr.aria-sort]="porCifra() ? 'descending' : null">
                  Alcance
                </th>
                <th scope="col" class="n secundaria">Vistas</th>
                <th scope="col" class="n secundaria">Guardados</th>
                <th scope="col" class="n secundaria">Compartidos</th>
                <th scope="col" class="n secundaria">Interacciones</th>
                <th scope="col" class="n secundaria">Vis. media</th>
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
                    @if (compacta()) {
                      <!-- Con la ficha al lado, el formato y la fecha bajan aquí desde sus columnas. -->
                      <span class="meta"
                        >{{ ' ' }}<span class="formato">{{ tipo(p.tipo) }}</span
                        >{{ ' ' }}<span class="fecha">{{ fecha(p.publicadaEn) }}</span></span
                      >
                    }
                  </td>
                  <td class="secundaria">
                    <span class="formato">{{ tipo(p.tipo) }}</span>
                  </td>
                  <td class="fecha secundaria">{{ fecha(p.publicadaEn) }}</td>
                  <td class="n num">{{ miles(p.alcance) }}</td>
                  <td class="n num secundaria">{{ miles(p.visualizaciones) }}</td>
                  <td class="n num secundaria">{{ miles(p.guardados) }}</td>
                  <td class="n num secundaria">{{ miles(p.compartidos) }}</td>
                  <td class="n num secundaria">{{ miles(p.interacciones) }}</td>
                  <td class="n num secundaria">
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
    .tabla table {
      min-width: 56rem;
      font-size: var(--fs-sm);
    }
    .n {
      text-align: right;
    }
    /* El texto nunca baja de 16 rem: a 1366 px con la ficha abierta se partía cada dos o tres
       palabras. Con la ficha al lado (compacta) quedan el texto y el alcance; lo demás está en la
       ficha. Se oculta con CSS, sin volver a pintar las filas (SC-004). */
    .texto {
      min-width: 16rem;
      max-width: 26rem;
    }
    .tabla table.compacta {
      min-width: 0;
    }
    .compacta .texto {
      min-width: 15rem;
      max-width: none;
    }
    .compacta .secundaria {
      display: none;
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
  /**
   * Con la ficha abierta al lado (specs/008): solo el texto, con su formato y fecha, y el alcance.
   * Por fecha, la fecha ya está bajo el texto: la única cifra sigue siendo el alcance.
   */
  readonly compacta = input(false);
  readonly abrir = output<Publicacion>();

  /** Por fecha (por defecto) o por alcance; recordado en este navegador. */
  protected readonly orden = signal<OrdenContenido>(ordenGuardado(CLAVE_ORDEN_INSTAGRAM));
  protected readonly porCifra = computed(() => this.orden() === 'cifra');
  protected readonly filas = computed(() =>
    this.porCifra()
      ? porAlcance(this.resumen().publicaciones)
      : porFecha(this.resumen().publicaciones),
  );
  protected readonly miles = miles;
  protected readonly fecha = fechaLima;
  protected readonly idFila = idFila;

  protected ordenar(orden: OrdenContenido): void {
    this.orden.set(orden);
    guardarOrden(CLAVE_ORDEN_INSTAGRAM, orden);
  }

  protected tipo(t: TipoPublicacion): string {
    return TIPOS[t] ?? t;
  }

  protected dentro(p: Publicacion): boolean {
    return dentroDelPeriodo(p, this.resumen().periodo.desde);
  }
}
