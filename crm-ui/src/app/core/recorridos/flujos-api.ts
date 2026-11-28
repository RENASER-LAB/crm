import { HttpClient, HttpHeaders, HttpParams } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { firstValueFrom } from 'rxjs';
import type { AccionFlujo, DisparadorFlujo, PasoCondicion, PasoFlujo, RecorridoFlujo } from '../api/models';
import { TipoConversacion, traducirErrorConversacion } from './recorridos-api';

export type { AccionFlujo, DisparadorFlujo, PasoCondicion, PasoFlujo, RecorridoFlujo };

/**
 * Los flujos automáticos de la conversación del bot (spec 039, R4). En la pantalla se dice «automatización»:
 * «disparador», «rama» o «seguimiento_envio» no salen del código. La definición viaja dentro del borrador del
 * recorrido (`flujos`); aquí viven las tres rutas de probar y ver lo que pasó:
 *  - `POST …/recorrido/flujos/{flujo}/simulacion`: qué haría, paso a paso, sin enviar nada;
 *  - `POST …/recorrido/flujos/{flujo}/ejecuciones`: ejecutarlo con una persona del recorrido (envía de verdad);
 *  - `GET  …/recorrido/flujos/{flujo}/ejecuciones`: lo que ya pasó, por paso.
 */

export const MAX_FLUJOS = 5;
export const MAX_PASOS_FLUJO = 10;
export const MIN_ESPERA = 15;
export const MAX_ESPERA = 10_080;
export const MAX_TOTAL_MINUTOS = 14 * 1440;
export const MAX_NOMBRE_FLUJO = 60;
export const MAX_VARIANTES_FLUJO = 3;

// ------------------------------------------------------------------ lo que devuelve el bot

export interface PasoRastro {
  /** Posición del paso en el flujo (el bot lo numera desde 0; se muestra sumando 1), o `null` si es la espera. */
  paso?: number | null;
  tipo: string;
  rama?: 'si' | 'no' | null;
  /** Minutos desde que arranca el flujo. */
  enMinutos?: number | null;
  /** Lo que haría, en palabras. */
  descripcion?: string | null;
  estado?: string | null;
  motivo?: string | null;
}

export interface RastroSimulacion {
  pasos: PasoRastro[];
}

export interface EjecucionPaso {
  persona?: string | null;
  paso?: number | null;
  /** Lo que el paso hace, en palabras. */
  descripcion?: string | null;
  estado: string;
  motivo?: string | null;
  hora?: string | null;
}

export interface PaginaEjecuciones {
  items: EjecucionPaso[];
  siguiente?: number | null;
}

/** Una persona que ya tiene conversación en la campaña, para «Ejecutar con una persona». */
export interface PersonaDelFlujo {
  recorridoId: string;
  nombre?: string | null;
  telefono?: string | null;
}

@Injectable({ providedIn: 'root' })
export class FlujosApi {
  private readonly http = inject(HttpClient);

  private base(campanaId: string, flujoId: string): string {
    return `/api/admin/campanas/${campanaId}/recorrido/flujos/${encodeURIComponent(flujoId)}`;
  }

  async simular(campanaId: string, flujoId: string): Promise<RastroSimulacion> {
    try {
      return await firstValueFrom(this.http.post<RastroSimulacion>(`${this.base(campanaId, flujoId)}/simulacion`, {}));
    } catch (e) {
      throw traducirErrorConversacion(e);
    }
  }

  async ejecuciones(campanaId: string, flujoId: string, pagina = 0): Promise<PaginaEjecuciones> {
    const r = await firstValueFrom(
      this.http.get<PaginaEjecuciones | EjecucionPaso[]>(`${this.base(campanaId, flujoId)}/ejecuciones`, { params: new HttpParams().set('pagina', pagina) }),
    );
    return Array.isArray(r) ? { items: r } : { items: r.items ?? [], siguiente: r.siguiente ?? null };
  }

  /** Envía de verdad: lleva `Idempotency-Key`. 409 `flujo_apagado` si el flujo no está encendido y publicado. */
  async ejecutar(campanaId: string, flujoId: string, recorridoId: string, clave: string): Promise<void> {
    try {
      await firstValueFrom(
        this.http.post<unknown>(`${this.base(campanaId, flujoId)}/ejecuciones`, { recorridoId }, { headers: new HttpHeaders({ 'Idempotency-Key': clave }) }),
      );
    } catch (e) {
      throw traducirErrorConversacion(e);
    }
  }

  /** Las personas que ya tienen conversación en la campaña. */
  personas(campanaId: string): Promise<PersonaDelFlujo[]> {
    return firstValueFrom(this.http.get<PersonaDelFlujo[]>(`/api/admin/campanas/${campanaId}/recorrido/personas`));
  }
}

// ------------------------------------------------------------------ palabras en llano

