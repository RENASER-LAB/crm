import { ChangeDetectionStrategy, Component, computed, effect, inject, input, output, signal, untracked } from '@angular/core';
import { EventosStore } from '../../../core/eventos/eventos-store';
import { OpcionCampana, OpcionesCampana } from '../../../core/redes-auto/opciones-campana';
import {
  CuentaAuto,
  FalloRedesAuto,
  MODOS,
  Publicacion,
  RedesAutoApi,
  Regla,
  nombreRed,
} from '../../../core/redes-auto/redes-auto-api';
import {
  FORMULARIO_VACIO,
  FormularioRegla,
  MAX_TITULO_BOTON,
  MAX_VARIACIONES,
  aCuerpo,
  aFormulario,
  avisosDeCampana,
  validar,
  variacionesDesde,
  vistaPrevia,
} from './regla-modelo';
import { SimuladorAuto } from './simulador';

/**
 * Editor lateral de una regla (spec 014, FR-016 a FR-018): publicación o «próximo reel», palabras y cómo deben
 * coincidir, palabras que no se atienden, respuestas públicas de varias formas, mensaje privado con botón, campaña
 * y etiqueta, vista previa y simulador. Todo en palabras de la persona, en una sola columna.
 */
@Component({
  selector: 'app-auto-regla-editor',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [SimuladorAuto],
  template: `
    <form class="editor" (submit)="$event.preventDefault(); guardar()" novalidate aria-labelledby="ed-titulo">
      <header class="cab">
        <h3 id="ed-titulo">{{ regla() ? 'Cambiar la regla' : 'Nueva regla' }}</h3>
        <button type="button" class="cerrar" (click)="cancelar.emit()" aria-label="Cerrar el editor">Cerrar</button>
      </header>

      <fieldset>
        <legend>1. ¿Dónde responde?</legend>
        <label>
          <span class="etiqueta">Cuenta</span>
          <select [value]="f().cuenta" (change)="elegirCuenta($any($event.target).value)" [attr.aria-invalid]="!!errores().cuenta">
            <option value="">Elige una cuenta…</option>
            @for (c of cuentas(); track c.id) {
              <option [value]="c.id" [selected]="c.id === f().cuenta">{{ nombreCuenta(c) }}</option>
            }
          </select>
          @if (errores().cuenta; as e) { <span class="error" role="alert">{{ e }}</span> }
        </label>

        <div class="opciones" role="radiogroup" aria-label="En qué publicaciones">
          <label class="opcion">
            <input type="radio" name="alcance" value="PUBLICACION" [checked]="f().alcance === 'PUBLICACION'" (change)="poner('alcance', 'PUBLICACION')" />
            Una publicación
          </label>
          <label class="opcion">
            <input type="radio" name="alcance" value="PROXIMO" [checked]="f().alcance === 'PROXIMO'" (change)="poner('alcance', 'PROXIMO')" />
            El próximo reel que publique
          </label>
          <label class="opcion">
            <input type="radio" name="alcance" value="TODAS" [checked]="f().alcance === 'TODAS'" (change)="poner('alcance', 'TODAS')" />
            Todas las publicaciones
          </label>
        </div>

        @if (f().alcance === 'PUBLICACION') {
          <label>
            <span class="etiqueta">Publicación</span>
            <select [value]="f().publicacion" (change)="elegirPublicacion($any($event.target).value)" [disabled]="!f().cuenta || cargandoPublicaciones()" [attr.aria-invalid]="!!errores().publicacion">
              <option value="">{{ !f().cuenta ? 'Primero elige la cuenta' : cargandoPublicaciones() ? 'Cargando publicaciones…' : 'Elige una publicación…' }}</option>
              @for (p of publicaciones(); track p.id) {
                <option [value]="p.id" [selected]="p.id === f().publicacion">{{ p.titulo }}</option>
              }
            </select>
            @if (errores().publicacion; as e) { <span class="error" role="alert">{{ e }}</span> }
            @if (errorPublicaciones(); as e) { <span class="error" role="alert">{{ e }}</span> }
          </label>
        } @else if (f().alcance === 'PROXIMO') {
          <p class="nota">La regla se pega sola al siguiente reel que publiquen y la consola te lo mostrará aquí.</p>
        }
      </fieldset>

      <fieldset>
        <legend>2. ¿Qué palabras la activan?</legend>
        <label>
          <span class="etiqueta">Palabras (sepáralas con comas)</span>
          <input type="text" [value]="f().palabras" (input)="poner('palabras', $any($event.target).value)" placeholder="catálogo, precio, info" maxlength="300" [attr.aria-invalid]="!!errores().palabras" />
          @if (errores().palabras; as e) { <span class="error" role="alert">{{ e }}</span> }
        </label>
        <div class="opciones" role="radiogroup" aria-label="Cómo debe coincidir">
          @for (m of modos; track m.valor) {
            <label class="opcion">
              <input type="radio" name="modo" [value]="m.valor" [checked]="f().modo === m.valor" (change)="poner('modo', m.valor)" />
              <span>{{ m.etiqueta }}<small>{{ m.ayuda }}</small></span>
            </label>
          }
        </div>
        <label>
          <span class="etiqueta">No responder si dice (opcional)</span>
          <input type="text" [value]="f().excluir" (input)="poner('excluir', $any($event.target).value)" placeholder="no quiero, ya no" maxlength="300" />
        </label>
      </fieldset>

      <fieldset>
        <legend>3. ¿Qué responde?</legend>
        <label class="opcion">
          <input type="checkbox" [checked]="f().responderEnPublico" (change)="poner('responderEnPublico', $any($event.target).checked)" />
          Responder en el comentario, a la vista de todos
        </label>
        @if (f().responderEnPublico) {
          <label>
            <span class="etiqueta">Respuestas (una por renglón, hasta {{ maxVariaciones }})</span>
            <textarea rows="3" [value]="f().variaciones" (input)="poner('variaciones', $any($event.target).value)" placeholder="¡Te lo enviamos por mensaje privado!&#10;Revisa tus mensajes, ya te escribimos." [attr.aria-invalid]="!!errores().variaciones"></textarea>
            <span class="nota">Se elige una distinta cada vez para que Instagram no vea siempre el mismo texto. Hoy hay {{ cuantasVariaciones() }}.</span>
            @if (errores().variaciones; as e) { <span class="error" role="alert">{{ e }}</span> }
          </label>
        }

        <label class="opcion">
          <input type="checkbox" [checked]="f().mandarMensaje" (change)="poner('mandarMensaje', $any($event.target).checked)" />
          Mandar un mensaje privado
        </label>
        @if (f().mandarMensaje) {
          <label>
            <span class="etiqueta">Mensaje privado</span>
            <textarea rows="4" [value]="f().mensaje" (input)="poner('mensaje', $any($event.target).value)" placeholder="Hola, gracias por escribirnos. Aquí tienes el catálogo." [attr.aria-invalid]="!!errores().mensaje"></textarea>
            @if (errores().mensaje; as e) { <span class="error" role="alert">{{ e }}</span> }
          </label>
          <label>
            <span class="etiqueta">Botón que lleva a nuestro WhatsApp (opcional)</span>
            <input type="text" [value]="f().botonTitulo" (input)="poner('botonTitulo', $any($event.target).value)" placeholder="Ir a WhatsApp" [attr.maxlength]="maxBoton" [attr.aria-invalid]="!!errores().botonTitulo" />
            <span class="nota">Escribe lo que dirá el botón. Al tocarlo, la persona abre el chat con el código de la campaña.</span>
            @if (errores().botonTitulo; as e) { <span class="error" role="alert">{{ e }}</span> }
          </label>
        }
        @if (errores().acciones; as e) { <p class="error" role="alert">{{ e }}</p> }
      </fieldset>

      <fieldset>
        <legend>4. ¿De qué campaña es?</legend>
        <div class="opciones" role="radiogroup" aria-label="De qué campaña es">
          <label class="opcion">
            <input type="radio" name="campana-modo" value="CUENTA" [checked]="f().campanaModo === 'CUENTA'" (change)="poner('campanaModo', 'CUENTA')" />
            <span>La de cada cuenta<small>Cada cuenta ofrece su propia campaña. Es lo más seguro si la regla vale para varias cuentas.</small></span>
          </label>
          <label class="opcion">
            <input type="radio" name="campana-modo" value="EXPLICITA" [checked]="f().campanaModo === 'EXPLICITA'" (change)="poner('campanaModo', 'EXPLICITA')" />
            <span>Una en especial<small>Todas las cuentas ofrecen la misma campaña.</small></span>
          </label>
          <label class="opcion">
            <input type="radio" name="campana-modo" value="NINGUNA" [checked]="f().campanaModo === 'NINGUNA'" (change)="poner('campanaModo', 'NINGUNA')" />
            <span>Ninguna<small>La regla contesta sin ofrecer ningún evento.</small></span>
          </label>
        </div>
        @if (f().campanaModo === 'EXPLICITA') {
          <label>
            <span class="etiqueta">Campaña</span>
            <select [value]="f().campana" (change)="poner('campana', $any($event.target).value)" [attr.aria-invalid]="!!errores().campana">
              <option value="" [selected]="!f().campana">Elige una campaña…</option>
              @for (c of campanas(); track c.id) {
                <option [value]="c.id" [selected]="c.id === f().campana">{{ c.nombre }}</option>
              }
            </select>
            @if (errores().campana; as e) { <span class="error" role="alert">{{ e }}</span> }
          </label>
        }
        @if (avisos().length) {
          <ul class="avisos" role="status" aria-label="Avisos sobre la campaña">
            @for (a of avisos(); track a) { <li>{{ a }}</li> }
          </ul>
        }
        <label>
          <span class="etiqueta">Etiqueta (opcional)</span>
          <input type="text" [value]="f().etiqueta" (input)="poner('etiqueta', $any($event.target).value)" placeholder="reel-catalogo" maxlength="40" />
        </label>
      </fieldset>

      <section class="previa" aria-label="Así se verá">
        <h4>Así se verá</h4>
        <p class="burbuja entrante"><span>Una persona comenta</span>{{ previa().comentario }}</p>
        @if (previa().respuestaPublica; as r) { <p class="burbuja publica"><span>Respuesta pública</span>{{ r }}</p> }
        @if (previa().mensajePrivado; as m) {
          <p class="burbuja privada"><span>Mensaje privado</span>{{ m }}
            @if (previa().boton; as b) { <b class="boton-previa">{{ b }}</b> }
          </p>
        }
      </section>

      <app-auto-simulador [regla]="reglaParaProbar()" />

      @if (errorGuardar(); as e) { <p class="error" role="alert">{{ e }}</p> }

      <footer class="pie">
        <label class="opcion">
          <input type="checkbox" [checked]="f().activa" (change)="poner('activa', $any($event.target).checked)" />
          Regla encendida
        </label>
        <button type="button" (click)="cancelar.emit()">Cancelar</button>
        <button type="submit" class="primary" [disabled]="guardando()">
          {{ guardando() ? 'Guardando…' : regla() ? 'Guardar cambios' : 'Crear regla' }}
        </button>
      </footer>
    </form>
  `,
  styles: `
    :host { display: block; min-width: 0; }
    .editor, fieldset, label, .par { min-width: 0; }
    input:not([type='checkbox'], [type='radio']), select, textarea { width: 100%; box-sizing: border-box; }
    .opcion small, .nota, .error { overflow-wrap: anywhere; }
    .editor { display: grid; gap: var(--e-4); padding: var(--e-5); background: var(--superficie); border: 1px solid var(--borde); border-radius: var(--r-lg); animation: entra var(--dur-media) var(--ease-out); }
    @keyframes entra { from { opacity: 0; transform: translateX(8px); } }
    @media (prefers-reduced-motion: reduce) { .editor { animation-name: aparece; } @keyframes aparece { from { opacity: 0; } } }
    .cab { display: flex; justify-content: space-between; align-items: center; }
    h3 { margin: 0; font-size: var(--fs-md); }
    h4 { margin: 0 0 var(--e-2); font-size: var(--fs-base); }
    fieldset { display: grid; gap: var(--e-3); margin: 0; padding: 0; border: 0; min-width: 0; }
    legend { padding: 0; margin-bottom: var(--e-2); font-weight: 650; font-size: var(--fs-base); }
    label { display: grid; gap: var(--e-1); }
    label.opcion { display: flex; align-items: flex-start; gap: var(--e-2); min-height: 2.5rem; align-items: center; cursor: pointer; }
    .opcion span { display: grid; }
    .opcion small { color: var(--texto-sec); font-size: var(--fs-xs); }
    .opciones { display: grid; gap: var(--e-1); }
    .par { display: grid; grid-template-columns: 1fr 1fr; gap: var(--e-3); }
    .avisos { list-style: none; margin: 0; padding: var(--e-2) var(--e-3); display: grid; gap: var(--e-1); border-radius: var(--r-md); background: var(--aviso-fondo, var(--info-fondo)); color: var(--aviso-texto, var(--info-texto)); font-size: var(--fs-sm); font-weight: 550; }
    textarea { min-height: 5rem; resize: vertical; }
    .nota { color: var(--texto-sec); font-size: var(--fs-xs); margin: 0; }
    .error { color: var(--mal-texto); font-size: var(--fs-sm); font-weight: 550; margin: 0; }
    [aria-invalid='true'] { border-color: var(--mal-texto); }
    .previa { padding: var(--e-4); background: var(--superficie-2); border-radius: var(--r-md); display: grid; gap: var(--e-2); }
    .burbuja { margin: 0; padding: var(--e-2) var(--e-3); border-radius: var(--r-md); max-width: 28rem; white-space: pre-wrap; overflow-wrap: anywhere; font-size: var(--fs-sm); }
    .burbuja span { display: block; font-size: var(--fs-xs); font-weight: 650; color: var(--texto-sec); }
    .entrante { background: var(--superficie); border: 1px solid var(--borde); }
    .publica { background: var(--info-fondo); color: var(--info-texto); }
    .publica span { color: inherit; }
    .privada { background: var(--acento-suave); }
    .boton-previa { display: block; margin-top: var(--e-2); padding: var(--e-2); text-align: center; border-radius: var(--r-md); background: var(--superficie); color: var(--acento-texto); font-weight: 650; }
    .pie { display: flex; flex-wrap: wrap; align-items: center; justify-content: flex-end; gap: var(--e-3); }
    .pie .opcion { margin-right: auto; }
    .cerrar { background: transparent; border-color: transparent; color: var(--texto-sec); }
  `,
})
export class ReglaEditor {
  private readonly api = inject(RedesAutoApi);
  private readonly opcionesCampana = inject(OpcionesCampana);
  private readonly eventos = inject(EventosStore);

