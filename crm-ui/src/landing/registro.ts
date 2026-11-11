/**
 * Conecta el formulario de la landing con `POST /api/intake` y enseña el QR de
 * la entrada sin salir de la página.
 *
 * Esto se compila a un fichero suelto (`npm run landing:guion` →
 * `public/landing/registro.js`) y se incrusta en el HTML de la landing
 * (`npm run landing`) y en el HTML final de cada campaña, que monta el CRM. No es parte de la aplicación de Angular: la landing vive
 * fuera, a veces en Systeme.io, y tiene que funcionar sola. Comparte con el CRM
 * lo único que no conviene duplicar —el generador de QR— importándolo de
 * `core/qr`, de modo que el código que ve el asistente en la landing y el que
 * ve en `/entrada` salen del mismo sitio.
 */

import { codificarPase } from '../app/core/qr/pase';
import { svgDe } from '../app/core/qr/qr-svg';

/** Una sesión del `<select>`: a qué día y a qué evento del CRM inscribe. */
export interface Sesion {
  /** Fecha del día, `YYYY-MM-DD`. */
  fecha: string;
  /** `slug` del evento en el CRM. Tiene que existir antes de abrir la landing. */
  eventoSlug: string;
}

export interface ConfigRegistro {
  /** Origen de la API. Vacío = mismo origen que la landing. */
  apiBase: string;
  /** Origen donde vive `/entrada`, para el enlace permanente a la entrada. */
  baseEntrada: string;
  /**
   * Etiqueta de cada sesión tal y como aparece en el `<select>` → su sesión.
   *
   * Cada día es un evento propio en el CRM, no cuatro días de uno solo: así la
   * consola, las métricas y la puerta hablan de una sola sesión. La contrapartida
   * es que el intake deduplica por (teléfono, evento), de modo que quien se
   * apunta a dos días queda como dos asistentes con el mismo número.
   */
  sesiones: Record<string, Sesion>;
  consentimiento: { version: string; texto: string };
  /** Prefijo que se añade a un teléfono escrito sin código de país. */
  prefijoPais: string;
  /** Enlace al grupo de WhatsApp. Opcional: se ofrece después de registrar. */
  grupoWhatsapp?: string;
  /**
   * Solo en el HTML final de una campaña: el código de la variante y el número de versión.
   * Viajan en `origen` para que el registro quede atribuido. Sin esto, el cuerpo del intake es
   * exactamente el de siempre (las landings ya publicadas no cambian).
   */
  campana?: { codigo: string; version: number };
  /**
   * `vista-previa`: la consola enseña la landing dentro de un iframe aislado. No se registra a
   * nadie: no hay `fetch` y se avisa de que el registro está desactivado. Por defecto, `final`.
   */
  modo?: 'final' | 'vista-previa';
  /**
   * Qué elemento del HTML de diseño es cada dato, como selectores de documento. Lo detecta el CRM
   * al revisar (`DetectorCampos`), así diseño no tiene que usar ids concretos. Sin esto (landings
   * aprobadas antes), los ids de siempre: `#fullname`, `#email`, `#phone`, `#session`.
   */
  formulario?: FormularioConfig;
  /**
   * El botón de la pantalla de éxito que abre el chat del bot con el mensaje ya escrito:
   * `«saludo» (slug-del-evento) (c:código)`. El `(slug)` hace que el bot entregue la entrada y
   * confirme; el `(c:…)` deja la campaña. Sin esto, no hay botón.
   */
  whatsapp?: { numero: string; saludo: string; etiqueta?: string };
}

export interface FormularioConfig {
  formulario: string | null;
  nombre: string | null;
  apellido: string | null;
  correo: string | null;
  telefono: string | null;
  /** `SELECT`: un `<select>`. `RADIO`: un grupo de radios con el mismo `name`. */
  sesion: { tipo: 'SELECT' | 'RADIO'; selector: string } | null;
  /** El botón que envía. Los demás (p. ej. «Siguiente» de un formulario por pasos) son de diseño. */
  envio: string | null;
}

/** Lo que se lee del formulario, ya limpio. */
export interface DatosFormulario {
  nombre: string;
  correo: string;
  telefono: string;
  sesion: string;
}

export const AVISO_VISTA_PREVIA = 'Vista previa: el registro está desactivado.';

/**
 * La marca de la inscripción de prueba (specs/033): el enlace «Abrir la página para probar» del CRM abre la
 * landing con `?renaser_prueba=<marca>`. Se guarda en `sessionStorage` con esta misma clave para que siga
 * valiendo si la persona navega dentro del sitio. `medicion.js` lee el mismo parámetro y la misma clave.
 */
