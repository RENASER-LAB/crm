import { HttpErrorResponse } from '@angular/common/http';
import {
  Component,
  ElementRef,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  signal,
  untracked,
  viewChild,
  Injector,
} from '@angular/core';
import { nuevoId } from '../../core/seguimientos/id-provisional';
import {
  AccionSeguimiento,
  CONSOLA,
  CambioSeguimiento,
  PIDE_CONFIRMACION,
  Seguimiento,
  SeguimientoNuevo,
  SeguimientosApi,
  TEXTO_ACCION,
  TEXTO_ACCION_EN_CURSO,
  accionesDisponibles,
  aEntradaLocal,
  construirCambio,
  enUnaSemana,
  errorSeguimiento,
  esDeLaConsola,
  esIncierto,
  estaAbierto,
  estaVencido,
  instanteFuturo,
  mananaALas9,
} from '../../core/seguimientos/seguimientos-api';
import { EstadoVacio } from '../../shared/ui/estado-vacio';
import { Etiqueta, TonoEtiqueta } from '../../shared/ui/etiqueta';

/** Un cambio cuyo resultado no se supo: se repite tal cual (misma clave, mismo cuerpo). */
interface CambioEnVuelo {
  id: string;
  accion: AccionSeguimiento;
  clave: string;
  cuerpo: CambioSeguimiento;
}

interface AltaEnVuelo {
  clave: string;
  cuerpo: SeguimientoNuevo;
}

/** De dónde sale la conversación para programar: la que trae la URL o la del teléfono. */
type Conversacion =
  | { estado: 'buscando' }
  | { estado: 'lista'; id: string }
  | { estado: 'ninguna' }
  | { estado: 'error'; mensaje: string };

const FECHA = new Intl.DateTimeFormat('es-PE', {
  weekday: 'short',
  day: 'numeric',
  month: 'short',
  hour: '2-digit',
  minute: '2-digit',
  hour12: false,
});

export type AtajoFecha = 'manana' | 'semana' | 'otra';

/**
 * «Seguimiento» en la ficha de la persona (spec 011, T021, research R4): lo que el equipo quedó en
 * hacer con ella y para cuándo. Reemplaza la pantalla de seguimiento de la bandeja aparte; los
 * vencidos de todo el equipo salen además en Inicio.
 *
 * Todo se escribe en el bot (la autoridad) por el proxy del CRM, con clave de idempotencia y la
 * revisión que se vio: un 409 recarga y no reintenta; un resultado incierto deja «Verificar», que
 * repite la misma petición sin duplicarla. Cerrar (hecho o cancelado) no se deshace y se confirma
 * dentro de la tarjeta; tomar, soltar o cambiar la fecha no piden confirmación.
 */
