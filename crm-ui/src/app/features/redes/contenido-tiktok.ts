import { NgTemplateOutlet } from '@angular/common';
import { ChangeDetectionStrategy, Component, computed, input, signal } from '@angular/core';
import { fechaDeDia, fechaLima } from '../../core/redes/formato';
import { VideoTiktok, VideosTiktok } from '../../core/redes/tiktok-api';
import { miles } from '../../shared/numeros';
import { OrdenContenido, guardarOrden, ordenGuardado } from './contenido-redes';

/** El orden de TikTok se recuerda aparte del de Instagram y Facebook, como ellos entre sí. */
export const CLAVE_ORDEN_TIKTOK = 'crm.redes.orden.tiktok';

const instante = (v: VideoTiktok) => {
  const t = v.publicadoEn ? Date.parse(v.publicadoEn) : NaN;
  return Number.isNaN(t) ? -Infinity : t;
};

/** Del más nuevo al más antiguo; los que no tienen fecha, al final y en el orden en que llegaron. */
export function videosPorFecha(videos: readonly VideoTiktok[]): VideoTiktok[] {
  return [...videos].sort((a, b) =>
    instante(a) === instante(b) ? 0 : instante(b) > instante(a) ? 1 : -1,
  );
}

/** De más a menos vistas; los que no tienen la cifra, al final y en el orden en que llegaron. */
export function videosPorVistas(videos: readonly VideoTiktok[]): VideoTiktok[] {
  return [...videos].sort((a, b) => (b.vistas ?? -1) - (a.vistas ?? -1));
}

/** 45 → «0:45»; 754 → «12:34»; 3725 → «1:02:05». Sin dato, «—». */
export function duracion(segundos: number | null | undefined): string {
  if (segundos == null || !Number.isFinite(segundos) || segundos < 0) return '—';
  const s = Math.round(segundos);
  const h = Math.floor(s / 3600);
  const m = Math.floor((s % 3600) / 60);
  const dos = (n: number) => String(n).padStart(2, '0');
  return h ? `${h}:${dos(m)}:${dos(s % 60)}` : `${m}:${dos(s % 60)}`;
}

/** «+1,234» si ganó vistas en el periodo; «—» sin foto del vídeo en el periodo (nunca 0 inventado). */
export function ganadas(v: number | null | undefined): string {
  if (v == null || !Number.isFinite(v)) return '—';
  return v > 0 ? '+' + miles(v) : miles(v);
}

/**
 * La pestaña Contenido con TikTok elegido (specs/007, historia 3; FR-009 y FR-011): los vídeos
 * recientes con su portada, su título, su fecha de Lima, su duración, los cuatro contadores, las
 * vistas ganadas en el periodo, la marca de los publicados dentro del periodo y el enlace a TikTok.
 *
 * - **El orden** (dueño, 13/10, como Instagram y Facebook): del más nuevo al más antiguo, y con «Más
 *   vistas», de más a menos vistas. Se recuerda en este navegador (`CLAVE_ORDEN_TIKTOK`).
 * - **El título** viene de TikTok y se pinta como texto: Angular escapa la interpolación, así que
 *   un `<b>` se ve tal cual y nunca se ejecuta.
 * - **La portada** caduca a las 6 horas y en la copia no viene: va sin referrer y, si no carga, un
 *   marcador neutro en su sitio, no una imagen rota.
 * - **En una pantalla estrecha**, una tarjeta por vídeo en vez de la tabla (la tabla pide unos 46 rem).
 */
