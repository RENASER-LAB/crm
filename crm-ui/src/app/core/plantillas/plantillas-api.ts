import { HttpClient, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import type { Plantillas } from '../eventos/gestion-eventos';

/**
 * Plantillas de WhatsApp desde la consola: `/api/admin/plantillas`.
 *
 * Un mensaje que sale fuera de la ventana de 24 h (confirmación, recordatorios, entrada…) solo
 * puede ser una plantilla aprobada por Meta. Aquí se escribe, se manda a revisión y, cuando Meta la
 * aprueba, se elige para un paso del flujo del evento. En desarrollo el backend falso la aprueba a
 * los ~5 s (y rechaza la que diga «RECHAZAR»).
 *
 * Todo lo que no es HTTP son funciones puras: validan lo mismo que Meta antes de mandar nada, para
 * que el rechazo no llegue un día después por un `{{1}}` al principio.
 */

export type CategoriaPlantilla = 'UTILIDAD' | 'MARKETING';
export type EstadoPlantilla = 'EN_REVISION' | 'APROBADA' | 'RECHAZADA' | 'PAUSADA' | 'DESACTIVADA';
export type OrigenPlantilla = 'CRM' | 'META';

/** Un paso del flujo que sale como plantilla. */
export type PasoPlantilla = keyof Plantillas;

export interface PlantillaWa {
  nombre: string;
  idioma: string;
  categoria: CategoriaPlantilla;
  estado: EstadoPlantilla;
  motivoRechazo: string | null;
  cuerpo: string;
  variables: number;
  botones: string[];
  actualizadoEn: string;
  origen: OrigenPlantilla;
}

export interface PlantillaCrear {
  nombre: string;
  categoria: CategoriaPlantilla;
  idioma?: string;
  cuerpo: string;
  ejemplos: string[];
  botones?: string[];
}

const BASE = '/api/admin/plantillas';

function parametros(cuentaId?: string | null): HttpParams {
  return cuentaId ? new HttpParams().set('cuentaId', cuentaId) : new HttpParams();
}

@Injectable({ providedIn: 'root' })
export class PlantillasApi {
  private readonly http = inject(HttpClient);

  /**
   * `cuentaId` (spec 032, FR-013): la cuenta de WhatsApp de un número que no es el principal. Sin él, la de siempre.
   */
  listar(cuentaId?: string | null): Promise<PlantillaWa[]> {
    return firstValueFrom(this.http.get<PlantillaWa[]>(BASE, { params: parametros(cuentaId) }));
  }

  crear(p: PlantillaCrear, cuentaId?: string | null): Promise<PlantillaWa> {
    return firstValueFrom(this.http.post<PlantillaWa>(BASE, cuentaId ? { ...p, cuentaId } : p));
  }

  /** Trae de Meta las que existen allí (también las creadas a mano en el Business Manager). */
  sincronizar(cuentaId?: string | null): Promise<PlantillaWa[]> {
    return firstValueFrom(this.http.post<PlantillaWa[]>(`${BASE}/sincronizar`, {}, { params: parametros(cuentaId) }));
  }
}

// ------------------------------------------------------------------ límites de Meta

export const LIMITES_PLANTILLA = {
  cuerpo: 1024,
  nombre: 512,
  boton: 25,
  botones: 3,
} as const;

/** Cuántos huecos rellena cada paso del flujo, en este orden. Lo exige el backend al guardar. */
export const VARIABLES_POR_PASO: Record<PasoPlantilla, number> = {
  confirmacion: 3,
  recordatorio: 4,
  ubicacion: 2,
  qr: 2,
  encuesta: 2,
};

export const NOMBRE_PASO: Record<PasoPlantilla, string> = {
  confirmacion: 'Confirmación',
  recordatorio: 'Recordatorio',
  ubicacion: 'Ubicación',
  qr: 'Entrada con QR',
  encuesta: 'Encuesta',
};

export function esPaso(x: unknown): x is PasoPlantilla {
  return typeof x === 'string' && x in VARIABLES_POR_PASO;
}

// ------------------------------------------------------------------ nombre

/** «Recordatorio 2 h · Arequipa» → `recordatorio_2_h_arequipa`: lo que Meta acepta como nombre. */
export function nombreDesdeTitulo(titulo: string): string {
  return titulo
    .normalize('NFD')
    .replace(/\p{M}/gu, '')
    .toLowerCase()
    .replace(/ñ/g, 'n')
    .replace(/[^a-z0-9]+/g, '_')
    .replace(/^_+|_+$/g, '')
    .slice(0, LIMITES_PLANTILLA.nombre)
    .replace(/_+$/g, '');
}

export function nombreValido(nombre: string): boolean {
  return /^[a-z0-9_]+$/.test(nombre) && nombre.length <= LIMITES_PLANTILLA.nombre;
}

// ------------------------------------------------------------------ variables

/** Los números de `{{n}}` que aparecen, sin repetir y en orden. */
export function variablesDe(cuerpo: string): number[] {
  const nums = [...cuerpo.matchAll(/\{\{(\d+)\}\}/g)].map((m) => Number(m[1]));
  return [...new Set(nums)].sort((a, b) => a - b);
}

/** Cuántas variables tiene: el número más alto (con huecos, la validación lo dice aparte). */
export function cuantasVariables(cuerpo: string): number {
  const v = variablesDe(cuerpo);
  return v.length ? v[v.length - 1] : 0;
}

/** Inserta la siguiente `{{n}}` donde está el cursor. Devuelve el texto y dónde queda el cursor. */
export function insertarVariable(cuerpo: string, inicio: number, fin = inicio): { cuerpo: string; cursor: number } {
  const marca = `{{${cuantasVariables(cuerpo) + 1}}}`;
  const a = Math.max(0, Math.min(inicio, cuerpo.length));
  const b = Math.max(a, Math.min(fin, cuerpo.length));
  return { cuerpo: cuerpo.slice(0, a) + marca + cuerpo.slice(b), cursor: a + marca.length };
}

/** Sustituye `{{n}}` por su ejemplo; sin ejemplo, deja el hueco a la vista. */
export function conEjemplos(cuerpo: string, ejemplos: readonly string[]): string {
  return cuerpo.replace(/\{\{(\d+)\}\}/g, (hueco, n: string) => ejemplos[Number(n) - 1]?.trim() || hueco);
}

/** Ajusta la lista de ejemplos al número de variables, conservando lo ya escrito. */
export function ejemplosPara(cuerpo: string, ejemplos: readonly string[]): string[] {
  return Array.from({ length: cuantasVariables(cuerpo) }, (_, i) => ejemplos[i] ?? '');
}

// ------------------------------------------------------------------ validación

export interface BorradorPlantilla {
  nombre: string;
  categoria: CategoriaPlantilla;
  cuerpo: string;
  ejemplos: string[];
  botones: string[];
}

/** Lo que Meta rechazaría, dicho en llano. Vacío = se puede mandar. */
export function validarPlantilla(p: BorradorPlantilla, existentes: readonly string[] = []): string[] {
  const errores: string[] = [];
  const nombre = p.nombre.trim();
  if (!nombre) errores.push('Ponle un nombre.');
  else if (!nombreValido(nombre)) errores.push('El nombre solo admite minúsculas, números y guiones bajos (p. ej. recordatorio_2h).');
  else if (existentes.includes(nombre)) errores.push(`Ya hay una plantilla llamada ${nombre}.`);

  const cuerpo = p.cuerpo.trim();
  if (!cuerpo) {
    errores.push('Escribe el texto del mensaje.');
    return errores;
  }
  if (p.cuerpo.length > LIMITES_PLANTILLA.cuerpo) {
    errores.push(`El texto tiene ${p.cuerpo.length} caracteres; Meta acepta hasta ${LIMITES_PLANTILLA.cuerpo}.`);
  }

  const llaves = (cuerpo.match(/\{\{/g) ?? []).length;
  const bienFormadas = (cuerpo.match(/\{\{\d+\}\}/g) ?? []).length;
  if (llaves !== bienFormadas) errores.push('Cada variable se escribe así: {{1}}, {{2}}… sin espacios ni letras.');

  const vars = variablesDe(cuerpo);
  if (vars.some((n, i) => n !== i + 1)) {
    errores.push(`Las variables van seguidas desde {{1}}: falta ${faltantes(vars).map((n) => `{{${n}}}`).join(', ')}.`);
  }
  if (/^\{\{\d+\}\}/.test(cuerpo)) errores.push('El texto no puede empezar con una variable: pon algo antes, como «Hola {{1}}».');
  if (/\{\{\d+\}\}$/.test(cuerpo)) errores.push('El texto no puede terminar con una variable: añade una frase después.');

  const n = cuantasVariables(cuerpo);
  for (let i = 0; i < n; i++) {
    if (!p.ejemplos[i]?.trim()) errores.push(`Falta el ejemplo de {{${i + 1}}}: Meta lo pide para revisar.`);
  }

  const botones = p.botones.map((b) => b.trim());
  if (botones.length > LIMITES_PLANTILLA.botones) errores.push(`Hasta ${LIMITES_PLANTILLA.botones} botones.`);
  botones.forEach((b, i) => {
    if (!b) errores.push(`El botón ${i + 1} está vacío.`);
    else if (b.length > LIMITES_PLANTILLA.boton) errores.push(`«${b}» pasa de ${LIMITES_PLANTILLA.boton} caracteres.`);
  });
  if (new Set(botones.filter(Boolean)).size !== botones.filter(Boolean).length) errores.push('Dos botones no pueden decir lo mismo.');
  return errores;
}

function faltantes(vars: readonly number[]): number[] {
  const max = vars.length ? vars[vars.length - 1] : 0;
  return Array.from({ length: max }, (_, i) => i + 1).filter((n) => !vars.includes(n));
}

export function cuerpoParaMandar(p: BorradorPlantilla): PlantillaCrear {
  const botones = p.botones.map((b) => b.trim()).filter(Boolean);
  return {
    nombre: p.nombre.trim(),
    categoria: p.categoria,
    idioma: 'es',
    cuerpo: p.cuerpo.trim(),
    ejemplos: p.ejemplos.slice(0, cuantasVariables(p.cuerpo)).map((e) => e.trim()),
    ...(botones.length ? { botones } : {}),
  };
}

// ------------------------------------------------------------------ catálogo

/** Las aprobadas que sirven para un paso: mismo número de variables. Por nombre. */
export function plantillasParaPaso(catalogo: readonly PlantillaWa[], paso: PasoPlantilla): PlantillaWa[] {
  const n = VARIABLES_POR_PASO[paso];
  return catalogo
    .filter((p) => p.estado === 'APROBADA' && p.variables === n)
    .sort((a, b) => a.nombre.localeCompare(b.nombre));
}

export function hayEnRevision(catalogo: readonly PlantillaWa[]): boolean {
  return catalogo.some((p) => p.estado === 'EN_REVISION');
}

export const ETIQUETA_ESTADO: Record<EstadoPlantilla, string> = {
  EN_REVISION: 'En revisión',
  APROBADA: 'Aprobada',
  RECHAZADA: 'Rechazada',
  PAUSADA: 'Pausada',
  DESACTIVADA: 'Desactivada',
};

/** Primero lo que pide atención (rechazadas, en revisión), luego las aprobadas; dentro, la más reciente. */
export function ordenarCatalogo(catalogo: readonly PlantillaWa[]): PlantillaWa[] {
  const peso: Record<EstadoPlantilla, number> = { RECHAZADA: 0, EN_REVISION: 1, APROBADA: 2, PAUSADA: 3, DESACTIVADA: 4 };
  return [...catalogo].sort(
    (a, b) => peso[a.estado] - peso[b.estado] || (b.actualizadoEn ?? '').localeCompare(a.actualizadoEn ?? ''),
  );
}

// ------------------------------------------------------------------ puntos de partida

export interface Preset {
  paso: PasoPlantilla;
  titulo: string;
  cuerpo: string;
  ejemplos: string[];
  botones: string[];
  /** Con qué rellena el CRM cada `{{n}}` al mandarla. */
  significado: string[];
}

/**
 * Un texto neutro de utilidad por paso, con justo las variables que ese paso rellena. Sin
 * promociones ni «¡no te lo pierdas!»: eso hace que Meta la pase a Marketing.
 */
export const PRESETS: Record<PasoPlantilla, Preset> = {
  confirmacion: {
    paso: 'confirmacion',
    titulo: 'Confirmación de registro',
    cuerpo: 'Hola {{1}}, registramos tu inscripción a {{2}} del {{3}}.\n¿Confirmas tu asistencia?',
    ejemplos: ['María', 'Dirige tu Vida', 'Jueves 22 de octubre de 17:00 a 20:00'],
    botones: ['Confirmo', 'No podré'],
    significado: ['Nombre de la persona', 'Nombre del evento', 'Fecha y hora de su día'],
  },
  recordatorio: {
    paso: 'recordatorio',
    titulo: 'Recordatorio del evento',
    cuerpo: 'Hola {{1}}, te recordamos que {{2}} comienza en {{3}}.\nLa cita es en {{4}}. Te esperamos.',
    ejemplos: ['María', 'Dirige tu Vida', '2 horas (jueves 22 de octubre, de 17:00 a 20:00)', 'Arequipa, Av. Ejército 101'],
    botones: [],
    significado: [
      'Nombre de la persona',
      'Nombre del evento',
      'Cuánto falta, con el día y el horario',
      'Sede y dirección de su día',
    ],
  },
  ubicacion: {
    paso: 'ubicacion',
    titulo: 'Ubicación del evento',
    cuerpo: 'Hola {{1}}, te compartimos la ubicación de {{2}}.\nEnseguida recibes el punto exacto en el mapa.',
    ejemplos: ['María', 'Dirige tu Vida'],
    botones: [],
    significado: ['Nombre de la persona', 'Nombre del evento'],
  },
  qr: {
    paso: 'qr',
    titulo: 'Entrada con QR',
    cuerpo: 'Hola {{1}}, aquí tienes tu entrada para {{2}}.\nMuéstrala en la puerta el día del evento.',
    ejemplos: ['María', 'Dirige tu Vida'],
    botones: [],
    significado: ['Nombre de la persona', 'Nombre del evento'],
  },
  encuesta: {
    paso: 'encuesta',
    titulo: 'Encuesta después del evento',
    cuerpo: 'Hola {{1}}, gracias por acompañarnos en {{2}}.\nCuéntanos qué te pareció: nos toma menos de un minuto.',
    ejemplos: ['María', 'Dirige tu Vida'],
    botones: ['Dar mi opinión'],
    significado: ['Nombre de la persona', 'Nombre del evento'],
  },
};
