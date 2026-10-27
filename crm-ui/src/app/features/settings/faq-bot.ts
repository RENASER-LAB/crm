import {
  Component,
  DestroyRef,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  inject,
  signal,
  viewChild,
} from '@angular/core';
import {
  CampoFaq,
  ErrorFaq,
  Faq,
  FaqApi,
  LIMITES,
  PUBLICOS,
  Publico,
  estadoEnElBot,
  leerErrorFaq,
  palabrasDesde,
  publicoDe,
  textoDePalabras,
} from '../../core/conocimiento/faq-api';
import { nuevoId } from '../../shared/id';
import { NgTemplateOutlet } from '@angular/common';
import { EstadoVacio } from '../../shared/ui/estado-vacio';
import { Etiqueta } from '../../shared/ui/etiqueta';

/** El formulario abierto: una pregunta nueva o el cambio de una que ya existe. */
interface Editor {
  /** `null` = nueva. */
  id: string | null;
  /** La revisión que se vio (al cambiar). Tras un 409 pasa a la vigente: guardar otra vez es a propósito. */
  revision: number | null;
  /** La Idempotency-Key de la nueva: se conserva hasta que se guarde, para que repetir no cree otra. */
  clave: string | null;
  pregunta: string;
  palabras: string;
  respuesta: string;
  /** «Para quién» (spec 014). */
  publico: Publico;
}

/** El filtro de la lista: todas las vigentes o solo las de postulantes de EX. */
type FiltroFaq = 'todas' | 'postulantes';

/** Cada cuánto se mira si el bot ya aprendió lo guardado, y hasta cuándo. Él consulta cada 60 s. */
export const SONDEO_MS = 15_000;
export const SONDEO_MAXIMO_MS = 5 * 60_000;

/**
 * «Lo que el bot sabe en general», en Ajustes (spec 011, T027, research R5): las respuestas que el bot
 * da a cualquiera, sin importar el evento. Mismo patrón que «Lo que el bot sabe» del evento: textos
 * en llano que guarda el CRM y que el bot aprende solo. Reemplaza al conocimiento FAQ de la bandeja
 * aparte; lo de cada evento y campaña no se escribe aquí: ya lo publica el CRM.
 *
 * Guardar no se confirma (se cambia otra vez si hace falta); retirar sí, dentro de la tarjeta. Tras
 * guardar, la lista se vuelve a mirar cada 15 s, solo mientras algo espera a que el bot lo aprenda.
 *
 * Spec 014: cada pregunta dice «Para quién» es: «Todos» (la IA general) o «Postulantes de EX» (solo el
 * bot con quienes postularon por EX, para las dudas de su proceso). Las de postulantes llevan su
 * etiqueta y la lista se puede filtrar por ellas.
 */
