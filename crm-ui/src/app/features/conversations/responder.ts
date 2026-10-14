import { Component, ElementRef, computed, effect, inject, signal, untracked, viewChild } from '@angular/core';
import {
  BandejaApi,
  ContenidoEnvio,
  EstadoAtencion,
  FalloBandeja,
  SolicitudEnvio,
  falloDe,
  prepararEnvio,
} from '../../core/conversaciones/bandeja-api';
import { ConversacionAbierta } from './conversacion-abierta';
import { ContenidoPlantilla, PlantillaAprobada, nombrePlantilla } from './plantilla-aprobada';
import {
  MAX_TEXTO_BANDEJA,
  cuerpoMensaje,
  largoTexto,
  motivoSinRespuesta,
  textoDeFallo,
  tomaVigente,
  ventanaAbierta,
} from './presentacion';
import { MAX_LARGO_RAPIDA, RespuestasRapidasStore } from './respuestas-rapidas';

/** Códigos tras los que la prueba de la toma ya no vale: se pide otra y se recarga el hilo. */
const PRUEBA_VENCIDA = new Set([
  'revision_obsoleta', 'sujeto_no_acreditado', 'sin_autorizacion', 'autorizacion_caducada', 'autorizacion_obsoleta',
  'operador_no_responsable', 'responsable_ajeno',
]);

const ESCRIBIO_ALGO_NUEVO = 'La persona escribió algo nuevo. Léelo y vuelve a pulsar «Enviar».';

interface Pendiente {
  texto: string;
  /** Lo que se ve debajo de la burbuja: «Enviando…» o «Sin confirmar». */
  estado: string;
  /** Para reconocerlo en el hilo cuando llegue. */
  cuerpo: string;
}

/**
 * El cuadro para responder al pie de la conversación abierta en «Bandeja» (spec 011).
 *
 * Es el mismo de siempre —respuestas rápidas, Enter envía, contador, «Enviando…»— con lo que
 * exige el bot nuevo (portado de `app.ts`, `send`, de la bandeja aparte ya retirada):
 * - La respuesta va como `SolicitudEnvio`: la prueba de la toma (sujeto y autorización), su
 *   vigencia, la revisión esperada y `request_id`, que es también la `Idempotency-Key`.
 * - No se manda con una revisión vieja. Después de cada mensaje (de la persona o nuestro) la
 *   revisión sube: antes de enviar se renueva la toma, sin pedir nada a quien atiende. Si al
 *   renovar resulta que la persona escribió algo que todavía no se ve, no se envía: primero se lee.
 * - Si la respuesta del servidor se pierde, «Verificar envío» consulta la MISMA solicitud: nunca
 *   sale dos veces. Mientras no se verifique, no se puede cambiar de conversación.
 * - Lo que se envía aparece al instante como burbuja «Enviando…»; si no sale, el texto vuelve al
 *   cuadro y se explica por qué en palabras de la consola.
 * - Con la ventana de 24 horas cerrada se explica por qué y se ofrecen las plantillas aprobadas.
 */
