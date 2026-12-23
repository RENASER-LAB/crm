import { DestroyRef, Injectable, computed, inject, signal } from '@angular/core';
import { NavigationStart, Router } from '@angular/router';
import { Sesion } from '../../core/auth/sesion';
import { AtencionPendiente } from '../../core/conversaciones/atencion-pendiente';
import {
  AccionAtencion,
  BandejaApi,
  ConversacionBandejaApi,
  EstadoAtencion,
  IntentoAtencion,
  MensajeBandeja,
  falloDe,
  prepararAtencion,
} from '../../core/conversaciones/bandeja-api';
import { etiquetaDeArchivo } from './archivos/en-camino';
import { ArchivosLocales } from './archivos/locales';
import { guardarBorrador, leerBorradores, olvidarBorradores } from './borradores';
import { guardarEnvio, leerEnvios } from './envios-guardados';
import { envioEnDuda, textoDeCarga, textoDeDuda, textoDeFallo } from './presentacion';
import { EstadoDeEnvio, SesionChat, deLaSesion } from './sesion-chat';

/**
 * El chat abierto: lo que comparten la lista, la cabecera (`cabecera-chat.ts`), el envío (`envio.ts`) y el cuadro para
 * escribir (`responder.ts`).
 *
 * Hay uno solo y sigue vivo al ir a otra parte del CRM: lo que estaba saliendo termina, y lo que falta comprobar sigue ahí al volver.
 * Lo que no llegó a confirmarse se guarda además en la pestaña (`envios-guardados.ts`), por si se recarga la página. Cada chat tiene su `SesionChat`; las señales de aquí son las de la que se ve. Se puede
 * pasar a otro chat cuando se quiera: si en el que se deja hay algo saliendo, sin confirmar o que no salió, su sesión se guarda y se
 * recupera al volver, con la misma solicitud y la misma clave que se tiene que comprobar.
 */
@Injectable({ providedIn: 'root' })
export class ConversacionAbierta {
  private readonly bandeja = inject(BandejaApi);
  private readonly pendientes = inject(AtencionPendiente);
  private readonly locales = inject(ArchivosLocales);

  private readonly vista = signal(new SesionChat(null));
  /** Las de los chats que se dejaron con algo pendiente. */
  private readonly guardadas = signal<readonly SesionChat[]>([]);
  /** La del chat que se ve. Quien empieza algo largo se la queda: al terminar puede haber otro chat a la vista. */
  readonly sesion = this.vista.asReadonly();

  readonly conversacion = deLaSesion(this.vista, (s) => s.conversacion);
  readonly ventanaHasta = computed(() => this.vista().ventanaHasta());
  /** La última toma con su prueba (sujeto y autorización). Vale mientras la revisión no cambie. */
  readonly atencion = deLaSesion(this.vista, (s) => s.atencion);
  readonly mensajes = deLaSesion(this.vista, (s) => s.mensajes);
  readonly cursorAnteriores = deLaSesion(this.vista, (s) => s.cursorAnteriores);
  readonly cargandoHilo = deLaSesion(this.vista, (s) => s.cargandoHilo);
  readonly cargandoAnteriores = deLaSesion(this.vista, (s) => s.cargandoAnteriores);
  readonly errorHilo = deLaSesion(this.vista, (s) => s.errorHilo);

  /** Lo que se dejó a medio escribir en cada chat. */
  readonly borradores = signal<Record<string, string>>(leerBorradores());
  /** Lo que se está escribiendo en este. */
  readonly borrador = computed(() => this.borradores()[this.conversacion()?.conversation_id ?? ''] ?? '');

  readonly accionEnCurso = deLaSesion(this.vista, (s) => s.accionEnCurso);
  readonly envioEnCurso = deLaSesion(this.vista, (s) => s.envioEnCurso);
  /** Toma, devolución o cierre cuya respuesta se perdió: se comprueba con este mismo intento. */
  readonly tomaIncierta = deLaSesion(this.vista, (s) => s.tomaIncierta);
  /** Respuesta cuyo resultado se perdió: se comprueba con esta misma solicitud. */
  readonly envioIncierto = deLaSesion(this.vista, (s) => s.envioIncierto);