@Component({
  selector: 'app-faq-bot',
  imports: [NgTemplateOutlet, EstadoVacio, Etiqueta],
  template: `
    <div class="card bloque">
      <p class="muted ayuda">
        Respuestas que el bot da a cualquiera, sin importar el evento: dónde quedan, cómo se paga, a qué hora atienden.
        Las fechas, la sede y el precio de cada evento ya los sabe solo.
      </p>

      <div class="avisos" aria-live="polite">
        @if (aviso(); as a) { <p class="aviso ok" role="status">{{ a }}</p> }
      </div>

      @if (cargando() && !lista().length) {
        <p class="muted">Cargando lo que sabe el bot…</p>
      } @else if (errorCarga()) {
        <div class="fila-error" role="status">
          <p>No pudimos cargar lo que sabe el bot.</p>
          <button type="button" (click)="cargar()">Reintentar</button>
        </div>
      } @else {
        @if (editor(); as e) {
          @if (e.id === null) { <ng-container [ngTemplateOutlet]="formulario" /> }
        } @else {
          <button type="button" class="agregar" (click)="nueva()">Agregar una pregunta</button>
        }

        @if (postulantes().length) {
          <div class="filtros" role="group" aria-label="Filtrar las preguntas">
            <button type="button" class="chip" [class.activo]="filtro() === 'todas'" [attr.aria-pressed]="filtro() === 'todas'"
                    (click)="filtro.set('todas')">Todas <span class="num">{{ vigentes().length }}</span></button>
            <button type="button" class="chip" [class.activo]="filtro() === 'postulantes'"
                    [attr.aria-pressed]="filtro() === 'postulantes'" (click)="filtro.set('postulantes')">
              Postulantes <span class="num">{{ postulantes().length }}</span>
            </button>
          </div>
        }

        <ul class="lista">
          @for (f of visibles(); track f.id) {
            <li class="faq" [attr.data-faq]="f.id">
              @if (editor()?.id === f.id) {
                <ng-container [ngTemplateOutlet]="formulario" />
              } @else {
                <div class="cabeza">
                  <b class="pregunta" [attr.title]="f.pregunta">{{ f.pregunta }}</b>
                  <span class="etiquetas">
                    @if (esDePostulantes(f)) { <app-etiqueta texto="Postulantes de EX" tono="info" /> }
                    <app-etiqueta [texto]="estado(f).texto" [tono]="estado(f).tono" />
                  </span>
                </div>
                <p class="respuesta">{{ f.respuesta }}</p>
                <p class="palabras"><span class="muted">Responde si le escriben:</span> {{ unidas(f.palabras) }}</p>
                @if (confirmando() === f.id) {
                  <div class="confirmar" role="group" aria-label="Confirmar retiro">
                    <p>¿Retirar esta pregunta? El bot dejará de usarla en un minuto. Seguirá en la lista, como retirada.</p>
                    <div class="acciones">
                      <button type="button" (click)="confirmando.set(null)" [disabled]="retirando() === f.id">No</button>
                      <button type="button" class="primary" (click)="retirar(f)" [disabled]="retirando() === f.id">
                        {{ retirando() === f.id ? 'Retirando…' : 'Sí, retirar' }}
                      </button>
                    </div>
                  </div>
                } @else {
                  <div class="acciones">
                    <button type="button" (click)="cambiar(f)" [disabled]="ocupado()">Cambiar</button>
                    <button type="button" (click)="confirmando.set(f.id)" [disabled]="ocupado()">Retirar</button>
                  </div>
                }
              }
            </li>
          } @empty {
            @if (!editor()) {
              <li class="sin-faq">
                @if (filtro() === 'postulantes') {
                  <app-estado-vacio titulo="Aún no hay preguntas para postulantes de EX"
                                    texto="Agrega una y elige «Postulantes de EX» en «Para quién»." />
                } @else {
                  <app-estado-vacio titulo="El bot todavía no sabe nada general"
                                    texto="Agrega lo que más les preguntan y no depende del evento, como la dirección de la oficina o cómo se paga." />
                }
              </li>
            }
          }
        </ul>

        @if (retiradas().length) {
          <button type="button" class="enlace" (click)="verRetiradas.set(!verRetiradas())" [attr.aria-expanded]="verRetiradas()">
            {{ verRetiradas() ? 'Ocultar las retiradas' : 'Ver las retiradas (' + retiradas().length + ')' }}
          </button>
          @if (verRetiradas()) {
            <ul class="lista retiradas">
              @for (f of retiradas(); track f.id) {
                <li class="faq">
                  <div class="cabeza">
                    <b class="pregunta" [attr.title]="f.pregunta">{{ f.pregunta }}</b>
                    <span class="etiquetas">
                      @if (esDePostulantes(f)) { <app-etiqueta texto="Postulantes de EX" tono="info" /> }
                      <app-etiqueta [texto]="estado(f).texto" [tono]="estado(f).tono" />
                    </span>
                  </div>
                  <p class="respuesta">{{ f.respuesta }}</p>
                </li>
              }
            </ul>
          }
        }
      }
    </div>

    <ng-template #formulario>
      @if (editor(); as e) {
        <form class="editor" (submit)="$event.preventDefault(); guardar()"
              [attr.aria-label]="e.id ? 'Cambiar pregunta' : 'Nueva pregunta'">
          @if (error(); as err) {
            @if (!tieneCampos(err)) { <p class="aviso" [class.incierto]="err.incierto" [class.mal]="!err.incierto" role="alert">{{ err.mensaje }}</p> }
          }
          <label class="campo">
            <span class="etiqueta">Pregunta</span>
            <input #primerCampo type="text" [maxLength]="limites.pregunta" [value]="e.pregunta" placeholder="Ej.: ¿Dónde quedan?"
                   (input)="escribir('pregunta', $any($event.target).value)" [attr.aria-invalid]="!!error()?.campos?.pregunta"
                   [disabled]="guardando()" />
            <small class="muted">Para el equipo: así la reconoces en esta lista.</small>
            @if (error()?.campos?.pregunta; as m) { <small class="error-campo">{{ m }}</small> }
          </label>
          <label class="campo">
            <span class="etiqueta">Cuándo responde</span>
            <input type="text" [value]="e.palabras" placeholder="Ej.: dónde quedan, dirección, ubicación"
                   (input)="escribir('palabras', $any($event.target).value)" [attr.aria-invalid]="!!error()?.campos?.palabras"
                   [disabled]="guardando()" />
            <small class="muted">Palabras o frases que la gente escribe, separadas por comas. El bot responde si el mensaje
              tiene alguna.@if (palabrasEditor().length) { <span class="num"> Van {{ palabrasEditor().length }}.</span> }</small>
            @if (error()?.campos?.palabras; as m) { <small class="error-campo">{{ m }}</small> }
          </label>
          <label class="campo">
            <span class="etiqueta">Respuesta del bot</span>
            <textarea rows="4" [maxLength]="limites.respuesta" [value]="e.respuesta"
                      placeholder="Ej.: Estamos en Av. Ejército 101, Arequipa. Atendemos de lunes a sábado de 9 a 6."
                      (input)="escribir('respuesta', $any($event.target).value)" [attr.aria-invalid]="!!error()?.campos?.respuesta"
                      [disabled]="guardando()"></textarea>
            <small class="muted num">{{ e.respuesta.length }}/{{ limites.respuesta }}</small>
            @if (error()?.campos?.respuesta; as m) { <small class="error-campo">{{ m }}</small> }
          </label>
          <fieldset class="campo para-quien">
            <legend class="etiqueta">Para quién</legend>
            <div class="segmentos">
              @for (p of publicos; track p.valor) {
                <label [class.elegido]="e.publico === p.valor">
                  <input type="radio" name="publico-faq" class="sr-only" [value]="p.valor" [checked]="e.publico === p.valor"
                         (change)="elegirPublico(p.valor)" [disabled]="guardando()" />
                  {{ p.etiqueta }}
                </label>
              }
            </div>
            <small class="muted">«Postulantes de EX»: el bot solo la usa con quienes postularon a una vacante, para dudas de su proceso.</small>
            @if (error()?.campos?.publico; as m) { <small class="error-campo">{{ m }}</small> }
          </fieldset>
          <div class="pie">
            <button type="button" (click)="cerrar()" [disabled]="guardando()">Cancelar</button>
            <button type="submit" class="primary" [disabled]="guardando()">
              {{ guardando() ? (error()?.incierto ? 'Verificando…' : 'Guardando…') : error()?.incierto ? 'Verificar' : 'Guardar' }}
            </button>
          </div>
        </form>
      }
    </ng-template>
  `,
  styles: `
    :host { display: block; }
    .bloque { padding: var(--e-4); display: grid; gap: var(--e-3); }
    .ayuda { margin: 0; font-size: var(--fs-sm); max-width: 65ch; }
    .avisos:empty { display: none; }
    .aviso { margin: 0; padding: var(--e-2) var(--e-3); border-radius: var(--r-sm); font-size: var(--fs-sm); }
    .aviso.ok { background: var(--ok-fondo); color: var(--ok-texto); }
    .aviso.mal { background: var(--mal-fondo); color: var(--mal-texto); }
    .aviso.incierto { background: var(--aviso-fondo); color: var(--aviso-texto); }
    .fila-error { display: flex; align-items: center; justify-content: space-between; gap: var(--e-3); }
    .fila-error p { margin: 0; color: var(--texto-sec); }
    .agregar { justify-self: start; }

    .lista { list-style: none; margin: 0; padding: 0; display: grid; }
    .faq { display: grid; gap: var(--e-2); padding: var(--e-3) 0; border-top: 1px solid var(--borde); min-width: 0; }
    .lista:not(.retiradas) .faq:first-child { border-top: 0; }
    .cabeza { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; justify-content: space-between; min-width: 0; }
    .etiquetas { display: inline-flex; flex-wrap: wrap; gap: var(--e-1); min-width: 0; max-width: 100%; }
    .filtros { display: flex; flex-wrap: wrap; gap: var(--e-2); }
    .pregunta { min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    .respuesta { margin: 0; white-space: pre-wrap; overflow-wrap: anywhere; }
    .palabras { margin: 0; font-size: var(--fs-sm); overflow-wrap: anywhere; }
    .retiradas .faq { color: var(--texto-sec); }
    .acciones, .pie { display: flex; flex-wrap: wrap; gap: var(--e-2); }
    .pie { justify-content: flex-end; }
    .sin-faq { list-style: none; }

    .editor, .confirmar {
      display: grid; gap: var(--e-3); padding: var(--e-3); border-radius: var(--r-md);
      background: var(--superficie-2); border: 1px solid var(--borde);
      /* Aparece por una acción ocasional: entra breve y casi de su tamaño, nunca desde cero (R13, 5 y 7). */
      transition: opacity var(--dur-media, 200ms) var(--ease-out, cubic-bezier(0.23, 1, 0.32, 1)),
        transform var(--dur-media, 200ms) var(--ease-out, cubic-bezier(0.23, 1, 0.32, 1));
      @starting-style { opacity: 0; transform: scale(0.97); }
    }
    @media (prefers-reduced-motion: reduce) {
      .editor, .confirmar { @starting-style { transform: none; } }
    }
    .confirmar p { margin: 0; font-weight: 550; }
    .campo { display: grid; gap: var(--e-1); }
    fieldset.campo { margin: 0; padding: 0; border: 0; min-width: 0; }
    legend { padding: 0; margin-bottom: var(--e-1); }
    .segmentos { display: inline-flex; flex-wrap: wrap; justify-self: start; padding: 3px; gap: 3px; border-radius: var(--r-md); background: var(--c-100); max-width: 100%; }
    .segmentos label { padding: 0.35rem 0.8rem; border-radius: var(--r-sm); font-size: var(--fs-sm); font-weight: 550; color: var(--texto-sec); cursor: pointer; }
    .segmentos label.elegido { background: var(--superficie); color: var(--texto); box-shadow: var(--sombra-1); }
    .segmentos label:has(input:focus-visible) { outline: 2px solid var(--acento); outline-offset: 1px; }
    .sr-only { position: absolute; width: 1px; height: 1px; margin: -1px; overflow: hidden; clip-path: inset(50%); white-space: nowrap; }
    .campo small { font-size: var(--fs-xs); }
    textarea {
      width: 100%; font: inherit; padding: var(--e-2); border: 1px solid var(--borde-fuerte);
      border-radius: var(--r-sm); background: var(--superficie); color: inherit; resize: vertical;
    }
    [aria-invalid='true'] { border-color: var(--peligro); }
    .error-campo { color: var(--mal-texto); font-weight: 550; }
    button.enlace {
      justify-self: start; border: 0; background: transparent; padding: 0 var(--e-1); color: var(--texto-sec);
      font-size: var(--fs-sm); text-decoration: underline; text-underline-offset: 3px;
    }
    @media (hover: hover) and (pointer: fine) { button.enlace:hover:not(:disabled) { color: var(--texto); background: transparent; } }
  `,
})
export class FaqBot {
  private readonly api = inject(FaqApi);
  private readonly injector = inject(Injector);

