import { ChangeDetectionStrategy, Component, computed, effect, inject, input, output, signal, untracked } from '@angular/core';
import { EventosStore } from '../../../core/eventos/eventos-store';
import { OpcionCampana, OpcionesCampana } from '../../../core/redes-auto/opciones-campana';
import { CuentaAuto, FalloRedesAuto, PROPOSITOS, PreguntaFrecuente, PropositoEntrada, RedesAutoApi, TipoProposito } from '../../../core/redes-auto/redes-auto-api';

/** Lo que falta para guardar el propósito, en palabras llanas. Vacío = se puede guardar. */
export const MAX_GUIA = 1000;
export const MAX_PREGUNTAS = 20;

export function faltaDelProposito(tipo: TipoProposito | '', campana: string, boton: string, guia = '', preguntas: readonly PreguntaFrecuente[] = []): string | null {
  if (!tipo) return 'Elige qué hace esta cuenta.';
  if (tipo === 'EVENTO' && !campana) return 'Elige la campaña de esta cuenta.';
  if (tipo === 'GENERICO') {
    if (!guia.trim()) return 'Escribe qué hace esta cuenta y qué no hace: es lo único que podrá contestar.';
    if (guia.length > MAX_GUIA) return `La guía puede tener hasta ${MAX_GUIA} letras.`;
    if (preguntas.some((q) => !!q.pregunta.trim() !== !!q.respuesta.trim())) return 'Cada pregunta frecuente necesita la pregunta y su respuesta.';
  }
  if (boton.trim().length > 20) return 'El texto del botón puede tener hasta 20 letras.';
  return null;
}

/**
 * «¿Qué hace esta cuenta?» (spec 016): dos preguntas y un botón. Primero qué hace con un mensaje directo que ninguna
 * regla atiende; si habla de un evento, de cuál campaña. Lo que la cuenta no sepa hacer, no lo hace: calla.
 */
