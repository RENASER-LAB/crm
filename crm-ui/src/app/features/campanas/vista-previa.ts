import { Component, DestroyRef, Directive, ElementRef, afterNextRender, computed, effect, inject, input, output, signal } from '@angular/core';
import { DomSanitizer, SafeHtml } from '@angular/platform-browser';
import { CampanasApi } from '../../core/campanas/campanas-api';
import { errorLegible } from '../../core/eventos/gestion-eventos';

/** Emite el ancho del elemento cada vez que cambia. Sin `ResizeObserver` (tests), no emite. */
@Directive({ selector: '[appAncho]' })
export class MedirAncho {
  readonly appAncho = output<number>();

  constructor() {
    const el = inject(ElementRef<HTMLElement>).nativeElement as HTMLElement;
    const destroy = inject(DestroyRef);
    afterNextRender(() => {
      if (typeof ResizeObserver === 'undefined') return;
      const ro = new ResizeObserver(([e]) => this.appAncho.emit(e.contentRect.width));
      ro.observe(el);
      destroy.onDestroy(() => ro.disconnect());
    });
  }
}

export type ModoVista = 'escritorio' | 'movil' | 'ambos';

/** El sandbox de la vista previa. Sin `allow-same-origin`: el HTML queda en un origen opaco. */
export const SANDBOX = 'allow-scripts allow-forms';

const MARCOS = {
  escritorio: { ancho: 1280, alto: 800 },
  movil: { ancho: 390, alto: 844 },
} as const;

/**
 * La landing como la verá la gente, en escritorio (1280 px, escalado al ancho disponible) y en
 * móvil (390 px).
 *
 * Seguridad (FR-007, research §R5): el HTML de diseño trae sus propios scripts y se pinta en un
 * `<iframe sandbox="allow-scripts allow-forms" srcdoc>` **sin** `allow-same-origin`. El iframe
 * queda en un origen opaco: sus scripts corren (la landing se ve viva), pero no pueden leer el
 * `localStorage` de la consola, ni la clave del panel, ni llamar a `/api` con ella. Además, el
 * servidor monta el HTML en modo vista previa: el formulario no registra a nadie.
 *
 * El `sandbox` es un atributo estático a propósito: Angular no deja enlazarlo, y así nadie puede
 * relajarlo en tiempo de ejecución. El test `vista-previa.spec.ts` lo comprueba.
 */