  protected readonly limites = LIMITES;
  protected readonly publicos = PUBLICOS;
  protected readonly filtro = signal<FiltroFaq>('todas');
  protected readonly lista = signal<Faq[]>([]);
  protected readonly cargando = signal(false);
  protected readonly errorCarga = signal(false);
  protected readonly aviso = signal<string | null>(null);

  protected readonly editor = signal<Editor | null>(null);
  protected readonly error = signal<ErrorFaq | null>(null);
  protected readonly guardando = signal(false);
  protected readonly confirmando = signal<string | null>(null);
  protected readonly retirando = signal<string | null>(null);
  protected readonly verRetiradas = signal(false);

  protected readonly vigentes = computed(() => this.lista().filter((f) => !f.retirada));
  protected readonly retiradas = computed(() => this.lista().filter((f) => f.retirada));
  protected readonly postulantes = computed(() => this.vigentes().filter((f) => publicoDe(f) === 'POSTULANTES'));
  /** Lo que se ve según el filtro; sin preguntas de postulantes el filtro no se muestra y se ven todas. */
  protected readonly visibles = computed(() =>
    this.filtro() === 'postulantes' && this.postulantes().length ? this.postulantes() : this.vigentes(),
  );
  protected readonly ocupado = computed(() => this.guardando() || this.retirando() !== null || this.editor() !== null);
  protected readonly palabrasEditor = computed(() => palabrasDesde(this.editor()?.palabras ?? ''));

