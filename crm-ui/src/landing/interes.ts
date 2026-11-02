/**
 * El interés mientras se escribe (specs/026): con nombre, celular válido y la casilla marcada, la landing le avisa al CRM
 * qué evento y hasta dónde llegó la persona (`PUT /api/interesados`), sin esperar a «Registrarme». Si desmarca la casilla,
 * retira todo lo suyo (`DELETE /api/interesados/{clave}`).
 *
 * Es lo que de verdad podría romper una landing, así que **nunca** lanza ni afecta al formulario: un error de red, de
 * almacenamiento o del pixel se traga. Vive aparte de `registro.ts`, que solo lo engancha.
 */

import type { Sesion } from './registro';

/** Lo que la landing sabe de la persona en este instante, ya leído del formulario. */
export interface LecturaActual {
  nombre: string;
  /** Normalizado a E.164; vacío si no escribió nada. */
  telefono: string;
  /** La etiqueta de la sesión elegida (`''` si no eligió). */
  sesion: string;
  casillaMarcada: boolean;
}

export interface ConfigInteres {
  /** Origen de la API. Vacío = mismo origen que la landing. */
  apiBase: string;
  consentimiento: { version: string; texto: string };
  sesiones: Record<string, Sesion>;
  /** Solo en el HTML final de una campaña. */
  campana?: { codigo: string; version: number };
}

/** Lo que toca el navegador, para poder probarlo sin él. */
export interface EntornoInteres {
  fetch: (url: string, init: RequestInit) => Promise<Response>;
  /** `sessionStorage` o algo con su forma. */
  almacen: Pick<Storage, 'getItem' | 'setItem' | 'removeItem'> | null;
  /** `window.fbq`, si el pixel está en la página. */
  pixel: ((accion: 'track', evento: string) => void) | undefined;
  programar: (accion: () => void, ms: number) => unknown;
  cancelar: (id: unknown) => void;
  busqueda: string;
}

/** Cuánto se espera, sin que siga escribiendo, antes de avisar. */
export const ESPERA_MS = 1500;
export const CLAVE_ALMACEN = 'renaser.interes.clave';

/** El cuerpo de `PUT /api/interesados` (contrato en `contracts/openapi-crm.yaml`). */
export function cuerpoInteres(
  config: Pick<ConfigInteres, 'consentimiento' | 'campana'>,
  lectura: LecturaActual,
  sesion: { fecha: string; eventoSlug: string } | null,
  eventoSlug: string,
  clave: string | null,
  busqueda: string,
): Record<string, unknown> {
  const parametros = new URLSearchParams(busqueda);
  const origen: Record<string, unknown> = {
    utm_source: parametros.get('utm_source') ?? 'landing',
    utm_campaign: parametros.get('utm_campaign'),
    utm_content: parametros.get('utm_content'),
    ctwa_clid: parametros.get('ctwa_clid'),
  };
  if (config.campana) origen['campana'] = config.campana.codigo;
  const cuerpo: Record<string, unknown> = {
    eventoSlug: sesion?.eventoSlug ?? eventoSlug,
    nombre: lectura.nombre,
    telefono: lectura.telefono,
    etapa: sesion ? 'DIA' : 'DATOS',
    consentimiento: {
      aceptado: true,
      textoVersion: config.consentimiento.version,
      textoAceptado: config.consentimiento.texto,
    },
    origen,
  };
  if (sesion) cuerpo['dia'] = sesion.fecha;
  if (clave) cuerpo['clave'] = clave;
  return cuerpo;
}

export class SeguimientoDeInteres {
  private temporizador: unknown = null;
  private clave: string | null = null;
  private leadAvisado = false;
  private detenido = false;
  /** Sube con cada cambio: una respuesta que llega tarde sabe si ya no vale. */
  private generacion = 0;

  constructor(
    private readonly config: ConfigInteres,
    private readonly leer: () => LecturaActual,
    private readonly telefonoValido: (e164: string) => boolean,
    private readonly entorno: EntornoInteres,
  ) {
    this.clave = this.recordada();
  }