  /** La regla a cambiar; nula = una nueva. */
  readonly regla = input<Regla | null>(null);
  readonly cuentas = input.required<readonly CuentaAuto[]>();
  readonly guardada = output<Regla>();
  readonly cancelar = output<void>();

  protected readonly modos = MODOS;
  protected readonly maxVariaciones = MAX_VARIACIONES;
  protected readonly maxBoton = MAX_TITULO_BOTON;

  protected readonly f = signal<FormularioRegla>({ ...FORMULARIO_VACIO });
  protected readonly intentado = signal(false);
  protected readonly guardando = signal(false);
  protected readonly errorGuardar = signal<string | null>(null);
  protected readonly publicaciones = signal<Publicacion[]>([]);
  protected readonly cargandoPublicaciones = signal(false);
  protected readonly errorPublicaciones = signal<string | null>(null);
  protected readonly campanas = signal<OpcionCampana[]>([]);

  /** Los errores solo se enseñan después del primer intento de guardar: nadie quiere gritos mientras escribe. */
  protected readonly errores = computed(() => (this.intentado() ? validar(this.f(), this.cuentas()) : {}));
  protected readonly previa = computed(() => vistaPrevia(this.f()));
  protected readonly avisos = computed(() => avisosDeCampana(this.f(), this.cuentas(), this.campanas()));
  protected readonly cuantasVariaciones = computed(() => variacionesDesde(this.f().variaciones).length);
  /** Para el simulador: se puede probar en cuanto hay palabras; los demás campos no cambian la coincidencia. */
  protected readonly reglaParaProbar = computed(() => {
    const f = this.f();
    if (!f.palabras.trim()) return null;
    return aCuerpo(
      {
        ...f,
        mandarMensaje: f.mandarMensaje || !f.responderEnPublico,
        mensaje: f.mensaje.trim() || 'prueba',
        variaciones: f.variaciones.trim() || 'prueba',
      },
      this.regla()?.prioridad ?? 100,
    );
  });

