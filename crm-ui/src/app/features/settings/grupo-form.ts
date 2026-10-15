import { Component, ElementRef, OnInit, computed, inject, input, output, signal, viewChild, afterNextRender, Injector } from '@angular/core';
import {
  CampoGrupo,
  ErrorGrupo,
  GrupoWhatsapp,
  GruposApi,
  LIMITES,
  ciudadesDesde,
  leerErrorGrupo,
  textoDeCiudades,
} from '../../core/grupos/grupos-api';
import { nuevoId } from '../../shared/id';

/**
 * El formulario de un grupo de WhatsApp (spec 013): nuevo, o el cambio de uno que ya existe. Lo usan la tarjeta
 * de Ajustes y el «+ Nuevo grupo» de los selectores de la campaña y del evento. Guarda por sí mismo: avisa con
 * `guardado` (con el grupo ya guardado) o con `cancelado`.
 *
 * Crear lleva una Idempotency-Key que se conserva hasta que se guarda, así que repetir (doble clic, respuesta
 * perdida) no crea otro. Cambiar manda la revisión que se vio: si otra persona guardó antes, avisa y deja el texto
 * propio en pantalla.
 */
@Component({
  selector: 'app-grupo-form',
  template: `
    <form class="editor" (submit)="$event.preventDefault(); guardar()" [attr.aria-label]="grupo() ? 'Cambiar grupo' : 'Nuevo grupo'">
      @if (error(); as err) {
        @if (!tieneCampos(err)) { <p class="aviso" [class.incierto]="err.incierto" [class.mal]="!err.incierto" role="alert">{{ err.mensaje }}</p> }
      }
      <label class="campo">
        <span class="etiqueta">Nombre del grupo</span>
        <input #primerCampo type="text" [maxLength]="limites.nombre" [value]="nombre()" placeholder="Ej.: Tacna"
               (input)="escribir('nombre', $any($event.target).value)" [attr.aria-invalid]="!!error()?.campos?.nombre"
               [disabled]="guardando()" />
        <small class="muted">Para el equipo: la zona a la que sirve.</small>
        @if (error()?.campos?.nombre; as m) { <small class="error-campo">{{ m }}</small> }
      </label>
      <label class="campo">
        <span class="etiqueta">Enlace de invitación</span>
        <input type="text" inputmode="url" [maxLength]="limites.enlace" [value]="enlace()" placeholder="https://chat.whatsapp.com/…"
               (input)="escribir('enlace', $any($event.target).value)" [attr.aria-invalid]="!!error()?.campos?.enlace"
               [disabled]="guardando()" />
        <small class="muted">Pégalo como lo copiaste de WhatsApp. Se guarda limpio, sin lo que viene después del código.</small>
        @if (error()?.campos?.enlace; as m) { <small class="error-campo">{{ m }}</small> }
      </label>
      <label class="campo">
        <span class="etiqueta">Ciudades que cubre</span>
        <input type="text" [value]="ciudades()" placeholder="Ej.: Tacna, Ilo, Tarata"
               (input)="escribir('ciudades', $any($event.target).value)" [attr.aria-invalid]="!!error()?.campos?.ciudades"
               [disabled]="guardando()" />
        <small class="muted">Separadas por comas. El bot manda este grupo a quien diga que es de una de ellas.
          @if (cuantas()) { <span class="num"> Van {{ cuantas() }}.</span> }</small>
        @if (error()?.campos?.ciudades; as m) { <small class="error-campo">{{ m }}</small> }
      </label>
      <label class="marca">
        <input type="checkbox" [checked]="fuera()" (change)="fuera.set($any($event.target).checked)" [disabled]="guardando()" />
        <span>Es el grupo de quienes viven fuera del Perú</span>
      </label>
      @if (error()?.campos?.fueraDelPeru; as m) { <small class="error-campo">{{ m }}</small> }
      <div class="pie">
        <button type="button" (click)="cancelado.emit()" [disabled]="guardando()">Cancelar</button>
        <button type="submit" class="primary" [disabled]="guardando()">
          {{ guardando() ? (error()?.incierto ? 'Verificando…' : 'Guardando…') : error()?.incierto ? 'Verificar' : 'Guardar' }}
        </button>
      </div>
    </form>
  `,
  styles: `
    :host { display: block; }
    .editor {
      display: grid; gap: var(--e-3); padding: var(--e-3); border-radius: var(--r-md);
      background: var(--superficie-2); border: 1px solid var(--borde);
      /* Aparece por una acción ocasional: entra breve y casi de su tamaño, nunca desde cero (R13, 5 y 7). */
      transition: opacity var(--dur-media, 200ms) var(--ease-out, cubic-bezier(0.23, 1, 0.32, 1)),
        transform var(--dur-media, 200ms) var(--ease-out, cubic-bezier(0.23, 1, 0.32, 1));
      @starting-style { opacity: 0; transform: scale(0.97); }
    }
    @media (prefers-reduced-motion: reduce) { .editor { @starting-style { transform: none; } } }
    .aviso { margin: 0; padding: var(--e-2) var(--e-3); border-radius: var(--r-sm); font-size: var(--fs-sm); }
    .aviso.mal { background: var(--mal-fondo); color: var(--mal-texto); }
    .aviso.incierto { background: var(--aviso-fondo); color: var(--aviso-texto); }
    .campo { display: grid; gap: var(--e-1); }
    .campo small { font-size: var(--fs-xs); }
    .marca { display: flex; align-items: center; gap: var(--e-2); min-height: 2.5rem; }
    .pie { display: flex; flex-wrap: wrap; gap: var(--e-2); justify-content: flex-end; }
    [aria-invalid='true'] { border-color: var(--peligro); }
    .error-campo { color: var(--mal-texto); font-weight: 550; }
  `,
})
export class GrupoForm implements OnInit {
  private readonly api = inject(GruposApi);
  private readonly injector = inject(Injector);

