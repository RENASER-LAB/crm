/**
 * Conecta el HTML que pinta Registro.astro con el motor. Se carga como módulo en el navegador.
 */
import { crearMotor, ID_PRIVACIDAD, ID_TRAMPA, marcaDePrueba, type ConfigMotor, type Entorno, type Motor, type Rastreo } from './motor';
import type { Respuesta } from '@rn/contratos';

type Fbq = (...args: unknown[]) => void;
interface RnGlobal {
  evento?: (nombre: string, datos?: Record<string, unknown>, eventID?: string) => void;
  personalizado?: (nombre: string, datos?: Record<string, unknown>) => void;
  etapa?: (disparador: string) => void;
  utm?: () => Record<string, string>;
  fbp?: () => string | null;
  fbc?: () => string | null;
  fbclid?: () => string | null;
}
const win = () => window as unknown as { rn?: RnGlobal; fbq?: Fbq };

function almacen(tipo: 'sessionStorage' | 'localStorage') {
  try { const s = window[tipo]; const k = '__rn'; s.setItem(k, '1'); s.removeItem(k); return s; } catch { return null; }
}
function uuid(): string {
  const c: Crypto | undefined = globalThis.crypto;
  if (typeof c?.randomUUID === 'function') return c.randomUUID();
  const b = c ? c.getRandomValues(new Uint8Array(16)) : Uint8Array.from({ length: 16 }, () => Math.floor(Math.random() * 256));
  b[6] = (b[6] & 0x0f) | 0x40; b[8] = (b[8] & 0x3f) | 0x80;
  const h = [...b].map(x => x.toString(16).padStart(2, '0')).join('');
  return `${h.slice(0, 8)}-${h.slice(8, 12)}-${h.slice(12, 16)}-${h.slice(16, 20)}-${h.slice(20)}`;
}
const cookie = (n: string) => document.cookie.split('; ').find(c => c.startsWith(n + '='))?.split('=').slice(1).join('=') || null;

function rastreoNavegador(): Rastreo {
  const q = new URLSearchParams(location.search);
  // Se lee al cargar, para que la marca quede guardada aunque la persona navegue antes de inscribirse.
  const prueba = marcaDePrueba(location.search, almacen('sessionStorage'));
  return {
    prueba: () => prueba,
    utm() {
      const crudo = win().rn?.utm?.() ?? {};
      const out: Record<string, string> = {};
      for (const k of ['source', 'medium', 'campaign', 'content', 'term']) {
        const v = crudo[`utm_${k}`] ?? crudo[k] ?? q.get(`utm_${k}`);
        if (v) out[k] = String(v);
      }
      return out;
    },
    fbclid: () => win().rn?.fbclid?.() ?? q.get('fbclid'),
    fbp: () => win().rn?.fbp?.() ?? cookie('_fbp'),
    fbc: () => win().rn?.fbc?.() ?? cookie('_fbc'),
  };
}

export function entornoNavegador(cfg: ConfigMotor): Entorno {
  return {
    fetch: (u, i) => fetch(u, i),
    sesion: almacen('sessionStorage'),
    local: almacen('localStorage'),
    uuid,
    ahora: () => Date.now(),
    consola: console,
    rastreo: rastreoNavegador(),
    pixel: {
      estandar(nombre, datos, eventID) {
        const w = win();
        if (w.rn?.evento) w.rn.evento(nombre, datos, eventID);
        else w.fbq?.('track', nombre, datos, eventID ? { eventID } : undefined);
      },
      personalizado(nombre, datos) {
        if (!cfg.prefijo) return;
        const w = win();
        if (w.rn?.personalizado) w.rn.personalizado(nombre, datos);
        else w.fbq?.('trackCustom', `${cfg.prefijo}_${nombre}`, datos);
      },
      etapa(disparador) { win().rn?.etapa?.(disparador); },
    },
    navegar: u => location.assign(u),
  };
}

const TEXTO_BOTON = (cfg: ConfigMotor, ultimo: boolean) =>
  !ultimo ? 'Siguiente' : cfg.filtro ? 'Enviar mi solicitud' : cfg.cuestionario.pasos.length === 1 ? 'Reservar mi lugar' : 'Enviar';

