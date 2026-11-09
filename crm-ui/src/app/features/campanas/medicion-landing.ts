import { Component, computed, effect, inject, input, output, signal, untracked } from '@angular/core';
import { RouterLink } from '@angular/router';
import { CampanasApi, CamposInvalidos, Medicion, PixelesMeta, VarianteDetalle } from '../../core/campanas/campanas-api';
import {
  FilaEtapa,
  conPalabraPixel,
  MAX_ETAPAS,
  MAX_NOMBRE,
  MAX_NOMBRE_EVENTO,
  errorDePixel,
  errorDePrefijo,
  haceCuanto,
  momentoLibre,
  revisarEtapas,
} from '../../core/campanas/medicion';
import { errorLegible } from '../../core/eventos/gestion-eventos';

const ESCRIBIR = '__escribir__';
const SIN_PIXEL = '';

/** La página (versión) y la medición guardada (revisión) de lo que se ve: si cambian, cambió algo de fondo. */
export function firmaDe(m: Pick<Medicion, 'version' | 'revision'>): string {
  return `${m.version ?? ''}|${m.revision ?? ''}`;
}

/**
 * «Medición en Meta y en el CRM» (specs/025), entre el Paso 3 y el Paso 4 de la página de la landing.
 *
 * Landing subida: el Pixel (el de la página, fijo; o uno elegido de la cuenta de Meta del CRM), dónde está publicada,
 * el prefijo y hasta 7 etapas con «Cuándo cuenta». Se guarda en el CRM y se aplica en la próxima visita, sin volver a
 * pegar nada en Systeme.io. Landing del generador: lo que informó al publicar, sin editarlo (se cambia en el generador).
 */
