import { Component, computed, inject, input, output, signal } from '@angular/core';
import { Playbook, PlaybooksApi } from '../../core/playbooks/playbooks-api';
import type { FormularioCampana } from '../campanas/campana-form';

/**
 * «Empezar desde un playbook» (spec 039, C4), en el alta: una tarjeta por cada playbook con contenido; los que
 * todavía no lo tienen van aparte, en una línea, y no se pueden elegir. Elegir uno llena el formulario con las
 * condiciones del modelo y la pantalla pide solo lo que falta (las variables del playbook). No programa nada:
 * crear la campaña la deja como cualquiera, sin recorrido publicado.
 */

/** El playbook que la persona eligió; se guarda en el borrador del alta. */
export interface PlaybookElegido {
  tipo: Playbook['tipo'];
  nombre: string;
  modeloId: string;
  variables: string[];
}

const NOMBRES: Record<string, string> = {
  fecha: 'la fecha',
  lugar: 'el lugar',
  enlace: 'el enlace de la sesión',
  precio: 'el precio',
  cobro: 'cómo se cobra',
  cupos: 'los cupos',
};

/** Las variables del playbook que el formulario todavía no tiene: «el lugar», «el precio». */
export function faltanDePlaybook(variables: readonly string[], f: FormularioCampana): string[] {
  const falta: string[] = [];
  for (const v of variables) {
    const vacia =
      v === 'fecha' ? !f.fechas.length || f.fechas.some((d) => !d.fecha)
      : v === 'lugar' ? !f.sede.trim()
      : v === 'enlace' ? f.modalidad !== 'PRESENCIAL' && !f.enlaceVirtual.trim()
      : v === 'precio' ? f.acceso === 'PAGO' && !f.precio.trim()
      : v === 'cobro' ? f.acceso === 'PAGO' && f.modoCobro === 'ENLACE_EXTERNO' && !f.enlacePago.trim()
      : v === 'cupos' ? false
      : false; // una variable que esta pantalla no conoce no se puede comprobar: no se cuenta como falta
    if (vacia && NOMBRES[v]) falta.push(NOMBRES[v]);
  }
  return falta;
}

@Component({
  selector: 'app-empezar-desde-playbook',
  template: `
    @if (elegido(); as e) {
      <div class="elegido" role="status">
        <span><strong>{{ e.nombre }}</strong> <span class="muted">· la conversación del bot se copia del modelo</span></span>
        <button type="button" class="enlace" (click)="quitar.emit()">Quitar</button>
      </div>
      @if (faltan().length) {
        <p class="muted faltan" aria-live="polite">Faltan: {{ faltan().join(', ') }}.</p>
      } @else {
        <p class="muted faltan" aria-live="polite">Está todo lo que pide. No se programa nada hasta que publiques.</p>
      }
    } @else if (playbooks(); as lista) {
      @if (disponibles().length) {
        <div class="playbooks" role="group" aria-label="Empezar desde un playbook">
          <span class="etiqueta">Empezar desde un playbook</span>
          <div class="tarjetas">
            @for (p of disponibles(); track p.tipo) {
              <button type="button" class="tarjeta" [attr.data-playbook]="p.tipo" [disabled]="ocupado()" (click)="elegir.emit(p)">
                {{ p.nombre }}
              </button>
            }
          </div>
          @if (sinContenido().length) {
            <small class="muted" data-sin-contenido>Sin contenido todavía: {{ nombresSinContenido() }}.</small>
          }
        </div>
      }
    }
  `,
  styles: `
    :host { display: block; }
    .playbooks { display: flex; flex-direction: column; gap: var(--e-2); }
    .tarjetas { display: flex; flex-wrap: wrap; gap: var(--e-2); }
    .tarjeta { min-height: 2.75rem; padding: 0.4rem 1rem; font-weight: 600; background: var(--superficie-2); }
    .tarjeta:focus-visible, .enlace:focus-visible { outline: 2px solid var(--tinta); outline-offset: 2px; }
    .elegido { display: flex; align-items: center; justify-content: space-between; gap: var(--e-3); padding: var(--e-2) var(--e-3); border-radius: var(--r-sm); background: var(--superficie-2); }
    .faltan { margin: var(--e-1) 0 0; }
    @media (hover: hover) and (pointer: fine) { .tarjeta:hover:not(:disabled) { border-color: var(--tinta); } }
  `,
})
export class EmpezarDesdePlaybook {
  private readonly api = inject(PlaybooksApi);

  /** El playbook elegido y el formulario como va, para decir qué falta. */
  readonly elegido = input<PlaybookElegido | null>(null);
  readonly formulario = input<FormularioCampana | null>(null);
  readonly ocupado = input(false);
  readonly elegir = output<Playbook>();
  readonly quitar = output<void>();

  /** `null` mientras carga o si no se pudo: sin la lista, el alta sigue como siempre. */
  protected readonly playbooks = signal<Playbook[] | null>(null);
  protected readonly disponibles = computed(() => (this.playbooks() ?? []).filter((p) => p.disponible && p.modeloId));
  protected readonly sinContenido = computed(() => (this.playbooks() ?? []).filter((p) => !p.disponible || !p.modeloId));
  protected readonly nombresSinContenido = computed(() => this.sinContenido().map((p) => p.nombre).join(', '));
  protected readonly faltan = computed(() => {
    const e = this.elegido();
    const f = this.formulario();
    return e && f ? faltanDePlaybook(e.variables, f) : [];
  });

  constructor() {
    this.api.listar().then((l) => this.playbooks.set(l), () => this.playbooks.set(null));
  }
}
