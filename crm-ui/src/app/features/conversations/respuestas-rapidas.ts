import { DOCUMENT } from '@angular/common';
import { Injectable, inject, signal } from '@angular/core';

/**
 * Respuestas rápidas: frases que el equipo repite mucho al contestar por WhatsApp desde
 * `/conversaciones`, a un toque en vez de escribirlas cada vez.
 *
 * Viven en ESTE navegador (localStorage), como la apariencia: cada persona arma las suyas y no
 * hace falta desplegar nada. Si algún día tienen que ser las mismas para todo el equipo, el sitio
 * natural es el backend. Este store solo cambiaría de dónde lee y a dónde escribe.
 */

export const CLAVE_RESPUESTAS_RAPIDAS = 'crm.respuestasRapidas';

/** Suficientes para lo que se repite; más, y el menú deja de ser rápido. */
export const MAX_RAPIDAS = 20;
/** Una respuesta rápida es corta; el tope evita que una pegada por error llene el almacenamiento. */
export const MAX_LARGO_RAPIDA = 1000;

export const RAPIDAS_POR_DEFECTO: readonly string[] = [
  'Te llamo en 5 minutos 📞',
  '¡Gracias por escribirnos! Ya vi tu mensaje y te ayudo por aquí 😊',
  '¿Me confirmas tu nombre completo, por favor?',
  'Listo, ya quedó ✅ Cualquier otra duda, aquí estamos.',
];

// ------------------------------------------------------------------ funciones puras

/** Lo guardado, saneado: solo textos, sin vacíos ni repetidos, y dentro de los topes. */
export function sanearRapidas(crudo: unknown): string[] {
  if (!Array.isArray(crudo)) return [...RAPIDAS_POR_DEFECTO];
  const vistas = new Set<string>();
  const limpias: string[] = [];
  for (const valor of crudo) {
    if (typeof valor !== 'string') continue;
    const texto = valor.trim().slice(0, MAX_LARGO_RAPIDA);
    if (!texto || vistas.has(texto)) continue;
    vistas.add(texto);
    limpias.push(texto);
    if (limpias.length === MAX_RAPIDAS) break;
  }
  return limpias;
}

/**
 * Las respuestas guardadas. Nunca guardadas, sin almacenamiento o con basura: las de por defecto.
 * Una lista vacía guardada a propósito se respeta: quien borró todas no quiere que vuelvan.
 */
export function leerRapidas(almacen: () => Storage): string[] {
  try {
    const texto = almacen().getItem(CLAVE_RESPUESTAS_RAPIDAS);
    return texto === null ? [...RAPIDAS_POR_DEFECTO] : sanearRapidas(JSON.parse(texto));
  } catch {
    return [...RAPIDAS_POR_DEFECTO];
  }
}

/** `true` si quedaron guardadas. Modo privado, cuota llena o almacenamiento bloqueado: `false`. */
export function guardarRapidas(almacen: () => Storage, lista: readonly string[]): boolean {
  try {
    almacen().setItem(CLAVE_RESPUESTAS_RAPIDAS, JSON.stringify(lista));
    return true;
  } catch {
    return false;
  }
}

// ------------------------------------------------------------------ store

@Injectable({ providedIn: 'root' })
export class RespuestasRapidasStore {
  private readonly documento = inject(DOCUMENT);
  private readonly almacen = () => this.documento.defaultView!.localStorage;

  private readonly estado = signal<string[]>(leerRapidas(this.almacen));
  readonly lista = this.estado.asReadonly();

  /** `false` si el último cambio no se pudo guardar: vale solo mientras la pestaña siga abierta. */
  readonly persistida = signal(true);

  agregar(texto: string): void {
    this.poner([...this.estado(), texto]);
  }

  cambiar(indice: number, texto: string): void {
    const nueva = [...this.estado()];
    if (indice < 0 || indice >= nueva.length) return;
    nueva[indice] = texto;
    this.poner(nueva);
  }

  quitar(indice: number): void {
    this.poner(this.estado().filter((_, i) => i !== indice));
  }

  /** Deja la lista como estaba: deshace un «Quitar» o un «Volver a las de siempre». */
  reponer(lista: readonly string[]): void {
    this.poner([...lista]);
  }

  restablecer(): void {
    this.poner([...RAPIDAS_POR_DEFECTO]);
  }

  private poner(lista: string[]): void {
    const limpia = sanearRapidas(lista);
    this.estado.set(limpia);
    this.persistida.set(guardarRapidas(this.almacen, limpia));
  }
}