export const PARAMETRO_PRUEBA = 'renaser_prueba';
/** Opaca, base64url, de 1 a 64 caracteres. Lo demás no es una marca nuestra y se ignora. */
const FORMA_MARCA = /^[A-Za-z0-9_-]{1,64}$/;

type Almacen = Pick<Storage, 'getItem' | 'setItem'>;

function sesionDelNavegador(): Almacen | null {
  try {
    return window.sessionStorage;
  } catch {
    return null;
  }
}

/**
 * La marca de prueba de esta visita: la de la URL (y entonces se guarda) o, si no viene, la guardada antes en la
 * pestaña. `null` si no hay ninguna válida: entonces la inscripción es normal.
 */
export function marcaDePrueba(busqueda: string, almacen: Almacen | null = sesionDelNavegador()): string | null {
  const enUrl = new URLSearchParams(busqueda).get(PARAMETRO_PRUEBA);
  if (enUrl && FORMA_MARCA.test(enUrl)) {
    try {
      almacen?.setItem(PARAMETRO_PRUEBA, enUrl);
    } catch {
      // Sin almacenamiento (modo privado estricto): vale para esta página.
    }
    return enUrl;
  }
  let guardada: string | null = null;
  try {
    guardada = almacen?.getItem(PARAMETRO_PRUEBA) ?? null;
  } catch {
    guardada = null;
  }
  return guardada && FORMA_MARCA.test(guardada) ? guardada : null;
}

interface RespuestaIntake {
  asistenteId?: string;
  estado?: string;
  diasInscritos?: string[];
  /** Añadido por el CRM para que la landing pueda pintar el QR al momento. */
  tickets?: Array<{ diaEventoId?: string; fecha?: string; token?: string }>;
}

const MENSAJES: Record<string, string> = {
  SESION_DESCONOCIDA: 'Esa sesión ya no está disponible. Elige otra fecha.',
  SIN_CONSENTIMIENTO: 'Necesitamos que marques la casilla de autorización para poder escribirte.',
  SUPRIMIDO: 'Este número pidió no recibir más mensajes. Escríbenos si quieres volver a activarlo.',
  REGISTRO_CERRADO: 'El registro para esta sesión ya cerró. Escríbenos y vemos si queda cupo.',
};

export function iniciarRegistro(config: ConfigRegistro): void {
  const vistaPrevia = config.modo === 'vista-previa';
  vigilarEnvios(vistaPrevia);

  const f = config.formulario;
  const formulario = f ? buscar<HTMLFormElement>(f.formulario) : document.querySelector<HTMLFormElement>('form');
  const nombre = f ? buscar<HTMLInputElement>(f.nombre) : campo('fullname');
  const apellido = f ? buscar<HTMLInputElement>(f.apellido) : null;
  const correo = f ? buscar<HTMLInputElement>(f.correo) : campo('email');
  const telefono = f ? buscar<HTMLInputElement>(f.telefono) : campo('phone');
  const botonEnvio = f ? buscar<HTMLElement>(f.envio) : null;
  const sesion = lectorDeSesion(config, f);

  if (!formulario || !nombre || !telefono || !sesion) {
    console.warn('[renaser] falta algún campo del formulario; el registro queda sin conectar');
    return;
  }

  const casilla = montarConsentimiento(formulario, config, botonEnvio);
  const aviso = montarAviso(formulario);
  if (vistaPrevia) mostrar(aviso, AVISO_VISTA_PREVIA, false);
  let enviando = false;
  // Se lee al cargar: así la marca de la URL queda guardada aunque la persona navegue antes de inscribirse.
  const prueba = vistaPrevia ? null : marcaDePrueba(location.search);
  // Las hojas de Google a las que el guion de diseño mandaba cada inscripción: siguen recibiendo su copia.
  // Menos la de prueba (specs/033): no escribe a nadie, tampoco a la hoja.
  const hojas = vistaPrevia || prueba ? null : hojasDelDiseno(guionesDeLaPagina());
  let copiaEnviada = false;

  const enviar = async (evento: Event): Promise<void> => {
    evento.preventDefault();
    if (enviando) return;

    const datos = {
      nombre: [nombre.value, apellido?.value ?? ''].join(' ').replace(/\s+/g, ' ').trim(),
      correo: correo?.value.trim() ?? '',
      telefono: normalizarTelefono(telefono.value, config.prefijoPais),
      sesion: sesion(),
    };

    if (vistaPrevia) {
      // En la consola no se registra a nadie: ni fetch, ni QR.
      mostrar(aviso, AVISO_VISTA_PREVIA, true);
      return;
    }

    const problema = validar(datos, casilla.checked);
    if (problema) {
      mostrar(aviso, problema, true);
      return;
    }
    // El teléfono se devuelve ya normalizado para que la persona vea con qué
    // número se la registró; si no es el suyo, lo corrige antes de reintentar.
    telefono.value = datos.telefono;

    // Una sola copia por visita, aunque el CRM falle y se reintente: la hoja era el respaldo y así se queda.
    if (hojas && !copiaEnviada) {
      copiaEnviada = true;
      copiarAHojas(hojas, datos, location.search);
    }

    enviando = true;
    const botones = bloquearBotones(formulario, true);
    mostrar(aviso, 'Registrando…', false);

    try {
      const respuesta = await registrar(config, datos, prueba);
      exito(formulario, config, datos, respuesta, prueba);
    } catch (error) {
      mostrar(aviso, textoDeError(error), true);
      botones();
      enviando = false;
    }
  };

  callarAlGuionDeDiseno(formulario, botonEnvio, (evento) => void enviar(evento));
}

