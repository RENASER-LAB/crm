import { Component, computed, effect, inject, input, resource, signal, untracked } from '@angular/core';
import { RouterLink } from '@angular/router';
import {
  Agenda,
  AgendaEntrada,
  AgendasApi,
  ETIQUETA_AVISO,
  OPCIONES_COBRO,
  PlantillaDeAgenda,
  TIPOS_AVISO,
  TipoAviso,
  aEntrada,
  avisoDeZona,
  errorDeAgenda,
  motivoSinActivar,
} from '../../core/agendas/agendas-api';
import { GestionEventos } from '../../core/eventos/gestion-eventos';
import { palabrasDeTexto } from '../../shared/error-http';
import { Etiqueta, TonoEtiqueta } from '../../shared/ui/etiqueta';
import { CitasAgenda } from './citas-agenda';
import { GoogleAgenda } from './google-agenda';
import { HorariosAgenda } from './horarios-agenda';

const ESTADOS_PLANTILLA: Record<string, { texto: string; tono: TonoEtiqueta }> = {
  APROBADA: { texto: 'Aprobada', tono: 'ok' },
  PENDIENTE: { texto: 'En revisión', tono: 'aviso' },
  RECHAZADA: { texto: 'Rechazada', tono: 'mal' },
  NO_EXISTE: { texto: 'No existe en el número', tono: 'mal' },
};

/**
 * `/agendas/:id` (spec 040, C7): una agenda por dentro. Sus datos, las cinco plantillas de aviso con su estado (mientras falte una
 * aprobada no se puede activar, y la pantalla dice cuál), los horarios de la semana y los bloqueos.
 */