  /** Lo que pasó con la última acción. */
  readonly aviso = deLaSesion(this.vista, (s) => s.aviso);
  /** El aviso ofrece «Deshacer»: se acaba de pasar el chat al bot. */
  readonly devuelto = computed(() => this.vista().devuelto());
  /** Ese chat esperaba a una persona: se puede volver a atender, pero no dejarlo otra vez «Por responder». */
  readonly esperaba = computed(() => this.vista().esperaba());
  readonly error = deLaSesion(this.vista, (s) => s.error);
  /** Sube con cada cambio hecho desde aquí: la lista lo mira para recargarse enseguida. */
  readonly cambios = signal(0);

  readonly enCurso = computed(() => this.vista().enCurso());
  readonly incierta = computed(() => this.vista().incierta());
  /** No se puede lanzar otra acción en ESTE chat. Cambiar de chat se puede siempre. */
  readonly ocupada = computed(() => this.vista().ocupada());

  /** Cómo va lo que se mandó a cada chat, también a los que ya no se ven. */
  readonly envios = computed<Readonly<Record<string, EstadoDeEnvio>>>(() => {
    const r: Record<string, EstadoDeEnvio> = {};
    for (const s of [...this.guardadas(), this.vista()]) {
      const envio = s.envio();
      if (s.id && envio) r[s.id] = envio;
    }
    return r;
  });
  /** Los chats que no se están viendo y tienen algo que revisar: la pantalla lo recuerda mientras quede alguno. */
  readonly porRevisar = computed(() => this.guardadas().filter((s) => s !== this.vista() && s.pendiente() && !s.enCurso() && !s.subiendo()));

  /** Lo guardado en la pestaña, por chat. */
  private envios_ = leerEnvios();

  constructor() {
    this.recuperar();
    const sesion = inject(Sesion);
    // «Salir» borra lo de los clientes. Si la clave venció se conserva: la misma persona vuelve a entrar y sigue.
    const oye = inject(Router).events.subscribe((e) => {
      if (e instanceof NavigationStart && !sesion.activa() && e.url.startsWith('/login') && !e.url.includes('vencida')) this.olvidar();
    });
    inject(DestroyRef).onDestroy(() => oye.unsubscribe());
  }

  /** La página se recargó con mensajes en camino: vuelven a su chat por comprobar. No se manda ninguno. */
  private recuperar(): void {
    this.guardadas.set(Object.values(this.envios_).map(({ chat, cola, perdidos = [] }) => {
      const s = new SesionChat(chat);
      // Salen de uno en uno: el que ya se pidió, si lo hay, es el primero.
      s.cola.set(cola.map((m, i) => ({ ...m, estado: i === 0 ? 'sin-confirmar' : 'enviando' })));
      s.archivos.set(cola.flatMap((m) => (m.archivo && m.contenido.type === 'archivo'
        ? [{ datos: m.archivo, leyenda: m.contenido.caption ?? '', contenido: null, desde: m.desde, clave: m.clave, estado: 'mandando' as const, avance: 1, motivo: null }] : [])));
      if (cola.length) s.envioIncierto.set(cola[0].solicitud ?? 'sin-armar');
      const faltan = perdidos.length ? `Se recargó la página y no se mandó: ${perdidos.join(', ')}. Vuelve a elegir${perdidos.length > 1 ? 'los' : 'lo'}.` : '';
      s.errorEnvio.set([cola.length ? 'Se recargó la página y no sabemos si llegó. Pulsa «Comprobar»: no se mandará dos veces.' : '', faltan].filter(Boolean).join(' '));
      return s;
    }));
  }

  /** Anota en la pestaña lo que está saliendo de ese chat. Se llama antes de cada pedido al bot: la página puede recargarse justo después. */
  recordar(s: SesionChat): void {
    const chat = s.conversacion();
    if (!chat || s.olvidada) return;
    const cola = s.cola().filter((m) => m.estado !== 'aceptado').map(({ contenido, texto, desde, clave, solicitud, archivo }) => ({ contenido, texto, desde, clave, solicitud, archivo }));
    const perdidos = s.archivos().filter((a) => a.estado !== 'mandando').map((a) => etiquetaDeArchivo(a.datos));
    this.envios_ = guardarEnvio(this.envios_, chat.conversation_id, { chat, cola, perdidos });
  }

