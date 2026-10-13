import {
  ChangeDetectionStrategy,
  Component,
  ElementRef,
  afterRenderEffect,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import { Red, avisoMenosDe48Horas, fechaDePublicacion } from '../../core/redes/ficha';
import { fechaHoraLima } from '../../core/redes/formato';
import {
  AvisoRedes,
  FichaFacebook,
  FichaInstagram,
  Publicacion,
  PublicacionFacebook,
  RedesApi,
  TipoFacebook,
  TipoPublicacion,
  avisoDeError,
} from '../../core/redes/redes-api';
import { Icono } from '../../shared/icono';
import { TIPOS_FACEBOOK } from './contenido-pagina';
import { TIPOS } from './contenido-redes';
import { FichaFacebookVista } from './ficha-facebook';
import { FichaInstagramVista } from './ficha-instagram';

let siguiente = 0;

/**
 * El panel de la ficha de una publicación (specs/008, research R10; FR-001 a FR-008): un `<aside>`
 * **no modal** a la derecha de Contenido. Pide la ficha al abrirse y cada vez que cambia la
 * publicación, y «Actualizar» la pide de nuevo a Meta. La red elige la ficha: la de Instagram de una
 * cuenta, o la de Facebook de una página (historia 3, T040).
 *
 * - Al abrirse, y al cambiar de publicación, el foco va al título, sin mover la página.
 * - Escape o «Cerrar» emiten `cerrar`; devolver el foco a la fila lo hace la página, que la conoce.
 * - Desde 1366 px se queda a la vista junto a la lista mientras se desplaza; por debajo, tapa la lista
 *   fijo a la derecha y a todo el alto, y se cierra igual (FR-003).
 * - «Actualizar» usa `aria-disabled` mientras lee, para que el foco del teclado no se pierda.
 */
@Component({
  selector: 'app-ficha-publicacion',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Icono, FichaInstagramVista, FichaFacebookVista],
  template: `
    <aside
      class="panel"
      [attr.aria-labelledby]="uid + '-eti ' + uid + '-t'"
      [attr.aria-busy]="cargando()"
      (keydown.escape)="escape($event)"
    >
      <header class="cabeza">
        <div class="quien">
          <p class="eti" [id]="uid + '-eti'">Ficha de la publicación</p>
          <h2 [id]="uid + '-t'" tabindex="-1" #cabecera>{{ titulo() }}</h2>
          <p class="cuando">{{ cuando() }}</p>
        </div>
        <button type="button" class="con-icono cerrar" (click)="cerrar.emit()">
          <app-icono nombre="cerrar" />
          Cerrar
        </button>
      </header>

      <div class="barra">
        <p class="lectura" role="status">{{ lectura() }}</p>
        <button
          type="button"
          class="actualizar"
          [attr.aria-disabled]="cargando()"
          (click)="actualizar()"
        >
          {{ cargando() && ficha() ? 'Actualizando…' : 'Actualizar' }}
        </button>
      </div>

      @if (aviso48(); as aviso) {
        <p class="aviso" data-tono="aviso">{{ aviso }}</p>
      }
      @if (avisoCopia(); as aviso) {
        <p class="aviso" data-tono="aviso">{{ aviso }}</p>
      }
      @if (error(); as e) {
        <p class="aviso" data-tono="mal" role="alert">{{ e.texto }}</p>
      }

      @if (fichaFacebook(); as f) {
        <app-ficha-facebook [ficha]="f" />
      } @else if (fichaInstagram(); as f) {
        <app-ficha-instagram [ficha]="f" />
      } @else if (cargando()) {
        <div class="esperando" aria-hidden="true">
          <span class="esqueleto"></span>
          <span class="esqueleto"></span>
          <span class="esqueleto corto"></span>
          <span class="esqueleto alto"></span>
        </div>
      }
    </aside>
  `,
  styles: `
    :host {
      display: block;
      min-width: 0;
    }
    .panel {
      display: grid;
      gap: var(--e-4);
      align-content: start;
      padding: var(--e-4) var(--e-5) var(--e-5);
      background: var(--superficie);
      border: 1px solid var(--borde);
      border-radius: var(--r-md);
      overflow-y: auto;
      overscroll-behavior: contain;
    }
    /* Desde 1366 px: a la vista junto a la lista (FR-003). */
    @media (min-width: 1366px) {
      :host {
        position: sticky;
        top: calc(var(--barra-alto) + var(--e-4));
        align-self: start;
      }
      .panel {
        max-height: calc(100dvh - var(--barra-alto) - var(--e-6));
      }
    }
    /* Por debajo: tapa la lista, fijo a la derecha y a todo el alto. No es modal. */
    @media (max-width: 1365.98px) {
      .panel {
        position: fixed;
        inset: 0 0 0 auto;
        z-index: var(--z-overlay);
        width: min(30rem, 100vw);
        border-radius: 0;
        border-width: 0 0 0 1px;
        box-shadow: var(--sombra-2);
        padding-bottom: calc(var(--e-5) + env(safe-area-inset-bottom));
      }
    }
    .cabeza {
      display: flex;
      align-items: flex-start;
      gap: var(--e-3);
    }
    .quien {
      flex: 1;
      min-width: 0;
    }
    .eti {
      margin: 0;
      font-size: var(--fs-xs);
      font-weight: 600;
      color: var(--acento-texto);
      text-transform: uppercase;
      letter-spacing: 0.06em;
    }
    h2 {
      margin: var(--e-1) 0 0;
      font-size: var(--fs-lg);
      overflow-wrap: anywhere;
    }
    h2:focus {
      outline: none;
    }
    h2:focus-visible {
      outline: 2px solid var(--acento);
      outline-offset: 2px;
    }
    .cuando {
      margin: var(--e-1) 0 0;
      font-size: var(--fs-sm);
      color: var(--texto-sec);
    }
    .cerrar {
      flex: none;
    }
    .barra {
      display: flex;
      align-items: center;
      justify-content: space-between;
      gap: var(--e-3);
      padding-bottom: var(--e-3);
      border-bottom: 1px solid var(--borde);
    }
    .lectura {
      margin: 0;
      font-size: var(--fs-sm);
      color: var(--texto-sec);
    }
    .actualizar[aria-disabled='true'] {
      opacity: 0.45;
      cursor: default;
    }
    .aviso {
      margin: 0;
      padding: var(--e-3) var(--e-4);
      border-radius: var(--r-md);
      border: 1px solid currentColor;
      font-size: var(--fs-sm);
    }
    .aviso[data-tono='aviso'] {
      background: var(--aviso-fondo);
      color: var(--aviso-texto);
    }
    .aviso[data-tono='mal'] {
      background: var(--mal-fondo);
      color: var(--mal-texto);
    }
    .esperando {
      display: grid;
      gap: var(--e-3);
    }
    .esqueleto.corto {
      width: 60%;
    }
    .esqueleto.alto {
      height: 12rem;
    }
  `,
})
export class FichaPublicacion {
  private readonly api = inject(RedesApi);