@Component({
  selector: 'app-medicion-landing',
  imports: [RouterLink],
  template: `
    @if (medicion(); as m) {
      <div class="cabeza">
        <p class="paso-num">Medición <span class="nuevo">Nuevo</span></p>
        <h2 id="t-medir">Medición en Meta y en el CRM</h2>
        <p class="ayuda">Elige qué momentos de la página quieres medir. Cada uno llega a Meta y al CRM con el mismo nombre,
          así puedes comparar las cifras. Los cambios se aplican en la próxima visita, sin volver a pegar nada en Systeme.io.</p>
      </div>

      @if (m.tipo === 'GENERADOR') {
        <div class="tarjeta">
          <h3>Pixel de Meta</h3>
          @if (m.generador; as g) {
            @if (g.pixelId) {
              <p class="pixel"><strong>{{ m.pixelNombre || 'Pixel' }}</strong><code>{{ g.pixelId }}</code></p>
            }
            @if (g.modo === 'prueba' || !g.pixelId) {
              <p class="caja aviso">Esta landing no envía datos a Meta: se publicó en modo de prueba. Vuelve a publicarla
                desde el generador con el Pixel real.</p>
            }
            <p>Prefijo <code>{{ g.prefijo || 'sin prefijo' }}</code> · {{ g.etapas.length }} {{ g.etapas.length === 1 ? 'etapa' : 'etapas' }}:
              {{ nombresDelGenerador() }}.</p>
            <ol class="solo-lectura">
              @for (e of m.etapas; track e.evento) {
                <li><span class="orden" aria-hidden="true">{{ e.orden }}</span> <strong>{{ e.nombre }}</strong>
                  <small>En Meta: <code>{{ e.evento }}</code></small></li>
              }
            </ol>
          } @else {
            <p class="caja aviso">Esta versión se publicó antes de que el CRM guardara su Pixel. Vuelve a publicarla desde
              el generador para compararla con Meta.</p>
          }
        </div>
        <p class="caja">Estas etapas se cambian en el generador de landings.
          <a routerLink="/landings" [queryParams]="{ crm_variante: variante().id }">Abrir el generador</a></p>
      } @else if (!variante().versionVigente) {
        <p class="caja">Sube la página de la landing para configurar su medición.</p>
      } @else {
        <div class="tarjetas">
          <div class="tarjeta">
            <h3>Pixel de Meta</h3>
            @if (m.pixelDelHtml) {
              <p class="usa">Esta landing usa {{ nombreDe(m.pixelId) }} ({{ m.pixelId }}).</p>
              <span class="estado" data-tono="info">Viene en la página</span>
              @if (m.pixelesDelHtml.length > 1) {
                <p class="ayuda">La página inicia {{ m.pixelesDelHtml.length }} Pixel: {{ m.pixelesDelHtml.join(', ') }}. Las etapas llegan a todos.</p>
              }
              @if (noLoVe(m.pixelId)) {
                <p class="caja aviso">La cuenta de Meta del CRM no ve este Pixel: el CRM no podrá leer lo que registra. Asígnalo a
                  «Renaser Lab Backend» en Meta. La medición funciona igual.</p>
              }
              <p class="ayuda">Para usar otro Pixel, cámbialo en el diseño y sube una versión nueva.</p>
            } @else {
              <p class="caja aviso">Esta landing no tiene Pixel: elige uno para que el CRM lo agregue.</p>
              <label class="campo">
                <span>Pixel que agrega el CRM</span>
                <select (change)="elegirPixel($event)">
                  @for (p of pixeles()?.pixeles ?? []; track p.id) {
                    <option [value]="p.id" [selected]="eleccion() === p.id">{{ p.nombre || 'Pixel' }} · {{ p.id }}</option>
                  }
                  @if (pixelPropio(); as propio) {
                    <option [value]="propio" [selected]="eleccion() === propio">Pixel {{ propio }}</option>
                  }
                  <option [value]="escribir" [selected]="eleccion() === escribir">Escribir el número de otro Pixel</option>
                  <option [value]="sinPixel" [selected]="eleccion() === sinPixel">Sin Pixel: medir solo en el CRM</option>
                </select>
              </label>
              @if (eleccion() === escribir) {
                <label class="campo">
                  <span>Número del Pixel</span>
                  <input inputmode="numeric" maxlength="20" [value]="pixelEscrito()" (input)="pixelEscrito.set(valor($event)); editar()" />
                </label>
                @if (pixelEscrito() && errorPixel()) { <p class="error-campo">{{ errorPixel() }}</p> }
              }
              <p class="ayuda">{{ textoLista() }}</p>
              <p class="ayuda">Con un Pixel agregado por el CRM, también se envían a Meta la visita y la inscripción.</p>
            }
          </div>

          <div class="tarjeta">
            <h3>Dónde está publicada</h3>
            @if (m.publicada; as p) {
              <p>Publicada en <code>{{ p.dominio }}{{ p.ruta }}</code></p>
              <p class="ayuda">Última visita {{ hace(p.ultimaVisita) }}</p>
              <p>Pixel activo en la página: {{ activos(p.pixeles) }}
                @if (p.pixeles.length && m.pixelId) {
                  <span class="estado" [attr.data-tono]="coincide() ? 'ok' : 'aviso'">{{ coincide() ? 'Coincide' : 'No coincide' }}</span>
                }
              </p>
              @if (p.pixeles.length && m.pixelId && !coincide()) {
                <p class="caja aviso">La página publicada usa {{ activosConNumero(p.pixeles) }}, no {{ nombreDe(m.pixelId) }}.
                  Revisa el código de seguimiento de esa página en Systeme.io.</p>
              }
            } @else {
              <p class="ayuda">Todavía no hay visitas: revisa que el código esté pegado completo. La primera visita lo confirma.</p>
            }
          </div>
        </div>

        <label class="campo prefijo">
          <span>Prefijo de los eventos</span>
          <input [value]="prefijo()" (input)="prefijo.set(valor($event)); editar()" maxlength="24" />
          <small class="ayuda">Distingue esta landing de las demás que usan el mismo Pixel. Letras sin tilde, números y _.</small>
        </label>
        @if (errorPrefijo()) { <p class="error-campo">{{ errorPrefijo() }}</p> }

        <div class="etapas">
          <div class="cabecera">
            <h3>Etapas</h3>
            <span class="ayuda">{{ revisadas().length }} de {{ max }} · cada visita cuenta una vez por etapa</span>
          </div>
          <ol>
            @for (e of revisadas(); track e.id; let i = $index) {
              <li [class.con-error]="!!e.error">
                <div class="fila-etapa">
                  <span class="orden" aria-hidden="true">{{ i + 1 }}</span>
                  <label class="campo nombre">
                    <span>Nombre</span>
                    <input [value]="e.nombre" [attr.maxlength]="maxNombre" (input)="cambiar(e.id, { nombre: valor($event) })" />
                  </label>
                  <label class="campo momento">
                    <span>Cuándo cuenta</span>
                    <select (change)="cambiar(e.id, { disparador: valor($event) })">
                      @for (o of m.disparadores; track o.valor) {
                        <option [value]="o.valor" [disabled]="!o.disponible" [selected]="o.valor === e.disparador">
                          {{ o.etiqueta }}{{ o.disponible ? '' : ' (no está en esta página)' }}</option>
                      }
                    </select>
                  </label>
                  <button type="button" class="enlace" (click)="quitar(e.id)" [attr.aria-label]="'Quitar la etapa ' + e.nombre">Quitar</button>
                </div>
                <small class="en-meta">En Meta: <code>{{ e.evento }}</code> · {{ e.largo }}/{{ maxEvento }}</small>
                @if (e.error) { <p class="error-campo">{{ e.error }}</p> }
                @if (e.aviso) { <p class="caja aviso">{{ e.aviso }}</p> }
              </li>
            }
          </ol>
          <span class="acciones">
            <button type="button" (click)="agregar()" [disabled]="lleno()">{{ lleno() ? 'Ya tienes 7 etapas, el máximo' : '+ Agregar etapa' }}</button>
          </span>
        </div>

        @if (cambioDeFondo(); as aviso) {
          <div class="caja aviso de-fondo" role="status">
            <p>{{ aviso }}</p>
            <button type="button" class="enlace" (click)="descartar()">Descartar mis cambios</button>
          </div>
        }
        <span class="acciones">
          <button type="button" class="primario" (click)="guardar()" [disabled]="guardando()">{{ guardando() ? 'Guardando…' : 'Guardar la medición' }}</button>
          <span class="mensaje" aria-live="polite">@if (mensaje(); as x) { <span [class.error]="x.malo">{{ x.texto }}</span> }</span>
        </span>
      }
    }
  `,
  styleUrl: './campanas.css',
  styles: `
    :host { display: flex; flex-direction: column; gap: var(--e-4); }
    .cabeza { display: flex; flex-direction: column; gap: var(--e-1); }
    .cabeza .ayuda { max-width: 42rem; }
    .paso-num { display: flex; align-items: center; gap: var(--e-2); }
    .nuevo { padding: 0.05rem 0.5rem; border-radius: var(--r-full); font-size: 0.75rem; font-weight: 650; letter-spacing: 0;
      text-transform: none; background: color-mix(in srgb, var(--acento) 10%, transparent); color: var(--acento); }
    .tarjetas { display: flex; flex-wrap: wrap; gap: var(--e-3); }
    .tarjeta { flex: 1 1 18rem; min-width: 0; padding: var(--e-4); border: 1px solid var(--borde); border-radius: var(--r-md);
      background: var(--superficie-2); display: flex; flex-direction: column; gap: var(--e-2); }
    .tarjeta .estado { align-self: flex-start; }
    .tarjeta code { overflow-wrap: anywhere; }
    .pixel code { margin-left: 0.4rem; color: var(--texto-sec); }
    .prefijo { max-width: 28rem; }
    .etapas { display: flex; flex-direction: column; gap: var(--e-2); }
    .etapas ol, .solo-lectura { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: var(--e-2); }
    .etapas li { padding: var(--e-3); border: 1px solid var(--borde); border-radius: var(--r-md); display: flex; flex-direction: column; gap: var(--e-1); }
    .etapas li.con-error { border-color: color-mix(in srgb, var(--peligro) 45%, var(--borde)); }
    .fila-etapa { display: flex; flex-wrap: wrap; align-items: flex-end; gap: var(--e-2) var(--e-3); }
    .fila-etapa .nombre { flex: 1 1 12rem; }
    .fila-etapa .momento { flex: 1 1 14rem; }
    .orden { display: inline-grid; place-items: center; flex: none; width: 1.6rem; height: 1.6rem; border-radius: 50%;
      background: var(--c-100); font-weight: 700; font-size: 0.875rem; align-self: center; }
    .solo-lectura li { display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-1) var(--e-2); }
    .en-meta { color: var(--texto-sec); overflow-wrap: anywhere; }
    .error-campo { color: var(--peligro); font-size: 0.875rem; }
    button.primario { background: var(--acento); border-color: var(--acento); color: var(--sobre-acento, #fff); }
    .de-fondo { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: var(--e-1) var(--e-3); }
    .de-fondo p { margin: 0; flex: 1 1 20rem; }
  `,
})
export class MedicionLanding {
  private readonly api = inject(CampanasApi);

