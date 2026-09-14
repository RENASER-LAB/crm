import { Component, inject, input, resource } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Api } from '../../core/api/api';
import { apiAsistentesIdGet } from '../../core/api/fn/operations/api-asistentes-id-get';
import { formatoDia, formatoFechaHora } from '../../shared/fechas';

@Component({
  selector: 'app-attendee-detail',
  imports: [RouterLink],
  template: `
    <a routerLink="/asistentes" class="volver">← Asistentes</a>

    @if (asistente.isLoading()) {
      <div class="card"><p class="vacio">Cargando…</p></div>
    } @else if (asistente.error()) {
      <div class="card"><p class="vacio error">No se pudo cargar este asistente.</p></div>
    } @else if (asistente.value(); as a) {
      <header class="page-head">
        <h1>{{ a.nombre }}</h1>
        <span class="badge" [attr.data-estado]="a.estado">{{ a.estado }}</span>
      </header>

      <div class="card ficha">
        <div><span class="etiqueta">Teléfono</span><span class="num">{{ a.telefonoEnmascarado ?? '—' }}</span></div>
        <div><span class="etiqueta">Días inscritos</span><span>{{ dias(a.dias) }}</span></div>
        <div><span class="etiqueta">Último contacto</span><span>{{ fechaHora(a.ultimoContacto) }}</span></div>
      </div>

      <section>
        <h2>Envíos</h2>
        <div class="card">
          <div class="tabla">
            <table>
              <thead>
                <tr><th>Plantilla</th><th>Programado</th><th>Estado</th></tr>
              </thead>
              <tbody>
                @for (e of a.envios; track $index) {
                  <tr>
                    <td><code>{{ e.plantilla }}</code></td>
                    <td class="muted">{{ fechaHora(e.sendAt) }}</td>
                    <td>{{ e.estado }}</td>
                  </tr>
                } @empty {
                  <tr><td colspan="3" class="vacio">Sin envíos registrados.</td></tr>
                }
              </tbody>
            </table>
          </div>
        </div>
      </section>

      <section>
        <h2>Escaneos</h2>
        <div class="card">
          <div class="tabla">
            <table>
              <thead>
                <tr><th>Día</th><th>Hora de entrada</th><th>Modo</th></tr>
              </thead>
              <tbody>
                @for (s of a.escaneos; track $index) {
                  <tr>
                    <td><code class="muted">{{ s.diaEventoId }}</code></td>
                    <td class="num">{{ fechaHora(s.escaneadoEn) }}</td>
                    <td>
                      <!-- MANUAL se resalta: siempre lleva motivo y usuario en la auditoría. -->
                      <span class="modo" [class.manual]="s.modo === 'MANUAL'">{{ s.modo }}</span>
                    </td>
                  </tr>
                } @empty {
                  <tr><td colspan="3" class="vacio">No registró entrada.</td></tr>
                }
              </tbody>
            </table>
          </div>
        </div>
      </section>
    }
  `,
  styles: `
    .volver {
      display: inline-block;
      margin-bottom: var(--e-3);
      color: var(--texto-sec);
      text-decoration: none;
      font-size: 0.875rem;
      &:hover { color: var(--texto); }
    }

    .ficha {
      display: flex;
      flex-wrap: wrap;
      gap: var(--e-5) var(--e-6);
      padding: var(--e-4);
      margin-bottom: var(--e-5);

      div { display: flex; flex-direction: column; gap: 0.15rem; }
      span:last-child { font-weight: 550; }
    }

    section { margin-bottom: var(--e-5); }
    h2 { margin-bottom: var(--e-2); }

    .modo { font-size: 0.75rem; font-weight: 600; color: var(--texto-sec); }
    .modo.manual { color: var(--ambar-texto); }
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
