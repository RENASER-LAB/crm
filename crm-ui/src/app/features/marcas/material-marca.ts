import { Component, computed, inject, input, resource, signal } from '@angular/core';
import {
  AjustesBiblioteca,
  DatosMaterial,
  ETIQUETA_TIPO,
  FiltroMaterial,
  LIMITES_MATERIAL,
  Material,
  MaterialApi,
  PaginaMaterial,
  TECHOS_MB,
  TipoMaterial,
  errorDeArchivo,
  errorDeDatos,
  errorDeMaterial,
  pesoLegible,
  tipoDeArchivo,
} from '../../core/material/material-api';
import { Marca } from '../../core/marcas/marcas';
import { palabrasDeTexto } from '../../shared/error-http';
import { EstadoVacio } from '../../shared/ui/estado-vacio';
import { Etiqueta } from '../../shared/ui/etiqueta';

interface Editor {
  /** `null` = pieza nueva. */
  id: string | null;
  tipo: TipoMaterial;
  nombre: string;
  descripcion: string;
  palabras: string;
  enlaceUrl: string;
  archivo: File | null;
}

const TECHOS_INICIALES: AjustesBiblioteca = {
  maxImagenMb: TECHOS_MB.imagen, maxAudioMb: TECHOS_MB.audio, maxVideoMb: TECHOS_MB.video, maxPdfMb: TECHOS_MB.pdf, textoEnvio: null,
};

/**
 * Pestaña «Material» de una marca (spec 040, C6): lo que el bot puede mandar cuando alguien pide una ficha, un audio o un enlace.
 * Se sube arrastrando el archivo; la pieza sale cuando el mensaje trae una de sus palabras clave. No se borra: se desactiva.
 */