  readonly variante = input.required<VarianteDetalle>();
  /** La landing releída después de guardar. */
  readonly guardada = output<VarianteDetalle>();

  protected readonly max = MAX_ETAPAS;
  protected readonly maxNombre = MAX_NOMBRE;
  protected readonly maxEvento = MAX_NOMBRE_EVENTO;
  protected readonly escribir = ESCRIBIR;
  protected readonly sinPixel = SIN_PIXEL;

  protected readonly medicion = computed<Medicion | null>(() => this.variante().medicion ?? null);
  protected readonly pixeles = signal<PixelesMeta | null>(null);
  protected readonly prefijo = signal('');
  protected readonly filas = signal<FilaEtapa[]>([]);
  /** El Pixel elegido cuando la página no trae uno: un número, «escribir» o «sin Pixel». */
  protected readonly eleccion = signal<string>(SIN_PIXEL);
  protected readonly pixelEscrito = signal('');
  protected readonly guardando = signal(false);
  protected readonly mensaje = signal<{ texto: string; malo: boolean } | null>(null);
  /**
   * Se cambió algo sin guardar (QA F-02): la página vuelve a pedir la landing (cada 3 s mientras se revisa, al
   * relanzar la revisión, al descartar un hallazgo o al aprobar) y lo que llega no debe pisar lo que se edita.
   */
  protected readonly editado = signal(false);
  /** Mientras se editaba, se subió otra página o se guardó otra medición: se avisa y lo editado se conserva. */
  protected readonly cambioDeFondo = signal<string | null>(null);
  private siguiente = 1;
  private pedidaLista = false;
  /** La página y la medición guardada que se cargaron en el editor (`firmaDe`). */
  private base: string | null = null;
  /** Cuántas veces se editó: lo que se edita mientras se guarda no se da por guardado. */
  private ediciones = 0;

