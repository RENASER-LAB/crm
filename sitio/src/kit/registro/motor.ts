/**
 * Motor del registro: la lógica del formulario corto y del cuestionario por pasos.
 * No toca el DOM: todo lo del navegador entra por `Entorno`, así se prueba sin navegador.
 * El DOM lo conecta montar.ts.
 */
import { calificar, validarRespuesta, telefonoE164, EnvioRegistro, type Cuestionario, type Pregunta, type Respuesta, type Respuestas } from '@rn/contratos';

export interface SesionOpcion { id: string; etiqueta: string }

/** Lo que Registro.astro deja en <script type="application/json" data-rn-config>. */
export interface ConfigMotor {
  evento: string;
  pagina: string;
  campana: string;
  cuestionario: Cuestionario;
  /** registro.filtro del evento (en modo corto siempre false). */
  filtro: boolean;
  /** PUBLIC_REGISTRO_URL. Vacía = modo demo. */
  registroUrl: string;
  /** BASE_URL, termina en "/". */
  base: string;
  prefijo: string | null;
  sesiones: SesionOpcion[];
  /** Fin de la última sesión (ms). Después de eso no se acepta el envío. */
  finEvento: number;
  /** Agrega la casilla de política de privacidad al final del último paso. */
  privacidad: boolean;
}

export interface Rastreo { utm(): Record<string, string>; fbclid(): string | null; fbp(): string | null; fbc(): string | null }
export interface Pixel {
  estandar(nombre: string, datos: Record<string, unknown>, eventID?: string): void;
  /** Recibe el nombre sin prefijo ("Lead"); el prefijo lo agrega quien lo implementa. */
  personalizado(nombre: string, datos: Record<string, unknown>): void;
}
export interface Entorno {
  fetch: (url: string, init: RequestInit) => Promise<{ ok: boolean; status: number }>;
  sesion: Pick<Storage, 'getItem' | 'setItem' | 'removeItem'> | null;
  local: Pick<Storage, 'getItem' | 'setItem' | 'removeItem'> | null;
  uuid: () => string;
  ahora: () => number;
  consola: Pick<Console, 'info' | 'warn'>;
  rastreo: Rastreo;
  pixel: Pixel;
  navegar: (url: string) => void;
  /** Espera entre el primer intento y el reintento (ms). */
  esperaReintento?: number;
  timeoutMs?: number;
}

/** Id de la casilla de privacidad que agrega el motor. */
export const ID_PRIVACIDAD = 'acepta_privacidad';
/** Campo trampa: las personas no lo ven; los robots lo llenan. */
export const ID_TRAMPA = 'sitio_web';
export const CLAVE_PENDIENTES = 'rn-pendientes';
const MAX_PENDIENTES = 50;

export type Resultado =
  | { tipo: 'errores'; errores: Record<string, string> }
  | { tipo: 'paso'; paso: number }
  | { tipo: 'fin'; calificado: boolean; destino: string; envio: 'enviado' | 'pendiente' | 'demo' | 'ninguno' }
  | { tipo: 'pasado' };

interface Estado { registro_id: string; paso: number; respuestas: Respuestas; parcial: boolean }

