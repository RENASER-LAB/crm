import { Component, DestroyRef, computed, inject, signal } from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { errorLegible } from '../../core/eventos/gestion-eventos';
import { Numero, NumerosApi, etiquetaNumero } from '../../core/numeros/numeros-api';
import {
  ETIQUETA_ESTADO,
  PasoPlantilla,
  PlantillaWa,
  PlantillasApi,
  esPaso,
  hayEnRevision,
  ordenarCatalogo,
} from '../../core/plantillas/plantillas-api';
import { PlantillaEditor } from './plantilla-editor';

/** Cada cuánto se vuelve a pedir la lista mientras alguna sigue en revisión. */
export const INTERVALO_REVISION_MS = 5000;

/** Solo se vuelve a una pantalla del propio CRM: nada de redirigir a otra web. */
export function volverSeguro(url: string | null): string | null {
  return url && /^\/eventos\/[\w-]+$/.test(url) ? url : null;
}

/**
 * `/plantillas`: las plantillas de WhatsApp, como en ManyChat. Se escribe el texto, se manda a
 * revisión y se ve «En revisión → Aprobada/Rechazada» sin recargar. Las aprobadas se eligen después
 * en el flujo de mensajes de cada evento.
 *
 * `?nueva=recordatorio` abre el editor con ese punto de partida; `?volver=/eventos/…` deja un
 * enlace de regreso al evento desde el que se vino.
 */
