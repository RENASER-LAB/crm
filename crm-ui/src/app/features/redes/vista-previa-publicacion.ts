import { ChangeDetectionStrategy, Component, computed, input, linkedSignal } from '@angular/core';
import { Medio } from '../../core/redes/redes-api';
import { Red } from '../../core/redes/ficha';
import { Icono } from '../../shared/icono';

let siguiente = 0;

/**
 * La vista previa de una publicación en su ficha (specs/008, research R10 y R11; FR-004 y FR-016):
 * la imagen o la miniatura del video, el carrusel una a una, el texto completo y el enlace a la red.
 *
 * - Las imágenes vienen del CDN de Meta, sin referrer. Las URL caducan: si una no carga, o si Meta no
 *   la da, queda el hueco «Imagen no disponible» y el enlace sigue.
 * - El texto se pinta como texto: Angular escapa la interpolación, así que un `<b>` se ve tal cual.
 * - «Anterior» y «Siguiente» no se desactivan del todo en los extremos (`aria-disabled`), para que el
 *   foco del teclado no se pierda al llegar al final.
 */
@Component({
  selector: 'app-vista-previa-publicacion',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Icono],
  template: `
    <section class="previa" [attr.aria-labelledby]="uid + '-t'">
      <h3 [id]="uid + '-t'">Vista previa</h3>

      <figure class="marco" [attr.aria-roledescription]="varios() ? 'carrusel' : null">
        @if (fuente(); as src) {
          <img
            [src]="src"
            [alt]="alternativo()"
            referrerpolicy="no-referrer"
            loading="lazy"
            (error)="falla(indice())"
          />
          @if (actual()?.tipo === 'VIDEO') {
            <span class="marca-video" aria-hidden="true">Video</span>
          }
        } @else {
          <p class="sin-imagen">Imagen no disponible</p>
        }
      </figure>

      @if (varios()) {
        <div class="carrusel" role="group" aria-label="Imágenes del carrusel">
          <button type="button" [attr.aria-disabled]="indice() === 0" (click)="mover(-1)">
            Anterior
          </button>
          <p class="posicion" aria-live="polite">
            Imagen {{ indice() + 1 }} de {{ medios().length }}
          </p>
          <button
            type="button"
            [attr.aria-disabled]="indice() === medios().length - 1"
            (click)="mover(1)"
          >
            Siguiente
          </button>
        </div>
      }

      @if (texto()) {
        <p class="texto">{{ texto() }}</p>
      } @else {
        <p class="texto sin-texto">Publicación sin texto.</p>
      }

      @if (enlace(); as url) {
        <a class="boton-enlace" [href]="url" target="_blank" rel="noopener noreferrer">
          <app-icono nombre="enlace" />
          Ver publicación en {{ nombreRed() }}
          <span class="sr-only">(se abre en otra pestaña)</span>
        </a>
      }
    </section>
  `,
  styles: `
    :host {
      display: block;
    }
    .previa {
      display: grid;
      gap: var(--e-3);
    }
    h3 {
      margin: 0;
      font-size: var(--fs-base);
      font-weight: 600;
    }
    .marco {
      position: relative;
      margin: 0;
      display: grid;
      place-items: center;
      min-height: 12rem;
      max-height: 28rem;
      border: 1px solid var(--borde);
      border-radius: var(--r-md);
      background: var(--superficie-2);
      overflow: hidden;
    }
    .marco img {
      display: block;
      width: 100%;
      max-height: 28rem;
      object-fit: contain;
    }
    .marca-video {
      position: absolute;
      top: var(--e-2);
      left: var(--e-2);
      padding: 0.1rem 0.5rem;
      border-radius: var(--r-sm);
      background: var(--superficie);
      color: var(--texto);
      font-size: var(--fs-xs);
      font-weight: 600;
    }
    .sin-imagen {
      margin: 0;
      padding: var(--e-5);
      color: var(--texto-sec);
      font-size: var(--fs-sm);
    }
    .carrusel {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: var(--e-2);
    }
    .carrusel button[aria-disabled='true'] {
      opacity: 0.45;
      cursor: default;
    }
    .posicion {
      margin: 0;
      font-size: var(--fs-sm);
      color: var(--texto-sec);
      font-variant-numeric: tabular-nums;
    }
    .texto {
      margin: 0;
      white-space: pre-line;
      overflow-wrap: anywhere;
    }
    .sin-texto {
      color: var(--texto-sec);
      font-size: var(--fs-sm);
    }
    .boton-enlace {
      justify-self: start;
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
export class VistaPreviaPublicacion {
  readonly red = input.required<Red>();
  readonly medios = input<readonly Medio[]>([]);
  readonly texto = input<string | undefined>();
  readonly enlace = input<string | undefined>();

  protected readonly uid = `vista-previa-${++siguiente}`;

  /** La imagen que se ve; vuelve a la primera si cambia la publicación. */
  protected readonly indice = linkedSignal(() => {
    this.medios();
    return 0;
  });
  /** Las que no cargaron (URL caducada); se olvidan si cambia la publicación. */
  private readonly fallidas = linkedSignal<readonly Medio[], ReadonlySet<number>>({
    source: this.medios,
    computation: () => new Set<number>(),
  });

  protected readonly varios = computed(() => this.medios().length > 1);
  protected readonly actual = computed<Medio | undefined>(() => this.medios()[this.indice()]);
  protected readonly nombreRed = computed(() =>
    this.red() === 'FACEBOOK' ? 'Facebook' : 'Instagram',
  );

  /** La imagen, o la miniatura si es un video. Nula si Meta no la dio o si ya falló. */
  protected readonly fuente = computed<string | null>(() => {
    const m = this.actual();
    if (!m || this.fallidas().has(this.indice())) return null;
    return (m.tipo === 'VIDEO' ? m.miniatura : m.url) || null;
  });

  protected readonly alternativo = computed(() => {
    const que = this.actual()?.tipo === 'VIDEO' ? 'Miniatura del video' : 'Imagen';
    return this.varios()
      ? `${que} ${this.indice() + 1} de ${this.medios().length} de la publicación`
      : `${que} de la publicación`;
  });

  protected mover(paso: number): void {
    const destino = this.indice() + paso;
    if (destino < 0 || destino >= this.medios().length) return;
    this.indice.set(destino);
  }

  protected falla(i: number): void {
    this.fallidas.update((s) => new Set(s).add(i));
  }
}