@Component({
  selector: 'app-responder',
  imports: [PlantillaAprobada],
  template: `
    <form class="responder" (submit)="$event.preventDefault(); enviar()">
      @if (motivo(); as m) {
        <p class="cerrada" role="note">{{ m }}</p>
      }
      @if (conPlantilla()) {
        <app-plantilla-aprobada [bloqueado]="ocupado()" [enviando]="abierta.envioEnCurso()"
                                (elegidaLista)="enviarPlantilla($event)" />
      }

      @if (pendiente(); as p) {
        <div class="pendiente" aria-live="polite">
          <p class="burbuja">{{ p.texto }}</p>
          <span>{{ p.estado }}</span>
        </div>
      }

      @if (error(); as e) {
        <p class="error" role="alert">{{ e }}</p>
      }
      @if (abierta.envioIncierto()) {
        <button type="button" class="primary verificar" (click)="verificar()" [disabled]="abierta.envioEnCurso()">
          {{ abierta.envioEnCurso() ? 'Verificando…' : 'Verificar envío' }}
        </button>
      }

      @if (menuAbierto()) {
        <div class="rapidas" role="menu" aria-label="Respuestas rápidas">
          @if (editando()) {
            <ul class="editor">
              @for (r of rapidas.lista(); track $index) {
                <li>
                  <textarea rows="2" [value]="r" [attr.maxlength]="maxRapida"
                            (change)="rapidas.cambiar($index, valor($event))"
                            aria-label="Texto de la respuesta rápida"></textarea>
                  <button type="button" class="quitar" (click)="rapidas.quitar($index)">Quitar</button>
                </li>
              }
            </ul>
            <div class="nueva">
              <textarea #nueva rows="2" [attr.maxlength]="maxRapida"
                        placeholder="Nueva respuesta rápida" aria-label="Nueva respuesta rápida"></textarea>
              <button type="button" (click)="agregar(nueva)">Agregar</button>
            </div>
            @if (!rapidas.persistida()) {
              <p class="nota">No se pudo guardar en este navegador: se perderán al cerrar la pestaña.</p>
            }
            <p class="acciones">
              <button type="button" class="enlace" (click)="rapidas.restablecer()">Volver a las de siempre</button>
              <button type="button" class="enlace" (click)="editando.set(false)">Listo</button>
            </p>
          } @else {
            @if (rapidas.lista().length === 0) {
              <p class="nota">No tienes respuestas rápidas. Agrega las que más repites.</p>
            }
            <ul>
              @for (r of rapidas.lista(); track $index) {
                <li><button type="button" role="menuitem" (click)="insertar(r)">{{ r }}</button></li>
              }
            </ul>
            <p class="acciones">
              <button type="button" class="enlace" (click)="editando.set(true)">Editar respuestas rápidas</button>
            </p>
          }
        </div>
      }

      <div class="caja">
        <button type="button" class="rapido" [disabled]="!puedeEscribir()" (click)="alternarMenu()"
                [attr.aria-expanded]="menuAbierto()" title="Respuestas rápidas" aria-label="Respuestas rápidas">
          ⚡
        </button>
        <textarea #campo rows="2" [value]="abierta.borrador()" (input)="abierta.borrador.set(valor($event))"
                  (keydown)="alTeclear($event)" [disabled]="!puedeEscribir()" [attr.maxlength]="max"
                  [placeholder]="puedeEscribir() ? 'Escribe una respuesta…' : 'No se puede escribir ahora'"
                  aria-label="Respuesta"></textarea>
        <button type="submit" class="enviar" [disabled]="!puedeEnviar()">
          {{ abierta.envioEnCurso() && !abierta.envioIncierto() ? 'Enviando…' : 'Enviar' }}
        </button>
      </div>
      <p class="pie">
        <span>Enter envía · Shift+Enter, nueva línea</span>
        <span class="contador" [class.cerca]="cerca()">{{ largo() }}/{{ max }}</span>
      </p>
    </form>
  `,
  styles: `
    :host { display: block; border-top: 1px solid var(--borde); background: var(--superficie); }
    .responder { display: grid; gap: 8px; padding: 10px 12px 8px; }
    .cerrada, .error { margin: 0; padding: 7px 10px; border-radius: var(--r-md); font-size: var(--fs-sm); line-height: 1.4; }
    .cerrada { background: var(--aviso-fondo); color: var(--aviso-texto); }
    .error { background: var(--mal-fondo); color: var(--mal-texto); font-weight: 600; }
    .verificar { justify-self: start; min-height: 2.75rem; }
    .pendiente { display: grid; justify-items: end; gap: 2px; font-size: var(--fs-xs); color: var(--texto-ter); }
    .pendiente .burbuja {
      margin: 0;
      max-width: min(76%, 520px);
      padding: 8px 11px;
      border-radius: 12px;
      background: var(--saliente, var(--ok-fondo));
      color: var(--texto);
      font-size: var(--fs-sm);
      white-space: pre-wrap;
      overflow-wrap: anywhere;
      opacity: .7;
    }
    .caja { display: flex; align-items: flex-end; gap: 8px; }
    textarea {
      flex: 1;
      min-height: 42px;
      max-height: 30dvh;
      padding: 9px 11px;
      border: 1px solid var(--borde-fuerte);
      border-radius: var(--r-md);
      background: var(--bg);
      color: var(--texto);
      font: inherit;
      font-size: var(--fs-base);
      line-height: 1.4;
      resize: vertical;
    }
    textarea:focus-visible { outline: 2px solid var(--acento); outline-offset: 1px; }
    textarea:disabled { opacity: .6; cursor: not-allowed; }
    button:disabled { cursor: not-allowed; opacity: .5; }
    .enviar { min-height: 42px; padding: 0 16px; border: 0; border-radius: var(--r-md); background: var(--acento); color: var(--sobre-acento); font-weight: 650; }
    .rapido { min-width: 42px; min-height: 42px; border: 1px solid var(--borde); border-radius: var(--r-md); background: transparent; color: var(--texto); }
    .rapido[aria-expanded='true'] { background: var(--acento-suave); }
    .pie { display: flex; justify-content: space-between; margin: 0; font-size: var(--fs-xs); color: var(--texto-ter); }
    .contador { font-variant-numeric: tabular-nums; }
    .contador.cerca { color: var(--peligro); font-weight: 650; }
    .rapidas { display: grid; gap: 6px; max-height: 40dvh; overflow-y: auto; padding: 8px; border: 1px solid var(--borde); border-radius: var(--r-md); background: var(--superficie); }
    .rapidas ul { list-style: none; margin: 0; padding: 0; display: grid; gap: 4px; }
    .rapidas li > button { width: 100%; padding: 7px 9px; border: 0; border-radius: var(--r-sm); background: transparent; color: var(--texto); text-align: left; font-size: var(--fs-sm); }
    .editor li, .nueva { display: flex; gap: 6px; align-items: flex-start; }
    .editor textarea, .nueva textarea { min-height: 0; font-size: var(--fs-sm); }
    .quitar, .nueva button { padding: 6px 10px; border: 1px solid var(--borde); border-radius: var(--r-sm); background: transparent; color: var(--texto); font-size: var(--fs-sm); }
    .quitar { color: var(--peligro); }
    .acciones { display: flex; justify-content: space-between; gap: 8px; margin: 0; }
    .enlace { padding: 0; border: 0; background: transparent; color: var(--acento-texto); font-size: var(--fs-sm); text-decoration: underline; }
    .nota { margin: 0; font-size: var(--fs-xs); color: var(--texto-sec); }
  `,
})
export class Responder {
  protected readonly abierta = inject(ConversacionAbierta);
  protected readonly rapidas = inject(RespuestasRapidasStore);
  private readonly bandeja = inject(BandejaApi);