@Component({
  selector: 'app-agenda-detalle',
  imports: [RouterLink, Etiqueta, HorariosAgenda, CitasAgenda, GoogleAgenda],
  template: `
    @if (agenda.error() && !agenda.hasValue()) {
      <p class="card vacio error" role="alert">No se pudo cargar la agenda. <button type="button" (click)="agenda.reload()">Reintentar</button></p>
    } @else if (!agenda.hasValue()) {
      <p class="card vacio" role="status">Cargando la agenda…</p>
    } @else {
      @let a = agenda.value();
      <p class="atras"><a [routerLink]="['/marcas', a.marcaId]">← Marca</a></p>
      <header class="page-head cabecera">
        <h1>{{ a.nombre }}</h1>
        @if (a.archivadaEn) { <app-etiqueta texto="Archivada" tono="neutro" /> }
        @else if (a.activa) { <app-etiqueta texto="Activa" tono="ok" /> }
        @else { <app-etiqueta texto="Sin activar" tono="aviso" /> }
        @if (!a.archivadaEn) {
          <div class="acciones">
            @if (!a.activa) {
              <button type="button" class="primary" id="activar-agenda" (click)="activar()" [disabled]="ocupado() || !!motivo()"
                      [attr.aria-describedby]="motivo() ? 'motivo-activar' : null">Activar</button>
            }
            @if (confirmandoArchivar()) {
              <span>¿Archivar? Sus citas no se borran.</span>
              <button type="button" (click)="confirmandoArchivar.set(false)">No</button>
              <button type="button" class="primary" (click)="archivar()" [disabled]="ocupado()">Sí, archivar</button>
            } @else {
              <button type="button" (click)="confirmandoArchivar.set(true)">Archivar</button>
            }
          </div>
        }
      </header>
      @if (!a.activa && !a.archivadaEn && motivo(); as m) { <p class="aviso" id="motivo-activar" role="status">{{ m }}</p> }
      @if (error(); as e) { <p class="error" role="alert">{{ e }}</p> }

      <section class="card bloque" aria-labelledby="t-datos">
        <h2 id="t-datos">Datos</h2>
        <form novalidate (submit)="$event.preventDefault(); guardar()">
          <div class="rejilla">
            <label class="campo"><span>Nombre</span>
              <input type="text" name="nombre" maxlength="80" [value]="d().nombre" (input)="poner('nombre', $any($event.target).value)" /></label>
            <label class="campo"><span>Quién atiende</span>
              <input type="text" name="responsable" maxlength="80" [value]="d().responsable" (input)="poner('responsable', $any($event.target).value)" /></label>
            <label class="campo"><span>Duración de cada cita (min)</span>
              <input type="number" name="duracionMin" min="5" max="480" [value]="d().duracionMin" (input)="poner('duracionMin', $any($event.target).valueAsNumber)" /></label>
            <label class="campo"><span>Número por el que escribe</span>
              <select name="cuentaId" (change)="poner('cuentaId', $any($event.target).value || null)">
                <option value="">Sin número</option>
                @for (n of numeros.hasValue() ? numeros.value() : []; track n.cuentaId) {
                  <option [value]="n.cuentaId" [selected]="d().cuentaId === n.cuentaId">{{ n.nombre }} · {{ n.numeroVisible }}</option>
                }
              </select></label>
            <label class="campo"><span>Cobro de la cita</span>
              <select name="cobro" (change)="poner('cobro', $any($event.target).value)">
                @for (o of opcionesCobro; track o.valor) { <option [value]="o.valor" [selected]="(d().cobro ?? 'SIN_COBRO') === o.valor">{{ o.etiqueta }}</option> }
              </select></label>
            @if ((d().cobro ?? 'SIN_COBRO') !== 'SIN_COBRO') {
              <p class="muted peque ancho" data-nota-cobro>Por ahora el pago lo coordina una persona del equipo.</p>
              <label class="campo"><span>Precio de la cita (S/)</span>
                <input type="number" name="precio" min="0" step="0.01" [value]="d().precio ?? ''"
                       (input)="poner('precio', $any($event.target).value === '' ? null : $any($event.target).valueAsNumber)" /></label>
            }
            <label class="campo ancho"><span>Enlace de la videollamada (opcional)</span>
              <input type="url" name="enlaceVideollamada" maxlength="500" placeholder="https://" [value]="d().enlaceVideollamada ?? ''"
                     (input)="poner('enlaceVideollamada', $any($event.target).value.trim() || null)" /></label>
            <label class="campo ancho"><span>Frases con que piden la cita</span>
              <input type="text" name="frases" placeholder="agendar, reservar cita" [value]="d().frases.join(', ')"
                     (input)="poner('frases', palabras($any($event.target).value))" />
              <small class="muted">Separadas por comas, hasta 20. Cuando el mensaje trae una, el bot ofrece horarios.</small></label>
            <label class="campo ancho"><span>Texto de preparación (opcional)</span>
              <textarea name="textoPreparacion" rows="3" maxlength="1000" [value]="d().textoPreparacion ?? ''"
                        (input)="poner('textoPreparacion', $any($event.target).value || null)"></textarea></label>
          </div>
          <details class="avanzado">
            <summary>Zona horaria, anticipación y avisos</summary>
            @if (avisoZona(); as z) { <p class="aviso" role="note">{{ z }}</p> }
            <div class="rejilla">
              <label class="campo"><span>Zona horaria</span>
                <input type="text" name="zona" [value]="d().zona" (input)="poner('zona', $any($event.target).value.trim())" /></label>
              <label class="campo"><span>Anticipación mínima (horas)</span>
                <input type="number" name="anticipacionHoras" min="0" max="720" [value]="d().anticipacionHoras"
                       (input)="poner('anticipacionHoras', $any($event.target).valueAsNumber)" /></label>
              <label class="campo"><span>Días que se ofrecen hacia adelante</span>
                <input type="number" name="diasAdelante" min="1" max="90" [value]="d().diasAdelante"
                       (input)="poner('diasAdelante', $any($event.target).valueAsNumber)" /></label>
              <label class="campo"><span>Recordatorio largo (min antes)</span>
                <input type="number" name="avisoLargoMin" min="1" [value]="d().avisoLargoMin" (input)="poner('avisoLargoMin', $any($event.target).valueAsNumber)" /></label>
              <label class="campo"><span>Recordatorio corto (min antes)</span>
                <input type="number" name="avisoCortoMin" min="1" [value]="d().avisoCortoMin" (input)="poner('avisoCortoMin', $any($event.target).valueAsNumber)" /></label>
              <label class="campo"><span>Preparación (min antes; vacío = al confirmar)</span>
                <input type="number" name="preparacionMinAntes" min="1" [value]="d().preparacionMinAntes ?? ''"
                       (input)="poner('preparacionMinAntes', $any($event.target).value === '' ? null : $any($event.target).valueAsNumber)" /></label>
            </div>
          </details>
          <button type="submit" class="primary" [disabled]="ocupado()">Guardar</button>
        </form>
      </section>

      <section class="card bloque" aria-labelledby="t-plantillas">
        <h2 id="t-plantillas">Plantillas de aviso</h2>
        <p class="muted peque">Cada aviso sale con una plantilla aprobada de Meta. Escribe aquí su nombre; si no existe, copia el texto sugerido en Plantillas.</p>
        <form novalidate (submit)="$event.preventDefault(); guardar()">
          @for (t of tipos; track t) {
            <div class="plantilla" [attr.data-plantilla]="t">
              <label class="campo"><span>{{ etiquetas[t] }}</span>
                <input type="text" [name]="'plantilla-' + t" [value]="d().plantillas[t] ?? ''" (input)="ponerPlantilla(t, $any($event.target).value)" /></label>
              @if (estadoDe(t); as p) {
                <app-etiqueta [texto]="estadoPlantilla(p).texto" [tono]="estadoPlantilla(p).tono" />
                @if (p.textoSugerido && p.estado !== 'APROBADA') {
                  <details class="sugerido"><summary>Texto sugerido</summary><p>{{ p.textoSugerido }}</p></details>
                }
              }
            </div>
          }
          <label class="campo"><span>Texto de la confirmación (por chat)</span>
            <textarea name="textoConfirmacion" rows="2" [value]="d().textos.CONFIRMACION ?? ''" (input)="ponerTexto('CONFIRMACION', $any($event.target).value)"></textarea></label>
          <label class="campo"><span>Texto de reagendar</span>
            <textarea name="textoReagendar" rows="2" [value]="d().textos.REAGENDAR ?? ''" (input)="ponerTexto('REAGENDAR', $any($event.target).value)"></textarea></label>
          <button type="submit" [disabled]="ocupado()">Guardar plantillas</button>
        </form>
      </section>

      <app-google-agenda [agenda]="a" />

      <app-citas-agenda [agenda]="a" />

      <app-horarios-agenda [agenda]="a" (cambiada)="agenda.reload()" />
    }
  `,
  styles: `
    :host { display: grid; gap: var(--e-4); }
    p { margin: 0; }
    .atras { margin: 0; }
    .cabecera { display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-3); }
    .cabecera h1 { margin: 0; overflow-wrap: anywhere; }
    .acciones { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; margin-left: auto; }
    .bloque { display: grid; gap: var(--e-3); padding: var(--e-4); }
    h2 { font-size: 1.05rem; margin: 0; }
    form { display: grid; gap: var(--e-3); }
    .rejilla { display: grid; grid-template-columns: repeat(auto-fit, minmax(14rem, 1fr)); gap: var(--e-3); }
    .campo { display: grid; gap: 0.25rem; min-width: 0; }
    .ancho { grid-column: 1 / -1; }
    .avanzado summary { cursor: pointer; font-weight: 600; margin-bottom: var(--e-2); }
    .plantilla { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: end; }
    .plantilla .campo { flex: 1 1 14rem; }
    .sugerido { flex-basis: 100%; }
    .sugerido p { white-space: pre-line; color: var(--texto-sec); }
    .peque { font-size: var(--fs-sm); }
    .aviso { color: var(--texto-sec); }
    .error { color: var(--peligro); }
  `,
})
export class AgendaDetalle {
  private readonly api = inject(AgendasApi);
  private readonly eventos = inject(GestionEventos);

