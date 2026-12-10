import { Component, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { DifusionesApi, FilaLista, InformeLista, ResultadoFilaLista, errorDeDifusion } from '../../core/difusiones/difusiones-api';
import { Marca, MarcasApi } from '../../core/marcas/marcas';

/** Cuántas filas con problema se enseñan. */
const FILAS_VISIBLES = 50;
const MAXIMO_BYTES = 10 * 1024 * 1024;

const ETIQUETA_FILA: Record<ResultadoFilaLista, string> = {
  ACEPTO: 'Aceptó',
  NO_ACEPTO: 'No aceptó',
  DUPLICADO: 'Repetido',
  INVALIDO: 'Número inválido',
  BAJA: 'Se dio de baja',
};

/** Lo que impide subir el archivo, antes de molestar al servidor; nulo si sirve. */
export function errorDeArchivoLista(archivo: Pick<File, 'name' | 'size'>): string | null {
  if (/\.xls$/i.test(archivo.name)) return 'Ese formato es antiguo. Guarda el archivo como .xlsx o .csv y súbelo otra vez.';
  if (!/\.(xlsx|csv)$/i.test(archivo.name)) return 'Sube un archivo de Excel o CSV (.xlsx o .csv).';
  if (archivo.size > MAXIMO_BYTES) return 'El archivo pesa más de 10 MB.';
  return null;
}

/**
 * `/difusiones/importar`: sube una lista de personas que aceptaron recibir mensajes (spec 046). Siempre se revisa
 * primero (no se guarda nada), se ve el informe y recién después se guarda.
 */
@Component({
  selector: 'app-importar-lista',
  imports: [RouterLink],
  template: `
    <header class="page-head">
      <a class="volver" routerLink="/difusiones" aria-label="Volver a difusiones">‹</a>
      <h1>Importar lista</h1>
    </header>

    <section class="card tarjeta" aria-label="Importar una lista">
      <p class="muted">Sube un Excel o CSV con los teléfonos y una columna que diga quién aceptó recibir mensajes. Primero lo revisamos: no se guarda nada hasta que tú lo confirmes.</p>

      <label class="campo"><span>Marca</span>
        <select id="lista-marca" [value]="marcaId()" [disabled]="ocupado()" (change)="elegirMarca($any($event.target).value)">
          @for (m of marcas(); track m.id) { <option [value]="m.id" [selected]="m.id === marcaId()">{{ m.nombre }}</option> }
        </select></label>
      <label class="campo"><span>Nombre de la lista</span>
        <input id="lista-nombre" type="text" maxlength="120" placeholder="Ej.: Asistentes de octubre" [value]="nombre()" [disabled]="ocupado()"
               (input)="nombre.set($any($event.target).value); limpiar()" /></label>
      <label class="campo"><span>Archivo (.xlsx o .csv)</span>
        <input id="lista-archivo" type="file" accept=".xlsx,.csv,text/csv" [disabled]="ocupado()" (change)="elegir($event)" /></label>

      @if (error(); as e) { <p class="error" id="lista-error" role="alert">{{ e }}</p> }

      @if (!informe()) {
        <button type="button" class="primary" id="lista-revisar" (click)="revisar()" [disabled]="!puedeRevisar()">
          {{ ocupado() ? 'Revisando…' : 'Revisar archivo' }}
        </button>
      }
    </section>

    @if (informe(); as i) {
      <section class="card tarjeta" id="informe" aria-label="Informe del archivo" role="status">
        @if (i.simulacion) {
          <p class="aviso"><strong>Todavía no se guardó nada.</strong> Revisa el informe y, si está bien, guarda la lista.</p>
        } @else {
          <p class="listo" id="lista-guardada"><strong>Lista guardada.</strong> Ya puedes usarla en una difusión.</p>
        }
        <div class="publico">
          <span class="cifra" id="informe-aceptaron">{{ i.aceptaron }}</span>
          <span class="que">{{ i.aceptaron === 1 ? 'persona aceptó recibir mensajes' : 'personas aceptaron recibir mensajes' }}</span>
        </div>
        <dl class="cifras">
          <div><dt>No aceptaron</dt><dd>{{ i.noAceptaron }}</dd></div>
          <div><dt>Repetidos</dt><dd>{{ i.duplicados }}</dd></div>
          <div><dt>Inválidos</dt><dd>{{ i.invalidos }}</dd></div>
          <div><dt>Con baja</dt><dd>{{ i.conBaja }}</dd></div>
        </dl>
        @if (i.aceptaron === 0) { <p class="razon">Nadie aceptó en este archivo: revisa la columna de aceptación y súbelo otra vez.</p> }

        @if (filasConProblema().length) {
          <table class="tabla" aria-label="Filas con problema">
            <thead><tr><th>Fila</th><th>Resultado</th><th>Detalle</th></tr></thead>
            <tbody>
              @for (f of filasConProblema(); track f.fila) {
                <tr [attr.data-fila]="f.fila"><td>{{ f.fila }}</td><td>{{ etiqueta[f.resultado] }}</td><td>{{ f.motivo || '' }}</td></tr>
              }
            </tbody>
          </table>
          @if (totalConProblema() > filasConProblema().length) {
            <p class="muted peque">Se muestran {{ filasConProblema().length }} de {{ totalConProblema() }} filas con problema.</p>
          }
        }

        @if (i.simulacion) {
          <div class="botones">
            <button type="button" id="lista-descartar" (click)="descartar()" [disabled]="ocupado()">Descartar</button>
            <button type="button" class="primary" id="lista-guardar" (click)="guardar()" [disabled]="ocupado() || i.aceptaron === 0">
              {{ ocupado() ? 'Guardando…' : 'Guardar lista' }}
            </button>
          </div>
        } @else {
          <a class="boton-enlace primary" routerLink="/difusiones">Volver a difusiones</a>
        }
      </section>
    }
  `,
  styles: `
    :host { display: block; max-width: 40rem; }
    .page-head h1 { margin: 0; }
    .volver { display: inline-grid; place-items: center; width: 2.75rem; height: 2.75rem; color: var(--texto-sec); text-decoration: none; font-size: 1.5rem; line-height: 1; }
    .tarjeta { padding: var(--e-5); display: flex; flex-direction: column; gap: var(--e-4); margin-bottom: var(--e-4); animation: entra 200ms var(--ease-out) both; }
    p { margin: 0; }
    .campo { display: grid; gap: 0.25rem; }
    .campo input, .campo select { min-height: 2.75rem; }
    .error { color: var(--peligro); font-size: var(--fs-sm); }
    .aviso { color: var(--texto-sec); }
    .listo { color: var(--ok-texto, var(--texto)); }
    .razon { color: var(--texto-sec); text-align: center; }
    .peque { font-size: var(--fs-sm); }
    .publico { display: flex; flex-direction: column; align-items: center; text-align: center; gap: 0.15rem; }
    .cifra { font-size: clamp(3rem, 2rem + 6vw, 4.5rem); font-weight: 700; line-height: 1; font-variant-numeric: tabular-nums; }
    .cifras { margin: 0; display: grid; grid-template-columns: repeat(auto-fit, minmax(7rem, 1fr)); gap: var(--e-3); }
    .cifras div { display: flex; flex-direction: column-reverse; align-items: center; text-align: center; gap: 0.15rem; padding: var(--e-3); border: 1px solid var(--borde); border-radius: var(--r-md); }
    .cifras dd { margin: 0; font-size: var(--fs-xl, 1.5rem); font-weight: 700; font-variant-numeric: tabular-nums; }
    .cifras dt { font-size: var(--fs-sm); color: var(--texto-sec); }
    .tabla { width: 100%; border-collapse: collapse; }
    .tabla th, .tabla td { text-align: left; padding: 0.4rem 0.5rem; border-bottom: 1px solid var(--borde); overflow-wrap: anywhere; }
    .botones { display: flex; flex-wrap: wrap; justify-content: flex-end; gap: var(--e-2); }
    button, .boton-enlace { min-height: 2.75rem; }
    button.primary, .boton-enlace.primary { transition: transform 160ms ease-out; }
    button.primary { width: 100%; }
    .botones button.primary { width: auto; }
    button.primary:active:not(:disabled), .boton-enlace.primary:active { transform: scale(0.97); }
    @keyframes entra { from { opacity: 0; transform: scale(0.96); } to { opacity: 1; transform: scale(1); } }
    @media (prefers-reduced-motion: reduce) {
      .tarjeta { animation-name: entra-opacidad; }
      button.primary, .boton-enlace.primary { transition: none; }
      button.primary:active:not(:disabled), .boton-enlace.primary:active { transform: none; }
      @keyframes entra-opacidad { from { opacity: 0; } to { opacity: 1; } }
    }
  `,
})
export class ImportarLista {
  private readonly api = inject(DifusionesApi);
  private readonly marcasApi = inject(MarcasApi);

  protected readonly etiqueta = ETIQUETA_FILA;
  protected readonly marcas = signal<Marca[]>([]);
  protected readonly marcaId = signal('');
  protected readonly nombre = signal('');
  protected readonly informe = signal<InformeLista | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly ocupado = signal(false);
  private readonly archivo = signal<File | null>(null);

  protected readonly puedeRevisar = computed(
    () => !this.ocupado() && !!this.marcaId() && this.nombre().trim().length > 0 && this.archivo() !== null,
  );
  private readonly problemas = computed<FilaLista[]>(() => (this.informe()?.detalle ?? []).filter((f) => f.resultado !== 'ACEPTO'));
  protected readonly totalConProblema = computed(() => this.problemas().length);
  protected readonly filasConProblema = computed(() => this.problemas().slice(0, FILAS_VISIBLES));

  constructor() {
    void this.cargarMarcas();
  }

  private async cargarMarcas(): Promise<void> {
    try {
      const activas = (await this.marcasApi.listar()).filter((m) => !m.archivada);
      this.marcas.set(activas);
      if (activas.length && !this.marcaId()) this.marcaId.set(activas[0].id);
    } catch (e) {
      this.error.set(errorDeDifusion(e, 'No se pudieron cargar las marcas.'));
    }
  }

  protected elegirMarca(id: string): void {
    this.marcaId.set(id);
    this.limpiar();
  }

  protected elegir(ev: Event): void {
    const campo = ev.target as HTMLInputElement;
    const a = campo.files?.[0] ?? null;
    this.limpiar();
    this.archivo.set(null);
    if (!a) return;
    const mal = errorDeArchivoLista(a);
    if (mal) {
      campo.value = '';
      this.error.set(mal);
      return;
    }
    this.archivo.set(a);
  }

  /** Lo que se cambia después de revisar invalida el informe. */
  protected limpiar(): void {
    if (this.ocupado()) return;
    this.informe.set(null);
    this.error.set(null);
  }

  protected descartar(): void {
    this.limpiar();
  }

  protected revisar(): Promise<void> {
    return this.correr(true);
  }

  protected guardar(): Promise<void> {
    return this.correr(false);
  }

  private async correr(simular: boolean): Promise<void> {
    const archivo = this.archivo();
    if (!archivo || this.ocupado()) return;
    this.ocupado.set(true);
    this.error.set(null);
    try {
      this.informe.set(await this.api.importarLista(this.marcaId(), this.nombre().trim(), archivo, simular));
    } catch (e) {
      this.error.set(errorDeDifusion(e));
    } finally {
      this.ocupado.set(false);
    }
  }
}