  constructor() {
    effect(() => {
      const r = this.regla();
      untracked(() => {
        this.f.set(r ? aFormulario(r) : { ...FORMULARIO_VACIO });
        this.intentado.set(false);
        this.errorGuardar.set(null);
        if (r?.cuenta_id) void this.cargarPublicaciones(r.cuenta_id);
        else this.publicaciones.set([]);
      });
    });
    effect(() => {
      const lista = this.eventos.eventos.value() ?? [];
      untracked(() => void this.cargarCampanas(lista));
    });
  }

  protected poner<K extends keyof FormularioRegla>(campo: K, valor: FormularioRegla[K]): void {
    this.f.update((f) => ({ ...f, [campo]: valor }));
  }

  protected elegirCuenta(id: string): void {
    this.f.update((f) => ({ ...f, cuenta: id, publicacion: '', publicacionTitulo: '' }));
    if (id) void this.cargarPublicaciones(id);
    else this.publicaciones.set([]);
  }

  protected elegirPublicacion(id: string): void {
    const p = this.publicaciones().find((x) => x.id === id);
    this.f.update((f) => ({ ...f, publicacion: id, publicacionTitulo: p?.titulo ?? '' }));
  }

  protected nombreCuenta = (c: CuentaAuto) => `${nombreRed(c.red)} · @${c.usuario}`;