@Component({
  selector: 'app-material-marca',
  imports: [Etiqueta, EstadoVacio],
  template: `
    <div class="barra">
      <div class="filtros" role="group" aria-label="Filtrar material">
        <label class="sr-only" for="m-q">Buscar</label>
        <input id="m-q" type="search" name="q" placeholder="Buscar por nombre o palabra" [value]="filtro().q"
               (change)="cambiarFiltro({ q: $any($event.target).value })" />
        <label class="sr-only" for="m-tipo">Tipo</label>
        <select id="m-tipo" name="tipo" (change)="cambiarFiltro({ tipo: $any($event.target).value })">
          <option value="">Todos los tipos</option>
          @for (t of tipos; track t) { <option [value]="t" [selected]="filtro().tipo === t">{{ etiquetas[t] }}</option> }
        </select>
        <label class="sr-only" for="m-estado">Estado</label>
        <select id="m-estado" name="estado" (change)="cambiarFiltro({ estado: $any($event.target).value })">
          <option value="activas" [selected]="filtro().estado === 'activas'">Activas</option>
          <option value="inactivas" [selected]="filtro().estado === 'inactivas'">Inactivas</option>
          <option value="todas" [selected]="filtro().estado === 'todas'">Todas</option>
        </select>
      </div>
      @if (!marca().archivada) {
        <button type="button" id="agregar-enlace" (click)="nuevoEnlace()">Agregar enlace</button>
      }
    </div>

    @if (!marca().archivada && !editor()) {
      <div class="zona" [class.encima]="encima()" id="zona-subida"
           (dragover)="$event.preventDefault(); encima.set(true)" (dragleave)="encima.set(false)" (drop)="soltar($event)">
        <p>Arrastra aquí un archivo o
          <label class="elegir">elígelo<input type="file" class="sr-only" name="archivo" (change)="elegir($event)" /></label>
        </p>
        <p class="muted peque">{{ resumenTopes() }}</p>
      </div>
    }

    @if (editor(); as e) {
      <form class="card editor" novalidate (submit)="$event.preventDefault(); guardar()" [attr.aria-label]="e.id ? 'Cambiar pieza' : 'Pieza nueva'">
        <p class="muted peque">
          {{ etiquetas[e.tipo] }}
          @if (e.archivo) { · {{ e.archivo.name }} ({{ peso(e.archivo.size) }}) }
        </p>
        <label class="campo"><span>Nombre</span>
          <input type="text" name="nombre" [maxLength]="limites.nombre" [value]="e.nombre" (input)="poner('nombre', $any($event.target).value)" />
        </label>
        @if (e.tipo === 'ENLACE') {
          <label class="campo"><span>Enlace</span>
            <input type="url" name="enlaceUrl" placeholder="https://" [maxLength]="limites.enlace" [value]="e.enlaceUrl"
                   (input)="poner('enlaceUrl', $any($event.target).value)" />
          </label>
        } @else if (e.id) {
          <label class="campo"><span>Reemplazar el archivo (opcional)</span>
            <input type="file" name="archivoNuevo" (change)="reemplazar($event)" />
          </label>
        }
        <label class="campo"><span>Descripción (opcional)</span>
          <input type="text" name="descripcion" [maxLength]="limites.descripcion" [value]="e.descripcion"
                 (input)="poner('descripcion', $any($event.target).value)" />
        </label>
        <label class="campo"><span>Palabras clave</span>
          <input type="text" name="palabras" placeholder="ficha, brochure, precios" [value]="e.palabras"
                 (input)="poner('palabras', $any($event.target).value)" />
          <small class="muted">Separadas por comas, hasta {{ limites.palabras }}. La pieza sale cuando el mensaje trae una de ellas.</small>
        </label>
        @if (error(); as m) { <p class="error" role="alert">{{ m }}</p> }
        <div class="acciones">
          <button type="submit" class="primary" [disabled]="ocupado()">{{ ocupado() ? 'Guardando…' : 'Guardar' }}</button>
          <button type="button" (click)="cerrar()" [disabled]="ocupado()">Cancelar</button>
        </div>
      </form>
    } @else if (error(); as m) {
      <p class="error" role="alert">{{ m }}</p>
    }

    @if (lista.error() && !lista.hasValue()) {
      <p class="card vacio error" role="alert">
        No se pudo cargar el material. <button type="button" (click)="lista.reload()">Reintentar</button>
      </p>
    } @else if (!lista.hasValue()) {
      <p class="card vacio" role="status">Cargando el material…</p>
    } @else {
      <ul class="lista" aria-label="Material de la marca">
        @for (m of lista.value().items; track m.id) {
          <li class="card fila" [attr.data-material]="m.nombre">
            <div class="cuerpo">
              <b class="nombre">{{ m.nombre }}</b>
              <span class="muted peque">{{ etiquetas[m.tipo] }}@if (m.bytes) { · {{ peso(m.bytes) }} }</span>
              <app-etiqueta [texto]="m.activo ? 'Activa' : 'Inactiva'" [tono]="m.activo ? 'ok' : 'neutro'" />
              @if (m.palabras.length) { <span class="muted peque palabras">{{ m.palabras.join(' · ') }}</span> }
            </div>
            <div class="acciones">
              <button type="button" (click)="vista.set(vista() === m.id ? null : m.id)" [attr.aria-expanded]="vista() === m.id">
                {{ vista() === m.id ? 'Ocultar' : 'Ver' }}
              </button>
              @if (!marca().archivada) {
                <button type="button" (click)="editar(m)">Editar</button>
                <button type="button" (click)="alternar(m)" [disabled]="ocupado()">{{ m.activo ? 'Desactivar' : 'Activar' }}</button>
              }
            </div>
            @if (vista() === m.id) {
              <div class="previa" [attr.data-previa]="m.id">
                @switch (m.tipo) {
                  @case ('IMAGEN') { <img [src]="url(m)" [alt]="m.nombre" /> }
                  @case ('VIDEO') { <video controls preload="metadata" [src]="url(m)"></video> }
                  @case ('AUDIO') { <audio controls preload="metadata" [src]="url(m)"></audio> }
                  @case ('PDF') { <a [href]="url(m)" target="_blank" rel="noopener">Abrir el PDF</a> }
                  @default { <a [href]="m.enlaceUrl" target="_blank" rel="noopener noreferrer">{{ m.enlaceUrl }}</a> }
                }
                @if (m.descripcion) { <p class="muted peque">{{ m.descripcion }}</p> }
              </div>
            }
          </li>
        } @empty {
          <li>
            <app-estado-vacio titulo="Todavía no hay material"
              texto="Sube una ficha, un audio o un enlace y el bot lo manda cuando alguien lo pida." />
          </li>
        }
      </ul>
      @if (paginas() > 1) {
        <div class="acciones pie" role="group" aria-label="Páginas">
          <button type="button" (click)="irA(filtro().pagina - 1)" [disabled]="filtro().pagina === 0">Anterior</button>
          <span class="muted peque">Página {{ filtro().pagina + 1 }} de {{ paginas() }}</span>
          <button type="button" (click)="irA(filtro().pagina + 1)" [disabled]="filtro().pagina + 1 >= paginas()">Siguiente</button>
        </div>
      }
    }

    <details class="card ajustes" id="ajustes-biblioteca">
      <summary>Topes y mensaje de envío</summary>
      <form novalidate (submit)="$event.preventDefault(); guardarAjustes()">
        <p class="muted peque">Cada tope puede bajar, no subir más que el máximo de WhatsApp (se muestra entre paréntesis).</p>
        <div class="topes">
          @for (t of topes; track t.clave) {
            <label class="campo"><span>{{ t.titulo }} (máx. {{ t.techo }} MB)</span>
              <input type="number" [name]="t.clave" min="1" [max]="t.techo" [value]="borrador()[t.clave]"
                     (input)="ponerAjuste(t.clave, $any($event.target).valueAsNumber)" />
            </label>
          }
        </div>
        <label class="campo"><span>Línea antes de enviar (opcional)</span>
          <input type="text" name="textoEnvio" [maxLength]="limites.textoEnvio" [value]="borrador().textoEnvio ?? ''"
                 (input)="ponerAjuste('textoEnvio', $any($event.target).value)" />
        </label>
        @if (errorAjustes(); as m) { <p class="error" role="alert">{{ m }}</p> }
        @if (avisoAjustes(); as m) { <p role="status">{{ m }}</p> }
        <button type="submit" [disabled]="ocupado() || marca().archivada">Guardar topes</button>
      </form>
    </details>
  `,
  styles: `
    :host { display: grid; gap: var(--e-3); }
    .sr-only { position: absolute; width: 1px; height: 1px; overflow: hidden; clip-path: inset(50%); white-space: nowrap; }
    .barra { display: flex; flex-wrap: wrap; gap: var(--e-2); justify-content: space-between; align-items: center; }
    .filtros { display: flex; flex-wrap: wrap; gap: var(--e-2); }
    .zona { border: 1px dashed var(--borde-fuerte); border-radius: var(--r-md); padding: var(--e-4); text-align: center; }
    .zona.encima { background: var(--superficie-2); border-color: var(--acento); }
    .zona p { margin: 0; }
    .elegir { color: var(--acento-texto); text-decoration: underline; cursor: pointer; }
    .elegir:focus-within { outline: 2px solid var(--acento); outline-offset: 2px; }
    .editor { display: grid; gap: var(--e-2); padding: var(--e-4); }
    .campo { display: grid; gap: 0.25rem; min-width: 0; }
    .acciones { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; }
    .lista { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--e-2); }
    .fila { display: flex; flex-wrap: wrap; gap: var(--e-3); align-items: center; justify-content: space-between; padding: var(--e-3) var(--e-4); }
    .cuerpo { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: baseline; min-width: 0; flex: 1 1 14rem; }
    .nombre { overflow-wrap: anywhere; }
    .palabras { flex-basis: 100%; }
    .previa { flex-basis: 100%; display: grid; gap: var(--e-2); }
    .previa img, .previa video { max-width: min(100%, 24rem); border-radius: var(--r-sm); }
    .peque { font-size: var(--fs-sm); }
    .pie { justify-content: center; }
    .topes { display: grid; grid-template-columns: repeat(auto-fit, minmax(9rem, 1fr)); gap: var(--e-2); margin-bottom: var(--e-2); }
    .ajustes { padding: var(--e-3) var(--e-4); }
    .ajustes summary { cursor: pointer; font-weight: 600; }
    .ajustes form { display: grid; gap: var(--e-2); margin-top: var(--e-2); }
    .error { color: var(--peligro); margin: 0; }
  `,
})
export class MaterialMarca {
  private readonly api = inject(MaterialApi);

