import { Injectable, effect, inject, signal, untracked } from '@angular/core';
import {
  BandejaApi,
  ContenidoEnvio,
  EstadoAtencion,
  MensajeBandeja,
  SolicitudEnvio,
  falloDe,
  prepararEnvio,
} from '../../core/conversaciones/bandeja-api';
import { ConversacionAbierta } from './conversacion-abierta';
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
}

/**
 * Mandar mensajes desde el chat abierto (spec 052). Escribir basta: si el chat lo lleva el bot, espera a alguien o estaba
 * resuelto, se toma solo. Lo que se escribe se ve al instante y sale en orden, uno detrás de otro.
 *
 * Lo que exige el bot no cambió (spec 011): cada envío lleva la prueba de la toma, la revisión esperada y un `request_id` que
 * es también la `Idempotency-Key`.
 * - Si el bot lo RECHAZA porque la prueba era vieja (la persona acaba de escribir), no salió: se pide otra prueba y se rearma.
 * - Si se PIERDE la respuesta, no se sabe si salió: se para todo y «Verificar» consulta la MISMA solicitud. Nunca sale dos veces.
 * - Si no sale, el texto vuelve al cuadro, junto con lo que estaba en cola.
 */
@Injectable()
export class EnvioConversacion {
  private readonly bandeja = inject(BandejaApi);
  private readonly abierta = inject(ConversacionAbierta);

  readonly cola = signal<MensajeEnCola[]>([]);
  readonly error = signal<string | null>(null);
  /** La pausa entre intentos mientras sale un mensaje del bot. */
  pausaMs = 1_500;
  private chat: string | null = null;

  constructor() {
    effect(() => {
      const id = this.abierta.conversacion()?.conversation_id ?? null;
      const mensajes = this.abierta.mensajes();
      untracked(() => {
        if (id !== this.chat) {
          this.chat = id;
          this.cola.set([]);
          this.error.set(null);
        } else if (this.cola().length) {
          this.cola.update((c) => sinLosDelHilo(c, mensajes));
        }
      });
    });
  }

  /** Pone un mensaje en la cola y empieza a mandar. */
  async mandar(contenido: ContenidoEnvio, texto: string): Promise<void> {
    if (!this.abierta.conversacion() || this.abierta.envioIncierto()) return;
    this.error.set(null);
    const desde = this.abierta.mensajes().at(-1)?.sequence ?? 0;
    this.cola.update((c) => [...c, { contenido, texto, desde, estado: 'enviando' }]);
    await this.vaciar();
  }

  /** Vuelve a consultar el envío que quedó sin respuesta: la MISMA solicitud, la MISMA clave. Después sigue la cola. */
  async verificar(): Promise<void> {
    const solicitud = this.abierta.envioIncierto();
    const mensaje = this.cola().find((m) => m.estado === 'sin-confirmar');
    if (!solicitud || this.abierta.envioEnCurso()) return;
    this.abierta.envioEnCurso.set(true);
    this.error.set(null);
    let seguir: boolean;
    try {
      seguir = (await this.despachar(solicitud, mensaje)) === 'ok';
    } finally {
      this.abierta.envioEnCurso.set(false);
    }
    if (seguir) await this.vaciar();
  }

  private async vaciar(): Promise<void> {
    if (this.abierta.envioEnCurso() || this.abierta.envioIncierto()) return;
    this.abierta.envioEnCurso.set(true);
    try {
      for (let m = this.siguiente(); m; m = this.siguiente()) if (!(await this.enviar(m))) break;
    } finally {
      this.abierta.envioEnCurso.set(false);
    }
  }

  private siguiente(): MensajeEnCola | undefined {
    return this.cola().find((m) => m.estado === 'enviando');
  }

  private async enviar(m: MensajeEnCola): Promise<boolean> {
    try {
      for (let i = 0; i <= REARMES; i++) {
        const toma = await this.tomaParaEnviar();
        if (typeof toma === 'string') return this.devolver(toma);
        if (m.contenido.type === 'text' && !ventanaAbierta(toma.window_until ?? this.abierta.conversacion()?.window_until, Date.now())) {
          return this.devolver(textoDeFallo({ codigo: 'ventana_cerrada', message: '' }));
        }
        const solicitud = prepararEnvio(toma, m.contenido);
        if (!solicitud) return this.devolver(SIN_PERMISO);
        const r = await this.despachar(solicitud, m, i < REARMES);
        if (r !== 'rearmar') return r === 'ok';
      }
      return false;
    } catch (e) {
      // Falló la toma, antes de mandar nada: el texto vuelve al cuadro.
      return this.devolver(textoDeFallo(falloDe(e)));
    }
  }

