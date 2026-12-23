import { ChangeDetectionStrategy, Component, ElementRef, computed, input, output, signal, viewChild } from '@angular/core';

/** El dibujo de la onda: el mismo para todas, porque WhatsApp no manda la forma del sonido. */
const ONDA = [4, 10, 18, 8, 14, 22, 10, 4, 12, 20, 8, 16, 6, 12, 22, 10, 4, 14, 8, 18, 10, 4, 8, 4];

/** «0:14»; nulo mientras el navegador no sabe cuánto dura. */
export function duracionDeAudio(segundos: number): string | null {
  if (!Number.isFinite(segundos) || segundos < 0) return null;
  const s = Math.round(segundos);
  return `${Math.floor(s / 60)}:${String(s % 60).padStart(2, '0')}`;
}

/** Una nota de voz como en WhatsApp (spec 052): escuchar, pausar y moverse por ella. Al sonar una, la anterior se calla. */
@Component({
  selector: 'app-nota-de-voz',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <audio #audio preload="metadata" [src]="url()" (error)="fallo.emit()" (play)="alSonar()" (pause)="sonando.set(false)" (ended)="actual.set(0)"
           (loadedmetadata)="total.set(audio.duration)" (durationchange)="total.set(audio.duration)" (timeupdate)="actual.set(audio.currentTime)"></audio>
    <button type="button" (click)="alternar()" [attr.aria-label]="sonando() ? 'Pausar la nota de voz' : 'Escuchar la nota de voz'">
      <svg viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><path [attr.d]="sonando() ? 'M7 6h3.5v12H7zM13.5 6H17v12h-3.5z' : 'M8 5.5v13l10.5-6.5z'" /></svg>
    </button>
    <span class="onda">
      @for (alto of onda; track $index) { <i [style.height.px]="alto" [class.oido]="$index < oidas()"></i> }
      <b class="punto" [style.left.%]="avance()"></b>
      <input type="range" min="0" max="100" step="1" [value]="avance()" (input)="mover($event)" [disabled]="!tiempo()" aria-label="Avance de la nota de voz" />
    </span>
    <span class="tiempo">{{ tiempo() ?? '' }}</span>
  `,
  styles: `
    :host { display: flex; align-items: center; gap: 0.375rem; position: relative; width: 15rem; max-width: 100%; padding: 2px 0; }
    audio { display: none; }
    button { display: grid; place-items: center; flex: none; width: 2.75rem; height: 2.75rem; min-height: 0; padding: 0; border: 0; border-radius: var(--r-full); }
    button, button:hover:not(:disabled) { background: none; color: var(--texto-sec); }
    svg { width: 2rem; height: 2rem; }
    .onda { position: relative; display: flex; align-items: center; justify-content: space-between; flex: 1; min-width: 0; height: 1.75rem; }
    .onda i { width: 2.5px; border-radius: 2px; background: var(--texto-sec); opacity: 0.7; }
    .onda i.oido { background: var(--acento-texto); opacity: 1; }
    .punto { position: absolute; top: 50%; width: 0.75rem; height: 0.75rem; margin: -0.375rem 0 0 -0.375rem; border-radius: 50%; background: var(--acento); }
    .onda input { position: absolute; inset: -0.5rem 0; width: 100%; height: 2.75rem; min-height: 0; margin: 0; padding: 0; opacity: 0; cursor: pointer; }
    .onda:focus-within { outline: 2px solid var(--acento); outline-offset: 2px; border-radius: var(--r-sm); }
    /* Bajo la onda, en el renglón de la hora del mensaje. */
    .tiempo { position: absolute; left: 3.125rem; bottom: -1.4rem; color: var(--texto-sec); font-size: 0.6875rem; font-variant-numeric: tabular-nums; line-height: 1rem; }
  `,
})
export class NotaDeVoz {
  private static suena: HTMLAudioElement | null = null;
  static callar(): void {
    NotaDeVoz.suena?.pause();
  }

  readonly url = input.required<string>();
  /** Los segundos que dura, si ya se saben: el navegador tarda en decirlo. */
  readonly dura = input<number | null>(null);
  readonly fallo = output<void>();

  protected readonly onda = ONDA;
  protected readonly sonando = signal(false);
  protected readonly actual = signal(0);
  protected readonly total = signal(Number.NaN);
  protected readonly avance = computed(() => (Number.isFinite(this.total()) && this.total() > 0 ? (this.actual() / this.total()) * 100 : 0));
  /** Al oírla se va llenando, hasta el punto. */
  protected readonly oidas = computed(() => Math.ceil((this.avance() / 100) * ONDA.length));
  protected readonly tiempo = computed(() => duracionDeAudio(this.actual() > 0 ? this.actual() : Number.isFinite(this.total()) ? this.total() : (this.dura() ?? Number.NaN)));
  private readonly audio = viewChild.required<ElementRef<HTMLAudioElement>>('audio');

  protected alternar(): void {
    const a = this.audio().nativeElement;
    if (a.paused) void a.play().catch(() => undefined);
    else a.pause();
  }

  protected alSonar(): void {
    const a = this.audio().nativeElement;
    if (NotaDeVoz.suena !== a) NotaDeVoz.suena?.pause();
    NotaDeVoz.suena = a;
    this.sonando.set(true);
  }

  protected mover(e: Event): void {
    const a = this.audio().nativeElement;
    if (Number.isFinite(a.duration)) a.currentTime = (Number((e.target as HTMLInputElement).value) / 100) * a.duration;
  }
}