  /** Algo guardado que el bot todavía no tiene: mientras tanto se mira cada 15 s. */
  private readonly hayPorAprender = computed(() => this.lista().some((f) => !f.elBotLaConoce));
  private readonly campoInicial = viewChild<ElementRef<HTMLInputElement>>('primerCampo');
  private sondeo: ReturnType<typeof setInterval> | null = null;
  private sondeoHasta = 0;
  private peticion = 0;

  constructor() {
    void this.cargar();
    inject(DestroyRef).onDestroy(() => this.pararSondeo());
  }

  async cargar(silencioso = false): Promise<void> {
    const peticion = ++this.peticion;
    if (!silencioso) this.cargando.set(true);
    try {
      const lista = await this.api.listar();
      if (peticion !== this.peticion) return;
      this.lista.set(lista);
      this.errorCarga.set(false);
    } catch {
      if (peticion === this.peticion && !silencioso) this.errorCarga.set(true);
    } finally {
      if (peticion === this.peticion) this.cargando.set(false);
      if (!this.hayPorAprender() || Date.now() > this.sondeoHasta) this.pararSondeo();
    }
  }

  // ------------------------------------------------------------------ editar

  protected nueva(): void {
    // Con el filtro «Postulantes» puesto, la nueva nace para postulantes.
    const publico: Publico = this.filtro() === 'postulantes' && this.postulantes().length ? 'POSTULANTES' : 'GENERAL';
    this.abrir({ id: null, revision: null, clave: nuevoId(), pregunta: '', palabras: '', respuesta: '', publico });
  }