@Component({
  selector: 'app-contenido-tiktok',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [NgTemplateOutlet],
  template: `
    <section class="card panel" aria-labelledby="t-contenido-tiktok">
      <div class="cabeza">
        <h2 id="t-contenido-tiktok">
          {{ porVistas() ? 'Vídeos con más vistas' : 'Vídeos más recientes' }}
        </h2>
        @if (filas().length) {
          <div class="orden" role="group" aria-labelledby="t-orden-tiktok">
            <span id="t-orden-tiktok" class="orden-etiqueta">Ordenar</span>
            <button
              type="button"
              class="chip"
              [class.activo]="!porVistas()"
              [attr.aria-pressed]="!porVistas()"
              (click)="ordenar('fecha')"
            >
              Más recientes
            </button>
            <button
              type="button"
              class="chip"
              [class.activo]="porVistas()"
              [attr.aria-pressed]="porVistas()"
              (click)="ordenar('cifra')"
            >
              Más vistas
            </button>
          </div>
        }
      </div>
      <p class="sub">
        Últimos {{ filas().length }} vídeos públicos,
        {{
          porVistas()
            ? 'de más a menos vistas; los que no tienen la cifra van al final.'
            : 'del más nuevo al más antiguo.'
        }}
        <span class="punto" aria-hidden="true">●</span> publicado entre el
        {{ dia(videos().periodo.desde) }} y el {{ dia(videos().periodo.hasta) }}. «Ganadas»: las
        vistas desde la primera foto del vídeo en el periodo.
      </p>

      @if (filas().length) {
        <div class="tabla">
          <table>
            <caption class="sr-only">
              {{
                porVistas()
                  ? 'Vídeos de la cuenta, ordenados por vistas'
                  : 'Vídeos de la cuenta, del más nuevo al más antiguo'
              }}
            </caption>
            <thead>
              <tr>
                <th scope="col">Vídeo</th>
                <th scope="col" class="n" [attr.aria-sort]="porVistas() ? 'descending' : null">
                  Vistas
                </th>
                <th scope="col" class="n">Ganadas</th>
                <th scope="col" class="n">Me gusta</th>
                <th scope="col" class="n">Comentarios</th>
                <th scope="col" class="n">Compartidos</th>
                <th scope="col"><span class="sr-only">Enlace</span></th>
              </tr>
            </thead>
            <tbody>
              @for (v of filas(); track v.id) {
                <tr [attr.data-video]="v.id">
                  <td class="video">
                    <ng-container
                      [ngTemplateOutlet]="cabezaVideo"
                      [ngTemplateOutletContext]="{ $implicit: v }"
                    />
                  </td>
                  <td class="n num">{{ miles(v.vistas) }}</td>
                  <td class="n num">{{ ganadas(v.vistasGanadas) }}</td>
                  <td class="n num">{{ miles(v.meGusta) }}</td>
                  <td class="n num">{{ miles(v.comentarios) }}</td>
                  <td class="n num">{{ miles(v.compartidos) }}</td>
                  <td>
                    <ng-container
                      [ngTemplateOutlet]="enlaceVideo"
                      [ngTemplateOutletContext]="{ $implicit: v }"
                    />
                  </td>
                </tr>
              }
            </tbody>
          </table>
        </div>

        <ul class="tarjetas" aria-label="Vídeos de la cuenta">
          @for (v of filas(); track v.id) {
            <li class="tarjeta" [attr.data-video]="v.id">
              <ng-container
                [ngTemplateOutlet]="cabezaVideo"
                [ngTemplateOutletContext]="{ $implicit: v }"
              />
              <dl class="cifras">
                <div>
                  <dt>Vistas</dt>
                  <dd class="num">{{ miles(v.vistas) }}</dd>
                </div>
                <div>
                  <dt>Ganadas</dt>
                  <dd class="num">{{ ganadas(v.vistasGanadas) }}</dd>
                </div>
                <div>
                  <dt>Me gusta</dt>
                  <dd class="num">{{ miles(v.meGusta) }}</dd>
                </div>
                <div>
                  <dt>Comentarios</dt>
                  <dd class="num">{{ miles(v.comentarios) }}</dd>
                </div>
                <div>
                  <dt>Compartidos</dt>
                  <dd class="num">{{ miles(v.compartidos) }}</dd>
                </div>
              </dl>
              <ng-container
                [ngTemplateOutlet]="enlaceVideo"
                [ngTemplateOutletContext]="{ $implicit: v }"
              />
            </li>
          }
        </ul>
      } @else {
        <p class="vacio">Esta cuenta no tiene vídeos públicos que enseñar.</p>
      }
    </section>

    <ng-template #cabezaVideo let-v>
      <div class="cabeza-video">
        @if (v.portada && !portadaFalla().has(v.id)) {
          <img
            class="portada"
            [src]="v.portada"
            alt=""
            loading="lazy"
            referrerpolicy="no-referrer"
            (error)="falla(v.id)"
          />
        } @else {
          <span class="portada marcador" aria-hidden="true"></span>
        }
        <div class="datos">
          <span class="titulo">{{ v.titulo || '(sin título)' }}</span>
          @if (v.enPeriodo) {
            <span class="punto" aria-hidden="true">{{ ' ' }}●</span>
            <span class="sr-only">{{ ' ' }}(publicado dentro del periodo)</span>
          }
          <!-- Los espacios explícitos separan las partes para el lector de pantalla; en flex no se ven. -->
          <span class="meta"
            >{{ ' ' }}<span class="fecha">{{ fecha(v.publicadoEn) }}</span
            >{{ ' ' }}<span class="duracion">Duración {{ duracion(v.duracionS) }}</span></span
          >
        </div>
      </div>
    </ng-template>

    <ng-template #enlaceVideo let-v>
      @if (v.enlace) {
        <a class="boton-enlace ver" [href]="v.enlace" target="_blank" rel="noopener noreferrer">
          Ver en TikTok<span class="sr-only"
            >: {{ v.titulo || 'vídeo sin título' }} (se abre en otra pestaña)</span
          >
        </a>
      }
    </ng-template>
  `,
  styles: `
    :host {
      display: block;
      container-type: inline-size;
    }
    .panel {
      padding: var(--e-4) var(--e-5);
    }
    .panel h2 {
      margin: 0;
      font-size: var(--fs-md);
    }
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
    /* Tabla desde unos 46 rem de ancho; por debajo, tarjetas. */
    .tabla {
      display: none;
    }
    .tabla table {
      min-width: 44rem;
      font-size: var(--fs-sm);
    }
    @container (min-width: 46rem) {
      .tabla {
        display: block;
      }
      .tarjetas {
        display: none;
      }
    }
    .n {
      text-align: right;
      white-space: nowrap;
    }
    .video {
      min-width: 18rem;
    }
    .cabeza-video {
      display: flex;
      gap: var(--e-3);
      align-items: flex-start;
      min-width: 0;
    }
    /* Las portadas de TikTok son verticales (9:16). */
    .portada {
      flex: none;
      width: 3rem;
      height: 4.25rem;
      border-radius: var(--r-sm);
      object-fit: cover;
      background: var(--superficie-2);
      border: 1px solid var(--borde);
    }
    .marcador {
      display: block;
      background: repeating-linear-gradient(
        135deg,
        var(--superficie-2) 0 6px,
        var(--borde) 6px 7px
      );
    }
    .datos {
      min-width: 0;
    }
    .titulo {
      font-weight: 550;
      color: var(--texto);
      overflow-wrap: anywhere;
    }
    .meta {
      display: flex;
      flex-wrap: wrap;
      gap: var(--e-1) var(--e-3);
      margin-top: var(--e-1);
      font-size: var(--fs-xs);
      color: var(--texto-sec);
    }
    .fecha,
    .duracion {
      white-space: nowrap;
    }
    .punto {
      color: var(--acento-texto);
      font-size: var(--fs-xs);
    }
    .ver {
      min-height: 2.5rem;
    }
    @media (pointer: coarse) {
      .ver {
        min-height: 2.75rem;
      }
    }
    .tarjetas {
      list-style: none;
      margin: 0;
      padding: 0;
      display: grid;
      gap: var(--e-3);
    }
    .tarjeta {
      display: grid;
      gap: var(--e-3);
      padding: var(--e-3);
      border: 1px solid var(--borde);
      border-radius: var(--r-md);
    }
    .tarjeta .ver {
      justify-self: start;
    }
    .cifras {
      margin: 0;
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(6.5rem, 1fr));
      gap: var(--e-2) var(--e-3);
    }
    .cifras div {
      min-width: 0;
    }
    .cifras dt {
      font-size: var(--fs-xs);
      color: var(--texto-sec);
    }
    .cifras dd {
      margin: 0;
      font-size: var(--fs-base);
      font-weight: 650;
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
export class ContenidoTiktok {
  readonly videos = input.required<VideosTiktok>();

  /** Por fecha (por defecto) o por vistas; recordado en este navegador. */
  protected readonly orden = signal<OrdenContenido>(ordenGuardado(CLAVE_ORDEN_TIKTOK));
  protected readonly porVistas = computed(() => this.orden() === 'cifra');
  protected readonly filas = computed(() =>
    this.porVistas() ? videosPorVistas(this.videos().videos) : videosPorFecha(this.videos().videos),
  );
  /** Las portadas que no cargaron (la URL de TikTok caduca): se cambian por el marcador. */
  protected readonly portadaFalla = signal<ReadonlySet<string>>(new Set());

  protected readonly miles = miles;
  protected readonly ganadas = ganadas;
  protected readonly duracion = duracion;
  protected readonly fecha = fechaLima;
  protected readonly dia = fechaDeDia;

  protected ordenar(orden: OrdenContenido): void {
    this.orden.set(orden);
    guardarOrden(CLAVE_ORDEN_TIKTOK, orden);
  }

  protected falla(id: string): void {
    this.portadaFalla.update((s) => new Set([...s, id]));
  }
}
