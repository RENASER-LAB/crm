import { CdkContextMenuTrigger } from '@angular/cdk/menu';
import { DestroyRef, Directive, ElementRef, inject, output } from '@angular/core';
import { ignorarLaSoltura } from './toques';

/** Cuánto hay que mantener pulsado en el celular para abrir las opciones. */
export const PULSACION_LARGA_MS = 450;

/**
 * Mantener pulsado abre las opciones, como en WhatsApp: `<… [cdkContextMenuTriggerFor]="menu" appPulsacionLarga (pulsado)="…">`.
 *
 * Se abren con el dedo todavía puesto. Android además avisa por su cuenta (`contextmenu`), un poco después; el iPhone, no. Al soltar,
 * el navegador puede mandar un clic a lo que haya quedado debajo del dedo: el fondo que cierra la hoja o una de sus opciones. Ese clic
 * no es de nadie (`ignorarLaSoltura`).
 */
@Directive({
  selector: '[appPulsacionLarga]',
  host: {
    '(pointerdown)': 'empieza($event)',
    '(pointermove)': 'seMueve($event)',
    '(pointerup)': 'olvida()',
    '(pointercancel)': 'olvida()',
    '(contextmenu)': 'avisaElSistema()',
    '(click)': 'pulsado.emit()',
  },
})
export class PulsacionLarga {
  /** Un toque o un clic normal, no el que termina una pulsación larga. */
  readonly pulsado = output<void>();

  private readonly menu = inject(CdkContextMenuTrigger);
  private espera: ReturnType<typeof setTimeout> | undefined;
  private donde: { x: number; y: number } | null = null;

  constructor() {
    const elemento = inject<ElementRef<HTMLElement>>(ElementRef).nativeElement;
    inject(DestroyRef).onDestroy(() => clearTimeout(this.espera));
    // Quien lo abrió con el teclado sigue donde estaba.
    this.menu.closed.subscribe(() => setTimeout(() => document.activeElement === document.body && elemento.focus({ preventScroll: true })));
  }

  protected empieza(e: PointerEvent): void {
    this.olvida();
    if (e.pointerType !== 'touch' || this.menu.disabled) return;
    const donde = { x: e.clientX, y: e.clientY };
    this.donde = donde;
    this.espera = setTimeout(() => {
      ignorarLaSoltura();
      this.menu.open(donde);
    }, PULSACION_LARGA_MS);
  }

  /** El dedo nunca está del todo quieto: hasta 8 px sigue siendo una pulsación; más es desplazarse. */
  protected seMueve(e: PointerEvent): void {
    if (this.donde && Math.hypot(e.clientX - this.donde.x, e.clientY - this.donde.y) > 8) this.olvida();
  }

  /** Android se adelantó a la espera: el menú lo abre CDK con este mismo aviso. */
  protected avisaElSistema(): void {
    if (this.donde && !this.menu.disabled) ignorarLaSoltura();
    this.olvida();
  }

  protected olvida(): void {
    clearTimeout(this.espera);
    this.donde = null;
  }
}