@Component({
  selector: 'app-seguimientos-persona',
  imports: [EstadoVacio, Etiqueta],
  template: `
    <section class="card bloque" aria-labelledby="t-seguimiento">
      <div class="titulo-bloque">
        <h2 id="t-seguimiento">Seguimiento</h2>
        @if (vencidos(); as n) {
          <app-etiqueta tono="mal" [texto]="n === 1 ? '1 vencido' : n + ' vencidos'" />
        }
      </div>
      <p class="muted ayuda">Lo que el equipo quedó en hacer con esta persona y para cuándo.</p>

      <div class="avisos" aria-live="polite">
        @if (error(); as e) { <p class="aviso mal" role="alert">{{ e }}</p> }
        @if (hecho(); as h) { <p class="aviso ok" role="status">{{ h }}</p> }
      </div>

      @if (altaAbierta()) {
        <form class="alta" (submit)="$event.preventDefault(); crear()" aria-label="Programar seguimiento">
          @if (altaEnVuelo()) {
            <p class="aviso incierto">No sabemos si el seguimiento se guardó. «Verificar» lo intenta otra vez y nunca crea uno repetido.</p>
            <div class="pie-alta">
              <button type="submit" class="primary" [disabled]="trabajando()">{{ trabajando() ? 'Verificando…' : 'Verificar' }}</button>
            </div>
          } @else {
            <label class="campo">
              <span class="etiqueta">¿Qué hay que hacer?</span>
              <textarea #que rows="2" maxlength="4096" [value]="texto()" (input)="texto.set($any($event.target).value)"
                        placeholder="Ej.: Llamarla para confirmar si viene con su hija" [disabled]="trabajando()"></textarea>
            </label>
            <div class="campo" role="group" aria-labelledby="t-cuando">
              <span class="etiqueta" id="t-cuando">¿Para cuándo?</span>
              <div class="cuando">
                <button type="button" class="chip" [class.activo]="atajo() === 'manana'" [attr.aria-pressed]="atajo() === 'manana'"
                        (click)="elegirAtajo('manana')" [disabled]="trabajando()">Mañana a las 9</button>
                <button type="button" class="chip" [class.activo]="atajo() === 'semana'" [attr.aria-pressed]="atajo() === 'semana'"
                        (click)="elegirAtajo('semana')" [disabled]="trabajando()">En una semana</button>
                <input type="datetime-local" aria-label="Otra fecha y hora" [value]="fecha()" [disabled]="trabajando()"
                       (input)="fechaAMano($any($event.target).value)" />
              </div>
            </div>
            <label class="check">
              <input type="checkbox" [checked]="asignarConsola()" (change)="asignarConsola.set($any($event.target).checked)"
                     [disabled]="trabajando()" />
              Lo atiende la consola del equipo
            </label>
            <div class="pie-alta">
              <button type="button" (click)="cerrarAlta()" [disabled]="trabajando()">Cancelar</button>
              <button type="submit" class="primary" [disabled]="trabajando() || !texto().trim()">
                {{ trabajando() ? 'Guardando…' : 'Guardar seguimiento' }}
              </button>
            </div>
          }
        </form>
      } @else {
        @switch (conversacion().estado) {
          @case ('lista') {
            <button type="button" class="programar" (click)="abrirAlta()" [disabled]="bloqueado()">Programar seguimiento</button>
          }
          @case ('ninguna') {
            <p class="muted peque">Esta persona todavía no le escribió al bot. El seguimiento se programa cuando haya una
              conversación con ella.</p>
          }
          @case ('error') {
            <p class="muted peque">{{ $any(conversacion()).mensaje }}</p>
          }
        }
      }

      @if (cargando() && !items().length) {
        <p class="muted peque cargando">Cargando seguimientos…</p>
      } @else {
        <ul class="lista">
          @for (s of visibles(); track s.id) {
            <li class="seg" [class.vencido]="vencido(s)" [attr.data-seguimiento]="s.id">
              <div class="cabeza-seg">
                <app-etiqueta [texto]="estadoLegible(s)" [tono]="tono(s)" />
                <span class="vence num" [class.tarde]="vencido(s)">{{ vencido(s) ? 'Venció' : 'Vence' }} el {{ cuando(s.vencimiento) }}</span>
              </div>
              <p class="que">{{ s.evidencia }}</p>

              @if (enVuelo()?.id === s.id) {
                <p class="aviso incierto">No sabemos si el cambio llegó. «Verificar» lo repite sin duplicarlo.</p>
                <div class="acciones">
                  <button type="button" class="primary" (click)="actuar(s, enVuelo()!.accion)" [disabled]="trabajando()">
                    {{ trabajando() ? 'Verificando…' : 'Verificar' }}
                  </button>
                </div>
              } @else if (confirmando()?.id === s.id) {
                <div class="confirmar" role="group" aria-label="Confirmar">
                  <p>{{ confirmando()!.accion === 'HECHO' ? '¿Ya está hecho? No se puede deshacer.' : '¿Cancelar este seguimiento? No se puede deshacer.' }}</p>
                  <div class="acciones">
                    <button type="button" (click)="confirmando.set(null)" [disabled]="trabajando()">No</button>
                    <button type="button" class="primary" (click)="actuar(s, confirmando()!.accion, true)" [disabled]="trabajando()">
                      {{ ocupadoCon(s, confirmando()!.accion) ? textoEnCurso(confirmando()!.accion)
                        : confirmando()!.accion === 'HECHO' ? 'Sí, está hecho' : 'Sí, cancelar' }}
                    </button>
                  </div>
                </div>
              } @else if (cambiandoFecha() === s.id) {
                <div class="reprogramar">
                  <label class="campo">
                    <span class="etiqueta">Nueva fecha</span>
                    <input type="datetime-local" [value]="nuevaFecha()" (input)="nuevaFecha.set($any($event.target).value)"
                           [disabled]="trabajando()" />
                  </label>
                  <div class="acciones">
                    <button type="button" (click)="cambiandoFecha.set(null)" [disabled]="trabajando()">Volver</button>
                    <button type="button" class="primary" (click)="actuar(s, 'CAMBIAR_FECHA')" [disabled]="trabajando()">
                      {{ ocupadoCon(s, 'CAMBIAR_FECHA') ? textoEnCurso('CAMBIAR_FECHA') : 'Guardar fecha' }}
                    </button>
                  </div>
                </div>
              } @else if (acciones(s).length) {
                <div class="acciones">
                  @for (a of acciones(s); track a) {
                    <button type="button" [class.primary]="a === 'TOMAR' || a === 'HECHO'" (click)="actuar(s, a)"
                            [disabled]="bloqueado()">{{ ocupadoCon(s, a) ? textoEnCurso(a) : textoAccion(a) }}</button>
                  }
                </div>
              }
            </li>
          } @empty {
            <li class="vacio-lista">
              <app-estado-vacio [titulo]="soloAbiertos() ? 'Nada pendiente con esta persona' : 'Sin seguimientos todavía'"
                                texto="Cuando el equipo quede en llamarla o escribirle, prográmalo aquí y aparecerá en Inicio si se vence." />
            </li>
          }
        </ul>
        <div class="pie-lista">
          @if (nextCursor()) {
            <button type="button" (click)="cargar(true)" [disabled]="cargando()">{{ cargando() ? 'Cargando…' : 'Ver más' }}</button>
          }
          <button type="button" class="enlace" (click)="alternarCerrados()" [disabled]="cargando()">
            {{ soloAbiertos() ? 'Ver también los terminados' : 'Ver solo los pendientes' }}
          </button>
        </div>
      }
    </section>
  `,
  styles: `
    :host { display: block; }
    .bloque { padding: var(--e-4); display: grid; gap: var(--e-3); }
    .titulo-bloque { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; }
    .titulo-bloque h2 { margin: 0; margin-right: auto; font-size: var(--fs-md); }
    .ayuda { margin: calc(-1 * var(--e-2)) 0 0; font-size: var(--fs-sm); }
    .peque { font-size: var(--fs-sm); margin: 0; }
    .avisos:empty { display: none; }
    .aviso { margin: 0; padding: var(--e-2) var(--e-3); border-radius: var(--r-sm); font-size: var(--fs-sm); }
    .aviso.mal { background: var(--mal-fondo); color: var(--mal-texto); }
    .aviso.ok { background: var(--ok-fondo); color: var(--ok-texto); }
    .aviso.incierto { background: var(--aviso-fondo); color: var(--aviso-texto); }

    .programar { justify-self: start; }
    .alta, .reprogramar, .confirmar {
      display: grid; gap: var(--e-3); padding: var(--e-3); border-radius: var(--r-md);
      background: var(--superficie-2); border: 1px solid var(--borde);
    }
    /* Aparece por una acción ocasional: entra breve, desde casi su tamaño, nunca desde cero (R13, 5 y 7). */
    .alta, .confirmar {
      transition: opacity var(--dur-media, 200ms) var(--ease-out, cubic-bezier(0.23, 1, 0.32, 1)),
        transform var(--dur-media, 200ms) var(--ease-out, cubic-bezier(0.23, 1, 0.32, 1));
      @starting-style { opacity: 0; transform: scale(0.97); }
    }
    @media (prefers-reduced-motion: reduce) {
      .alta, .confirmar { @starting-style { transform: none; } }
    }
    .campo { display: grid; gap: var(--e-1); }
    textarea {
      width: 100%; font: inherit; padding: var(--e-2); border: 1px solid var(--borde-fuerte);
      border-radius: var(--r-sm); background: var(--superficie); color: inherit; resize: vertical;
    }
    .cuando { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; }
    .cuando input { flex: 1 1 12rem; min-width: 0; }
    .check { display: flex; gap: var(--e-2); align-items: center; font-size: var(--fs-sm); min-height: 2.5rem; }
    .check input { width: 1.1rem; height: 1.1rem; }
    .pie-alta { display: flex; justify-content: flex-end; flex-wrap: wrap; gap: var(--e-2); }

    .lista { list-style: none; margin: 0; padding: 0; display: grid; }
    .seg { display: grid; gap: var(--e-2); padding: var(--e-3) 0; border-top: 1px solid var(--borde); }
    .seg:first-child { border-top: 0; padding-top: 0; }
    .cabeza-seg { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; justify-content: space-between; }
    .vence { font-size: var(--fs-sm); color: var(--texto-sec); }
    .vence.tarde { color: var(--mal-texto); font-weight: 600; }
    .que { margin: 0; white-space: pre-wrap; overflow-wrap: anywhere; }
    .confirmar p { margin: 0; font-weight: 550; }
    .acciones { display: flex; flex-wrap: wrap; gap: var(--e-2); }
    .vacio-lista { list-style: none; }
    .pie-lista { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; justify-content: space-between; }
    .pie-lista:has(> :only-child) { justify-content: flex-end; }
    button.enlace {
      border: 0; background: transparent; padding: 0 var(--e-1); color: var(--texto-sec);
      font-size: var(--fs-sm); text-decoration: underline; text-underline-offset: 3px;
    }
    @media (hover: hover) and (pointer: fine) { button.enlace:hover:not(:disabled) { color: var(--texto); background: transparent; } }
  `,
})
export class SeguimientosPersona {
  private readonly api = inject(SeguimientosApi);
  private readonly injector = inject(Injector);