export const DISPARADORES: Record<DisparadorFlujo, string> = {
  FRASE_ENTRADA: 'Cuando alguien entra con la frase de la campaña',
  INSCRIPCION_CONFIRMADA: 'Cuando se confirma su inscripción',
  PAGO_CONFIRMADO: 'Cuando se confirma su pago',
};

/** Los disparadores que valen según el tipo: la inscripción es del gratuito y el pago, del de pago. */
export function disparadoresDe(tipo: TipoConversacion): DisparadorFlujo[] {
  return tipo === 'PAGADO' ? ['FRASE_ENTRADA', 'PAGO_CONFIRMADO'] : ['FRASE_ENTRADA', 'INSCRIPCION_CONFIRMADA'];
}

export type TipoPasoFlujo = PasoFlujo['tipo'];

export const PASOS_FLUJO: Record<TipoPasoFlujo, string> = {
  ESPERAR: 'Esperar',
  CONDICION: 'Ver si respondió',
  ENVIAR_TEXTO: 'Enviar un texto',
  ENVIAR_PLANTILLA: 'Enviar una plantilla',
  ENVIAR_PASO: 'Enviar un mensaje de la conversación',
  ENVIAR_BIENVENIDA: 'Enviar la bienvenida',
  MARCAR_ETAPA: 'Marcar una etapa',
};

export const ESTADOS_EJECUCION: Record<string, string> = {
  PENDIENTE: 'Pendiente',
  ENVIADO: 'Enviado',
  CANCELADO: 'Cancelado',
  OMITIDO: 'Omitido',
  EVALUADO: 'Evaluado',
};

const MOTIVOS: Record<string, string> = {
  ventana_cerrada: 'Pasaron más de 24 h: un texto ya no puede salir.',
  atrasado: 'Salió muy tarde y se omitió.',
  baja: 'Pidió no recibir más mensajes.',
  bot_pausado: 'El bot estaba en pausa.',
  atencion_humana: 'Una persona del equipo la está atendiendo.',
  sin_dato: 'Faltaba un dato de la campaña.',
  calendario_fuera_de_horario: 'Era fuera del horario de contacto.',
};

export function motivoLlano(m: string | null | undefined): string | null {
  return m ? (MOTIVOS[m] ?? m.replace(/_/g, ' ')) : null;
}

/** «15 min», «3 h», «2 días». */
export function esperaLlana(min: number): string {
  if (min >= 1440 && min % 1440 === 0) return min === 1440 ? '1 día' : `${min / 1440} días`;
  if (min >= 60 && min % 60 === 0) return `${min / 60} h`;
  return `${min} min`;
}

export type UnidadEspera = 'min' | 'h' | 'd';
export const FACTOR: Record<UnidadEspera, number> = { min: 1, h: 60, d: 1440 };

/** La unidad más grande en que la espera es un número entero. */
export function unidadDe(min: number): UnidadEspera {
  if (min >= 1440 && min % 1440 === 0) return 'd';
  if (min >= 60 && min % 60 === 0) return 'h';
  return 'min';
}

/** Un teléfono completo nunca se muestra: quedan los últimos tres dígitos. */
export function enmascarar(t: string | null | undefined): string {
  if (!t) return '—';
  const digitos = t.replace(/\D/g, '');
  return digitos.length >= 7 && !t.includes('•') ? `••••••${digitos.slice(-3)}` : t;
}

// ------------------------------------------------------------------ la definición

/** Cuántos pasos tiene el flujo, contando los de las ramas. */
export function contarPasos(pasos: readonly PasoFlujo[]): number {
  return pasos.reduce((n, p) => n + 1 + (p.tipo === 'CONDICION' ? p.si.length + p.no.length : 0), 0);
}

/** Lo que tarda el camino más largo del flujo, en minutos. */
export function totalMinutos(pasos: readonly PasoFlujo[]): number {
  const suma = (l: readonly AccionFlujo[]) => l.reduce((n, p) => n + (p.tipo === 'ESPERAR' ? p.minutos : 0), 0);
  return pasos.reduce((n, p) => n + (p.tipo === 'ESPERAR' ? p.minutos : p.tipo === 'CONDICION' ? Math.max(suma(p.si), suma(p.no)) : 0), 0);
}

/** Un paso nuevo, en blanco: lo que cada tipo necesita para existir, sin escribirle ningún texto. */
export function pasoNuevo(tipo: TipoPasoFlujo, primerPaso: string | undefined): PasoFlujo {
  switch (tipo) {
    case 'ESPERAR': return { tipo, minutos: 60 };
    case 'CONDICION': return { tipo, condicion: 'RESPONDIO', si: [], no: [] };
    case 'ENVIAR_TEXTO': return { tipo, variantes: [''] };
    case 'ENVIAR_PLANTILLA': return { tipo, plantilla: '' };
    case 'ENVIAR_PASO': return { tipo, paso: primerPaso ?? '' };
    case 'ENVIAR_BIENVENIDA': return { tipo };
    case 'MARCAR_ETAPA': return { tipo, etapa: 'INTERES' };
  }
}

