import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

/**
 * Contador de pendientes (specs/004). El rojo es solo para lo que urge, lo que espera a una
 * persona: si todo fuera rojo, nada destacaría. El azul es para avisos y el gris para las
 * pestañas. Con 0 no se pinta nada, para no enseñar un cero que parezca un resultado.
 */

export type TipoContador = 'urgente' | 'info' | 'neutro';

/** 0 o menos → nada; 1 a 99 → el número; más de 99 → «99+». */
export function textoContador(valor: number | null | undefined): string | null {
  if (valor == null || !Number.isFinite(valor) || valor < 1) return null;
  const n = Math.floor(valor);
  return n > 99 ? '99+' : String(n);
}

@Component({
  selector: 'app-contador',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    @if (texto(); as t) {
      <span class="cont" [class]="tipo()" [attr.aria-label]="descripcion()">{{ t }}</span>
    }
  `,
  styles: `
    :host { display: inline-flex; flex: none; }
    .cont {
      display: inline-flex;
      align-items: center;
      justify-content: center;
      min-width: var(--contador-lado, 1.5rem);
      height: var(--contador-lado, 1.5rem);
      padding: 0 var(--contador-relleno, 0.45rem);
      border-radius: var(--r-full);
      font-size: var(--fs-xs);
      font-weight: 650;
      font-variant-numeric: tabular-nums;
      line-height: 1;
    }
    .urgente { background: var(--urgente); color: var(--sobre-urgente); }
    .info    { background: var(--azul);    color: var(--sobre-azul); }
    .neutro  { background: var(--borde);   color: var(--texto); }
  `,
})
export class Contador {
  readonly valor = input.required<number | null | undefined>();
  readonly tipo = input<TipoContador>('neutro');
  /** Qué se cuenta, para lectores de pantalla: «necesitan a una persona». Se lee el número exacto. */
  readonly etiqueta = input<string | null>(null);

  protected readonly texto = computed(() => textoContador(this.valor()));
  protected readonly descripcion = computed(() => {
    const etiqueta = this.etiqueta();
    return etiqueta && this.texto() ? `${Math.floor(this.valor()!)} ${etiqueta}` : null;
  });
}
