import { Component, computed, inject, input, resource, signal } from '@angular/core';
import {
  ClientesApi,
  ETIQUETA_ORIGEN,
  ETIQUETA_RESULTADO,
  FilaImportacion,
  InformeImportacion,
  LIMITES_CLIENTES,
  PaginaClientes,
  VARIABLES_MENSAJE,
  errorDeArchivoClientes,
  errorDeClientes,
} from '../../core/clientes/clientes-api';
import { Marca } from '../../core/marcas/marcas';
import { formatoDia } from '../../shared/fechas';
import { EstadoVacio } from '../../shared/ui/estado-vacio';

/** Cuántas filas del informe se muestran: primero las que tienen problema. */
const FILAS_VISIBLES = 50;

/**
 * Pestaña «Clientes» de una marca (spec 040, C8): quién ya es cliente, la importación de una lista y el mensaje con que el bot los
 * recibe. Importar siempre simula primero (nada se escribe), muestra el informe fila por fila y recién después se confirma.
 */
@Component({
  selector: 'app-clientes-marca',
  imports: [EstadoVacio],
  template: `
    <section class="card bloque" aria-labelledby="t-importar">
      <h2 id="t-importar">Importar una lista</h2>
      @if (!marca().archivada) {
        <p class="muted peque">CSV con las columnas telefono, programa, fecha (opcional) y nombre (opcional). Hasta {{ limites.filas }} filas.</p>
        <label class="campo"><span>Archivo CSV</span>
          <input type="file" name="lista" accept=".csv,text/csv" [disabled]="ocupado()" (change)="elegir($event)" /></label>
      } @else {
        <p class="muted">La marca está archivada: restáurala para importar clientes.</p>
      }
      @if (errorImportar(); as e) { <p class="error" role="alert">{{ e }}</p> }
      @if (informe(); as i) {
        <div class="informe" id="informe-importacion" role="status">
          <p>
            @if (i.simulacion) { <b>Simulación: todavía no se escribió nada.</b> } @else { <b>Listo, esto se escribió.</b> }
            {{ i.altas }} nuevas · {{ i.actualizaciones }} para actualizar · {{ i.duplicadas }} repetidas · {{ i.rechazadas }} rechazadas
          </p>
          @if (filasVisibles().length) {
            <table class="tabla" aria-label="Informe por fila">
              <thead><tr><th>Fila</th><th>Resultado</th><th>Detalle</th></tr></thead>
              <tbody>
                @for (f of filasVisibles(); track f.fila) {
                  <tr [attr.data-fila]="f.fila" [class.mal]="f.resultado === 'RECHAZADA'">
                    <td>{{ f.fila }}</td><td>{{ resultados[f.resultado] }}</td><td>{{ f.motivo || f.programa || '' }}</td>
                  </tr>
                }
              </tbody>
            </table>
            @if (i.filas.length > filasVisibles().length) {
              <p class="muted peque">Se muestran {{ filasVisibles().length }} de {{ i.filas.length }} filas, las que tienen problema primero.</p>
            }
          }
          @if (i.simulacion) {
            <div class="acciones">
              <button type="button" class="primary" id="confirmar-importacion" (click)="confirmar()" [disabled]="ocupado() || !hayQueEscribir()">
                {{ ocupado() ? 'Importando…' : 'Confirmar e importar' }}
              </button>
              <button type="button" (click)="descartar()" [disabled]="ocupado()">Descartar</button>
            </div>
            @if (!hayQueEscribir()) { <p class="muted peque">No hay filas válidas que escribir: corrige el archivo y súbelo otra vez.</p> }
          } @else {
            <button type="button" (click)="descartar()">Cerrar</button>
          }
        </div>
      }
    </section>

    <section class="card bloque" aria-labelledby="t-mensaje">
      <h2 id="t-mensaje">Mensaje para clientes</h2>
      <p class="muted peque">Lo que recibe un cliente cuando escribe. Vacío: el bot usa un saludo neutro. Puedes usar {{ variables }}.</p>
      <label class="campo"><span>Mensaje</span>
        <textarea name="mensajeCliente" rows="3" [maxLength]="limites.mensaje" [value]="mensajeActual()" [disabled]="marca().archivada"
                  (input)="mensajeNuevo.set($any($event.target).value)"></textarea></label>
      <p class="muted peque">{{ mensajeActual().length }} / {{ limites.mensaje }}</p>
      @if (errorMensaje(); as e) { <p class="error" role="alert">{{ e }}</p> }
      @if (avisoMensaje(); as a) { <p role="status">{{ a }}</p> }
      <button type="button" id="guardar-mensaje" (click)="guardarMensaje()" [disabled]="ocupado() || marca().archivada">Guardar mensaje</button>
    </section>

    <section class="card bloque" aria-labelledby="t-clientes">
      <div class="titulo">
        <h2 id="t-clientes">Clientes</h2>
        <label class="sr-only" for="c-q">Buscar</label>
        <input id="c-q" type="search" name="q" placeholder="Buscar por programa o nombre" [value]="q()" (change)="buscar($any($event.target).value)" />
      </div>
      @if (lista.error() && !lista.hasValue()) {
        <p class="error" role="alert">No se pudo cargar la lista. <button type="button" (click)="lista.reload()">Reintentar</button></p>
      } @else if (!lista.hasValue()) {
        <p class="muted" role="status">Cargando los clientes…</p>
      } @else {
        @if (lista.value().items.length) {
          <table class="tabla" aria-label="Clientes de la marca">
            <thead><tr><th>Teléfono</th><th>Nombre</th><th>Programa</th><th>Compró</th><th>Origen</th></tr></thead>
            <tbody>
              @for (c of lista.value().items; track c.id) {
                <tr [attr.data-cliente]="c.id">
                  <td>{{ c.telefono }}</td><td>{{ c.nombre || '—' }}</td><td>{{ c.programa }}</td>
                  <td>{{ c.compradoEn ? dia(c.compradoEn) : '—' }}</td><td>{{ origenes[c.origen] }}</td>
                </tr>
              }
            </tbody>
          </table>
        } @else {
          <app-estado-vacio titulo="Todavía no hay clientes" texto="Marca a una persona como cliente en su ficha o importa una lista." />
        }
        @if (paginas() > 1) {
          <div class="acciones" role="group" aria-label="Páginas">
            <button type="button" (click)="pagina.set(pagina() - 1)" [disabled]="pagina() === 0">Anterior</button>
            <span class="muted peque">Página {{ pagina() + 1 }} de {{ paginas() }}</span>
            <button type="button" (click)="pagina.set(pagina() + 1)" [disabled]="pagina() + 1 >= paginas()">Siguiente</button>
          </div>
        }
      }
    </section>
  `,
  styles: `
    :host { display: grid; gap: var(--e-4); }
    p { margin: 0; }
    .sr-only { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); white-space: nowrap; }
    .bloque { display: grid; gap: var(--e-3); padding: var(--e-4); }
    h2 { font-size: 1.05rem; margin: 0; }
    .titulo { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; justify-content: space-between; }
    .campo { display: grid; gap: 0.25rem; max-width: 36rem; }
    .informe { display: grid; gap: var(--e-2); }
    .acciones { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; }
    .tabla { width: 100%; border-collapse: collapse; }
    .tabla th, .tabla td { text-align: left; padding: 0.4rem 0.5rem; border-bottom: 1px solid var(--borde); overflow-wrap: anywhere; }
    .tabla tr.mal td { color: var(--peligro); }
    .peque { font-size: var(--fs-sm); }
    .error { color: var(--peligro); }
  `,
})
export class ClientesMarca {
  private readonly api = inject(ClientesApi);