  /** El id del contacto en el CRM: el proxy lo resuelve a su conversación con el bot. */
  readonly contactoId = input.required<string>();
  /** Para encontrar la conversación si no viene en la URL. */
  readonly telefono = input<string | null>(null);
  /** `?conversacion=` desde «Programar seguimiento» en Conversaciones. */
  readonly conversacionId = input<string | null>(null);
  /** `?seguimiento=nuevo`: llega con el formulario abierto. */
  readonly abrirAlInicio = input(false);

  protected readonly items = signal<Seguimiento[]>([]);
  protected readonly nextCursor = signal<string | null>(null);
  protected readonly cargando = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly hecho = signal<string | null>(null);
  protected readonly soloAbiertos = signal(true);
  protected readonly ahora = signal(Date.now());

  protected readonly conversacion = signal<Conversacion>({ estado: 'buscando' });

  protected readonly altaAbierta = signal(false);
  protected readonly texto = signal('');
  protected readonly fecha = signal('');
  protected readonly atajo = signal<AtajoFecha>('manana');
  protected readonly asignarConsola = signal(true);
  protected readonly altaEnVuelo = signal<AltaEnVuelo | null>(null);

  protected readonly enVuelo = signal<CambioEnVuelo | null>(null);
  protected readonly confirmando = signal<{ id: string; accion: AccionSeguimiento } | null>(null);
  protected readonly cambiandoFecha = signal<string | null>(null);
  protected readonly nuevaFecha = signal('');
  /** Lo que se está guardando ahora: el botón muestra su verbo en curso al instante. */
  protected readonly ocupado = signal<{ id: string | null; accion: AccionSeguimiento | 'ALTA' } | null>(null);

