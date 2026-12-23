import { ChangeDetectionStrategy, Component, DestroyRef, ElementRef, afterNextRender, computed, inject, input, output, signal, viewChild } from '@angular/core';
import { Icono } from '../../../shared/icono';
import { Dialogo } from '../../../shared/ui/dialogo';
import { Capa, CapaDeDialogo, Capas } from '../capas';
import { duracionDeAudio } from '../nota-de-voz';
import { FalloAlGrabar, Grabadora, MAX_SEGUNDOS } from './grabadora';
import { SubidasDeChat } from './subidas';

/** Cuántas rayas de la onda se guardan a la vista: las últimas. */
const RAYAS = 120;

/**
 * Grabar una nota de voz, en el sitio del cuadro (spec 053). Un toque empieza y otro manda: nunca hay que mantener pulsado. Se puede pausar,
 * escuchar lo grabado, seguir o borrar. Es de UN chat: si se sale de él no se manda nada y el micrófono se apaga. «Atrás» no sale ni borra
 * lo grabado: lo pone en pausa y pregunta.
 */
@Component({
  selector: 'app-grabar-voz',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CapaDeDialogo, Dialogo, Icono],
  host: { role: 'group', 'aria-label': 'Nota de voz', '(keydown.escape)': 'alEscapar($event)' },
  template: `
    @if (fallo(); as f) {
      <div class="problema" role="alert">
        <app-icono nombre="microfono" />
        <p><b>{{ TITULO[f] }}</b> {{ f === 'permiso' && tactil ? PERMISO_CELULAR : AYUDA[f] }}</p>
        <span class="botones">
          <button type="button" (click)="borrar()">Cerrar</button>
          @if (f !== 'no-se-puede') { <button #otra type="button" class="primary" (click)="empezar()">Probar otra vez</button> }
        </span>
      </div>
    } @else {
      <button type="button" class="redondo" (click)="borrar()" title="Borrar" aria-label="Borrar la nota de voz"><app-icono nombre="papelera" /></button>
      <div class="pista" [class.en-pausa]="enPausa()">
        @if (enPausa()) {
          <button type="button" class="redondo oir" (click)="escuchar()" [attr.aria-label]="oyendo() ? 'Dejar de escuchar' : 'Escuchar lo grabado'">
            <svg viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><path [attr.d]="oyendo() ? 'M7 6h3.5v12H7zM13.5 6H17v12h-3.5z' : 'M8 5.5v13l10.5-6.5z'" /></svg>
          </button>
        } @else { <span class="punto" aria-hidden="true"></span> }
        <span class="tiempo" role="timer">{{ tiempo() }}</span>
        @if (grabadora().estado() === 'pidiendo') {
          <span class="espera" role="status">Permite usar el micrófono…</span>
        } @else {
          <span class="onda" aria-hidden="true">@for (n of rayas(); track $index) { <i [style.height.%]="n" [class.oida]="$index < oidas()"></i> }</span>
        }
      </div>
      @if (enPausa()) {
        <button #principal type="button" class="redondo seguir" (click)="seguir()" [disabled]="!sigue()" title="Seguir grabando" aria-label="Seguir grabando"><app-icono nombre="microfono" /></button>
      } @else {
        <button #principal type="button" class="redondo seguir" (click)="pausar()" [disabled]="grabadora().estado() !== 'grabando'" title="Pausar" aria-label="Pausar"><app-icono nombre="pausa" /></button>
      }
      <button type="button" class="redondo mandar" (click)="mandar()" [disabled]="mandando() || grabadora().estado() === 'pidiendo'" title="Enviar" aria-label="Enviar la nota de voz">
        <svg viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><path d="M4 4.7c0-1 1-1.6 1.9-1.2l14.3 7.2c1 .5 1 2 0 2.5L5.9 20.5c-.9.4-1.9-.2-1.9-1.2l1-5.7 8.3-1.6L5 10.4z" /></svg>
      </button>
      <span class="sr-only" role="status">{{ enPausa() ? 'En pausa' : grabadora().estado() === 'grabando' ? 'Grabando' : '' }}</span>
    }
    @if (preguntando()) {
      <app-dialogo appCapa titulo="¿Borrar la nota de voz?" (cerrar)="preguntando.set(false)">
        <p class="pregunta">La dejamos en pausa. Puedes seguir grabando, escucharla o mandarla.</p>
        <p class="botones">
          <button type="button" (click)="borrar()">Borrar</button>
          <button type="button" class="primary" data-foco (click)="preguntando.set(false)">Conservar</button>
        </p>
      </app-dialogo>
    }
    <audio #audio (timeupdate)="oyendo() && oido.set(audio.currentTime)" (ended)="oyendo.set(false); oido.set(0)" (pause)="oyendo.set(false)" (play)="oyendo.set(true)"></audio>
  `,
  styles: `
    :host { display: flex; align-items: center; gap: 0.25rem; min-height: 3.25rem; padding: 0.25rem 0.375rem; border-radius: 1.625rem; background: var(--chat-escribir); box-shadow: 0 1px 1px rgb(0 0 0 / 0.08); }
    audio { display: none; }
    .redondo { display: grid; place-items: center; flex: none; width: 2.75rem; height: 2.75rem; min-height: 0; padding: 0; border: 0; border-radius: var(--r-full); background: none; color: var(--texto-sec); transition: transform var(--dur-rapida) var(--ease-out); }
    .redondo:active:not(:disabled) { transform: scale(0.97); }
    .redondo app-icono, .redondo svg { width: 1.5rem; height: 1.5rem; }
    .seguir { color: var(--mal-texto); }
    .mandar, .mandar:hover:not(:disabled) { width: 2.5rem; height: 2.5rem; margin-left: 0.375rem; background: var(--acento); color: var(--sobre-acento); }
    .mandar svg { width: 1.375rem; height: 1.375rem; margin-left: 2px; }
    .pista { display: flex; flex: 1; align-items: center; gap: 0.625rem; min-width: 0; height: 2.75rem; padding: 0 0.875rem; }
    .en-pausa { padding-left: 0; gap: 0.25rem; }
    .punto { flex: none; width: 0.625rem; height: 0.625rem; border-radius: 50%; background: var(--mal-texto); animation: late 1.2s ease-in-out infinite; }
    @keyframes late { 50% { opacity: 0.25; } }
    .tiempo { flex: none; min-width: 2.25rem; font-variant-numeric: tabular-nums; }
    .espera { min-width: 0; color: var(--texto-sec); font-size: var(--fs-sm); overflow-wrap: anywhere; }
    /* Lo último que se oyó, a la derecha; lo de antes se va saliendo por la izquierda. */
    .onda { display: flex; flex: 1; align-items: center; justify-content: flex-end; gap: 2px; min-width: 0; height: 1.75rem; overflow: hidden; }
    .onda i { flex: none; width: 2.5px; min-height: 2.5px; border-radius: 2px; background: var(--texto-sec); }
    .onda i.oida { background: var(--acento-texto); }
    .problema { display: flex; flex-wrap: wrap; align-items: center; gap: 0.75rem; flex: 1; padding: 0.5rem 0.75rem; font-size: var(--fs-sm); line-height: 1.4; }
    .problema app-icono { width: 1.5rem; height: 1.5rem; color: var(--texto-sec); }
    .problema p { flex: 1 1 12rem; margin: 0; }
    .problema b { display: block; font-size: var(--fs-base); }
    .pregunta, app-dialogo .botones { margin: 0; }
    app-dialogo .botones { justify-content: flex-end; }
    .botones { display: flex; gap: 0.5rem; margin-left: auto; }
    .botones button { min-height: 2.75rem; border-radius: var(--r-full); }
    .primary, .primary:hover:not(:disabled) { background: var(--acento); border-color: var(--acento); color: var(--sobre-acento); }
    @container chats (max-width: 700px) { .mandar, .mandar:hover:not(:disabled) { width: 2.75rem; height: 2.75rem; } .pista { padding: 0 0.375rem; } .en-pausa { padding-left: 0; } }
    @media (prefers-reduced-motion: reduce) { .punto { animation: none; } }
  `,
})
export class GrabarVoz {
  /** A quién se le está grabando. */
  readonly chat = input.required<string>();
  /** Se mandó, se borró o se salió. */
  readonly cerrar = output<void>();

