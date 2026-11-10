import { Component, computed, inject, resource, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import {
  CuentaMeta,
  Marca,
  MarcasApi,
  SincronizacionMeta,
  avisoDePermisos,
  estadoConProblema,
  etiquetaEstado,
  etiquetaTipo,
  mensajeDeError,
} from '../../core/marcas/marcas';

/**
 * `/cuentas-meta`: todas las cuentas de Meta en una sola tabla (specs/029, fase 1): páginas de Facebook, Instagram, números
 * de WhatsApp y cuentas de anuncios. Se cargan solas desde el portafolio comercial y llegan «Sin asignar»; aquí se les elige la
 * marca. «Sincronizar ahora» las vuelve a leer. Si a la app de Meta le falta un permiso, la pantalla dice cuál.
 */
@Component({
  selector: 'app-cuentas-meta-page',
  imports: [DatePipe],
  template: `
    <header class="page-head">
      <h1>Cuentas de Meta</h1>
      <p class="muted intro">
        Las cuentas del portafolio comercial de Renaser Lab y las que otros portafolios comparten. Una cuenta pertenece a una
        sola marca, pero puede anunciar eventos de cualquier marca.
      </p>
    </header>

    <section class="controles">
      <button
        type="button"
        class="primary"
        [disabled]="ocupado() || !habilitada()"
        (click)="sincronizar()"
      >
        {{ ocupado() ? 'Sincronizando…' : 'Sincronizar ahora' }}
      </button>
      @if (!habilitada()) {
        <p class="muted" data-apagada>
          La carga automática está apagada en este servidor. Las cuentas se siguen cargando a mano desde Redes.
        </p>
      }
      @if (resultado(); as r) {
        <p class="muted" role="status" data-resultado>
          Última lectura {{ r.en | date: 'short' }}: {{ r.nuevas }} nuevas, {{ r.porReconectar }} por reconectar.
        </p>
      }
    </section>

    @if (error()) {
      <p class="card vacio error" role="alert">{{ error() }}</p>
    }
    @if (aviso(); as a) {
      <p class="card vacio aviso" role="alert" data-permisos>{{ a }}</p>
    }
    @for (b of bordesEnEspera(); track b.borde) {
      <p class="card vacio aviso" role="status" data-espera>
        Meta pidió esperar para leer «{{ b.ruta }}»: se vuelve a intentar después de {{ b.esperaHasta | date: 'shortTime' }}.
      </p>
    }
    @if (sinConectar().length) {
      <p class="card vacio aviso" role="status" data-sin-conectar>
        {{ sinConectar().length === 1 ? 'Hay un número de WhatsApp' : 'Hay ' + sinConectar().length + ' números de WhatsApp' }}
        en el portafolio que el bot todavía no tiene conectados. Conéctalos desde Ajustes.
      </p>
    }
    @if (datos.hasValue() && !datos.value().cuentas.whatsappDisponible) {
      <p class="card vacio aviso" role="status">El bot no contestó: no se ven los números de WhatsApp por ahora.</p>
    }

    @if (datos.error() && !datos.hasValue()) {
      <p class="card vacio error">{{ mensaje(datos.error()) }}</p>
    } @else if (datos.isLoading() && !datos.hasValue()) {
      <p class="card vacio">Cargando…</p>
    } @else if (!cuentas().length) {
      <p class="card vacio">Todavía no hay cuentas. Pulsa «Sincronizar ahora» para cargarlas desde Meta.</p>
    } @else {
      <div class="tabla-caja card">
        <table>
          <caption class="solo-lectores">Cuentas de Meta</caption>
          <thead>
            <tr>
              <th scope="col">Tipo</th>
              <th scope="col">Nombre</th>
              <th scope="col">Marca</th>
              <th scope="col">Estado</th>
              <th scope="col">Compartida</th>
            </tr>
          </thead>
          <tbody>
            @for (c of cuentas(); track c.tipo + c.id) {
              <tr [attr.data-cuenta]="c.nombre" [attr.data-tipo]="c.tipo">
                <td>{{ tipo(c.tipo) }}</td>
                <td>
                  {{ c.nombre }}
                  @if (c.usuario && c.usuario !== c.nombre) { <span class="muted">· {{ c.usuario }}</span> }
                </td>
                <td>
                  <select
                    [attr.aria-label]="'Marca de ' + c.nombre"
                    [value]="c.marcaId ?? ''"
                    [disabled]="ocupado()"
                    (change)="asignar(c, $any($event.target).value)"
                  >
                    <option value="" [selected]="!c.marcaId">Sin asignar</option>
                    @for (m of marcasActivas(); track m.id) {
                      <option [value]="m.id" [selected]="m.id === c.marcaId">{{ m.nombre }}</option>
                    }
                  </select>
                </td>
                <td>
                  <span class="estado" [attr.data-problema]="problema(c.estado)">{{ estado(c.estado) }}</span>
                </td>
                <td>{{ c.compartida ? 'Sí, de ' + (c.dueno ?? 'otro portafolio') : 'No' }}</td>
              </tr>
            }
          </tbody>
        </table>
      </div>
    }
  `,
  styles: `
    :host { display: block; }
    .intro { margin: 0; }
    .controles { display: flex; flex-wrap: wrap; gap: var(--e-3); align-items: center; margin-bottom: var(--e-4); }
    .controles p { margin: 0; }
    .aviso { background: var(--aviso-fondo); color: var(--aviso-texto); }
    .tabla-caja { overflow-x: auto; padding: 0; }
    table { width: 100%; border-collapse: collapse; }
    th, td { text-align: left; padding: var(--e-2) var(--e-3); border-bottom: 1px solid var(--borde, rgba(127, 127, 127, 0.25)); }
    td select { max-width: 16rem; }
    .estado { padding: 0.1rem 0.6rem; border-radius: 999px; font-size: 0.875rem; font-weight: 650;
              background: var(--ok-fondo); color: var(--ok-texto); }
    .estado[data-problema='true'] { background: var(--mal-fondo); color: var(--mal-texto); }
    .solo-lectores { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); }
  `,
})
export class CuentasMetaPage {
  private readonly api = inject(MarcasApi);

  protected readonly datos = resource({
    loader: async () => {
      const [cuentas, marcas] = await Promise.all([this.api.cuentas(), this.api.listar()]);
      return { cuentas, marcas };
    },
  });

  protected readonly cuentas = computed<CuentaMeta[]>(() => (this.datos.hasValue() ? this.datos.value().cuentas.cuentas : []));
  protected readonly marcasActivas = computed<Marca[]>(() =>
    this.datos.hasValue() ? this.datos.value().marcas.filter((m) => !m.archivada) : [],
  );
  protected readonly habilitada = computed(() => !this.datos.hasValue() || this.datos.value().cuentas.sincronizacionHabilitada);

  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  /** Lo que acaba de leerse en esta sesión; si no, lo de la última lectura del servidor. */
  protected readonly lectura = signal<SincronizacionMeta | null>(null);
  protected readonly resultado = computed(
    () => this.lectura() ?? (this.datos.hasValue() ? (this.datos.value().cuentas.ultimaSincronizacion ?? null) : null),
  );
  protected readonly aviso = computed(() => {
    const permisos = this.resultado()?.permisosFaltantes ?? [];
    return avisoDePermisos(permisos);
  });
  protected readonly bordesEnEspera = computed(() =>
    (this.resultado()?.bordes ?? []).filter((b) => b.estado === 'LIMITE' || b.estado === 'EN_ESPERA'),
  );
  protected readonly sinConectar = computed(() => this.resultado()?.numerosSinConectar ?? []);

  protected readonly tipo = etiquetaTipo;
  protected readonly estado = etiquetaEstado;
  protected readonly problema = estadoConProblema;
  protected readonly mensaje = mensajeDeError;

  protected async sincronizar(): Promise<void> {
    this.ocupado.set(true);
    this.error.set(null);
    try {
      this.lectura.set(await this.api.sincronizar());
      this.datos.reload();
    } catch (e) {
      this.error.set(mensajeDeError(e));
    } finally {
      this.ocupado.set(false);
    }
  }

  protected async asignar(c: CuentaMeta, marcaId: string): Promise<void> {
    this.ocupado.set(true);
    this.error.set(null);
    try {
      await this.api.asignar(c.tipo, c.id, marcaId || null);
    } catch (e) {
      this.error.set(mensajeDeError(e));
    } finally {
      this.ocupado.set(false);
      this.datos.reload();
    }
  }
}