  private olvidar(): void {
    for (const s of [...this.guardadas(), this.vista()]) {
      s.olvidada = true;
      s.cola.set([]);
      s.archivos.set([]);
      if (s.id) this.envios_ = guardarEnvio(this.envios_, s.id, null);
    }
    this.guardadas.set([]);
    this.vista.set(new SesionChat(null));
    this.borradores.set({});
    this.locales.olvidar();
    olvidarBorradores();
  }

  /** Abre otro chat, al instante. Lo que esté saliendo en el que se deja sigue por su cuenta. */
  abrir(c: ConversacionBandejaApi): void {
    if (this.conversacion()?.conversation_id === c.conversation_id) {
      if (!this.enCurso()) this.actualizar(c);
      return;
    }
    const conocida = this.guardadas().find((s) => s.id === c.conversation_id);
    if (conocida) {
      if (!conocida.enCurso()) conocida.conversacion.update((actual) => ({ ...actual, ...c }));
      // El hilo se pide otra vez, como el de cualquier chat que se abre.
      conocida.mensajes.set([]);
      conocida.cursorAnteriores.set(null);
    }
    this.pasarA(conocida ?? new SesionChat(c));
    // Lo que se perdió al recargar ya está a la vista: no hace falta volver a decirlo.
    if (conocida && !conocida.ocupada()) this.recordar(conocida);
    void this.cargarHilo({ reemplazar: true });
  }

  cerrar(): void {
    this.pasarA(new SesionChat(null));
  }

  private pasarA(s: SesionChat): void {
    const deja = this.vista();
    // De un error que ya se leyó no queda nada pendiente: lo escrito está en su borrador. Un archivo que no salió, en cambio, solo está ahí.
    this.guardadas.update((g) => [...g.filter((x) => x !== s && x !== deja), ...(deja.id && (deja.ocupada() || deja.subiendo() || deja.sinSalir()) ? [deja] : [])]);
    this.vista.set(s);
  }

  /** Terminó algo de una sesión que quizá ya no se ve: si salió bien se olvida; si no, se guarda hasta que se mire (`porRevisar`). */
  terminar(s: SesionChat): void {
    if (s === this.vista() || !s.id || s.olvidada) return;
    if (!s.pendiente()) this.guardadas.update((g) => g.filter((x) => x !== s));
    else if (!this.guardadas().includes(s)) this.guardadas.update((g) => [...g, s]);
  }

  /** Volvió el internet: los avisos de que no había ya no dicen nada. */
  volvioLaRed(): void {
    for (const s of [...this.guardadas(), this.vista()]) {
      if (!s.sinRed) continue;
      s.sinRed = false;
      if (!s.envioIncierto()) s.errorEnvio.set(null);
      if (!s.tomaIncierta()) s.error.set(null);
      this.terminar(s);
    }
  }

  /** `id`: de qué chat es el texto. Lo dice quien lo escribe, no lo que haya a la vista cuando llega. */
  escribir(texto: string, id: string | null = this.conversacion()?.conversation_id ?? null): void {
    if (id) this.borradores.set(guardarBorrador(this.borradores(), id, texto));
  }

  /** El resumen nuevo que trajo la lista (o la búsqueda) para ese chat. */
  actualizar(c: ConversacionBandejaApi, s: SesionChat = this.vista()): void {
    if (s.id === c.conversation_id) s.conversacion.update((actual) => ({ ...actual, ...c }));
  }

