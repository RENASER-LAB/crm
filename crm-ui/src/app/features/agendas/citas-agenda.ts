import { Component, computed, inject, input, resource, signal } from '@angular/core';
import {
  Agenda,
  AgendasApi,
  Cita,
  ETIQUETA_AVISO,
  ETIQUETA_ESTADO_AVISO,
  ETIQUETA_ESTADO_CITA,
  EstadoCita,
  Horario,
  diaEnZona,
  errorDeAgenda,
  formatoEnZona,
} from '../../core/agendas/agendas-api';
import { nuevoId } from '../../shared/id';
import { EstadoVacio } from '../../shared/ui/estado-vacio';
import { Etiqueta, TonoEtiqueta } from '../../shared/ui/etiqueta';

const TONO: Record<EstadoCita, TonoEtiqueta> = { AGENDADA: 'info', ASISTIO: 'ok', NO_ASISTIO: 'mal', CANCELADA: 'neutro', REAGENDADA: 'neutro' };
const hoy = () => new Date().toLocaleDateString('en-CA');
const enDias = (n: number) => new Date(Date.now() + n * 86_400_000).toLocaleDateString('en-CA');

type Accion = { tipo: 'reagendar' | 'cancelar'; cita: Cita };

/**
 * Citas de una agenda (spec 040, FR-20, FR-26, FR-28, FR-33): por día, con su estado, quién la pidió (el bot o el panel) y sus
 * avisos con el motivo si no salieron. Desde aquí se agenda a mano, se marca «Asistió / No asistió», se reagenda y se cancela;
 * lo que escribe a una persona (cancelar avisando) pide confirmar primero.
 */