  /** `null` = grupo nuevo. */
  readonly grupo = input<GrupoWhatsapp | null>(null);
  readonly guardado = output<GrupoWhatsapp>();
  readonly cancelado = output<void>();

  protected readonly limites = LIMITES;
  protected readonly nombre = signal('');
  protected readonly enlace = signal('');
  protected readonly ciudades = signal('');
  protected readonly fuera = signal(false);
  protected readonly error = signal<ErrorGrupo | null>(null);
  protected readonly guardando = signal(false);
  protected readonly cuantas = computed(() => ciudadesDesde(this.ciudades()).length);

  private readonly campoInicial = viewChild<ElementRef<HTMLInputElement>>('primerCampo');
  private clave = nuevoId();
  private revision: number | null = null;

  ngOnInit(): void {
    const g = this.grupo();
    if (g) {
      this.nombre.set(g.nombre);
      this.enlace.set(g.enlace);
      this.ciudades.set(textoDeCiudades(g.ciudades ?? []));
      this.fuera.set(!!g.fueraDelPeru);
      this.revision = g.revision;
    }
    afterNextRender(() => this.campoInicial()?.nativeElement.focus(), { injector: this.injector });
  }

  protected escribir(campo: 'nombre' | 'enlace' | 'ciudades', valor: string): void {
    this[campo].set(valor);
    // Lo que se corrige deja de marcarse; lo demás sigue a la vista.
    const err = this.error();
    if (err?.campos[campo as CampoGrupo]) {
      const campos = { ...err.campos };
      delete campos[campo as CampoGrupo];
      this.error.set({ ...err, campos });
    }
  }

  protected tieneCampos(e: ErrorGrupo): boolean {
    return Object.keys(e.campos).length > 0;
  }

  async guardar(): Promise<void> {
    if (this.guardando()) return;
    const cuerpo = {
      nombre: this.nombre().trim(),
      enlace: this.enlace().trim(),
      ciudades: ciudadesDesde(this.ciudades()),
      fueraDelPeru: this.fuera(),
    };
    const g = this.grupo();
    this.guardando.set(true);
    try {
      const guardado = g ? await this.api.cambiar(g.id, cuerpo, this.revision ?? g.revision) : await this.api.crear(cuerpo, this.clave);
      this.error.set(null);
      this.guardado.emit(guardado);
    } catch (err) {
      const leido = leerErrorGrupo(err);
      this.error.set(leido);
      if (leido.codigo === 'revision_obsoleta' && leido.actual) {
        // El texto propio sigue en el formulario: guardar otra vez es a propósito.
        this.revision = leido.actual.revision;
        this.error.set({
          ...leido,
          mensaje: 'Otra persona lo cambió mientras escribías. Tu texto sigue aquí; si igual quieres dejarlo así, pulsa «Guardar».',
        });
      } else if (leido.codigo === 'clave_reutilizada') {
        this.clave = nuevoId();
      }
    } finally {
      this.guardando.set(false);
    }
  }
}