  /** De qué red es la publicación: decide la ruta y la ficha que se pinta. */
  readonly red = input<Red>('INSTAGRAM');
  /** El `igId` de la cuenta de Instagram o el `paginaId` de la página de Facebook. */
  readonly cuentaId = input.required<string>();
  /** La fila de la lista: da el formato y la fecha mientras llega la ficha. */
  readonly publicacion = input.required<Publicacion | PublicacionFacebook>();
  /** El usuario de la cuenta de Instagram, por si la ficha todavía no llegó. */
  readonly usuario = input<string | undefined>();
  /** El nombre de la página de Facebook, por si la ficha todavía no llegó. */
  readonly paginaNombre = input<string | undefined>();
  readonly cerrar = output<void>();

  readonly ficha = signal<FichaInstagram | FichaFacebook | null>(null);
  protected readonly fichaInstagram = computed(() => {
    const f = this.ficha();
    return f?.red === 'INSTAGRAM' ? f : null;
  });
  protected readonly fichaFacebook = computed(() => {
    const f = this.ficha();
    return f?.red === 'FACEBOOK' ? f : null;
  });
  readonly cargando = signal(false);
  readonly error = signal<AvisoRedes | null>(null);

  protected readonly uid = `ficha-${++siguiente}`;
  private readonly tituloRef = viewChild.required<ElementRef<HTMLElement>>('cabecera');
  /** Solo cuenta la última petición: cambiar rápido de fila no pinta una ficha vieja. */
  private peticion = 0;