export function montar(form: HTMLFormElement, envParcial: Partial<Entorno> = {}): Motor {
  const nodo = form.querySelector<HTMLScriptElement>('script[data-rn-config]');
  if (!nodo) throw new Error('Registro: falta la configuración');
  const cfg = JSON.parse(nodo.textContent || '{}') as ConfigMotor;
  // Vista previa (Seguimiento lo decide): se recorre todo, pero no se envía nada ni al registro ni al CRM.
  if ((window as unknown as { rn?: { vista?: () => boolean } }).rn?.vista?.()) { cfg.registroUrl = ''; cfg.crm = null; }
  const motor = crearMotor(cfg, { ...entornoNavegador(cfg), ...envParcial });
  const tipos = new Map(cfg.cuestionario.pasos.flatMap(p => p.preguntas).map(q => [q.id, q.tipo]));
  const pasosDom = [...form.querySelectorAll<HTMLFieldSetElement>('[data-rn-paso]')];
  const btnSig = form.querySelector<HTMLButtonElement>('[data-rn-siguiente]')!;
  const btnAtras = form.querySelector<HTMLButtonElement>('[data-rn-atras]');
  const anuncio = form.querySelector<HTMLElement>('[data-rn-anuncio]');
  const errorGeneral = form.querySelector<HTMLElement>('[data-rn-error-general]');
  form.dataset.rnMontado = '1';

  // Si la página ya tiene la barra en la cabecera, se oculta la del formulario.
  const internas = form.querySelectorAll<HTMLElement>('[data-rn-progreso-interno]');
  if ([...document.querySelectorAll('[data-rn-progreso]')].some(el => !form.contains(el))) internas.forEach(el => (el.hidden = true));

  const campos = (id: string) => [...form.querySelectorAll<HTMLInputElement | HTMLTextAreaElement | HTMLSelectElement>(`[name="${CSS.escape(id)}"]`)];

  function leer(id: string): Respuesta {
    const els = campos(id);
    const t = id === ID_PRIVACIDAD ? 'consentimiento' : tipos.get(id);
    if (t === 'opcion_multiple') return els.filter(e => (e as HTMLInputElement).checked).map(e => e.value);
    if (t === 'consentimiento') return (els[0] as HTMLInputElement)?.checked ?? false;
    if (els[0] instanceof HTMLInputElement && els[0].type === 'radio') return els.find(e => (e as HTMLInputElement).checked)?.value ?? '';
    return els[0]?.value ?? '';
  }

  function restaurar() {
    for (const [id, v] of Object.entries(motor.respuestas)) {
      for (const el of campos(id)) {
        if (el instanceof HTMLInputElement && (el.type === 'radio' || el.type === 'checkbox')) {
          el.checked = Array.isArray(v) ? v.includes(el.value) : el.type === 'checkbox' && tipos.get(id) !== 'opcion_multiple' ? v === true : v === el.value;
        } else el.value = String(v);
      }
    }
  }

  function limpiarError(id: string) {
    const p = form.querySelector<HTMLElement>(`[data-rn-error="${CSS.escape(id)}"]`);
    if (p) p.textContent = '';
    campos(id).forEach(e => e.removeAttribute('aria-invalid'));
  }
  function mostrarErrores(errores: Record<string, string>) {
    let primero: HTMLElement | null = null;
    for (const [id, msg] of Object.entries(errores)) {
      const p = form.querySelector<HTMLElement>(`[data-rn-error="${CSS.escape(id)}"]`);
      if (p) p.textContent = msg;
      const els = campos(id);
      els.forEach(e => e.setAttribute('aria-invalid', 'true'));
      primero ??= els[0] ?? null;
    }
    primero?.focus();
  }

  function mostrar(i: number, enfocar: boolean) {
    pasosDom.forEach((f, j) => (f.hidden = j !== i));
    const titulo = cfg.cuestionario.pasos[i].titulo;
    document.querySelectorAll('[data-rn-paso-texto]').forEach(el => (el.textContent = `Paso ${i + 1} de ${motor.total}`));
    document.querySelectorAll('[data-rn-paso-titulo]').forEach(el => (el.textContent = titulo));
    document.querySelectorAll<HTMLElement>('[data-rn-barra]').forEach(el => (el.style.width = `${((i + 1) / motor.total) * 100}%`));
    if (btnAtras) btnAtras.hidden = i === 0;
    btnSig.textContent = TEXTO_BOTON(cfg, i === motor.total - 1);
    if (errorGeneral) errorGeneral.hidden = true;
    if (enfocar) {
      if (anuncio) anuncio.textContent = `Paso ${i + 1} de ${motor.total}: ${titulo}`;
      pasosDom[i]?.querySelector<HTMLElement>('input:not([type=hidden]),textarea,select')?.focus();
      (form.closest('[data-kit="registro"]') ?? form).scrollIntoView?.({ block: 'start', behavior: 'smooth' });
    }
  }

  form.addEventListener('input', ev => {
    const el = ev.target as HTMLInputElement;
    if (!el.name) return;
    if (el.name === ID_TRAMPA) return motor.ponerTrampa(el.value);
    motor.poner(el.name, leer(el.name));
    limpiarError(el.name);
  });
  form.addEventListener('change', ev => {
    const el = ev.target as HTMLInputElement;
    if (!el.name || el.name === ID_TRAMPA) return;
    motor.poner(el.name, leer(el.name));
    limpiarError(el.name);
  });

  let ocupado = false;
  form.addEventListener('submit', async ev => {
    ev.preventDefault();
    if (ocupado) return;
    ocupado = true;
    btnSig.disabled = true;
    form.setAttribute('aria-busy', 'true');
    const textoAntes = btnSig.textContent;
    if (motor.esUltimo()) btnSig.textContent = 'Enviando…';
    try {
      const r = await motor.siguiente();
      if (r.tipo === 'errores') { btnSig.textContent = textoAntes; mostrarErrores(r.errores); }
      else if (r.tipo === 'paso') mostrar(r.paso, true);
      else if (r.tipo === 'pasado') {
        btnSig.textContent = textoAntes;
        if (errorGeneral) { errorGeneral.textContent = 'Este encuentro ya se realizó. Escríbenos y te avisamos de la próxima fecha.'; errorGeneral.hidden = false; }
      } else { btnSig.textContent = 'Listo'; return; } // se va a la página de gracias
    } finally {
      ocupado = false;
      form.removeAttribute('aria-busy');
      if (btnSig.textContent !== 'Listo') btnSig.disabled = false;
    }
  });
  btnAtras?.addEventListener('click', () => mostrar(motor.atras(), true));

  restaurar();
  mostrar(motor.paso, false);
  void motor.reintentarPendientes();
  return motor;
}

export function montarTodos() {
  document.querySelectorAll<HTMLFormElement>('form[data-rn-form]:not([data-rn-montado])').forEach(f => {
    try { montar(f); } catch (e) { console.warn('[registro] No se pudo iniciar el formulario.', e); }
  });
}