  protected cambiar(f: Faq): void {
    this.abrir({
      id: f.id,
      revision: f.revision,
      clave: null,
      pregunta: f.pregunta,
      palabras: textoDePalabras(f.palabras),
      respuesta: f.respuesta,
      publico: publicoDe(f),
    });
  }

  private abrir(e: Editor): void {
    this.editor.set(e);
    this.error.set(null);
    this.aviso.set(null);
    this.confirmando.set(null);
    afterNextRender(() => this.campoInicial()?.nativeElement.focus(), { injector: this.injector });
  }

  protected cerrar(): void {
    this.editor.set(null);
    this.error.set(null);
  }

  protected elegirPublico(publico: Publico): void {
    const e = this.editor();
    if (!e) return;
    this.editor.set({ ...e, publico });
    const err = this.error();
    if (err?.campos.publico) {
      const campos = { ...err.campos };
      delete campos.publico;
      this.error.set({ ...err, campos });
    }
  }

  protected escribir(campo: 'pregunta' | 'palabras' | 'respuesta', valor: string): void {
    const e = this.editor();
    if (!e) return;
    this.editor.set({ ...e, [campo]: valor });
    // Lo que se corrige deja de marcarse; lo demás sigue a la vista.
    const err = this.error();
    if (err?.campos[campo as CampoFaq]) {
      const campos = { ...err.campos };
      delete campos[campo as CampoFaq];
      this.error.set({ ...err, campos });
    }
  }

