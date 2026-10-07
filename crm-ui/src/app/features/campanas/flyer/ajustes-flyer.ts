import { Component, computed, effect, inject, input, output, signal } from '@angular/core';
import type { FlyerVista } from '../../../core/api/models';
import { FlyerService } from './flyer.service';
import { avisoDeError, type Aviso } from './textos-flyer';

const PONENTE_MAX = 60;

/**
 * Los días que anuncia el flyer y el nombre de quien da la sesión (specs/003, FR-027, FR-029, T036).
 *
 * - Días: siempre se pueden limitar (FR-027). El selector se abre solo cuando los días no caben, y
 *   marca los que ya terminaron, que «todos los días» no anuncia pero se pueden elegir a mano
 *   (entrevista de T032). Al guardar, el servidor vuelve a revisar las versiones.
 * - Ponente: hasta 60 caracteres; en blanco se quita. El servidor rechaza un dato de contacto.
 */
@Component({
  selector: 'app-ajustes-flyer',
  template: `
    @let v = vista();
    <details
      class="dias"
      [open]="v.diasNoCaben || abierto()"
      (toggle)="abierto.set($any($event.target).open)"
    >
      <summary>
        <strong>Días que anuncia el flyer</strong>
        <span class="muted">{{
          v.diasAnunciados
            ? v.diasAnunciados.length + (v.diasAnunciados.length === 1 ? ' elegido' : ' elegidos')
            : 'Todos los que no han pasado'
        }}</span>
      </summary>
      @if (v.diasNoCaben) {
        <p class="caja aviso" role="status">
          Los días anunciados no caben en el flyer (sedes u horas distintas, o no entran en el
          ancho): elige los que tengan la misma hora y sede. Hasta entonces no se puede descargar.
        </p>
      }
      <fieldset [disabled]="archivada() || ocupado()">
        <legend class="sr-only">Días de la campaña</legend>
        <label class="dia">
          <input
            type="radio"
            name="modo-dias"
            [checked]="!elegidos()"
            (change)="elegidos.set(null)"
          />
          Todos los días que no han pasado
        </label>
        <label class="dia">
          <input
            type="radio"
            name="modo-dias"
            [checked]="!!elegidos()"
            (change)="elegidos.set(elegidos() ?? [])"
          />
          Solo estos días:
        </label>
        <ul class="lista-dias">
          @for (d of v.diasDeLaCampana ?? []; track d.id) {
            <li>
              <label class="dia">
                <input
                  type="checkbox"
                  [checked]="elegidos()?.includes(d.id!) ?? false"
                  [disabled]="!elegidos()"
                  (change)="alternar(d.id!)"
                />
                {{ d.etiqueta }}
                @if (d.terminado) {
                  <span class="muted">(ya pasó)</span>
                }
              </label>
            </li>
          }
        </ul>
        <span class="acciones">
          <button
            type="button"
            (click)="guardarDias()"
            [disabled]="!cambiaronDias() || elegidos()?.length === 0"
          >
            {{ ocupado() ? 'Guardando…' : 'Guardar los días' }}
          </button>
        </span>
      </fieldset>
    </details>

    <form class="ponente" (submit)="$event.preventDefault(); guardarPonente()">
      <label class="campo">
        <span>Quien da la sesión <small class="muted">(opcional; sale bajo la marca)</small></span>
        <input
          type="text"
          [maxLength]="max"
          [value]="ponente()"
          (input)="ponente.set($any($event.target).value)"
          [disabled]="archivada() || ocupado()"
          placeholder="Ej.: Ana Torres"
        />
      </label>
      @if (!archivada()) {
        <button type="submit" [disabled]="!cambioPonente() || ocupado()">Guardar</button>
      }
    </form>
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
      gap: var(--e-3);
    }
    fieldset {
      border: none;
      margin: var(--e-2) 0 0;
      padding: 0;
      display: flex;
      flex-direction: column;
      gap: var(--e-2);
    }
    .lista-dias {
      list-style: none;
      margin: 0;
      padding-left: var(--e-5);
      display: flex;
      flex-direction: column;
      gap: var(--e-1);
    }
    .dia {
      display: flex;
      gap: var(--e-2);
      align-items: center;
      min-height: 44px;
    }
    .ponente {
      display: flex;
      flex-wrap: wrap;
      gap: var(--e-2);
      align-items: flex-end;
    }
    .ponente .campo {
      flex: 1 1 16rem;
    }
  `,
})
export class AjustesFlyer {
  readonly campanaId = input.required<string>();
  readonly vista = input.required<FlyerVista>();
  readonly archivada = input(false);
  /** El flyer tal como queda; con los días cambiados, las versiones se revisaron de nuevo. */
  readonly cambio = output<FlyerVista>();

  private readonly flyer = inject(FlyerService);

  protected readonly max = PONENTE_MAX;
  protected readonly abierto = signal(false);
  protected readonly ocupado = signal(false);
  protected readonly aviso = signal<Aviso | null>(null);
  /** `null`: todos los días que no han pasado. */
  protected readonly elegidos = signal<string[] | null>(null);
  protected readonly ponente = signal('');

  protected readonly cambiaronDias = computed(
    () => !iguales(this.elegidos(), this.vista().diasAnunciados ?? null),
  );
  protected readonly cambioPonente = computed(
    () => this.ponente().trim() !== (this.vista().nombrePonente ?? ''),
  );

  constructor() {
    // Lo guardado manda cada vez que llega una vista nueva.
    effect(() => {
      const v = this.vista();
      this.elegidos.set(v.diasAnunciados ? [...v.diasAnunciados] : null);
      this.ponente.set(v.nombrePonente ?? '');
    });
  }

  protected alternar(id: string): void {
    const actuales = this.elegidos() ?? [];
    this.elegidos.set(actuales.includes(id) ? actuales.filter((x) => x !== id) : [...actuales, id]);
  }

  protected async guardarDias(): Promise<void> {
    await this.guardar(
      () => this.flyer.anunciarDias(this.campanaId(), this.elegidos()),
      'guardar los días',
    );
  }

  protected async guardarPonente(): Promise<void> {
    const nombre = this.ponente().trim();
    await this.guardar(
      () => this.flyer.cambiarPonente(this.campanaId(), nombre || null),
      'guardar el nombre',
    );
  }

  private async guardar(accion: () => Promise<FlyerVista>, que: string): Promise<void> {
    if (this.ocupado()) {
      return;
    }
    this.ocupado.set(true);
    this.aviso.set(null);
    try {
      this.cambio.emit(await accion());
    } catch (e) {
      this.aviso.set(avisoDeError(e, que));
    } finally {
      this.ocupado.set(false);
    }
  }
}

function iguales(a: string[] | null, b: string[] | null): boolean {
  if (a === null || b === null) {
    return a === b;
  }
  return a.length === b.length && a.every((x) => b.includes(x));
}