@Component({
  selector: 'app-vista-previa',
  imports: [MedirAncho],
  template: `
    <div class="cabecera">
      <div class="conmutador" role="group" aria-label="Tamaño de la vista previa">
        @for (m of modos; track m.valor) {
          <button type="button" class="chip" [class.activo]="modo() === m.valor" [attr.aria-pressed]="modo() === m.valor"
                  (click)="modo.set(m.valor)">{{ m.etiqueta }}</button>
        }
      </div>
      <span class="muted nota">Versión {{ version() }} · aquí el formulario no registra a nadie</span>
    </div>

    @if (error()) {
      <p class="caja mal" role="alert">{{ error() }}
        <button type="button" class="enlace" (click)="cargar()">Reintentar</button></p>
    } @else if (!html()) {
      <p class="muted nota cargando">Cargando la vista previa…</p>
    } @else {
      <div class="marcos" [attr.data-modo]="modo()">
        @if (modo() !== 'movil') {
          <figure class="marco escritorio">
            <figcaption class="etiqueta">Escritorio · 1280 px</figcaption>
            <div class="ventana" (appAncho)="anchoEscritorio.set($event)"
                 [style.max-width.px]="marcos.escritorio.ancho" [style.height.px]="marcos.escritorio.alto * escalaEscritorio()">
              <iframe sandbox="allow-scripts allow-forms" [srcdoc]="html()" title="Vista previa en escritorio"
                      referrerpolicy="no-referrer" [width]="marcos.escritorio.ancho" [height]="marcos.escritorio.alto"
                      [style.transform]="'scale(' + escalaEscritorio() + ')'"></iframe>
            </div>
          </figure>
        }
        @if (modo() !== 'escritorio') {
          <figure class="marco movil">
            <figcaption class="etiqueta">Móvil · 390 px</figcaption>
            <div class="ventana telefono" (appAncho)="anchoMovil.set($event)"
                 [style.max-width.px]="marcos.movil.ancho" [style.height.px]="marcos.movil.alto * escalaMovil()">
              <iframe sandbox="allow-scripts allow-forms" [srcdoc]="html()" title="Vista previa en móvil"
                      referrerpolicy="no-referrer" [width]="marcos.movil.ancho" [height]="marcos.movil.alto"
                      [style.transform]="'scale(' + escalaMovil() + ')'"></iframe>
            </div>
          </figure>
        }
      </div>
    }
  `,
  styleUrl: './campanas.css',
  styles: `
    .conmutador { display: inline-flex; flex-wrap: wrap; gap: var(--e-1); }
    .cargando { padding: var(--e-5) 0; text-align: center; }
    .marcos { display: flex; flex-wrap: wrap; gap: var(--e-4); align-items: flex-start; margin-top: var(--e-3); }
    .marco { margin: 0; display: flex; flex-direction: column; gap: var(--e-1); min-width: 0; }
    .marco.escritorio { flex: 1 1 28rem; }
    .marco.movil { flex: 0 1 390px; }
    .marcos[data-modo='movil'] .marco.movil { margin: 0 auto; }
    .ventana { position: relative; width: 100%; overflow: hidden; border: 1px solid var(--borde-fuerte); border-radius: var(--r-sm); background: #fff; }
    .ventana.telefono { border-radius: 22px; border-width: 6px; border-color: var(--c-800); }
    iframe { position: absolute; top: 0; left: 0; border: 0; transform-origin: 0 0; background: #fff; }
  `,
})
export class VistaPrevia {
  private readonly api = inject(CampanasApi);
  private readonly sanitizer = inject(DomSanitizer);

  readonly varianteId = input.required<string>();
  readonly version = input.required<number>();

  protected readonly marcos = MARCOS;
  protected readonly modos: readonly { valor: ModoVista; etiqueta: string }[] = [
    { valor: 'escritorio', etiqueta: 'Escritorio' },
    { valor: 'movil', etiqueta: 'Móvil' },
    { valor: 'ambos', etiqueta: 'Ambos' },
  ];
  /** En el celular, lo útil de entrada es ver el móvil. */
  protected readonly modo = signal<ModoVista>(esPantallaChica() ? 'movil' : 'ambos');
  protected readonly html = signal<SafeHtml | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly anchoEscritorio = signal<number>(MARCOS.escritorio.ancho);
  protected readonly anchoMovil = signal<number>(MARCOS.movil.ancho);
  protected readonly escalaEscritorio = computed(() => escala(this.anchoEscritorio(), MARCOS.escritorio.ancho));
  protected readonly escalaMovil = computed(() => escala(this.anchoMovil(), MARCOS.movil.ancho));

  constructor() {
    effect(() => {
      this.varianteId();
      this.version();
      void this.cargar();
    });
  }

  protected async cargar(): Promise<void> {
    const id = this.varianteId();
    const n = this.version();
    this.html.set(null);
    this.error.set(null);
    try {
      const texto = await this.api.vistaPrevia(id, n);
      if (id !== this.varianteId() || n !== this.version()) return;
      // Se marca como confiable solo para meterlo en el srcdoc de un iframe sin allow-same-origin:
      // ahí sus scripts no alcanzan nada de la consola. Nunca se inserta en el DOM de la consola.
      this.html.set(this.sanitizer.bypassSecurityTrustHtml(texto));
    } catch (e) {
      this.error.set(errorLegible(e, 'No se pudo cargar la vista previa.'));
    }
  }
}

function escala(disponible: number, nativo: number): number {
  return disponible > 0 ? Math.min(1, disponible / nativo) : 1;
}

function esPantallaChica(): boolean {
  return typeof matchMedia === 'function' && matchMedia('(max-width: 48rem)').matches;
}
