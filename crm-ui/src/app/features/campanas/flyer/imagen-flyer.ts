import { DOCUMENT } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import {
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import type { FlyerVista, ImagenFlyer as Imagen } from '../../../core/api/models';
import { SettingsStore } from '../../../core/settings/settings-store';
import { FlyerService } from './flyer.service';
import { rescatarFoco } from './foco';

/** Lo que se dice si no se pudo cambiar la imagen. El 409 y el 422 ya traen el motivo en claro. */
export function avisoDeImagen(e: unknown): string {
  if (e instanceof HttpErrorResponse) {
    const detalle = (e.error as { detail?: string } | null)?.detail;
    if ((e.status === 409 || e.status === 422) && detalle) {
      return detalle;
    }
    if (e.status === 0) {
      return 'No hay conexión con el CRM: el flyer sigue con la imagen que tenía.';
    }
  }
  return 'No se pudo cambiar la imagen del flyer. Vuelve a intentarlo.';
}

/**
 * «El flyer usa:» (specs/005, FR-130, T043): elegir entre la foto subida y la imagen con IA. Las dos
 * se conservan y se puede cambiar cuando se quiera. Va arriba de la pestaña Foto, sobre la foto y el
 * fondo con IA, en un componente propio para no mezclarlo con subir ni con generar.
 *
 * - Dos radios nativos en un `fieldset`, cada uno con su miniatura; el que no existe se ve
 *   desactivado y dice qué falta. Sin ninguna de las dos imágenes no se muestra.
 * - Elegir llama al servidor y entrega el flyer tal como queda (`cambio`); si falla, vuelve a marcar
 *   la que estaba y dice por qué.
 * - Campaña archivada: solo se ve cuál usa.
 */
@Component({
  selector: 'app-imagen-flyer',
  template: `
    @if (hayFoto() || hayFondo()) {
      <fieldset class="eleccion" [disabled]="archivada() || guardando()">
        <legend>El flyer usa:</legend>
        <div class="opciones">
          @for (o of opciones(); track o.id) {
            <label class="opcion" [class.marcada]="marcada() === o.id" [class.sin]="!o.hay">
              <input
                type="radio"
                name="imagen-flyer"
                [value]="o.id"
                [checked]="marcada() === o.id"
                [disabled]="!o.hay"
                (change)="elegir(o.id)"
              />
              @if (o.uri) {
                <img [src]="o.uri" alt="" class="miniatura" />
              } @else {
                <span class="miniatura vacia" aria-hidden="true"></span>
              }
              <span class="texto">
                <span class="nombre">{{ o.nombre }}</span>
                @if (!o.hay) {
                  <small class="nota">{{ o.falta }}</small>
                }
              </span>
            </label>
          }
        </div>
        @if (archivada()) {
          <p class="nota">Campaña archivada: se ve cuál usa, pero no se cambia.</p>
        }
      </fieldset>
      @if (aviso(); as a) {
        <p class="caja mal" role="alert">{{ a }}</p>
      }
    }
  `,
  styleUrl: '../campanas.css',
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--e-2);
    }
    :host:empty {
      display: none;
    }
    .eleccion {
      margin: 0;
      padding: 0;
      border: 0;
      min-width: 0;
    }
    legend {
      padding: 0;
      margin-bottom: var(--e-2);
      font-size: 1rem;
      font-weight: 650;
    }
    .opciones {
      display: flex;
      flex-wrap: wrap;
      gap: var(--e-2);
    }
    .opcion {
      display: flex;
      align-items: center;
      gap: var(--e-2);
      flex: 1 1 11rem;
      min-height: 44px;
      padding: var(--e-2) var(--e-3);
      border: 1px solid var(--borde-fuerte);
      border-radius: var(--r-md);
      background: var(--superficie);
      font-size: 0.875rem;
      cursor: pointer;
    }
    .opcion:hover {
      border-color: var(--tinta);
    }
    .opcion.marcada {
      border-color: var(--tinta);
      background: var(--acento-suave);
    }
    .opcion.sin {
      cursor: not-allowed;
      color: var(--texto-sec);
      background: var(--superficie-2);
      border-style: dashed;
    }
    .opcion:has(input:focus-visible) {
      outline: 2px solid var(--tinta);
      outline-offset: 2px;
    }
    .opcion input {
      width: 1.125rem;
      height: 1.125rem;
      margin: 0;
      flex: none;
    }
    .miniatura {
      width: 40px;
      height: 50px;
      flex: none;
      object-fit: cover;
      border-radius: var(--r-sm);
      border: 1px solid var(--borde);
    }
    .miniatura.vacia {
      background: var(--superficie-2);
      border-style: dashed;
    }
    .texto {
      display: flex;
      flex-direction: column;
      min-width: 0;
    }
    .nombre {
      font-weight: 600;
    }
    .opcion.marcada .nombre {
      font-weight: 700;
    }
    fieldset:disabled .opcion {
      cursor: default;
    }
  `,
})
export class ImagenFlyer {
  readonly campanaId = input.required<string>();
  /** La imagen que usa el flyer ahora (la efectiva de la vista); null si no hay ninguna. */
  readonly elegida = input<Imagen | null>(null);
  readonly hayFoto = input(false);
  readonly hayFondo = input(false);
  /** Las miniaturas en `data:`, las mismas que compone la pantalla; null mientras cargan. */
  readonly foto = input<string | null>(null);
  readonly fondo = input<string | null>(null);
  readonly archivada = input(false);

  /** El flyer tal como queda tras elegir. */
  readonly cambio = output<FlyerVista>();

  private readonly flyer = inject(FlyerService);
  private readonly ajustes = inject(SettingsStore);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly documento = inject(DOCUMENT);
  private readonly injector = inject(Injector);

  protected readonly guardando = signal(false);
  protected readonly aviso = signal<string | null>(null);
  /** La que se acaba de pulsar, mientras responde el servidor; si falla, vuelve a la elegida. */
  private readonly pendiente = signal<Imagen | null>(null);
  protected readonly marcada = computed(() => this.pendiente() ?? this.elegida());

  protected readonly opciones = computed(() => [
    {
      id: 'FOTO' as const,
      nombre: 'Foto subida',
      hay: this.hayFoto(),
      uri: this.hayFoto() ? this.foto() : null,
      falta: 'Aún no hay foto: súbela abajo.',
    },
    {
      id: 'FONDO' as const,
      nombre: 'Imagen con IA',
      hay: this.hayFondo(),
      uri: this.hayFondo() ? this.fondo() : null,
      falta: 'Aún no hay imagen con IA: genérala abajo.',
    },
  ]);

  protected async elegir(imagen: Imagen): Promise<void> {
    if (this.guardando() || this.archivada() || imagen === this.elegida()) {
      return;
    }
    this.pendiente.set(imagen);
    this.guardando.set(true);
    this.aviso.set(null);
    try {
      const actor = this.ajustes.staffUsuario().trim() || null;
      this.cambio.emit(await this.flyer.elegirImagen(this.campanaId(), imagen, actor));
    } catch (e) {
      this.aviso.set(avisoDeImagen(e));
      // El radio pulsado quedó marcado en el navegador: se vuelve a marcar la que sigue en uso.
      for (const r of this.host.nativeElement.querySelectorAll<HTMLInputElement>(
        'input[name="imagen-flyer"]',
      )) {
        r.checked = r.value === this.elegida();
      }
    } finally {
      this.pendiente.set(null);
      this.guardando.set(false);
      // Mientras guarda, los radios se desactivan y el foco se pierde: vuelve al marcado (T035).
      afterNextRender(
        () =>
          rescatarFoco(
            this.documento,
            this.host.nativeElement.querySelector('input[name="imagen-flyer"]:checked'),
          ),
        { injector: this.injector },
      );
    }
  }
}
