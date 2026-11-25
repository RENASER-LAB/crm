import { Component, inject, input, resource, signal } from '@angular/core';
import { Agenda, AgendasApi, errorDeAgenda } from '../../core/agendas/agendas-api';
import { Etiqueta } from '../../shared/ui/etiqueta';

/**
 * «Google Calendar» de una agenda (spec 040, C7): conecta el calendario del responsable por el flujo OAuth del CRM, para que las
 * citas aparezcan ahí. Conectar lleva a Google y vuelve a esta pantalla; sin credenciales de Google en el servidor no se puede.
 */
@Component({
  selector: 'app-google-agenda',
  imports: [Etiqueta],
  template: `
    <section class="card bloque" aria-labelledby="t-google">
      <div class="titulo">
        <h2 id="t-google">Google Calendar</h2>
        @if (estado.hasValue() && estado.value().configurado) {
          <app-etiqueta [texto]="estado.value().conectado ? 'Conectado' : 'No conectado'" [tono]="estado.value().conectado ? 'ok' : 'neutro'" />
        }
      </div>
      @if (estado.error() && !estado.hasValue()) {
        <p class="error" role="alert">No se pudo ver el estado. <button type="button" (click)="estado.reload()">Reintentar</button></p>
      } @else if (!estado.hasValue()) {
        <p class="muted" role="status">Cargando…</p>
      } @else if (!estado.value().configurado) {
        <p class="aviso" role="status" id="google-sin-credenciales">
          El servidor todavía no tiene las credenciales de Google. Cuando las cargue el equipo técnico, aquí podrás conectar el calendario.
        </p>
      } @else if (estado.value().conectado) {
        <p class="muted peque">Las citas de {{ agenda().responsable }} se copian a su calendario@if (estado.value().cuenta) { ({{ estado.value().cuenta }}) }.</p>
        <button type="button" id="desconectar-google" (click)="desconectar()" [disabled]="ocupado()">Desconectar</button>
      } @else {
        <p class="muted peque">Conecta el calendario de {{ agenda().responsable }} para ver las citas en Google Calendar.</p>
        <button type="button" class="primary" id="conectar-google" (click)="conectar()" [disabled]="ocupado()">Conectar</button>
      }
      @if (error(); as e) { <p class="error" role="alert">{{ e }}</p> }
    </section>
  `,
  styles: `
    :host { display: block; }
    p { margin: 0; }
    .bloque { display: grid; gap: var(--e-3); padding: var(--e-4); justify-items: start; }
    .titulo { display: flex; gap: var(--e-3); align-items: center; }
    h2 { font-size: 1.05rem; margin: 0; }
    .peque { font-size: var(--fs-sm); }
    .aviso { color: var(--texto-sec); }
    .error { color: var(--peligro); }
  `,
})
export class GoogleAgenda {
  private readonly api = inject(AgendasApi);

  readonly agenda = input.required<Agenda>();

  protected readonly estado = resource({ params: () => this.agenda().id, loader: ({ params }) => this.api.googleEstado(params) });
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);

  /** Va a Google; al volver el CRM deja a la persona en esta misma pantalla. Se separa para poder probarlo. */
  protected ir(url: string): void {
    window.location.assign(url);
  }

  protected async conectar(): Promise<void> {
    this.ocupado.set(true);
    this.error.set(null);
    try {
      this.ir((await this.api.googleConectar(this.agenda().id)).url);
    } catch (x) {
      this.error.set(errorDeAgenda(x));
    } finally {
      this.ocupado.set(false);
    }
  }

  protected async desconectar(): Promise<void> {
    this.ocupado.set(true);
    this.error.set(null);
    try {
      await this.api.googleDesconectar(this.agenda().id);
      this.estado.reload();
    } catch (x) {
      this.error.set(errorDeAgenda(x));
    } finally {
      this.ocupado.set(false);
    }
  }
}