export function crearMotor(cfg: ConfigMotor, env: Entorno) {
  const clave = `rn-registro:${cfg.evento}:${cfg.pagina}`;
  const pasos = cfg.cuestionario.pasos;
  let estado: Estado = leerEstado() ?? { registro_id: env.uuid(), paso: 0, respuestas: {}, parcial: false };
  if (estado.paso >= pasos.length) estado.paso = 0;
  let trampa = '';

  function leerEstado(): Estado | null {
    try { const v = env.sesion?.getItem(clave); return v ? (JSON.parse(v) as Estado) : null; } catch { return null; }
  }
  function guardar() { try { env.sesion?.setItem(clave, JSON.stringify(estado)); } catch { /* sin almacenamiento: sigue en memoria */ } }
  function limpiar() { try { env.sesion?.removeItem(clave); } catch { /* nada */ } }

  /** Preguntas visibles de un paso (la de sesión solo si hay más de una). */
  function preguntas(i: number): Pregunta[] {
    return pasos[i].preguntas.filter(q => q.tipo !== 'sesion' || cfg.sesiones.length > 1);
  }
  const esUltimo = (i = estado.paso) => i === pasos.length - 1;

  function valorSesion(): string | undefined {
    if (cfg.sesiones.length === 1) return cfg.sesiones[0].id;
    const q = pasos.flatMap(p => p.preguntas).find(x => x.tipo === 'sesion');
    return q ? (estado.respuestas[q.id] as string | undefined) : undefined;
  }

  function validar(i = estado.paso): Record<string, string> {
    const errores: Record<string, string> = {};
    for (const q of preguntas(i)) {
      const v = estado.respuestas[q.id];
      if (q.tipo === 'sesion') {
        if (!v || !cfg.sesiones.some(s => s.id === v)) errores[q.id] = 'Elige a qué fecha vienes.';
        continue;
      }
      if (q.tipo === 'consentimiento' && q.requerida && v !== true) { errores[q.id] = 'Necesitamos que marques esta casilla.'; continue; }
      if ((q.tipo === 'opcion_unica' || q.tipo === 'opcion_multiple') && v != null && v !== '') {
        const elegidas = ([] as string[]).concat(v as string | string[]);
        if (elegidas.some(e => !q.opciones?.some(o => o.texto === e))) { errores[q.id] = 'Elige una de las opciones.'; continue; }
      }
      const e = validarRespuesta(q, v);
      if (e) errores[q.id] = q.tipo === 'opcion_unica' && e === 'Este dato es obligatorio.' ? 'Elige una opción.' : e;
    }
    if (esUltimo(i) && cfg.privacidad && estado.respuestas[ID_PRIVACIDAD] !== true)
      errores[ID_PRIVACIDAD] = 'Para registrarte, acepta la política de privacidad.';
    return errores;
  }

  /** Respuestas tal como viajan: texto sin espacios de más y WhatsApp en formato 51XXXXXXXXX. */
  function respuestasLimpias(): Respuestas {
    const tipos = new Map(pasos.flatMap(p => p.preguntas).map(q => [q.id, q.tipo]));
    const out: Respuestas = {};
    for (const [k, v] of Object.entries(estado.respuestas)) {
      if (v == null || v === '' || (Array.isArray(v) && !v.length)) continue;
      if (!tipos.has(k) && k !== ID_PRIVACIDAD) continue;
      out[k] = typeof v === 'string' ? (tipos.get(k) === 'whatsapp' ? telefonoE164(v) : v.trim()) : v;
    }
    const s = valorSesion();
    const qs = pasos.flatMap(p => p.preguntas).find(x => x.tipo === 'sesion');
    if (s && qs) out[qs.id] = s;
    return out;
  }

  function cuerpo(completo: boolean, extra: { calificado: boolean | null; puntaje: number | null; event_ids: EnvioRegistro['event_ids'] }): EnvioRegistro {
    return EnvioRegistro.parse({
      registro_id: estado.registro_id,
      evento: cfg.evento,
      pagina: cfg.pagina,
      version_cuestionario: cfg.cuestionario.version,
      paso: estado.paso + 1,
      completo,
      calificado: extra.calificado,
      puntaje: extra.puntaje,
      respuestas: respuestasLimpias(),
      utm: env.rastreo.utm(),
      fbclid: env.rastreo.fbclid(),
      fbp: env.rastreo.fbp(),
      fbc: env.rastreo.fbc(),
      event_ids: extra.event_ids,
      enviado_en: new Date(env.ahora()).toISOString(),
    });
  }

  async function post(body: EnvioRegistro): Promise<boolean> {
    const ctrl = typeof AbortController !== 'undefined' ? new AbortController() : null;
    const t = ctrl ? setTimeout(() => ctrl.abort(), env.timeoutMs ?? 8000) : null;
    try {
      const r = await env.fetch(cfg.registroUrl, {
        method: 'POST', headers: { 'Content-Type': 'application/json' }, body: JSON.stringify(body),
        keepalive: true, signal: ctrl?.signal,
      });
      return r.ok;
    } catch { return false; } finally { if (t) clearTimeout(t); }
  }

  function guardarPendiente(body: EnvioRegistro) {
    try {
      const lista: EnvioRegistro[] = JSON.parse(env.local?.getItem(CLAVE_PENDIENTES) || '[]');
      const sinEste = lista.filter(x => !(x.registro_id === body.registro_id && x.completo === body.completo));
      env.local?.setItem(CLAVE_PENDIENTES, JSON.stringify([...sinEste, body].slice(-MAX_PENDIENTES)));
    } catch { /* sin almacenamiento: se pierde solo este envío */ }
  }

  /** Manda el cuerpo; si falla, reintenta una vez y lo deja en pendientes. */
  async function enviar(body: EnvioRegistro): Promise<'enviado' | 'pendiente' | 'demo'> {
    if (!cfg.registroUrl) { env.consola.info('[registro] Modo demo: no hay PUBLIC_REGISTRO_URL, no se envía nada.', body); return 'demo'; }
    if (await post(body)) return 'enviado';
    await new Promise(r => setTimeout(r, env.esperaReintento ?? 1200));
    if (await post(body)) return 'enviado';
    guardarPendiente(body);
    env.consola.warn('[registro] No se pudo enviar; quedó guardado para reintentar en la próxima visita.');
    return 'pendiente';
  }

  /** Reintenta los envíos que quedaron pendientes en visitas anteriores. */
  async function reintentarPendientes(): Promise<number> {
    if (!cfg.registroUrl) return 0;
    let lista: EnvioRegistro[] = [];
    try { lista = JSON.parse(env.local?.getItem(CLAVE_PENDIENTES) || '[]'); } catch { return 0; }
    if (!lista.length) return 0;
    const quedan: EnvioRegistro[] = [];
    for (const b of lista) if (!(await post(b))) quedan.push(b);
    try { quedan.length ? env.local?.setItem(CLAVE_PENDIENTES, JSON.stringify(quedan)) : env.local?.removeItem(CLAVE_PENDIENTES); } catch { /* nada */ }
    return lista.length - quedan.length;
  }

  function emitirPixel(calificado: boolean, ids: EnvioRegistro['event_ids']) {
    const datos = { content_name: cfg.campana, content_category: 'evento' };
    try {
      if (calificado) {
        env.pixel.estandar('Lead', datos, ids.lead);
        env.pixel.estandar('CompleteRegistration', datos, ids.complete_registration);
        env.pixel.personalizado('Lead', datos);
      } else {
        env.pixel.personalizado('No_Calificado', datos);
      }
    } catch (e) { env.consola.warn('[registro] El Pixel falló, el registro sigue.', e); }
  }

  return {
    get paso() { return estado.paso; },
    get total() { return pasos.length; },
    get respuestas() { return estado.respuestas as Readonly<Respuestas>; },
    get registroId() { return estado.registro_id; },
    esUltimo: () => esUltimo(),
    preguntas,
    validar,
    reintentarPendientes,

    poner(id: string, v: Respuesta) { estado.respuestas = { ...estado.respuestas, [id]: v }; guardar(); },
    ponerTrampa(v: string) { trampa = v; },

    atras(): number { if (estado.paso > 0) { estado.paso--; guardar(); } return estado.paso; },

    async siguiente(): Promise<Resultado> {
      if (cfg.finEvento < env.ahora()) return { tipo: 'pasado' };
      const errores = validar();
      if (Object.keys(errores).length) return { tipo: 'errores', errores };

      if (!esUltimo()) {
        // Paso 1 terminado: se manda lo que hay, para poder escribirle a quien no termina.
        if (estado.paso === 0 && !estado.parcial && !trampa) {
          estado.parcial = true;
          guardar();
          await enviar(cuerpo(false, { calificado: null, puntaje: null, event_ids: {} }));
        }
        estado.paso++;
        guardar();
        return { tipo: 'paso', paso: estado.paso };
      }

      const gracias = `${cfg.base}gracias/`;
      if (trampa) { limpiar(); env.navegar(gracias); return { tipo: 'fin', calificado: true, destino: gracias, envio: 'ninguno' }; }

      const cal = calificar(cfg.cuestionario, respuestasLimpias(), cfg.filtro);
      const ids = cal.calificado ? { lead: env.uuid(), complete_registration: env.uuid() } : {};
      const envio = await enviar(cuerpo(true, { calificado: cal.calificado, puntaje: cal.puntaje, event_ids: ids }));
      emitirPixel(cal.calificado, ids);
      limpiar();
      const destino = cal.calificado ? gracias : `${gracias}?r=nc`;
      env.navegar(destino);
      return { tipo: 'fin', calificado: cal.calificado, destino, envio };
    },
  };
}

export type Motor = ReturnType<typeof crearMotor>;