@Component({
  selector: 'app-plantillas-page',
  imports: [PlantillaEditor, RouterLink],
  template: `
    <header class="page-head">
      <h1>Plantillas de WhatsApp</h1>
      <div class="acciones">
        <button type="button" class="con-icono" (click)="sincronizar()" [disabled]="sincronizando()">
          {{ sincronizando() ? 'Sincronizando…' : 'Sincronizar con Meta' }}
        </button>
        @if (!editorAbierto()) {
          <button type="button" class="primary" (click)="abrir(null)">Nueva plantilla</button>
        }
      </div>
      <p class="muted intro">Los mensajes que el CRM manda solo (confirmación, recordatorios, entrada, encuesta) tienen que ser
        plantillas aprobadas por Meta. Escríbela aquí, mándala a revisión y, cuando esté aprobada, elígela en el flujo del evento.</p>
      @if (volver(); as v) {
        <a class="volver" [routerLink]="v">‹ Volver al evento</a>
      }
    </header>

    @if (numeros().length > 1) {
      <div class="cuenta">
        <label for="cuenta-plantillas" class="etiqueta">Número / cuenta de WhatsApp</label>
        <select id="cuenta-plantillas" [value]="cuentaId() ?? ''" (change)="elegirCuenta($any($event.target).value)">
          @for (n of numeros(); track n.id) {
            <option [value]="n.principal ? '' : n.id" [selected]="(n.principal ? '' : n.id) === (cuentaId() ?? '')">{{ etiquetaNumero(n) }}{{ n.principal ? ' (principal)' : '' }}</option>
          }
        </select>
        <p class="muted ayuda">Cada número envía con las plantillas de su propia cuenta de Meta. Se crean y se revisan en la cuenta elegida.</p>
      </div>
    }

    <div aria-live="polite">
      @if (aviso(); as a) { <p class="aviso" [class.error]="a.malo">{{ a.texto }}</p> }
    </div>

    @if (editorAbierto()) {
      <app-plantilla-editor [preset]="preset()" [existentes]="nombres()" [cuentaId]="cuentaId()"
                            (creada)="alCrear($event)" (cerrar)="cerrarEditor()" />
    }

    @if (cargando()) {
      <div class="card lista" aria-busy="true">
        @for (i of [1, 2, 3]; track i) {
          <div class="fila esqueleto-fila"><span class="esqueleto" style="width: 40%"></span><span class="esqueleto" style="width: 75%"></span></div>
        }
      </div>
    } @else if (errorCarga()) {
      <p class="card vacio error">{{ errorCarga() }} <button type="button" (click)="cargar()">Reintentar</button></p>
    } @else if (!lista().length) {
      <div class="card vacio">
        <p><strong>Todavía no hay plantillas.</strong></p>
        <p>Pulsa «Sincronizar con Meta» para traer las que ya existen, o crea la primera.</p>
      </div>
    } @else {
      @if (enRevision()) {
        <p class="muted vigilando"><span class="punto" aria-hidden="true"></span> Meta está revisando {{ enRevision() }}
          {{ enRevision() === 1 ? 'plantilla' : 'plantillas' }}. Esta lista se actualiza sola.</p>
      }
      <ul class="card lista" aria-label="Plantillas">
        @for (p of lista(); track p.nombre + p.idioma) {
          <li class="fila" [class.nueva]="p.nombre === recienCreada()">
            <div class="cabeza">
              <code class="nombre">{{ p.nombre }}</code>
              <span class="estado" [attr.data-estado]="p.estado">
                @if (p.estado === 'EN_REVISION') { <span class="punto" aria-hidden="true"></span> }
                {{ etiqueta[p.estado] }}
              </span>
            </div>
            <p class="cuerpo">{{ p.cuerpo }}</p>
            @if (p.estado === 'RECHAZADA') {
              <p class="motivo">{{ p.motivoRechazo || 'Meta no dio un motivo.' }} Corrige el texto y créala con otro nombre.</p>
            }
            <div class="datos muted">
              <span>{{ p.categoria === 'MARKETING' ? 'Marketing' : 'Utilidad' }}</span>
              <span class="num">{{ p.variables }} {{ p.variables === 1 ? 'variable' : 'variables' }}</span>
              @if (p.botones.length) { <span>{{ p.botones.join(' · ') }}</span> }
              <span>{{ p.idioma }}</span>
              @if (p.origen === 'META') { <span>Creada en Meta</span> }
            </div>
          </li>
        }
      </ul>
    }
  `,
  styles: `
    :host { display: block; max-width: 60rem; }
    h1 { margin: 0; }
    .intro { margin: 0; flex-basis: 100%; font-size: 0.875rem; max-width: 70ch; }
    .volver { font-size: var(--fs-sm); color: var(--texto-sec); }
    .aviso { margin: 0 0 var(--e-3); font-size: var(--fs-sm); }
    .cuenta { display: grid; gap: var(--e-1); max-width: 28rem; margin-bottom: var(--e-3); }
    .cuenta select { min-height: 2.5rem; }
    .ayuda { margin: 0; font-size: var(--fs-sm); }
    app-plantilla-editor { margin-bottom: var(--e-4); }
    .vigilando { display: flex; align-items: center; gap: var(--e-2); font-size: var(--fs-sm); margin: 0 0 var(--e-3); }
    .lista { list-style: none; margin: 0; padding: 0; }
    .fila { padding: var(--e-4) var(--e-5); border-bottom: 1px solid var(--borde); display: flex; flex-direction: column; gap: var(--e-2);
            transition: background-color var(--t-normal) var(--curva); }
    .fila:last-child { border-bottom: 0; }
    .fila.nueva { background: var(--superficie-2); }
    .esqueleto-fila { gap: var(--e-3); }
    .cabeza { display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-3); justify-content: space-between; }
    .nombre { font-family: var(--mono); font-size: 0.875rem; font-weight: 600; overflow-wrap: anywhere; }
    .cuerpo { margin: 0; white-space: pre-line; font-size: 0.875rem; max-width: 70ch; color: var(--texto); }
    .motivo { margin: 0; font-size: var(--fs-sm); color: var(--mal-texto); background: var(--mal-fondo);
              padding: var(--e-2) var(--e-3); border-radius: var(--r-sm); max-width: 70ch; }
    .datos { display: flex; flex-wrap: wrap; gap: 0 var(--e-3); font-size: var(--fs-sm); }
    .datos span + span::before { content: '·'; margin-right: var(--e-3); color: var(--texto-ter); }

    .estado {
      display: inline-flex; align-items: center; gap: 0.35rem;
      padding: 0.1rem 0.5rem; border-radius: var(--r-sm); font-size: 0.875rem; font-weight: 550; white-space: nowrap;
      background: var(--c-100); color: var(--c-600);
    }
    .estado[data-estado='EN_REVISION'] { background: var(--aviso-fondo); color: var(--aviso-texto); }
    .estado[data-estado='APROBADA'] { background: var(--ok-fondo); color: var(--ok-texto); }
    .estado[data-estado='RECHAZADA'] { background: var(--mal-fondo); color: var(--mal-texto); }

    /* En revisión: un punto que late despacio. Se mueve solo la opacidad. */
    .punto { width: 0.45rem; height: 0.45rem; border-radius: var(--r-full); background: currentColor; flex: none;
             animation: latido 1.6s ease-in-out infinite; }
    .vigilando .punto { color: var(--aviso-texto); }
    @keyframes latido { 0%, 100% { opacity: 1; } 50% { opacity: 0.3; } }
    @media (prefers-reduced-motion: reduce) { .punto { animation: none; } }

    @media (max-width: 40rem) {
      .fila { padding: var(--e-3) var(--e-4); }
    }
  `,
})
export class PlantillasPage {
  private readonly api = inject(PlantillasApi);
  private readonly apiNumeros = inject(NumerosApi);
  private readonly router = inject(Router);
  private readonly ruta = inject(ActivatedRoute);

