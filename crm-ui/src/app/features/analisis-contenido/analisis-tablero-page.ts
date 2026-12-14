import { ChangeDetectionStrategy, Component, DestroyRef, computed, effect, inject, signal, untracked } from '@angular/core';
import { AnalisisContenidoApi, AvisoAnalisis, avisoDeErrorAnalisis } from '../../core/analisis-contenido/analisis-contenido-api';
import { Dias, PERIODOS_ANALISIS, Tablero } from '../../core/analisis-contenido/modelos';
import { fechaHoraLima } from '../../core/redes/formato';
import { EstadoVacio } from '../../shared/ui/estado-vacio';
import { AvisoLectura } from './aviso-lectura';
import { SelectorSegmentado } from './selector-segmentado';
import { TablaCuentas } from './tabla-cuentas';

/** Cada cuánto se vuelve a preguntar mientras hay una lectura en curso. */
export const SONDEO_LECTURA_MS = 8000;
/** Tras «Actualizar ahora», cuántas veces se pregunta aunque el servidor todavía no marque la lectura como en curso. */
const PREGUNTAS_TRAS_LANZAR = 5;
const TODAS = '';
const SIN_MARCA = '__sin_marca__';

/**
 * `/analisis-contenido`: el tablero de todas las cuentas, separado en Instagram y Facebook (spec 050, FR-018 a FR-020). Se
 * arma con lo guardado en el CRM: abrirlo no consulta a Meta. «Actualizar ahora» lanza una lectura y la pantalla se refresca
 * sola mientras dure.
 */