  /** Lo que devolvió tomar, devolver o resolver. */
  aplicar(estado: EstadoAtencion, s: SesionChat = this.vista()): void {
    const actual = s.conversacion();
    if (!actual || actual.conversation_id !== estado.conversation_id) return;
    s.conversacion.set({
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
    s.atencion.set(estado.state === 'TOMADA' ? estado : null);
    // «Ahora responde el bot» ya no es cierto (se escribió, por ejemplo).
    if (s.devuelto() && estado.state !== 'AUTOMATICA') {
      s.aviso.set(null);
      s.devuelto.set(false);
    }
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
  async cargarHilo(opciones: { anteriores?: boolean; reemplazar?: boolean; silencioso?: boolean } = {}, s: SesionChat = this.vista()): Promise<number> {
    const c = s.conversacion();
    // El de un chat que ya no se ve se pedirá al volver; pedirlo ahora descartaría el que se está cargando.
    if (!c || s !== this.vista()) return 0;
    // De cada tipo de pedido solo vale el último: refrescar ahora descartaría los anteriores que vienen en camino.
    if (opciones.silencioso && s.cargandoAnteriores()) return 0;
    const cursor = opciones.anteriores ? s.cursorAnteriores() : null;
    if (opciones.anteriores && !cursor) return 0;
    const cargando = opciones.anteriores ? s.cargandoAnteriores : s.cargandoHilo;
    const turno = opciones.anteriores || opciones.silencioso ? s.turnoHilo : ++s.turnoHilo;
    if (!opciones.silencioso) cargando.set(true);
    try {
      const pagina = await this.bandeja.mensajes(c.conversation_id, cursor);
      if (!pagina || s !== this.vista()) return 0;
      const previos = opciones.reemplazar ? [] : s.mensajes();
      const ultima = previos.length ? previos[previos.length - 1].sequence : 0;
      const porId = new Map(previos.map((m) => [m.message_id, m]));
      for (const m of pagina.items) porId.set(m.message_id, m);
      const juntos = [...porId.values()].sort((a, b) => a.sequence - b.sequence);
      // La primera página que llega dice desde dónde seguir hacia atrás, también si el primer intento falló.
      if (opciones.anteriores || previos.length === 0) s.cursorAnteriores.set(pagina.next_cursor ?? null);
      s.mensajes.set(juntos);
      s.errorHilo.set(null);
      return opciones.anteriores || previos.length === 0 ? 0 : juntos.filter((m) => m.sequence > ultima).length;
    } catch (e) {
      if (!opciones.silencioso && turno === s.turnoHilo) s.errorHilo.set(textoDeCarga('los mensajes', falloDe(e)));
      return 0;
    } finally {
      if (!opciones.silencioso && (opciones.anteriores || turno === s.turnoHilo)) cargando.set(false);
    }
  }

  /** Vuelve a pedir al bot el estado y la revisión del chat abierto (lo busca por su teléfono). */
  async refrescar(s: SesionChat = this.vista()): Promise<ConversacionBandejaApi | null> {
    const c = s.conversacion();
    if (!c) return null;
    try {
      const encontrada = await this.bandeja.buscar(c.conversation_id, c.interlocutor);
      if (encontrada) this.actualizar(encontrada, s);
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
  async renovarToma(s: SesionChat = this.vista()): Promise<EstadoAtencion> {
    const c = s.conversacion();
    if (!c) throw new Error('Sin conversación abierta');
    const nueva = c.state !== 'TOMADA';
    const tomar = async (de: ConversacionBandejaApi) => {
      const estado = await this.bandeja.atencion(prepararAtencion(de, 'TOMAR'));
      this.aplicar(estado, s);
      if (nueva) void this.pendientes.consultar();
      return estado;
    };
    try {
      return await tomar(c);
    } catch (e) {
      const fallo = falloDe(e);
      const fresca = fallo.codigo === 'revision_obsoleta' ? await this.refrescar(s) : null;
      if (!fresca || fresca.responsable === 'OTRA_PERSONA') throw fallo;
      return tomar(fresca);
    }
  }

  /**
   * Pasar el chat al equipo, devolverlo al bot o darlo por resuelto.
   *
   * - Cada pulsación arma UN intento con la revisión que se veía y su `Idempotency-Key`. Si la respuesta se pierde, «Comprobar»
   *   reintenta ese MISMO intento: nunca se hace dos veces.
   * - Si la revisión era vieja (llegó un mensaje mientras tanto), se actualiza y se repite una vez, salvo que ya la tenga otra
   *   persona o haya cambiado de manos.
   * - Para devolver al bot un chat que espera a una persona, el bot pide tomarlo antes: se hacen las dos cosas.
   */
  async atender(accion: AccionAtencion, s: SesionChat = this.vista()): Promise<boolean> {
    const c = s.conversacion();
    if (!c || s.enCurso() || s.envioIncierto()) return false;
    const previo = s.tomaIncierta();
    if (previo && previo.cuerpo.action !== accion) return false;
    const esperaba = c.state === 'PENDIENTE_HUMANO';
    if (!previo && accion !== 'TOMAR' && c.state === 'PENDIENTE_HUMANO' && c.responsable !== 'CONSOLA') {
      if (!(await this.atender('TOMAR', s))) return false;
    }
    if (!previo) s.esperaba.set(esperaba);
    s.accionEnCurso.set(accion);
    s.error.set(null);
    s.aviso.set(null);
    s.devuelto.set(false);
    s.sinRed = false;
    try {
      return await this.intentar(previo ?? prepararAtencion(s.conversacion()!, accion), accion, s);
    } finally {
      s.accionEnCurso.set(null);
      this.terminar(s);
    }
  }

  /** Lo que detiene el chat no está saliendo: no se sabe si llegó. Esperar no lo arregla, y se dice de otro modo. */
  porDuda(s: SesionChat): string | null {
    const m = envioEnDuda(s.mensajes());
    return m && textoDeDuda(m, Date.now());
  }

  /** Dejar de esperar ese mensaje (spec 053): no se manda otra vez, y lo que iba detrás sale. Se puede repetir sin problema. */
  async seguirSinEsperar(m: MensajeBandeja, s: SesionChat = this.vista()): Promise<void> {
    if (!s.id) return;
    s.error.set(null);
    s.aviso.set(null);
    s.devuelto.set(false);
    try {
      await this.bandeja.seguirSinEsperar(s.id, m.message_id);
      s.aviso.set('Listo, ya puedes seguir. Ese mensaje no se mandó otra vez.');
    } catch (e) {
      const f = falloDe(e);
      s.error.set(f.incierto ? 'Se cortó la conexión y no sabemos si se hizo. Vuelve a pulsar «Seguir sin esperar».' : textoDeFallo(f));
    }
    await Promise.all([this.refrescar(s), this.cargarHilo({ silencioso: true }, s)]);
    this.cambio();
    this.terminar(s);
  }

  private async intentar(intento: IntentoAtencion, accion: AccionAtencion, s: SesionChat, reintento = false): Promise<boolean> {
    const antes = s.conversacion()!;
    try {
      const estado = await this.bandeja.atencion(intento);
      s.tomaIncierta.set(null);
      this.aplicar(estado, s);
      s.aviso.set(
        accion === 'TOMAR' && estado.state === 'PENDIENTE_HUMANO'
          ? (this.porDuda(s) ?? 'Hay un mensaje del bot saliendo ahora mismo. Lo que escribas sale en cuanto termine.')
          : accion === 'DEVOLVER' ? 'Ahora responde el bot.' : null, // lo demás lo dice la franja (`turno-chat.ts`), que ya cambió
      );
      s.devuelto.set(accion === 'DEVOLVER');
      void this.pendientes.consultar();
      void this.cargarHilo({ silencioso: true }, s);
      return true;
    } catch (e) {
      const fallo = falloDe(e);
      s.tomaIncierta.set(fallo.incierto ? intento : null);
      if (fallo.incierto) {
        s.error.set('Se cortó la conexión y no sabemos si se hizo. Pulsa «Comprobar».');
        return false;
      }
      if (fallo.status === 409) {
        s.atencion.set(null);
        const fresca = await this.refrescar(s);
        const igual = fresca && fresca.state === antes.state && fresca.responsable === antes.responsable;
        if (fallo.codigo === 'revision_obsoleta' && igual && !reintento) return this.intentar(prepararAtencion(fresca, accion), accion, s, true);
        this.cambio();
        if (fallo.codigo === 'despacho_pendiente') await this.cargarHilo({ silencioso: true }, s);
      }
      s.error.set((fallo.codigo === 'despacho_pendiente' && this.porDuda(s)) || textoDeFallo(fallo));
      return false;
    }
  }
}
