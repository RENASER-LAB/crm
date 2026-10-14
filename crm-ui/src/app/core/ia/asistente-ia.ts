import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';

/**
 * Las ayudas de IA de la consola. **No envían nada ni guardan nada**: devuelven un borrador que
 * una persona lee y copia.
 *
 * - `POST /api/conversaciones/{id}/resumen-ia`: resumen, intención, siguiente paso y borrador.
 *
 * («Redactar con IA» de la pantalla `/bot` se fue con el bot de Spring: ver
 * `docs/limpieza-bot-antiguo.md`.)
 *
 * Si la IA no contesta, el backend responde 503 con un mensaje para la persona (`detail`).
 */

export type IntencionIa = 'INTERESADO' | 'DUDA' | 'PROBLEMA' | 'QUIERE_PERSONA' | 'NO_INTERESADO' | 'OTRO';

export interface ResumenIa {
  resumen: string;
  intencion: IntencionIa;
  siguientePaso: string;
  /** Borrador para WhatsApp; lo que la IA no sabía viene como `[COMPLETAR …]`. */
  borradorRespuesta: string | null;
}

@Injectable({ providedIn: 'root' })
export class AsistenteIaApi {
  private readonly http = inject(HttpClient);

  resumir(conversacionId: string): Promise<ResumenIa> {
    return firstValueFrom(this.http.post<ResumenIa>(`/api/conversaciones/${conversacionId}/resumen-ia`, null));
  }
}

// ------------------------------------------------------------------ utilidades puras

const INTENCIONES: Record<IntencionIa, string> = {
  INTERESADO: 'Interesada en ir',
  DUDA: 'Tiene una duda',
  PROBLEMA: 'Tiene un problema',
  QUIERE_PERSONA: 'Quiere hablar con alguien',
  NO_INTERESADO: 'No le interesa',
  OTRO: 'Otro',
};

/** La intención dicha como la diría el equipo. Una que no conocemos se enseña tal cual. */
export function etiquetaIntencion(intencion: string): string {
  return INTENCIONES[intencion as IntencionIa] ?? intencion;
}

const MARCADOR = /\[COMPLETAR[^\]]*\]/g;

export interface Trozo {
  texto: string;
  /** Un `[COMPLETAR …]`: la pantalla lo resalta para que alguien lo llene. */
  marcador: boolean;
}

/** Parte el texto en trozos normales y marcadores `[COMPLETAR …]`, en orden. */
export function trozos(texto: string): Trozo[] {
  const resultado: Trozo[] = [];
  let desde = 0;
  for (const m of texto.matchAll(MARCADOR)) {
    const i = m.index ?? 0;
    if (i > desde) resultado.push({ texto: texto.slice(desde, i), marcador: false });
    resultado.push({ texto: m[0], marcador: true });
    desde = i + m[0].length;
  }
  if (desde < texto.length) resultado.push({ texto: texto.slice(desde), marcador: false });
  return resultado;
}