@Component({
  selector: 'app-analisis-tablero-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [SelectorSegmentado, AvisoLectura, TablaCuentas, EstadoVacio],
  template: `
    <header class="page-head">
      <div class="titulo">
        <h1>Análisis de contenido</h1>
        <p class="muted subtitulo">
          Qué videos y flyers le interesan más a la gente.
          @if (tablero(); as t) {
            <span class="actualizado">
              {{ t.lectura.ultimaCompleta ? 'Actualizado: ' + hora(t.lectura.ultimaCompleta) : 'Todavía no hay una lectura completa' }}
            </span>
          }
        </p>
      </div>
      <div class="acciones">
        <button
          type="button"
          class="actualizar"
          [attr.aria-disabled]="leyendo()"
          (click)="actualizarAhora()"
        >
          {{ leyendo() ? 'Leyendo…' : 'Actualizar ahora' }}
        </button>
      </div>
    </header>

    <div class="filtros">
      <app-selector-segmentado etiqueta="Periodo" [opciones]="periodos" [(valor)]="dias" />
      <label class="marca">
        <span>Marca</span>
        <select [value]="marca()" (change)="marca.set($any($event.target).value)" [disabled]="marcas().length === 0">
          <option [value]="todas" [selected]="marca() === todas">Todas las marcas</option>
          @for (m of marcas(); track m.id) {
            <option [value]="m.id" [selected]="marca() === m.id">{{ m.nombre }}</option>
          }
        </select>
      </label>
    </div>

    @if (mensaje(); as m) {
      <p class="mensaje" role="status">{{ m }}</p>
    }
    @if (aviso(); as a) {
      <p class="mensaje error-aviso" role="alert">{{ a.texto }}</p>
    }

    @if (apagado()) {
      <app-estado-vacio
        icono="metricas"
        titulo="El análisis de contenido está apagado"
        texto="Pídele a quien administra el servidor que lo encienda y vuelve a entrar."
      />
    } @else if (cargando() && !tablero()) {
      <div class="esperando" aria-busy="true">
        <span class="esqueleto"></span>
        <span class="esqueleto"></span>
        <span class="esqueleto corto"></span>
        <p class="sr-only" role="status">Cargando el análisis de contenido…</p>
      </div>
    } @else if (error() && !tablero()) {
      <div class="mensaje error-aviso" role="alert">
        <p>{{ error()!.texto }}</p>
        <button type="button" (click)="cargar()">Reintentar</button>
      </div>
    } @else if (tablero(); as t) {
      <app-aviso-lectura [lectura]="t.lectura" />

      @if (t.cuentas.length === 0) {
        @if (primeraLectura()) {
          <app-estado-vacio
            icono="reloj"
            [titulo]="t.lectura.enCurso ? 'Estamos haciendo la primera lectura' : 'Todavía no hay una lectura'"
            [texto]="
              t.lectura.enCurso
                ? 'Estamos leyendo tus cuentas de Instagram y Facebook por primera vez. Puede tardar unos minutos y esta pantalla se actualiza sola.'
                : t.lectura.problema
                  ? 'Cuando se resuelva el aviso de arriba, toca «Actualizar ahora».'
                  : 'Toca «Actualizar ahora» para leer tus cuentas de Instagram y Facebook.'
            "
          />
        } @else {
          <app-estado-vacio
            icono="redes"
            titulo="No hay cuentas para enseñar"
            texto="El CRM no encontró cuentas de Instagram ni páginas de Facebook que la clave de Meta pueda leer."
          />
        }
      } @else if (instagram().length === 0 && facebook().length === 0) {
        <app-estado-vacio icono="buscar" titulo="Ninguna cuenta es de esa marca" texto="Elige otra marca o «Todas las marcas»." />
      } @else {
        @if (instagram().length) {
          <section class="red" aria-labelledby="h-instagram">
            <h2 id="h-instagram">Instagram</h2>
            <app-tabla-cuentas red="INSTAGRAM" [filas]="instagram()" />
          </section>
        }
        @if (facebook().length) {
          <section class="red" aria-labelledby="h-facebook">
            <h2 id="h-facebook">Facebook</h2>
            <app-tabla-cuentas red="FACEBOOK" [filas]="facebook()" />
          </section>
        }
        <p class="nota">
          <strong>Interés:</strong> de cada 100 personas que vieron la publicación, cuántas la guardaron, compartieron o comentaron.
          <br />
          Facebook no da los guardados, por eso no se compara con Instagram.
        </p>
      }
    }
  `,
  styles: `
    :host {
      display: block;
      min-width: 0;
    }
    .page-head {
      align-items: flex-start;
      justify-content: space-between;
    }
    .subtitulo {
      margin: var(--e-1) 0 0;
      font-size: var(--fs-sm);
    }
    .actualizado {
      margin-left: var(--e-1);
    }
    .actualizar[aria-disabled='true'] {
      opacity: 0.45;
      cursor: default;
    }
    .actualizar:focus-visible,
    select:focus-visible {
      outline: 2px solid var(--acento);
      outline-offset: 2px;
    }
    .filtros {
      display: flex;
      flex-wrap: wrap;
      align-items: center;
      gap: var(--e-4);
      margin-bottom: var(--e-5);
    }
    .marca {
      display: inline-flex;
      align-items: center;
      gap: var(--e-2);
      font-size: var(--fs-sm);
    }
    .mensaje {
      margin: 0 0 var(--e-4);
      padding: var(--e-3) var(--e-4);
      border-radius: var(--r-md);
      border: 1px solid currentColor;
      background: var(--info-fondo);
      color: var(--info-texto);
      font-size: var(--fs-sm);
    }
    .mensaje.error-aviso {
      background: var(--mal-fondo);
      color: var(--mal-texto);
    }
    .mensaje p {
      margin: 0 0 var(--e-2);
    }
    app-aviso-lectura {
      margin-bottom: var(--e-4);
    }
    .red {
      margin-bottom: var(--e-6);
    }
    .red h2 {
      margin: 0 0 var(--e-3);
      font-size: var(--fs-lg);
    }
    .nota {
      margin: 0;
      font-size: var(--fs-sm);
      color: var(--texto-sec);
    }
    .esperando {
      display: grid;
      gap: var(--e-3);
    }
    .esqueleto.corto {
      width: 60%;
    }
    .sr-only {
      position: absolute;
      width: 1px;
      height: 1px;
      overflow: hidden;
      clip-path: inset(50%);
    }
  `,
})
export class AnalisisTableroPage {
  private readonly api = inject(AnalisisContenidoApi);

  protected readonly periodos = PERIODOS_ANALISIS.map((p) => ({ valor: p.dias, etiqueta: p.etiqueta }));
  protected readonly todas = TODAS;

  protected readonly dias = signal<Dias>(365);
  protected readonly marca = signal<string>(TODAS);
  protected readonly tablero = signal<Tablero | null>(null);
  protected readonly cargando = signal(true);
  protected readonly error = signal<AvisoAnalisis | null>(null);
  protected readonly apagado = signal(false);
  /** Lo que salió de «Actualizar ahora»: lanzada, ya había una, o por qué falló. */
  protected readonly mensaje = signal<string | null>(null);
  protected readonly aviso = signal<AvisoAnalisis | null>(null);
  protected readonly lanzando = signal(false);

  private peticion = 0;
  private temporizador: ReturnType<typeof setTimeout> | null = null;
  private preguntasRestantes = 0;