  /** El `:id` de la ruta. */
  readonly id = input.required<string>();

  protected readonly tipos = TIPOS_AVISO;
  protected readonly etiquetas = ETIQUETA_AVISO;
  protected readonly palabras = palabrasDeTexto;
  protected readonly opcionesCobro = OPCIONES_COBRO;
  protected readonly estadoPlantilla = (p: PlantillaDeAgenda) => ESTADOS_PLANTILLA[p.estado] ?? { texto: p.estado, tono: 'neutro' as TonoEtiqueta };

  protected readonly agenda = resource({ params: () => this.id(), loader: ({ params }) => this.api.detalle(params) });
  protected readonly plantillas = resource({ params: () => this.id(), loader: ({ params }) => this.api.plantillas(params) });
  protected readonly numeros = resource({
    params: () => (this.agenda.hasValue() ? this.agenda.value().marcaId : null),
    loader: ({ params }) => (params ? this.eventos.numerosPropuestos(params) : Promise.resolve([])),
  });

  protected readonly d = signal<AgendaEntrada>(vacia());
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly confirmandoArchivar = signal(false);

  protected readonly motivo = computed(() => {
    if (!this.agenda.hasValue()) return null;
    return motivoSinActivar(this.agenda.value(), this.plantillas.hasValue() ? this.plantillas.value() : []);
  });
  protected readonly avisoZona = computed(() => avisoDeZona(this.d().zona));

