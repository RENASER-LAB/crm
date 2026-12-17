import { Injectable, computed, inject, signal } from '@angular/core';
import { AtencionPendiente } from '../../core/conversaciones/atencion-pendiente';
import {
  AccionAtencion,
  BandejaApi,
  ConversacionBandejaApi,
  EstadoAtencion,
  IntentoAtencion,
  MensajeBandeja,
  SolicitudEnvio,
  falloDe,
  prepararAtencion,
} from '../../core/conversaciones/bandeja-api';
import { guardarBorrador, leerBorradores } from './borradores';
import { textoDeFallo } from './presentacion';

/** Lo que se dice al terminar. Pasar al bot o al equipo ya se ve en el interruptor. */
const HECHO: Partial<Record<AccionAtencion, string>> = { CERRAR: 'Quedó resuelta. Si vuelve a escribir, aparecerá otra vez.' };

/**
 * El chat abierto: lo que comparten la lista, la cabecera (`cabecera-chat.ts`), el envío (`envio.ts`) y el cuadro para
 * escribir (`responder.ts`).
 *
 * Uno por pantalla (lo provee `bandeja.ts`). Guarda el resumen de la conversación (estado y revisión del bot), la última toma
 * con su prueba, el hilo y el borrador, y las dos cosas que impiden cambiar de chat: una acción en curso y una «incierta» (se
 * perdió la respuesta y hay que «Verificar» con la misma clave). Es la regla de siempre, para no perder de vista un envío que
 * quizá salió.
 */
@Injectable()
export class ConversacionAbierta {
  private readonly bandeja = inject(BandejaApi);
  private readonly pendientes = inject(AtencionPendiente);

  readonly conversacion = signal<ConversacionBandejaApi | null>(null);
  /** La última toma con su prueba (sujeto y autorización). Vale mientras la revisión no cambie. */
  readonly atencion = signal<EstadoAtencion | null>(null);
  readonly mensajes = signal<MensajeBandeja[]>([]);
  readonly cursorAnteriores = signal<string | null>(null);
  readonly cargandoHilo = signal(false);
  readonly cargandoAnteriores = signal(false);
  readonly errorHilo = signal<string | null>(null);

  /** Lo que se dejó a medio escribir en cada chat. */
  readonly borradores = signal<Record<string, string>>(leerBorradores());
  /** Lo que se está escribiendo en este. */
  readonly borrador = computed(() => this.borradores()[this.conversacion()?.conversation_id ?? ''] ?? '');

  readonly accionEnCurso = signal<AccionAtencion | null>(null);
  readonly envioEnCurso = signal(false);
  /** Toma, devolución o cierre cuya respuesta se perdió: se verifica con este mismo intento. */
  readonly tomaIncierta = signal<IntentoAtencion | null>(null);
  /** Respuesta cuyo resultado se perdió: se verifica con esta misma solicitud. */
  readonly envioIncierto = signal<SolicitudEnvio | null>(null);

  /** Lo que pasó con la última acción. */
  readonly aviso = signal<string | null>(null);
  readonly error = signal<string | null>(null);
  /** Sube con cada cambio hecho desde aquí: la lista lo mira para recargarse enseguida. */
  readonly cambios = signal(0);

  readonly enCurso = computed(() => this.accionEnCurso() !== null || this.envioEnCurso());
  readonly incierta = computed(() => this.tomaIncierta() !== null || this.envioIncierto() !== null);
  /** No se puede cambiar de chat ni lanzar otra acción. */
  readonly ocupada = computed(() => this.enCurso() || this.incierta());

  /** Abre otro chat. `false` si hay algo en curso o incierto: primero hay que resolverlo. */
  abrir(c: ConversacionBandejaApi): boolean {
    if (this.conversacion()?.conversation_id === c.conversation_id) {
      if (!this.ocupada()) this.actualizar(c);
      return true;
    }
    if (!this.vaciar()) return false;
    this.conversacion.set(c);
    void this.cargarHilo({ reemplazar: true });
    return true;
  }

  cerrar(): boolean {
    return this.vaciar();
  }