  protected readonly revisadas = computed(() => revisarEtapas(this.prefijo(), this.filas(), this.medicion()?.disparadores ?? []));
  protected readonly lleno = computed(() => this.filas().length >= MAX_ETAPAS);
  protected readonly errorPrefijo = computed(() => errorDePrefijo(this.prefijo()));
  protected readonly errorPixel = computed(() => (this.eleccion() === ESCRIBIR ? errorDePixel(this.pixelEscrito()) : ''));
  /** Un Pixel guardado que no está en la lista de la cuenta (se escribió a mano). */
  protected readonly pixelPropio = computed(() => {
    const m = this.medicion();
    if (!m || m.pixelDelHtml || !m.pixelId) return null;
    return (this.pixeles()?.pixeles ?? []).some((p) => p.id === m.pixelId) ? null : m.pixelId;
  });
  protected readonly coincide = computed(() => {
    const m = this.medicion();
    return !!m?.pixelId && !!m.publicada?.pixeles.includes(m.pixelId);
  });
  protected readonly nombresDelGenerador = computed(() => (this.medicion()?.generador?.etapas ?? []).map((e) => e.nombre).join(', '));
  protected readonly textoLista = computed(() => {
    const p = this.pixeles();
    if (!p) return 'Cargando la lista de Pixel de la cuenta de Meta del CRM…';
    if (p.estado === 'OK') return 'La lista sale de la cuenta de Meta del CRM.';
    if (p.estado === 'SIN_TOKEN') return 'Falta conectar la cuenta de Meta del CRM: escribe el número del Pixel.';
    return 'No se pudo leer la lista de Pixel de Meta: escribe el número del Pixel.';
  });

