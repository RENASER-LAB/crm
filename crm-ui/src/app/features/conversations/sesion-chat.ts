import { Signal, WritableSignal, computed, signal } from '@angular/core';
import type {
  AccionAtencion, ConversacionBandejaApi, EstadoAtencion, IntentoAtencion, MensajeBandeja, SolicitudEnvio,
} from '../../core/conversaciones/bandeja-api';
import type { ArchivoEnCamino } from './archivos/en-camino';
import type { MensajeEnCola } from './envio';

/** Cómo va lo que se mandó a un chat, para su fila de la lista. */
export type EstadoDeEnvio = 'enviando' | 'sin-confirmar' | 'no-salio';

/**
 * Todo lo de UN chat mientras se usa: su hilo, su permiso para escribir, lo que está saliendo y lo que falta confirmar.
 *
 * Cada envío trabaja sobre la sesión del chat en que se escribió, no sobre «el chat abierto»: por eso se puede pasar a otro sin
 * esperar y nada de lo escrito a una persona puede terminar en el chat de otra.
 */
export class SesionChat {
  readonly conversacion: WritableSignal<ConversacionBandejaApi | null>;
  readonly atencion = signal<EstadoAtencion | null>(null);
  readonly mensajes = signal<MensajeBandeja[]>([]);
  readonly cursorAnteriores = signal<string | null>(null);
  readonly cargandoHilo = signal(false);
  readonly cargandoAnteriores = signal(false);
  readonly errorHilo = signal<string | null>(null);
  readonly accionEnCurso = signal<AccionAtencion | null>(null);
  readonly envioEnCurso = signal(false);
  readonly tomaIncierta = signal<IntentoAtencion | null>(null);
  /** `sin-armar`: la página se recargó antes de que el mensaje llegara a salir. */
  readonly envioIncierto = signal<SolicitudEnvio | 'sin-armar' | null>(null);
  readonly aviso = signal<string | null>(null);
  /** El aviso es de «Que siga el bot»: se puede deshacer. */
  readonly devuelto = signal(false);
  /** Antes de pasárselo al bot, esperaba a una persona. A eso la API no deja volver. */
  readonly esperaba = signal(false);
  readonly error = signal<string | null>(null);
  /** Lo que se mandó y el hilo todavía no trae. */
  readonly cola = signal<MensajeEnCola[]>([]);
  /** Los archivos que se mandaron y el hilo todavía no trae (spec 053). */
  readonly archivos = signal<readonly ArchivoEnCamino[]>([]);
  readonly errorEnvio = signal<string | null>(null);
  /** El error es solo de la conexión: al volver ya no dice nada. */
  sinRed = false;
  /** Se cerró la sesión con algo saliendo: lo que pase después ya no se anota. */
  olvidada = false;
  /** La última vez que se pidió su hilo entero: solo esa dice si se sigue cargando. */
  turnoHilo = 0;

  /** WhatsApp ya dijo que pasaron las 24 horas de esa ventana, aunque el reloj de aquí crea que le queda algo. */
  private readonly vencio = signal(0);
  private readonly cierra = computed(() => Math.max(0, ...[this.atencion()?.window_until, this.conversacion()?.window_until].map((t) => Date.parse(t ?? '') || 0)));
  /** Hasta cuándo se le puede escribir libremente: la única fuente para toda la pantalla. Nulo si nunca escribió. */
  readonly ventanaHasta = computed(() => {
    const cierra = this.cierra();
    return cierra ? new Date(cierra > this.vencio() ? cierra : 0).toISOString() : null;
  });

  readonly enCurso = computed(() => this.accionEnCurso() !== null || this.envioEnCurso());
  readonly incierta = computed(() => this.tomaIncierta() !== null || this.envioIncierto() !== null);
  readonly ocupada = computed(() => this.enCurso() || this.incierta());
  /** Hay archivos subiendo. No ocupa el chat: mientras tanto se puede escribir. */
  readonly subiendo = computed(() => this.archivos().some((a) => a.estado === 'espera' || a.estado === 'subiendo'));
  /** Un archivo que no salió se queda en el chat hasta que se reintente o se quite. */
  readonly sinSalir = computed(() => this.archivos().some((a) => a.estado === 'fallo'));
  /** Hay algo que contar de este chat aunque se esté mirando otro. */
  readonly pendiente = computed(() => this.ocupada() || this.subiendo() || this.sinSalir() || !!this.errorEnvio() || !!this.error());

  readonly envio = computed<EstadoDeEnvio | null>(() => {
    if (this.envioIncierto()) return 'sin-confirmar';
    if (this.subiendo() || this.cola().some((m) => m.estado === 'enviando')) return 'enviando';
    return this.errorEnvio() || this.sinSalir() ? 'no-salio' : null;
  });

  constructor(conversacion: ConversacionBandejaApi | null) {
    this.conversacion = signal(conversacion);
  }

  /** Hasta que la persona vuelva a escribir, que abre otra ventana. */
  venceVentana(): void {
    this.vencio.set(this.cierra());
  }

  get id(): string | null {
    return this.conversacion()?.conversation_id ?? null;
  }
}

/** La señal `de` de la sesión que se está viendo, como si fuera una sola: se lee y se escribe igual. */
export function deLaSesion<T>(sesion: Signal<SesionChat>, de: (s: SesionChat) => WritableSignal<T>): WritableSignal<T> {
  const lectura = computed(() => de(sesion())());
  return Object.assign(lectura, {
    set: (v: T) => de(sesion()).set(v),
    update: (f: (v: T) => T) => de(sesion()).update(f),
    asReadonly: () => lectura,
  }) as unknown as WritableSignal<T>;
}
