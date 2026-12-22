import { CdkContextMenuTrigger } from '@angular/cdk/menu';
import { DestroyRef, Directive, ElementRef, inject, output } from '@angular/core';

/** Cuánto hay que mantener pulsado en el celular para abrir las opciones. */
export const PULSACION_LARGA_MS = 450;

/**
 * Mantener pulsado abre las opciones, como en WhatsApp: `<… [cdkContextMenuTriggerFor]="menu" appPulsacionLarga (pulsado)="…">`.
 *
 * Android avisa solo de la pulsación larga (`contextmenu`) y el menú se abre por su cuenta; el iPhone no, y ahí se cuenta el
 * tiempo. Se abre al soltar: si se abriera antes, el toque que termina caería fuera del menú y lo cerraría.
 */
@Directive({
  selector: '[appPulsacionLarga]',
  host: {
    '(pointerdown)': 'empieza($event)',
    '(pointermove)': 'seMueve($event)',
    '(pointerup)': 'termina()',
    '(pointercancel)': 'olvida()',
    '(contextmenu)': 'olvida()',
    '(click)': 'toca()',
  },
})
export class PulsacionLarga {
  /** Un toque o un clic normal, no el que termina una pulsación larga. */
  readonly pulsado = output<void>();

  private readonly menu = inject(CdkContextMenuTrigger);
  private espera: ReturnType<typeof setTimeout> | undefined;
  private donde: { x: number; y: number } | null = null;
  private larga = false;
  private ignorar = false;

  constructor() {
    const elemento = inject<ElementRef<HTMLElement>>(ElementRef).nativeElement;
    inject(DestroyRef).onDestroy(() => clearTimeout(this.espera));
    // Quien lo abrió con el teclado sigue donde estaba.
    this.menu.closed.subscribe(() => setTimeout(() => document.activeElement === document.body && elemento.focus({ preventScroll: true })));
  }

  protected empieza(e: PointerEvent): void {
    this.olvida();
    this.ignorar = false;
    if (e.pointerType !== 'touch' || this.menu.disabled) return;
    this.donde = { x: e.clientX, y: e.clientY };
    this.espera = setTimeout(() => (this.larga = true), PULSACION_LARGA_MS);
  }

  /** El dedo nunca está del todo quieto: hasta 8 px sigue siendo una pulsación; más es desplazarse. */
  protected seMueve(e: PointerEvent): void {
    if (this.donde && Math.hypot(e.clientX - this.donde.x, e.clientY - this.donde.y) > 8) this.olvida();
  }

  protected termina(): void {
    const donde = this.larga ? this.donde : null;
    this.olvida();
    if (!donde) return;
    this.ignorar = true;
    // Después del clic que cierra la pulsación, si el navegador lo manda.
    setTimeout(() => {
      this.ignorar = false;
      this.menu.open(donde);
    }, 30);
  }

  protected olvida(): void {
    clearTimeout(this.espera);
    this.larga = false;
    this.donde = null;
  }

  protected toca(): void {
    if (this.ignorar) this.ignorar = false;
    else this.pulsado.emit();
  }
}
