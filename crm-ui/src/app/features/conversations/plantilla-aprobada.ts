import { Component, OnInit, computed, inject, input, output, signal } from '@angular/core';
import { BandejaApi, ContenidoEnvio, PlantillaDisponible, falloDe } from '../../core/conversaciones/bandeja-api';
import { textoDeFallo } from './presentacion';

export type ContenidoPlantilla = Extract<ContenidoEnvio, { type: 'template' }>;

/** `recordatorio_evento` → `Recordatorio evento`; una variable `1` → `Dato 1`. */
export function nombrePlantilla(nombre: string): string {
  const t = nombre.replace(/[_-]+/g, ' ').trim();
  return t ? t.charAt(0).toUpperCase() + t.slice(1) : nombre;
}
export function nombreVariable(variable: string): string {
  return /^\d+$/.test(variable) ? `Dato ${variable}` : nombrePlantilla(variable);
}

/**
 * Escribir con la ventana de 24 horas cerrada (spec 011, FR-002 y escenario 1.3): WhatsApp solo deja
 * mandar una plantilla aprobada. Aquí se elige una de las plantillas de ATENCIÓN que el bot tiene
 * aprobadas (`/api/bandeja/plantillas`) y se llenan sus datos. Ninguna de las dos aplicaciones lo
 * tenía: la bandeja aparte solo decía «espera un nuevo mensaje».
 *
 * No envía nada por su cuenta: entrega el contenido a `responder.ts`, que lo manda con la misma
 * prueba de la toma, la misma clave de idempotencia y los mismos avisos que un texto.
 */
@Component({
  selector: 'app-plantilla-aprobada',
  template: `
    <section class="plantillas" aria-label="Plantillas aprobadas">
      @switch (estado()) {
        @case ('cargando') {
          <p class="nota" aria-live="polite">Cargando las plantillas aprobadas…</p>
        }
        @case ('error') {
          <p class="nota mala" role="alert">{{ error() }}</p>
          <button type="button" (click)="cargar()">Volver a intentar</button>
        }
        @default {
          @if (plantillas().length === 0) {
            <p class="nota">
              No hay plantillas de atención aprobadas. Pide a quien administra el WhatsApp que apruebe una;
              mientras tanto, si es urgente, llámale.
            </p>
          } @else {
            <fieldset>
              <legend>Elige la plantilla</legend>
              @for (p of plantillas(); track p.name + p.language) {
                <label class="opcion">
                  <input type="radio" name="plantilla" [checked]="elegida() === p" (change)="elegir(p)" [disabled]="bloqueado()" />
                  <span>{{ nombre(p.name) }}</span>
                  <span class="idioma">{{ p.language }}</span>
                </label>
              }
            </fieldset>
            @if (elegida(); as p) {
              @for (v of p.variables; track v) {
                <label class="dato">
                  <span>{{ variable(v) }}</span>
                  <input type="text" [value]="valores()[v] ?? ''" (input)="poner(v, $event)" [disabled]="bloqueado()"
                         maxlength="1000" [attr.aria-label]="variable(v)" />
                </label>
              }
              <button type="button" class="primary enviar" (click)="enviar()" [disabled]="!lista() || bloqueado()">
                {{ enviando() ? 'Enviando…' : 'Enviar plantilla' }}
              </button>
            }
          }
        }
      }
    </section>
  `,
  styles: `
    :host { display: block; }
    .plantillas { display: grid; gap: var(--e-2); }
    fieldset { display: grid; gap: var(--e-1); margin: 0; padding: 0; border: 0; }
    legend { margin-bottom: var(--e-1); font-size: var(--fs-sm); font-weight: 600; }
    .opcion {
      display: flex;
      align-items: center;
      gap: var(--e-2);
      min-height: 2.75rem;
      padding: 0 var(--e-3);
      border: 1px solid var(--borde);
      border-radius: var(--r-md);
      cursor: pointer;
    }
    .opcion:has(input:checked) { border-color: var(--acento); background: var(--acento-suave); }
    .idioma { margin-left: auto; font-size: var(--fs-xs); color: var(--texto-sec); }
    .dato { display: grid; gap: 2px; font-size: var(--fs-sm); }
    .dato input { width: 100%; }
    .nota { margin: 0; font-size: var(--fs-sm); color: var(--texto-sec); }
    .nota.mala { color: var(--peligro); font-weight: 600; }
    .enviar { justify-self: end; min-height: 2.75rem; padding: 0 var(--e-5); }
  `,
})
export class PlantillaAprobada implements OnInit {
  private readonly bandeja = inject(BandejaApi);

  /** Hay algo en marcha: no se elige ni se envía. */
  readonly bloqueado = input(false);
  /** Se está enviando lo que se eligió: el botón lo dice. */
  readonly enviando = input(false);
  /** La plantilla elegida con sus datos, lista para mandar. */
  readonly elegidaLista = output<ContenidoPlantilla>();

  protected readonly estado = signal<'cargando' | 'listo' | 'error'>('cargando');
  protected readonly error = signal<string | null>(null);
  protected readonly plantillas = signal<PlantillaDisponible[]>([]);
  protected readonly elegida = signal<PlantillaDisponible | null>(null);
  protected readonly valores = signal<Record<string, string>>({});

  /** Todos los datos llenos. */
  protected readonly lista = computed(() => {
    const p = this.elegida();
    return !!p && p.variables.every((v) => (this.valores()[v] ?? '').trim().length > 0);
  });

  ngOnInit(): void {
    void this.cargar();
  }

  async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      const lista = await this.bandeja.plantillas();
      this.plantillas.set(lista);
      if (lista.length === 1) this.elegir(lista[0]);
      this.estado.set('listo');
    } catch (e) {
      this.error.set(textoDeFallo(falloDe(e)));
      this.estado.set('error');
    }
  }

  protected elegir(p: PlantillaDisponible): void {
    this.elegida.set(p);
    this.valores.set({});
  }

  protected poner(variable: string, e: Event): void {
    const valor = (e.target as HTMLInputElement).value;
    this.valores.update((v) => ({ ...v, [variable]: valor }));
  }

  protected enviar(): void {
    const p = this.elegida();
    if (!p || !this.lista() || this.bloqueado()) return;
    const variables = Object.fromEntries(p.variables.map((v) => [v, (this.valores()[v] ?? '').trim()]));
    this.elegidaLista.emit({ type: 'template', name: p.name, language: p.language, ...(p.variables.length ? { variables } : {}) });
  }

  /** Después de enviarla bien, se vacían los datos. */
  limpiar(): void {
    this.valores.set({});
  }

  protected nombre(n: string): string {
    return nombrePlantilla(n);
  }
  protected variable(v: string): string {
    return nombreVariable(v);
  }
}
