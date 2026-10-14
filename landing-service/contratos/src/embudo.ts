import { z } from 'zod';

/*
 * Etapas del embudo: hasta dónde llega cada persona en la landing (KIT.md, «Etapas del embudo»).
 * Cada etapa es un nombre y lo que la dispara. Los disparadores son de los componentes del kit y de las
 * secciones (data-seccion), no de un diseño en particular: la landing puede cambiar y las etapas siguen.
 * Al Pixel van como evento personalizado "Etapa_<prefijo>_<Nombre>" (Etapa_Sistema_Alto_Vio_Precios).
 */

export const MAX_ETAPAS = 7;
/** Meta corta los nombres de eventos personalizados en 50 caracteres. */
export const MAX_NOMBRE_EVENTO = 50;

/**
 * - `entro`: abrió la landing, una variante o el cuestionario.
 * - `seccion:<id>`: vio la sección `data-seccion="<id>"` (estuvo un segundo en el centro de la pantalla).
 * - `bajo:25|50|75|100`: bajó ese porcentaje de la landing.
 * - `clic:registro|whatsapp|pago`: tocó el botón de registro (o una entrada que lleva al registro), de
 *   WhatsApp o de pago.
 * - `formulario`: escribió o eligió algo en el formulario.
 * - `paso:<n>`: terminó el paso n del cuestionario (1 a 99).
 * - `registro`: terminó el registro. `califico`: y calificó.
 */
const DISPARADOR = /^(entro|formulario|registro|califico|clic:(registro|whatsapp|pago)|bajo:(25|50|75|100)|seccion:[a-z0-9_-]+|paso:[1-9][0-9]?)$/;
export const Disparador = z.string().regex(DISPARADOR, 'Disparador de etapa no válido');

/** "Vio los precios" → "Vio_Los_Precios" (sin tildes, para el nombre del evento en Meta). */
export const claveEtapa = (nombre: string) => nombre.normalize('NFD').replace(/[\u0300-\u036f]/g, '')
  .replace(/[^A-Za-z0-9]+/g, ' ').trim().split(' ').filter(Boolean)
  .map(p => p[0]!.toUpperCase() + p.slice(1)).join('_');

export const EtapaEmbudo = z.object({
  nombre: z.string().trim().min(1).max(40).refine(n => claveEtapa(n).length > 0, 'El nombre necesita letras o números'),
  disparador: Disparador,
});

export const Embudo = z.array(EtapaEmbudo).max(MAX_ETAPAS, `Hasta ${MAX_ETAPAS} etapas`).superRefine((etapas, ctx) => {
  const claves = etapas.map(e => claveEtapa(e.nombre));
  if (new Set(claves).size !== claves.length) ctx.addIssue({ code: 'custom', message: 'Hay etapas con el mismo nombre' });
  const disparadores = etapas.map(e => e.disparador);
  if (new Set(disparadores).size !== disparadores.length) ctx.addIssue({ code: 'custom', message: 'Hay etapas con el mismo disparador' });
});

export type EtapaEmbudo = z.infer<typeof EtapaEmbudo>;
export type Embudo = z.infer<typeof Embudo>;

/** El de la marca si no se cambió: sirve para casi cualquier landing. */
export const EMBUDO_POR_DEFECTO: Embudo = [
  { nombre: 'Entró', disparador: 'entro' },
  { nombre: 'Vio ponentes', disparador: 'seccion:ponentes' },
  { nombre: 'Vio precios', disparador: 'seccion:planes' },
  { nombre: 'Empezó formulario', disparador: 'formulario' },
  { nombre: 'Se registró', disparador: 'registro' },
  { nombre: 'Tocó pagar', disparador: 'clic:pago' },
];

/** "Etapa_Sistema_Alto_Vio_Precios" (sin prefijo: "Etapa_Vio_Precios"). */
export const eventoDeEtapa = (prefijo: string | null, nombre: string) => ['Etapa', prefijo, claveEtapa(nombre)].filter(Boolean).join('_');

export interface EtapaResuelta extends EtapaEmbudo { orden: number; evento: string }

/** Las etapas de un evento (las suyas o las de la marca), en orden y con el nombre que va al Pixel. */
export function resolverEmbudo(propio: Embudo | null, deMarca: Embudo, prefijo: string | null): EtapaResuelta[] {
  return (propio ?? deMarca).map((e, i) => ({ ...e, orden: i + 1, evento: eventoDeEtapa(prefijo, e.nombre) }));
}

