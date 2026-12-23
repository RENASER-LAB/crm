import { Injectable, effect, inject, untracked } from '@angular/core';
import {
  BandejaApi,
  ContenidoEnvio,
  EstadoAtencion,
  MensajeBandeja,
  SolicitudEnvio,
  falloDe,
  prepararEnvio,
} from '../../core/conversaciones/bandeja-api';
import { nuevoId } from '../../shared/id';
import { ConversacionAbierta } from './conversacion-abierta';
import { SesionChat, deLaSesion } from './sesion-chat';
import { cuerpoMensaje, textoDeFallo, tomaVigente, ventanaAbierta } from './presentacion';

/** Códigos tras los que la prueba de la toma ya no vale: se pide otra y se intenta de nuevo. */
const PRUEBA_VENCIDA = new Set([
  'revision_obsoleta', 'sujeto_no_acreditado', 'sin_autorizacion', 'autorizacion_caducada', 'autorizacion_obsoleta',
  'operador_no_responsable',
]);
/** Cuántas veces se rearma un envío que el bot RECHAZÓ por una prueba vieja. Uno perdido nunca se rearma. */
const REARMES = 2;
/** Cuánto se espera a que termine de salir un mensaje del bot: 8 veces 1,5 s. */
const ESPERAS = 8;

export interface MensajeEnCola {
  readonly contenido: ContenidoEnvio;
  /** Lo que se ve en la burbuja mientras el hilo no lo trae. */
  readonly texto: string;
  /** El último mensaje que se veía al mandarlo: el que llegue después con el mismo contenido es este. */
  readonly desde: number;
  estado: 'enviando' | 'sin-confirmar' | 'aceptado';
  /** Con qué clave sale la próxima vez que se arme. La tiene desde que se escribe. */
  clave: string;
  /** Lo último que se le pidió al bot con este mensaje, mientras no conteste. */
  solicitud?: SolicitudEnvio;
}

/**
 * Mandar mensajes desde el chat abierto (spec 052). Cada mensaje queda ligado al chat en que se escribió: si se pasa a otro, el envío
 * sigue por detrás y no toca lo que se ve. Escribir basta: si el chat lo lleva el bot, espera a alguien o estaba
 * resuelto, se toma solo. Lo que se escribe se ve al instante y sale en orden, uno detrás de otro.
 *
 * Lo que exige el bot no cambió (spec 011): cada envío lleva la prueba de la toma, la revisión esperada y un `request_id` que
 * es también la `Idempotency-Key`.
 * - Si el bot lo RECHAZA porque la prueba era vieja (la persona acaba de escribir), no salió: se pide otra prueba y se rearma.
 * - Si se PIERDE la respuesta, no se sabe si salió: se para ese chat y «Comprobar» consulta la MISMA solicitud. Nunca sale dos veces.
 * - Si no sale, el texto vuelve al cuadro, junto con lo que estaba en cola.
 * - Antes de cada pedido se anota en la pestaña: si la página se recarga, queda por comprobar y nunca se manda solo.
 */
@Injectable({ providedIn: 'root' })
export class EnvioConversacion {
  private readonly bandeja = inject(BandejaApi);
  private readonly abierta = inject(ConversacionAbierta);

  /** Lo que está saliendo del chat que se ve. */
  readonly cola = deLaSesion(this.abierta.sesion, (s) => s.cola);
  readonly error = deLaSesion(this.abierta.sesion, (s) => s.errorEnvio);
  /** La pausa entre intentos mientras sale un mensaje del bot. */
  pausaMs = 1_500;

  constructor() {
    // Lo que el hilo ya trae deja de estar «saliendo».
    effect(() => {
      const s = this.abierta.sesion();
      const mensajes = s.mensajes();
      untracked(() => s.cola().length && s.cola.update((c) => sinLosDelHilo(c, mensajes)));
    });
  }

  /** Pone un mensaje en la cola y empieza a mandar. */
  async mandar(contenido: ContenidoEnvio, texto: string): Promise<void> {
    const s = this.abierta.sesion();
    if (!s.id || s.envioIncierto()) return;
    s.errorEnvio.set(null);
    s.sinRed = false;
    const desde = s.mensajes().at(-1)?.sequence ?? 0;
    s.cola.update((c) => [...c, { contenido, texto, desde, estado: 'enviando', clave: nuevoId() }]);
    this.abierta.recordar(s);
    await this.vaciar(s);
  }