  readonly marca = input.required<Marca>();

  protected readonly limites = LIMITES_MATERIAL;
  protected readonly etiquetas = ETIQUETA_TIPO;
  protected readonly tipos: TipoMaterial[] = ['IMAGEN', 'VIDEO', 'AUDIO', 'PDF', 'ENLACE'];
  protected readonly topes = [
    { clave: 'maxImagenMb', titulo: 'Imagen', techo: TECHOS_MB.imagen },
    { clave: 'maxAudioMb', titulo: 'Audio', techo: TECHOS_MB.audio },
    { clave: 'maxVideoMb', titulo: 'Video', techo: TECHOS_MB.video },
    { clave: 'maxPdfMb', titulo: 'PDF', techo: TECHOS_MB.pdf },
  ] as const;
  protected readonly peso = pesoLegible;

  protected readonly filtro = signal<FiltroMaterial>({ tipo: '', estado: 'activas', q: '', pagina: 0 });
  protected readonly editor = signal<Editor | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly vista = signal<string | null>(null);
  protected readonly encima = signal(false);
  private readonly cambiosAjustes = signal<Partial<AjustesBiblioteca>>({});
  protected readonly errorAjustes = signal<string | null>(null);
  protected readonly avisoAjustes = signal<string | null>(null);

  protected readonly lista = resource<PaginaMaterial, { id: string; f: FiltroMaterial }>({
    params: () => ({ id: this.marca().id, f: this.filtro() }),
    loader: ({ params }) => this.api.listar(params.id, params.f),
  });
  private readonly ajustes = resource({ params: () => this.marca().id, loader: ({ params }) => this.api.ajustes(params) });