  /** Mientras se lanza o el servidor dice que hay una lectura corriendo, el botón espera. */
  protected readonly leyendo = computed(() => this.lanzando() || this.tablero()?.lectura.enCurso === true);
  protected readonly primeraLectura = computed(() => {
    const t = this.tablero();
    return t != null && t.lectura.ultimaCompleta == null;
  });

  /** Las marcas de las cuentas que hay, más «Sin marca» si alguna no la tiene. */
  protected readonly marcas = computed(() => {
    const cuentas = this.tablero()?.cuentas ?? [];
    const porId = new Map<string, string>();
    for (const c of cuentas) if (c.marca) porId.set(c.marca.id, c.marca.nombre);
    const lista = [...porId].map(([id, nombre]) => ({ id, nombre })).sort((a, b) => a.nombre.localeCompare(b.nombre, 'es'));
    if (cuentas.some((c) => !c.marca)) lista.push({ id: SIN_MARCA, nombre: 'Sin marca' });
    return lista;
  });

  private readonly visibles = computed(() => {
    const m = this.marca();
    const cuentas = this.tablero()?.cuentas ?? [];
    if (m === TODAS) return cuentas;
    return cuentas.filter((c) => (m === SIN_MARCA ? c.marca == null : c.marca?.id === m));
  });
  protected readonly instagram = computed(() => this.visibles().filter((c) => c.red === 'INSTAGRAM'));
  protected readonly facebook = computed(() => this.visibles().filter((c) => c.red === 'FACEBOOK'));

  constructor() {
    inject(DestroyRef).onDestroy(() => this.detenerSondeo());
    // Cambiar el periodo vuelve a pedir el tablero; la primera vez también.
    effect(() => {
      this.dias();
      untracked(() => void this.cargar());
    });
  }

  protected hora(instante: string): string {
    return fechaHoraLima(instante);
  }

  /** Pide el tablero del periodo elegido. `silencioso`: no tapa lo que ya se ve (el sondeo). */
  protected async cargar(silencioso = false): Promise<void> {
    const esta = ++this.peticion;
    const dias = this.dias();
    if (!silencioso) this.cargando.set(true);
    this.error.set(null);
    try {
      const t = await this.api.tablero(dias);
      if (esta !== this.peticion) return;
      this.tablero.set(t);
      this.apagado.set(false);
      // Si la marca elegida ya no existe en este periodo, se vuelve a «Todas».
      if (this.marca() !== TODAS && !this.marcas().some((m) => m.id === this.marca())) this.marca.set(TODAS);
    } catch (e) {
      if (esta !== this.peticion) return;
      const aviso = avisoDeErrorAnalisis(e);
      if (aviso.codigo === 'APAGADO') this.apagado.set(true);
      // Un sondeo que falla no borra lo que ya se ve: se sigue mostrando la última lectura.
      else if (!silencioso) this.error.set(aviso);
    } finally {
      if (esta === this.peticion) {
        this.cargando.set(false);
        this.programarSondeo();
      }
    }
  }

  protected async actualizarAhora(): Promise<void> {
    if (this.leyendo()) return;
    this.lanzando.set(true);
    this.mensaje.set(null);
    this.aviso.set(null);
    try {
      const r = await this.api.actualizarAhora();
      this.mensaje.set(
        r === 'EN_CURSO'
          ? 'Ya hay una lectura en curso. Cuando termine, verás las cifras nuevas.'
          : 'Listo: empezamos a leer tus cuentas en Meta. Puede tardar unos minutos y la pantalla se actualiza sola.',
      );
      this.preguntasRestantes = PREGUNTAS_TRAS_LANZAR;
      await this.cargar(true);
    } catch (e) {
      this.aviso.set(avisoDeErrorAnalisis(e));
    } finally {
      this.lanzando.set(false);
    }
  }

  private programarSondeo(): void {
    this.detenerSondeo();
    const enCurso = this.tablero()?.lectura.enCurso === true;
    if (!enCurso && this.preguntasRestantes <= 0) {
      // La lectura terminó: el aviso de «ya empezamos» deja de tener sentido.
      this.mensaje.set(null);
      return;
    }
    if (!enCurso) this.preguntasRestantes--;
    this.temporizador = setTimeout(() => void this.cargar(true), SONDEO_LECTURA_MS);
  }

  private detenerSondeo(): void {
    if (this.temporizador != null) clearTimeout(this.temporizador);
    this.temporizador = null;
  }
}