  protected readonly max = MAX_TEXTO_BANDEJA;
  protected readonly maxRapida = MAX_LARGO_RAPIDA;

  protected readonly error = signal<string | null>(null);
  /** La burbuja de lo que se está enviando, hasta que el hilo lo traiga. */
  protected readonly pendiente = signal<Pendiente | null>(null);
  protected readonly menuAbierto = signal(false);
  protected readonly editando = signal(false);
  /** El reloj para la ventana de 24 h: cambia al abrir otra conversación o al enviar. */
  private readonly ahora = signal(Date.now());

  /** Es de la consola, está tomada y nadie de fuera la tiene. */
  private readonly nuestra = computed(() => {
    const c = this.abierta.conversacion();
    return !!c && c.state === 'TOMADA' && c.responsable !== 'OTRA_PERSONA';
  });
  private readonly ventana = computed(() => {
    const c = this.abierta.conversacion();
    return ventanaAbierta(this.abierta.atencion()?.window_until ?? c?.window_until, this.ahora());
  });
  protected readonly ocupado = computed(() => this.abierta.enCurso() || this.abierta.incierta());
  protected readonly puedeEscribir = computed(() => this.nuestra() && this.ventana() && !this.abierta.envioIncierto());
  /** Con la ventana cerrada y la conversación tomada, solo plantillas aprobadas. */
  protected readonly conPlantilla = computed(() => this.nuestra() && !this.ventana() && !!this.abierta.conversacion()?.window_until);
  protected readonly largo = computed(() => largoTexto(this.abierta.borrador()));
  protected readonly cerca = computed(() => this.largo() > MAX_TEXTO_BANDEJA - 200);
  protected readonly puedeEnviar = computed(
    () => this.puedeEscribir() && !this.ocupado() && this.largo() > 0 && this.largo() <= MAX_TEXTO_BANDEJA,
  );
  /** Por qué no se puede escribir. «Preparando…» no se dice: la toma se renueva al pulsar «Enviar». */
  protected readonly motivo = computed(() => {
    const c = this.abierta.conversacion();
    if (!c) return null;
    if (this.nuestra()) {
      if (this.ventana()) return null;
      return c.window_until
        ? 'Pasaron más de 24 horas desde su último mensaje. Para escribirle ahora, elige una plantilla aprobada:'
        : 'Esta persona todavía no nos ha escrito por WhatsApp: desde aquí no se le puede escribir.';
    }
    return motivoSinRespuesta(c, this.abierta.atencion(), this.ahora());
  });