/** Un selector que no encuentra nada (o que no es válido) cuenta como campo ausente. */
function buscar<T extends Element>(selector: string | null | undefined): T | null {
  if (!selector) return null;
  try {
    return document.querySelector<T>(selector);
  } catch {
    return null;
  }
}

/** El texto visible, como lo lee el CRM (jsoup): espacios juntos y sin bordes. */
function textoVisible(el: Element | null | undefined): string {
  return (el?.textContent ?? '').replace(/\s+/g, ' ').trim();
}

/**
 * Cómo leer la sesión elegida. La clave de `sesiones` es la etiqueta visible de la opción, la misma
 * que leyó el CRM al revisar: el texto de la `<option>` o el de la `<label>` del radio.
 */
function lectorDeSesion(config: ConfigRegistro, f?: FormularioConfig): (() => string) | null {
  const unica = Object.keys(config.sesiones);
  const s = f?.sesion;
  if (s?.tipo === 'RADIO') {
    const radios = [...document.querySelectorAll<HTMLInputElement>(s.selector)];
    if (!radios.length) return null;
    return () => {
      const elegido = radios.find((r) => r.checked);
      if (!elegido) return '';
      const etiqueta = (elegido.id && document.querySelector(`label[for="${CSS.escape(elegido.id)}"]`)) || elegido.closest('label');
      return textoVisible(etiqueta);
    };
  }
  const select = s ? buscar<HTMLSelectElement>(s.selector) : (document.getElementById('session') as HTMLSelectElement | null);
  if (select) {
    return () => (select.selectedIndex >= 0 && select.value !== '' ? textoVisible(select.options[select.selectedIndex]) : '');
  }
  // Sin selector de sesión vale si solo hay una: es la landing de una campaña atada a un día.
  return unica.length === 1 ? () => unica[0] : null;
}

/** Destinos de envío de los guiones de diseño: las hojas de Google (Apps Script). */
const ENVIOS_DE_DISENO = /script\.google(usercontent)?\.com/i;

/**
 * Los guiones de diseño suelen mandar el formulario a una hoja de Google (Apps Script) por su
 * cuenta. Su manejador queda callado (ver `callarAlGuionDeDiseno`) y, por si algo suyo se escapa,
 * sus envíos se cortan aquí: la copia a esas hojas la manda el registro (`copiarAHojas`), una sola
 * vez y con los datos ya limpios. En la vista previa de la consola se corta **todo** envío: probar
 * la landing no puede escribir en ningún lado.
 */
function vigilarEnvios(vistaPrevia: boolean): void {
  const ventana = window as unknown as { __renaserVigila?: boolean; __renaserFetch?: typeof fetch };
  if (ventana.__renaserVigila) return;
  ventana.__renaserVigila = true;

  const cortar = (url: string | URL | Request | undefined): boolean => {
    if (vistaPrevia) return true;
    const texto = typeof url === 'string' ? url : url instanceof URL ? url.href : (url?.url ?? '');
    return ENVIOS_DE_DISENO.test(texto);
  };

  const fetchOriginal = window.fetch?.bind(window);
  if (fetchOriginal) {
    // El de verdad, para la copia a las hojas, que no tiene que pasar por el corte.
    ventana.__renaserFetch = fetchOriginal;
    window.fetch = (entrada: RequestInfo | URL, init?: RequestInit) => {
      if (cortar(entrada as string | URL | Request)) {
        console.info('[renaser] envío del guion de diseño cortado:', String((entrada as Request).url ?? entrada));
        return Promise.resolve(new Response(null, { status: 204 }));
      }
      return fetchOriginal(entrada, init);
    };
  }
  const beacon = navigator.sendBeacon?.bind(navigator);
  if (beacon) navigator.sendBeacon = (url, datos) => (cortar(url) ? true : beacon(url, datos));
  const abrir = XMLHttpRequest.prototype.open;
  XMLHttpRequest.prototype.open = function (this: XMLHttpRequest, metodo: string, url: string | URL, ...resto: unknown[]) {
    if (cortar(url)) {
      // Se abre contra nada: el send posterior falla en silencio, que es lo que queremos.
      return (abrir as (...a: unknown[]) => void).call(this, metodo, 'about:blank');
    }
    return (abrir as (...a: unknown[]) => void).call(this, metodo, url, ...resto);
  } as typeof XMLHttpRequest.prototype.open;
}