  protected readonly TITULO: Record<FalloAlGrabar, string> = {
    permiso: 'Falta permiso para usar el micrófono.', 'sin-microfono': 'No se encontró ningún micrófono.', ocupado: 'No se pudo usar el micrófono.', 'no-se-puede': 'Aquí no se puede grabar.',
  };
  protected readonly AYUDA: Record<FalloAlGrabar, string> = {
    permiso: 'Arriba, a la izquierda de la dirección de la página, pulsa el icono y activa «Micrófono». Después, prueba otra vez.',
    'sin-microfono': 'Conecta uno, o unos audífonos con micrófono, y prueba otra vez.',
    ocupado: 'Puede que otra aplicación lo esté usando, como una videollamada. Ciérrala y prueba otra vez.',
    'no-se-puede': 'Este navegador no deja grabar. Actualízalo o usa Chrome.',
  };
  protected readonly PERMISO_CELULAR = 'Toca el candado o «aA», junto a la dirección de la página, entra a los permisos y activa «Micrófono». Si la abres como aplicación, está en los ajustes del celular.';
  protected readonly tactil = !!globalThis.matchMedia?.('(pointer: coarse)').matches;

  private readonly subidas = inject(SubidasDeChat);
  private readonly capas = inject(Capas);
  private readonly audio = viewChild.required<ElementRef<HTMLAudioElement>>('audio');
  private readonly principal = viewChild<ElementRef<HTMLButtonElement>>('principal');
  private readonly raiz = inject<ElementRef<HTMLElement>>(ElementRef).nativeElement;