  private readonly campo = viewChild<ElementRef<HTMLTextAreaElement>>('campo');
  private readonly plantilla = viewChild(PlantillaAprobada);
  private ultimaId: string | null = null;

  constructor() {
    effect(() => {
      const c = this.abierta.conversacion();
      const mensajes = this.abierta.mensajes();
      untracked(() => {
        this.ahora.set(Date.now());
        // Otra conversación: los avisos y la burbuja eran de la anterior.
        if (c?.conversation_id !== this.ultimaId) {
          this.ultimaId = c?.conversation_id ?? null;
          this.error.set(null);
          this.pendiente.set(null);
          this.menuAbierto.set(false);
          return;
        }
        // El hilo ya trae lo que enviamos: la burbuja «Enviando…» sobra.
        const p = this.pendiente();
        if (p && !this.abierta.envioEnCurso() && !this.abierta.envioIncierto()
          && mensajes.some((m) => m.direction === 'SALIENTE' && cuerpoMensaje(m).trim() === p.cuerpo)) {
          this.pendiente.set(null);
        }
      });
    });
  }

  protected valor(e: Event): string {
    return (e.target as HTMLTextAreaElement).value;
  }

  /** Enter envía; Shift+Enter hace una nueva línea. Con un IME a medio escribir, no se envía. */
  protected alTeclear(e: KeyboardEvent): void {
    if (e.key !== 'Enter' || e.shiftKey || e.isComposing) return;
    e.preventDefault();
    void this.enviar();
  }

  protected alternarMenu(): void {
    this.menuAbierto.update((v) => !v);
    this.editando.set(false);
  }

  /** Pone la respuesta rápida donde está el cursor, sin borrar lo que ya se escribió. */
  protected insertar(rapida: string): void {
    const campo = this.campo()?.nativeElement;
    const actual = this.abierta.borrador();
    const inicio = campo?.selectionStart ?? actual.length;
    const fin = campo?.selectionEnd ?? actual.length;
    const nuevo = (actual.slice(0, inicio) + rapida + actual.slice(fin)).slice(0, MAX_TEXTO_BANDEJA);
    this.abierta.borrador.set(nuevo);
    this.menuAbierto.set(false);
    if (campo) {
      campo.value = nuevo;
      const cursor = Math.min(inicio + rapida.length, nuevo.length);
      campo.focus();
      campo.setSelectionRange(cursor, cursor);
    }
  }

  protected agregar(campo: HTMLTextAreaElement): void {
    if (!campo.value.trim()) return;
    this.rapidas.agregar(campo.value);
    campo.value = '';
  }

  /** Enviar lo escrito. Con un envío incierto, «Enviar» no manda nada nuevo: hay que verificar. */
  async enviar(): Promise<void> {
    if (this.abierta.envioIncierto()) return this.verificar();
    if (!this.puedeEnviar()) return;
    const texto = this.abierta.borrador().trim();
    await this.mandar({ type: 'text', body: texto }, texto);
  }

  async enviarPlantilla(contenido: ContenidoPlantilla): Promise<void> {
    if (this.ocupado() || !this.nuestra()) return;
    const ok = await this.mandar(contenido, `Plantilla: ${nombrePlantilla(contenido.name)}`);
    if (ok) this.plantilla()?.limpiar();
  }

  /** Vuelve a consultar el envío que quedó sin respuesta: la MISMA solicitud, la MISMA clave. */
  async verificar(): Promise<void> {
    const solicitud = this.abierta.envioIncierto();
    if (!solicitud || this.abierta.envioEnCurso()) return;
    this.abierta.envioEnCurso.set(true);
    this.error.set(null);
    try {
      await this.despachar(solicitud);
    } finally {
      this.abierta.envioEnCurso.set(false);
    }
  }

