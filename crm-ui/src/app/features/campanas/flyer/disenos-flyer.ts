import { NgTemplateOutlet } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import {
  ChangeDetectionStrategy,
  Component,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import { DomSanitizer, type SafeHtml } from '@angular/platform-browser';
import type { Diseno, FlyerVista, VersionFlyer } from '../../../core/api/models';
import { SettingsStore } from '../../../core/settings/settings-store';
import { FlyerService, nuevaPeticion } from './flyer.service';
import { componerVersion } from './para-plantilla';
import type { FormatoFlyer } from './plantilla';
import { PIEZAS, avisoDeError, nombreDeDiseno, type Aviso } from './textos-flyer';

/** Los cuatro diseños de la 003, en el orden en que salen al generar (FR-038, R20). */
const DISENOS: Diseno[] = PIEZAS.map((p) => p.diseno);

/** «Dorado»: el nombre del diseño, para leerlo solo bajo su miniatura. */
function nombreDe(d: Diseno): string {
  const n = nombreDeDiseno(d);
  return n.charAt(0).toUpperCase() + n.slice(1);
}

/**
 * La pestaña Diseños de la pantalla del flyer (specs/005, T009; FR-108, FR-128, R7): los cuatro
 * diseños con el texto de la versión abierta, compuestos en el navegador en el formato elegido y sin
 * red, con el de la versión marcado.
 *
 * - **Elegir otro** crea una versión nueva con el mismo texto, la misma dirección de foto y el mismo
 *   ángulo, hecha por una persona y sin IA (`FlyerService.otroDiseno`), firmada con el nombre de
 *   Ajustes. La de partida no cambia. El suyo no se puede elegir: no cambiaría nada.
 * - **Reintentar** el mismo diseño de la misma versión tras un fallo repite el `idPeticion`, para que
 *   el servidor no cree dos versiones (FR-033 de la 003). Un acierto lo olvida.
 * - **Al crearla** sale por `creada`; el panel la abre en el lienzo. Si salió con hallazgos, o si la
 *   base estaba en uso y la nueva pasó a estarlo (la regla de la corrección a mano), se avisa aquí.
 * - **En una campaña archivada** los diseños solo se ven (FR-035 de la 003).
 */
@Component({
  selector: 'app-disenos-flyer',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [NgTemplateOutlet],
  template: `
    @let v = version();
    <p class="nota">
      @if (archivada()) {
        Campaña archivada: los diseños se ven, pero no se crea ninguna versión.
      } @else {
        El mismo texto de la v{{ v.numero }} en otro diseño, sin IA. Se guarda como versión nueva:
        la v{{ v.numero }} no cambia.
      }
    </p>

    <ul class="disenos" aria-label="Diseños">
      @for (d of piezas(); track d.id) {
        <li>
          @if (archivada()) {
            <div
              class="miniatura"
              [class.marcada]="d.marcada"
              [attr.aria-current]="d.marcada ? 'true' : null"
            >
              <ng-container *ngTemplateOutlet="pieza; context: { $implicit: d }" />
            </div>
          } @else {
            <button
              type="button"
              class="miniatura"
              [class.marcada]="d.marcada"
              [attr.aria-current]="d.marcada ? 'true' : null"
              [attr.aria-disabled]="d.marcada || !!creando() ? 'true' : null"
              (click)="elegir(d.id)"
            >
              <ng-container *ngTemplateOutlet="pieza; context: { $implicit: d }" />
            </button>
          }
        </li>
      }
    </ul>

    @if (avisoVisible(); as a) {
      <p
        class="caja"
        [class.ok]="a.tono === 'ok'"
        [class.aviso]="a.tono === 'aviso'"
        [class.mal]="a.tono === 'mal'"
        [attr.role]="a.tono === 'mal' ? 'alert' : 'status'"
      >
        {{ a.texto }}
      </p>
    }

    <ng-template #pieza let-d>
      <span class="lienzo" aria-hidden="true" [innerHTML]="d.svg"></span>
      <strong>{{ d.nombre }}</strong>
      @if (creando() === d.id) {
        <span class="estado" data-tono="info">Creando…</span>
      } @else if (d.marcada) {
        <span class="estado" data-tono="ok">El de la v{{ v.numero }}</span>
      }
    </ng-template>
  `,
  styleUrl: '../campanas.css',
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--e-3);
    }
    .disenos {
      list-style: none;
      margin: 0;
      padding: 0;
      display: grid;
      grid-template-columns: repeat(2, minmax(0, 1fr));
      gap: var(--e-3);
    }
    .miniatura {
      width: 100%;
      min-height: 2.5rem;
      display: grid;
      gap: var(--e-1);
      justify-items: start;
      align-content: start;
      padding: var(--e-2);
      text-align: left;
      font: inherit;
      color: var(--texto);
      background: var(--superficie);
      border: 2px solid var(--borde);
      border-radius: var(--r-md);
    }
    button.miniatura {
      cursor: pointer;
    }
    button.miniatura:hover:not([aria-disabled='true']) {
      border-color: var(--borde-fuerte);
    }
    /* El suyo y, mientras se crea otro, los cuatro: no se atenúan como un botón ocupado. */
    button.miniatura[aria-disabled='true'] {
      opacity: 1;
      cursor: default;
      pointer-events: auto;
    }
    .miniatura.marcada {
      border-color: var(--tinta);
    }
    .miniatura:focus-visible {
      outline: 3px solid var(--tinta);
      outline-offset: 2px;
    }
    .lienzo {
      display: block;
      width: 100%;
      border-radius: var(--r-sm);
      overflow: hidden;
    }
    .lienzo ::ng-deep svg {
      display: block;
      width: 100%;
      height: auto;
    }
    strong {
      font-size: var(--fs-base);
      font-weight: 600;
    }
    @media (pointer: coarse), (max-width: 40rem) {
      .miniatura {
        min-height: 2.75rem;
      }
    }
  `,
})
export class DisenosFlyer {
  readonly campanaId = input.required<string>();
  /** El flyer de la campaña: los datos, la marca, la foto, si está archivada y cuál está en uso. */
  readonly vista = input.required<FlyerVista>();
  /** La versión abierta en el lienzo: su texto se compone en los cuatro diseños. */
  readonly version = input.required<VersionFlyer>();
  /** El formato que se ve en el lienzo. */
  readonly formato = input<FormatoFlyer>('vertical');
  /** La foto y el fondo ya leídos, como `data:`: las miniaturas no piden nada. */
  readonly foto = input<string | null>(null);
  readonly fondo = input<string | null>(null);

  /** La versión nueva en el diseño elegido, para abrirla en el lienzo. */
  readonly creada = output<VersionFlyer>();

  private readonly flyer = inject(FlyerService);
  private readonly ajustes = inject(SettingsStore);
  private readonly sanitizer = inject(DomSanitizer);

  protected readonly archivada = computed(() => !!this.vista().archivada);
  /** El diseño que se está creando, o null. */
  protected readonly creando = signal<Diseno | null>(null);
  /** El último aviso y las versiones con las que vale: la base y, si salió, la nueva. */
  private readonly aviso = signal<{ aviso: Aviso; versiones: string[] } | null>(null);
  /** El último intento fallido, para repetir su `idPeticion` si se reintenta lo mismo. */
  private pendiente: { versionId: string; diseno: Diseno; idPeticion: string } | null = null;

  /** El aviso solo mientras se ve la versión de la que habla: abrir otra lo deja atrás. */
  protected readonly avisoVisible = computed(() => {
    const a = this.aviso();
    const id = this.version().id;
    return a && id && a.versiones.includes(id) ? a.aviso : null;
  });

  protected readonly piezas = computed(() => {
    const vista = this.vista();
    const v = this.version();
    if (!v.contenido) {
      return [];
    }
    const imagen = { foto: this.foto(), fondo: this.fondo() };
    const suyo = v.diseno ?? 'EDITORIAL';
    return DISENOS.map((d) => ({
      id: d,
      nombre: nombreDe(d),
      marcada: d === suyo,
      svg: this.sanitizer.bypassSecurityTrustHtml(
        componerVersion(vista, v.contenido!, imagen, this.formato(), d),
      ) as SafeHtml,
    }));
  });

  protected async elegir(diseno: Diseno): Promise<void> {
    const base = this.version();
    if (this.archivada() || this.creando() || !base.id || diseno === (base.diseno ?? 'EDITORIAL')) {
      return;
    }
    const p = this.pendiente;
    const idPeticion =
      p && p.versionId === base.id && p.diseno === diseno ? p.idPeticion : nuevaPeticion();
    this.pendiente = { versionId: base.id, diseno, idPeticion };
    const baseEnUso = base.id === this.vista().versionEnUso?.id;
    this.creando.set(diseno);
    this.aviso.set(null);
    try {
      const nueva = await this.flyer.otroDiseno(
        this.campanaId(),
        base.id,
        diseno,
        this.ajustes.staffUsuario().trim() || null,
        idPeticion,
      );
      this.pendiente = null;
      const aviso = avisoDeNueva(base, nueva, baseEnUso);
      this.aviso.set(aviso ? { aviso, versiones: [base.id, nueva.id ?? ''] } : null);
      this.creada.emit(nueva);
    } catch (e) {
      this.aviso.set({ aviso: avisoDeFallo(e, base, diseno), versiones: [base.id] });
    } finally {
      this.creando.set(null);
    }
  }
}

/**
 * Lo que se dice de la versión nueva (FR-108): si salió con hallazgos y, si la base estaba en uso,
 * si la nueva pasó a estarlo. Es la regla del servidor para la corrección a mano: la nueva entra en
 * uso solo si sale sin hallazgos. Null si no hay nada que decir.
 */
function avisoDeNueva(base: VersionFlyer, nueva: VersionFlyer, baseEnUso: boolean): Aviso | null {
  if (nueva.bloqueada) {
    return {
      tono: 'aviso',
      texto: baseEnUso
        ? `La v${nueva.numero} salió con hallazgos: la v${base.numero} sigue en uso hasta que la v${nueva.numero} quede sin hallazgos.`
        : `La v${nueva.numero} salió con hallazgos: corrígelos o descártalos con un motivo antes de ponerla en uso.`,
    };
  }
  return baseEnUso
    ? {
        tono: 'ok',
        texto: `La v${nueva.numero} pasó a estar en uso en lugar de la v${base.numero}.`,
      }
    : null;
}

/** El 422 es «el mismo diseño» y el 409, la campaña archivada (R7); si el servidor lo explica, manda su texto. */
function avisoDeFallo(e: unknown, base: VersionFlyer, diseno: Diseno): Aviso {
  const accion = `crear la versión en el diseño ${nombreDeDiseno(diseno)}`;
  if (e instanceof HttpErrorResponse && !(e.error as { detail?: string } | null)?.detail) {
    if (e.status === 422) {
      return {
        tono: 'aviso',
        texto: `La v${base.numero} ya está en el diseño ${nombreDeDiseno(diseno)}.`,
      };
    }
    if (e.status === 409) {
      return { tono: 'aviso', texto: 'La campaña está archivada: su flyer no se puede cambiar.' };
    }
  }
  return avisoDeError(e, accion);
}