  /** Los topes vigentes de la marca; mientras no llegan, los techos de WhatsApp. */
  protected readonly vigentes = computed<AjustesBiblioteca>(() => (this.ajustes.hasValue() ? this.ajustes.value() : TECHOS_INICIALES));
  protected readonly borrador = computed<AjustesBiblioteca>(() => ({ ...this.vigentes(), ...this.cambiosAjustes() }));
  protected readonly resumenTopes = computed(() => {
    const a = this.vigentes();
    return `Imagen hasta ${a.maxImagenMb} MB · video ${a.maxVideoMb} MB · audio ${a.maxAudioMb} MB · PDF ${a.maxPdfMb} MB`;
  });
  protected readonly paginas = computed(() => {
    if (!this.lista.hasValue()) return 1;
    const v = this.lista.value();
    return Math.max(1, Math.ceil(v.total / (v.tamano || 20)));
  });

  protected cambiarFiltro(c: Partial<FiltroMaterial>): void {
    this.filtro.update((f) => ({ ...f, ...c, pagina: 0 }));
  }

  protected irA(pagina: number): void {
    this.filtro.update((f) => ({ ...f, pagina }));
  }

  protected url(m: Material): string {
    return this.api.urlArchivo(this.marca().id, m.id);
  }

  protected nuevoEnlace(): void {
    this.abrir({ id: null, tipo: 'ENLACE', nombre: '', descripcion: '', palabras: '', enlaceUrl: '', archivo: null });
  }

  protected soltar(ev: DragEvent): void {
    ev.preventDefault();
    this.encima.set(false);
    const a = ev.dataTransfer?.files?.[0];
    if (a) this.recibir(a);
  }

  protected elegir(ev: Event): void {
    const campo = ev.target as HTMLInputElement;
    const a = campo.files?.[0];
    campo.value = '';
    if (a) this.recibir(a);
  }