  protected readonly grabadora = signal(new Grabadora());
  protected readonly fallo = signal<FalloAlGrabar | null>(null);
  protected readonly mandando = signal(false);
  /** Se pulsó «atrás» con algo grabado. */
  protected readonly preguntando = signal(false);
  private capa: Capa | null = null;
  private vivo = true;
  protected readonly oyendo = signal(false);
  protected readonly oido = signal(0);
  protected readonly enPausa = computed(() => this.grabadora().estado() === 'pausa');
  protected readonly sigue = computed(() => this.enPausa() && this.grabadora().puedeSeguir());
  protected readonly tiempo = computed(() => duracionDeAudio(Math.floor(this.oido() || this.grabadora().segundos())));
  /** En pausa, toda la nota; al grabar, lo último. De 10 a 100. */
  protected readonly rayas = computed(() => {
    const n = this.grabadora().niveles();
    const vista = this.enPausa() && n.length > RAYAS ? Array.from({ length: RAYAS }, (_, i) => Math.max(...n.slice(Math.floor((i * n.length) / RAYAS), Math.floor(((i + 1) * n.length) / RAYAS)))) : n.slice(-RAYAS);
    return vista.map((v) => Math.round(10 + 90 * Math.sqrt(v)));
  });
  protected readonly oidas = computed(() => (this.oido() ? Math.ceil((this.oido() / Math.max(1, this.grabadora().segundos())) * this.rayas().length) : 0));
  protected readonly maximo = MAX_SEGUNDOS;

  constructor() {
    this.ponerCapa();
    afterNextRender(() => void this.empezar());
    inject(DestroyRef).onDestroy(() => {
      this.vivo = false;
      this.callar();
      this.grabadora().cancelar();
      this.capas.cerrada(this.capa);
    });
  }

  private ponerCapa(): void {
    this.capa = this.capas.abrir('voz', () => this.alVolver(), { siempre: true });
  }

  /** «Atrás». Sin nada grabado todavía, se cierra; con algo, se conserva y se pregunta. */
  private alVolver(): void {
    // Ya está saliendo, y esto se cierra solo.
    if (this.mandando()) return;
    if (this.fallo() || !['grabando', 'pausa'].includes(this.grabadora().estado())) return this.borrar();
    this.pausar();
    // Cuando «atrás» termine: su página se fue y hace falta otra para el próximo.
    queueMicrotask(() => {
      if (!this.vivo) return;
      this.ponerCapa();
      this.preguntando.set(true);
    });
  }

  protected alEscapar(e: Event): void {
    e.stopPropagation();
    // El de la pregunta solo la cierra.
    if (!(e.target as Element).closest('app-dialogo')) this.borrar();
  }

  protected async empezar(): Promise<void> {
    this.fallo.set(null);
    const g = new Grabadora();
    this.grabadora.set(g);
    const fallo = await g.empezar();
    if (g !== this.grabadora()) return;
    this.fallo.set(fallo);
    setTimeout(() => (fallo ? this.raiz.querySelector<HTMLElement>('.botones .primary') : this.principal()?.nativeElement)?.focus({ preventScroll: true }));
  }

  protected pausar(): void {
    this.grabadora().pausar();
  }

  protected seguir(): void {
    this.callar();
    this.grabadora().seguir();
  }

  protected async escuchar(): Promise<void> {
    const a = this.audio().nativeElement;
    if (this.oyendo()) return a.pause();
    if (!a.src) a.src = URL.createObjectURL(await this.grabadora().escuchar());
    await a.play().catch(() => undefined);
  }

  /** Lo grabado cambió, o ya no hace falta. */
  private callar(): void {
    // Antes de nada: el audio avisa por dónde iba también después de pararlo.
    this.oyendo.set(false);
    const a = this.audio().nativeElement;
    a.pause();
    if (a.src) URL.revokeObjectURL(a.src);
    a.removeAttribute('src');
    this.oido.set(0);
  }

  protected borrar(): void {
    this.grabadora().cancelar();
    this.cerrar.emit();
  }

  protected async mandar(): Promise<void> {
    if (this.mandando()) return;
    this.mandando.set(true);
    this.callar();
    const chat = this.chat();
    try {
      const n = await this.grabadora().terminar();
      // Si mientras tanto se pasó a otro chat, `mandar` no hace nada.
      if (n) {
        this.subidas.mandar(chat, [{
          datos: { clase: 'audio', tipo: n.tipo, nombre: 'Nota de voz', bytes: n.contenido.size, nota_de_voz: n.voz, segundos: n.segundos }, contenido: n.contenido, leyenda: '',
        }]);
      }
      this.cerrar.emit();
    } catch {
      this.fallo.set('no-se-puede');
    } finally {
      this.mandando.set(false);
    }
  }
}
