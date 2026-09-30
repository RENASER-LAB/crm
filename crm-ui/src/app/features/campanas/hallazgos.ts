import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, effect, inject, input, output, signal } from '@angular/core';
import {
  CampanasApi,
  ESTADOS_REVISION,
  Hallazgo,
  Revision,
  Tono,
  errorDeMotivo,
  tipoLegible,
} from '../../core/campanas/campanas-api';
import { errorLegible } from '../../core/eventos/gestion-eventos';

/** Cada cuánto se vuelve a preguntar mientras la revisión está en curso. */
export const SONDEO_MS = 3000;

const TONO_REVISION: Record<Revision['estado'], Tono> = {
  EN_CURSO: 'info',
  SIN_HALLAZGOS: 'ok',
  CON_HALLAZGOS: 'mal',
  NO_DISPONIBLE: 'aviso',
  DESACTUALIZADA: 'aviso',
};

/**
 * La revisión de la versión vigente: lo que no cuadra con el evento, dicho para alguien de
 * marketing.
 *
 * Cada hallazgo va en tres pasos: **el texto exacto del HTML** (resaltado) → **lo que dice el CRM**
 * → **la corrección sugerida** (con botón copiar, para pegarla en el mensaje a diseño). La consola
 * nunca corrige el HTML (constitución VII): o se sube la versión corregida o se descarta el
 * hallazgo con un motivo, que queda en la auditoría.
 *
 * Mientras la revisión está `EN_CURSO`, avisa a quien la usa cada 3 s (`cambio`) para que vuelva a
 * pedir el detalle.
 */
