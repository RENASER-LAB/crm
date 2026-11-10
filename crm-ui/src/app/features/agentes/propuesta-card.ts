import { NgTemplateOutlet } from '@angular/common';
import { Component, ElementRef, computed, inject, input, output, signal } from '@angular/core';
import {
  PropuestaDeMejora,
  PropuestasApi,
  etiquetaEstadoPropuesta,
  etiquetaFecha,
  etiquetaRegla,
  etiquetaResultadoValidador,
  etiquetaVeredicto,
  formatoPct,
  hoyIso,
  mensajeDePropuesta,
  plazosDe,
} from '../../core/agentes/propuestas';

type Modo = 'ninguno' | 'editar' | 'aprobar' | 'tarea';

/**
 * Una propuesta de mejora (specs/032) con sus acciones: editar, aprobar, descartar, marcar hecha y cambiar el
 * responsable o la fecha. Habla con la API ella misma y avisa con `cambio` para que la pantalla vuelva a leer la lista.
 * Aprobar NO ejecuta nada: deja una tarea para el equipo.
 */
@Component({
  selector: 'app-propuesta-card',
  template: `
    @let p = propuesta();
    <article class="card propuesta" [attr.data-propuesta]="p.id" [attr.data-estado]="p.estado" [attr.aria-labelledby]="'t-' + p.id">
      <header class="cabecera">
        <h3 [id]="'t-' + p.id">{{ p.tipoTexto || 'Propuesta' }}</h3>
        <span class="chip estado" [attr.data-estado]="p.estado">{{ estado(p.estado) }}</span>
        @if (p.pocaEvidencia) {
          <span class="chip poca" data-poca-evidencia>Poca evidencia</span>
        }
      </header>

      <p class="cambio" data-cambio>{{ p.cambio }}</p>
      <dl class="datos">
        <div>
          <dt>Dato que la respalda</dt>
          <dd data-dato>{{ p.dato.cifra }}: {{ p.dato.valor }}</dd>
        </div>
        <div>
          <dt>Resultado esperado</dt>
          <dd data-esperado>{{ p.resultadoEsperado }}</dd>
        </div>
      </dl>

      @if (p.validacion; as v) {
        <p class="validador" [attr.data-resultado]="v.resultado" data-validador>
          <b>{{ validador(v.resultado) }}</b> · {{ regla(v.regla, v.reglaTexto) }}
          @if (v.detalle) { <span> ({{ v.detalle }})</span> }
        </p>
      }

      @if (p.estado === 'APROBADA' || p.estado === 'HECHA') {
        <p class="tarea" data-tarea>
          Responsable: <b>{{ p.responsable }}</b> · Fecha límite: <b>{{ p.fechaLimite ? fecha(p.fechaLimite) : 'sin fecha' }}</b>
          @if (p.hechaEn) { · Hecha el <b>{{ fecha(p.hechaEn) }}</b> }
        </p>
      }

      @if (p.estado === 'HECHA') {
        <ul class="plazos" aria-label="Resultados de la medición">
          @for (z of plazos(); track z.plazoDias) {
            <li [attr.data-plazo]="z.plazoDias">
              <b>A {{ z.plazoDias }} días:</b>
              @if (z.resultado; as r) {
                <span class="chip veredicto" [attr.data-veredicto]="r.veredicto">{{ veredicto(r.veredicto) }}</span>
                @if (r.mejoraPct != null) { <span>mejora {{ pct(r.mejoraPct) }}</span> }
              } @else if (z.seMideEl) {
                <span class="muted">Se mide el {{ fecha(z.seMideEl) }}</span>
              }
            </li>
          }
        </ul>
      }

      @if (error()) {
        <p class="error-linea" role="alert">{{ error() }}</p>
      }

      @switch (modo()) {
        @case ('editar') {
          <form class="form" (submit)="$event.preventDefault(); guardarEdicion()" [attr.aria-label]="'Editar la propuesta'">
            <label>
              <span>Qué cambiar</span>
              <textarea data-foco rows="3" maxlength="400" required [value]="cambioTexto()"
                        (input)="cambioTexto.set($any($event.target).value)"></textarea>
            </label>
            <label>
              <span>Resultado esperado</span>
              <textarea rows="2" maxlength="300" required [value]="esperadoTexto()"
                        (input)="esperadoTexto.set($any($event.target).value)"></textarea>
            </label>
            <div class="acciones">
              <button type="submit" class="primary" [disabled]="ocupado() || !edicionValida()">Guardar</button>
              <button type="button" (click)="cerrar()">Cancelar</button>
            </div>
          </form>
        }
        @case ('aprobar') {
          <ng-container *ngTemplateOutlet="tareaForm" />
        }
        @case ('tarea') {
          <ng-container *ngTemplateOutlet="tareaForm" />
        }
        @default {
          <footer class="acciones">
            @if (p.estado === 'PENDIENTE') {
              @if (p.validacion?.resultado !== 'BLOQUEADO') {
                <button type="button" class="primary" data-accion="aprobar" [disabled]="ocupado()" (click)="abrir('aprobar')">Aprobar</button>
                <button type="button" data-accion="editar" [disabled]="ocupado()" (click)="abrir('editar')">Editar</button>
              } @else {
                <p class="muted" data-bloqueada>El Validador la bloqueó: solo se puede descartar.</p>
              }
              <button type="button" data-accion="descartar" [disabled]="ocupado()" (click)="descartar()">Descartar</button>
            }
            @if (p.estado === 'APROBADA') {
              <button type="button" class="primary" data-accion="hecha" [disabled]="ocupado()" (click)="marcarHecha()">Marcar hecha</button>
              <button type="button" data-accion="tarea" [disabled]="ocupado()" (click)="abrir('tarea')">Cambiar responsable o fecha</button>
            }
          </footer>
        }
      }

      <ng-template #tareaForm>
        <form class="form" novalidate (submit)="$event.preventDefault(); guardarTarea()"
              [attr.aria-label]="modo() === 'aprobar' ? 'Aprobar la propuesta' : 'Cambiar responsable o fecha'">
          <p class="muted ayuda">Aprobar no la ejecuta: queda como tarea para el equipo.</p>
          <label>
            <span>Responsable</span>
            <input data-foco type="text" maxlength="80" required autocomplete="off" [value]="responsable()"
                   (input)="responsable.set($any($event.target).value)" />
          </label>
          <label>
            <span>Fecha límite</span>
            <input type="date" required [min]="hoy" [value]="fechaLimite()" (input)="fechaLimite.set($any($event.target).value)" />
          </label>
          @if (errorTarea()) {
            <p class="error-linea" role="alert" data-error-tarea>{{ errorTarea() }}</p>
          }
          <div class="acciones">
            <button type="submit" class="primary" [disabled]="ocupado()">{{ modo() === 'aprobar' ? 'Aprobar' : 'Guardar' }}</button>
            <button type="button" (click)="cerrar()">Cancelar</button>
          </div>
        </form>
      </ng-template>
    </article>
  `,
  styles: `
    :host { display: block; }
    .propuesta { display: grid; gap: var(--e-3); padding: var(--e-4); min-width: 0; }
    .cabecera { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; }
    .cabecera h3 { margin: 0; font-size: 1.05rem; flex: 1 1 12rem; overflow-wrap: anywhere; }
    .chip { padding: 0.15rem 0.65rem; border-radius: 999px; font-size: 0.875rem; font-weight: 650;
            background: var(--info-fondo); color: var(--info-texto); }
    .estado[data-estado='APROBADA'] { background: var(--aviso-fondo); color: var(--aviso-texto); }
    .estado[data-estado='HECHA'] { background: var(--ok-fondo); color: var(--ok-texto); }
    .estado[data-estado='DESCARTADA'] { background: var(--mal-fondo); color: var(--mal-texto); }
    .poca { background: var(--aviso-fondo); color: var(--aviso-texto); }
    .cambio { margin: 0; line-height: 1.5; overflow-wrap: anywhere; }
    .datos { display: grid; gap: var(--e-2); margin: 0; }
    .datos dt { font-size: 0.875rem; color: var(--texto-suave, inherit); }
    .datos dd { margin: 0; font-weight: 600; overflow-wrap: anywhere; }
    .validador { margin: 0; padding: var(--e-2) var(--e-3); border-radius: 8px; background: var(--ok-fondo); color: var(--ok-texto); }
    .validador[data-resultado='REVISION'] { background: var(--aviso-fondo); color: var(--aviso-texto); }
    .validador[data-resultado='BLOQUEADO'] { background: var(--mal-fondo); color: var(--mal-texto); }
    .tarea { margin: 0; overflow-wrap: anywhere; }
    .plazos { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--e-2); }
    .plazos li { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; }
    .veredicto[data-veredicto='FUNCIONO'] { background: var(--ok-fondo); color: var(--ok-texto); }
    .veredicto[data-veredicto='NO_FUNCIONO'] { background: var(--mal-fondo); color: var(--mal-texto); }
    .veredicto[data-veredicto='SIN_EVIDENCIA'] { background: var(--aviso-fondo); color: var(--aviso-texto); }
    .error-linea { margin: 0; color: var(--mal-texto); }
    .form { display: grid; gap: var(--e-3); }
    .form label { display: grid; gap: 0.2rem; }
    .form textarea, .form input { width: 100%; box-sizing: border-box; }
    .ayuda { margin: 0; }
    .acciones { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; }
    .acciones button { min-height: 2.75rem; }
  `,
  imports: [NgTemplateOutlet],
})
export class PropuestaCard {
  private readonly api = inject(PropuestasApi);
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);

  readonly propuesta = input.required<PropuestaDeMejora>();
  /** La propuesta cambió en el servidor: la pantalla vuelve a leer la lista y el resumen. */
  readonly cambio = output<PropuestaDeMejora | null>();

  protected readonly modo = signal<Modo>('ninguno');
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly errorTarea = signal<string | null>(null);
  protected readonly cambioTexto = signal('');
  protected readonly esperadoTexto = signal('');
  protected readonly responsable = signal('');
  protected readonly fechaLimite = signal('');
  protected readonly hoy = hoyIso();

  protected readonly plazos = computed(() => plazosDe(this.propuesta()));
  protected readonly edicionValida = computed(() => this.cambioTexto().trim().length > 0 && this.esperadoTexto().trim().length > 0);

  protected readonly estado = etiquetaEstadoPropuesta;
  protected readonly validador = etiquetaResultadoValidador;
  protected readonly regla = etiquetaRegla;
  protected readonly veredicto = etiquetaVeredicto;
  protected readonly pct = formatoPct;
  protected readonly fecha = etiquetaFecha;

  protected abrir(modo: Exclude<Modo, 'ninguno'>): void {
    const p = this.propuesta();
    this.error.set(null);
    this.errorTarea.set(null);
    if (modo === 'editar') {
      this.cambioTexto.set(p.cambio);
      this.esperadoTexto.set(p.resultadoEsperado);
    } else {
      this.responsable.set(modo === 'tarea' ? (p.responsable ?? '') : '');
      this.fechaLimite.set(modo === 'tarea' ? (p.fechaLimite ?? '') : '');
    }
    this.modo.set(modo);
    setTimeout(() => this.host.nativeElement.querySelector<HTMLElement>('[data-foco]')?.focus());
  }

  protected cerrar(): void {
    const volverA = this.modo() === 'editar' ? 'editar' : this.modo() === 'tarea' ? 'tarea' : 'aprobar';
    this.modo.set('ninguno');
    this.errorTarea.set(null);
    // El foco vuelve al botón que abrió el formulario.
    setTimeout(() => this.host.nativeElement.querySelector<HTMLElement>(`[data-accion="${volverA}"]`)?.focus());
  }

  protected guardarEdicion(): Promise<void> {
    if (!this.edicionValida()) return Promise.resolve();
    const id = this.propuesta().id;
    return this.hacer(() => this.api.editar(id, { cambio: this.cambioTexto().trim(), resultadoEsperado: this.esperadoTexto().trim() }));
  }

  protected guardarTarea(): Promise<void> {
    const responsable = this.responsable().trim();
    const fecha = this.fechaLimite();
    if (responsable.length < 2) {
      this.errorTarea.set('Escribe quién del equipo la hace (mínimo 2 letras).');
      return Promise.resolve();
    }
    if (!fecha) {
      this.errorTarea.set('Elige la fecha límite.');
      return Promise.resolve();
    }
    if (fecha < this.hoy) {
      this.errorTarea.set('La fecha límite no puede ser anterior a hoy.');
      return Promise.resolve();
    }
    this.errorTarea.set(null);
    const id = this.propuesta().id;
    const tarea = { responsable, fechaLimite: fecha };
    return this.hacer(() => (this.modo() === 'aprobar' ? this.api.aprobar(id, tarea) : this.api.cambiarTarea(id, tarea)));
  }

  protected descartar(): Promise<void> {
    return this.hacer(() => this.api.descartar(this.propuesta().id));
  }

  protected marcarHecha(): Promise<void> {
    return this.hacer(() => this.api.marcarHecha(this.propuesta().id));
  }

  private async hacer(llamada: () => Promise<PropuestaDeMejora>): Promise<void> {
    this.ocupado.set(true);
    this.error.set(null);
    try {
      const nueva = await llamada();
      this.modo.set('ninguno');
      this.cambio.emit(nueva);
    } catch (e) {
      const mensaje = mensajeDePropuesta(e);
      if (this.modo() === 'aprobar' || this.modo() === 'tarea') this.errorTarea.set(mensaje);
      else this.error.set(mensaje);
      // Un 409 quiere decir que otra persona la cambió: se vuelve a leer la lista.
      if ((e as { status?: number }).status === 409) this.cambio.emit(null);
    } finally {
      this.ocupado.set(false);
    }
  }
}
