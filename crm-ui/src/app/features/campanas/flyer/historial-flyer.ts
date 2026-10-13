import { HttpErrorResponse } from '@angular/common/http';
import { Component, inject, input, output, signal } from '@angular/core';
import type { FlyerVista, VersionFlyer, VersionResumen } from '../../../core/api/models';
import { formatoFechaHora } from '../../../shared/fechas';
import { FlyerService } from './flyer.service';
import {
  avisoDeError,
  costoDeVersionLegible,
  nombreDeAngulo,
  nombreDeDiseno,
  type Aviso,
} from './textos-flyer';

const MOTIVO_MAX = 300;

/**
 * El historial de versiones del flyer (specs/003, US3, FR-012 a FR-014, T039). Cada versión con su
 * número, ángulo, diseño, origen («chat» si salió de él, T060), fecha, costo, titular y valoración,
 * si está en uso y si tiene hallazgos.
 * Desde cada fila se abre, se pone en uso y se valora.
 *
 * - «Sirve» guarda al momento. «No sirve» pide en la misma fila un motivo opcional (hasta 300), que
 *   es lo que aprende el redactor en la siguiente generación (entrevista de T039).
 * - Una versión «no sirve» no se pone en uso: el botón sale desactivado y se ve el motivo. Marcar
 *   «no sirve» la que está en uso la saca de uso, y antes se avisa (entrevista de T037).
 * - Un 409 al poner en uso puede traer hallazgos nuevos de la revisión con los días de hoy: se pide
 *   a la pantalla que recargue y abra la versión, para verlos.
 *
 * Nada de `confirm()`: el aviso va en la misma fila, como en el resto de la consola.
 */