  protected readonly trabajando = computed(() => this.ocupado() !== null);
  /** Con algo en vuelo o incierto no se empieza otra cosa: no se pisan dos escrituras. */
  protected readonly bloqueado = computed(() => this.trabajando() || !!this.enVuelo() || !!this.altaEnVuelo());

  /** Lo cerrado se oculta aunque el servidor lo mande, si se pidió solo lo abierto. */
  protected readonly visibles = computed(() => {
    const lista = this.soloAbiertos() ? this.items().filter(estaAbierto) : this.items();
    return [...lista].sort(porVencimiento);
  });

  protected readonly vencidos = computed(() => this.items().filter((s) => estaVencido(s, this.ahora())).length);

  private readonly campoQue = viewChild<ElementRef<HTMLTextAreaElement>>('que');
  private peticion = 0;

  constructor() {
    // Cambia la persona (o la URL): todo vuelve a empezar.
    effect(() => {
      const contacto = this.contactoId();
      untracked(() => {
        this.items.set([]);
        this.nextCursor.set(null);
        this.enVuelo.set(null);
        this.altaEnVuelo.set(null);
        this.confirmando.set(null);
        void this.cargar(false, contacto);
      });
    });
    effect(() => {
      const desdeUrl = this.conversacionId();
      const telefono = this.telefono();
      untracked(() => void this.resolverConversacion(desdeUrl, telefono));
    });
    effect(() => {
      if (this.abrirAlInicio()) untracked(() => this.abrirAlta());
    });
  }

  // ------------------------------------------------------------------ lectura

  async cargar(mas = false, contacto = this.contactoId()): Promise<void> {
    if (mas && !this.nextCursor()) return;
    const peticion = ++this.peticion;
    this.cargando.set(true);
    this.ahora.set(Date.now());
    try {
      const pagina = await this.api.listar({
        contacto,
        abiertos: this.soloAbiertos(),
        cursor: mas ? this.nextCursor()! : undefined,
      });
      // Una respuesta tardía de otra consulta no pisa la vigente.
      if (peticion !== this.peticion || contacto !== this.contactoId()) return;
      this.items.set(mas ? juntar(this.items(), pagina.items) : pagina.items);
      this.nextCursor.set(pagina.next_cursor);
    } catch (e) {
      if (peticion !== this.peticion) return;
      // Sin conversación con el bot no hay seguimientos: no es un error que mostrar.
      if (e instanceof HttpErrorResponse && e.status === 404) {
        this.items.set([]);
        this.nextCursor.set(null);
      } else {
        this.error.set(errorSeguimiento(e));
      }
    } finally {
      if (peticion === this.peticion) this.cargando.set(false);
    }
  }

