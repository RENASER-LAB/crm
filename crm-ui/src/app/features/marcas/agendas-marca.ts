import { Component, inject, input, resource, signal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { AGENDA_NUEVA_POR_DEFECTO, AgendasApi, errorDeAgenda } from '../../core/agendas/agendas-api';
import { GestionEventos } from '../../core/eventos/gestion-eventos';
import { Marca } from '../../core/marcas/marcas';
import { EstadoVacio } from '../../shared/ui/estado-vacio';
import { Etiqueta } from '../../shared/ui/etiqueta';

/**
 * Pestaña «Agendas» de una marca (spec 040, C7): quién atiende, cuánto dura la cita y por qué número escribe. Crear pide
 * solo eso; zona, anticipación y avisos arrancan con valores razonables y se ajustan dentro de la agenda.
 */
@Component({
  selector: 'app-agendas-marca',
  imports: [RouterLink, Etiqueta, EstadoVacio],
  template: `
    @if (!marca().archivada && !creando()) {
      <button type="button" id="nueva-agenda" class="nueva" (click)="creando.set(true)">Nueva agenda</button>
    }
    @if (creando()) {
      <form class="card editor" novalidate (submit)="$event.preventDefault(); crear()" aria-label="Agenda nueva">
        <label class="campo"><span>Nombre</span>
          <input type="text" name="nombre" maxlength="80" [value]="nombre()" (input)="nombre.set($any($event.target).value)" /></label>
        <label class="campo"><span>Quién atiende</span>
          <input type="text" name="responsable" maxlength="80" [value]="responsable()" (input)="responsable.set($any($event.target).value)" /></label>
        <label class="campo"><span>Duración de cada cita (minutos)</span>
          <input type="number" name="duracionMin" min="5" max="480" [value]="duracion()" (input)="duracion.set($any($event.target).valueAsNumber)" /></label>
        <label class="campo"><span>Número por el que escribe</span>
          <select name="cuentaId" (change)="cuentaId.set($any($event.target).value)">
            <option value="">Elegir después</option>
            @for (n of numeros.hasValue() ? numeros.value() : []; track n.cuentaId) {
              <option [value]="n.cuentaId" [selected]="cuentaId() === n.cuentaId">{{ n.nombre }} · {{ n.numeroVisible }}</option>
            }
          </select></label>
        @if (error(); as e) { <p class="error" role="alert">{{ e }}</p> }
        <div class="acciones">
          <button type="submit" class="primary" [disabled]="ocupado()">{{ ocupado() ? 'Creando…' : 'Crear' }}</button>
          <button type="button" (click)="creando.set(false)" [disabled]="ocupado()">Cancelar</button>
        </div>
      </form>
    }

    @if (lista.error() && !lista.hasValue()) {
      <p class="card vacio error" role="alert">No se pudieron cargar las agendas. <button type="button" (click)="lista.reload()">Reintentar</button></p>
    } @else if (!lista.hasValue()) {
      <p class="card vacio" role="status">Cargando las agendas…</p>
    } @else {
      <ul class="lista" aria-label="Agendas de la marca">
        @for (a of lista.value(); track a.id) {
          <li class="card fila" [attr.data-agenda]="a.nombre">
            <a class="nombre" [routerLink]="['/agendas', a.id]">{{ a.nombre }}</a>
            <span class="muted">{{ a.responsable }} · {{ a.duracionMin }} min</span>
            @if (a.archivadaEn) { <app-etiqueta texto="Archivada" tono="neutro" /> }
            @else if (a.activa) { <app-etiqueta texto="Activa" tono="ok" /> }
            @else { <app-etiqueta texto="Sin activar" tono="aviso" /> }
          </li>
        } @empty {
          <li><app-estado-vacio titulo="Todavía no hay agendas" texto="Crea una para que el bot ofrezca horarios y agende citas." /></li>
        }
      </ul>
    }
  `,
  styles: `
    :host { display: grid; gap: var(--e-3); }
    .nueva { justify-self: start; }
    .editor { display: grid; gap: var(--e-2); padding: var(--e-4); max-width: 32rem; }
    .campo { display: grid; gap: 0.25rem; }
    .acciones { display: flex; gap: var(--e-2); }
    .lista { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--e-2); }
    .fila { display: flex; flex-wrap: wrap; gap: var(--e-3); align-items: center; padding: var(--e-3) var(--e-4); }
    .nombre { font-weight: 600; flex: 1 1 12rem; overflow-wrap: anywhere; }
    .error { color: var(--peligro); margin: 0; }
  `,
})
export class AgendasMarca {
  private readonly api = inject(AgendasApi);
  private readonly eventos = inject(GestionEventos);
  private readonly router = inject(Router);

  readonly marca = input.required<Marca>();

  protected readonly creando = signal(false);
  protected readonly nombre = signal('');
  protected readonly responsable = signal('');
  protected readonly duracion = signal(30);
  protected readonly cuentaId = signal('');
  protected readonly error = signal<string | null>(null);
  protected readonly ocupado = signal(false);

  protected readonly lista = resource({ params: () => this.marca().id, loader: ({ params }) => this.api.deMarca(params) });
  protected readonly numeros = resource({ params: () => this.marca().id, loader: ({ params }) => this.eventos.numerosPropuestos(params) });

  protected async crear(): Promise<void> {
    if (this.ocupado()) return;
    const nombre = this.nombre().trim();
    const responsable = this.responsable().trim();
    const duracion = this.duracion();
    if (!nombre) return void this.error.set('Ponle un nombre a la agenda.');
    if (!responsable) return void this.error.set('Di quién atiende.');
    if (!Number.isInteger(duracion) || duracion < 5 || duracion > 480) return void this.error.set('La cita dura entre 5 y 480 minutos.');
    this.ocupado.set(true);
    this.error.set(null);
    try {
      const a = await this.api.crear(this.marca().id, {
        nombre, responsable, duracionMin: duracion, cuentaId: this.cuentaId() || null, enlaceVideollamada: null,
        ...AGENDA_NUEVA_POR_DEFECTO, textoPreparacion: null, preparacionMinAntes: null, frases: [], plantillas: {}, textos: {},
      });
      await this.router.navigate(['/agendas', a.id]);
    } catch (x) {
      this.error.set(errorDeAgenda(x));
    } finally {
      this.ocupado.set(false);
    }
  }
}