@Component({
  selector: 'app-historial-flyer',
  template: `
    <ol class="historial">
      @for (v of versiones(); track v.id) {
        <li [class.abierta]="v.id === abierta()" [attr.aria-current]="v.id === abierta() || null">
          <div class="cabecera">
            <strong>v{{ v.numero }} · {{ angulo(v) }} · {{ diseno(v) }}</strong>
            <span class="estados">
              @if (v.enUso) {
                <span class="estado" data-tono="ok">En uso</span>
              }
              @if (v.bloqueada) {
                <span class="estado" data-tono="mal">Con hallazgos</span>
              }
              @if (v.veredicto === 'SIRVE') {
                <span class="estado" data-tono="info">Sirve</span>
              } @else if (v.veredicto === 'NO_SIRVE') {
                <span class="estado" data-tono="aviso">No sirve</span>
              }
            </span>
          </div>
          <p class="titular">
            {{ v.titular }}
            @if (v.titularAcento) {
              <em>{{ v.titularAcento }}</em>
            }
          </p>
          <p class="nota">
            {{ v.origen === 'PERSONA' ? 'A mano' : v.desdeChat ? 'IA · chat' : 'IA' }} ·
            {{ fecha(v.creadoEn) }} ·
            {{ costo(v) }}
          </p>
          @if (v.veredicto === 'NO_SIRVE') {
            <p class="nota">
              {{
                v.motivoValoracion
                  ? 'Por qué no sirve: ' + v.motivoValoracion
                  : 'Marcada «no sirve», sin motivo.'
              }}
            </p>
          }

          <span class="acciones">
            @if (v.id === abierta()) {
              <span class="nota">Es la que se ve arriba</span>
            } @else {
              <button type="button" (click)="abrir.emit(v.id!)">Abrir</button>
            }
            @if (!archivada()) {
              @if (!v.enUso) {
                <button
                  type="button"
                  (click)="ponerEnUso(v)"
                  [disabled]="!!bloqueo(v) || !!ocupado()"
                  [attr.aria-describedby]="bloqueo(v) ? 'bloqueo-' + v.id : null"
                >
                  {{ ocupado() === v.id ? 'Poniendo en uso…' : 'Poner en uso' }}
                </button>
              }
              <button
                type="button"
                [attr.aria-pressed]="v.veredicto === 'SIRVE'"
                (click)="valorar(v, 'SIRVE', null)"
                [disabled]="v.veredicto === 'SIRVE' || !!ocupado()"
              >
                Sirve
              </button>
              <button
                type="button"
                [attr.aria-pressed]="v.veredicto === 'NO_SIRVE'"
                (click)="empezarNoSirve(v)"
                [disabled]="!!ocupado()"
              >
                No sirve
              </button>
            }
          </span>
          @if (!archivada() && !v.enUso && bloqueo(v); as b) {
            <p class="nota" [id]="'bloqueo-' + v.id">{{ b }}</p>
          }

          @if (valorando() === v.id) {
            <form
              class="no-sirve"
              (submit)="$event.preventDefault(); valorar(v, 'NO_SIRVE', motivo())"
            >
              @if (v.enUso) {
                <p class="caja aviso" role="status">
                  La v{{ v.numero }} está en uso: al marcarla «no sirve» sale de uso, y la campaña
                  se queda sin versión en uso hasta que elijas otra.
                </p>
              }
              <label class="campo">
                <span
                  >¿Por qué no sirve?
                  <small class="muted">(opcional; {{ motivo().length }}/{{ max }})</small></span
                >
                <textarea
                  rows="2"
                  [maxLength]="max"
                  [value]="motivo()"
                  (input)="motivo.set(valor($event))"
                ></textarea>
              </label>
              <span class="acciones">
                <button type="submit" class="primary" [disabled]="!!ocupado()">
                  {{
                    ocupado() === v.id
                      ? 'Guardando…'
                      : v.enUso
                        ? 'Marcar «no sirve» y sacarla de uso'
                        : 'Guardar «no sirve»'
                  }}
                </button>
                <button type="button" class="enlace" (click)="valorando.set(null)">Cancelar</button>
              </span>
            </form>
          }

          @if (aviso(); as a) {
            @if (a.id === v.id) {
              <p
                class="caja"
                [class.aviso]="a.aviso.tono === 'aviso'"
                [class.mal]="a.aviso.tono === 'mal'"
                role="alert"
              >
                {{ a.aviso.texto }}
              </p>
            }
          }
        </li>
      }
    </ol>
  `,
  styleUrl: '../campanas.css',
  styles: `
    .historial {
      list-style: none;
      margin: 0;
      padding: 0;
      display: flex;
      flex-direction: column;
    }
    .historial li {
      display: flex;
      flex-direction: column;
      gap: var(--e-2);
      padding: var(--e-3) 0;
      border-top: 1px solid var(--borde);
    }
    .historial li:first-child {
      border-top: none;
      padding-top: 0;
    }
    .historial li.abierta {
      border-left: 3px solid var(--tinta);
      padding-left: var(--e-3);
    }
    .estados {
      display: flex;
      flex-wrap: wrap;
      gap: var(--e-1);
    }
    .estado {
      padding: 0.1rem 0.5rem;
      border-radius: var(--r-sm);
      font-size: 0.875rem;
      font-weight: 600;
      white-space: nowrap;
      background: var(--superficie-2);
      color: var(--texto-sec);
    }
    .estado[data-tono='ok'] {
      background: var(--ok-fondo);
      color: var(--ok-texto);
    }
    .estado[data-tono='mal'] {
      background: var(--mal-fondo);
      color: var(--mal-texto);
    }
    .estado[data-tono='aviso'] {
      background: var(--aviso-fondo);
      color: var(--aviso-texto);
    }
    .estado[data-tono='info'] {
      background: var(--info-fondo);
      color: var(--info-texto);
    }
    .titular {
      margin: 0;
      font-weight: 600;
    }
    .titular em {
      font-style: normal;
      color: var(--texto-sec);
    }
    .nota {
      margin: 0;
    }
    .acciones button {
      min-height: 44px;
    }
    .no-sirve {
      display: flex;
      flex-direction: column;
      gap: var(--e-2);
    }
  `,
})
export class HistorialFlyer {
  readonly campanaId = input.required<string>();
  /** Como las da el servidor: la más nueva primero. */
  readonly versiones = input.required<VersionResumen[]>();
  /** La versión que se ve arriba, o null. */
  readonly abierta = input<string | null>(null);
  readonly archivada = input(false);

