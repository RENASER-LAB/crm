import { HttpClient } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';

/**
 * Los interesados: `/api/admin/interesados`.
 *
 * Gente que escribió o preguntó por un evento y todavía no se inscribió. La temperatura dice
 * cuánto le interesa, a juzgar por lo que hizo: escribir (frío), elegir un evento o empezar a
 * inscribirse (tibio), dar su nombre (caliente). Solo sube.
 */

export type Temperatura = 'FRIO' | 'TIBIO' | 'CALIENTE';

export interface Interesado {
  id: string;
  /** Enmascarado, como en Conversaciones. */
  telefono: string;
  nombre: string | null;
  eventoId: string | null;
  /** El nombre del evento; `null` si escribió sin elegir uno. */
  evento: string | null;
  origen: string;
  temperatura: Temperatura;
  primerContacto: string;
  ultimoContacto: string;
  convertidoEn: string | null;
  asistenteId: string | null;
  /** Para abrir su chat; `null` si no hay conversación registrada. */
  conversacionId: string | null;
}

export interface PaginaInteresados {
  items: Interesado[];
  total: number;
  /** Cuántos hay de cada temperatura con los mismos filtros, salvo la temperatura. */
  conteos: Partial<Record<Temperatura, number>>;
}

export interface FiltroInteresados {
  eventoId: string | null;
  temperatura: Temperatura | null;
}

/** En el orden en que se enseñan: lo más urgente primero. */
export const TEMPERATURAS: readonly { valor: Temperatura; etiqueta: string }[] = [
  { valor: 'CALIENTE', etiqueta: 'Caliente' },
  { valor: 'TIBIO', etiqueta: 'Tibio' },
  { valor: 'FRIO', etiqueta: 'Frío' },
];

export function etiquetaTemperatura(t: Temperatura): string {
  return TEMPERATURAS.find((x) => x.valor === t)?.etiqueta ?? t;
}

/** Qué hizo la persona para quedar anotada, dicho como lo diría el equipo. */
export function etiquetaOrigen(origen: string): string {
  switch (origen) {
    case 'MENU':
      return 'Tocó el evento en el menú';
    case 'INSCRIPCION_A_MEDIAS':
      return 'Empezó a inscribirse';
    case 'CONSULTA':
      return 'Escribió';
    case 'REDES':
      return 'Llegó desde redes';
    default:
      return origen;
  }
}

/** Los parámetros de la consulta. Solo los sin convertir: los inscritos ya no son trabajo. */
export function paramsInteresados(f: FiltroInteresados): Record<string, string> {
  const params: Record<string, string> = { soloSinConvertir: 'true' };
  if (f.eventoId) params['eventoId'] = f.eventoId;
  if (f.temperatura) params['temperatura'] = f.temperatura;
  return params;
}

/** El total de los chips: la suma de las tres temperaturas. */
export function totalConteos(conteos: PaginaInteresados['conteos']): number {
  return TEMPERATURAS.reduce((suma, t) => suma + (conteos[t.valor] ?? 0), 0);
}

@Injectable({ providedIn: 'root' })
export class InteresadosApi {
  private readonly http = inject(HttpClient);

  listar(f: FiltroInteresados): Promise<PaginaInteresados> {
    return firstValueFrom(
      this.http.get<PaginaInteresados>('/api/admin/interesados', { params: paramsInteresados(f) }),
    );
  }
}