  private async cargarPublicaciones(cuenta: string): Promise<void> {
    this.cargandoPublicaciones.set(true);
    this.errorPublicaciones.set(null);
    try {
      const lista = await this.api.publicaciones(cuenta);
      if (this.f().cuenta === cuenta) this.publicaciones.set(lista);
    } catch (e) {
      this.errorPublicaciones.set(`No pudimos traer las publicaciones. ${e instanceof FalloRedesAuto ? e.message : ''}`.trim());
    } finally {
      this.cargandoPublicaciones.set(false);
    }
  }

  private async cargarCampanas(eventos: readonly { id: string; nombre: string }[]): Promise<void> {
    this.campanas.set(await this.opcionesCampana.deEventos(eventos));
  }

  protected async guardar(): Promise<void> {
    this.intentado.set(true);
    if (Object.keys(validar(this.f(), this.cuentas())).length || this.guardando()) return;
    this.guardando.set(true);
    this.errorGuardar.set(null);
    try {
      const actual = this.regla();
      const cuerpo = aCuerpo(this.f(), actual?.prioridad ?? 100);
      this.guardada.emit(actual ? await this.api.cambiarRegla(actual.id, cuerpo) : await this.api.crearRegla(cuerpo));
    } catch (e) {
      this.errorGuardar.set(e instanceof FalloRedesAuto ? e.message : 'No se pudo guardar. Vuelve a intentarlo.');
    } finally {
      this.guardando.set(false);
    }
  }
}