  protected alternarCerrados(): void {
    this.soloAbiertos.update((v) => !v);
    void this.cargar();
  }

  private async resolverConversacion(desdeUrl: string | null, telefono: string | null): Promise<void> {
    if (desdeUrl) {
      this.conversacion.set({ estado: 'lista', id: desdeUrl });
      return;
    }
    if (!telefono) {
      this.conversacion.set({ estado: 'ninguna' });
      return;
    }
    this.conversacion.set({ estado: 'buscando' });
    try {
      const c = await this.api.conversacionDe(telefono);
      if (telefono !== this.telefono() || this.conversacionId()) return;
      this.conversacion.set(c ? { estado: 'lista', id: c.conversation_id } : { estado: 'ninguna' });
    } catch (e) {
      this.conversacion.set({ estado: 'error', mensaje: errorSeguimiento(e) });
    }
  }

  // ------------------------------------------------------------------ alta

  protected abrirAlta(): void {
    this.altaAbierta.set(true);
    this.hecho.set(null);
    if (!this.fecha()) this.elegirAtajo('manana');
    afterNextRender(() => this.campoQue()?.nativeElement.focus(), { injector: this.injector });
  }

  protected cerrarAlta(): void {
    this.altaAbierta.set(false);
    this.texto.set('');
    this.fecha.set('');
    this.atajo.set('manana');
  }

  protected elegirAtajo(atajo: AtajoFecha): void {
    this.atajo.set(atajo);
    if (atajo === 'manana') this.fecha.set(mananaALas9(new Date()));
    if (atajo === 'semana') this.fecha.set(enUnaSemana(new Date()));
  }

  protected fechaAMano(valor: string): void {
    this.fecha.set(valor);
    this.atajo.set('otra');
  }

  async crear(): Promise<void> {
    if (this.trabajando() || this.enVuelo()) return;
    let intento = this.altaEnVuelo();
    if (!intento) {
      const c = this.conversacion();
      const vencimiento = instanteFuturo(this.fecha(), Date.now());
      const evidencia = this.texto().trim();
      if (c.estado !== 'lista') {
        this.error.set('No encontramos la conversación de esta persona con el bot.');
        return;
      }
      if (!evidencia) {
        this.error.set('Escribe qué hay que hacer.');
        return;
      }
      if (!vencimiento) {
        this.error.set('Elige una fecha que todavía no haya pasado.');
        return;
      }
      intento = {
        clave: nuevoId(),
        cuerpo: {
          source_operation_id: nuevoId(),
          conversation_id: c.id,
          responsable: this.asignarConsola() ? CONSOLA : null,
          vencimiento,
          evidencia,
        },
      };
    }
    this.ocupado.set({ id: null, accion: 'ALTA' });
    this.error.set(null);
    this.hecho.set(null);
    try {
      const creado = await this.api.crear(intento.cuerpo, intento.clave);
      this.altaEnVuelo.set(null);
      this.items.update((lista) => juntar(lista, [creado]));
      this.ahora.set(Date.now());
      this.cerrarAlta();
      this.hecho.set(`Seguimiento guardado para el ${this.cuando(creado.vencimiento)}.`);
    } catch (e) {
      this.altaEnVuelo.set(esIncierto(e) ? intento : null);
      this.error.set(esIncierto(e) ? null : errorSeguimiento(e));
    } finally {
      this.ocupado.set(null);
    }
  }

  // ------------------------------------------------------------------ cambios