  async guardar(): Promise<void> {
    const e = this.editor();
    if (!e || this.guardando()) return;
    const cuerpo = {
      pregunta: e.pregunta.trim(),
      palabras: palabrasDesde(e.palabras),
      respuesta: e.respuesta.trim(),
      publico: e.publico,
    };
    this.guardando.set(true);
    this.aviso.set(null);
    try {
      const guardada = e.id === null ? await this.api.crear(cuerpo, e.clave!) : await this.api.cambiar(e.id, cuerpo, e.revision!);
      this.lista.update((l) => [guardada, ...l.filter((f) => f.id !== guardada.id)]);
      this.editor.set(null);
      this.error.set(null);
      this.aviso.set(guardada.elBotLaConoce ? 'Guardado.' : 'Guardado. El bot la aprende en un minuto.');
      this.vigilar();
    } catch (err) {
      const leido = leerErrorFaq(err);
      this.error.set(leido);
      if (leido.codigo === 'revision_obsoleta' && leido.actual) {
        // Se ve cómo la dejó la otra persona y el texto propio sigue en el formulario: guardar otra vez es a propósito.
        const actual = leido.actual;
        this.lista.update((l) => l.map((f) => (f.id === actual.id ? actual : f)));
        this.editor.set({ ...e, revision: actual.revision });
        this.error.set({
          ...leido,
          mensaje: 'Otra persona la cambió mientras escribías. Tu texto sigue aquí; si igual quieres dejarlo así, pulsa «Guardar».',
        });
      } else if (leido.codigo === 'clave_reutilizada') {
        this.editor.set({ ...e, clave: nuevoId() });
      } else if (leido.codigo === 'faq_retirada' || leido.codigo === 'no_existe') {
        this.editor.set(null);
        this.aviso.set(leido.mensaje);
        void this.cargar(true);
      }
    } finally {
      this.guardando.set(false);
    }
  }

  // ------------------------------------------------------------------ retirar

  async retirar(f: Faq): Promise<void> {
    this.retirando.set(f.id);
    this.aviso.set(null);
    try {
      await this.api.retirar(f.id);
      this.lista.update((l) => l.map((x) => (x.id === f.id ? { ...x, retirada: true, revision: x.revision + 1, elBotLaConoce: false } : x)));
      this.confirmando.set(null);
      this.aviso.set('Retirada. El bot deja de usarla en un minuto.');
      this.vigilar();
    } catch (err) {
      this.aviso.set(leerErrorFaq(err).incierto ? 'No sabemos si se retiró. Vuelve a pulsar «Sí, retirar».' : 'No se pudo retirar. Vuelve a intentarlo.');
    } finally {
      this.retirando.set(null);
    }
  }

  // ------------------------------------------------------------------ ¿ya la aprendió?

  /** Mira la lista cada 15 s, con la pestaña a la vista, hasta que el bot tenga todo o pasen 5 min. */
  private vigilar(): void {
    this.sondeoHasta = Date.now() + SONDEO_MAXIMO_MS;
    if (this.sondeo) return;
    this.sondeo = setInterval(() => {
      if (typeof document !== 'undefined' && document.visibilityState === 'hidden') return;
      if (this.editor() || this.guardando()) return;
      void this.cargar(true);
    }, SONDEO_MS);
  }

  private pararSondeo(): void {
    if (this.sondeo) clearInterval(this.sondeo);
    this.sondeo = null;
  }

  // ------------------------------------------------------------------ vista

  protected estado(f: Faq) {
    return estadoEnElBot(f);
  }

  protected esDePostulantes(f: Faq): boolean {
    return publicoDe(f) === 'POSTULANTES';
  }

  protected unidas(palabras: readonly string[]): string {
    return palabras.join(' · ');
  }

  protected tieneCampos(e: ErrorFaq): boolean {
    return Object.keys(e.campos).length > 0;
  }
}
