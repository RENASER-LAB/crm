import { Component, computed, inject, resource, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Api } from '../../core/api/api';
import { apiAsistentesGet } from '../../core/api/fn/operations/api-asistentes-get';
import { Estado } from '../../core/api/models/estado';
import { SettingsStore } from '../../core/settings/settings-store';
import { formatoDia, formatoFechaHora } from '../../shared/fechas';

const ESTADOS: readonly Estado[] = ['REGISTRADO', 'CONFIRMADO', 'ASISTIO', 'RESPONDIO', 'CANCELADO', 'NO_SHOW', 'BAJA'];

@Component({
  selector: 'app-attendee-list',
  imports: [RouterLink],
  template: `
    <section>
      <h1>Asistentes</h1>
      <div class="filters">
        <input type="search" placeholder="Buscar por nombre o teléfono" (input)="buscar($any($event.target).value)" />
        <select (change)="filtrarEstado($any($event.target).value)">
          <option value="">Todos los estados</option>
          @for (e of estados; track e) {
            <option [value]="e">{{ e }}</option>
          }
        </select>
      </div>

      @if (pagina.isLoading()) {
        <p class="muted">Cargando…</p>
      }
      @if (pagina.error()) {
        <p class="error">No se pudo cargar la lista. ¿Está corriendo el backend o <code>npm run mock</code>?</p>
      }
      @if (pagina.value(); as p) {
        <div class="tabla"><table>
          <thead>
            <tr><th>Nombre</th><th>Teléfono</th><th>Estado</th><th>Días</th><th>Último contacto</th></tr>
          </thead>
          <tbody>
            @for (a of p.items; track a.id) {
              <tr>
                <td><a [routerLink]="['/asistentes', a.id]">{{ a.nombre }}</a></td>
                <td>{{ a.telefonoEnmascarado }}</td>
                <td><span class="badge" [attr.data-estado]="a.estado">{{ a.estado }}</span></td>
                <td>{{ dias(a.dias) }}</td>
                <td>{{ fechaHora(a.ultimoContacto) }}</td>
              </tr>
            } @empty {
              <tr><td colspan="5" class="muted">Sin asistentes para este filtro.</td></tr>
            }
          </tbody>
        </table></div>
        <footer class="pager">
          <button (click)="page.set(page() - 1)" [disabled]="page() === 0">Anterior</button>
          <span>Página {{ page() + 1 }} de {{ totalPaginas() }} · {{ p.total }} en total</span>
          <button (click)="page.set(page() + 1)" [disabled]="page() + 1 >= totalPaginas()">Siguiente</button>
        </footer>
      }
    </section>
  `,
  styles: `
    .filters { display: flex; gap: 0.5rem; margin-bottom: 1rem; input { flex: 1; } }
    .pager { display: flex; align-items: center; gap: 1rem; padding: 0.75rem 0; }
  `,
})
export class AttendeeList {
  private readonly api = inject(Api);
  private readonly settings = inject(SettingsStore);
  private debounce?: ReturnType<typeof setTimeout>;

  protected readonly estados = ESTADOS;
  protected readonly q = signal('');
  protected readonly estado = signal<Estado | undefined>(undefined);
  protected readonly page = signal(0);
  protected readonly size = 25;

  protected readonly pagina = resource({
    params: () => ({
      eventoId: this.settings.eventoId() ?? undefined,
      q: this.q() || undefined,
      estado: this.estado(),
      page: this.page(),
      size: this.size,
    }),
    loader: ({ params }) => this.api.invoke(apiAsistentesGet, params),
  });

  protected readonly fechaHora = formatoFechaHora;

  protected dias(dias?: Array<string>): string {
    return dias?.length ? dias.map(formatoDia).join(' · ') : '—';
  }

  protected readonly totalPaginas = computed(() =>
    Math.max(1, Math.ceil((this.pagina.value()?.total ?? 0) / this.size)),
  );

  protected buscar(valor: string): void {
    clearTimeout(this.debounce);
    this.debounce = setTimeout(() => {
      this.page.set(0);
      this.q.set(valor.trim());
    }, 300);
  }

  protected filtrarEstado(valor: string): void {
    this.page.set(0);
    this.estado.set((valor || undefined) as Estado | undefined);
  }
}
