import { Component, DestroyRef, inject, resource, signal } from '@angular/core';
import { SettingsStore } from '../../core/settings/settings-store';
import { Api } from '../../core/api/api';
import { apiEventosIdMetricasGet } from '../../core/api/fn/operations/api-eventos-id-metricas-get';
import { formatoDia } from '../../shared/fechas';

/** El panel se proyecta durante la demo: se refresca solo. */
const REFRESCO_MS = 15_000;

@Component({
  selector: 'app-metrics-panel',
  template: `
    <section>
      <header class="cabecera">
        <h1>Métricas</h1>
        @if (metricas.isLoading()) {
          <span class="muted">actualizando…</span>
        }
      </header>

      @if (!eventoId()) {
        <p class="muted">Elige un evento en la barra superior para ver sus métricas.</p>
      } @else {
        @if (metricas.error()) {
          <p class="error">No se pudieron cargar las métricas de este evento.</p>
        }

        @if (metricas.value(); as m) {
          <div class="tiles">
            <div class="tile"><span class="n">{{ m.registrados ?? 0 }}</span><span class="l">Registrados</span></div>
            <div class="tile"><span class="n">{{ m.confirmados ?? 0 }}</span><span class="l">Confirmados</span></div>
            <div class="tile dentro"><span class="n">{{ m.escaneados ?? 0 }}</span><span class="l">Dentro</span></div>
            <div class="tile"><span class="n">{{ m.noShow ?? 0 }}</span><span class="l">No-show</span></div>
            <div class="tile"><span class="n">{{ m.respondieron ?? 0 }}</span><span class="l">Respondieron</span></div>
          </div>

          @if (m.porDia?.length) {
            <h2>Por día</h2>
            <div class="tabla"><table>
              <thead>
                <tr><th>Día</th><th>Inscritos</th><th>Dentro</th><th>Asistencia</th></tr>
              </thead>
              <tbody>
                @for (d of m.porDia; track d.diaEventoId) {
                  <tr>
                    <td>{{ dia(d.fecha) }}</td>
                    <td>{{ d.inscritos ?? 0 }}</td>
                    <td>{{ d.escaneados ?? 0 }}</td>
                    <td>{{ porcentaje(d.escaneados, d.inscritos) }}</td>
                  </tr>
                }
              </tbody>
            </table></div>
          }
        }
      }
    </section>
  `,
  styles: `
    .cabecera { display: flex; align-items: baseline; gap: 0.75rem; }
    /* Números grandes: esto se proyecta y se lee desde el fondo de la sala. */
    .tiles { display: grid; grid-template-columns: repeat(auto-fit, minmax(150px, 1fr)); gap: 0.75rem; }
    .tile {
      display: flex; flex-direction: column; align-items: center; gap: 0.25rem;
      padding: 1.25rem 0.75rem; background: #fff; border: 1px solid var(--c-border); border-radius: 10px;
      .n { font-size: clamp(2.2rem, 6vw, 3.4rem); font-weight: 700; line-height: 1; font-variant-numeric: tabular-nums; }
      .l { font-size: 0.8rem; text-transform: uppercase; letter-spacing: 0.04em; color: var(--c-muted); }
      &.dentro .n { color: var(--c-ok); }
    }
    h2 { font-size: 1rem; margin: 1.5rem 0 0.5rem; }
    td { font-variant-numeric: tabular-nums; }
  `,
})
export class MetricsPanel {
  private readonly api = inject(Api);
  private readonly settings = inject(SettingsStore);

  protected readonly eventoId = this.settings.eventoId;

  /** Avanza cada 15 s y dispara la recarga del resource. */
  private readonly tick = signal(0);

  constructor() {
    const timer = setInterval(() => this.tick.update((n) => n + 1), REFRESCO_MS);
    // Sin este clear, el timer sigue corriendo al salir de la pantalla.
    inject(DestroyRef).onDestroy(() => clearInterval(timer));
  }

  protected readonly metricas = resource({
    params: () => {
      const id = this.eventoId();
      return id ? { id, _tick: this.tick() } : undefined;
    },
    loader: ({ params }) => this.api.invoke(apiEventosIdMetricasGet, { id: params.id }),
  });

  protected readonly dia = formatoDia;

  protected porcentaje(parte?: number, total?: number): string {
    if (!total) return '—';
    return `${Math.round(((parte ?? 0) / total) * 100)}%`;
  }
}
