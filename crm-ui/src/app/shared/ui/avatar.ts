import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

/**
 * Avatar con las iniciales de una persona. El CRM no guarda fotos de contactos (specs/004), así
 * que cada persona tiene siempre el mismo tono, sacado de su nombre: en una lista larga se
 * distingue a la gente de un vistazo, como las fotos de las capturas de referencia.
 *
 * Es decorativo por defecto (el nombre va escrito al lado). Si va solo, `describir` le pone el
 * nombre como etiqueta accesible.
 */

/** Cuántos tonos hay en styles.scss (`--tono-N-fondo` / `--tono-N-texto`). */
export const TONOS_AVATAR = 6;

const LETRA = /\p{L}/u;

/** «Ana Torres» → «AT»; «Ana de la Torre» → «AT»; «ana» → «A». Sin ninguna letra → «?». */
export function iniciales(nombre: string | null | undefined): string {
  const palabras = (nombre ?? '').trim().split(/\s+/).filter((p) => LETRA.test(p));
  if (palabras.length === 0) return '?';
  const letra = (p: string) => (p.match(LETRA)?.[0] ?? '').toLocaleUpperCase('es-PE');
  const primera = letra(palabras[0]);
  return palabras.length === 1 ? primera : primera + letra(palabras[palabras.length - 1]);
}

/**
 * El tono de un nombre, de 1 a {@link TONOS_AVATAR}: siempre el mismo para el mismo nombre, sin
 * importar mayúsculas, tildes ni espacios de más (FNV-1a de 32 bits).
 */
export function tonoDe(nombre: string | null | undefined): number {
  const clave = (nombre ?? '')
    .normalize('NFD')
    .replace(/\p{M}/gu, '')
    .toLocaleLowerCase('es-PE')
    .trim()
    .replace(/\s+/g, ' ');
  let hash = 0x811c9dc5;
  for (const caracter of clave) {
    hash ^= caracter.codePointAt(0)!;
    hash = Math.imul(hash, 0x01000193) >>> 0;
  }
  return (hash % TONOS_AVATAR) + 1;
}

export type TamanoAvatar = 'sm' | 'md' | 'lg';

@Component({
  selector: 'app-avatar',
  changeDetection: ChangeDetectionStrategy.OnPush,
  host: {
    '[class]': '"tono-" + tono() + " " + tamano()',
    '[attr.role]': 'describir() ? "img" : null',
    '[attr.aria-label]': 'describir() ? nombre() : null',
    '[attr.aria-hidden]': 'describir() ? null : "true"',
  },
  template: `{{ texto() }}`,
  styles: `
    :host {
      --lado: 2.5rem;
      display: inline-flex;
      flex: none;
      align-items: center;
      justify-content: center;
      width: var(--lado);
      height: var(--lado);
      border-radius: var(--r-full);
      background: var(--fondo-avatar);
      color: var(--texto-avatar);
      font-size: var(--fs-sm);
      font-weight: 600;
      line-height: 1;
      letter-spacing: 0.02em;
      user-select: none;
    }
    /* Nunca por debajo de 14 px (reglas de 40+): el pequeño baja de lado, no de letra. */
    :host(.sm) { --lado: 2rem; font-size: var(--fs-xs); }
    :host(.lg) { --lado: 3rem; font-size: var(--fs-md); }
    :host(.tono-1) { --fondo-avatar: var(--tono-1-fondo); --texto-avatar: var(--tono-1-texto); }
    :host(.tono-2) { --fondo-avatar: var(--tono-2-fondo); --texto-avatar: var(--tono-2-texto); }
    :host(.tono-3) { --fondo-avatar: var(--tono-3-fondo); --texto-avatar: var(--tono-3-texto); }
    :host(.tono-4) { --fondo-avatar: var(--tono-4-fondo); --texto-avatar: var(--tono-4-texto); }
    :host(.tono-5) { --fondo-avatar: var(--tono-5-fondo); --texto-avatar: var(--tono-5-texto); }
    :host(.tono-6) { --fondo-avatar: var(--tono-6-fondo); --texto-avatar: var(--tono-6-texto); }
  `,
})
export class Avatar {
  readonly nombre = input.required<string>();
  readonly tamano = input<TamanoAvatar>('md');
  /** `true` si el avatar va solo y tiene que decir de quién es. */
  readonly describir = input(false);

  /** Lo que se escribe en vez de las iniciales, en gris: «#» para quien solo tiene teléfono. */
  readonly signo = input<string | null>(null);

  protected readonly texto = computed(() => this.signo() ?? iniciales(this.nombre()));
  protected readonly tono = computed(() => (this.signo() ? TONOS_AVATAR : tonoDe(this.nombre())));
}