  constructor() {
    // Al llegar la agenda (o recargarla) el formulario parte de lo guardado.
    effect(() => {
      if (!this.agenda.hasValue()) return;
      const entrada = aEntrada(this.agenda.value());
      untracked(() => this.d.set({ ...entrada, plantillas: { ...entrada.plantillas }, textos: { ...entrada.textos } }));
    });
  }

  protected estadoDe(t: TipoAviso): PlantillaDeAgenda | undefined {
    return this.plantillas.hasValue() ? this.plantillas.value().find((p) => p.tipo === t) : undefined;
  }

  protected poner<K extends keyof AgendaEntrada>(campo: K, valor: AgendaEntrada[K]): void {
    this.d.update((x) => ({ ...x, [campo]: valor }));
  }

  protected ponerPlantilla(t: TipoAviso, valor: string): void {
    this.d.update((x) => ({ ...x, plantillas: { ...x.plantillas, [t]: valor.trim() || null } }));
  }

  protected ponerTexto(t: 'CONFIRMACION' | 'REAGENDAR', valor: string): void {
    this.d.update((x) => ({ ...x, textos: { ...x.textos, [t]: valor || null } }));
  }

  protected async guardar(): Promise<void> {
    const x = this.d();
    if (!x.nombre.trim() || !x.responsable.trim()) return void this.error.set('Faltan el nombre y quién atiende.');
    if (!Number.isInteger(x.duracionMin) || x.duracionMin < 5 || x.duracionMin > 480) return void this.error.set('La cita dura entre 5 y 480 minutos.');
    if (x.enlaceVideollamada && !/^https:\/\/\S+$/i.test(x.enlaceVideollamada)) return void this.error.set('El enlace de la videollamada debe empezar con https://');
    if ((x.cobro ?? 'SIN_COBRO') !== 'SIN_COBRO' && !(typeof x.precio === 'number' && x.precio > 0)) return void this.error.set('Con cobro, escribe cuánto cuesta la cita.');
    if (x.frases.length > 20) return void this.error.set('Hasta 20 frases.');
    await this.correr(async () => {
      await this.api.guardar(this.id(), { ...x, nombre: x.nombre.trim(), responsable: x.responsable.trim() });
      this.plantillas.reload();
      this.agenda.reload();
    });
  }

  protected activar(): Promise<void> {
    return this.correr(async () => {
      await this.api.activar(this.id());
      this.agenda.reload();
    });
  }

  protected archivar(): Promise<void> {
    return this.correr(async () => {
      await this.api.archivar(this.id());
      this.confirmandoArchivar.set(false);
      this.agenda.reload();
    });
  }

  private async correr(accion: () => Promise<void>): Promise<void> {
    this.ocupado.set(true);
    this.error.set(null);
    try {
      await accion();
    } catch (x) {
      this.error.set(errorDeAgenda(x));
      // Si el CRM dice que falta una plantilla, la lista de arriba ya puede estar vieja.
      this.plantillas.reload();
    } finally {
      this.ocupado.set(false);
    }
  }
}

function vacia(): AgendaEntrada {
  return {
    nombre: '', responsable: '', duracionMin: 30, enlaceVideollamada: null, cuentaId: null, zona: 'America/Lima', anticipacionHoras: 0,
    diasAdelante: 14, avisoLargoMin: 1440, avisoCortoMin: 60, textoPreparacion: null, preparacionMinAntes: null, frases: [], plantillas: {}, textos: {},
  };
}
