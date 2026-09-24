import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import { AccionBot, RespuestaGuardar, agregarDisparadores } from '../bot/respuestas-bot';

/**
 * Las ayudas de IA de la consola. **Ninguna envía nada ni guarda nada**: devuelven un borrador
 * que una persona lee, copia o revisa y guarda con el botón de siempre.
 *
 * - `POST /api/conversaciones/{id}/resumen-ia`: resumen, intención, siguiente paso y borrador.
 * - `POST /api/admin/bot/redactar`: de una línea a título, disparadores, texto y botones.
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

export interface BotonSugerido {
  titulo: string;
  /** Nunca `RESPUESTA`: la IA no conoce los ids de otras respuestas. */
  accion: Exclude<AccionBot, 'RESPUESTA'>;
}

export interface RespuestaRedactada {
  titulo: string;
  disparadores: string[];
  texto: string;
  botones: BotonSugerido[];
}

@Injectable({ providedIn: 'root' })
export class AsistenteIaApi {
  private readonly http = inject(HttpClient);

  resumir(conversacionId: string): Promise<ResumenIa> {
    return firstValueFrom(this.http.post<ResumenIa>(`/api/conversaciones/${conversacionId}/resumen-ia`, null));
  }

  redactar(descripcion: string, eventoId: string | null, tono: string | null = null): Promise<RespuestaRedactada> {
    return firstValueFrom(
      this.http.post<RespuestaRedactada>('/api/admin/bot/redactar', { descripcion, eventoId, tono }),
    );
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

/** Los `[COMPLETAR …]` que quedan en el texto, sin repetir. */
export function marcadores(texto: string): string[] {
  return [...new Set(texto.match(MARCADOR) ?? [])];
}

/**
 * El borrador de la IA en el formulario: título, palabras, mensaje y botones. Se conservan el
 * evento y si está activa; nada se guarda hasta que la persona pulse Guardar. Las palabras que
 * ya había escrito se mantienen y las de la IA se añaden sin repetir.
 */
export function aplicarRedaccion(datos: RespuestaGuardar, r: RespuestaRedactada): RespuestaGuardar {
  return {
    ...datos,
    titulo: r.titulo,
    disparadores: agregarDisparadores(datos.disparadores, r.disparadores.join(',')),
    texto: r.texto,
    botones: r.botones.map((b) => ({ titulo: b.titulo, accion: b.accion, destino: null })),
  };
}

/** Lo que impide guardar mientras queden datos por completar. */
export function erroresDeMarcadores(r: Pick<RespuestaGuardar, 'titulo' | 'texto'>): string[] {
  const pendientes = marcadores(`${r.titulo}\n${r.texto}`);
  return pendientes.length
    ? [`Completa los datos marcados antes de guardar: ${pendientes.join(' · ')}`]
    : [];
}