  private recibir(a: File): void {
    const mal = errorDeArchivo(a, this.vigentes());
    if (mal) {
      this.error.set(mal);
      return;
    }
    this.abrir({
      id: null, tipo: tipoDeArchivo(a)!, nombre: a.name.replace(/\.[^.]+$/, '').slice(0, LIMITES_MATERIAL.nombre),
      descripcion: '', palabras: '', enlaceUrl: '', archivo: a,
    });
  }

  protected reemplazar(ev: Event): void {
    const campo = ev.target as HTMLInputElement;
    const a = campo.files?.[0] ?? null;
    if (a) {
      const mal = errorDeArchivo(a, this.vigentes());
      const tipoActual = this.editor()?.tipo;
      if (mal || tipoDeArchivo(a) !== tipoActual) {
        this.error.set(mal ?? `El archivo nuevo debe ser del mismo tipo: ${ETIQUETA_TIPO[tipoActual!].toLowerCase()}.`);
        campo.value = '';
        return;
      }
    }
    this.error.set(null);
    this.editor.update((e) => (e ? { ...e, archivo: a } : e));
  }

  protected editar(m: Material): void {
    this.abrir({
      id: m.id, tipo: m.tipo, nombre: m.nombre, descripcion: m.descripcion ?? '', palabras: m.palabras.join(', '),
      enlaceUrl: m.enlaceUrl ?? '', archivo: null,
    });
  }

  private abrir(e: Editor): void {
    this.error.set(null);
    this.editor.set(e);
  }

  protected cerrar(): void {
    this.editor.set(null);
    this.error.set(null);
  }

  protected poner(campo: 'nombre' | 'descripcion' | 'palabras' | 'enlaceUrl', valor: string): void {
    this.editor.update((e) => (e ? { ...e, [campo]: valor } : e));
  }

  protected async guardar(): Promise<void> {
    const e = this.editor();
    if (!e || this.ocupado()) return;
    const datos: DatosMaterial = {
      tipo: e.tipo, nombre: e.nombre, descripcion: e.descripcion, palabras: palabrasDeTexto(e.palabras),
      enlaceUrl: e.enlaceUrl, archivo: e.archivo,
    };
    const mal = errorDeDatos(datos);
    if (mal) {
      this.error.set(mal);
      return;
    }
    this.ocupado.set(true);
    this.error.set(null);
    try {
      if (e.id) await this.api.editar(this.marca().id, e.id, datos);
      else await this.api.crear(this.marca().id, datos);
      this.editor.set(null);
      this.lista.reload();
    } catch (x) {
      this.error.set(errorDeMaterial(x));
    } finally {
      this.ocupado.set(false);
    }
  }

  protected async alternar(m: Material): Promise<void> {
    this.ocupado.set(true);
    this.error.set(null);
    try {
      if (m.activo) await this.api.desactivar(this.marca().id, m.id);
      else await this.api.activar(this.marca().id, m.id);
      this.lista.reload();
    } catch (x) {
      this.error.set(errorDeMaterial(x));
    } finally {
      this.ocupado.set(false);
    }
  }

  protected ponerAjuste(clave: keyof AjustesBiblioteca, valor: string | number): void {
    this.avisoAjustes.set(null);
    this.cambiosAjustes.update((c) => ({ ...c, [clave]: valor }));
  }

  protected async guardarAjustes(): Promise<void> {
    const a = this.borrador();
    for (const t of this.topes) {
      const v = a[t.clave];
      if (!Number.isInteger(v) || v < 1 || v > t.techo) {
        this.errorAjustes.set(`El tope de ${t.titulo.toLowerCase()} va de 1 a ${t.techo} MB.`);
        return;
      }
    }
    this.ocupado.set(true);
    this.errorAjustes.set(null);
    try {
      await this.api.guardarAjustes(this.marca().id, { ...a, textoEnvio: (a.textoEnvio ?? '').trim() || null });
      this.cambiosAjustes.set({});
      this.avisoAjustes.set('Guardado.');
      this.ajustes.reload();
    } catch (x) {
      this.errorAjustes.set(errorDeMaterial(x));
    } finally {
      this.ocupado.set(false);
    }
  }
}
