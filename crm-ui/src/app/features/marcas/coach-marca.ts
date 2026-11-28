import { Component, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { CoachApi, InterruptoresCoach, leerErrorCoach } from '../../core/coach/coach-api';
import { Marca } from '../../core/marcas/marcas';

/**
 * «Coach» de una marca (spec 043, FR-06 y FR-22): dos interruptores, calificar conversaciones y enviar el informe del lunes.
 * Nacen apagados. Las reglas del código corren siempre; el modelo (suscripción) solo si Ricardo lo enciende en el servidor.
 */
@Component({
  selector: 'app-coach-marca',
  template: `
    <section aria-labelledby="t-coach">
      <h2 id="t-coach">Coach</h2>
      <div class="card bloque">
        @if (cargando() && !guardado()) {
          <p class="muted" role="status">Cargando el coach…</p>
        } @else if (errorCarga(); as e) {
          <div class="fila"><p role="alert">{{ e }}</p><button type="button" (click)="cargar()">Reintentar</button></div>
        } @else {
          <form (submit)="$event.preventDefault(); guardar()" aria-label="Coach de la marca">
            <label class="opcion">
              <input type="checkbox" name="califica" [checked]="califica()" [disabled]="bloqueado()" (change)="califica.set($any($event.target).checked)" />
              <span><b>Calificar las conversaciones</b><small class="muted">Un puntaje de 0 a 100 en cada conversación del agente.</small></span>
            </label>
            <label class="opcion">
              <input type="checkbox" name="informe" [checked]="informe()" [disabled]="bloqueado()" (change)="informe.set($any($event.target).checked)" />
              <span><b>Informe semanal</b><small class="muted">Cada lunes, tres cambios para aprobar.</small></span>
            </label>
            <p class="muted">Se usan reglas del código. El modelo de IA se usa solo si Ricardo lo enciende.</p>
            @if (error(); as e) { <p class="error" role="alert">{{ e }}</p> }
            @if (aviso(); as a) { <p class="ok" role="status">{{ a }}</p> }
            <div class="acciones">
              <button type="submit" class="primary" [disabled]="bloqueado() || !cambiado()">{{ ocupado() ? 'Guardando…' : 'Guardar' }}</button>
              @if (marca().archivada) { <span class="muted">La marca está archivada: restáurala para cambiar el coach.</span> }
            </div>
          </form>
        }
      </div>
    </section>
  `,
  styles: `
    :host { display: block; margin-top: var(--e-5); }
    h2 { font-size: 1.05rem; margin: 0 0 var(--e-2); }
    .bloque, form { display: grid; gap: var(--e-3); }
    .bloque { padding: var(--e-4); }
    p { margin: 0; }
    .opcion { display: flex; gap: var(--e-2); align-items: flex-start; }
    .opcion span { display: grid; }
    .acciones, .fila { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; }
    .error { color: var(--peligro); }
    .ok { color: var(--ok-texto); }
  `,
})
export class CoachMarca {
  private readonly api = inject(CoachApi);

  readonly marca = input.required<Marca>();

  protected readonly guardado = signal<InterruptoresCoach | null>(null);
  protected readonly califica = signal(false);
  protected readonly informe = signal(false);
  protected readonly cargando = signal(true);
  protected readonly errorCarga = signal<string | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);
  protected readonly ocupado = signal(false);

  protected readonly bloqueado = computed(() => this.ocupado() || this.marca().archivada);
  protected readonly cambiado = computed(() => {
    const g = this.guardado();
    return !!g && (g.califica !== this.califica() || g.informe !== this.informe());
  });

  constructor() {
    effect(() => {
      const id = this.marca().id;
      untracked(() => void this.cargar(id));
    });
  }

  protected async cargar(id: string = this.marca().id): Promise<void> {
    this.cargando.set(true);
    this.errorCarga.set(null);
    try {
      this.poner(await this.api.interruptores(id));
    } catch (e) {
      this.errorCarga.set(leerErrorCoach(e, 'No pudimos cargar el coach de la marca.').message);
    } finally {
      this.cargando.set(false);
    }
  }

  private poner(d: InterruptoresCoach): void {
    this.guardado.set(d);
    this.califica.set(d.califica);
    this.informe.set(d.informe);
  }

  protected async guardar(): Promise<void> {
    if (this.bloqueado() || !this.cambiado()) return;
    this.ocupado.set(true);
    this.error.set(null);
    this.aviso.set(null);
    try {
      this.poner(await this.api.guardarInterruptores(this.marca().id, { califica: this.califica(), informe: this.informe() }));
      this.aviso.set('Guardado.');
    } catch (e) {
      this.error.set(leerErrorCoach(e).message);
    } finally {
      this.ocupado.set(false);
    }
  }
}