@Component({
  selector: 'app-hallazgos',
  template: `
    @let r = revision();
    <div class="cabecera">
      <h2>Revisión{{ r ? ' de la v' + r.version : '' }}</h2>
      @if (r) {
        <span class="estado" [attr.data-tono]="tono()">{{ estados[r.estado] }}</span>
      }
      <span class="acciones">
        <button type="button" (click)="relanzar()" [disabled]="!r || r.estado === 'EN_CURSO' || relanzando()">
          {{ relanzando() ? 'Relanzando…' : 'Relanzar revisión' }}
        </button>
      </span>
    </div>

    @if (!r) {
      <p class="ayuda">Sube un HTML y el CRM lo compara con el evento: fechas, días de la semana, año, hora y sede.</p>
    } @else {
      <p class="ayuda">{{ motor(r.motor) }}</p>
      @switch (r.estado) {
        @case ('EN_CURSO') {
          <p class="caja" role="status">Comparando la landing con el evento… Esta pantalla se actualiza sola.</p>
        }
        @case ('NO_DISPONIBLE') {
          <p class="caja aviso" role="status">La IA no respondió: solo se hicieron las comprobaciones automáticas (día de
            la semana contra fecha, fechas fuera del evento y año). Revisa horas y sede a mano antes de aprobar.</p>
        }
        @case ('DESACTUALIZADA') {
          <p class="caja aviso" role="status">El evento cambió (fechas, horas o sede) después de esta revisión. Relánzala
            antes de aprobar.</p>
        }
        @case ('SIN_HALLAZGOS') {
          <p class="caja ok" role="status">Todo cuadra con el evento.</p>
        }
      }

      @if (abiertos().length) {
        <ul class="hallazgos" aria-label="Hallazgos abiertos">
          @for (h of abiertos(); track h.id) {
            <li class="hallazgo" [attr.data-severidad]="h.severidad">
              <div class="linea">
                <span class="estado" [attr.data-tono]="h.severidad === 'BLOQUEANTE' ? 'mal' : 'aviso'">
                  {{ h.severidad === 'BLOQUEANTE' ? 'Bloquea la entrega' : 'Aviso' }}</span>
                <strong>{{ tipo(h.tipo) }}</strong>
                <small class="muted">{{ h.origen === 'IA' ? 'Detectado por la IA' : 'Comprobación automática' }}</small>
              </div>
              <dl class="pasos">
                <div><dt>En el HTML dice</dt><dd><mark class="fragmento">{{ h.fragmento }}</mark></dd></div>
                <div><dt>El CRM dice</dt><dd>{{ h.esperado }}</dd></div>
                @if (h.sugerencia) {
                  <div><dt>Sugerencia</dt>
                    <dd class="sugerencia"><span>{{ h.sugerencia }}</span>
                      <button type="button" class="enlace" (click)="copiar(h)">{{ copiado() === h.id ? 'Copiado ✓' : 'Copiar' }}</button></dd></div>
                }
              </dl>
              @if (descartando() === h.id) {
                <form class="descarte" (submit)="$event.preventDefault(); descartar(h)">
                  <label class="campo">
                    <span class="etiqueta">¿Por qué no hay que corregirlo?</span>
                    <textarea rows="2" maxlength="500" [value]="motivo()" (input)="motivo.set(valor($event))"
                              placeholder="Ej.: es la fecha de cierre de inscripciones, va a propósito"></textarea>
                    <small class="muted">{{ motivo().trim().length }}/500 · mínimo 5. Queda en la auditoría con tu usuario.</small>
                  </label>
                  <span class="acciones">
                    <button type="submit" class="primary" [disabled]="!!errorMotivo() || enviando()">
                      {{ enviando() ? 'Descartando…' : 'Descartar hallazgo' }}</button>
                    <button type="button" class="enlace" (click)="descartando.set(null)">Cancelar</button>
                  </span>
                </form>
              } @else {
                <span class="acciones">
                  <button type="button" class="enlace" (click)="abrirDescarte(h)">Descartar…</button>
                </span>
              }
            </li>
          }
        </ul>
      }
      <p class="mensaje" aria-live="polite">@if (aviso(); as a) { <span [class.error]="a.malo">{{ a.texto }}</span> }</p>

      @if (cerrados().length) {
        <details class="historial">
          <summary>Resueltos y descartados ({{ cerrados().length }})</summary>
          <ul>
            @for (h of cerrados(); track h.id) {
              <li><strong>{{ tipo(h.tipo) }}</strong> · «{{ h.fragmento }}» ·
                @if (h.estado === 'DESCARTADO') { descartado: {{ h.motivoDescarte }} } @else { resuelto con una versión nueva }
              </li>
            }
          </ul>
        </details>
      }
    }
  `,
  styleUrl: './campanas.css',
  styles: `
    .hallazgos { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: var(--e-3); }
    .hallazgo { display: flex; flex-direction: column; gap: var(--e-2); padding: var(--e-3); border: 1px solid var(--borde); border-left: 4px solid var(--aviso-texto); border-radius: var(--r-sm); }
    .hallazgo[data-severidad='BLOQUEANTE'] { border-left-color: var(--peligro); }
    .linea { display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-1) var(--e-2); font-size: 0.875rem; }
    .pasos { margin: 0; display: grid; grid-template-columns: repeat(auto-fit, minmax(min(100%, 12rem), 1fr)); gap: var(--e-2) var(--e-4); font-size: 0.875rem; }
    .pasos dt { font-size: 0.6875rem; text-transform: uppercase; letter-spacing: 0.04em; color: var(--texto-sec); }
    .pasos dd { margin: 0; overflow-wrap: anywhere; }
    .fragmento { padding: 0 0.25rem; border-radius: 0.25rem; background: var(--mal-fondo); color: var(--mal-texto); font-weight: 600; }
    .sugerencia { display: flex; flex-wrap: wrap; align-items: baseline; gap: var(--e-1); font-weight: 600; }
    .descarte { display: flex; flex-direction: column; gap: var(--e-2); }
    .historial { font-size: 0.875rem; }
    .historial summary { cursor: pointer; color: var(--texto-sec); }
    .historial ul { margin: var(--e-2) 0 0; padding-left: var(--e-5); display: flex; flex-direction: column; gap: var(--e-1); }
  `,
})
export class Hallazgos {
  private readonly api = inject(CampanasApi);