  constructor() {
    // Lo guardado (o lo propuesto) se copia al editor cada vez que llega una medición nueva del CRM, salvo que
    // haya cambios sin guardar: esos se conservan (QA F-02).
    effect(() => {
      const m = this.medicion();
      untracked(() => this.recibir(m));
    });
  }

  protected valor(e: Event): string {
    return (e.target as HTMLInputElement | HTMLSelectElement).value;
  }

  /** «el Pixel de Alto Rendimiento», con el nombre de Meta si el CRM lo ve; si no, «el Pixel». */
  protected nombreDe(id: string | null | undefined): string {
    const m = this.medicion();
    const nombre = (m?.pixelId === id ? m?.pixelNombre : null) ?? this.pixeles()?.pixeles.find((p) => p.id === id)?.nombre;
    return `el ${conPalabraPixel(nombre) ?? 'Pixel'}`;
  }

  /** La cuenta de Meta del CRM no ve este Pixel (solo si se pudo leer la lista). */
  protected noLoVe(id: string | null | undefined): boolean {
    const p = this.pixeles();
    return !!id && p?.estado === 'OK' && !p.pixeles.some((x) => x.id === id);
  }

  protected activos(ids: string[]): string {
    if (!ids.length) return 'no se pudo leer';
    return ids.map((id) => this.pixeles()?.pixeles.find((p) => p.id === id)?.nombre ?? (this.medicion()?.pixelId === id ? this.medicion()?.pixelNombre : null) ?? id).join(', ');
  }

  protected activosConNumero(ids: string[]): string {
    return ids.map((id) => {
      const nombre = this.pixeles()?.pixeles.find((p) => p.id === id)?.nombre;
      return nombre ? `el ${conPalabraPixel(nombre)} (${id})` : `el Pixel ${id}`;
    }).join(' y ');
  }

  protected hace(iso: string): string {
    return haceCuanto(iso, new Date());
  }

  protected elegirPixel(e: Event): void {
    this.eleccion.set(this.valor(e));
    this.editar();
  }

  protected cambiar(id: number, cambio: Partial<FilaEtapa>): void {
    this.filas.update((fs) => fs.map((f) => (f.id === id ? { ...f, ...cambio } : f)));
    this.editar();
  }

  protected quitar(id: number): void {
    this.filas.update((fs) => fs.filter((f) => f.id !== id));
    this.editar();
  }

  protected agregar(): void {
    if (this.lleno()) return;
    const disparador = momentoLibre(this.filas(), this.medicion()?.disparadores ?? []);
    this.filas.update((fs) => [...fs, { id: this.siguiente++, nombre: 'Nueva etapa', disparador, antes: null }]);
    this.editar();
  }

  /** Hay cambios sin guardar. */
  protected editar(): void {
    this.ediciones++;
    this.editado.set(true);
    this.mensaje.set(null);
  }

  /** Deja lo editado y vuelve a lo guardado (o a lo propuesto para la página de ahora). */
  protected descartar(): void {
    this.editado.set(false);
    this.cambioDeFondo.set(null);
    this.mensaje.set(null);
    this.cargar(this.medicion());
  }