  /** Abrir la versión arriba, para verla, descargarla o revisar sus hallazgos. */
  readonly abrir = output<string>();
  /** La versión tal como queda tras valorarla; si era la que estaba en uso, ya no lo está. */
  readonly valorada = output<VersionFlyer>();
  /** El flyer tras poner una versión en uso. */
  readonly enUso = output<FlyerVista>();
  /** Un 409 al poner en uso: la revisión pudo dejar hallazgos nuevos en esa versión. */
  readonly rechazada = output<string>();

  private readonly flyer = inject(FlyerService);

  protected readonly max = MOTIVO_MAX;
  /** El id de la versión con una operación en marcha. */
  protected readonly ocupado = signal<string | null>(null);
  protected readonly valorando = signal<string | null>(null);
  protected readonly motivo = signal('');
  protected readonly aviso = signal<{ id: string; aviso: Aviso } | null>(null);

  /** El diseño de la versión (T060); las de antes de la ampliación son editoriales. */
  protected diseno(v: VersionResumen): string {
    return nombreDeDiseno(v.diseno);
  }

  protected angulo(v: VersionResumen): string {
    return nombreDeAngulo(v.angulo);
  }

  protected fecha(iso: string | undefined): string {
    return formatoFechaHora(iso);
  }

  protected costo(v: VersionResumen): string {
    return costoDeVersionLegible(v);
  }

  /** Por qué no se puede poner en uso, o null. */
  protected bloqueo(v: VersionResumen): string | null {
    if (v.veredicto === 'NO_SIRVE') {
      return 'Marcada «no sirve»: no se puede poner en uso. Márcala «sirve» si cambias de opinión.';
    }
    if (v.bloqueada) {
      return 'Tiene hallazgos abiertos: ábrela para corregirla o descartarlos con un motivo.';
    }
    return null;
  }

  protected valor(e: Event): string {
    return (e.target as HTMLTextAreaElement).value;
  }

  protected empezarNoSirve(v: VersionResumen): void {
    this.aviso.set(null);
    this.motivo.set(v.veredicto === 'NO_SIRVE' ? (v.motivoValoracion ?? '') : '');
    this.valorando.set(v.id!);
  }

  protected async valorar(
    v: VersionResumen,
    veredicto: 'SIRVE' | 'NO_SIRVE',
    motivo: string | null,
  ): Promise<void> {
    if (!v.id || this.ocupado()) {
      return;
    }
    this.ocupado.set(v.id);
    this.aviso.set(null);
    try {
      const nueva = await this.flyer.valorar(
        this.campanaId(),
        v.id,
        veredicto,
        motivo?.trim() || null,
      );
      this.valorando.set(null);
      this.valorada.emit(nueva);
    } catch (e) {
      this.aviso.set({ id: v.id, aviso: avisoDeError(e, 'guardar la valoración') });
    } finally {
      this.ocupado.set(null);
    }
  }

  protected async ponerEnUso(v: VersionResumen): Promise<void> {
    if (!v.id || this.ocupado()) {
      return;
    }
    this.ocupado.set(v.id);
    this.aviso.set(null);
    this.valorando.set(null);
    try {
      this.enUso.emit(await this.flyer.ponerEnUso(this.campanaId(), v.id));
    } catch (e) {
      this.aviso.set({ id: v.id, aviso: avisoDeError(e, 'poner en uso la versión') });
      if (e instanceof HttpErrorResponse && e.status === 409) {
        this.rechazada.emit(v.id);
      }
    } finally {
      this.ocupado.set(null);
    }
  }
}
