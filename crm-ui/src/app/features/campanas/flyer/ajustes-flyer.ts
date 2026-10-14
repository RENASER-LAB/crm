import { DOCUMENT } from '@angular/common';
import {
  Component,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import type { FlyerVista, Modalidad } from '../../../core/api/models';
import { FlyerService } from './flyer.service';
import { primerEnfocable, rescatarFoco } from './foco';
import { avisoDeError, type Aviso } from './textos-flyer';

const PONENTE_MAX = 60;
const ROL_MAX = 60;

/**
 * Los días que anuncia el flyer y el nombre de quien da la sesión (specs/003, FR-027, FR-029, T036).
 *
 * - Días: siempre se pueden limitar (FR-027). El selector se abre solo cuando los días no caben, y
 *   marca los que ya terminaron, que «todos los días» no anuncia pero se pueden elegir a mano
 *   (entrevista de T032). Al guardar, el servidor vuelve a revisar las versiones.
 * - Ponente: hasta 60 caracteres; en blanco se quita. El servidor rechaza un dato de contacto.
 * - Rol, cupos y modalidad (FR-039, T061): los pintan el dorado, el claro y el retrato. Son
 *   opcionales y vacíos no salen; la IA nunca los escribe. El rol, hasta 60 caracteres y sin datos
 *   de contacto, como el ponente; los cupos, un entero desde 1. Se guardan los tres juntos.
 * - Al guardar se dice qué se guardó (`role="status"`), y el foco vuelve a donde estaba: mientras
 *   guarda, los campos se desactivan y el botón se queda desactivado si ya no hay cambios (T035).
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
        <strong>Días que anuncia el flyer</strong>{{ ' ' }}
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
        <span>Quien da la sesión <small class="muted">(viene del evento; cámbialo solo si este flyer dice otro)</small></span>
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

    <form class="detalles" (submit)="$event.preventDefault(); guardarDetalles()">
      <p class="nota">
        Para los diseños dorado, claro y retrato. Vienen del evento y de la campaña: cámbialos aquí solo si
        este flyer debe decir otra cosa. Vacíos, no salen, y la IA nunca los escribe.
      </p>
      <label class="campo">
        <span>Su rol <small class="muted">(en el dorado, bajo el nombre)</small></span>
        <input
          type="text"
          name="rol"
          [maxLength]="maxRol"
          [value]="rol()"
          (input)="rol.set($any($event.target).value)"
          [disabled]="archivada() || ocupado()"
          placeholder="Ej.: Coach de alto rendimiento"
          aria-describedby="rol-contador"
        />
        <small class="muted" id="rol-contador">{{ rol().trim().length }} / {{ maxRol }}</small>
      </label>
      <label class="campo corto">
        <span>Cupos</span>
        <input
          type="number"
          name="cupos"
          min="1"
          step="1"
          inputmode="numeric"
          [value]="cupos()"
          (input)="cupos.set($any($event.target).value)"
          [disabled]="archivada() || ocupado()"
          [attr.aria-invalid]="cuposMal() || null"
          aria-describedby="cupos-ayuda"
        />
        <small [class.muted]="!cuposMal()" [class.mal]="cuposMal()" id="cupos-ayuda">
          Un número entero desde 1
        </small>
      </label>
      <label class="campo corto">
        <span>Modalidad</span>
        <select
          name="modalidad"
          (change)="modalidad.set($any($event.target).value)"
          [disabled]="archivada() || ocupado()"
        >
          <option value="" [selected]="!modalidad()">Sin indicar</option>
          <option value="PRESENCIAL" [selected]="modalidad() === 'PRESENCIAL'">Presencial</option>
          <option value="VIRTUAL" [selected]="modalidad() === 'VIRTUAL'">Virtual</option>
        </select>
      </label>
      @if (!archivada()) {
        <button type="submit" [disabled]="!cambioDetalles() || cuposMal() || ocupado()">
          Guardar los datos
        </button>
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
    @if (hecho(); as h) {
      <p class="caja ok" role="status">{{ h }}</p>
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
    .detalles {
      display: flex;
      flex-wrap: wrap;
      gap: var(--e-2) var(--e-3);
      align-items: flex-end;
      padding-top: var(--e-3);
      border-top: 1px solid var(--borde);
    }
    .detalles .nota {
      flex: 1 1 100%;
      margin: 0;
    }
    .detalles .campo {
      flex: 1 1 16rem;
      display: flex;
      flex-direction: column;
      gap: var(--e-1);
    }
    .detalles .campo.corto {
      flex: 0 1 10rem;
    }
    .detalles small.mal {
      color: var(--mal-texto);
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
  private readonly documento = inject(DOCUMENT);
  private readonly injector = inject(Injector);

  protected readonly max = PONENTE_MAX;
  protected readonly abierto = signal(false);
  protected readonly ocupado = signal(false);
  protected readonly aviso = signal<Aviso | null>(null);
  /** «Se guardaron los días que anuncia el flyer.»: lo último que se guardó bien. */
  protected readonly hecho = signal<string | null>(null);
  /** `null`: todos los días que no han pasado. */
  protected readonly elegidos = signal<string[] | null>(null);
  protected readonly ponente = signal('');
  protected readonly maxRol = ROL_MAX;
  protected readonly rol = signal('');
  /** Tal como está en el campo: vacío, sin cupos. */
  protected readonly cupos = signal('');
  protected readonly modalidad = signal<Modalidad | ''>('');

  protected readonly cambiaronDias = computed(
    () => !iguales(this.elegidos(), this.vista().diasAnunciados ?? null),
  );
  protected readonly cambioPonente = computed(
    () => this.ponente().trim() !== (this.vista().nombrePonente ?? ''),
  );
  /** Los cupos escritos no son un entero desde 1. */
  protected readonly cuposMal = computed(() => {
    const c = this.cupos().toString().trim();
    return c !== '' && !/^[1-9]\d*$/.test(c);
  });
  protected readonly cambioDetalles = computed(() => {
    const v = this.vista();
    const cupos = this.cupos().toString().trim();
    return (
      this.rol().trim() !== (v.rolPonente ?? '') ||
      cupos !== (v.cupos ? String(v.cupos) : '') ||
      this.modalidad() !== (v.modalidad ?? '')
    );
  });

  constructor() {
    // Lo guardado manda cada vez que llega una vista nueva.
    effect(() => {
      const v = this.vista();
      this.elegidos.set(v.diasAnunciados ? [...v.diasAnunciados] : null);
      this.ponente.set(v.nombrePonente ?? '');
      this.rol.set(v.rolPonente ?? '');
      this.cupos.set(v.cupos ? String(v.cupos) : '');
      this.modalidad.set(v.modalidad ?? '');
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
      'Se guardaron los días que anuncia el flyer.',
    );
  }

  protected async guardarPonente(): Promise<void> {
    const nombre = this.ponente().trim();
    await this.guardar(
      () => this.flyer.cambiarPonente(this.campanaId(), nombre || null),
      'guardar el nombre',
      nombre ? 'Se guardó quien da la sesión.' : 'Se quitó quien da la sesión.',
    );
  }

  /** Los tres juntos; vacío, cada uno se quita (T057). */
  protected async guardarDetalles(): Promise<void> {
    if (this.cuposMal()) {
      return;
    }
    const cupos = this.cupos().toString().trim();
    await this.guardar(
      () =>
        this.flyer.detalles(this.campanaId(), {
          rolPonente: this.rol().trim() || null,
          cupos: cupos ? Number(cupos) : null,
          modalidad: this.modalidad() || null,
        }),
      'guardar los datos',
      'Se guardaron el rol, los cupos y la modalidad.',
    );
  }

  private async guardar(
    accion: () => Promise<FlyerVista>,
    que: string,
    hecho: string,
  ): Promise<void> {
    if (this.ocupado()) {
      return;
    }
    // Dónde estaba el foco: el botón o el campo (Intro) se desactivan mientras guarda.
    const antes = this.documento.activeElement;
    const zona = antes?.closest('form, fieldset') ?? null;
    this.ocupado.set(true);
    this.aviso.set(null);
    this.hecho.set(null);
    try {
      this.cambio.emit(await accion());
      this.hecho.set(hecho);
    } catch (e) {
      this.aviso.set(avisoDeError(e, que));
    } finally {
      this.ocupado.set(false);
      afterNextRender(() => rescatarFoco(this.documento, antes, primerEnfocable(zona)), {
        injector: this.injector,
      });
    }
  }
}

function iguales(a: string[] | null, b: string[] | null): boolean {
  if (a === null || b === null) {
    return a === b;
  }
  return a.length === b.length && a.every((x) => b.includes(x));
}
