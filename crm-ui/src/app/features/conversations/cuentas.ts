import type { CuentaDeRed } from '../../core/api/models/cuenta-de-red';
import type { ConsultaBandeja, ConversacionBandejaApi } from '../../core/conversaciones/bandeja-api';
import { Numero, numeroLegible } from '../../core/numeros/numeros-api';
import { NOMBRE_CANAL, canalDe, esDeRed } from '../redes/automatizaciones/conversacion-red';

/** La última cuenta que se abrió, en este navegador. */
export const CLAVE_NUMERO = 'crm.chats.numero';
/** «Todos juntos»: los chats de todas las cuentas en una sola lista. */
export const TODOS = 'todos';
/** Cuántos colores hay para los números (`[data-cuenta]`, en styles.scss). Con más de ocho, se repiten. */
const COLORES = 8;

/**
 * Cada WhatsApp de la empresa, como un celular aparte: con su nombre, su número y sus propios chats. Las cuentas de Instagram y
 * Facebook son una más: tampoco comparten chats con ningún número.
 */
export interface CuentaChat {
  /** Lo que va en la URL y se recuerda: el id del número o, en una red, `instagram:<id>`. */
  clave: string;
  id: string;
  /** `whatsapp`, `instagram`, `facebook`… */
  red: string;
  nombre: string;
  /** El número completo o la @cuenta; vacío si no se sabe. */
  detalle: string;
  /** Cómo se dice en una línea: el nombre y, si otra cuenta se llama igual, con qué se distingue. */
  corto: string;
  /** El valor de `data-cuenta`. */
  color: string;
}

type DatosDeUnNumero = Pick<Numero, 'id' | 'nombre' | 'numeroVisible'>;

/** Los números, en su orden de siempre, y después las redes. El orden no cambia: cada cuenta se busca donde se dejó. */
export function cuentasDe(numeros: readonly DatosDeUnNumero[], redes: readonly CuentaDeRed[]): CuentaChat[] {
  const digitos = numeros.map((n) => n.numeroVisible?.replace(/\D/g, '') ?? '');
  const nombres = numeros.map((n, i) => n.nombre?.trim() || (digitos[i] ? numeroLegible(n.numeroVisible) : `WhatsApp ${i + 1}`));
  const deNumeros = numeros.map((n, i) => {
    const legible = digitos[i] ? numeroLegible(n.numeroVisible) : '';
    // Solo si dos se llaman igual se añade cómo termina su número, con las cifras que hagan falta.
    let largo = 3;
    while (largo < digitos[i].length && digitos.some((d, j) => i !== j && d.endsWith(digitos[i].slice(-largo)))) largo++;
    const repetido = digitos[i] && nombres.some((x, j) => i !== j && x === nombres[i]);
    return {
      clave: n.id, id: n.id, red: 'whatsapp', nombre: nombres[i], detalle: legible === nombres[i] ? '' : legible,
      corto: repetido ? `${nombres[i]} · ${digitos[i].slice(-largo)}` : nombres[i], color: String((i % COLORES) + 1),
    };
  });
  const deRedes = redes.map((k) => {
    const red = k.red.toLowerCase();
    const nombre = NOMBRE_CANAL[red] ?? k.red;
    const usuario = k.usuario ? `@${k.usuario.replace(/^@/, '')}` : '';
    const repetida = redes.some((x) => x !== k && x.red === k.red);
    return { clave: `${red}:${k.id}`, id: k.id, red, nombre, detalle: usuario, corto: repetida && usuario ? usuario : nombre, color: red };
  });
  return [...deNumeros, ...deRedes];
}

/** Lo que se pide al bot para ver los chats de una cuenta, o los de toda una red (`instagram:`). «Todos juntos» no pide nada más. */
export function consultaDeCuenta(clave: string): Pick<ConsultaBandeja, 'numero' | 'red' | 'cuenta'> {
  if (!clave || clave === TODOS) return {};
  const [red, ...cuenta] = clave.split(':');
  if (!cuenta.length) return { numero: clave };
  return cuenta[0] ? { red, cuenta: cuenta.join(':') } : { red };
}

/** A qué cuenta escribió la persona. De una red que no está entre las cuentas (TikTok, por ejemplo) se dice al menos cuál es. */
export function cuentaDeChat(c: ConversacionBandejaApi, cuentas: readonly CuentaChat[]): CuentaChat | null {
  const deRed = esDeRed(c);
  const suya = cuentas.find((k) => k.id === c.cuentaId && (k.red === 'whatsapp') !== deRed);
  if (suya || !deRed) return suya ?? null;
  const canal = canalDe(c);
  const usuario = (c.cuenta_usuario ?? c.origen?.usuario)?.trim().replace(/^@/, '');
  const nombre = NOMBRE_CANAL[canal] ?? canal.charAt(0).toUpperCase() + canal.slice(1);
  return { clave: '', id: '', red: canal, nombre, detalle: usuario ? `@${usuario}` : '', corto: nombre, color: canal === 'messenger' ? 'facebook' : canal };
}

/** «Ventas», «Ventas y Soporte» u «otras 3 cuentas». */
export function nombrarCuentas(cuentas: readonly CuentaChat[]): string {
  return cuentas.length > 2 ? `otras ${cuentas.length} cuentas` : cuentas.map((k) => k.corto).join(' y ');
}

/** Cuántas cuentas había la última vez, en este navegador; 0 si ninguna o una sola. */
const CLAVE_CUANTAS = 'crm.chats.cuantas';

export function cuantasGuardadas(): number {
  try {
    const n = Number(localStorage.getItem(CLAVE_CUANTAS));
    return n > 1 ? Math.min(n, 12) : 0;
  } catch {
    return 0;
  }
}

export function guardarCuantas(n: number): void {
  try {
    localStorage.setItem(CLAVE_CUANTAS, String(n));
  } catch {
    // Modo privado: la próxima vez se empieza sin saberlo.
  }
}

export function cuentaGuardada(): string {
  try {
    return localStorage.getItem(CLAVE_NUMERO) ?? '';
  } catch {
    return '';
  }
}

export function guardarCuenta(clave: string): void {
  try {
    localStorage.setItem(CLAVE_NUMERO, clave);
  } catch {
    // Modo privado: la elección vale mientras la pantalla siga abierta.
  }
}