  /** Vuelve a consultar el envío que quedó sin respuesta: la MISMA solicitud, la MISMA clave. Después sigue la cola. */
  async verificar(): Promise<void> {
    const s = this.abierta.sesion();
    const solicitud = s.envioIncierto();
    const mensaje = s.cola().find((m) => m.estado === 'sin-confirmar');
    if (!solicitud || s.envioEnCurso()) return;
    if (solicitud === 'sin-armar') {
      // Nunca llegó a pedirse: comprobarlo es mandarlo, con la clave que ya tenía.
      s.envioIncierto.set(null);
      s.errorEnvio.set(null);
      marcar(s, mensaje, 'enviando');
      return this.vaciar(s);
    }
    // El aviso sigue a la vista, con «Comprobando…», hasta saber qué pasó.
    s.envioEnCurso.set(true);
    let seguir: boolean;
    try {
      seguir = (await this.despachar(s, solicitud, mensaje, 'comprobar')) === 'ok';
    } finally {
      s.envioEnCurso.set(false);
    }
    if (seguir) await this.vaciar(s);
    else this.abierta.terminar(s);
  }

  /** Se deja de esperar por ese mensaje: no se comprueba más. Lo que iba detrás, que no salió, vuelve al cuadro. */
  descartar(): void {
    const s = this.abierta.sesion();
    if (!s.envioIncierto() || s.envioEnCurso()) return;
    // Si nunca llegó a salir, su texto también vuelve al cuadro.
    if (s.envioIncierto() !== 'sin-armar') s.cola.update((c) => c.filter((m) => m.estado !== 'sin-confirmar'));
    s.envioIncierto.set(null);
    this.devolver(s, null);
  }

  private async vaciar(s: SesionChat): Promise<void> {
    if (s.envioEnCurso() || s.envioIncierto()) return;
    s.envioEnCurso.set(true);
    try {
      for (let m = siguiente(s); m; m = siguiente(s)) if (!(await this.enviar(s, m))) break;
    } finally {
      s.envioEnCurso.set(false);
      this.abierta.terminar(s);
    }
  }

  private async enviar(s: SesionChat, m: MensajeEnCola): Promise<boolean> {
    try {
      for (let i = 0; i <= REARMES; i++) {
        const toma = await this.tomaParaEnviar(s);
        if (typeof toma === 'string') return this.devolver(s, toma);
        if (m.contenido.type === 'text' && !ventanaAbierta(toma.window_until ?? s.conversacion()?.window_until, Date.now())) {
          return this.devolver(s, textoDeFallo({ codigo: 'ventana_cerrada', message: '' }));
        }
        const armada = prepararEnvio(toma, m.contenido);
        if (!armada) return this.devolver(s, SIN_PERMISO);
        const solicitud: SolicitudEnvio = Object.freeze({ ...armada, request_id: m.clave });
        const r = await this.despachar(s, solicitud, m, i < REARMES ? 'rearmar' : undefined);
        if (r !== 'rearmar') return r === 'ok';
        // Lo rechazado no salió: lo que sigue es otra solicitud.
        m.clave = nuevoId();
        m.solicitud = undefined;
        this.abierta.recordar(s);
      }
      return false;
    } catch (e) {
      // Falló la toma, antes de mandar nada: el texto vuelve al cuadro.
      const f = falloDe(e);
      s.sinRed = f.status === 0;
      return this.devolver(s, textoDeFallo(f));
    }
  }

  /** La toma con la que se envía, o por qué no se puede. Si hay un mensaje del bot saliendo, se espera a que termine. */
  private async tomaParaEnviar(s: SesionChat): Promise<EstadoAtencion | string> {
    const actual = s.atencion();
    if (tomaVigente(s.conversacion()!, actual)) return actual!;
    for (let i = 0; i < ESPERAS; i++) {
      if (i > 0) {
        await new Promise((r) => setTimeout(r, this.pausaMs));
        await this.abierta.refrescar(s);
      }
      try {
        const nueva = await this.abierta.renovarToma(s);
        if (tomaVigente(s.conversacion()!, nueva)) return nueva;
        if (nueva.state !== 'PENDIENTE_HUMANO') return SIN_PERMISO;
      } catch (e) {
        if (falloDe(e).codigo !== 'despacho_pendiente') throw e;
      }
    }
    return 'El bot todavía está mandando un mensaje. Espera unos segundos y vuelve a enviarlo.';
  }

