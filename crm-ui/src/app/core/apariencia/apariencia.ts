import { DOCUMENT } from '@angular/common';
import { DestroyRef, Injectable, computed, inject, signal } from '@angular/core';

/**
 * Apariencia de la consola: nombre de la organización, logo, color de acento, densidad y tema.
 *
 * Vive en ESTE navegador (localStorage), no en el servidor: cada equipo de la puerta o de la
 * oficina puede tener la suya y no hace falta desplegar nada para probar un color. Cuando la
 * marca tenga que ser la misma para todo el equipo, esto pasa al backend (p. ej. un
 * `GET/PUT /api/admin/apariencia`) y este store solo cambia de dónde lee y a dónde escribe:
 * la forma de `Apariencia` y `aplicarApariencia` se quedan igual.
 *
 * Solo se aplica en las pantallas de la consola. Las públicas (/pase, /entrada, legales,
 * /login) y el escáner no la reciben: las abre gente de fuera o se usan en la puerta, y su
 * paleta está pensada para eso.
 */

export type Tema = 'claro' | 'oscuro' | 'sistema';
export type Densidad = 'comoda' | 'compacta';

export interface Apariencia {
  /** Nombre que se ve arriba de la barra lateral. */
  nombre: string;
  /** URL https o data URL de una imagen. `null`: se usa la inicial del nombre. */
  logo: string | null;
  /**
   * `'azul'` (el de por defecto desde el rediseño, specs/004) o `'tinta'`: los dos siguen al tema,
   * así que los pinta styles.scss y no se escriben como variable. Si no, un color `#rrggbb`.
   */
  acento: string;
  densidad: Densidad;
  tema: Tema;
  /** Barra lateral solo con iconos. */
  lateralColapsado: boolean;
}

export const CLAVE_APARIENCIA = 'crm.apariencia';

/**
 * Versión de lo guardado. Hasta la 1 (sin campo) se guardaba el objeto entero con cualquier
 * cambio, así que un `'tinta'` guardado no quiere decir que alguien lo eligiera: era el de por
 * defecto. Al leer algo anterior a la 2, ese `'tinta'` pasa a `'azul'`, una sola vez.
 */
export const VERSION_APARIENCIA = 2;

/** Los acentos que pinta styles.scss según el tema, en vez de escribirse como variable. */
const ACENTOS_CON_TEMA = new Set(['azul', 'tinta']);

export const APARIENCIA_POR_DEFECTO: Apariencia = {
  nombre: 'Renaser',
  logo: null,
  acento: 'azul',
  densidad: 'comoda',
  tema: 'sistema',
  lateralColapsado: false,
};

/**
 * Colores sugeridos. Ninguno es verde o ámbar puros: esos ya dicen un estado. El azul es el de
 * las capturas del rediseño (specs/004); es un azul profundo, distinto del celeste de los avisos.
 */
export const ACENTOS: readonly { id: string; etiqueta: string; muestra: string }[] = [
  // El azul y la tinta siguen al tema: sus muestras también.
  { id: 'azul', etiqueta: 'Azul', muestra: 'var(--azul)' },
  { id: 'tinta', etiqueta: 'Tinta', muestra: 'var(--texto)' },
  { id: '#0f5b66', etiqueta: 'Petróleo', muestra: '#0f5b66' },
  { id: '#1e3a8a', etiqueta: 'Azul noche', muestra: '#1e3a8a' },
  { id: '#7a1f3d', etiqueta: 'Vino', muestra: '#7a1f3d' },
  { id: '#2f5d3a', etiqueta: 'Bosque', muestra: '#2f5d3a' },
  { id: '#a4481f', etiqueta: 'Terracota', muestra: '#a4481f' },
];

/** Tope del logo subido. Un data URL ocupa ~4/3 del archivo y localStorage suele dar 5 MB. */
export const LOGO_MAX_BYTES = 200 * 1024;
const LOGO_MAX_CARACTERES = Math.ceil((LOGO_MAX_BYTES * 4) / 3) + 64;

// ------------------------------------------------------------------ funciones puras

