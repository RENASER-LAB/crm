import { Component, inject, input, resource } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Api } from '../../core/api/api';
import { apiAsistentesIdGet } from '../../core/api/fn/operations/api-asistentes-id-get';
import { formatoDia, formatoFechaHora } from '../../shared/fechas';

@Component({
  selector: 'app-attendee-detail',
  imports: [RouterLink],
  template: `
    <section>
      <a routerLink="/asistentes" class="volver">← Asistentes</a>

      @if (asistente.isLoading()) {
        <p class="muted">Cargando…</p>
      }
      @if (asistente.error()) {
        <p class="error">No se pudo cargar el asistente.</p>
      }

      @if (asistente.value(); as a) {
        <header class="cabecera">
          <h1>{{ a.nombre }}</h1>
          <span class="badge" [attr.data-estado]="a.estado">{{ a.estado }}</span>
        </header>

        <dl class="datos">
          <div><dt>Teléfono</dt><dd>{{ a.telefonoEnmascarado ?? '—' }}</dd></div>
          <div><dt>Días inscritos</dt><dd>{{ dias(a.dias) }}</dd></div>
          <div><dt>Último contacto</dt><dd>{{ fechaHora(a.ultimoContacto) }}</dd></div>
        </dl>

        <h2>Envíos</h2>
        <div class="tabla"><table>
          <thead>
            <tr><th>Plantilla</th><th>Programado</th><th>Estado</th></tr>
          </thead>
          <tbody>
            @for (e of a.envios; track $index) {
              <tr>
                <td><code>{{ e.plantilla }}</code></td>
                <td>{{ fechaHora(e.sendAt) }}</td>
                <td>{{ e.estado }}</td>
              </tr>
            } @empty {
              <tr><td colspan="3" class="muted">Sin envíos registrados.</td></tr>
            }
          </tbody>
        </table></div>

        <h2>Escaneos</h2>
        <div class="tabla"><table>
          <thead>
            <tr><th>Día</th><th>Hora de entrada</th><th>Modo</th></tr>
          </thead>
          <tbody>
            @for (s of a.escaneos; track $index) {
              <tr>
                <td><code>{{ s.diaEventoId }}</code></td>
                <td>{{ fechaHora(s.escaneadoEn) }}</td>
                <td>
                  <!-- MANUAL se resalta: siempre lleva motivo y usuario en la auditoría. -->
                  <span class="modo" [class.manual]="s.modo === 'MANUAL'">{{ s.modo }}</span>
                </td>
              </tr>
            } @empty {
              <tr><td colspan="3" class="muted">No registró entrada.</td></tr>
            }
          </tbody>
        </table></div>
      }
    </section>
  `,
  styles: `
    .volver { display: inline-block; margin-bottom: 0.75rem; color: var(--c-muted); text-decoration: none; }
    .cabecera { display: flex; align-items: center; gap: 0.75rem; h1 { margin: 0; } }
    .datos {
      display: flex; flex-wrap: wrap; gap: 2rem; margin: 1rem 0 1.5rem;
      dt { font-size: 0.75rem; text-transform: uppercase; color: var(--c-muted); }
      dd { margin: 0.2rem 0 0; font-weight: 500; }
    }
    h2 { font-size: 1rem; margin: 1.5rem 0 0.5rem; }
    .modo { font-size: 0.75rem; font-weight: 600; color: var(--c-muted); }
    .modo.manual { color: var(--c-warn); }
  `,
})
export class AttendeeDetail {
  private readonly api = inject(Api);

  /** Parámetro de ruta, enlazado por withComponentInputBinding(). */
  readonly id = input.required<string>();

  protected readonly asistente = resource({
    params: () => ({ id: this.id() }),
    loader: ({ params }) => this.api.invoke(apiAsistentesIdGet, params),
  });

  protected readonly fechaHora = formatoFechaHora;

  protected dias(dias?: Array<string>): string {
    return dias?.length ? dias.map(formatoDia).join(' · ') : '—';
  }
}