  /** Manda una solicitud ya armada: igual al enviar y al verificar. `si`: qué se puede hacer cuando el bot la rechaza. */
  private async despachar(s: SesionChat, solicitud: SolicitudEnvio, m: MensajeEnCola | undefined, si?: 'rearmar' | 'comprobar'): Promise<'ok' | 'rearmar' | 'fallo'> {
    if (m) m.solicitud = solicitud;
    this.abierta.recordar(s);
    try {
      const r = await this.bandeja.enviar(solicitud);
      s.envioIncierto.set(null);
      s.errorEnvio.set(null);
      // La revisión subió con este mensaje: la próxima vez se renueva la toma.
      s.atencion.set(null);
      if (r.execution === 'RECHAZADO') {
        this.devolver(s, `No salió: ${textoDeFallo({ codigo: r.reason ?? null, message: 'WhatsApp no aceptó el mensaje.' })}`);
      } else {
        marcar(s, m, 'aceptado');
        this.abierta.recordar(s);
      }
      this.abierta.cambio();
      await Promise.all([this.abierta.refrescar(s), this.abierta.cargarHilo({ silencioso: true }, s)]);
      return r.execution === 'RECHAZADO' ? 'fallo' : 'ok';
    } catch (e) {
      const f = falloDe(e);
      if (f.incierto) {
        s.envioIncierto.set(solicitud);
        marcar(s, m, 'sin-confirmar');
        s.errorEnvio.set('Se cortó la conexión y no sabemos si llegó. Pulsa «Comprobar»: no se mandará dos veces.');
        return 'fallo';
      }
      s.envioIncierto.set(null);
      if (f.status === 409 || (f.codigo !== null && PRUEBA_VENCIDA.has(f.codigo))) {
        s.atencion.set(null);
        void this.abierta.cargarHilo({ silencioso: true }, s);
        const fresca = await this.abierta.refrescar(s);
        if (si === 'rearmar' && f.codigo !== null && PRUEBA_VENCIDA.has(f.codigo) && fresca?.responsable !== 'OTRA_PERSONA') return 'rearmar';
      }
      this.devolver(s, si === 'comprobar' && NO_LO_RECONOCE.has(f.status) ? sinRastro(solicitud) : textoDeFallo(f));
      return 'fallo';
    }
  }

  /** No salió: lo escrito y lo que estaba en cola vuelven al cuadro DE SU CHAT, y se explica por qué. */
  private devolver(s: SesionChat, motivo: string | null): false {
    if (s.olvidada) return false;
    const textos = s.cola()
      .filter((m) => m.estado !== 'aceptado' && m.contenido.type === 'text')
      .map((m) => m.texto);
    s.cola.update((c) => c.filter((m) => m.estado === 'aceptado'));
    const borrador = this.abierta.borradores()[s.id!] ?? '';
    if (textos.length) this.abierta.escribir([...textos, borrador].filter((t) => t.trim()).join('\n'), s.id);
    s.errorEnvio.set(motivo);
    this.abierta.recordar(s);
    return false;
  }
}

const siguiente = (s: SesionChat) => s.cola().find((m) => m.estado === 'enviando');

function marcar(s: SesionChat, m: MensajeEnCola | undefined, estado: MensajeEnCola['estado']): void {
  if (m) s.cola.update((c) => c.map((x) => (x === m ? Object.assign(x, { estado }) : x)));
}

const SIN_PERMISO = 'El bot no dio permiso para responder a esta conversación. Vuelve a intentarlo en un momento.';

/** Al comprobar, el bot contesta como si fuera un envío nuevo: ya no tiene guardada esa clave. */
const NO_LO_RECONOCE = new Set([404, 409, 410, 422]);
const sinRastro = (x: SolicitudEnvio) =>
  `El bot ya no reconoce ese envío y no podemos saber si llegó. Revisa los mensajes: si no está, ${x.content.type === 'text' ? 'tu texto sigue en el cuadro para mandarlo otra vez' : 'elige la plantilla otra vez'}.`;

const clave = (m: Pick<MensajeBandeja, 'content'>) => {
  const c = m.content as { type?: string; name?: string };
  return c.type === 'template' ? `plantilla:${c.name}` : cuerpoMensaje(m).trim();
};

/** La cola sin los aceptados que el hilo ya trae, cada mensaje del hilo contado una sola vez. */
function sinLosDelHilo(cola: MensajeEnCola[], mensajes: readonly MensajeBandeja[]): MensajeEnCola[] {
  const usados = new Set<string>();
  return cola.filter((m) => {
    if (m.estado !== 'aceptado') return true;
    const propia = clave({ content: m.contenido });
    const llego = mensajes.find((x) => x.direction === 'SALIENTE' && x.sequence > m.desde && !usados.has(x.message_id) && clave(x) === propia);
    if (llego) usados.add(llego.message_id);
    return !llego;
  });
}