  private readonly clave = computed(
    () => `${this.red()}/${this.cuentaId()}/${this.publicacion().id}`,
  );

  /** «Post de @cuenta» en Instagram; «Foto de Klein Merma» en Facebook. */
  protected readonly titulo = computed(() => {
    if (this.red() === 'FACEBOOK') {
      const f = this.fichaFacebook();
      const tipo =
        TIPOS_FACEBOOK[f?.tipo ?? (this.publicacion().tipo as TipoFacebook)] ?? 'Publicación';
      const pagina = f?.paginaNombre ?? this.paginaNombre();
      return pagina ? `${tipo} de ${pagina}` : tipo;
    }
    const f = this.fichaInstagram();
    const tipo = TIPOS[f?.tipo ?? (this.publicacion().tipo as TipoPublicacion)] ?? 'Publicación';
    const usuario = f?.usuario ?? this.usuario();
    return usuario ? `${tipo} de @${usuario}` : tipo;
  });

  private readonly publicadaEn = computed(
    () => this.ficha()?.publicadaEn ?? this.publicacion().publicadaEn,
  );

  protected readonly cuando = computed(() => {
    const p = this.publicadaEn();
    return p ? `Publicada el ${fechaDePublicacion(p)}` : 'Sin fecha de publicación';
  });

  protected readonly lectura = computed(() => {
    const f = this.ficha();
    if (this.cargando() && !f) return 'Leyendo la ficha en Meta…';
    if (this.cargando()) return 'Pidiendo las cifras de nuevo a Meta…';
    return f?.generadoEn ? `Datos de Meta del ${fechaHoraLima(f.generadoEn)}` : '';
  });

  /** FR-008: lo calcula la consola, así vale también para una copia. */
  protected readonly aviso48 = computed(() => avisoMenosDe48Horas(this.publicadaEn()));

  protected readonly avisoCopia = computed(() => {
    const f = this.ficha();
    return f?.copia
      ? `Es la última copia guardada, del ${fechaHoraLima(f.generadoEn)}, porque Meta no respondió: ${f.copiaMotivo ?? 'sin motivo'}.`
      : null;
  });

  constructor() {
    effect(() => {
      const red = this.red();
      const cuentaId = this.cuentaId();
      const id = this.publicacion().id;
      untracked(() => void this.cargar(red, cuentaId, id, false));
    });
    afterRenderEffect(() => {
      this.clave();
      untracked(() => this.tituloRef().nativeElement.focus({ preventScroll: true }));
    });
  }

  actualizar(): void {
    if (this.cargando()) return;
    void this.cargar(this.red(), this.cuentaId(), this.publicacion().id, true);
  }

  protected escape(evento: Event): void {
    evento.preventDefault();
    this.cerrar.emit();
  }

  private async cargar(red: Red, cuentaId: string, id: string, actualizar: boolean): Promise<void> {
    const esta = ++this.peticion;
    if (!actualizar) this.ficha.set(null);
    this.cargando.set(true);
    this.error.set(null);
    try {
      const ficha =
        red === 'FACEBOOK'
          ? await this.api.fichaFacebook(cuentaId, id, actualizar)
          : await this.api.fichaInstagram(cuentaId, id, actualizar);
      if (esta !== this.peticion) return;
      this.ficha.set(ficha);
    } catch (e) {
      if (esta !== this.peticion) return;
      this.error.set(avisoDeError(e));
    } finally {
      if (esta === this.peticion) this.cargando.set(false);
    }
  }
}
