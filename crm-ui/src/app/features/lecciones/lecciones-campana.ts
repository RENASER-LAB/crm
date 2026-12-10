import { Component, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { Leccion, LeccionAGuardar, LeccionesApi, MAX_PREGUNTA, TipoLeccion, errorDeLeccion, validarLeccion } from '../../core/lecciones/lecciones-api';
import { redaccionesLimpias } from '../../core/grupos/publicaciones-api';
import { nuevoId } from '../../shared/id';
import { Redacciones } from '../../shared/ui/redacciones';
import { SelectorPieza } from '../marcas/selector-pieza';

interface Borrador {
  id: string | null;
  revision: number;
  tipo: TipoLeccion;
  orden: number;
  dia: number;
  hora: string;
  titulo: string;
  redacciones: string[];
  pregunta: string;
  materialId: string | null;
  plantillaRespaldo: string;
}

/**
 * «Lecciones» de una campaña (spec 044, G5 y G6): lo que le llega a cada persona por interno después de inscribirse, una
 * lección por vez, cuando responde la pregunta de la anterior. Cada lección termina con una pregunta; sin ella no se guarda.
 * El «pedido de resumen» es la lección que pide contar qué le movió el evento (para el testimonio). Nacen apagadas.
 */
@Component({
  selector: 'app-lecciones-campana',
  imports: [Redacciones, SelectorPieza],
  template: `
    <section class="lecciones" aria-label="Lecciones">
      <p class="fila" data-estado-lecciones>
        <b>Las lecciones están {{ activas() ? 'encendidas' : 'apagadas' }}.</b>
        <button type="button" (click)="alternar()" [disabled]="ocupado()">{{ activas() ? 'Apagar' : 'Encender' }}</button>
        @if (!activas()) { <span class="muted">Apagadas, a nadie le sale ninguna.</span> }
      </p>

      @if (errorCarga(); as e) {
        <div class="fila"><p role="alert">{{ e }}</p><button type="button" (click)="cargar()">Reintentar</button></div>
      } @else if (cargando() && !cargado()) {
        <p class="muted" role="status">Cargando las lecciones…</p>
      } @else {
        @if (!lecciones().length) { <p class="muted">Todavía no hay lecciones.</p> }
        <ol class="lista">
          @for (l of lecciones(); track l.id) {
            <li [attr.data-leccion]="l.id">
              <div class="cabeza">
                <b>{{ l.orden }}. {{ l.titulo }}</b>
                <span class="muted">Día {{ l.dia }} · {{ l.hora }}{{ l.tipo === 'PEDIDO_RESUMEN' ? ' · Pedido de resumen' : '' }}</span>
              </div>
              @if (confirmandoQuitar() === l.id) {
                <div class="fila" role="group" aria-label="Confirmar">
                  <span>¿Quitar esta lección?</span>
                  <button type="button" (click)="confirmandoQuitar.set(null)">No</button>
                  <button type="button" class="primary" (click)="quitar(l)" [disabled]="ocupado()">Sí, quitar</button>
                </div>
              } @else {
                <div class="fila">
                  <button type="button" (click)="editar(l)" [disabled]="ocupado()">Editar</button>
                  <button type="button" (click)="confirmandoQuitar.set(l.id)" [disabled]="ocupado()">Quitar</button>
                </div>
              }
            </li>
          }
        </ol>
      }

      @if (borrador(); as b) {
        <form class="formulario" (submit)="$event.preventDefault(); guardar()" [attr.aria-label]="b.id ? 'Editar lección' : 'Nueva lección'">
          <div class="fila">
            <label>Orden <input type="number" name="orden" min="1" max="30" [value]="b.orden" (input)="poner('orden', +$any($event.target).value)" /></label>
            <label>Día <input type="number" name="dia" min="0" [value]="b.dia" (input)="poner('dia', +$any($event.target).value)" /></label>
            <label>Hora <input type="time" name="hora" [value]="b.hora" (input)="poner('hora', $any($event.target).value)" /></label>
            <label class="ancho">Título <input type="text" name="titulo" maxlength="80" [value]="b.titulo" (input)="poner('titulo', $any($event.target).value)" /></label>
          </div>
          <p class="muted">Día: cuántos días después de inscribirse. Sale cuando la persona respondió la lección anterior; si no, se le recuerda.</p>
          <app-redacciones [valores]="b.redacciones" [etiqueta]="b.tipo === 'PEDIDO_RESUMEN' ? 'Lo que se le pide' : 'Texto de la lección'" (cambio)="poner('redacciones', $event)" />
          @if (b.tipo === 'LECCION') {
            <label>Pregunta de cierre
              <input type="text" name="pregunta" [maxLength]="maxPregunta" [value]="b.pregunta" placeholder="¿Qué precio cobras hoy?" (input)="poner('pregunta', $any($event.target).value)" />
            </label>
          }
          @if (marcaId(); as marca) { <app-selector-pieza [marcaId]="marca" [valor]="b.materialId" (cambio)="poner('materialId', $event)" /> }
          <label>Plantilla de respaldo (opcional)
            <input type="text" name="plantilla" [value]="b.plantillaRespaldo" placeholder="Nombre de la plantilla aprobada" (input)="poner('plantillaRespaldo', $any($event.target).value)" />
            <small class="muted">Se usa si pasaron más de 24 h; sin ella la lección no sale. Una de audio sale con un aviso y un botón «Recibir clase».</small>
          </label>

          <div class="previa" data-vista-previa aria-label="Vista previa">
            @if (b.materialId) { <p class="burbuja pieza">📎 Pieza de la biblioteca</p> }
            @if (b.redacciones[0]?.trim()) { <p class="burbuja">{{ b.redacciones[0] }}</p> }
            @if (b.tipo === 'LECCION' && b.pregunta.trim()) { <p class="burbuja">{{ b.pregunta }}</p> }
          </div>

          @for (p of problemas(); track p) { <p class="error" role="status">{{ p }}</p> }
          @if (error(); as e) { <p class="error" role="alert">{{ e }}</p> }
          <div class="fila">
            <button type="button" (click)="borrador.set(null)">Cerrar</button>
            <button type="submit" class="primary" [disabled]="ocupado() || problemas().length > 0">{{ ocupado() ? 'Guardando…' : 'Guardar' }}</button>
          </div>
        </form>
      } @else {
        @if (error(); as e) { <p class="error" role="alert">{{ e }}</p> }
        <div class="fila">
          <button type="button" class="primary" (click)="nueva('LECCION')">Agregar lección</button>
          <button type="button" (click)="nueva('PEDIDO_RESUMEN')">Agregar pedido de resumen</button>
        </div>
      }
    </section>
  `,
  styles: `
    :host { display: block; }
    .lecciones { display: grid; gap: var(--e-3); }
    p { margin: 0; }
    .fila { display: flex; flex-wrap: wrap; gap: var(--e-2) var(--e-3); align-items: center; }
    .lista { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--e-2); }
    .lista li { display: grid; gap: var(--e-1); padding: var(--e-2) 0; border-top: 1px solid var(--borde); }
    .cabeza { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: baseline; }
    .formulario { display: grid; gap: var(--e-3); padding: var(--e-3); border: 1px solid var(--borde); border-radius: var(--r-md); }
    label { display: grid; gap: 0.25rem; font-size: var(--fs-sm); }
    .ancho { flex: 1 1 14rem; }
    input[type='number'] { width: 5rem; }
    .previa { display: grid; gap: var(--e-1); padding: var(--e-2); border-radius: var(--r-md); background: var(--superficie-2); }
    .previa:not(:has(.burbuja)) { display: none; }
    .burbuja { padding: var(--e-2) var(--e-3); border-radius: var(--r-md); background: var(--superficie); border: 1px solid var(--borde); justify-self: start; max-width: 36ch; white-space: pre-wrap; }
    .error { color: var(--peligro); }
  `,
})
export class LeccionesCampana {
  private readonly api = inject(LeccionesApi);

  readonly campanaId = input.required<string>();
  /** La marca de la campaña: de ahí salen las piezas de la biblioteca. */
  readonly marcaId = input<string | null>(null);

  protected readonly maxPregunta = MAX_PREGUNTA;
  protected readonly activas = signal(false);
  protected readonly lecciones = signal<Leccion[]>([]);
  protected readonly cargando = signal(false);
  protected readonly cargado = signal(false);
  protected readonly errorCarga = signal<string | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly borrador = signal<Borrador | null>(null);
  protected readonly confirmandoQuitar = signal<string | null>(null);
  protected readonly problemas = computed(() => {
    const b = this.borrador();
    return b ? validarLeccion(this.aGuardar(b)) : [];
  });
  private claveCreacion = nuevoId();

  constructor() {
    effect(() => {
      this.campanaId();
      untracked(() => void this.cargar());
    });
  }

  protected async cargar(): Promise<void> {
    this.cargando.set(true);
    this.errorCarga.set(null);
    try {
      const c = await this.api.listar(this.campanaId());
      this.activas.set(c.activas);
      this.lecciones.set([...c.lecciones].sort((a, b) => a.orden - b.orden));
      this.cargado.set(true);
    } catch (e) {
      this.errorCarga.set(errorDeLeccion(e));
    } finally {
      this.cargando.set(false);
    }
  }

  protected async alternar(): Promise<void> {
    await this.correr(async () => this.activas.set((await this.api.activar(this.campanaId(), !this.activas())).activas), false);
  }

  protected nueva(tipo: TipoLeccion): void {
    this.claveCreacion = nuevoId();
    const orden = Math.min(30, Math.max(0, ...this.lecciones().map((l) => l.orden)) + 1);
    this.borrador.set({ id: null, revision: 0, tipo, orden, dia: 0, hora: '09:00', titulo: '', redacciones: [''], pregunta: '', materialId: null, plantillaRespaldo: '' });
  }

  protected editar(l: Leccion): void {
    this.borrador.set({ id: l.id, revision: l.revision, tipo: l.tipo, orden: l.orden, dia: l.dia, hora: l.hora, titulo: l.titulo, redacciones: [...l.redacciones], pregunta: l.pregunta, materialId: l.materialId, plantillaRespaldo: l.plantillaRespaldo ?? '' });
  }

  protected poner<K extends keyof Borrador>(campo: K, valor: Borrador[K]): void {
    this.borrador.update((b) => (b ? { ...b, [campo]: valor } : b));
  }

  private aGuardar(b: Borrador): LeccionAGuardar {
    return {
      orden: b.orden, dia: b.dia, hora: b.hora, tipo: b.tipo, titulo: b.titulo.trim(), redacciones: redaccionesLimpias(b.redacciones),
      pregunta: b.tipo === 'LECCION' ? b.pregunta.trim() : '', materialId: b.materialId, plantillaRespaldo: b.plantillaRespaldo.trim() || null,
    };
  }

  protected async guardar(): Promise<void> {
    const b = this.borrador();
    if (!b || this.problemas().length) return;
    await this.correr(async () => {
      const cuerpo = this.aGuardar(b);
      if (b.id) await this.api.editar(this.campanaId(), b.id, cuerpo, b.revision);
      else await this.api.crear(this.campanaId(), cuerpo, this.claveCreacion);
      this.borrador.set(null);
    });
  }

  protected async quitar(l: Leccion): Promise<void> {
    await this.correr(async () => {
      await this.api.borrar(this.campanaId(), l.id);
      this.confirmandoQuitar.set(null);
    });
  }

  /** Una escritura: ocupa la pantalla, dice el fallo en llano y recarga la lista vigente. */
  private async correr(accion: () => Promise<void>, recargar = true): Promise<void> {
    this.ocupado.set(true);
    this.error.set(null);
    try {
      await accion();
      if (recargar) await this.cargar();
    } catch (e) {
      this.error.set(errorDeLeccion(e));
      if (recargar) void this.cargar();
    } finally {
      this.ocupado.set(false);
    }
  }
}