/**
 * Deja sin efecto los manejadores del HTML de diseño, que al pulsar el botón
 * abren el grupo de WhatsApp sin guardar nada, y pone el envío propio en su
 * lugar.
 *
 * Se escucha en `document` y en **fase de captura**. La captura recorre los
 * ancestros antes de llegar al elemento al que apunta el evento, así que
 * `stopPropagation()` ahí impide que el evento baje hasta los oyentes de
 * diseño. Tienen que ser los de `document` y no los del propio formulario: el
 * `submit` apunta al formulario, y sobre el propio destino los oyentes corren
 * en orden de registro sin que capturar adelante a nadie — el de diseño se
 * registró primero y ya habría abierto el grupo. Con `document` por delante,
 * también queda cubierto el Enter en un campo de texto, que envía el
 * formulario sin pasar por ningún botón.
 *
 * La alternativa —clonar los nodos, que no copia oyentes— parecía más limpia y
 * resultó ser un error: en una de las landings el formulario y las tarjetas de
 * sesión llevan clases `reveal`, que arrancan en `opacity: 0` y solo se vuelven
 * visibles cuando un IntersectionObserver del guion de diseño les pone la clase
 * `visible`. El clon deja de estar observado y se quedaba invisible para
 * siempre. Interceptar no toca el DOM y no tiene ese problema.
 */
function callarAlGuionDeDiseno(
  formulario: HTMLFormElement,
  botonEnvio: HTMLElement | null,
  enviar: (evento: Event) => void,
): void {
  const tomar = (evento: Event): void => {
    evento.stopPropagation();
    evento.preventDefault();
    enviar(evento);
  };

  document.addEventListener('submit', (evento) => {
    if (evento.target !== formulario) return;
    // Formulario por pasos: el Enter de un paso intermedio (o el botón «Siguiente») es de diseño.
    // Solo registra el envío hecho con el botón final o con el botón final ya a la vista.
    const quien = (evento as SubmitEvent).submitter;
    if (botonEnvio && quien && quien !== botonEnvio) return;
    if (botonEnvio && !quien && !visible(botonEnvio)) return;
    tomar(evento);
  }, true);

  document.addEventListener('click', (evento) => {
    const destino = evento.target as Element | null;
    if (botonEnvio) {
      // Con el botón detectado, solo ese: «Siguiente», «Atrás» y los radios siguen siendo de diseño.
      if (destino && botonEnvio.contains(destino)) tomar(evento);
      return;
    }
    const boton = destino?.closest('button, .btn');
    // Sin detección (landing aprobada antes): los botones de este formulario, nunca uno de limpiar.
    if (boton && formulario.contains(boton) && !boton.matches('[type="reset"]')) {
      tomar(evento);
    }
  }, true);
}

function visible(el: HTMLElement): boolean {
  return !!(el.offsetWidth || el.offsetHeight || el.getClientRects().length);
}

// ----------------------------------------------------------------- copia a las hojas de diseño

/** Una hoja de Google (Apps Script) a la que el guion de diseño mandaba cada inscripción. */
const URL_DE_HOJA = /https:\/\/script\.google(?:usercontent)?\.com\/macros\/s\/[\w-]+\/exec/g;

/** Las hojas del guion de diseño y lo que les mandaba aparte de los datos de la persona. */
export interface HojasDeDiseno {
  urls: string[];
  /** El parámetro `hoja` (a qué pestaña escribe el Apps Script), si lo mandaba. */
  hoja: string | null;
  /** El texto fijo con el que empezaba `origen` (p. ej. «landing … · AQP sábado 24»), si lo mandaba. */
  origen: string | null;
}