  /** Arma y manda. `true` si el bot lo aceptó. */
  private async mandar(contenido: ContenidoEnvio, vista: string): Promise<boolean> {
    const c = this.abierta.conversacion();
    if (!c) return false;
    this.abierta.envioEnCurso.set(true);
    this.error.set(null);
    this.ahora.set(Date.now());
    this.pendiente.set({ texto: vista, estado: 'Enviando…', cuerpo: contenido.type === 'text' ? contenido.body : vista });
    if (contenido.type === 'text') this.abierta.borrador.set('');
    try {
      const toma = await this.tomaParaEnviar();
      if (!toma) return false;
      if (contenido.type === 'text' && !ventanaAbierta(toma.window_until ?? c.window_until, Date.now())) {
        this.fallo(contenido, textoDeFallo({ codigo: 'ventana_cerrada', message: '' }));
        return false;
      }
      const solicitud = prepararEnvio(toma, contenido);
      if (!solicitud) {
        this.fallo(contenido, 'El bot no dio permiso para responder a esta conversación. Vuelve a intentarlo en un momento.');
        return false;
      }
      return await this.despachar(solicitud);
    } catch (e) {
      this.fallo(contenido, textoDeFallo(falloDe(e)));
      return false;
    } finally {
      this.abierta.envioEnCurso.set(false);
    }
  }

  /**
   * La toma con la que se envía. Si la que hay no vale (cambió la revisión), se renueva. Si al
   * renovarla aparece un mensaje de la persona que todavía no está en pantalla, no se envía.
   */
  private async tomaParaEnviar(): Promise<EstadoAtencion | null> {
    const c = this.abierta.conversacion()!;
    const actual = this.abierta.atencion();
    if (tomaVigente(c, actual)) return actual;
    const visto = this.abierta.ultimoEntrante();
    const nueva = await this.abierta.renovarToma();
    const contenido = this.contenidoPendiente();
    if (!tomaVigente(this.abierta.conversacion()!, nueva)) {
      this.fallo(contenido, nueva.state === 'PENDIENTE_HUMANO'
        ? 'Hay un mensaje del bot saliendo ahora mismo. Espera unos segundos y vuelve a pulsar «Enviar».'
        : 'El bot no dio permiso para responder a esta conversación. Vuelve a intentarlo en un momento.');
      return null;
    }
    if (nueva.subject_ref!.message_id !== visto) {
      this.fallo(contenido, ESCRIBIO_ALGO_NUEVO);
      void this.abierta.cargarHilo({ silencioso: true });
      return null;
    }
    return nueva;
  }

  /** Manda una solicitud ya armada. Se usa igual al enviar y al verificar. */
  private async despachar(solicitud: SolicitudEnvio): Promise<boolean> {
    try {
      const r = await this.bandeja.enviar(solicitud);
      this.abierta.envioIncierto.set(null);
      // La revisión subió con este mensaje: la próxima vez se renueva la toma.
      this.abierta.atencion.set(null);
      if (r.execution === 'RECHAZADO') {
        this.fallo(solicitud.content, `No salió: ${textoDeFallo({ codigo: r.reason ?? null, message: 'WhatsApp no aceptó el mensaje.' })}`);
      } else if (this.pendiente()) {
        this.pendiente.update((p) => (p ? { ...p, estado: 'Enviando…' } : p));
      }
      this.abierta.cambio();
      void this.abierta.refrescar();
      void this.abierta.cargarHilo({ silencioso: true });
      return r.execution !== 'RECHAZADO';
    } catch (e) {
      const f = falloDe(e);
      if (f.incierto) {
        this.abierta.envioIncierto.set(solicitud);
        this.pendiente.update((p) => (p ? { ...p, estado: 'Sin confirmar' } : p));
        this.error.set(`${f.message} No sabemos si salió: pulsa «Verificar envío». Se consulta el mismo mensaje, sin mandarlo dos veces.`);
        return false;
      }
      this.abierta.envioIncierto.set(null);
      this.fallo(solicitud.content, textoDeFallo(f));
      if (this.pruebaVencida(f)) {
        this.abierta.atencion.set(null);
        void this.abierta.refrescar();
        void this.abierta.cargarHilo({ silencioso: true });
      }
      return false;
    }
  }

  private pruebaVencida(f: FalloBandeja): boolean {
    return f.status === 409 || (f.codigo !== null && PRUEBA_VENCIDA.has(f.codigo));
  }

  /** No salió: el texto vuelve al cuadro (si no hay otro borrador) y se explica por qué. */
  private fallo(contenido: ContenidoEnvio | null, motivo: string): void {
    this.pendiente.set(null);
    if (contenido?.type === 'text' && !this.abierta.borrador()) this.abierta.borrador.set(contenido.body);
    this.error.set(motivo);
  }

  /** El contenido de la burbuja en curso, para devolverlo al cuadro si no se manda. */
  private contenidoPendiente(): ContenidoEnvio | null {
    const p = this.pendiente();
    return p && !p.texto.startsWith('Plantilla: ') ? { type: 'text', body: p.cuerpo } : null;
  }
}