/** Un id libre para un flujo nuevo: `flujo-1`, `flujo-2`… */
export function idDeFlujo(flujos: readonly RecorridoFlujo[]): string {
  let n = flujos.length + 1;
  while (flujos.some((f) => f.id === `flujo-${n}`)) n++;
  return `flujo-${n}`;
}

/** Un flujo nuevo: apagado, con el disparador que corresponde al tipo y sin pasos. */
export function flujoNuevo(flujos: readonly RecorridoFlujo[], tipo: TipoConversacion): RecorridoFlujo {
  return {
    id: idDeFlujo(flujos),
    nombre: `Automatización ${flujos.length + 1}`,
    activo: false,
    disparador: { tipo: tipo === 'PAGADO' ? 'PAGO_CONFIRMADO' : 'INSCRIPCION_CONFIRMADA' },
    pasos: [],
  };
}

/** Lo que se puede avisar al instante, sin esperar al servidor, con el paso al que se refiere (1, 2…) cuando aplica. */
export function avisosLocalesFlujo(
  f: RecorridoFlujo,
  tipo: TipoConversacion,
  pasosDelRecorrido: readonly { id: string }[],
  plantillasAprobadas: readonly string[] | null,
): { paso: number | null; texto: string }[] {
  const out: { paso: number | null; texto: string }[] = [];
  if (!f.nombre.trim()) out.push({ paso: null, texto: 'Ponle un nombre.' });
  if (!disparadoresDe(tipo).includes(f.disparador.tipo)) {
    out.push({ paso: null, texto: `Esta conversación es ${tipo === 'PAGADO' ? 'de pago' : 'gratuita'}: «${DISPARADORES[f.disparador.tipo]}» no le corresponde.` });
  }
  if (!f.pasos.length) out.push({ paso: null, texto: 'Agrega al menos un paso.' });
  if (contarPasos(f.pasos) > MAX_PASOS_FLUJO) out.push({ paso: null, texto: `Un flujo lleva hasta ${MAX_PASOS_FLUJO} pasos, contando los de cada rama.` });
  if (totalMinutos(f.pasos) > MAX_TOTAL_MINUTOS) out.push({ paso: null, texto: 'Entre todas las esperas no puede pasar de 14 días.' });
  let n = 0;
  const revisar = (p: PasoFlujo): void => {
    n++;
    const donde = n;
    if (p.tipo === 'ESPERAR') {
      if (!Number.isInteger(p.minutos) || p.minutos < MIN_ESPERA || p.minutos > MAX_ESPERA) out.push({ paso: donde, texto: 'La espera va de 15 minutos a 7 días.' });
    } else if (p.tipo === 'ENVIAR_TEXTO') {
      if (!p.variantes.length || p.variantes.some((v) => !v.trim())) out.push({ paso: donde, texto: 'Escribe el texto.' });
    } else if (p.tipo === 'ENVIAR_PLANTILLA') {
      if (!p.plantilla) out.push({ paso: donde, texto: 'Elige una plantilla.' });
      else if (plantillasAprobadas && !plantillasAprobadas.includes(p.plantilla)) out.push({ paso: donde, texto: `La plantilla «${p.plantilla}» no está aprobada.` });
    } else if (p.tipo === 'ENVIAR_PASO') {
      if (!p.paso || !pasosDelRecorrido.some((x) => x.id === p.paso)) out.push({ paso: donde, texto: 'Elige un mensaje de la conversación que exista.' });
    } else if (p.tipo === 'CONDICION') {
      if (!p.si.length && !p.no.length) out.push({ paso: donde, texto: 'Pon algo en «Si respondió» o en «Si no respondió».' });
      for (const a of [...p.si, ...p.no]) revisar(a);
    }
  };
  for (const p of f.pasos) revisar(p);
  return out;
}

/**
 * Las faltas del servidor que son de este flujo. El campo trae el flujo y, si aplica, el paso (`flujos.<id>.pasos.2`
 * o `flujos[0].pasos[2]`); lo que no dice el paso queda como aviso del flujo entero.
 */
export function faltasDeFlujo(
  faltas: readonly { campo: string; mensaje: string; paso?: string | null }[],
  flujo: RecorridoFlujo,
  indice: number,
): { paso: number | null; texto: string }[] {
  const out: { paso: number | null; texto: string }[] = [];
  for (const f of faltas) {
    const campo = f.campo ?? '';
    const m = /^flujos(?:\.([^.[\]]+)|\[(\d+)\])(?:\.pasos?(?:\.|\[)(\d+)\]?)?/.exec(campo);
    if (!m) continue;
    if ((m[1] !== undefined && m[1] !== flujo.id) || (m[2] !== undefined && Number(m[2]) !== indice)) continue;
    out.push({ paso: m[3] === undefined ? null : Number(m[3]) + 1, texto: f.mensaje });
  }
  return out;
}