  /** La toma con la que se envía, o por qué no se puede. Si hay un mensaje del bot saliendo, se espera a que termine. */
  private async tomaParaEnviar(): Promise<EstadoAtencion | string> {
    const actual = this.abierta.atencion();
    if (tomaVigente(this.abierta.conversacion()!, actual)) return actual!;
    for (let i = 0; i < ESPERAS; i++) {
      if (i > 0) {
        await new Promise((r) => setTimeout(r, this.pausaMs));
        await this.abierta.refrescar();
      }
      try {
        const nueva = await this.abierta.renovarToma();
        if (tomaVigente(this.abierta.conversacion()!, nueva)) return nueva;
        if (nueva.state !== 'PENDIENTE_HUMANO') return SIN_PERMISO;
      } catch (e) {
        if (falloDe(e).codigo !== 'despacho_pendiente') throw e;
      }
    }
    return 'El bot todavía está mandando un mensaje. Espera unos segundos y vuelve a enviarlo.';
  }

  /** Manda una solicitud ya armada: igual al enviar y al verificar. */
  private async despachar(solicitud: SolicitudEnvio, m: MensajeEnCola | undefined, puedeRearmar = false): Promise<'ok' | 'rearmar' | 'fallo'> {
    try {
      const r = await this.bandeja.enviar(solicitud);
      this.abierta.envioIncierto.set(null);
      // La revisión subió con este mensaje: la próxima vez se renueva la toma.
      this.abierta.atencion.set(null);
      if (r.execution === 'RECHAZADO') {
        this.devolver(`No salió: ${textoDeFallo({ codigo: r.reason ?? null, message: 'WhatsApp no aceptó el mensaje.' })}`);
      } else {
        this.marcar(m, 'aceptado');
      }
      this.abierta.cambio();
      await Promise.all([this.abierta.refrescar(), this.abierta.cargarHilo({ silencioso: true })]);
      return r.execution === 'RECHAZADO' ? 'fallo' : 'ok';
    } catch (e) {
      const f = falloDe(e);
      if (f.incierto) {
        this.abierta.envioIncierto.set(solicitud);
        this.marcar(m, 'sin-confirmar');
        this.error.set('Se cortó la conexión y no sabemos si salió. Pulsa «Verificar»: no se mandará dos veces.');
        return 'fallo';
      }
      this.abierta.envioIncierto.set(null);
      if (f.status === 409 || (f.codigo !== null && PRUEBA_VENCIDA.has(f.codigo))) {
        this.abierta.atencion.set(null);
        void this.abierta.cargarHilo({ silencioso: true });
        const fresca = await this.abierta.refrescar();
        if (puedeRearmar && f.codigo !== null && PRUEBA_VENCIDA.has(f.codigo) && fresca?.responsable !== 'OTRA_PERSONA') return 'rearmar';
      }
      this.devolver(textoDeFallo(f));
      return 'fallo';
    }
  }

  private marcar(m: MensajeEnCola | undefined, estado: MensajeEnCola['estado']): void {
    if (m) this.cola.update((c) => c.map((x) => (x === m ? Object.assign(x, { estado }) : x)));
  }

  /** No salió: lo escrito y lo que estaba en cola vuelven al cuadro, y se explica por qué. */
  private devolver(motivo: string): false {
    const textos = this.cola()
      .filter((m) => m.estado !== 'aceptado' && m.contenido.type === 'text')
      .map((m) => m.texto);
    this.cola.update((c) => c.filter((m) => m.estado === 'aceptado'));
    if (textos.length) this.abierta.escribir([...textos, this.abierta.borrador()].filter((t) => t.trim()).join('\n'));
    this.error.set(motivo);
    return false;
  }
}

const SIN_PERMISO = 'El bot no dio permiso para responder a esta conversación. Vuelve a intentarlo en un momento.';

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