/** El texto de los `<script>` en línea de la página: ahí está el guion de diseño. */
function guionesDeLaPagina(): string[] {
  return [...document.querySelectorAll('script:not([src])')].map((s) => s.textContent ?? '');
}

const fijo = (texto: string, campo: string): string | null =>
  new RegExp(`append\\(\\s*['"]${campo}['"]\\s*,\\s*['"]([^'"]*)['"]`).exec(texto)?.[1] ?? null;

/**
 * Lee del guion de diseño a qué hojas de Google mandaba cada inscripción (`null` si a ninguna). El
 * CRM no las reemplaza: la página final sigue llenándolas, además de registrar en el CRM.
 */
export function hojasDelDiseno(guiones: string[]): HojasDeDiseno | null {
  const urls = new Set<string>();
  let hoja: string | null = null;
  let origen: string | null = null;
  for (const texto of guiones) {
    const propias = texto.match(URL_DE_HOJA);
    if (!propias) continue;
    propias.forEach((u) => urls.add(u));
    hoja ??= fijo(texto, 'hoja');
    origen ??= fijo(texto, 'origen');
  }
  return urls.size ? { urls: [...urls], hoja, origen } : null;
}

/**
 * Los mismos campos que mandaba el guion de diseño de las landings (`rwHandler`): nombre y apellido
 * por separado y juntos, correo (como `email` y `correo`), teléfono en E.164, sesión, origen con las
 * UTM del anuncio y la pestaña de la hoja.
 */
export function cuerpoHoja(hojas: HojasDeDiseno, datos: DatosFormulario, busqueda: string): URLSearchParams {
  const parametros = new URLSearchParams(busqueda);
  const espacio = datos.nombre.indexOf(' ');
  const anuncio = [parametros.get('utm_campaign'), parametros.get('utm_content')].filter(Boolean).join(' | ');
  const destino = (parametros.get('destino') ?? '').toLowerCase();
  const cuerpo = new URLSearchParams();
  cuerpo.append('nombre', espacio > 0 ? datos.nombre.slice(0, espacio) : datos.nombre);
  cuerpo.append('apellido', espacio > 0 ? datos.nombre.slice(espacio + 1) : '');
  cuerpo.append('nombre_completo', datos.nombre);
  cuerpo.append('email', datos.correo);
  cuerpo.append('correo', datos.correo);
  cuerpo.append('telefono', datos.telefono);
  cuerpo.append('sesion', datos.sesion);
  cuerpo.append('origen', (hojas.origen ?? 'landing') + (anuncio ? ` | ${anuncio}` : '') + (destino ? ` | destino=${destino}` : ''));
  if (hojas.hoja) cuerpo.append('hoja', hojas.hoja);
  return cuerpo;
}

/** Como lo hacía el diseño: sin esperar respuesta (`no-cors`) y aunque la página cambie (`keepalive`). */
function copiarAHojas(hojas: HojasDeDiseno, datos: DatosFormulario, busqueda: string): void {
  const enviar = (window as unknown as { __renaserFetch?: typeof fetch }).__renaserFetch ?? window.fetch.bind(window);
  for (const url of hojas.urls) {
    try {
      enviar(url, { method: 'POST', mode: 'no-cors', body: cuerpoHoja(hojas, datos, busqueda), keepalive: true }).catch(() => {});
    } catch {
      // La copia a la hoja nunca frena el registro en el CRM.
    }
  }
}

// ----------------------------------------------------------------- envío

/**
 * El cuerpo de `POST /api/intake`. Es contrato (constitución VI): sin campaña tiene que salir
 * idéntico al de siempre, y con campaña solo se le añaden campos opcionales en `origen`. Con la
 * marca de prueba (specs/033) se añade `prueba` al final, y solo entonces.
 */
export function cuerpoIntake(
  config: Pick<ConfigRegistro, 'consentimiento' | 'campana'>,
  datos: DatosFormulario,
  sesion: Sesion,
  busqueda: string,
  prueba: string | null = null,
): Record<string, unknown> {
  const parametros = new URLSearchParams(busqueda);
  const origen: Record<string, unknown> = {
    utm_source: parametros.get('utm_source') ?? 'landing',
    ctwa_clid: parametros.get('ctwa_clid'),
  };
  if (config.campana) {
    origen['utm_campaign'] = parametros.get('utm_campaign');
    origen['utm_content'] = parametros.get('utm_content');
    origen['campana'] = config.campana.codigo;
    origen['campana_version'] = config.campana.version;
  }
  return {
    eventoSlug: sesion.eventoSlug,
    nombre: datos.nombre,
    telefono: datos.telefono,
    // Sin correo (es opcional) no se manda el campo: el CRM no guarda un correo vacío.
    email: datos.correo || undefined,
    dias: [sesion.fecha],
    consentimiento: {
      aceptado: true,
      textoVersion: config.consentimiento.version,
      textoAceptado: config.consentimiento.texto,
      canalOrigen: 'LANDING',
    },
    origen,
    // Sin marca no se manda el campo: el cuerpo de siempre, byte a byte.
    ...(prueba ? { prueba } : {}),
  };
}

