import { Component, DestroyRef, ElementRef, inject, resource, signal } from '@angular/core';
import { Api } from '../../core/api/api';
import { apiEventosIdMetricasGet } from '../../core/api/fn/operations/api-eventos-id-metricas-get';
import { SettingsStore } from '../../core/settings/settings-store';
import { formatoDia } from '../../shared/fechas';

/** El panel se proyecta durante el evento: se refresca solo. */
const REFRESCO_MS = 15_000;

@Component({
  selector: 'app-metrics-panel',
  host: { '[class.proyeccion]': 'proyeccion()' },
  template: `
    <header class="page-head">
      <h1>Métricas</h1>
      <div class="acciones">
        @if (metricas.isLoading()) {
          <span class="muted">actualizando…</span>
        }
        <button (click)="alternarProyeccion()">
          {{ proyeccion() ? 'Salir' : 'Proyectar' }}
        </button>
      </div>
    </header>

    @if (!eventoId()) {
      <div class="card"><p class="vacio">Elige un evento en la barra superior para ver sus métricas.</p></div>
    } @else if (metricas.error()) {
      <div class="card"><p class="vacio error">No se pudieron cargar las métricas de este evento.</p></div>
    } @else if (metricas.value(); as m) {
      <div class="tiles">
        <div class="tile"><span class="n num">{{ m.registrados ?? 0 }}</span><span class="l">Registrados</span></div>
        <div class="tile"><span class="n num">{{ m.confirmados ?? 0 }}</span><span class="l">Confirmados</span></div>
        <!-- "Dentro" es el número que se mira en vivo durante el evento. -->
        <div class="tile dentro"><span class="n num">{{ m.escaneados ?? 0 }}</span><span class="l">Dentro</span></div>
        <div class="tile"><span class="n num">{{ m.noShow ?? 0 }}</span><span class="l">No-show</span></div>
        <div class="tile"><span class="n num">{{ m.respondieron ?? 0 }}</span><span class="l">Respondieron</span></div>
      </div>

      @if (m.porDia?.length) {
        <section class="por-dia">
        <h2>Por día</h2>
        <div class="card">
          <div class="tabla">
            <table>
              <thead>
                <tr><th>Día</th><th>Inscritos</th><th>Dentro</th><th>Asistencia</th></tr>
              </thead>
              <tbody>
                @for (d of m.porDia; track d.diaEventoId) {
                  <tr>
                    <td>{{ dia(d.fecha) }}</td>
                    <td class="num">{{ d.inscritos ?? 0 }}</td>
                    <td class="num">{{ d.escaneados ?? 0 }}</td>
                    <td class="num">
                      <div class="barra" [style.--pct.%]="pct(d.escaneados, d.inscritos)">
                        <span>{{ porcentaje(d.escaneados, d.inscritos) }}</span>
                      </div>
                    </td>
                  </tr>
                }
              </tbody>
            </table>
          </div>
        </div>
        </section>
      }
    }
  `,
  styles: `
    :host { display: block; }

    .tiles {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(10rem, 1fr));
      gap: var(--e-3);
    }

    .tile {
      display: flex;
      flex-direction: column;
      align-items: center;
      gap: var(--e-1);
      padding: var(--e-5) var(--e-3);
      background: var(--superficie);
      border: 1px solid var(--borde);
      border-radius: var(--r-md);

      .n {
        font-size: clamp(2.4rem, 6vw, 3.5rem);
        font-weight: 680;
        line-height: 1;
        letter-spacing: -0.03em;
      }
      .l {
        font-size: 0.6875rem;
        font-weight: 600;
        text-transform: uppercase;
        letter-spacing: 0.08em;
        color: var(--texto-sec);
      }
      &.dentro .n { color: var(--puerta-ok); }
    }

    h2 { margin: var(--e-5) 0 var(--e-2); }

    /* El porcentaje se lee de un vistazo como barra, no como cifra suelta. */
    .barra {
      position: relative;
      min-width: 5rem;
      padding: 0.1rem 0.4rem;
      border-radius: var(--r-sm);
      background: var(--c-100);
      overflow: hidden;
      span { position: relative; font-size: 0.8125rem; font-weight: 550; }
      &::before {
        content: '';
        position: absolute;
        inset: 0 auto 0 0;
        width: var(--pct, 0%);
        background: #dcf5e3;
        transition: width var(--t-normal) var(--curva);
      }
    }

    /* ==================  Modo proyección  ==================
       Fondo oscuro y cifras enormes: se ve desde el fondo de la sala y el
       proyector no lo lava. Sin tabla: a esa distancia no se lee. */
    :host(.proyeccion) {
      position: fixed;
      inset: 0;
      z-index: var(--z-overlay);
      display: grid;
      grid-template-rows: auto 1fr;
      gap: var(--e-5);
      padding: var(--e-6);
      background:
        radial-gradient(120% 90% at 50% 0%, #27272a 0%, #18181b 55%, #121214 100%);
      color: var(--c-0);
      overflow: hidden;

      .page-head h1 { color: var(--c-0); font-size: 2rem; }
      .muted { color: var(--c-400); }
      button { background: rgb(255 255 255 / 0.08); border-color: rgb(255 255 255 / 0.2); color: var(--c-0); }
      button:hover:not(:disabled) { background: rgb(255 255 255 / 0.16); }

      .tiles {
        align-content: center;
        gap: var(--e-4);
        grid-template-columns: repeat(auto-fit, minmax(min(13rem, 100%), 1fr));
      }

      .tile {
        background: rgb(255 255 255 / 0.04);
        border-color: rgb(255 255 255 / 0.12);
        box-shadow: none;
        padding: clamp(var(--e-3), 3vh, var(--e-6)) var(--e-4);

        /* Un proyector es apaisado, pero si la ventana queda angosta los
           cinco tiles se apilan: el alto también manda para que no se corten. */
        .n { font-size: clamp(3rem, min(10vw, 12vh), 9rem); }
        .l { font-size: clamp(0.75rem, 1.2vw, 1.1rem); color: var(--c-400); }
        &.dentro { background: rgb(21 128 61 / 0.16); border-color: rgb(34 197 94 / 0.35); }
        &.dentro .n { color: #4ade80; }
      }

      .por-dia { display: none; }

      /* Proyectar sin evento elegido tiene que decirlo, no quedarse en negro. */
      .card {
        background: rgb(255 255 255 / 0.04);
        border-color: rgb(255 255 255 / 0.12);
        align-self: center;
      }
      .vacio { font-size: clamp(1rem, 2vw, 1.5rem); color: var(--c-400); }
    }
  `,
})
export class MetricsPanel {
  private readonly api = inject(Api);
  private readonly settings = inject(SettingsStore);
  private readonly host = inject(ElementRef<HTMLElement>);

