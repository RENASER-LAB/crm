import { Component, computed, inject, input, output, signal } from '@angular/core';
import { EventoDetalle, GestionEventos, errorLegible, eventoConDatos } from '../../core/eventos/gestion-eventos';
import { Dialogo } from '../../shared/ui/dialogo';

type Pregunta = 'archivar' | 'eliminar';

/**
 * «Peligro», al final de la ficha del evento (spec 030): archivar (reversible, no pierde nada) y eliminar (definitivo,
 * solo si el evento está limpio). Las dos preguntas son un diálogo real, no `confirm()`: archivar pide un sí simple;
 * eliminar pide escribir el nombre del evento. Si el CRM responde que tiene inscritos o pagos, se enseña el motivo y se
 * ofrece archivarlo en su lugar.
 */
@Component({
  selector: 'app-zona-peligro',
  imports: [Dialogo],
  template: `
    <section class="card peligro" aria-labelledby="t-peligro">
      <h2 id="t-peligro">Peligro</h2>
      @if (error(); as e) { <p class="error" role="alert">{{ e }}</p> }
      <ul class="filas">
        <li>
          <div class="texto">
            @if (evento().archivado) {
              <strong>Restaurar evento</strong>
              <span class="muted">Está archivado: no se ofrece, no admite inscripciones y no se edita. Al restaurarlo vuelve como estaba.</span>
            } @else {
              <strong>Archivar evento</strong>
              <span class="muted">Deja de ofrecerse y de admitir inscripciones, pero conserva todo (inscritos, pagos, conversaciones). Se puede restaurar.</span>
            }
          </div>
          @if (evento().archivado) {
            <button type="button" id="restaurar-evento" (click)="restaurar()" [disabled]="ocupado()">Restaurar evento</button>
          } @else {
            <button type="button" id="archivar-evento" (click)="preguntar.set('archivar')" [disabled]="ocupado()">Archivar evento</button>
          }
        </li>
        <li>
          <div class="texto">
            <strong>Eliminar evento</strong>
            <span class="muted">Definitivo. Solo si no tiene inscritos, pagos ni otros datos de personas; si los tiene, se archiva.</span>
          </div>
          <button type="button" id="eliminar-evento" class="peligro-boton" (click)="abrirEliminar()" [disabled]="ocupado()">Eliminar evento</button>
        </li>
      </ul>
    </section>

    @if (preguntar() === 'archivar') {
      <app-dialogo titulo="¿Archivar este evento?" (cerrar)="cerrarPregunta()">
        <p>«{{ evento().nombre }}» dejará de ofrecerse y de admitir inscripciones. No se pierde ningún dato y puedes restaurarlo cuando quieras.</p>
        <div class="botones">
          <button type="button" (click)="cerrarPregunta()">Cancelar</button>
          <button type="button" class="primary" id="confirmar-archivar" (click)="archivar()" [disabled]="ocupado()">
            {{ ocupado() ? 'Archivando…' : 'Archivar' }}
          </button>
        </div>
      </app-dialogo>
    }

    @if (preguntar() === 'eliminar') {
      <app-dialogo titulo="¿Eliminar este evento?" (cerrar)="cerrarPregunta()">
        @if (motivo(); as m) {
          <p class="error" role="alert" id="motivo-eliminar">{{ m }}</p>
          <p>Archivarlo lo quita de la vista y de las inscripciones sin perder nada.</p>
          <div class="botones">
            <button type="button" (click)="cerrarPregunta()">Cerrar</button>
            <button type="button" class="primary" id="archivar-en-su-lugar" data-foco (click)="archivar()" [disabled]="ocupado()">
              {{ ocupado() ? 'Archivando…' : 'Archivar en su lugar' }}
            </button>
          </div>
        } @else {
          <p>Esto borra «{{ evento().nombre }}» con sus días y campañas, y no se puede deshacer.</p>
          <label class="campo">
            <span>Para confirmar, escribe el nombre del evento</span>
            <input id="nombre-confirmacion" type="text" autocomplete="off" [value]="escrito()"
                   (input)="escrito.set($any($event.target).value)" (keydown.enter)="eliminar()" />
          </label>
          <div class="botones">
            <button type="button" (click)="cerrarPregunta()">Cancelar</button>
          <button type="button" class="peligro-boton" id="confirmar-eliminar" (click)="eliminar()"
                  [disabled]="!coincide() || ocupado()">{{ ocupado() ? 'Eliminando…' : 'Eliminar' }}</button>
          </div>
        }
      </app-dialogo>
    }
  `,
  styles: `
    :host { display: block; }
    .peligro { padding: var(--e-5); margin-bottom: var(--e-4); display: flex; flex-direction: column; gap: var(--e-3);
               border-color: var(--peligro); }
    h2 { margin: 0; font-size: 1.05rem; color: var(--peligro); }
    .filas { list-style: none; margin: 0; padding: 0; border: 1px solid var(--borde); border-radius: var(--r-md); }
    .filas li { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: var(--e-3);
                padding: var(--e-3) var(--e-4); }
    .filas li + li { border-top: 1px solid var(--borde); }
    .texto { display: flex; flex-direction: column; gap: 0.15rem; flex: 1 1 18rem; min-width: 0; font-size: 0.875rem; }
    .error { margin: 0; color: var(--peligro); }
    .campo { display: flex; flex-direction: column; gap: var(--e-1); font-size: 0.875rem; }
    .botones { display: flex; flex-wrap: wrap; justify-content: flex-end; gap: var(--e-2); }
    p { margin: 0; }
    .peligro-boton { border-color: var(--peligro); color: var(--peligro); font-weight: 600; }
    .peligro-boton:hover:not(:disabled) { background: var(--peligro); color: var(--sobre-tinta); }
  `,
})
export class ZonaPeligro {
  private readonly gestion = inject(GestionEventos);