async function registrar(config: ConfigRegistro, datos: DatosFormulario, prueba: string | null): Promise<RespuestaIntake> {
  const sesion = config.sesiones[datos.sesion];
  if (!sesion) throw new ErrorIntake(0, 'SESION_DESCONOCIDA');

  const respuesta = await fetch(`${config.apiBase.replace(/\/+$/, '')}/api/intake`, {
    method: 'POST',
    headers: { 'Content-Type': 'application/json' },
    body: JSON.stringify(cuerpoIntake(config, datos, sesion, location.search, prueba)),
  });

  if (!respuesta.ok) {
    // 422 trae el motivo en el cuerpo; el resto, nada aprovechable.
    const cuerpo = await respuesta.json().catch(() => null);
    throw new ErrorIntake(respuesta.status, cuerpo?.code);
  }
  return (await respuesta.json()) as RespuestaIntake;
}

class ErrorIntake extends Error {
  constructor(
    readonly estado: number,
    readonly codigo?: string,
  ) {
    super(`intake ${estado}`);
  }
}

function textoDeError(error: unknown): string {
  if (error instanceof ErrorIntake) {
    if (error.codigo && MENSAJES[error.codigo]) return MENSAJES[error.codigo];
    if (error.estado === 400) return 'Revisa los datos: algo no tiene el formato que esperábamos.';
    return 'No pudimos completar el registro. Inténtalo de nuevo en un momento.';
  }
  return 'No pudimos conectar. Revisa tu conexión e inténtalo otra vez.';
}

// ----------------------------------------------------------------- validación

/**
 * Normaliza a E.164, que es lo único que acepta el CRM.
 *
 * En Perú la gente escribe su móvil de seis maneras distintas: `999 888 777`,
 * `999-888-777`, `(51) 999888777`, `0051999888777`… Si esto no se limpia aquí,
 * el backend responde 400 y la persona no entiende por qué.
 */
export function normalizarTelefono(crudo: string, prefijoPais: string): string {
  const soloDigitos = crudo.replace(/\D/g, '');
  if (!soloDigitos) return '';

  const paisSinMas = prefijoPais.replace(/\D/g, '');

  // 00 delante es el prefijo internacional europeo; equivale a un "+".
  const sinCero = soloDigitos.startsWith('00') ? soloDigitos.slice(2) : soloDigitos;

  if (crudo.trim().startsWith('+')) return `+${sinCero}`;
  if (sinCero.startsWith(paisSinMas) && sinCero.length > paisSinMas.length) return `+${sinCero}`;
  return `+${paisSinMas}${sinCero.replace(/^0+/, '')}`;
}

/** E.164: un "+", un dígito distinto de cero y entre 8 y 15 dígitos en total. */
export function telefonoValido(e164: string): boolean {
  return /^\+[1-9]\d{7,14}$/.test(e164);
}

export function correoValido(correo: string): boolean {
  return /^[^\s@]+@[^\s@]+\.[^\s@]{2,}$/.test(correo);
}

export function validar(
  datos: { nombre: string; correo: string; telefono: string; sesion: string },
  consentimiento: boolean,
): string | null {
  if (datos.nombre.length < 3) return 'Escribe tu nombre y apellidos.';
  // El correo es opcional (el CRM no lo exige): solo se revisa si se escribió.
  if (datos.correo && !correoValido(datos.correo)) return 'Ese correo no parece válido. Revísalo.';
  if (!telefonoValido(datos.telefono)) {
    return 'Ese número no parece válido. Escríbelo con el código de país, por ejemplo +51 999 888 777.';
  }
  if (!datos.sesion) return 'Elige la sesión a la que quieres asistir.';
  if (!consentimiento) return 'Marca la casilla para que podamos enviarte tu entrada por WhatsApp.';
  return null;
}

// ----------------------------------------------------------------- pantalla de éxito