  readonly marca = input.required<Marca>();

  protected readonly limites = LIMITES_CLIENTES;
  protected readonly variables = VARIABLES_MENSAJE.join(', ');
  protected readonly resultados = ETIQUETA_RESULTADO;
  protected readonly origenes = ETIQUETA_ORIGEN;
  protected readonly dia = formatoDia;

  protected readonly q = signal('');
  protected readonly pagina = signal(0);
  protected readonly informe = signal<InformeImportacion | null>(null);
  protected readonly errorImportar = signal<string | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly mensajeNuevo = signal<string | null>(null);
  protected readonly errorMensaje = signal<string | null>(null);
  protected readonly avisoMensaje = signal<string | null>(null);
  private archivo: File | null = null;

  protected readonly lista = resource<PaginaClientes, { id: string; q: string; pagina: number }>({
    params: () => ({ id: this.marca().id, q: this.q(), pagina: this.pagina() }),
    loader: ({ params }) => this.api.listar(params.id, params.q, params.pagina),
  });
  private readonly mensaje = resource({ params: () => this.marca().id, loader: ({ params }) => this.api.mensaje(params) });

  protected readonly paginas = computed(() => {
    if (!this.lista.hasValue()) return 1;
    const v = this.lista.value();
    return Math.max(1, Math.ceil(v.total / (v.tamano || 20)));
  });
  protected readonly mensajeActual = computed(() => this.mensajeNuevo() ?? (this.mensaje.hasValue() ? (this.mensaje.value().mensaje ?? '') : ''));
  protected readonly hayQueEscribir = computed(() => {
    const i = this.informe();
    return !!i && i.altas + i.actualizaciones > 0;
  });
  /** Las filas con problema primero, y solo las primeras. */
  protected readonly filasVisibles = computed<FilaImportacion[]>(() => {
    const filas = this.informe()?.filas ?? [];
    const peso = (f: FilaImportacion) => (f.resultado === 'RECHAZADA' ? 0 : f.resultado === 'DUPLICADA' ? 1 : 2);
    return [...filas].sort((a, b) => peso(a) - peso(b) || a.fila - b.fila).slice(0, FILAS_VISIBLES);
  });