  protected readonly etiqueta = ETIQUETA_ESTADO;
  protected readonly etiquetaNumero = etiquetaNumero;
  /** Los números de WhatsApp: si hay más de uno se ofrece elegir en qué cuenta se ven y se crean las plantillas. */
  protected readonly numeros = signal<Numero[]>([]);
  /** Nulo = la cuenta de siempre (la del número principal). */
  protected readonly cuentaId = signal<string | null>(null);
  protected readonly catalogo = signal<PlantillaWa[]>([]);
  protected readonly lista = computed(() => ordenarCatalogo(this.catalogo()));
  protected readonly nombres = computed(() => this.catalogo().map((p) => p.nombre));
  protected readonly enRevision = computed(() => this.catalogo().filter((p) => p.estado === 'EN_REVISION').length);
  protected readonly cargando = signal(true);
  protected readonly errorCarga = signal<string | null>(null);
  protected readonly sincronizando = signal(false);
  protected readonly aviso = signal<{ texto: string; malo: boolean } | null>(null);
  protected readonly recienCreada = signal<string | null>(null);

  protected readonly editorAbierto = signal(false);
  protected readonly preset = signal<PasoPlantilla | null>(null);
  protected readonly volver = signal<string | null>(null);

  private temporizador: ReturnType<typeof setTimeout> | null = null;
  private destruida = false;

  constructor() {
    const q = this.ruta.snapshot.queryParamMap;
    const nueva = q.get('nueva');
    if (nueva !== null) this.abrir(esPaso(nueva) ? nueva : null);
    this.volver.set(volverSeguro(q.get('volver')));

    inject(DestroyRef).onDestroy(() => {
      this.destruida = true;
      this.parar();
    });
    void this.cargar();
    void this.cargarNumeros();
  }

  private async cargarNumeros(): Promise<void> {
    try {
      this.numeros.set(await this.apiNumeros.listar());
    } catch {
      this.numeros.set([]); // sin la lista del bot, la pantalla sigue con la cuenta de siempre
    }
  }

  protected async elegirCuenta(valor: string): Promise<void> {
    this.cuentaId.set(valor || null);
    this.catalogo.set([]);
    this.cerrarEditor();
    this.cargando.set(true);
    this.parar();
    await this.cargar();
  }

  protected abrir(p: PasoPlantilla | null): void {
    this.preset.set(p);
    this.editorAbierto.set(true);
  }

  protected cerrarEditor(): void {
    this.editorAbierto.set(false);
    // Sin el ?nueva=, recargar la página no vuelve a abrir el editor.
    void this.router.navigate([], { relativeTo: this.ruta, queryParams: { nueva: null }, queryParamsHandling: 'merge', replaceUrl: true });
  }

  protected alCrear(p: PlantillaWa): void {
    this.catalogo.update((l) => [p, ...l.filter((x) => x.nombre !== p.nombre || x.idioma !== p.idioma)]);
    this.recienCreada.set(p.nombre);
    this.avisar(`Enviada a Meta: ${p.nombre} está en revisión. Suele tardar unos minutos.`, false);
    this.cerrarEditor();
    this.programar();
  }

  async cargar(): Promise<void> {
    this.errorCarga.set(null);
    try {
      this.aplicar(await this.api.listar(this.cuentaId()));
    } catch (e) {
      this.errorCarga.set(errorLegible(e, 'No se pudieron cargar las plantillas.'));
    } finally {
      this.cargando.set(false);
    }
  }

  protected async sincronizar(): Promise<void> {
    this.sincronizando.set(true);
    try {
      this.aplicar(await this.api.sincronizar(this.cuentaId()));
      this.avisar('Al día con Meta.', false);
    } catch (e) {
      this.avisar(errorLegible(e, 'No se pudo sincronizar con Meta.'), true);
    } finally {
      this.sincronizando.set(false);
    }
  }

  private aplicar(lista: PlantillaWa[]): void {
    const antes = new Map(this.catalogo().map((p) => [p.nombre, p.estado]));
    this.catalogo.set(lista);
    this.errorCarga.set(null);
    const resuelta = lista.find((p) => antes.get(p.nombre) === 'EN_REVISION' && p.estado !== 'EN_REVISION');
    if (resuelta) {
      this.avisar(
        resuelta.estado === 'APROBADA'
          ? `${resuelta.nombre} está aprobada: ya puedes elegirla en el flujo de un evento.`
          : `${resuelta.nombre}: ${ETIQUETA_ESTADO[resuelta.estado].toLowerCase()}.`,
        resuelta.estado !== 'APROBADA',
      );
    }
    this.programar();
  }

  /** Mientras alguna esté en revisión, se vuelve a pedir la lista. Sin ninguna, se para. */
  private programar(): void {
    this.parar();
    if (this.destruida || !hayEnRevision(this.catalogo())) return;
    this.temporizador = setTimeout(async () => {
      this.temporizador = null;
      try {
        this.aplicar(await this.api.listar(this.cuentaId()));
      } catch {
        this.programar(); // un fallo de red no corta la vigilancia
      }
    }, INTERVALO_REVISION_MS);
  }

  private parar(): void {
    if (this.temporizador !== null) clearTimeout(this.temporizador);
    this.temporizador = null;
  }

  private avisar(texto: string, malo: boolean): void {
    this.aviso.set({ texto, malo });
  }
}
