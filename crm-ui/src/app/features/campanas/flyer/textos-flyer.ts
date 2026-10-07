import { HttpErrorResponse } from '@angular/common/http';
import type { Angulo, Diseno, FlyerVista, VersionResumen } from '../../../core/api/models';

/** Los tres ángulos, con la guía de cada uno en palabras de marketing (FR-007). */
export const ANGULOS: { id: Angulo; nombre: string; guia: string }[] = [
  {
    id: 'ESPEJO',
    nombre: 'El espejo',
    guia: 'Nombra el problema que la persona reconoce en sí misma.',
  },
  {
    id: 'RECUPERA',
    nombre: 'Lo que recupera',
    guia: 'Habla de lo que quiere de vuelta: tiempo, familia, propósito.',
  },
  {
    id: 'CASO',
    nombre: 'El caso',
    guia: 'Entra por un caso real de la información del evento, si lo hay.',
  },
];

export function nombreDeAngulo(angulo: Angulo | undefined): string {
  return ANGULOS.find((a) => a.id === angulo)?.nombre ?? '';
}

/**
 * Las piezas de cada generación (FR-038, R20), en el orden y con el reparto del servidor: una por
 * ángulo y la cuarta, otra de «El espejo», en el retrato.
 */
export const PIEZAS: { angulo: Angulo; diseno: Diseno }[] = [
  { angulo: 'ESPEJO', diseno: 'EDITORIAL' },
  { angulo: 'RECUPERA', diseno: 'DORADO' },
  { angulo: 'CASO', diseno: 'CLARO' },
  { angulo: 'ESPEJO', diseno: 'RETRATO' },
];

/**
 * El diseño de una versión escrita a mano desde cero: el de la primera pieza de su ángulo, como en el
 * servidor (`Diseno.deAngulo`). «El espejo» va en el editorial.
 */
export function disenoDeAngulo(angulo: Angulo | undefined): Diseno {
  return PIEZAS.find((p) => p.angulo === angulo)?.diseno ?? 'EDITORIAL';
}

const DISENOS: Record<Diseno, string> = {
  EDITORIAL: 'editorial',
  DORADO: 'dorado',
  CLARO: 'claro',
  RETRATO: 'retrato',
};

/** «dorado»; las versiones de antes de la ampliación son editoriales. */
export function nombreDeDiseno(diseno: Diseno | undefined): string {
  return DISENOS[diseno ?? 'EDITORIAL'];
}

/**
 * Lo que dice la pantalla si no salieron todas (T056): cuáles faltaron y por qué, con el motivo de
 * la primera. Cada una se nombra con su ángulo y su diseño, porque dos comparten «El espejo» (R20).
 * Las que salieron ya están guardadas.
 */
export function avisoDeFallidas(
  fallidas: { angulo?: Angulo; diseno?: Diseno; motivo?: string }[] | undefined,
): Aviso | null {
  if (!fallidas?.length) {
    return null;
  }
  const nombres = fallidas.map(
    (f) => `«${nombreDeAngulo(f.angulo)}${f.diseno ? ' · ' + nombreDeDiseno(f.diseno) : ''}»`,
  );
  const lista =
    nombres.length === 1 ? nombres[0] : `${nombres.slice(0, -1).join(', ')} y ${nombres.at(-1)}`;
  return {
    tono: 'aviso',
    sinIa: true,
    texto: `No ${nombres.length === 1 ? 'salió' : 'salieron'} ${lista}: ${motivoLegible(fallidas[0].motivo)}. Las demás ya están guardadas; puedes reintentar ${nombres.length === 1 ? 'la que faltó o escribirla' : 'las que faltaron o escribirlas'} a mano.`,
  };
}

const REPETIDO =
  'Dos de las versiones salieron con el mismo titular. Puedes corregir una a mano o volver a generar.';

/**
 * Lo que dice la pantalla tras generar (T060, R18): cuáles faltaron, y si dos titulares salieron
 * iguales (FR-009). Null si todo salió bien.
 */
export function avisoDeTanda(g: {
  fallidas?: { angulo?: Angulo; diseno?: Diseno; motivo?: string }[];
  titularRepetido?: boolean;
}): Aviso | null {
  const faltan = avisoDeFallidas(g.fallidas);
  if (!g.titularRepetido) {
    return faltan;
  }
  return faltan
    ? { ...faltan, texto: `${faltan.texto} ${REPETIDO}` }
    : { tono: 'aviso', texto: REPETIDO };
}

/**
 * El aviso del chat cuando algo falla (T066). Con un 503 el agente no respondió: el pedido sigue
 * escrito para reintentar, y se ofrece corregir a mano (FR-042).
 */
export function avisoDeChat(e: unknown): Aviso {
  if (e instanceof HttpErrorResponse && e.status === 503) {
    const motivo = (e.error as { motivo?: string } | null)?.motivo;
    return {
      tono: 'aviso',
      sinIa: true,
      texto: `El agente no respondió: ${motivoLegible(motivo)}. Tu pedido sigue escrito: vuelve a intentarlo o corrígelo a mano.`,
    };
  }
  return avisoDeError(e, 'pedir el cambio');
}