  /** Se llama en cada cambio del formulario (escribir, marcar la casilla, elegir un día). */
  alCambiar(): void {
    if (this.detenido) return;
    this.generacion++;
    this.cancelarEspera();
    const lectura = this.leer();
    if (!lectura.casillaMarcada) {
      void this.retirar();
      return;
    }
    if (!this.completa(lectura)) return;
    this.temporizador = this.entorno.programar(() => void this.avisar(), ESPERA_MS);
  }

  /** Al pulsar «Registrarme»: el intake manda y esto se calla (el CRM ya la marca inscrita). */
  detener(): void {
    this.detenido = true;
    this.cancelarEspera();
  }

  /** El registro falló y el formulario sigue ahí: el seguimiento vuelve. */
  reanudar(): void {
    this.detenido = false;
  }

  private completa(l: LecturaActual): boolean {
    return l.nombre.trim().length >= 3 && this.telefonoValido(l.telefono);
  }

  private cancelarEspera(): void {
    if (this.temporizador !== null) this.entorno.cancelar(this.temporizador);
    this.temporizador = null;
  }

  private async avisar(): Promise<void> {
    this.temporizador = null;
    const lectura = this.leer();
    if (this.detenido || !lectura.casillaMarcada || !this.completa(lectura)) return;
    const generacion = this.generacion;
    try {
      const sesion = lectura.sesion ? (this.config.sesiones[lectura.sesion] ?? null) : null;
      const primera = Object.values(this.config.sesiones)[0];
      if (!sesion && !primera) return;
      const respuesta = await this.entorno.fetch(`${this.base()}/api/interesados`, {
        method: 'PUT',
        headers: { 'Content-Type': 'application/json' },
        body: JSON.stringify(
          cuerpoInteres(this.config, lectura, sesion, primera?.eventoSlug ?? '', this.clave, this.entorno.busqueda),
        ),
      });
      if (!respuesta.ok) return;
      const cuerpo = (await respuesta.json().catch(() => null)) as { clave?: string } | null;
      if (cuerpo?.clave) this.recordar(cuerpo.clave);
      this.avisarLead();
      // Desmarcó mientras la petición iba: lo que acaba de guardarse tiene que retirarse.
      if (generacion !== this.generacion && !this.leer().casillaMarcada) await this.retirar();
    } catch {
      // Un error de red no rompe el formulario ni el registro.
    }
  }

  private async retirar(): Promise<void> {
    const clave = this.clave;
    if (!clave) return;
    this.olvidar();
    try {
      await this.entorno.fetch(`${this.base()}/api/interesados/${encodeURIComponent(clave)}`, { method: 'DELETE' });
    } catch {
      // Sin red no hay nada que hacer: el CRM igual no escribe a quien no sigue vigente.
    }
  }

  /** `Lead` una sola vez por visita, y solo si el pixel está. */
  private avisarLead(): void {
    if (this.leadAvisado) return;
    this.leadAvisado = true;
    try {
      this.entorno.pixel?.('track', 'Lead');
    } catch {
      // El pixel de un tercero no puede romper nada.
    }
  }

  private base(): string {
    return this.config.apiBase.replace(/\/+$/, '');
  }

  private recordada(): string | null {
    try {
      return this.entorno.almacen?.getItem(CLAVE_ALMACEN) ?? null;
    } catch {
      return null;
    }
  }

  private recordar(clave: string): void {
    this.clave = clave;
    try {
      this.entorno.almacen?.setItem(CLAVE_ALMACEN, clave);
    } catch {
      // Navegación privada o almacenamiento bloqueado: se sigue en memoria.
    }
  }

  private olvidar(): void {
    this.clave = null;
    try {
      this.entorno.almacen?.removeItem(CLAVE_ALMACEN);
    } catch {
      // Igual que arriba.
    }
  }
}

/** El entorno real del navegador, leído al iniciar. */
export function entornoDelNavegador(): EntornoInteres {
  let almacen: Storage | null = null;
  try {
    almacen = window.sessionStorage;
  } catch {
    almacen = null;
  }
  return {
    fetch: (url, init) => window.fetch(url, init),
    almacen,
    // Se busca al usarlo: el pixel puede cargar después que este guion.
    pixel: (accion, evento) => (window as unknown as { fbq?: EntornoInteres['pixel'] }).fbq?.(accion, evento),
    programar: (accion, ms) => window.setTimeout(accion, ms),
    cancelar: (id) => window.clearTimeout(id as number),
    busqueda: window.location.search,
  };
}
