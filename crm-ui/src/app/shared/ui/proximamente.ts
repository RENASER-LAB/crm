import { Overlay, OverlayRef } from '@angular/cdk/overlay';
import { TemplatePortal } from '@angular/cdk/portal';
import {
  ChangeDetectionStrategy,
  Component,
  DestroyRef,
  ElementRef,
  TemplateRef,
  ViewContainerRef,
  inject,
  input,
  signal,
  viewChild,
} from '@angular/core';

/**
 * Algo que el CRM todavía no hace (Llamadas, Tickets, «Crear contacto»…), visible pero sin
 * abrir nada (specs/004, FR-004). No es un botón `disabled`: así se puede enfocar y pulsar, y al
 * pulsarlo sale un globo al lado que lo dice, en vez de un control muerto que no explica nada.
 *
 * El globo va en el overlay del CDK para que no lo recorte el lateral, se anuncia a los lectores
 * de pantalla y se cierra solo, con Esc o al pulsar fuera. Nunca promete una fecha.
 */

/** Cuánto se queda el globo a la vista. */
export const DURACION_AVISO_MS = 4000;

let siguiente = 0;

@Component({
  selector: 'app-proximamente',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <button #boton type="button" class="proximamente" aria-disabled="true"
            [attr.aria-describedby]="abierto() ? idAviso : null" (click)="avisar()" (keydown.escape)="cerrar()">
      <ng-content />
      @if (mostrarEtiqueta()) { <span class="etiqueta">Próximamente</span> }
    </button>
    <ng-template #globo>
      <div class="globo-proximamente" role="status" [id]="idAviso">{{ nombre() }} todavía no está en el CRM.</div>
    </ng-template>
  `,
  styles: `
    :host { display: block; min-width: 0; }
    /* Quien lo usa puede ajustar el hueco, la alineación, el alto y la opacidad con estas
       variables (el lateral lo alinea con sus ítems y lo centra al plegarse; la hoja del
       celular le da los 44 px de un control táctil). */
    .proximamente {
      display: flex;
      align-items: center;
      justify-content: var(--proximamente-justificar, flex-start);
      gap: var(--proximamente-gap, var(--e-2));
      width: 100%;
      min-height: var(--proximamente-alto, 2.5rem);
      padding: 0;
      border: 0;
      background: transparent;
      color: inherit;
      font: inherit;
      text-align: left;
      cursor: not-allowed;
      opacity: var(--proximamente-opacidad, 0.85);
    }
    /* Los botones globales se aclaran al pasar y se hunden al pulsar: este no hace nada, así
       que no debe parecer que sí. El fondo al pasar lo pone, si quiere, quien lo usa. */
    .proximamente:hover,
    .proximamente:active {
      background: transparent;
      transform: none;
    }
    .etiqueta {
      margin-left: auto;
      padding: 0.05rem 0.45rem;
      border-radius: var(--r-full);
      border: 1px solid currentColor;
      font-size: var(--fs-xs);
      font-weight: 550;
      white-space: nowrap;
    }
    /* El globo vive en el overlay, fuera del componente, pero conserva su encapsulado. Tinta
       invertida: se lee igual sobre el lateral marino que sobre el área clara. */
    .globo-proximamente {
      max-width: 18rem;
      padding: var(--e-2) var(--e-3);
      border-radius: var(--r-md);
      background: var(--texto);
      color: var(--superficie);
      font-size: var(--fs-sm);
      line-height: 1.4;
      box-shadow: var(--sombra-2);
    }
  `,
})
export class Proximamente {
  /** Lo que todavía no existe, como se lee en el aviso: «Llamadas». */
  readonly nombre = input.required<string>();
  readonly mostrarEtiqueta = input(true);

  protected readonly abierto = signal(false);
  protected readonly idAviso = `proximamente-${++siguiente}`;

  private readonly overlay = inject(Overlay);
  private readonly vista = inject(ViewContainerRef);
  private readonly boton = viewChild.required<ElementRef<HTMLButtonElement>>('boton');
  private readonly globo = viewChild.required<TemplateRef<unknown>>('globo');
  private ref: OverlayRef | null = null;
  private temporizador: ReturnType<typeof setTimeout> | null = null;

  constructor() {
    inject(DestroyRef).onDestroy(() => this.cerrar());
  }

  protected avisar(): void {
    this.cerrar();
    const posicion = this.overlay
      .position()
      .flexibleConnectedTo(this.boton())
      .withPositions([
        { originX: 'end', originY: 'center', overlayX: 'start', overlayY: 'center', offsetX: 8 },
        { originX: 'start', originY: 'bottom', overlayX: 'start', overlayY: 'top', offsetY: 6 },
      ]);
    this.ref = this.overlay.create({ positionStrategy: posicion, scrollStrategy: this.overlay.scrollStrategies.close() });
    this.ref.attach(new TemplatePortal(this.globo(), this.vista));
    this.ref.outsidePointerEvents().subscribe(() => this.cerrar());
    this.ref.keydownEvents().subscribe((e) => e.key === 'Escape' && this.cerrar());
    this.abierto.set(true);
    this.temporizador = setTimeout(() => this.cerrar(), DURACION_AVISO_MS);
  }

  protected cerrar(): void {
    if (this.temporizador) clearTimeout(this.temporizador);
    this.temporizador = null;
    this.ref?.dispose();
    this.ref = null;
    this.abierto.set(false);
  }
}
