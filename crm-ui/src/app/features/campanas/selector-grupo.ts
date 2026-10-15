import { Component, computed, effect, inject, input, output, signal, untracked } from '@angular/core';
import { AsignacionGrupo, GrupoWhatsapp, GruposApi, leerErrorGrupo } from '../../core/grupos/grupos-api';
import { GrupoForm } from '../settings/grupo-form';

/**
 * El selector «Grupo de WhatsApp» de una campaña o de un evento (spec 013). La campaña manda sobre el evento;
 * sin ninguno, el bot usa el grupo general. Elegir guarda al instante (con la palabra «Guardando…»), salvo en el
 * alta, donde la campaña todavía no existe: ahí solo avisa lo elegido (`elegido`) y quien la crea lo asigna.
 *
 * «+ Nuevo grupo» abre el mismo formulario de Ajustes aquí mismo; el grupo creado queda elegido.
 */
@Component({
  selector: 'app-selector-grupo',
  imports: [GrupoForm],
  template: `
    <div class="selector">
      <label class="campo">
        <span class="etiqueta">Grupo de WhatsApp</span>
        <select (change)="elegir($any($event.target).value)" [disabled]="cargando() || guardando()">
          <option value="" [selected]="!actual()">{{ tipo() === 'campana' ? 'Ninguno propio (usa el del evento o el general)' : 'Ninguno (se usa el general)' }}</option>
          @for (g of opciones(); track g.id) {
            <option [value]="g.id" [selected]="g.id === actual()">{{ g.nombre }}{{ g.activo ? '' : ' (apagado)' }}</option>
          }
        </select>
        <small class="muted" aria-live="polite">{{ ayuda() }}</small>
        @if (error(); as e) { <small class="error-campo" role="alert">{{ e }}</small> }
      </label>
      @if (!creando()) {
        <button type="button" class="enlace" (click)="creando.set(true)" [disabled]="guardando()">+ Nuevo grupo</button>
      } @else {
        <app-grupo-form (guardado)="creado($event)" (cancelado)="creando.set(false)" />
      }
    </div>
  `,
  styles: `
    :host { display: block; }
    .selector { display: grid; gap: var(--e-2); justify-items: start; }
    .campo { display: grid; gap: var(--e-1); width: 100%; max-width: 28rem; }
    .campo small { font-size: var(--fs-xs); }
    .error-campo { color: var(--mal-texto); font-weight: 550; }
    .selector app-grupo-form { width: 100%; max-width: 36rem; }
  `,
})
export class SelectorGrupo {
  private readonly api = inject(GruposApi);

  readonly tipo = input.required<'campana' | 'evento'>();
  /** El id de la campaña o del evento; `null` en el alta (aún no existe). */
  readonly id = input<string | null>(null);
  /** Subió algo guardado: quien lo muestra puede volver a leer (p. ej. «Lista para publicar»). */
  readonly cambiado = output<AsignacionGrupo>();
  /** En el alta: el grupo elegido (o `null`). */
  readonly elegido = output<string | null>();

  protected readonly grupos = signal<GrupoWhatsapp[]>([]);
  protected readonly asignacion = signal<AsignacionGrupo | null>(null);
  protected readonly elegidoLocal = signal<string | null>(null);
  protected readonly cargando = signal(false);
  protected readonly guardando = signal(false);
  protected readonly creando = signal(false);
  protected readonly error = signal<string | null>(null);

  protected readonly actual = computed(() => (this.id() ? (this.asignacion()?.propioId ?? null) : this.elegidoLocal()));
  /** Los encendidos, y el elegido aunque se haya apagado (para que se vea). */
  protected readonly opciones = computed(() => {
    const actual = this.actual();
    return this.grupos().filter((g) => g.activo || g.id === actual);
  });
  protected readonly ayuda = computed(() => {
    if (this.cargando()) return 'Cargando los grupos…';
    if (this.guardando()) return 'Guardando…';
    const a = this.asignacion();
    const propio = this.grupos().find((g) => g.id === this.actual());
    if (propio && !propio.activo) return 'Ese grupo está apagado: el bot no lo manda. Elige otro o enciéndelo en Ajustes.';
    if (!this.id()) return this.actual() ? 'Quien llegue de otra ciudad recibe el de su ciudad.' : 'Sin grupo: el bot usará el del evento o el general.';
    if (a?.efectivo?.origen === 'CAMPANA') return `El bot lo manda a quien sea de su zona. ${this.nota()}`;
    if (a?.efectivo?.origen === 'EVENTO') return `Usa el del evento: ${a.efectivo.nombre}.`;
    return this.tipo() === 'campana' ? 'Sin grupo: el bot usará el general.' : 'Sin grupo: sus campañas usarán el general.';
  });

  constructor() {
    effect(() => {
      this.tipo();
      this.id();
      untracked(() => void this.cargar());
    });
  }

  private nota(): string {
    return 'Quien diga que es de otra ciudad con grupo, recibe el de su ciudad.';
  }

  async cargar(): Promise<void> {
    this.cargando.set(true);
    try {
      const id = this.id();
      const [grupos, asignacion] = await Promise.all([
        this.api.listar(),
        id ? (this.tipo() === 'campana' ? this.api.deCampana(id) : this.api.deEvento(id)) : Promise.resolve(null),
      ]);
      this.grupos.set(grupos);
      this.asignacion.set(asignacion);
      this.error.set(null);
    } catch {
      this.error.set('No pudimos cargar los grupos.');
    } finally {
      this.cargando.set(false);
    }
  }

  protected async elegir(valor: string): Promise<void> {
    const grupoId = valor || null;
    const id = this.id();
    if (!id) {
      this.elegidoLocal.set(grupoId);
      this.elegido.emit(grupoId);
      return;
    }
    await this.asignar(id, grupoId);
  }

  protected async creado(g: GrupoWhatsapp): Promise<void> {
    this.creando.set(false);
    this.grupos.update((l) => [g, ...l.filter((x) => x.id !== g.id)]);
    await this.elegir(g.id);
  }

  private async asignar(id: string, grupoId: string | null): Promise<void> {
    this.guardando.set(true);
    this.error.set(null);
    try {
      const a = this.tipo() === 'campana' ? await this.api.asignarACampana(id, grupoId) : await this.api.asignarAEvento(id, grupoId);
      this.asignacion.set(a);
      this.cambiado.emit(a);
    } catch (e) {
      const leido = leerErrorGrupo(e);
      this.error.set(leido.campos.grupoWhatsappId ?? leido.mensaje);
    } finally {
      this.guardando.set(false);
    }
  }
}