function exito(
  formulario: HTMLFormElement,
  config: ConfigRegistro,
  datos: { nombre: string; sesion: string; correo?: string },
  respuesta: RespuestaIntake,
  prueba: string | null = null,
): void {
  const token = respuesta.tickets?.find((t) => t.token)?.token;
  // Una prueba que el CRM aceptó (specs/033) no deja asistente: se dice así, sin prometer QR ni mensajes.
  const deprueba = !!prueba && !respuesta.asistenteId;
  const fecha = config.sesiones[datos.sesion]?.fecha;

  const panel = document.createElement('div');
  panel.className = 'renaser-listo';
  panel.setAttribute('role', 'status');
  panel.innerHTML = deprueba
    ? panelDePrueba()
    : token
      ? panelConEntrada(config, datos, token, fecha)
      : panelSinEntrada(datos, config);

  formulario.replaceWith(panel);
  // La medición (specs/025, /l/<código>/medicion.js) cuenta «Se registró» cuando el CRM confirma la inscripción.
  // Sin datos de la persona: solo que pasó.
  try {
    window.dispatchEvent(new CustomEvent('renaser:registro', { detail: { campana: config.campana?.codigo ?? null } }));
  } catch {
    // Un navegador sin CustomEvent: la inscripción ya quedó hecha igual.
  }
  // La barra fija de móvil llevaba al formulario, que acaba de desaparecer, y se
  // queda encima del QR justo cuando hay que capturarlo. Una vez registrado,
  // sobra.
  document.body.classList.add('renaser-registrado');
  panel.scrollIntoView({ behavior: 'smooth', block: 'center' });

}

function panelConEntrada(
  config: ConfigRegistro,
  datos: { nombre: string; sesion: string; correo?: string },
  token: string,
  fecha?: string,
): string {
  const enlace = `${config.baseEntrada.replace(/\/+$/, '')}/entrada#${codificarPase({
    token,
    nombre: datos.nombre,
    sesion: datos.sesion,
    ...(fecha ? { fecha } : {}),
  })}`;

  return `
    <p class="renaser-kicker">Registro confirmado</p>
    <h3>Esta es tu entrada, ${escapar(primerNombre(datos.nombre))}</h3>
    <div class="renaser-qr">${svgDe(token, { titulo: 'Código QR de tu entrada' })}</div>
    <p class="renaser-captura"><strong>Toma una captura de pantalla ahora.</strong>
      Así la tienes en la puerta aunque te quedes sin datos.</p>
    <p class="renaser-sesion">${escapar(datos.sesion)}</p>
    <div class="renaser-acciones">
      ${botonWhatsapp(config, datos.sesion)}
      ${config.grupoWhatsapp ? `<a class="renaser-boton renaser-grupo" href="${escapar(config.grupoWhatsapp)}" target="_blank" rel="noopener">Entrar al grupo de WhatsApp ↗</a>` : ''}
      <a class="renaser-boton renaser-secundario" href="${escapar(enlace)}">Abrir mi entrada</a>
    </div>
    ${avisoSiguiente(config)}
    ${datos.correo ? '<p class="renaser-nota">Tu entrada también te llega al correo que dejaste.</p>' : ''}`;
}

/**
 * Cuando el CRM todavía no devuelve el ticket en la respuesta del intake, el
 * registro sí quedó guardado: se dice eso y no se finge una entrada.
 */
/** La inscripción de prueba del paso 6: llegó al CRM, no se guardó a nadie ni se mandó nada. */
export function panelDePrueba(): string {
  return `
    <p class="renaser-kicker">Inscripción de prueba</p>
    <h3>La prueba llegó al CRM</h3>
    <p class="renaser-captura">No se guardó a nadie ni se mandó ningún mensaje. Vuelve al CRM para ver la comprobación.</p>`;
}

function panelSinEntrada(datos: { nombre: string; sesion: string }, config: ConfigRegistro): string {
  return `
    <p class="renaser-kicker">Registro confirmado</p>
    <h3>Ya estás dentro, ${escapar(primerNombre(datos.nombre))}</h3>
    <p class="renaser-captura">Te enviamos tu código QR al correo que dejaste.
      Guárdalo: es lo que te deja entrar.</p>
    ${config.whatsapp ? `<div class="renaser-acciones">${botonWhatsapp(config, datos.sesion)}</div>` : ''}
    ${config.grupoWhatsapp ? `<div class="renaser-acciones"><a class="renaser-boton renaser-grupo" href="${escapar(config.grupoWhatsapp)}" target="_blank" rel="noopener">Entrar al grupo de WhatsApp ↗</a></div>` : ''}
    ${avisoSiguiente(config)}`;
}