  protected buscar(q: string): void {
    this.pagina.set(0);
    this.q.set(q);
  }

  protected async elegir(ev: Event): Promise<void> {
    const campo = ev.target as HTMLInputElement;
    const a = campo.files?.[0] ?? null;
    this.informe.set(null);
    this.archivo = null;
    if (!a) return;
    const mal = errorDeArchivoClientes(a);
    if (mal) {
      campo.value = '';
      return void this.errorImportar.set(mal);
    }
    this.archivo = a;
    await this.correr(false);
  }

  protected confirmar(): Promise<void> {
    return this.correr(true);
  }

  protected descartar(): void {
    this.informe.set(null);
    this.errorImportar.set(null);
    this.archivo = null;
  }

  private async correr(escribir: boolean): Promise<void> {
    if (!this.archivo) return;
    this.ocupado.set(true);
    this.errorImportar.set(null);
    try {
      this.informe.set(await this.api.importar(this.marca().id, this.archivo, !escribir));
      if (escribir) {
        this.archivo = null;
        this.lista.reload();
      }
    } catch (x) {
      this.errorImportar.set(errorDeClientes(x));
    } finally {
      this.ocupado.set(false);
    }
  }

  protected async guardarMensaje(): Promise<void> {
    this.ocupado.set(true);
    this.errorMensaje.set(null);
    this.avisoMensaje.set(null);
    try {
      const guardado = await this.api.guardarMensaje(this.marca().id, this.mensajeActual().trim() || null);
      this.mensajeNuevo.set(null);
      this.mensaje.set(guardado);
      this.avisoMensaje.set('Guardado.');
    } catch (x) {
      this.errorMensaje.set(errorDeClientes(x));
    } finally {
      this.ocupado.set(false);
    }
  }
}