  private vaciar(): boolean {
    if (this.ocupada()) return false;
    this.conversacion.set(null);
    this.atencion.set(null);
    this.mensajes.set([]);
    this.cursorAnteriores.set(null);
    this.errorHilo.set(null);
    this.aviso.set(null);
    this.error.set(null);
    return true;
  }

  escribir(texto: string): void {
    const id = this.conversacion()?.conversation_id;
    if (id) this.borradores.set(guardarBorrador(this.borradores(), id, texto));
  }

  /** El resumen nuevo que trajo la lista (o la búsqueda) para el chat abierto. */
  actualizar(c: ConversacionBandejaApi): void {
    const actual = this.conversacion();
    if (!actual || actual.conversation_id !== c.conversation_id) return;
    this.conversacion.set({ ...actual, ...c });
  }

  /** Lo que devolvió tomar, devolver o resolver. */
  aplicar(estado: EstadoAtencion): void {
    const actual = this.conversacion();
    if (!actual || actual.conversation_id !== estado.conversation_id) return;
    this.conversacion.set({
      ...actual,
      state: estado.state,
      revision: estado.revision,
      operador_id: estado.operador_id ?? null,
      window_until: estado.window_until ?? actual.window_until ?? null,
      pending: estado.state === 'PENDIENTE_HUMANO',
      responsable: estado.state === 'AUTOMATICA' ? null : 'CONSOLA',
      // «Devolver al bot» deja de esperar al celular (spec 025).
      ...(estado.state === 'AUTOMATICA' ? { celular_hasta: null } : {}),
    });
    this.atencion.set(estado.state === 'TOMADA' ? estado : null);
    this.cambio();
  }

  /** Avisa a la lista de que algo cambió (un envío, por ejemplo). */
  cambio(): void {
    this.cambios.update((n) => n + 1);
  }

  /**
   * Trae el hilo. Sin opciones, los más recientes, mezclados con lo que ya hay. Con `anteriores`, la página de antes.
   * Devuelve cuántos mensajes nuevos llegaron al final, para el aviso «2 mensajes nuevos».
   */
  async cargarHilo(opciones: { anteriores?: boolean; reemplazar?: boolean; silencioso?: boolean } = {}): Promise<number> {
    const c = this.conversacion();
    if (!c) return 0;
    const cursor = opciones.anteriores ? this.cursorAnteriores() : null;
    if (opciones.anteriores && !cursor) return 0;
    const cargando = opciones.anteriores ? this.cargandoAnteriores : this.cargandoHilo;
    if (!opciones.silencioso) cargando.set(true);
    try {
      const pagina = await this.bandeja.mensajes(c.conversation_id, cursor);
      if (!pagina || this.conversacion()?.conversation_id !== c.conversation_id) return 0;
      const previos = opciones.reemplazar ? [] : this.mensajes();
      const ultima = previos.length ? previos[previos.length - 1].sequence : 0;
      const porId = new Map(previos.map((m) => [m.message_id, m]));
      for (const m of pagina.items) porId.set(m.message_id, m);
      const juntos = [...porId.values()].sort((a, b) => a.sequence - b.sequence);
      // La primera página que llega dice desde dónde seguir hacia atrás, también si el primer intento falló.
      if (opciones.anteriores || previos.length === 0) this.cursorAnteriores.set(pagina.next_cursor ?? null);
      this.mensajes.set(juntos);
      this.errorHilo.set(null);
      return opciones.anteriores || previos.length === 0 ? 0 : juntos.filter((m) => m.sequence > ultima).length;
    } catch (e) {
      if (!opciones.silencioso) this.errorHilo.set(textoDeFallo(falloDe(e)));
      return 0;
    } finally {
      if (!opciones.silencioso) cargando.set(false);
    }
  }

  /** Vuelve a pedir al bot el estado y la revisión del chat abierto (lo busca por su teléfono). */
  async refrescar(): Promise<ConversacionBandejaApi | null> {
    const c = this.conversacion();
    if (!c) return null;
    try {
      const encontrada = await this.bandeja.buscar(c.conversation_id, c.interlocutor);
      if (encontrada) this.actualizar(encontrada);
      return encontrada;
    } catch {
      return null;
    }
  }