@Component({
  selector: 'app-auto-proposito',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <form class="panel" (submit)="$event.preventDefault(); guardar()" novalidate [attr.aria-label]="'Qué hace @' + cuenta().usuario">
      <fieldset>
        <legend>1. ¿Qué hace @{{ cuenta().usuario }} cuando alguien le escribe?</legend>
        <div class="opciones" role="radiogroup" aria-label="Qué hace esta cuenta">
          @for (o of propositos; track o.valor) {
            <label class="opcion">
              <input type="radio" name="proposito-{{ cuenta().id }}" [value]="o.valor" [checked]="tipo() === o.valor" (change)="tipo.set(o.valor)" />
              <span>{{ o.titulo }}<small>{{ o.ayuda }}</small></span>
            </label>
          }
        </div>
      </fieldset>

      @if (tipo() === 'EVENTO' || tipo() === 'SOLO_ENLACE') {
        <fieldset>
          <legend>2. {{ tipo() === 'EVENTO' ? '¿De qué campaña habla?' : '¿Con qué campaña? (opcional)' }}</legend>
          <label>
            <span class="sr-only">Campaña</span>
            <select [value]="campana()" (change)="campana.set($any($event.target).value)" [attr.aria-invalid]="intentado() && !!falta()">
              <option value="" [selected]="!campana()">{{ tipo() === 'EVENTO' ? 'Elige una campaña…' : 'Ninguna' }}</option>
              @for (c of campanas(); track c.id) {
                <option [value]="c.id" [selected]="c.id === campana()">{{ c.nombre }} ({{ c.evento }})</option>
              }
            </select>
          </label>
          @if (!campanas().length) { <p class="nota">Todavía no hay campañas activas. Crea una en «Campañas» y vuelve aquí.</p> }
          @if (tipo() === 'SOLO_ENLACE') {
            <label>
              <span class="etiqueta">Mensaje (opcional)</span>
              <textarea rows="2" maxlength="500" [value]="texto()" (input)="texto.set($any($event.target).value)" placeholder="¡Hola! Sigue la conversación por WhatsApp."></textarea>
            </label>
            <label>
              <span class="etiqueta">Texto del botón (opcional)</span>
              <input type="text" maxlength="20" [value]="boton()" (input)="boton.set($any($event.target).value)" placeholder="Seguir por WhatsApp" />
            </label>
          }
        </fieldset>
      }

      @if (tipo() === 'GENERICO') {
        <fieldset>
          <legend>2. La guía de la cuenta</legend>
          <label>
            <span class="etiqueta">¿Qué hace esta cuenta y qué no hace? (hasta {{ maxGuia }} letras)</span>
            <textarea rows="4" [attr.maxlength]="maxGuia" [value]="guia()" (input)="guia.set($any($event.target).value)" placeholder="Renaser Consulting asesora a empresas en ventas. No dicta talleres ni vende entradas." [attr.aria-invalid]="intentado() && !!falta()"></textarea>
            <span class="nota">Esto se envía tal cual cuando alguien pregunta qué hace la cuenta.</span>
          </label>
          <p class="etiqueta">Preguntas frecuentes (opcional, hasta {{ maxPreguntas }})</p>
          @for (q of preguntas(); track $index; let i = $index) {
            <div class="pregunta">
              <input type="text" maxlength="200" [value]="q.pregunta" (input)="cambiarPregunta(i, 'pregunta', $any($event.target).value)" placeholder="Pregunta, por ejemplo: ¿Atienden a pymes?" [attr.aria-label]="'Pregunta ' + (i + 1)" />
              <textarea rows="2" maxlength="600" [value]="q.respuesta" (input)="cambiarPregunta(i, 'respuesta', $any($event.target).value)" placeholder="Respuesta aprobada" [attr.aria-label]="'Respuesta ' + (i + 1)"></textarea>
              <button type="button" class="texto" (click)="quitarPregunta(i)" [attr.aria-label]="'Quitar la pregunta ' + (i + 1)">Quitar</button>
            </div>
          }
          @if (preguntas().length < maxPreguntas) { <button type="button" class="texto" (click)="agregarPregunta()">Agregar una pregunta</button> }
        </fieldset>
      }

      @if (intentado() && falta(); as f) { <p class="error" role="alert">{{ f }}</p> }
      @if (error(); as e) { <p class="error" role="alert">{{ e }}</p> }
      <div class="pie">
        <button type="button" (click)="cerrar.emit()">Cancelar</button>
        <button type="submit" class="primary" [disabled]="guardando()">{{ guardando() ? 'Guardando…' : 'Guardar' }}</button>
      </div>
    </form>
  `,
  styles: `
    :host { display: block; min-width: 0; }
    .sr-only { position: absolute; width: 1px; height: 1px; overflow: hidden; clip: rect(0 0 0 0); white-space: nowrap; }
    .panel { display: grid; gap: var(--e-4); padding: var(--e-4); background: var(--superficie-2); border-radius: var(--r-md); animation: entra 150ms var(--ease-out); }
    fieldset { display: grid; gap: var(--e-2); margin: 0; padding: 0; border: 0; min-width: 0; }
    legend { padding: 0; margin-bottom: var(--e-2); font-weight: 650; }
    label { display: grid; gap: var(--e-1); }
    label.opcion { display: flex; align-items: center; gap: var(--e-2); min-height: 2.5rem; cursor: pointer; }
    .opcion span { display: grid; }
    .opcion small, .nota { color: var(--texto-sec); font-size: var(--fs-xs); }
    input:not([type='radio']), select, textarea { width: 100%; box-sizing: border-box; }
    .nota { margin: 0; }
    .pregunta { display: grid; gap: var(--e-1); padding: var(--e-2); border: 1px solid var(--borde); border-radius: var(--r-md); }
    .etiqueta { margin: 0; font-weight: 550; }
    .texto { background: transparent; border-color: transparent; color: var(--acento-texto); justify-self: start; }
    .error { margin: 0; color: var(--mal-texto); font-size: var(--fs-sm); font-weight: 550; }
    [aria-invalid='true'] { border-color: var(--mal-texto); }
    .pie { display: flex; justify-content: flex-end; gap: var(--e-2); }
    @keyframes entra { from { opacity: 0; } }
  `,
})
export class PropositoCuentaEditor {
  private readonly api = inject(RedesAutoApi);
  private readonly opcionesCampana = inject(OpcionesCampana);
  private readonly eventos = inject(EventosStore);

  readonly cuenta = input.required<CuentaAuto>();
  readonly guardado = output<CuentaAuto>();
  readonly cerrar = output<void>();

  protected readonly propositos = PROPOSITOS;
  protected readonly tipo = signal<TipoProposito | ''>('');
  protected readonly campana = signal('');
  protected readonly texto = signal('');
  protected readonly boton = signal('');
  protected readonly guia = signal('');
  protected readonly preguntas = signal<PreguntaFrecuente[]>([]);
  protected readonly maxGuia = MAX_GUIA;
  protected readonly maxPreguntas = MAX_PREGUNTAS;
  protected readonly campanas = signal<OpcionCampana[]>([]);
  protected readonly intentado = signal(false);
  protected readonly guardando = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly falta = computed(() => faltaDelProposito(this.tipo(), this.campana(), this.boton(), this.guia(), this.preguntas()));

  constructor() {
    effect(() => {
      const p = this.cuenta().proposito;
      untracked(() => {
        // Una cuenta sin elegir empieza sin nada marcado: elegir es parte de la decisión.
        this.tipo.set(p && p.tipo !== 'NINGUNO' ? p.tipo : '');
        this.campana.set(p?.campana_id ?? '');
        this.texto.set(p?.texto ?? '');
        this.boton.set(p?.boton ?? '');
        this.guia.set(p?.guia ?? '');
        this.preguntas.set((p?.preguntas ?? []).map((q) => ({ ...q })));
      });
    });
    effect(() => {
      const lista = this.eventos.eventos.value() ?? [];
      untracked(() => void this.opcionesCampana.deEventos(lista).then((c) => this.campanas.set(c)));
    });
  }

  protected agregarPregunta(): void {
    this.preguntas.update((l) => [...l, { pregunta: '', respuesta: '' }]);
  }

  protected quitarPregunta(i: number): void {
    this.preguntas.update((l) => l.filter((_, n) => n !== i));
  }

  protected cambiarPregunta(i: number, campo: keyof PreguntaFrecuente, valor: string): void {
    this.preguntas.update((l) => l.map((q, n) => (n === i ? { ...q, [campo]: valor } : q)));
  }

  protected async guardar(): Promise<void> {
    this.intentado.set(true);
    const tipo = this.tipo();
    if (!tipo || this.falta() || this.guardando()) return;
    this.guardando.set(true);
    this.error.set(null);
    const entrada: PropositoEntrada = {
      tipo,
      campana_id: tipo === 'EVENTO' || tipo === 'SOLO_ENLACE' ? this.campana() || null : null,
      texto: tipo === 'SOLO_ENLACE' ? this.texto().trim() || null : null,
      boton: tipo === 'SOLO_ENLACE' ? this.boton().trim() || null : null,
      guia: tipo === 'GENERICO' ? this.guia().trim() : null,
      preguntas: tipo === 'GENERICO' ? this.preguntas().filter((q) => q.pregunta.trim() && q.respuesta.trim()).map((q) => ({ pregunta: q.pregunta.trim(), respuesta: q.respuesta.trim() })) : [],
    };
    try {
      this.guardado.emit(await this.api.cambiarProposito(this.cuenta().id, entrada));
    } catch (e) {
      this.error.set(e instanceof FalloRedesAuto ? e.message : 'No se pudo guardar. Vuelve a intentarlo.');
    } finally {
      this.guardando.set(false);
    }
  }
}