/** Las secciones del kit (brief.SECCIONES) como se dicen: «Ve los ponentes». Sin el WhatsApp flotante, que siempre se ve. */
export const NOMBRE_SECCION: Record<string, string> = {
  portada: 'la portada', problema: 'el problema', para_quien: 'para quién es', metodo: 'el método', ponentes: 'los ponentes',
  galeria: 'la galería', video: 'el video', cifras: 'las cifras', testimonios: 'los testimonios', planes: 'las entradas y precios',
  ubicacion: 'la ubicación', preguntas: 'las preguntas frecuentes', registro: 'el formulario', cuenta_regresiva: 'la cuenta regresiva',
};
const nombreSeccion = (id: string) => NOMBRE_SECCION[id] ?? `la sección «${id}»`;

/** Lo que dispara la etapa, para la gente: «Ve los ponentes», «Baja el 50 % de la página». */
export function etiquetaDisparador(d: string): string {
  const fijos: Record<string, string> = {
    entro: 'Entra a la página', formulario: 'Empieza a llenar el formulario', registro: 'Termina el registro',
    califico: 'Califica en el cuestionario', 'clic:registro': 'Toca un botón de registrarse', 'clic:whatsapp': 'Toca WhatsApp',
    'clic:pago': 'Toca pagar una entrada',
  };
  if (fijos[d]) return fijos[d];
  const m = /^(seccion|bajo|paso):(.+)$/.exec(d);
  if (m?.[1] === 'seccion') return `Ve ${nombreSeccion(m[2]!)}`;
  if (m?.[1] === 'bajo') return m[2] === '100' ? 'Llega al final de la página' : `Baja el ${m[2]} % de la página`;
  if (m?.[1] === 'paso') return `Termina el paso ${m[2]} del cuestionario`;
  return d;
}

/** Lo que tiene una landing para que sus etapas se disparen. */
export interface LandingParaEtapas {
  /** Los data-seccion de sus páginas. null = no se sabe (todavía no se armó): no se avisa por secciones. */
  secciones: string[] | null;
  /** Pasos del cuestionario; 0 = registro corto. */
  pasos: number;
  /** El cuestionario deja fuera a quien no califica. */
  filtro: boolean;
  /** Tiene entradas con link de pago. */
  conPago: boolean;
  /** Tiene un botón de WhatsApp. null = no se sabe. */
  whatsapp: boolean | null;
}

/** Por qué esta etapa no se va a disparar en esta landing, o null si se puede disparar. */
export function faltaParaDisparar(d: string, l: LandingParaEtapas): string | null {
  if (d.startsWith('seccion:')) return l.secciones && !l.secciones.includes(d.slice(8)) ? `la landing no tiene ${nombreSeccion(d.slice(8))}` : null;
  if (d === 'clic:pago' && !l.conPago) return 'el evento no tiene entradas con link de pago';
  if (d === 'clic:whatsapp' && l.whatsapp === false) return 'la landing no tiene botón de WhatsApp';
  if (d.startsWith('paso:')) {
    if (!l.pasos) return 'el registro es corto: no tiene pasos';
    if (Number(d.slice(5)) >= l.pasos) return `el cuestionario no tiene paso ${d.slice(5)} antes del último`;
  }
  return null;
}

export interface OpcionDisparador { valor: string; etiqueta: string; grupo: string }

/**
 * Lo que se puede elegir como disparador, en el orden del recorrido. Con la landing, sus secciones y los pasos de
 * su cuestionario; sin ella (la plantilla de la marca), todo lo del kit. Los botones van siempre: si la landing no
 * tiene alguno, lo dice faltaParaDisparar.
 */
export function disparadoresPosibles(l: LandingParaEtapas | null): OpcionDisparador[] {
  const secciones = (l?.secciones ?? Object.keys(NOMBRE_SECCION)).filter((s, i, a) => s !== 'whatsapp_flotante' && a.indexOf(s) === i);
  const pasos = l ? Math.max(0, l.pasos - 1) : 4;
  const lista: [string, string[]][] = [
    ['Entrar', ['entro']],
    ['Secciones que ve', secciones.map(s => `seccion:${s}`)],
    ['Cuánto baja', ['bajo:25', 'bajo:50', 'bajo:75', 'bajo:100']],
    ['Botones que toca', ['clic:registro', 'clic:whatsapp', 'clic:pago']],
    ['Registro', ['formulario', ...Array.from({ length: pasos }, (_, i) => `paso:${i + 1}`), 'registro', ...(!l || l.filtro ? ['califico'] : [])]],
  ];
  return lista.flatMap(([grupo, ds]) => ds.map(valor => ({ valor, etiqueta: etiquetaDisparador(valor), grupo })));
}
