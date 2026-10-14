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
 * → **la corrección sugerida** (con botón copiar, para pegarla en el mensaje a diseño). Tres salidas:
 *
 * - **Arreglar**: el CRM cambia ese texto en el HTML y sube una versión nueva, que se revisa sola.
 *   La anterior queda intacta. Las fechas vienen con una propuesta por día del evento, escrita en
 *   el estilo del original («Vie. 18» → «Mié. 30»).
 * - **Subir una versión corregida** por diseño.
 * - **Descartar** con un motivo, que queda en la auditoría. El formulario sin conectar no se
 *   descarta: aprobarlo publicaría una landing que no registra a nadie.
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
        @if (conPropuesta().length > 1 && !confirmandoTodo()) {
          <button type="button" class="primary" (click)="confirmandoTodo.set(true)" [disabled]="arreglandoAhora()">
            Arreglar todo ({{ conPropuesta().length }})</button>
        }
        <button type="button" (click)="relanzar()" [disabled]="!r || r.estado === 'EN_CURSO' || relanzando()">
          {{ relanzando() ? 'Relanzando…' : 'Relanzar revisión' }}
        </button>
      </span>
    </div>

    @if (!r) {
      <p class="ayuda">Sube la página y el CRM la compara con la campaña: fechas, días de la semana, año, hora y sede.</p>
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

      @if (confirmandoTodo()) {
        <div class="caja arreglo-todo">
          <p><strong>Se cambiarán estos textos en la página</strong> y se creará una versión nueva, que se revisa sola.
            La versión actual queda intacta.</p>
          <ul>
            @for (h of conPropuesta(); track h.id) {
              <li><mark class="fragmento">{{ h.fragmento }}</mark> → <strong>{{ h.propuestas![0].texto }}</strong></li>
            }
          </ul>
          <span class="acciones">
            <button type="button" class="primary" (click)="arreglarTodo()" [disabled]="arreglandoAhora()">
              {{ arreglandoAhora() ? 'Arreglando…' : 'Sí, arreglar y crear versión nueva' }}</button>
            <button type="button" class="enlace" (click)="confirmandoTodo.set(false)">Cancelar</button>
          </span>
        </div>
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
                <div><dt>En la página dice</dt><dd><mark class="fragmento">{{ h.fragmento }}</mark></dd></div>
                <div><dt>El CRM dice</dt><dd>{{ h.esperado }}</dd></div>
                @if (h.sugerencia) {
                  <div><dt>Sugerencia</dt>
                    <dd class="sugerencia"><span>{{ h.sugerencia }}</span>
                      <button type="button" class="enlace" (click)="copiar(h)">{{ copiado() === h.id ? 'Copiado ✓' : 'Copiar' }}</button></dd></div>
                }
              </dl>
              @if (arreglando() === h.id) {
                <form class="arreglo" (submit)="$event.preventDefault(); arreglar(h)">
                  @if ((h.propuestas ?? []).length > 1) {
                    <fieldset>
                      <legend class="etiqueta">¿Por cuál lo cambio?</legend>
                      @for (p of h.propuestas; track p.texto) {
                        <label class="opcion">
                          <input type="radio" name="propuesta-{{ h.id }}" [checked]="texto() === p.texto"
                                 (change)="texto.set(p.texto)" />
                          <span>{{ p.etiqueta }}: <strong>{{ p.texto }}</strong></span>
                        </label>
                      }
                    </fieldset>
                  }
                  <label class="campo">
                    <span class="etiqueta">Texto nuevo</span>
                    <input [value]="texto()" (input)="texto.set(valor($event))" maxlength="200" />
                  </label>
                  @if (texto().trim()) {
                    <p class="previa"><mark class="fragmento">{{ h.fragmento }}</mark> → <strong>{{ texto().trim() }}</strong></p>
                  }
                  <small class="muted">Se cambia en todo el texto visible de la landing (no en el código) y se crea una
                    versión nueva, que se revisa sola. La actual queda intacta.</small>
                  <span class="acciones">
                    <button type="submit" class="primary" [disabled]="!texto().trim() || texto().trim() === h.fragmento || arreglandoAhora()">
                      {{ arreglandoAhora() ? 'Arreglando…' : 'Aplicar y crear versión nueva' }}</button>
                    <button type="button" class="enlace" (click)="arreglando.set(null)">Cancelar</button>
                  </span>
                </form>
              } @else if (descartando() === h.id) {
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
                  @if (h.arreglable) {
                    <button type="button" (click)="abrirArreglo(h)">Arreglar</button>
                  }
                  @if (h.tipo !== 'FORMULARIO_INCOMPLETO') {
                    <button type="button" class="enlace" (click)="abrirDescarte(h)">Descartar…</button>
                  } @else {
                    <small class="muted">Se corrige en el diseño: sin estos campos la landing no registra a nadie.</small>
                  }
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
    .pasos dt { font-size: 0.875rem; text-transform: uppercase; letter-spacing: 0.04em; color: var(--texto-sec); }
    .pasos dd { margin: 0; overflow-wrap: anywhere; }
    .fragmento { padding: 0 0.25rem; border-radius: 0.25rem; background: var(--mal-fondo); color: var(--mal-texto); font-weight: 600; }
    .sugerencia { display: flex; flex-wrap: wrap; align-items: baseline; gap: var(--e-1); font-weight: 600; }
    .descarte, .arreglo { display: flex; flex-direction: column; gap: var(--e-2); }
    .arreglo fieldset { margin: 0; padding: 0; border: 0; display: flex; flex-direction: column; gap: var(--e-1); }
    .arreglo .opcion { display: flex; align-items: center; gap: var(--e-2); font-size: 0.875rem; cursor: pointer; }
    .arreglo input:not([type='radio']) { font: inherit; padding: 0.4rem 0.6rem; border: 1px solid var(--borde); border-radius: var(--r-sm); max-width: 28rem; }
    .previa { margin: 0; font-size: 0.875rem; }
    .arreglo-todo { display: flex; flex-direction: column; gap: var(--e-2); }
    .arreglo-todo ul { margin: 0; padding-left: var(--e-5); display: flex; flex-direction: column; gap: var(--e-1); font-size: 0.875rem; }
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

  /** Los que tienen al menos una propuesta: «Arreglar todo» usa la primera de cada uno. */
  protected readonly conPropuesta = computed(() => this.abiertos().filter((h) => h.arreglable && h.propuestas?.length));
  protected readonly arreglando = signal<string | null>(null);
  protected readonly texto = signal('');
  protected readonly arreglandoAhora = signal(false);
  protected readonly confirmandoTodo = signal(false);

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

  protected abrirArreglo(h: Hallazgo): void {
    this.descartando.set(null);
    this.arreglando.set(h.id);
    this.texto.set(h.propuestas?.[0]?.texto ?? '');
    this.aviso.set(null);
  }

  protected arreglar(h: Hallazgo): Promise<void> {
    return this.aplicar([{ hallazgoId: h.id, por: this.texto().trim() }], [h]);
  }

  protected arreglarTodo(): Promise<void> {
    const todos = this.conPropuesta();
    return this.aplicar(todos.map((h) => ({ hallazgoId: h.id, por: h.propuestas![0].texto })), todos);
  }

  private async aplicar(cambios: { hallazgoId: string; por: string }[], hallazgos: Hallazgo[]): Promise<void> {
    this.arreglandoAhora.set(true);
    try {
      const { resultado } = await this.api.arreglar(this.varianteId(), cambios);
      const perdidos = hallazgos.filter((h) => resultado.noEncontrados.includes(h.id)).map((h) => `«${h.fragmento}»`);
      const falta = perdidos.length
        ? ` No se encontró tal cual en la página (suele estar partido por negritas): ${perdidos.join(', ')}. Corrígelo en el diseño.`
        : '';
      this.aviso.set(
        resultado.sinCambios
          ? { texto: `No se cambió nada.${falta}`, malo: true }
          : { texto: `Arreglado: se creó la v${resultado.version} y se está revisando.${falta}`, malo: perdidos.length > 0 },
      );
      this.arreglando.set(null);
      this.confirmandoTodo.set(false);
      this.cambio.emit();
    } catch (e) {
      this.aviso.set({ texto: errorLegible(e, 'No se pudo arreglar.'), malo: true });
    } finally {
      this.arreglandoAhora.set(false);
    }
  }

  protected abrirDescarte(h: Hallazgo): void {
    this.arreglando.set(null);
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