/** Qué hacer ahora, según lo que se ofrece: el grupo, el chat del bot o nada. */
function avisoSiguiente(config: ConfigRegistro): string {
  if (config.grupoWhatsapp) {
    return '<p class="renaser-aviso-grupo"><strong>Entra al grupo:</strong> ahí te decimos el lugar exacto y la hora de la sesión.</p>';
  }
  if (config.whatsapp?.numero) {
    return '<p class="renaser-aviso-grupo"><strong>Pídela también por WhatsApp:</strong> te la mandamos al chat y ahí te avisamos del lugar y la hora.</p>';
  }
  return '';
}

/** El chat del bot con el mensaje ya escrito, para recibir la entrada también por WhatsApp. */
export function enlaceWhatsapp(numero: string, texto: string): string {
  return `https://wa.me/${numero.replace(/\D/g, '')}?text=${encodeURIComponent(texto)}`;
}

/** «Hola, ya me registré, quiero mi entrada (renaser-riqueza-16) (c:7k2m9qxa)». */
export function mensajeAlBot(config: ConfigRegistro, sesion: string): string {
  const slug = config.sesiones[sesion]?.eventoSlug;
  return [config.whatsapp?.saludo ?? '', slug ? `(${slug})` : '', config.campana ? `(c:${config.campana.codigo})` : '']
    .filter(Boolean)
    .join(' ');
}

function botonWhatsapp(config: ConfigRegistro, sesion: string): string {
  const w = config.whatsapp;
  if (!w?.numero) return '';
  return `<a class="renaser-boton renaser-whatsapp" href="${escapar(enlaceWhatsapp(w.numero, mensajeAlBot(config, sesion)))}" target="_blank" rel="noopener">${escapar(w.etiqueta || 'Recibir mi entrada por WhatsApp')}</a>`;
}

// ----------------------------------------------------------------- piezas del formulario

/**
 * La casilla de consentimiento se monta desde aquí y no se deja en el HTML a
 * propósito: así no puede quedarse premarcada ni desaparecer en una reedición
 * de la landing. Sin ella el CRM responde 422 y la Ley 29733 no se cumple.
 */
function montarConsentimiento(
  formulario: HTMLFormElement,
  config: ConfigRegistro,
  botonEnvio: HTMLElement | null = null,
): HTMLInputElement {
  const existente = formulario.querySelector<HTMLInputElement>('#renaser-consentimiento');
  if (existente) return existente;

  const etiqueta = document.createElement('label');
  etiqueta.className = 'renaser-consentimiento';
  etiqueta.innerHTML =
    `<input type="checkbox" id="renaser-consentimiento">` +
    `<span>${escapar(config.consentimiento.texto)}</span>`;

  // Antes del bloque del botón final (en un formulario por pasos, la barra Atrás/Siguiente/Enviar
  // entera: meterla dentro rompería la fila). Sin botón detectado, antes del primer botón.
  let referencia: Element | null = botonEnvio ?? formulario.querySelector('button, .btn');
  while (referencia && referencia.parentElement && referencia.parentElement !== formulario) {
    referencia = referencia.parentElement;
  }
  formulario.insertBefore(etiqueta, referencia && referencia.parentElement === formulario ? referencia : null);
  return etiqueta.querySelector('input')!;
}

function montarAviso(formulario: HTMLFormElement): HTMLParagraphElement {
  const aviso = document.createElement('p');
  aviso.className = 'renaser-aviso';
  aviso.hidden = true;
  // aria-live para que un lector de pantalla anuncie el error sin mover el foco.
  aviso.setAttribute('aria-live', 'polite');
  formulario.appendChild(aviso);
  return aviso;
}

function mostrar(aviso: HTMLElement, texto: string, esError: boolean): void {
  aviso.textContent = texto;
  aviso.hidden = false;
  aviso.classList.toggle('malo', esError);
}

/** Desactiva los botones y devuelve la función que los vuelve a activar. */
function bloquearBotones(formulario: HTMLFormElement, bloquear: boolean): () => void {
  const botones = [...formulario.querySelectorAll<HTMLButtonElement>('button')];
  botones.forEach((b) => (b.disabled = bloquear));
  return () => botones.forEach((b) => (b.disabled = false));
}

function campo(id: string): HTMLInputElement | null {
  return document.getElementById(id) as HTMLInputElement | null;
}

function primerNombre(completo: string): string {
  return completo.trim().split(/\s+/)[0] ?? completo;
}

function escapar(texto: string): string {
  return texto
    .replace(/&/g, '&amp;')
    .replace(/</g, '&lt;')
    .replace(/>/g, '&gt;')
    .replace(/"/g, '&quot;');
}