  protected readonly eventoId = this.settings.eventoId;
  protected readonly proyeccion = signal(false);

  /** Avanza cada 15 s y dispara la recarga del resource. */
  private readonly tick = signal(0);

  constructor() {
    const timer = setInterval(() => this.tick.update((n) => n + 1), REFRESCO_MS);

    // Esc apaga la pantalla completa sin avisar al componente. Solo interesa
    // la salida: la entrada ya la marcó el botón.
    const alCambiarFullscreen = () => {
      if (!document.fullscreenElement) this.proyeccion.set(false);
    };
    document.addEventListener('fullscreenchange', alCambiarFullscreen);

    inject(DestroyRef).onDestroy(() => {
      clearInterval(timer);
      document.removeEventListener('fullscreenchange', alCambiarFullscreen);
      // Salir de la pantalla dejando el navegador en pantalla completa confunde.
      if (document.fullscreenElement) void document.exitFullscreen().catch(() => {});
    });
  }

  protected readonly metricas = resource({
    params: () => {
      const id = this.eventoId();
      return id ? { id, _tick: this.tick() } : undefined;
    },
    loader: ({ params }) => this.api.invoke(apiEventosIdMetricasGet, { id: params.id }),
  });

  protected readonly dia = formatoDia;

  protected async alternarProyeccion(): Promise<void> {
    const activar = !this.proyeccion();
    // La clase manda. La pantalla completa es un extra que puede fallar: en un
    // iframe o con la política del navegador en contra, el panel igual crece.
    this.proyeccion.set(activar);

    try {
      if (activar) await this.host.nativeElement.requestFullscreen();
      else if (document.fullscreenElement) await document.exitFullscreen();
    } catch {
      /* sin pantalla completa; la clase ya hizo el trabajo */
    }
  }

  protected pct(parte?: number, total?: number): number {
    if (!total) return 0;
    return Math.round(((parte ?? 0) / total) * 100);
  }

  protected porcentaje(parte?: number, total?: number): string {
    return total ? `${this.pct(parte, total)}%` : '—';
  }
}
