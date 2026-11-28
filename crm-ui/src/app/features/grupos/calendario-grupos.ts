import { Component, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { GrupoWhatsapp, GruposApi } from '../../core/grupos/grupos-api';
import {
  Publicacion, PublicacionAGuardar, PublicacionesApi, TipoPublicacion, diasDeLaSemana, errorDePublicacion, esEditable, etiquetaDeEstado,
  lunesDe, redaccionesLimpias, sumarDias, validarPublicacion,
} from '../../core/grupos/publicaciones-api';
import { formatoDia } from '../../shared/fechas';
import { nuevoId } from '../../shared/id';
import { Etiqueta, TonoEtiqueta } from '../../shared/ui/etiqueta';
import { Redacciones } from '../../shared/ui/redacciones';
import { SelectorPieza } from '../marcas/selector-pieza';

/** El borrador del formulario: la hora y el día van separados porque así los pide la pantalla. */
interface Borrador {
  id: string | null;
  revision: number;
  grupoId: string;
  fecha: string;
  hora: string;
  tipo: TipoPublicacion;
  redacciones: string[];
  materialId: string | null;
}

const TONOS: Record<Publicacion['estado'], TonoEtiqueta> = {
  PROGRAMADA: 'info', ENTREGADA: 'acento', PUBLICADA: 'ok', SIN_MARCAR: 'aviso', CANCELADA: 'neutro', SIN_ADMIN: 'aviso', FALLIDA: 'mal',
};
const TIPOS: Record<TipoPublicacion, string> = { TEXTO: 'Texto', IMAGEN: 'Imagen', AUDIO: 'Audio' };
const hoy = (): string => {
  const d = new Date();
  return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}`;
};

/**
 * «Calendario de grupos» de una campaña (spec 044, G1 y G2): lo que se publica en cada grupo de WhatsApp, por semana.
 * Con el publicador asistido encendido, el bot le entrega a cada administradora el mensaje a su hora y ella lo pega en el grupo.
 * Apagado, nada sale: el equipo lo copia a mano. Mover una publicación es editar su día y hora.
 */
@Component({
  selector: 'app-calendario-grupos',
  imports: [Etiqueta, Redacciones, SelectorPieza],
  template: `
    <section class="calendario" aria-label="Calendario de grupos">
      <p class="fila" data-estado-publicador>
        <b>El publicador asistido está {{ activo() ? 'encendido' : 'apagado' }}.</b>
        <button type="button" (click)="alternarPublicador()" [disabled]="ocupado()">{{ activo() ? 'Apagar' : 'Encender' }}</button>
        @if (!activo()) { <span class="muted">Apagado, nada sale: cópialas a mano.</span> }
      </p>
      @if (gruposSinAdmin().length) {
        <p class="aviso" data-aviso-sin-admin role="status">
          Sin administradora: {{ gruposSinAdmin().join(', ') }}. Agrégala en Ajustes, en la ficha del grupo, o esas publicaciones no saldrán.
        </p>
      }

      <div class="fila barra">
        <button type="button" (click)="mover(-7)">‹ Semana anterior</button>
        <button type="button" (click)="semanaActual.set(lunesDe(hoy()))">Hoy</button>
        <button type="button" (click)="mover(7)">Semana siguiente ›</button>
        <span class="muted">{{ rotulo() }}</span>
        <select name="filtro-grupo" aria-label="Filtrar por grupo" (change)="filtrar($any($event.target).value)">
          <option value="" [selected]="!filtro()">Todos los grupos</option>
          @for (g of grupos(); track g.id) { <option [value]="g.id" [selected]="g.id === filtro()">{{ g.nombre }}</option> }
        </select>
      </div>

      @if (errorCarga(); as e) {
        <div class="fila"><p role="alert">{{ e }}</p><button type="button" (click)="cargar()">Reintentar</button></div>
      } @else if (cargando() && !cargado()) {
        <p class="muted" role="status">Cargando el calendario…</p>
      } @else {
        @if (!publicaciones().length) { <p class="muted">Esta semana no hay publicaciones.</p> }
        <ol class="dias">
          @for (d of dias(); track d) {
            <li [attr.data-dia]="d" [class.vacio]="!deDia(d).length">
              <h4>{{ nombreDia(d) }}</h4>
              <ul>
                @for (p of deDia(d); track p.id) {
                  <li class="pub" [attr.data-publicacion]="p.id">
                    <div class="cabeza">
                      <b>{{ hora(p) }}</b> <span>{{ p.grupoNombre }}</span> <span class="muted">{{ tipos[p.tipo] }}</span>
                      <app-etiqueta [texto]="estado(p)" [tono]="tono(p)" />
                    </div>
                    <p class="texto">{{ p.redacciones[0] }}</p>
                    @if (confirmandoCancelar() === p.id) {
                      <div class="fila" role="group" aria-label="Confirmar">
                        <span>¿Cancelar esta publicación?</span>
                        <button type="button" (click)="confirmandoCancelar.set(null)">No</button>
                        <button type="button" class="primary" (click)="cancelar(p)" [disabled]="ocupado()">Sí, cancelar</button>
                      </div>
                    } @else if (duplicando(); as dup) {
                      @if (dup.id === p.id) {
                        <div class="fila" role="group" aria-label="Duplicar">
                          <input type="date" name="duplicar-fecha" [value]="dup.fecha" (input)="ponerDuplicado('fecha', $any($event.target).value)" />
                          <input type="time" name="duplicar-hora" [value]="dup.hora" (input)="ponerDuplicado('hora', $any($event.target).value)" />
                          <button type="button" (click)="duplicando.set(null)">No</button>
                          <button type="button" class="primary" (click)="duplicar(dup)" [disabled]="ocupado() || !dup.fecha || !dup.hora">Duplicar aquí</button>
                        </div>
                      }
                    } @else {
                      <div class="fila acciones">
                        @if (editable(p)) { <button type="button" (click)="editar(p)" [disabled]="ocupado()">Editar</button> }
                        <button type="button" (click)="duplicando.set({ id: p.id, fecha: fecha(p), hora: hora(p) })" [disabled]="ocupado()">Duplicar</button>
                        @if (p.estado !== 'CANCELADA' && p.estado !== 'PUBLICADA') { <button type="button" (click)="confirmandoCancelar.set(p.id)" [disabled]="ocupado()">Cancelar</button> }
                      </div>
                    }
                  </li>
                }
              </ul>
            </li>
          }
        </ol>
      }

      @if (borrador(); as b) {
        <form class="formulario" (submit)="$event.preventDefault(); guardar()" [attr.aria-label]="b.id ? 'Editar publicación' : 'Programar una publicación'">
          <div class="fila">
            <label>Grupo
              <select name="grupo" (change)="poner('grupoId', $any($event.target).value)">
                <option value="" [selected]="!b.grupoId">Elige…</option>
                @for (g of grupos(); track g.id) { <option [value]="g.id" [selected]="g.id === b.grupoId">{{ g.nombre }}</option> }
              </select>
            </label>
            <label>Día <input type="date" name="fecha" [value]="b.fecha" (input)="poner('fecha', $any($event.target).value)" /></label>
            <label>Hora <input type="time" name="hora" [value]="b.hora" (input)="poner('hora', $any($event.target).value)" /></label>
            <label>Tipo
              <select name="tipo" (change)="poner('tipo', $any($event.target).value)">
                @for (t of tiposLista; track t) { <option [value]="t" [selected]="t === b.tipo">{{ tipos[t] }}</option> }
              </select>
            </label>
          </div>
          @if (b.tipo !== 'TEXTO' && marcaId(); as marca) {
            <app-selector-pieza [marcaId]="marca" [tipos]="[b.tipo]" [valor]="b.materialId" (cambio)="poner('materialId', $event)" />
          }
          <app-redacciones [valores]="b.redacciones" [etiqueta]="b.tipo === 'IMAGEN' ? 'Pie de la imagen' : 'Mensaje'" (cambio)="poner('redacciones', $event)" />
          @for (p of problemas(); track p) { <p class="error" role="status">{{ p }}</p> }
          @if (error(); as e) { <p class="error" role="alert">{{ e }}</p> }
          <div class="fila">
            <button type="button" (click)="borrador.set(null)">Cerrar</button>
            <button type="submit" class="primary" [disabled]="ocupado() || problemas().length > 0">{{ ocupado() ? 'Guardando…' : 'Guardar' }}</button>
          </div>
        </form>
      } @else {
        @if (error(); as e) { <p class="error" role="alert">{{ e }}</p> }
        <button type="button" class="primary" (click)="nueva()">Programar una publicación</button>
      }
    </section>
  `,
  styles: `
    :host { display: block; }
    .calendario { display: grid; gap: var(--e-3); }
    p { margin: 0; }
    .fila { display: flex; flex-wrap: wrap; gap: var(--e-2) var(--e-3); align-items: center; }
    .aviso { color: var(--aviso-texto); }
    .error { color: var(--peligro); }
    .dias { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--e-2); }
    .dias > li { display: grid; gap: var(--e-1); padding-top: var(--e-2); border-top: 1px solid var(--borde); }
    .dias > li.vacio { opacity: 0.6; }
    h4 { margin: 0; font-size: var(--fs-sm); text-transform: capitalize; }
    ul { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--e-2); }
    .pub { display: grid; gap: var(--e-1); padding: var(--e-2); border-radius: var(--r-md); background: var(--superficie-2); }
    .cabeza { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; }
    .texto { color: var(--texto-sec); overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    .formulario { display: grid; gap: var(--e-3); padding: var(--e-3); border: 1px solid var(--borde); border-radius: var(--r-md); }
    label { display: grid; gap: 0.25rem; font-size: var(--fs-sm); }
  `,
})
export class CalendarioGrupos {
  private readonly api = inject(PublicacionesApi);
  private readonly gruposApi = inject(GruposApi);

  readonly campanaId = input.required<string>();
  /** La marca de la campaña: de ahí salen las piezas de la biblioteca. */
  readonly marcaId = input<string | null>(null);
  /** Un día de la semana a mostrar; sin él, la de hoy. */
  readonly semana = input<string | null>(null);

  protected readonly tipos = TIPOS;
  protected readonly tiposLista = Object.keys(TIPOS) as TipoPublicacion[];
  protected readonly hoy = hoy;
  protected readonly lunesDe = lunesDe;

  protected readonly semanaActual = signal(lunesDe(hoy()));
  protected readonly filtro = signal('');
  protected readonly publicaciones = signal<Publicacion[]>([]);
  protected readonly grupos = signal<GrupoWhatsapp[]>([]);
  protected readonly activo = signal(false);
  protected readonly cargando = signal(false);
  protected readonly cargado = signal(false);
  protected readonly errorCarga = signal<string | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly borrador = signal<Borrador | null>(null);
  protected readonly confirmandoCancelar = signal<string | null>(null);
  protected readonly duplicando = signal<{ id: string; fecha: string; hora: string } | null>(null);

  protected readonly dias = computed(() => diasDeLaSemana(this.semanaActual()));
  protected readonly rotulo = computed(() => `${formatoDia(this.semanaActual())} – ${formatoDia(sumarDias(this.semanaActual(), 6))}`);
  protected readonly gruposSinAdmin = computed(() => [...new Set(this.publicaciones().filter((p) => p.estado === 'SIN_ADMIN').map((p) => p.grupoNombre))]);
  protected readonly problemas = computed(() => {
    const b = this.borrador();
    return b ? validarPublicacion(this.aGuardar(b)) : [];
  });
  /** La clave de la creación en curso: repetir el envío no la crea dos veces. */
  private claveCreacion = nuevoId();

  constructor() {
    effect(() => {
      const s = this.semana();
      if (s) untracked(() => this.semanaActual.set(lunesDe(s)));
    });
    effect(() => {
      this.campanaId();
      this.semanaActual();
      this.filtro();
      untracked(() => void this.cargar());
    });
    void this.gruposApi.listar().then((g) => this.grupos.set(g.filter((x) => x.activo))).catch(() => undefined);
  }

  protected deDia(d: string): Publicacion[] {
    return this.publicaciones().filter((p) => p.fechaHora.startsWith(d)).sort((a, b) => a.fechaHora.localeCompare(b.fechaHora));
  }
  protected nombreDia = formatoDia;
  protected fecha = (p: Publicacion): string => p.fechaHora.slice(0, 10);
  protected hora = (p: Publicacion): string => p.fechaHora.slice(11, 16);
  protected estado = (p: Publicacion): string => etiquetaDeEstado(p.estado);
  protected tono = (p: Publicacion): TonoEtiqueta => TONOS[p.estado];
  protected editable = (p: Publicacion): boolean => esEditable(p.estado);

  protected mover(dias: number): void {
    this.semanaActual.update((s) => sumarDias(s, dias));
  }
  protected filtrar(grupoId: string): void {
    this.filtro.set(grupoId);
  }

  protected async cargar(): Promise<void> {
    const desde = this.semanaActual();
    this.cargando.set(true);
    this.errorCarga.set(null);
    try {
      const c = await this.api.listar(this.campanaId(), desde, sumarDias(desde, 6), this.filtro() || undefined);
      if (desde !== this.semanaActual()) return; // se cambió de semana mientras tanto
      this.publicaciones.set(c?.publicaciones ?? []);
      this.activo.set(c?.publicadorActivo ?? false);
      this.cargado.set(true);
    } catch (e) {
      this.errorCarga.set(errorDePublicacion(e));
    } finally {
      this.cargando.set(false);
    }
  }

  protected async alternarPublicador(): Promise<void> {
    await this.correr(async () => this.activo.set((await this.api.publicador(this.campanaId(), !this.activo())).activo), false);
  }

  protected ponerDuplicado(campo: 'fecha' | 'hora', valor: string): void {
    this.duplicando.update((d) => (d ? { ...d, [campo]: valor } : d));
  }

  protected nueva(): void {
    this.claveCreacion = nuevoId();
    this.borrador.set({ id: null, revision: 0, grupoId: '', fecha: '', hora: '', tipo: 'TEXTO', redacciones: [''], materialId: null });
  }

  protected editar(p: Publicacion): void {
    this.borrador.set({ id: p.id, revision: p.revision, grupoId: p.grupoId, fecha: this.fecha(p), hora: this.hora(p), tipo: p.tipo, redacciones: [...p.redacciones], materialId: p.materialId });
  }

  protected poner<K extends keyof Borrador>(campo: K, valor: Borrador[K]): void {
    this.borrador.update((b) => (b ? { ...b, [campo]: valor, ...(campo === 'tipo' ? { materialId: null } : {}) } : b));
  }

  private aGuardar(b: Borrador): PublicacionAGuardar {
    return {
      grupoId: b.grupoId,
      fechaHora: b.fecha && b.hora ? `${b.fecha}T${b.hora}` : '',
      tipo: b.tipo,
      redacciones: redaccionesLimpias(b.redacciones),
      materialId: b.tipo === 'TEXTO' ? null : b.materialId,
    };
  }

  protected async guardar(): Promise<void> {
    const b = this.borrador();
    if (!b || this.problemas().length) return;
    await this.correr(async () => {
      const cuerpo = this.aGuardar(b);
      if (b.id) await this.api.editar(b.id, cuerpo, b.revision);
      else await this.api.crear(this.campanaId(), cuerpo, this.claveCreacion);
      this.borrador.set(null);
    });
  }

  protected async cancelar(p: Publicacion): Promise<void> {
    await this.correr(async () => {
      await this.api.cancelar(p.id, p.revision);
      this.confirmandoCancelar.set(null);
    });
  }

  protected async duplicar(d: { id: string; fecha: string; hora: string }): Promise<void> {
    await this.correr(async () => {
      await this.api.duplicar(d.id, `${d.fecha}T${d.hora}`, nuevoId());
      this.duplicando.set(null);
    });
  }

  /** Una escritura: ocupa la pantalla, dice el fallo en llano y, si salió o si alguien se adelantó, recarga la semana. */
  private async correr(accion: () => Promise<void>, recargar = true): Promise<void> {
    this.ocupado.set(true);
    this.error.set(null);
    try {
      await accion();
      if (recargar) await this.cargar();
    } catch (e) {
      this.error.set(errorDePublicacion(e));
      if (recargar) void this.cargar();
    } finally {
      this.ocupado.set(false);
    }
  }
}