  readonly varianteId = input.required<string>();
  readonly revision = input<Revision | null>(null);
  /** Algo cambió (o toca volver a preguntar): quien lo usa recarga el detalle. */
  readonly cambio = output<void>();

  protected readonly estados = ESTADOS_REVISION;
  protected readonly tipo = tipoLegible;
  protected readonly tono = computed(() => {
    const r = this.revision();
    return r ? TONO_REVISION[r.estado] : 'neutro';
  });
  /** Primero lo que bloquea, luego los avisos. */
  protected readonly abiertos = computed(() =>
    (this.revision()?.hallazgos ?? [])
      .filter((h) => h.estado === 'ABIERTO')
      .sort((a, b) => Number(a.severidad !== 'BLOQUEANTE') - Number(b.severidad !== 'BLOQUEANTE')),
  );
  protected readonly cerrados = computed(() => (this.revision()?.hallazgos ?? []).filter((h) => h.estado !== 'ABIERTO'));

  protected readonly descartando = signal<string | null>(null);
  protected readonly motivo = signal('');
  protected readonly errorMotivo = computed(() => errorDeMotivo(this.motivo()));
  protected readonly enviando = signal(false);
  protected readonly relanzando = signal(false);
  protected readonly copiado = signal<string | null>(null);
  protected readonly aviso = signal<{ texto: string; malo: boolean } | null>(null);

  constructor() {
    // Sondeo mientras la revisión está en curso; se corta solo al cambiar de estado o al salir.
    effect((onCleanup) => {
      if (this.revision()?.estado !== 'EN_CURSO') return;
      const t = setInterval(() => this.cambio.emit(), SONDEO_MS);
      onCleanup(() => clearInterval(t));
    });
  }

  protected valor(e: Event): string {
    return (e.target as HTMLTextAreaElement).value;
  }

  protected motor(motor: string): string {
    return motor.includes('IA')
      ? 'Comprobaciones automáticas y revisión con IA contra las fechas, horas y sede del evento.'
      : 'Comprobaciones automáticas contra las fechas del evento (sin IA).';
  }

  protected abrirDescarte(h: Hallazgo): void {
    this.descartando.set(h.id);
    this.motivo.set('');
    this.aviso.set(null);
  }

  protected async descartar(h: Hallazgo): Promise<void> {
    const error = this.errorMotivo();
    if (error) return this.aviso.set({ texto: error, malo: true });
    this.enviando.set(true);
    try {
      await this.api.descartarHallazgo(h.id, this.motivo().trim());
      this.descartando.set(null);
      this.aviso.set({ texto: `Descartado: «${h.fragmento}». Quedó en la auditoría.`, malo: false });
      this.cambio.emit();
    } catch (e) {
      const yaNo = e instanceof HttpErrorResponse && e.status === 409;
      this.aviso.set({ texto: yaNo ? 'Ese hallazgo ya no estaba abierto.' : errorLegible(e, 'No se pudo descartar.'), malo: !yaNo });
      if (yaNo) this.cambio.emit();
    } finally {
      this.enviando.set(false);
    }
  }

  protected async relanzar(): Promise<void> {
    this.relanzando.set(true);
    try {
      await this.api.relanzarRevision(this.varianteId());
      this.aviso.set({ texto: 'Revisión relanzada.', malo: false });
      this.cambio.emit();
    } catch (e) {
      this.aviso.set({ texto: errorLegible(e, 'No se pudo relanzar la revisión.'), malo: true });
    } finally {
      this.relanzando.set(false);
    }
  }

  protected async copiar(h: Hallazgo): Promise<void> {
    try {
      await navigator.clipboard.writeText(h.sugerencia);
      this.copiado.set(h.id);
    } catch {
      this.aviso.set({ texto: 'No se pudo copiar: selecciónalo y cópialo a mano.', malo: true });
    }
  }
}