const FALTAS: Record<string, string> = {
  FECHA: 'la fecha',
  HORA_INICIO: 'la hora de inicio',
  SEDE: 'la sede',
};

/** «la fecha y la sede»: lo que le falta a la campaña para poder generar (FR-004). */
export function faltaLegible(faltan: readonly string[] | undefined): string {
  const partes = (faltan ?? []).map((f) => FALTAS[f] ?? f.toLowerCase());
  if (partes.length <= 1) {
    return partes[0] ?? '';
  }
  return `${partes.slice(0, -1).join(', ')} y ${partes[partes.length - 1]}`;
}

const CAMPOS: Record<string, string> = {
  antetitulo: 'el antetítulo',
  titular: 'el titular',
  titularAcento: 'la segunda mitad del titular',
  bajada: 'la bajada',
  pregunta: 'la pregunta',
  accion: 'el botón',
  pie: 'el pie',
  notaMargen: 'la nota al margen',
};

/** «puntos[1]» → «el punto 2»: dónde está el hallazgo, en palabras. */
export function campoLegible(campo: string | undefined): string {
  if (!campo) {
    return '';
  }
  const lista = /^(puntos|etiquetas)\[(\d+)\]$/.exec(campo);
  if (lista) {
    return `${lista[1] === 'puntos' ? 'el punto' : 'la etiqueta'} ${Number(lista[2]) + 1}`;
  }
  return CAMPOS[campo] ?? campo;
}

/**
 * El costo de IA de los flyers de la campaña (FR-032). Nunca dice «0» si no se sabe: lo que no se
 * conoce se cuenta aparte.
 */
export function costoLegible(costo: FlyerVista['costo']): string {
  const conocido = costo?.conocido ?? null;
  const sinCosto = costo?.usosSinCosto ?? 0;
  const desconocidos =
    sinCosto === 1 ? '1 uso con costo desconocido' : `${sinCosto} usos con costo desconocido`;
  if (conocido === null) {
    return sinCosto > 0
      ? `Costo de IA desconocido (${desconocidos})`
      : 'Todavía no hay usos de IA.';
  }
  const total = monto(conocido, costo?.moneda);
  return sinCosto > 0 ? `Costo de IA: ${total}, más ${desconocidos}` : `Costo de IA: ${total}`;
}

/**
 * Lo que costó una versión, para el historial (T039). La escrita a mano no usó IA; la de IA sin
 * costo conocido lo dice, nunca «0».
 */
export function costoDeVersionLegible(v: Pick<VersionResumen, 'origen' | 'costo'>): string {
  if (v.origen === 'PERSONA') {
    return 'sin IA';
  }
  return v.costo == null ? 'costo desconocido' : monto(v.costo, 'USD');
}

function monto(valor: number, moneda: string | undefined): string {
  const signo = moneda === 'USD' || !moneda ? 'US$' : moneda;
  return valor > 0 && valor < 0.0001 ? `menos de ${signo} 0.0001` : `${signo} ${valor.toFixed(4)}`;
}

const MOTIVOS: Record<string, string> = {
  tiempo_agotado: 'la IA tardó demasiado en responder',
  modelo_apagado: 'la IA no está configurada',
  modelo_no_disponible: 'la IA no respondió',
  'agente no disponible': 'no se pudo conectar con la IA',
};

/** Por qué no hubo texto, en palabras de quien espera en la pantalla. */
export function motivoLegible(motivo: string | undefined | null): string {
  if (!motivo) {
    return 'la IA no respondió';
  }
  if (motivo.startsWith('barreras:')) {
    return 'la IA no logró un texto que cumpla las reglas del flyer';
  }
  if (motivo.startsWith('el texto no cumplió')) {
    return 'el texto de la IA no cumplió los límites del flyer';
  }
  return MOTIVOS[motivo] ?? 'la IA no respondió';
}

/** Lo que dice la pantalla ante un error al generar o al cambiar algo. */
export interface Aviso {
  tono: 'aviso' | 'mal' | 'ok';
  texto: string;
  /** Un 503 de la IA: la salida es escribir a mano (FR-016, T041). */
  sinIa?: boolean;
}

export function avisoDeError(e: unknown, accion: string): Aviso {
  if (e instanceof HttpErrorResponse) {
    const cuerpo = (e.error ?? {}) as { detail?: string; motivo?: string; faltan?: string[] };
    if (e.status === 422 && cuerpo.faltan?.length) {
      return {
        tono: 'aviso',
        texto: `Para generar falta ${faltaLegible(cuerpo.faltan)} en la campaña.`,
      };
    }
    if (e.status === 503) {
      return {
        tono: 'aviso',
        sinIa: true,
        texto: `No se pudo generar: ${motivoLegible(cuerpo.motivo)}. Vuelve a intentarlo en un momento o escríbelo a mano.`,
      };
    }
    if ((e.status === 409 || e.status === 422) && cuerpo.detail) {
      return { tono: 'aviso', texto: cuerpo.detail };
    }
    if (e.status === 0) {
      return { tono: 'mal', texto: `No hay conexión con el CRM: no se pudo ${accion}.` };
    }
  }
  return { tono: 'mal', texto: `No se pudo ${accion}. Vuelve a intentarlo.` };
}