  protected async guardar(): Promise<void> {
    const v = this.variante();
    const hayErrores = !!this.errorPrefijo() || !!this.errorPixel() || this.revisadas().some((e) => !!e.error);
    if (hayErrores) {
      this.mensaje.set({ texto: 'Corrige lo marcado en rojo antes de guardar.', malo: true });
      return;
    }
    const m = this.medicion();
    const pixelId = m?.pixelDelHtml ? null : this.eleccion() === ESCRIBIR ? this.pixelEscrito().trim() : this.eleccion() || null;
    const ediciones = this.ediciones;
    this.guardando.set(true);
    try {
      const nueva = await this.api.guardarMedicion(v.id, {
        pixelId,
        prefijo: this.prefijo().trim(),
        etapas: this.filas().map((f) => ({ nombre: f.nombre.trim(), disparador: f.disparador })),
      });
      // Lo guardado es lo de ahora: la medición que vuelve se carga en el editor, salvo que se haya seguido editando.
      if (this.ediciones === ediciones) this.editado.set(false);
      this.cambioDeFondo.set(null);
      if (nueva.medicion) this.base = firmaDe(nueva.medicion);
      this.guardada.emit(nueva);
      this.mensaje.set({ texto: 'Guardado. Se aplica en la próxima visita, sin volver a pegar nada en Systeme.io.', malo: false });
    } catch (e) {
      const texto = e instanceof CamposInvalidos ? Object.values(e.campos).join(' ') : errorLegible(e, 'No se pudo guardar la medición.');
      this.mensaje.set({ texto, malo: true });
    } finally {
      this.guardando.set(false);
    }
  }

  /**
   * Llega la medición del CRM. Sin cambios sin guardar, se carga en el editor. Con cambios, se conservan: solo se
   * actualiza qué etapas ya tienen datos (para avisar al cambiarles el nombre) y, si mientras tanto se subió otra
   * página o se guardó otra medición, se avisa. «Cuándo cuenta» se revisa siempre contra la página de ahora.
   */
  private recibir(m: Medicion | null): void {
    if (!m || m.tipo !== 'SUBIDA') {
      // Ahora la mide el generador (o ya no hay medición): no queda nada que editar en el CRM.
      this.editado.set(false);
      this.cambioDeFondo.set(null);
      return;
    }
    if (!this.editado()) {
      this.cargar(m);
      return;
    }
    const firma = firmaDe(m);
    if (firma !== this.base) {
      const otraPagina = this.base?.split('|')[0] !== firma.split('|')[0];
      this.cambioDeFondo.set(otraPagina
        ? 'La página de la landing cambió mientras editabas: hay una versión nueva. Tus cambios siguen aquí: revisa lo '
          + `marcado en rojo antes de guardar, o descártalos para ver ${m.configurada ? 'la medición guardada' : 'la que se propone para la página nueva'}.`
        : 'Se guardó otra medición de esta landing mientras editabas (quizá desde otra pestaña). Tus cambios siguen aquí: '
          + 'si los guardas, reemplazan a esa; si los descartas, ves la guardada.');
      this.base = firma;
    }
    if (m.configurada) {
      const conDatos = new Map(m.etapas.map((e) => [e.evento, !!e.conDatos]));
      this.filas.update((fs) => fs.map((f) => (f.antes && conDatos.get(f.antes.evento) && !f.antes.conDatos
        ? { ...f, antes: { ...f.antes, conDatos: true } } : f)));
    }
  }

  private cargar(m: Medicion | null): void {
    if (!m || m.tipo !== 'SUBIDA') return;
    this.base = firmaDe(m);
    this.cambioDeFondo.set(null);
    this.prefijo.set(m.prefijo ?? '');
    this.siguiente = 1;
    this.filas.set(m.etapas.map((e) => ({
      id: this.siguiente++,
      nombre: e.nombre,
      disparador: e.disparador,
      antes: m.configurada ? { evento: e.evento, conDatos: !!e.conDatos } : null,
    })));
    this.eleccion.set(m.pixelDelHtml ? SIN_PIXEL : m.pixelId ?? SIN_PIXEL);
    if (!this.pedidaLista) {
      this.pedidaLista = true;
      void this.api.pixelesMeta()
        .then((p) => {
          this.pixeles.set(p);
          // Sin medición guardada y sin Pixel en la página, se propone el primero de la cuenta (si no se eligió ya otro).
          const actual = this.medicion();
          if (actual && !actual.pixelDelHtml && !actual.configurada && !actual.pixelId && p.pixeles.length && !this.eleccion()
            && !this.editado()) {
            this.eleccion.set(p.pixeles[0].id);
          }
        })
        .catch(() => this.pixeles.set({ estado: 'NO_RESPONDE', pixeles: [] }));
    }
  }
}