  /**
   * Una acción sobre un seguimiento. Cerrar pasa antes por la confirmación en línea; cambiar la
   * fecha abre su campo. Con un cambio incierto, solo se puede repetir ese mismo.
   */
  async actuar(s: Seguimiento, accion: AccionSeguimiento, confirmado = false): Promise<void> {
    const previo = this.enVuelo();
    if (this.trabajando() || this.altaEnVuelo()) return;
    if (previo && (previo.id !== s.id || previo.accion !== accion)) return;
    if (!previo) {
      if (PIDE_CONFIRMACION.has(accion) && !confirmado) {
        this.confirmando.set({ id: s.id, accion });
        return;
      }
      if (accion === 'CAMBIAR_FECHA' && this.cambiandoFecha() !== s.id) {
        this.cambiandoFecha.set(s.id);
        this.nuevaFecha.set(aEntradaLocal(s.vencimiento));
        return;
      }
    }
    let intento = previo;
    if (!intento) {
      let vencimiento: string | undefined;
      if (accion === 'CAMBIAR_FECHA') {
        const instante = instanteFuturo(this.nuevaFecha(), Date.now());
        if (!instante) {
          this.error.set('Elige una fecha que todavía no haya pasado.');
          return;
        }
        vencimiento = instante;
      }
      intento = { id: s.id, accion, clave: nuevoId(), cuerpo: construirCambio(s, accion, vencimiento) };
    }
    this.ocupado.set({ id: s.id, accion });
    this.error.set(null);
    this.hecho.set(null);
    try {
      const nuevo = await this.api.cambiar(intento.id, intento.cuerpo, intento.clave);
      this.enVuelo.set(null);
      this.confirmando.set(null);
      this.cambiandoFecha.set(null);
      this.items.update((lista) => lista.map((x) => (x.id === nuevo.id ? nuevo : x)));
      this.ahora.set(Date.now());
      this.hecho.set(textoHecho(accion));
    } catch (e) {
      const incierto = esIncierto(e);
      this.enVuelo.set(incierto ? intento : null);
      this.confirmando.set(null);
      this.error.set(incierto ? null : errorSeguimiento(e));
      // Otra persona se adelantó: se muestra cómo quedó, sin reintentar.
      if (e instanceof HttpErrorResponse && e.status === 409) {
        this.cambiandoFecha.set(null);
        await this.cargar();
      }
    } finally {
      this.ocupado.set(null);
    }
  }

  // ------------------------------------------------------------------ vista

  protected acciones(s: Seguimiento): AccionSeguimiento[] {
    return accionesDisponibles(s);
  }

  protected vencido(s: Seguimiento): boolean {
    return estaVencido(s, this.ahora());
  }

  protected ocupadoCon(s: Seguimiento, accion: AccionSeguimiento): boolean {
    const o = this.ocupado();
    return o?.id === s.id && o.accion === accion;
  }

  protected textoAccion(a: AccionSeguimiento): string {
    return TEXTO_ACCION[a];
  }

  protected textoEnCurso(a: AccionSeguimiento): string {
    return TEXTO_ACCION_EN_CURSO[a];
  }

  protected estadoLegible(s: Seguimiento): string {
    switch (s.estado) {
      case 'PENDIENTE':
        return 'Sin responsable';
      case 'ASIGNADA':
        return esDeLaConsola(s) ? 'Lo atiende la consola' : 'Lo atiende otra persona';
      case 'RESUELTA':
        return 'Hecho';
      case 'CANCELADA':
        return 'Cancelado';
    }
  }

  protected tono(s: Seguimiento): TonoEtiqueta {
    if (this.vencido(s)) return 'mal';
    switch (s.estado) {
      case 'PENDIENTE':
        return 'aviso';
      case 'ASIGNADA':
        return esDeLaConsola(s) ? 'info' : 'neutro';
      case 'RESUELTA':
        return 'ok';
      case 'CANCELADA':
        return 'neutro';
    }
  }

  protected cuando(iso: string): string {
    const d = new Date(iso);
    return Number.isNaN(d.getTime()) ? '—' : FECHA.format(d);
  }
}

function textoHecho(accion: AccionSeguimiento): string {
  switch (accion) {
    case 'TOMAR':
      return 'Ahora lo atiende la consola del equipo.';
    case 'SOLTAR':
      return 'Quedó sin responsable.';
    case 'HECHO':
      return 'Marcado como hecho.';
    case 'CANCELAR':
      return 'Seguimiento cancelado.';
    case 'CAMBIAR_FECHA':
      return 'Fecha cambiada.';
  }
}

function juntar(actuales: Seguimiento[], nuevos: Seguimiento[]): Seguimiento[] {
  const mapa = new Map(actuales.map((s) => [s.id, s]));
  for (const s of nuevos) mapa.set(s.id, s);
  return [...mapa.values()];
}

function porVencimiento(a: Seguimiento, b: Seguimiento): number {
  return Date.parse(a.vencimiento) - Date.parse(b.vencimiento) || a.id.localeCompare(b.id);
}
