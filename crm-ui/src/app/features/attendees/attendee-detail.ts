import { Component, computed, inject, input, resource, signal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { Api } from '../../core/api/api';
import { apiAsistentesIdDelete } from '../../core/api/fn/operations/api-asistentes-id-delete';
import { apiAsistentesIdGet } from '../../core/api/fn/operations/api-asistentes-id-get';
import { apiAsistentesIdReenviarQrPost } from '../../core/api/fn/operations/api-asistentes-id-reenviar-qr-post';
import { apiCheckinManualPost } from '../../core/api/fn/operations/api-checkin-manual-post';
import { MIN_MOTIVO, puedeRegistrarManual } from '../../core/checkin/checkin-manual';
import { DiasStore } from '../../core/eventos/dias-store';
import { SettingsStore } from '../../core/settings/settings-store';
import { formatoDia, formatoFechaHora } from '../../shared/fechas';

type Accion = null | 'reenviar' | 'manual';

/** Lo que hay que escribir para borrar: un clic suelto no puede llevarse un registro real. */
const PALABRA_ELIMINAR = 'ELIMINAR';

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
        <div class="acciones">
          <a class="boton-enlace" [routerLink]="['/contactos', a.id]">Ver ficha del contacto</a>
          <button (click)="abrir('reenviar')" [disabled]="accion() === 'reenviar'">Reenviar QR</button>
          <button (click)="abrir('manual')" [disabled]="accion() === 'manual'">Check-in manual</button>
          <button class="enlace peligro" (click)="abrirEliminar()" [disabled]="eliminando()">Eliminar registro</button>
        </div>
      </header>

      <div class="card ficha">
        <div>
          <span class="etiqueta">Teléfono</span>
          @if (a.telefono; as tel) {
            <span class="num contacto">
              <a [href]="'tel:' + tel">{{ tel }}</a>
              <a [href]="'https://wa.me/' + tel.replace('+', '')" target="_blank" rel="noopener">WhatsApp ↗</a>
            </span>
          } @else {
            <span class="num">—</span>
          }
        </div>
        <div><span class="etiqueta">Días inscritos</span><span>{{ textoDias(a.dias) }}</span></div>
        <div><span class="etiqueta">Último contacto</span><span>{{ fechaHora(a.ultimoContacto) }}</span></div>
      </div>

      @if (aviso(); as msg) {
        <p class="card resultado" [class.mal]="avisoEsError()">{{ msg }}</p>
      }

      @if (confirmandoEliminar()) {
        <section class="card panel eliminar">
          <h2>Eliminar este registro</h2>
          <p class="nota">
            Pensado para registros de prueba. Se borran la inscripción de <strong>{{ a.nombre }}</strong>,
            sus entradas (el QR deja de valer), sus escaneos y sus envíos programados.
            <strong>No se puede deshacer.</strong> La conversación de WhatsApp se conserva y queda
            constancia en la auditoría.
          </p>
          <p class="nota muted">
            Para alguien real que no quiere más mensajes no se elimina: se le da de baja.
          </p>

          @if (!staff()) {
            <p class="nota error">
              Falta tu nombre en <a routerLink="/ajustes">Ajustes</a>. Sin eso no se puede registrar
              quién eliminó el registro.
            </p>
          } @else {
            <label>
              <span class="etiqueta">Escribe {{ palabraEliminar }} para confirmar</span>
              <input
                [value]="confirmacion()"
                (input)="confirmacion.set($any($event.target).value)"
                autocomplete="off"
              />
            </label>
          }

          <div class="botones">
            <button (click)="cancelarEliminar()" [disabled]="eliminando()">Cancelar</button>
            <button class="peligro-lleno" (click)="eliminar()" [disabled]="!puedeEliminar() || eliminando()">
              {{ eliminando() ? 'Eliminando…' : 'Eliminar definitivamente' }}
            </button>
          </div>
        </section>
      }

      @if (accion(); as modo) {
        <section class="card panel">
          <h2>{{ modo === 'reenviar' ? 'Reenviar el código QR' : 'Dejar entrar a mano' }}</h2>

          @if (!eventoElegido()) {
            <p class="nota error">
              Elige primero un evento en la barra superior. Sin evento no se sabe a qué día
              corresponde cada fecha.
            </p>
          } @else if (diasDisponibles().length === 0) {
            <p class="nota error">
              Este evento no declara días, o ninguno coincide con los de esta persona.
            </p>
          } @else {
            <label>
              <span class="etiqueta">Día</span>
              <select [value]="diaElegido() ?? ''" (change)="diaElegido.set($any($event.target).value)">
                @for (d of diasDisponibles(); track d.diaEventoId) {
                  <option [value]="d.diaEventoId">{{ dia(d.fecha) }}</option>
                }
              </select>
            </label>

            @if (modo === 'manual') {
              <label>
                <span class="etiqueta">Motivo</span>
                <textarea
                  rows="2"
                  placeholder="Por qué se deja entrar sin escanear"
                  [value]="motivo()"
                  (input)="motivo.set($any($event.target).value)"
                ></textarea>
              </label>
              <p class="nota muted">
                Queda en la auditoría junto a tu nombre. Mínimo {{ minMotivo }} caracteres.
              </p>

              @if (!staff()) {
                <p class="nota error">
                  Falta tu nombre en <a routerLink="/ajustes">Ajustes</a>. Sin eso no se puede
                  registrar quién autorizó la entrada.
                </p>
              }
            }

            <div class="botones">
              <button (click)="cerrar()">Cancelar</button>
              <button class="primary" (click)="confirmar(modo)" [disabled]="!puedeConfirmar(modo) || enviando()">
                {{ enviando() ? 'Enviando…' : modo === 'reenviar' ? 'Reenviar' : 'Registrar entrada' }}
              </button>
            </div>
          }
        </section>
      }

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
                    <td>{{ dia(fechaDe(s.diaEventoId)) }}</td>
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

    /* wa.me quiere el número sin el "+". Es el atajo que de verdad se usa cuando
       alguien no aparece: escribir, no llamar. */
    .contacto {
      display: flex;
      align-items: baseline;
      gap: var(--e-3);
      font-variant-numeric: tabular-nums;

      a { color: inherit; text-decoration: none; }
      a:hover { text-decoration: underline; }
      a:last-child { font-size: 0.875rem; color: var(--texto-sec); }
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

    .panel {
      padding: var(--e-4);
      margin-bottom: var(--e-5);
      display: flex;
      flex-direction: column;
      gap: var(--e-3);

      label { display: flex; flex-direction: column; gap: var(--e-1); max-width: 28rem; }
      textarea {
        font: inherit;
        padding: 0.45rem 0.7rem;
        border: 1px solid var(--c-300);
        border-radius: var(--r-sm);
        resize: vertical;
      }
      textarea:focus { border-color: var(--tinta); }
      textarea:focus-visible { outline: 2px solid var(--acento); outline-offset: 1px; }
      .botones { display: flex; gap: var(--e-2); }
    }

    .resultado {
      padding: var(--e-3) var(--e-4);
      margin: 0 0 var(--e-5);
      border-left: 3px solid var(--puerta-ok);
      &.mal { border-left-color: var(--peligro); color: var(--peligro); }
    }

    section { margin-bottom: var(--e-5); }
    h2 { margin-bottom: var(--e-2); }

    .nota { margin: 0; font-size: 0.875rem; max-width: 52ch; }

    .panel.eliminar { border-left: 3px solid var(--peligro); }
    .panel input {
      font: inherit;
      padding: 0.45rem 0.7rem;
      border: 1px solid var(--c-300);
      border-radius: var(--r-sm);
    }
    button.enlace.peligro { color: var(--peligro); }
    button.peligro-lleno { background: var(--peligro); border-color: var(--peligro); color: var(--c-0); }
    button.peligro-lleno:hover:not(:disabled) { background: var(--peligro); opacity: 0.9; }

    .modo { font-size: 0.875rem; font-weight: 600; color: var(--texto-sec); }
    .modo.manual { color: var(--ambar-texto); }
  `,
})
export class AttendeeDetail {
  private readonly api = inject(Api);
  private readonly settings = inject(SettingsStore);
  private readonly diasStore = inject(DiasStore);
  private readonly router = inject(Router);

  /** Parámetro de ruta, enlazado por withComponentInputBinding(). */
  readonly id = input.required<string>();

  protected readonly minMotivo = MIN_MOTIVO;
  protected readonly staff = this.settings.staffUsuario;
  protected readonly eventoElegido = computed(() => this.settings.eventoId() !== null);

  protected readonly accion = signal<Accion>(null);
  protected readonly diaElegido = signal<string | null>(null);
  protected readonly motivo = signal('');
  protected readonly enviando = signal(false);
  protected readonly aviso = signal<string | null>(null);
  protected readonly avisoEsError = signal(false);

  protected readonly palabraEliminar = PALABRA_ELIMINAR;
  protected readonly confirmandoEliminar = signal(false);
  protected readonly confirmacion = signal('');
  protected readonly eliminando = signal(false);
  protected readonly puedeEliminar = computed(
    () => !!this.staff().trim() && this.confirmacion().trim().toUpperCase() === PALABRA_ELIMINAR,
  );

  protected readonly asistente = resource({
    params: () => ({ id: this.id() }),
    loader: ({ params }) => this.api.invoke(apiAsistentesIdGet, params),
  });

  /** Solo los días del evento activo a los que esta persona está inscrita. */
  protected readonly diasDisponibles = computed(() =>
    this.diasStore.diasDelAsistente(this.asistente.value()?.dias),
  );

  protected readonly fechaHora = formatoFechaHora;
  protected readonly dia = formatoDia;

  /** El historial trae `diaEventoId`; se muestra como fecha si se puede resolver. */
  protected fechaDe(diaEventoId?: string): string | undefined {
    return this.diasStore.dias.value()?.find((d) => d.diaEventoId === diaEventoId)?.fecha;
  }

  protected textoDias(dias?: Array<string>): string {
    return dias?.length ? dias.map(formatoDia).join(' · ') : '—';
  }

  protected abrirEliminar(): void {
    this.cerrar();
    this.aviso.set(null);
    this.confirmacion.set('');
    this.confirmandoEliminar.set(true);
  }

  protected cancelarEliminar(): void {
    this.confirmandoEliminar.set(false);
    this.confirmacion.set('');
  }

  /** Borrado hecho: esta ficha ya no existe, se vuelve a la lista. */
  protected async eliminar(): Promise<void> {
    const id = this.asistente.value()?.id;
    if (!id || !this.puedeEliminar()) return;

    this.eliminando.set(true);
    try {
      await this.api.invoke(apiAsistentesIdDelete, { id, staffUsuario: this.staff().trim() });
      await this.router.navigateByUrl('/asistentes');
    } catch {
      this.informar('No se pudo eliminar el registro. Revisa la conexión con el backend.', true);
    } finally {
      this.eliminando.set(false);
    }
  }

  protected abrir(modo: Exclude<Accion, null>): void {
    this.cancelarEliminar();
    this.aviso.set(null);
    this.motivo.set('');
    this.accion.set(modo);
    this.diaElegido.set(this.diasDisponibles()[0]?.diaEventoId ?? null);
  }

  protected cerrar(): void {
    this.accion.set(null);
    this.diaElegido.set(null);
    this.motivo.set('');
  }

  /**
   * Reenviar el código solo necesita día. El ingreso a mano aplica la regla
   * compartida de core/checkin/checkin-manual, la misma que usa el escáner.
   */
  protected puedeConfirmar(modo: Exclude<Accion, null>): boolean {
    if (!this.diaElegido()) return false;
    if (modo === 'reenviar') return true;
    return puedeRegistrarManual({
      asistenteId: this.asistente.value()?.id,
      diaEventoId: this.diaElegido(),
      motivo: this.motivo(),
      staffUsuario: this.staff(),
    });
  }

  protected async confirmar(modo: Exclude<Accion, null>): Promise<void> {
    const diaEventoId = this.diaElegido();
    const asistenteId = this.asistente.value()?.id;
    if (!diaEventoId || !asistenteId || !this.puedeConfirmar(modo)) return;

    this.enviando.set(true);
    try {
      if (modo === 'reenviar') {
        await this.api.invoke(apiAsistentesIdReenviarQrPost, {
          id: asistenteId,
          body: { diaEventoId },
        });
        this.informar('Se encoló el reenvío. El código anterior queda invalidado.', false);
      } else {
        const r = await this.api.invoke(apiCheckinManualPost, {
          body: {
            asistenteId,
            diaEventoId,
            motivo: this.motivo().trim(),
            staffUsuario: this.staff().trim(),
          },
        });
        this.informar(
          r.resultado === 'VALIDO'
            ? 'Entrada registrada a mano. Queda en la auditoría con tu nombre y el motivo.'
            : `El servidor respondió ${r.resultado}.`,
          r.resultado !== 'VALIDO',
        );
      }

      this.cerrar();
      this.asistente.reload();
    } catch {
      this.informar('No se pudo completar la operación. Revisa la conexión con el backend.', true);
    } finally {
      this.enviando.set(false);
    }
  }

  private informar(mensaje: string, esError: boolean): void {
    this.aviso.set(mensaje);
    this.avisoEsError.set(esError);
  }
}
