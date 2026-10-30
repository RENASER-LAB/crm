import { Injectable, computed, inject, signal } from '@angular/core';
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
import { textoDeFallo } from './presentacion';

/**
 * La conversación abierta en la pestaña «Bandeja»: lo que comparten la lista, la cabecera con
 * «Tomar / Devolver / Resolver» (`atencion.ts`) y el cuadro de respuesta (`responder.ts`).
 *
 * Una por pantalla (la provee `bandeja.ts`). Guarda el resumen de la conversación (estado y
 * revisión del bot), la última toma con su prueba, el hilo y el borrador, y las dos cosas que
 * bloquean la pantalla: una acción en curso y una acción «incierta» (se perdió la respuesta y hay
 * que «Verificar» con la misma clave). Mientras algo está incierto no se cambia de conversación:
 * es la regla de la bandeja aparte, para no perder de vista un envío que quizá salió.
 */
@Injectable()
export class ConversacionAbierta {
  private readonly bandeja = inject(BandejaApi);

  readonly conversacion = signal<ConversacionBandejaApi | null>(null);
  /** La última toma con su prueba (sujeto y autorización). Vale mientras la revisión no cambie. */
  readonly atencion = signal<EstadoAtencion | null>(null);
  readonly mensajes = signal<MensajeBandeja[]>([]);
  readonly cursorAnteriores = signal<string | null>(null);
  readonly cargandoHilo = signal(false);
  readonly cargandoAnteriores = signal(false);
  readonly errorHilo = signal<string | null>(null);
  /** Lo que se está escribiendo. Sobrevive a un conflicto; se borra al cambiar de conversación. */
  readonly borrador = signal('');

  readonly accionEnCurso = signal<AccionAtencion | null>(null);
  readonly envioEnCurso = signal(false);
  /** Toma, devolución o cierre cuya respuesta se perdió: se verifica con este mismo intento. */
  readonly tomaIncierta = signal<IntentoAtencion | null>(null);
  /** Respuesta cuyo resultado se perdió: se verifica con esta misma solicitud. */
  readonly envioIncierto = signal<SolicitudEnvio | null>(null);

  /** Lo que pasó con la última acción, para la cabecera del hilo. */
  readonly aviso = signal<string | null>(null);
  readonly error = signal<string | null>(null);
  /** Sube con cada cambio hecho desde aquí: la lista lo mira para recargarse enseguida. */
  readonly cambios = signal(0);

  readonly enCurso = computed(() => this.accionEnCurso() !== null || this.envioEnCurso());
  readonly incierta = computed(() => this.tomaIncierta() !== null || this.envioIncierto() !== null);
  /** No se puede cambiar de conversación ni lanzar otra acción. */
  readonly ocupada = computed(() => this.enCurso() || this.incierta());
  /** El último mensaje de la persona que se ve en el hilo. */
  readonly ultimoEntrante = computed(() => {
    const m = this.mensajes();
    for (let i = m.length - 1; i >= 0; i--) if (m[i].direction === 'ENTRANTE') return m[i].message_id;
    return null;
  });

  /** Abre otra conversación. `false` si hay algo en curso o incierto: primero hay que resolverlo. */
  abrir(c: ConversacionBandejaApi): boolean {
    if (this.ocupada()) return this.conversacion()?.conversation_id === c.conversation_id;
    if (this.conversacion()?.conversation_id === c.conversation_id) {
      this.actualizar(c);
      return true;
    }
    this.conversacion.set(c);
    this.atencion.set(null);
    this.mensajes.set([]);
    this.cursorAnteriores.set(null);
    this.errorHilo.set(null);
    this.borrador.set('');
    this.aviso.set(null);
    this.error.set(null);
    void this.cargarHilo({ reemplazar: true });
    return true;
  }

  cerrar(): boolean {
    if (this.ocupada()) return false;
    this.conversacion.set(null);
    this.atencion.set(null);
    this.mensajes.set([]);
    this.cursorAnteriores.set(null);
    this.borrador.set('');
    this.aviso.set(null);
    this.error.set(null);
    return true;
  }

  /** El resumen nuevo que trajo la lista (o la búsqueda) para la conversación abierta. */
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
    this.cambios.update((n) => n + 1);
  }

  /** Avisa a la lista de que algo cambió (un envío, por ejemplo). */
  cambio(): void {
    this.cambios.update((n) => n + 1);
  }

  /**
   * Trae el hilo. Sin opciones, los más recientes, mezclados con lo que ya hay. Con
   * `anteriores`, la página de antes (el botón «Ver mensajes anteriores»). Devuelve cuántos
   * mensajes nuevos llegaron al final, para el aviso «2 mensajes nuevos · Ver».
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
      this.mensajes.set(juntos);
      if (opciones.anteriores || opciones.reemplazar) this.cursorAnteriores.set(pagina.next_cursor ?? null);
      this.errorHilo.set(null);
      return opciones.reemplazar || opciones.anteriores ? 0 : juntos.filter((m) => m.sequence > ultima).length;
    } catch (e) {
      if (!opciones.silencioso) this.errorHilo.set(textoDeFallo(falloDe(e)));
      return 0;
    } finally {
      cargando.set(false);
    }
  }

  /** Vuelve a pedir al bot el estado y la revisión de la abierta (la busca por su teléfono). */
  async refrescar(): Promise<ConversacionBandejaApi | null> {
    const c = this.conversacion();
    if (!c) return null;
    try {
      const encontrada =
        (await this.bandeja.buscar(c.conversation_id, c.interlocutor, 'excluir')) ??
        (await this.bandeja.buscar(c.conversation_id, c.interlocutor, 'solo'));
      if (encontrada) this.actualizar(encontrada);
      return encontrada;
    } catch {
      return null;
    }
  }

  /**
   * Renueva la propia toma para tener una prueba vigente antes de responder: después de cada
   * mensaje (de la persona o nuestro) la revisión del bot sube y la prueba anterior deja de valer.
   * Tomar una conversación que ya es nuestra no cambia nada en el bot: solo devuelve la prueba
   * nueva. Si la revisión que teníamos era vieja, se actualiza y se intenta una vez más.
   */
  async renovarToma(): Promise<EstadoAtencion> {
    const c = this.conversacion();
    if (!c) throw new Error('Sin conversación abierta');
    try {
      const estado = await this.bandeja.atencion(prepararAtencion(c, 'TOMAR'));
      this.aplicar(estado);
      return estado;
    } catch (e) {
      const fallo = falloDe(e);
      if (fallo.codigo !== 'revision_obsoleta') throw fallo;
      const fresca = await this.refrescar();
      if (!fresca) throw fallo;
      const estado = await this.bandeja.atencion(prepararAtencion(fresca, 'TOMAR'));
      this.aplicar(estado);
      return estado;
    }
  }
}
