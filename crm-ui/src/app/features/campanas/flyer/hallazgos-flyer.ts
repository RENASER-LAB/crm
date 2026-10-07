import { Component, computed, inject, input, output, signal } from '@angular/core';
import type { HallazgoFlyer, VersionFlyer } from '../../../core/api/models';
import { tipoLegible } from '../../../core/campanas/campanas-api';
import { SettingsStore } from '../../../core/settings/settings-store';
import { FlyerService } from './flyer.service';
import { avisoDeError, campoLegible, type Aviso } from './textos-flyer';

const MOTIVO_MIN = 5;
const MOTIVO_MAX = 500;

/**
 * Los hallazgos de una versión del flyer (specs/003, FR-010, FR-011, T029). Mientras haya alguno
 * abierto, la versión no se pone en uso ni se descarga. Cada uno se descarta con un motivo de 5 a
 * 500 caracteres, firmado con el nombre de Ajustes o, si no hay, «consola» (entrevista de T028).
 *
 * No es el `app-hallazgos` de las landings: ese lleva dentro «Relanzar revisión» y «Arreglar» de
 * una variante, que aquí no existen. Comparte sus etiquetas de tipo (`tipoLegible`).
 */
@Component({
  selector: 'app-hallazgos-flyer',
  template: `
    @if (abiertos().length) {
      <div class="caja mal" role="status">
        La v{{ version().numero }} tiene
        {{ abiertos().length === 1 ? 'un hallazgo' : abiertos().length + ' hallazgos' }}: no se
        puede poner en uso ni descargar hasta corregirla o descartarlos con un motivo.
      </div>
      <ul class="hallazgos">
        @for (h of abiertos(); track h.id) {
          <li>
            <strong>{{ tipo(h.tipo) }}</strong>
            <span class="muted">En {{ campo(h.campo) }}: «{{ h.fragmento }}»</span>
            @if (h.esperado) {
              <span class="muted">Lo que dice la campaña: {{ h.esperado }}</span>
            }
            @if (!archivada()) {
              @if (descartando() === h.id) {
                <form class="descarte" (submit)="$event.preventDefault(); descartar(h)">
                  <label class="campo">
                    <span
                      >¿Por qué no es un error?
                      <small class="muted">({{ largo() }}/{{ max }})</small></span
                    >
                    <textarea
                      rows="2"
                      [maxLength]="max"
                      [value]="motivo()"
                      (input)="motivo.set(valor($event))"
                      [attr.aria-invalid]="motivoInvalido() || null"
                    ></textarea>
                  </label>
                  <span class="acciones">
                    <button
                      type="submit"
                      class="primary"
                      [disabled]="motivoInvalido() || ocupado()"
                    >
                      {{ ocupado() ? 'Descartando…' : 'Descartar con este motivo' }}
                    </button>
                    <button type="button" class="enlace" (click)="cancelar()">Cancelar</button>
                  </span>
                </form>
              } @else {
                <button type="button" class="enlace" (click)="empezar(h)">Descartar</button>
              }
            }
          </li>
        }
      </ul>
    }
    @if (descartados().length) {
      <details>
        <summary class="muted">
          {{
            descartados().length === 1
              ? '1 hallazgo descartado'
              : descartados().length + ' hallazgos descartados'
          }}
        </summary>
        <ul class="hallazgos">
          @for (h of descartados(); track h.id) {
            <li class="muted">
              {{ tipo(h.tipo) }}: «{{ h.fragmento }}». Descartado por {{ h.descartadoPor }}:
              {{ h.motivoDescarte }}
            </li>
          }
        </ul>
      </details>
    }
    @if (aviso(); as a) {
      <p
        class="caja"
        [class.aviso]="a.tono === 'aviso'"
        [class.mal]="a.tono === 'mal'"
        role="alert"
      >
        {{ a.texto }}
      </p>
    }
  `,
  styleUrl: '../campanas.css',
  styles: `
    :host {
      display: flex;
      flex-direction: column;
      gap: var(--e-2);
    }
    .hallazgos {
      list-style: none;
      margin: 0;
      padding: 0;
      display: flex;
      flex-direction: column;
      gap: var(--e-3);
    }
    .hallazgos li {
      display: flex;
      flex-direction: column;
      gap: var(--e-1);
    }
    .descarte {
      display: flex;
      flex-direction: column;
      gap: var(--e-2);
    }
  `,
})
export class HallazgosFlyer {
  readonly campanaId = input.required<string>();
  readonly version = input.required<VersionFlyer>();
  readonly archivada = input(false);
  /** La versión tal como queda tras descartar. */
  readonly cambio = output<VersionFlyer>();

  private readonly flyer = inject(FlyerService);
  private readonly ajustes = inject(SettingsStore);

  protected readonly max = MOTIVO_MAX;
  protected readonly descartando = signal<string | null>(null);
  protected readonly motivo = signal('');
  protected readonly ocupado = signal(false);
  protected readonly aviso = signal<Aviso | null>(null);

  protected readonly abiertos = computed(() =>
    (this.version().hallazgos ?? []).filter((h) => h.estado === 'ABIERTO'),
  );
  protected readonly descartados = computed(() =>
    (this.version().hallazgos ?? []).filter((h) => h.estado === 'DESCARTADO'),
  );
  protected readonly largo = computed(() => this.motivo().trim().length);
  protected readonly motivoInvalido = computed(
    () => this.largo() < MOTIVO_MIN || this.largo() > MOTIVO_MAX,
  );

  protected tipo(t: string | undefined): string {
    return tipoLegible(t ?? '');
  }

  protected campo(c: string | undefined): string {
    return campoLegible(c);
  }

  protected valor(e: Event): string {
    return (e.target as HTMLTextAreaElement).value;
  }

  protected empezar(h: HallazgoFlyer): void {
    this.descartando.set(h.id ?? null);
    this.motivo.set('');
    this.aviso.set(null);
  }

  protected cancelar(): void {
    this.descartando.set(null);
    this.motivo.set('');
  }

  protected async descartar(h: HallazgoFlyer): Promise<void> {
    if (this.motivoInvalido() || this.ocupado() || !h.id) {
      return;
    }
    this.ocupado.set(true);
    this.aviso.set(null);
    try {
      const actor = this.ajustes.staffUsuario().trim() || null;
      const v = await this.flyer.descartar(this.campanaId(), h.id, this.motivo().trim(), actor);
      this.cancelar();
      this.cambio.emit(v);
    } catch (e) {
      this.aviso.set(avisoDeError(e, 'descartar el hallazgo'));
    } finally {
      this.ocupado.set(false);
    }
  }
}