  readonly evento = input.required<EventoDetalle>();
  /** El evento ya archivado o restaurado, tal como quedó en el CRM. */
  readonly cambio = output<EventoDetalle>();
  /** Se eliminó: quien lo usa sale de la ficha. */
  readonly eliminado = output<void>();

  protected readonly preguntar = signal<Pregunta | null>(null);
  protected readonly escrito = signal('');
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  /** El motivo que dio el CRM para no eliminar (tiene inscritos o pagos). */
  protected readonly motivo = signal<string | null>(null);

  protected readonly coincide = computed(() => this.escrito().trim() === this.evento().nombre.trim());

  protected abrirEliminar(): void {
    this.escrito.set('');
    this.motivo.set(null);
    this.error.set(null);
    this.preguntar.set('eliminar');
  }

  protected cerrarPregunta(): void {
    if (!this.ocupado()) this.preguntar.set(null);
  }

  protected async archivar(): Promise<void> {
    this.ocupado.set(true);
    this.error.set(null);
    try {
      const d = await this.gestion.archivar(this.evento().id);
      this.ocupado.set(false);
      this.preguntar.set(null);
      this.cambio.emit(d);
    } catch (e) {
      this.ocupado.set(false);
      this.preguntar.set(null);
      this.error.set(errorLegible(e, 'No se pudo archivar el evento.'));
    }
  }

  protected async restaurar(): Promise<void> {
    this.ocupado.set(true);
    this.error.set(null);
    try {
      this.cambio.emit(await this.gestion.restaurar(this.evento().id));
    } catch (e) {
      this.error.set(errorLegible(e, 'No se pudo restaurar el evento.'));
    } finally {
      this.ocupado.set(false);
    }
  }

  protected async eliminar(): Promise<void> {
    if (!this.coincide() || this.ocupado()) return;
    this.ocupado.set(true);
    try {
      await this.gestion.eliminar(this.evento().id);
      this.ocupado.set(false);
      this.preguntar.set(null);
      this.eliminado.emit();
    } catch (e) {
      this.ocupado.set(false);
      const conDatos = eventoConDatos(e);
      if (conDatos) this.motivo.set(conDatos.mensaje);
      else {
        this.preguntar.set(null);
        this.error.set(errorLegible(e, 'No se pudo eliminar el evento.'));
      }
    }
  }
}