@Component({
  selector: 'app-citas-agenda',
  imports: [Etiqueta, EstadoVacio],
  template: `
    <section class="card bloque" aria-labelledby="t-citas">
      <div class="titulo">
        <h2 id="t-citas">Citas</h2>
        <form class="rango" novalidate (submit)="$event.preventDefault()">
          <label>Desde <input type="date" name="cDesde" [value]="desde()" (change)="desde.set($any($event.target).value)" /></label>
          <label>Hasta <input type="date" name="cHasta" [value]="hasta()" (change)="hasta.set($any($event.target).value)" /></label>
        </form>
      </div>

      @if (!agenda().archivadaEn && !formulario()) {
        <button type="button" id="agendar-cita" class="nueva" (click)="abrirNueva()">Agendar una cita</button>
      }
      @if (formulario()) {
        <form class="editor" novalidate (submit)="$event.preventDefault(); agendar()" aria-label="Agendar una cita">
          <label class="campo"><span>Teléfono</span>
            <input type="tel" name="telefono" placeholder="+51 999 111 222" [value]="telefono()" (input)="telefono.set($any($event.target).value)" /></label>
          <label class="campo"><span>Nombre</span>
            <input type="text" name="nombre" maxlength="120" [value]="nombre()" (input)="nombre.set($any($event.target).value)" /></label>
          <label class="campo"><span>Horario</span>
            <select name="horario" (change)="horario.set($any($event.target).value)">
              <option value="">Elegir</option>
              @for (h of horarios(); track h.inicio) { <option [value]="h.inicio" [selected]="horario() === h.inicio">{{ cuando(h.inicio) }}</option> }
            </select></label>
          @if (!horarios().length) { <p class="muted peque" role="status">No hay horarios libres. Revisa los tramos de la semana.</p> }
          <div class="acciones">
            <button type="submit" class="primary" [disabled]="ocupado()">{{ ocupado() ? 'Agendando…' : 'Agendar' }}</button>
            <button type="button" (click)="cerrarNueva()" [disabled]="ocupado()">Cancelar</button>
          </div>
        </form>
      }
      @if (error(); as e) { <p class="error" role="alert">{{ e }}</p> }

      @if (citas.error() && !citas.hasValue()) {
        <p class="error" role="alert">No se pudieron cargar las citas. <button type="button" (click)="citas.reload()">Reintentar</button></p>
      } @else if (!citas.hasValue()) {
        <p class="muted" role="status">Cargando las citas…</p>
      } @else {
        @for (g of grupos(); track g.dia) {
          <div class="dia" [attr.data-dia]="g.dia">
            <h3>{{ etiquetaDia(g.dia) }}</h3>
            <ul class="lista" aria-label="Citas del día">
              @for (c of g.citas; track c.id) {
                <li class="cita" [attr.data-cita]="c.id">
                  <div class="fila">
                    <b>{{ hora(c.inicio) }}</b>
                    <span>{{ c.nombre || 'Sin nombre' }} <span class="muted">· {{ c.telefono }}</span></span>
                    <app-etiqueta [texto]="estados[c.estado]" [tono]="tono[c.estado]" />
                    <span class="muted peque">{{ c.origen === 'BOT' ? 'Pedida por chat' : 'Agendada en el panel' }}</span>
                    @if (c.pagoPendiente) { <app-etiqueta texto="Pago pendiente" tono="aviso" /> }
                  </div>
                  @if (c.avisos.length) {
                    <ul class="avisos" aria-label="Avisos de la cita">
                      @for (v of c.avisos; track v.tipo) {
                        <li class="muted peque">{{ avisos[v.tipo] }}: {{ estadosAviso[v.estado].toLowerCase() }}@if (v.motivo) { ({{ v.motivo }}) }</li>
                      }
                    </ul>
                  }
                  @if (c.estado === 'AGENDADA') {
                    <div class="acciones">
                      <button type="button" (click)="marcar(c, true)" [disabled]="ocupado()">Asistió</button>
                      <button type="button" (click)="marcar(c, false)" [disabled]="ocupado()">No asistió</button>
                      <button type="button" (click)="abrirAccion('reagendar', c)" [disabled]="ocupado()">Reagendar</button>
                      <button type="button" (click)="abrirAccion('cancelar', c)" [disabled]="ocupado()">Cancelar</button>
                    </div>
                  }
                  @if (accion(); as a) {
                    @if (a.cita.id === c.id) {
                      @if (a.tipo === 'reagendar') {
                        <form class="editor" novalidate (submit)="$event.preventDefault(); reagendar()" aria-label="Reagendar la cita">
                          <label class="campo"><span>Nuevo horario</span>
                            <select name="nuevoHorario" (change)="horario.set($any($event.target).value)">
                              <option value="">Elegir</option>
                              @for (h of horarios(); track h.inicio) { <option [value]="h.inicio">{{ cuando(h.inicio) }}</option> }
                            </select></label>
                          <div class="acciones">
                            <button type="submit" class="primary" [disabled]="ocupado()">Reagendar</button>
                            <button type="button" (click)="accion.set(null)" [disabled]="ocupado()">No</button>
                          </div>
                        </form>
                      } @else {
                        <div class="editor" role="group" aria-label="Confirmar la cancelación">
                          <label class="casilla"><input type="checkbox" name="avisar" [checked]="avisar()" (change)="avisar.set($any($event.target).checked)" />
                            Avisarle a la persona</label>
                          @if (avisar()) {
                            <p role="status">Se le enviará a {{ c.nombre || c.telefono }} el mensaje para reagendar.</p>
                          } @else {
                            <p class="muted peque">No se le avisará: solo se libera el horario.</p>
                          }
                          <div class="acciones">
                            <button type="button" class="primary" (click)="cancelar()" [disabled]="ocupado()">Cancelar la cita</button>
                            <button type="button" (click)="accion.set(null)" [disabled]="ocupado()">No</button>
                          </div>
                        </div>
                      }
                    }
                  }
                </li>
              }
            </ul>
          </div>
        } @empty {
          <app-estado-vacio titulo="No hay citas en estas fechas" texto="Aparecen cuando alguien pide una por chat o las agendas desde aquí." />
        }
      }
    </section>
  `,
  styles: `
    :host { display: block; }
    p { margin: 0; }
    .bloque { display: grid; gap: var(--e-3); padding: var(--e-4); }
    h2 { font-size: 1.05rem; margin: 0; }
    h3 { font-size: var(--fs-sm); margin: 0 0 var(--e-2); color: var(--texto-sec); text-transform: capitalize; }
    .titulo { display: flex; flex-wrap: wrap; gap: var(--e-3); align-items: center; justify-content: space-between; }
    .rango { display: flex; flex-wrap: wrap; gap: var(--e-3); }
    .rango label { display: grid; gap: 0.2rem; }
    .nueva { justify-self: start; }
    .editor { display: grid; gap: var(--e-2); max-width: 28rem; padding: var(--e-3); border: 1px solid var(--borde); border-radius: var(--r-md); }
    .campo { display: grid; gap: 0.25rem; }
    .casilla { display: flex; gap: var(--e-2); align-items: center; }
    .acciones { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; }
    .lista, .avisos { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--e-2); }
    .avisos { gap: 0.1rem; margin-top: var(--e-1); }
    .cita { display: grid; gap: var(--e-2); padding: var(--e-3) 0; border-top: 1px solid var(--borde); }
    .fila { display: flex; flex-wrap: wrap; gap: var(--e-3); align-items: center; }
    .peque { font-size: var(--fs-sm); }
    .error { color: var(--peligro); }
  `,
})
export class CitasAgenda {
  private readonly api = inject(AgendasApi);

  readonly agenda = input.required<Agenda>();

  protected readonly estados = ETIQUETA_ESTADO_CITA;
  protected readonly tono = TONO;
  protected readonly avisos = ETIQUETA_AVISO;
  protected readonly estadosAviso = ETIQUETA_ESTADO_AVISO;