/** `#ABC`, `abc123`, `#AbC123` → `#aabbcc` / `#abc123`. Cualquier otra cosa → `null`. */
export function normalizarHex(valor: string | null | undefined): string | null {
  const v = (valor ?? '').trim().replace(/^#/, '').toLowerCase();
  if (/^[0-9a-f]{3}$/.test(v)) return `#${v[0]}${v[0]}${v[1]}${v[1]}${v[2]}${v[2]}`;
  if (/^[0-9a-f]{6}$/.test(v)) return `#${v}`;
  return null;
}

function luminancia(hex: string): number {
  const canal = (i: number) => {
    const c = parseInt(hex.slice(i, i + 2), 16) / 255;
    return c <= 0.03928 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
  };
  return 0.2126 * canal(1) + 0.7152 * canal(3) + 0.0722 * canal(5);
}

/** El texto que se lee mejor sobre `hex` (contraste WCAG): blanco o casi negro. */
export function textoSobre(hex: string): '#ffffff' | '#111113' {
  const l = luminancia(hex);
  const contraBlanco = 1.05 / (l + 0.05);
  const contraNegro = (l + 0.05) / (luminancia('#111113') + 0.05);
  return contraBlanco >= contraNegro ? '#ffffff' : '#111113';
}

export function temaEfectivo(tema: Tema, prefiereOscuro: boolean): 'claro' | 'oscuro' {
  if (tema === 'sistema') return prefiereOscuro ? 'oscuro' : 'claro';
  return tema;
}

/** Un logo que se puede poner en un `<img>`: https, o un data URL de imagen dentro del tope. */
export function logoAceptable(logo: string | null | undefined): boolean {
  if (!logo) return false;
  if (/^https:\/\/[^\s"'<>]+$/i.test(logo)) return logo.length <= 2048;
  return /^data:image\/(png|jpe?g|webp|gif|svg\+xml);base64,[a-z0-9+/=]+$/i.test(logo)
    && logo.length <= LOGO_MAX_CARACTERES;
}

/** Lo guardado, saneado campo a campo: un valor raro o de otra versión cae al de por defecto. */
export function sanear(crudo: unknown): Apariencia {
  const o = (crudo && typeof crudo === 'object' ? crudo : {}) as Record<string, unknown>;
  const d = APARIENCIA_POR_DEFECTO;
  const nombre = typeof o['nombre'] === 'string' ? o['nombre'].trim().slice(0, 40) : '';
  const conTema = typeof o['acento'] === 'string' && ACENTOS_CON_TEMA.has(o['acento']);
  const acento = conTema ? (o['acento'] as string) : normalizarHex(o['acento'] as string);
  return {
    nombre: nombre || d.nombre,
    logo: logoAceptable(o['logo'] as string) ? (o['logo'] as string) : null,
    acento: acento ?? d.acento,
    densidad: o['densidad'] === 'compacta' ? 'compacta' : 'comoda',
    tema: o['tema'] === 'claro' || o['tema'] === 'oscuro' ? o['tema'] : 'sistema',
    lateralColapsado: o['lateralColapsado'] === true,
  };
}

/**
 * Lo guardado antes de la versión 2 con `'tinta'` pasa a `'azul'`: entonces la tinta era la de
 * por defecto y se guardaba con cualquier cambio, no porque alguien la eligiera. Solo al LEER del
 * almacenamiento: lo que se elige en Ajustes nunca pasa por aquí, así que la tinta elegida se queda.
 */
export function migrar(crudo: unknown): unknown {
  if (!crudo || typeof crudo !== 'object') return crudo;
  const o = crudo as Record<string, unknown>;
  return o['version'] !== VERSION_APARIENCIA && o['acento'] === 'tinta' ? { ...o, acento: 'azul' } : o;
}

/** Lee la apariencia guardada. Sin almacenamiento o con basura dentro: la de por defecto. */
export function leerApariencia(almacen: () => Storage): Apariencia {
  try {
    const texto = almacen().getItem(CLAVE_APARIENCIA);
    return texto ? sanear(migrar(JSON.parse(texto))) : { ...APARIENCIA_POR_DEFECTO };
  } catch {
    return { ...APARIENCIA_POR_DEFECTO };
  }
}

/** `true` si quedó guardada. Modo privado, cuota llena o almacenamiento bloqueado: `false`. */
export function guardarApariencia(almacen: () => Storage, a: Apariencia): boolean {
  try {
    almacen().setItem(CLAVE_APARIENCIA, JSON.stringify({ ...a, version: VERSION_APARIENCIA }));
    return true;
  } catch {
    return false;
  }
}

/**
 * Pone la apariencia en `<html>` como atributos y variables CSS (styles.scss hace el resto).
 * Fuera de la consola lo quita todo, para que las pantallas públicas se vean como siempre.
 * `data-consola` marca las pantallas con barra lateral: la paleta del rediseño (004) solo se
 * aplica bajo ese atributo.
 */
export function aplicarApariencia(
  raiz: HTMLElement,
  a: Apariencia,
  oscuro: boolean,
  enConsola: boolean,
): void {
  const personalizado = enConsola && !ACENTOS_CON_TEMA.has(a.acento) ? a.acento : null;
  if (enConsola) raiz.setAttribute('data-consola', '');
  else raiz.removeAttribute('data-consola');
  // La tinta es lo que styles.scss pinta sin marca; el azul se marca para que cambie con el tema.
  if (enConsola && a.acento === 'azul') raiz.setAttribute('data-acento', 'azul');
  else raiz.removeAttribute('data-acento');
  if (enConsola && oscuro) raiz.setAttribute('data-tema', 'oscuro');
  else raiz.removeAttribute('data-tema');
  if (enConsola && a.densidad === 'compacta') raiz.setAttribute('data-densidad', 'compacta');
  else raiz.removeAttribute('data-densidad');
  if (personalizado) {
    raiz.style.setProperty('--acento', personalizado);
    raiz.style.setProperty('--sobre-acento', textoSobre(personalizado));
  } else {
    raiz.style.removeProperty('--acento');
    raiz.style.removeProperty('--sobre-acento');
  }
}

// ------------------------------------------------------------------ store

@Injectable({ providedIn: 'root' })
export class AparienciaStore {
  private readonly documento = inject(DOCUMENT);
  private readonly almacen = () => this.documento.defaultView!.localStorage;

  private readonly estado = signal<Apariencia>(leerApariencia(this.almacen));
  readonly apariencia = this.estado.asReadonly();

  /** `false` si el último cambio no se pudo guardar: vale solo mientras la pestaña siga abierta. */
  readonly persistida = signal(true);

  /** Lo que pide el sistema operativo; se actualiza solo si cambia (p. ej. al anochecer). */
  readonly prefiereOscuro = signal(false);

  readonly oscuro = computed(() => temaEfectivo(this.estado().tema, this.prefiereOscuro()) === 'oscuro');

  /** Inicial para el logo por defecto. */
  readonly inicial = computed(() => this.estado().nombre.trim().charAt(0).toUpperCase() || 'R');

  constructor() {
    const consulta = this.documento.defaultView?.matchMedia?.('(prefers-color-scheme: dark)');
    if (consulta) {
      this.prefiereOscuro.set(consulta.matches);
      const alCambiar = (e: MediaQueryListEvent) => this.prefiereOscuro.set(e.matches);
      consulta.addEventListener?.('change', alCambiar);
      inject(DestroyRef).onDestroy(() => consulta.removeEventListener?.('change', alCambiar));
    }
  }

  actualizar(cambios: Partial<Apariencia>): void {
    const nueva = sanear({ ...this.estado(), ...cambios });
    this.estado.set(nueva);
    this.persistida.set(guardarApariencia(this.almacen, nueva));
  }

  restablecer(): void {
    // Se conserva el estado de la barra lateral: es una preferencia de uso, no de marca.
    this.actualizar({ ...APARIENCIA_POR_DEFECTO, lateralColapsado: this.estado().lateralColapsado });
  }

  aplicar(enConsola: boolean): void {
    aplicarApariencia(this.documento.documentElement, this.estado(), this.oscuro(), enConsola);
  }
}