  /**
   * Toma el chat (o renueva la toma que ya era nuestra) para tener una prueba vigente antes de escribir: después de cada
   * mensaje la revisión del bot sube y la prueba anterior deja de valer. Si la revisión que teníamos era vieja, se actualiza
   * y se intenta una vez más.
   */
  async renovarToma(): Promise<EstadoAtencion> {
    const c = this.conversacion();
    if (!c) throw new Error('Sin conversación abierta');
    const nueva = c.state !== 'TOMADA';
    const tomar = async (de: ConversacionBandejaApi) => {
      const estado = await this.bandeja.atencion(prepararAtencion(de, 'TOMAR'));
      this.aplicar(estado);
      if (nueva) void this.pendientes.consultar();
      return estado;
    };
    try {
      return await tomar(c);
    } catch (e) {
      const fallo = falloDe(e);
      const fresca = fallo.codigo === 'revision_obsoleta' ? await this.refrescar() : null;
      if (!fresca || fresca.responsable === 'OTRA_PERSONA') throw fallo;
      return tomar(fresca);
    }
  }

  /**
   * Pasar el chat al equipo, devolverlo al bot o darlo por resuelto.
   *
   * - Cada pulsación arma UN intento con la revisión que se veía y su `Idempotency-Key`. Si la respuesta se pierde, «Verificar»
   *   reintenta ese MISMO intento: nunca se hace dos veces.
   * - Si la revisión era vieja (llegó un mensaje mientras tanto), se actualiza y se repite una vez, salvo que ya la tenga otra
   *   persona o haya cambiado de manos.
   * - Para devolver al bot un chat que espera a una persona, el bot pide tomarlo antes: se hacen las dos cosas.
   */
  async atender(accion: AccionAtencion): Promise<boolean> {
    const c = this.conversacion();
    if (!c || this.enCurso() || this.envioIncierto()) return false;
    const previo = this.tomaIncierta();
    if (previo && previo.cuerpo.action !== accion) return false;
    if (!previo && accion !== 'TOMAR' && c.state === 'PENDIENTE_HUMANO' && c.responsable !== 'CONSOLA') {
      if (!(await this.atender('TOMAR'))) return false;
    }
    this.accionEnCurso.set(accion);
    this.error.set(null);
    this.aviso.set(null);
    try {
      return await this.intentar(previo ?? prepararAtencion(this.conversacion()!, accion), accion);
    } finally {
      this.accionEnCurso.set(null);
    }
  }

  private async intentar(intento: IntentoAtencion, accion: AccionAtencion, reintento = false): Promise<boolean> {
    const antes = this.conversacion()!;
    try {
      const estado = await this.bandeja.atencion(intento);
      this.tomaIncierta.set(null);
      this.aplicar(estado);
      this.aviso.set(
        accion === 'TOMAR' && estado.state === 'PENDIENTE_HUMANO'
          ? 'Hay un mensaje del bot saliendo ahora mismo. Lo que escribas sale en cuanto termine.'
          : (HECHO[accion] ?? null),
      );
      void this.pendientes.consultar();
      void this.cargarHilo({ silencioso: true });
      return true;
    } catch (e) {
      const fallo = falloDe(e);
      this.tomaIncierta.set(fallo.incierto ? intento : null);
      if (fallo.incierto) {
        this.error.set(`${fallo.message} No sabemos si se hizo: pulsa «Verificar».`);
        return false;
      }
      if (fallo.status === 409) {
        this.atencion.set(null);
        const fresca = await this.refrescar();
        const igual = fresca && fresca.state === antes.state && fresca.responsable === antes.responsable;
        if (fallo.codigo === 'revision_obsoleta' && igual && !reintento) return this.intentar(prepararAtencion(fresca, accion), accion, true);
        this.cambio();
      }
      this.error.set(textoDeFallo(fallo));
      return false;
    }
  }
}