  protected readonly desde = signal(hoy());
  protected readonly hasta = signal(enDias(14));
  protected readonly formulario = signal(false);
  protected readonly telefono = signal('');
  protected readonly nombre = signal('');
  protected readonly horario = signal('');
  protected readonly horarios = signal<Horario[]>([]);
  protected readonly accion = signal<Accion | null>(null);
  protected readonly avisar = signal(false);
  protected readonly ocupado = signal(false);
  protected readonly error = signal<string | null>(null);
  /** La clave de la cita nueva: se conserva hasta que se agende para que repetir no cree otra. */
  private clave = nuevoId();

  private readonly idAgenda = computed(() => this.agenda().id);
  protected readonly citas = resource({
    params: () => ({ id: this.idAgenda(), desde: this.desde(), hasta: this.hasta() }),
    loader: ({ params }) => this.api.citas(params.id, params.desde, params.hasta),
  });

  protected readonly grupos = computed(() => {
    const zona = this.agenda().zona;
    const porDia = new Map<string, Cita[]>();
    for (const c of this.citas.hasValue() ? this.citas.value() : []) {
      const dia = diaEnZona(c.inicio, zona);
      porDia.set(dia, [...(porDia.get(dia) ?? []), c]);
    }
    return [...porDia.entries()].sort(([a], [b]) => a.localeCompare(b)).map(([dia, citas]) => ({ dia, citas: citas.sort((x, y) => x.inicio.localeCompare(y.inicio)) }));
  });

  protected cuando(iso: string): string {
    return formatoEnZona(iso, this.agenda().zona);
  }

  protected hora(iso: string): string {
    return this.cuando(iso).split(', ').pop() ?? '';
  }

  protected etiquetaDia(dia: string): string {
    const [a, m, d] = dia.split('-').map(Number);
    return new Intl.DateTimeFormat('es-PE', { weekday: 'long', day: 'numeric', month: 'long' }).format(new Date(a, m - 1, d));
  }

  private async cargarHorarios(): Promise<void> {
    try {
      this.horarios.set((await this.api.disponibilidad(this.agenda().id)).items);
    } catch (x) {
      this.horarios.set([]);
      this.error.set(errorDeAgenda(x));
    }
  }

  protected async abrirNueva(): Promise<void> {
    this.error.set(null);
    this.accion.set(null);
    this.formulario.set(true);
    await this.cargarHorarios();
  }

  protected cerrarNueva(): void {
    this.formulario.set(false);
    this.error.set(null);
  }

  protected async agendar(): Promise<void> {
    const telefono = this.telefono().trim();
    if (!telefono || !this.horario()) return void this.error.set('Faltan el teléfono y el horario.');
    this.ocupado.set(true);
    this.error.set(null);
    try {
      await this.api.agendar(this.agenda().id, { telefono, nombre: this.nombre().trim(), inicio: this.horario() }, this.clave);
      this.clave = nuevoId();
      this.telefono.set('');
      this.nombre.set('');
      this.horario.set('');
      this.formulario.set(false);
      this.citas.reload();
    } catch (x) {
      this.error.set(errorDeAgenda(x));
      // Si el horario ya no está libre, la lista de elegir se vuelve a pedir.
      await this.cargarHorarios();
    } finally {
      this.ocupado.set(false);
    }
  }

  protected async abrirAccion(tipo: Accion['tipo'], cita: Cita): Promise<void> {
    this.error.set(null);
    this.formulario.set(false);
    this.avisar.set(false);
    this.horario.set('');
    this.accion.set({ tipo, cita });
    if (tipo === 'reagendar') await this.cargarHorarios();
  }

  protected marcar(c: Cita, asistio: boolean): Promise<void> {
    return this.correr(() => this.api.asistencia(c.id, asistio));
  }

  protected reagendar(): Promise<void> {
    const a = this.accion();
    if (!a || !this.horario()) return Promise.resolve(void this.error.set('Elige el nuevo horario.'));
    return this.correr(() => this.api.reagendar(a.cita.id, this.horario()));
  }

  protected cancelar(): Promise<void> {
    const a = this.accion();
    return a ? this.correr(() => this.api.cancelar(a.cita.id, this.avisar())) : Promise.resolve();
  }

  private async correr(llamada: () => Promise<unknown>): Promise<void> {
    this.ocupado.set(true);
    this.error.set(null);
    try {
      await llamada();
      this.accion.set(null);
      this.citas.reload();
    } catch (x) {
      this.error.set(errorDeAgenda(x));
      if (this.accion()?.tipo === 'reagendar') await this.cargarHorarios();
    } finally {
      this.ocupado.set(false);
    }
  }
}
