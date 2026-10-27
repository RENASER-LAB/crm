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
    <header class="page-head">
      <h1>Asistentes</h1>
      @if (pagina.value(); as p) {
        <span class="conteo num">{{ p.total }}</span>
      }
    </header>

    <div class="filtros">
      <input
        type="search"
        placeholder="Buscar por nombre o teléfono"
        [value]="q()"
        (input)="buscar($any($event.target).value)"
      />
      <select [value]="estado() ?? ''" (change)="filtrarEstado($any($event.target).value)">
        <option value="">Todos los estados</option>
        @for (e of estados; track e) {
          <option [value]="e">{{ e }}</option>
        }
      </select>
      @if (hayFiltros()) {
        <button (click)="limpiar()">Limpiar</button>
      }
    </div>

    <div class="card">
      @if (pagina.error()) {
        <p class="vacio error">
          No se pudo cargar la lista.<br />
          <span class="muted">¿Está corriendo el backend, o <code>npm run mock</code>?</span>
        </p>
      } @else {
        <div class="tabla">
          <table>
            <thead>
              <tr>
                <th>Nombre</th>
                <th>Teléfono</th>
                <th>Estado</th>
                <th>Días</th>
                <th>Último contacto</th>
              </tr>
            </thead>
            <tbody>
              <!-- Esqueleto: mantiene la altura de la tabla para que el filtro no salte. -->
              @if (pagina.isLoading()) {
                @for (f of esqueleto; track f) {
                  <tr class="skel">
                    <td><span></span></td><td><span></span></td>
                    <td><span></span></td><td><span></span></td><td><span></span></td>
                  </tr>
                }
              } @else if (pagina.value(); as p) {
                @for (a of p.items; track a.id) {
                  <tr>
                    <td>
                      <a [routerLink]="['/asistentes', a.id]">{{ a.nombre }}</a>
                      <a class="ficha" [routerLink]="['/contactos', a.id]" [attr.aria-label]="'Ficha de ' + a.nombre">Ficha</a>
                    </td>
                    <td class="num">
                      <!-- Pulsable: en la puerta se usa para llamar a quien no aparece,
                           y desde una tablet el tel: abre el marcador directamente. -->
                      <a class="tel" [href]="'tel:' + a.telefono">{{ a.telefono }}</a>
                    </td>
                    <td>
                      <span class="badge" [attr.data-estado]="a.estado">{{ a.estado }}</span>
                      <!-- Se interesó en algo de pago y no pagó: guardado, pero sin entrada (specs/018, R0). -->
                      @if (a.pagoPendiente) {
                        <span class="badge" data-estado="PAGO_PENDIENTE">Pago pendiente</span>
                      }
                    </td>
                    <td class="muted">{{ dias(a.dias) }}</td>
                    <td class="muted">{{ fechaHora(a.ultimoContacto) }}</td>
                  </tr>
                } @empty {
                  <tr>
                    <td colspan="5" class="vacio">
                      @if (hayFiltros()) {
                        Ningún asistente coincide con el filtro.
                      } @else {
                        Todavía no hay asistentes registrados.
                      }
                    </td>
                  </tr>
                }
              }
            </tbody>
          </table>
        </div>
      }
    </div>

    @if (totalPaginas() > 1) {
      <footer class="pager">
        <button (click)="page.set(page() - 1)" [disabled]="page() === 0">Anterior</button>
        <span class="muted num">Página {{ page() + 1 }} de {{ totalPaginas() }}</span>
        <button (click)="page.set(page() + 1)" [disabled]="page() + 1 >= totalPaginas()">Siguiente</button>
      </footer>
    }
  `,
  styles: `
    /* El número no se tapa: la consola es interna y en la puerta hace falta
       poder contactar. Va en mono y con tabular-nums para que las columnas
       de dígitos queden alineadas y se lean de un vistazo. */
    /* La ficha de la persona (todos sus eventos, etiquetas y notas), al lado del nombre. */
    .ficha {
      margin-left: var(--e-2);
      font-size: var(--fs-xs);
      font-weight: 550;
      color: var(--texto-sec);
    }

    .tel {
      font-variant-numeric: tabular-nums;
      color: inherit;
      text-decoration: none;
      &:hover { text-decoration: underline; }
    }

    .conteo {
      margin-left: auto;
      padding: 0.1rem 0.6rem;
      border-radius: var(--r-full);
      background: var(--c-200);
      color: var(--c-700);
      font-size: 0.875rem;
      font-weight: 600;
    }

    .filtros {
      display: flex;
      flex-wrap: wrap;
      gap: var(--e-2);
      margin-bottom: var(--e-3);
      input { flex: 1 1 18rem; }
    }

    .pager {
      display: flex;
      align-items: center;
      justify-content: center;
      gap: var(--e-4);
      padding: var(--e-4) 0 0;
      font-size: 0.875rem;
    }

    /* Barras grises que ocupan el lugar de la fila mientras carga. */
    .skel span {
      display: block;
      height: 0.8rem;
      border-radius: var(--r-sm);
      background: var(--c-200);
      animation: latido 1.2s ease-in-out infinite;
    }
    @keyframes latido { 50% { opacity: 0.45; } }
    @media (prefers-reduced-motion: reduce) {
      .skel span { animation: none; }
    }
  `,
})
export class AttendeeList {
  private readonly api = inject(Api);
  private readonly settings = inject(SettingsStore);
  private debounce?: ReturnType<typeof setTimeout>;

  protected readonly estados = ESTADOS;
  protected readonly esqueleto = Array.from({ length: 6 }, (_, i) => i);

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

  protected readonly hayFiltros = computed(() => this.q() !== '' || this.estado() !== undefined);

  protected readonly totalPaginas = computed(() =>
    Math.max(1, Math.ceil((this.pagina.value()?.total ?? 0) / this.size)),
  );

  protected readonly fechaHora = formatoFechaHora;

  protected dias(dias?: Array<string>): string {
    return dias?.length ? dias.map(formatoDia).join(' · ') : '—';
  }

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

  protected limpiar(): void {
    clearTimeout(this.debounce);
    this.page.set(0);
    this.q.set('');
    this.estado.set(undefined);
  }
}
