import { Component, OnDestroy, computed, effect, inject, signal, untracked } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import {
  DifusionesApi,
  ListaImportada,
  PLANTILLA_INVITACION,
  PedidoDifusion,
  PlantillaAprobada,
  VistaPreviaDifusion,
  errorDeDifusion,
} from '../../core/difusiones/difusiones-api';
import { EventoAdminResumen, GestionEventos } from '../../core/eventos/gestion-eventos';
import { Marca, MarcasApi } from '../../core/marcas/marcas';
import { Numero, NumerosApi, etiquetaNumero } from '../../core/numeros/numeros-api';
import { nuevoId } from '../../shared/id';
import { Dialogo } from '../../shared/ui/dialogo';
import { tramosWhatsApp } from '../eventos/invitar-evento';

/** Cuánto se espera después del último cambio antes de recalcular el público. */
export const DEBOUNCE_VISTA_MS = 400;

/** Qué va en una variable `{{n}}`: el nombre de la persona o un texto fijo. */
export interface ValorVariable {
  modo: 'nombre' | 'texto';
  texto: string;
}

/** Arma el mapa del pedido («1» → «{nombre}» o el texto). Nulo si falta algún texto fijo. */
export function variablesDe(cantidad: number, valores: Record<string, ValorVariable>): Record<string, string> | null {
  const salida: Record<string, string> = {};
  for (let n = 1; n <= cantidad; n++) {
    const v = valores[String(n)] ?? { modo: 'texto', texto: '' };
    const texto = v.modo === 'nombre' ? '{nombre}' : v.texto.trim();
    if (!texto) return null;
    salida[String(n)] = texto;
  }
  return salida;
}

/** Lo que el CRM reemplaza por el número de 9 dígitos de la persona. */
export const TOKEN_TELEFONO = '{telefono}';
export const RESPALDO_INICIAL = 'de nuevo';
const TEXTO_TELEFONO = 'El número de la persona';
const TELEFONO_MUESTRA = '987 654 321';
/** El nombre con que el CRM llena el ejemplo de la vista previa. */
export const NOMBRE_MUESTRA = 'Ana';
const RESPALDOS_RAPIDOS: readonly { etiqueta: string; valor: string }[] = [
  { etiqueta: RESPALDO_INICIAL, valor: RESPALDO_INICIAL },
  { etiqueta: '👋', valor: '👋' },
  { etiqueta: TEXTO_TELEFONO, valor: TOKEN_TELEFONO },
];

/** El ejemplo cuando la persona no tiene nombre: el nombre de muestra se cambia por el respaldo. */
export function ejemploSinNombre(ejemplo: string, respaldo: string): string {
  const texto = respaldo.trim() === TOKEN_TELEFONO ? TELEFONO_MUESTRA : respaldo.trim();
  return ejemplo.replaceAll(NOMBRE_MUESTRA, texto);
}

const clavePlantilla = (p: Pick<PlantillaAprobada, 'nombre' | 'idioma'>) => `${p.nombre}|${p.idioma}`;
const plural = (n: number, uno: string, varios: string) => `${n} ${n === 1 ? uno : varios}`;

/**
 * `/difusiones/nueva`: arma una difusión con una plantilla aprobada (spec 046). Una sola tarjeta: número, plantilla,
 * variables, de dónde sale la gente y, abajo, cuántas personas la reciben, quiénes quedan fuera, el mensaje tal como
 * llegará y el botón que pide confirmar. Nada sale sin el diálogo.
 */
@Component({
  selector: 'app-nueva-difusion',
  imports: [RouterLink, Dialogo],
  template: `
    <header class="page-head">
      <a class="volver" routerLink="/difusiones" aria-label="Volver a difusiones">‹</a>
      <h1>Nueva difusión</h1>
    </header>

    <section class="card tarjeta" aria-label="Nueva difusión">
      <label class="campo"><span>Marca</span>
        <select id="dif-marca" [disabled]="ocupado()" (change)="elegirMarca($any($event.target).value)">
          @for (m of marcas(); track m.id) { <option [value]="m.id" [selected]="m.id === marcaId()">{{ m.nombre }}</option> }
        </select></label>

      <label class="campo"><span>Número de salida</span>
        <select id="dif-numero" [disabled]="ocupado()" (change)="elegirNumero($any($event.target).value)">
          @for (n of numeros(); track n.id) { <option [value]="n.id" [selected]="n.id === cuentaId()">{{ etiqueta(n) }}</option> }
        </select></label>
      @if (!cargando() && numeros().length === 0) { <p class="muted peque">No hay números activos. Conéctalos en Ajustes.</p> }

      <label class="campo"><span>Plantilla</span>
        <select id="dif-plantilla" [disabled]="ocupado() || plantillas().length === 0" (change)="elegirPlantilla($any($event.target).value)">
          <option value="" [selected]="!plantillaClave()">Elige una plantilla</option>
          @for (p of plantillas(); track clave(p)) { <option [value]="clave(p)" [selected]="clave(p) === plantillaClave()">{{ p.nombre }} ({{ p.idioma }})</option> }
        </select></label>
      @if (cuentaId() && !cargandoPlantillas() && plantillas().length === 0) {
        <p class="muted peque" id="dif-sin-plantillas">No hay plantillas aprobadas para este número. Las plantillas en revisión no aparecen hasta que Meta las apruebe.</p>
      }

      @if (plantilla(); as p) {
        <p class="cuerpo-plantilla muted peque">{{ p.cuerpo }}</p>
        @if (indices().length) {
          <fieldset class="variables">
            <legend class="etiqueta">Qué va en cada espacio</legend>
            @for (n of indices(); track n) {
              <div class="variable">
                <label class="campo"><span>Espacio {{ '{{' + n + '}}' }}</span>
                  <select [id]="'dif-var-' + n + '-modo'" [disabled]="ocupado()" (change)="cambiarModo(n, $any($event.target).value)">
                    <option value="nombre" [selected]="valorDe(n).modo === 'nombre'">Nombre de la persona</option>
                    <option value="texto" [selected]="valorDe(n).modo === 'texto'">Texto fijo</option>
                  </select></label>
                @if (valorDe(n).modo === 'texto') {
                  <label class="campo"><span>Texto para el espacio {{ n }}</span>
                    <input [id]="'dif-var-' + n + '-texto'" type="text" maxlength="200" [value]="valorDe(n).texto" [disabled]="ocupado()"
                           (input)="cambiarTexto(n, $any($event.target).value)" /></label>
                }
              </div>
            }
            @if (usaNombre()) {
              <label class="campo"><span>Si falta el nombre, escribir</span>
                <input id="dif-respaldo" type="text" maxlength="40" [value]="respaldoVisible()" [disabled]="ocupado()"
                       (input)="escribirRespaldo($any($event.target).value)" /></label>
              <div class="rapidos" role="group" aria-label="Opciones rápidas">
                @for (r of rapidos; track r.valor) {
                  <button type="button" class="rapido" [id]="'dif-respaldo-' + $index" [attr.aria-pressed]="respaldo() === r.valor" [disabled]="ocupado()"
                          (click)="respaldo.set(r.valor)">{{ r.etiqueta }}</button>
                }
              </div>
            }
          </fieldset>
        }
      }

      @if (esInvitacion()) {
        <div class="campo">
          <label for="dif-evento"><span>Evento al que invitas</span></label>
          <select id="dif-evento" [disabled]="ocupado()" (change)="eventoId.set($any($event.target).value)">
            <option value="" [selected]="!eventoId()">Elige un evento</option>
            @for (e of eventos(); track e.id) { <option [value]="e.id" [selected]="e.id === eventoId()">{{ e.nombre }}</option> }
          </select>
          @if (!eventoId()) { <p class="aviso peque" id="dif-evento-requerido" role="status">Esta plantilla invita a un evento: elige cuál para poder enviarla.</p> }
        </div>
      }

      <fieldset class="fuentes">
        <legend class="etiqueta">A quiénes</legend>
        @for (l of listas(); track l.id) {
          <label class="opcion">
            <input type="checkbox" [id]="'dif-lista-' + l.id" [checked]="listasElegidas().includes(l.id)" [disabled]="ocupado()" (change)="alternarLista(l.id)" />
            <span>{{ l.nombre }} <span class="muted">· {{ plural(l.aceptaron, 'persona', 'personas') }}</span></span>
          </label>
        } @empty {
          <p class="muted peque">Todavía no hay listas importadas para esta marca.
            <a routerLink="/difusiones/importar">Importar una lista</a></p>
        }
        <label class="opcion">
          <input type="checkbox" id="dif-inscritos" [checked]="inscritos()" [disabled]="ocupado()" (change)="inscritos.set(!inscritos())" />
          <span>Inscritos de eventos anteriores</span>
        </label>
      </fieldset>
      @if (errorCarga(); as e) { <p class="error" role="alert">{{ e }}</p> }
    </section>

    @if (pedido()) {
      <section class="card tarjeta" aria-label="Así saldrá la difusión" aria-live="polite">
        @if (errorVista(); as e) {
          <p class="error" id="dif-error-vista" role="alert">{{ e }}</p>
        } @else if (vista(); as v) {
          <div class="publico" [class.calculando]="cargandoVista()">
            <span class="cifra" id="dif-publico">{{ v.publico }}</span>
            <span class="que">{{ v.publico === 1 ? 'persona recibirá el mensaje' : 'personas recibirán el mensaje' }}</span>
            @if (numeroElegido(); as n) { <span class="numero">por el {{ etiqueta(n) }}</span> }
          </div>
          @if (textoFuera(); as t) { <p class="fuera" id="dif-fuera">Quedan fuera: {{ t }}.</p> }
          @if (v.publico === 0) {
            <p class="razon" id="dif-publico-vacio">Nadie puede recibir este mensaje con lo que elegiste. Prueba con otra lista.</p>
          }
          <div class="chat" aria-label="Así se verá el mensaje">
            <p class="burbuja" id="dif-burbuja">@for (t of tramos(); track $index) {@if (t.negrita) {<strong>{{ t.texto }}</strong>} @else {{{ t.texto }}}}</p>
            @if (plantilla()?.botones?.length) {
              <div class="botones-wa" id="dif-botones-wa" aria-hidden="true">
                @for (b of plantilla()!.botones; track $index) { <span>{{ b }}</span> }
              </div>
            }
          </div>
          @if (usaNombre() && respaldo().trim()) {
            <p class="sin-nombre" id="dif-sin-nombre"><span class="muted">Si no tiene nombre:</span>
              @for (t of tramosSinNombre(); track $index) {@if (t.negrita) {<strong>{{ t.texto }}</strong>} @else {{{ t.texto }}}}</p>
          }
        } @else {
          <p class="muted" role="status">Calculando a cuántas personas llegará…</p>
        }
      </section>
    }

    <div class="enviar">
      <button type="button" class="primary" id="dif-enviar" (click)="abrirDialogo()" [disabled]="!puedeEnviar()">
        {{ vista() && pedido() ? 'Enviar a ' + plural(vista()!.publico, 'persona', 'personas') : 'Enviar' }}
      </button>
    </div>

    @if (confirmando()) {
      <app-dialogo titulo="¿Enviar la difusión?" (cerrar)="cerrarDialogo()">
        <p>Le escribiremos por WhatsApp a <strong>{{ plural(vista()?.publico ?? 0, 'persona', 'personas') }}</strong>.</p>
        <dl class="resumen">
          <div><dt>Plantilla</dt><dd>{{ plantilla()?.nombre }}</dd></div>
          <div><dt>Número</dt><dd>{{ numeroElegido() ? etiqueta(numeroElegido()!) : '' }}</dd></div>
        </dl>
        @if (errorEnvio(); as e) { <p class="error" role="alert">{{ e }}</p> }
        <div class="botones">
          <button type="button" (click)="cerrarDialogo()" [disabled]="ocupado()">Cancelar</button>
          <button type="button" class="primary" id="dif-confirmar" data-foco (click)="enviar()" [disabled]="ocupado()">
            {{ ocupado() ? 'Enviando…' : 'Enviar' }}
          </button>
        </div>
      </app-dialogo>
    }
  `,
  styles: `
    :host { display: block; max-width: 36rem; }
    .page-head h1 { margin: 0; }
    .volver { display: inline-grid; place-items: center; width: 2.75rem; height: 2.75rem; color: var(--texto-sec); text-decoration: none; font-size: 1.5rem; line-height: 1; }
    .tarjeta { padding: var(--e-5); display: flex; flex-direction: column; gap: var(--e-4); margin-bottom: var(--e-4); animation: entra 200ms var(--ease-out) both; }
    p { margin: 0; }
    .campo { display: grid; gap: 0.25rem; }
    .campo input, .campo select { min-height: 2.75rem; }
    .etiqueta { margin: 0; padding: 0; font-size: var(--fs-sm); font-weight: 600; color: var(--texto-sec); }
    fieldset { border: 0; margin: 0; padding: 0; min-width: 0; display: grid; gap: var(--e-3); }
    .variable { display: grid; gap: var(--e-2); }
    .opcion { display: flex; align-items: center; gap: var(--e-2); min-height: 2.75rem; overflow-wrap: anywhere; }
    .opcion input { flex: none; width: 1.25rem; height: 1.25rem; }
    .peque { font-size: var(--fs-sm); }
    .cuerpo-plantilla { white-space: pre-wrap; padding: var(--e-3); background: var(--superficie-2); border-radius: var(--r-md); }
    .error { color: var(--peligro); font-size: var(--fs-sm); }
    .aviso { color: var(--texto-sec); }
    .publico { display: flex; flex-direction: column; align-items: center; text-align: center; gap: 0.15rem; transition: opacity 160ms ease-out; }
    .publico.calculando { opacity: 0.5; }
    .cifra { font-size: clamp(3rem, 2rem + 6vw, 4.5rem); font-weight: 700; line-height: 1; font-variant-numeric: tabular-nums; }
    .numero { font-size: var(--fs-sm); color: var(--texto-sec); overflow-wrap: anywhere; }
    .fuera, .razon { text-align: center; font-size: var(--fs-sm); color: var(--texto-sec); }
    .chat { display: flex; flex-direction: column; gap: var(--e-1); padding: var(--e-3); border-radius: var(--r-md); background: var(--superficie-2); }
    .burbuja { padding: var(--e-3); background: var(--superficie); border: 1px solid var(--borde); border-radius: var(--r-md) var(--r-md) var(--r-md) var(--r-sm);
               white-space: pre-wrap; overflow-wrap: anywhere; font-size: var(--fs-sm); }
    .botones-wa { display: grid; gap: var(--e-1); }
    .botones-wa span { text-align: center; padding: var(--e-2); background: var(--superficie); border: 1px solid var(--borde); border-radius: var(--r-md);
                       color: var(--acento-texto); font-size: var(--fs-sm); font-weight: 600; }
    .rapidos { display: flex; flex-wrap: wrap; gap: var(--e-2); }
    .rapido { padding: 0 var(--e-3); min-width: 2.75rem; }
    .rapido[aria-pressed='true'] { border-color: var(--tinta); font-weight: 600; }
    .sin-nombre { display: grid; gap: 0.15rem; white-space: pre-wrap; overflow-wrap: anywhere; font-size: var(--fs-sm); padding: var(--e-3); border: 1px dashed var(--borde); border-radius: var(--r-md); }
    .resumen { margin: 0; display: grid; gap: var(--e-2); }
    .resumen div { display: flex; justify-content: space-between; gap: var(--e-3); }
    .resumen dt { color: var(--texto-sec); }
    .resumen dd { margin: 0; font-weight: 600; text-align: right; overflow-wrap: anywhere; }
    .botones { display: flex; flex-wrap: wrap; justify-content: flex-end; gap: var(--e-2); }
    .enviar { margin-bottom: var(--e-5); }
    button { min-height: 2.75rem; }
    button.primary { width: 100%; transition: transform 160ms ease-out; }
    .botones button.primary { width: auto; }
    button.primary:active:not(:disabled) { transform: scale(0.97); }
    @keyframes entra { from { opacity: 0; transform: scale(0.96); } to { opacity: 1; transform: scale(1); } }
    @media (prefers-reduced-motion: reduce) {
      .tarjeta { animation-name: entra-opacidad; }
      .publico { transition: none; }
      button.primary { transition: none; }
      button.primary:active:not(:disabled) { transform: none; }
      @keyframes entra-opacidad { from { opacity: 0; } to { opacity: 1; } }
    }
  `,
})
export class NuevaDifusion implements OnDestroy {
  private readonly api = inject(DifusionesApi);
  private readonly marcasApi = inject(MarcasApi);
  private readonly numerosApi = inject(NumerosApi);
  private readonly router = inject(Router);
  private readonly eventosApi = inject(GestionEventos);

  protected readonly etiqueta = etiquetaNumero;
  protected readonly clave = clavePlantilla;
  protected readonly plural = plural;

  protected readonly marcas = signal<Marca[]>([]);
  protected readonly numeros = signal<Numero[]>([]);
  protected readonly plantillas = signal<PlantillaAprobada[]>([]);
  protected readonly listas = signal<ListaImportada[]>([]);
  protected readonly marcaId = signal('');
  protected readonly cuentaId = signal('');
  protected readonly plantillaClave = signal('');
  protected readonly valores = signal<Record<string, ValorVariable>>({});
  protected readonly respaldo = signal(RESPALDO_INICIAL);
  protected readonly rapidos = RESPALDOS_RAPIDOS;
  /** En el campo el token se lee como «El número de la persona». */
  protected readonly respaldoVisible = computed(() => (this.respaldo() === TOKEN_TELEFONO ? TEXTO_TELEFONO : this.respaldo()));
  protected readonly listasElegidas = signal<string[]>([]);
  protected readonly inscritos = signal(false);
  protected readonly eventos = signal<EventoAdminResumen[]>([]);
  protected readonly eventoId = signal('');

  protected readonly cargando = signal(true);
  protected readonly cargandoPlantillas = signal(false);
  protected readonly errorCarga = signal<string | null>(null);
  protected readonly vista = signal<VistaPreviaDifusion | null>(null);
  protected readonly cargandoVista = signal(false);
  protected readonly errorVista = signal<string | null>(null);
  protected readonly confirmando = signal(false);
  protected readonly ocupado = signal(false);
  protected readonly errorEnvio = signal<string | null>(null);

  protected readonly plantilla = computed(() => this.plantillas().find((p) => clavePlantilla(p) === this.plantillaClave()) ?? null);
  protected readonly esInvitacion = computed(() => this.plantilla()?.nombre === PLANTILLA_INVITACION);
  protected readonly indices = computed(() => Array.from({ length: this.plantilla()?.variables ?? 0 }, (_, i) => i + 1));
  protected readonly usaNombre = computed(() => this.indices().some((n) => this.valorDe(n).modo === 'nombre'));
  protected readonly numeroElegido = computed(() => this.numeros().find((n) => n.id === this.cuentaId()) ?? null);
  protected readonly tramos = computed(() => tramosWhatsApp(this.vista()?.ejemplo ?? ''));
  protected readonly tramosSinNombre = computed(() => tramosWhatsApp(ejemploSinNombre(this.vista()?.ejemplo ?? '', this.respaldo())));
  protected readonly textoFuera = computed(() => {
    const f = this.vista()?.fuera;
    if (!f) return '';
    return [
      f.baja ? `${f.baja} con baja` : '',
      f.postulante ? plural(f.postulante, 'postulante', 'postulantes') : '',
      f.noAcepto ? `${f.noAcepto} que no aceptó` : '',
      f.repetidos ? plural(f.repetidos, 'repetido', 'repetidos') : '',
      f.inscritos ? plural(f.inscritos, 'ya inscrito en el evento', 'ya inscritos en el evento') : '',
    ].filter(Boolean).join(', ');
  });

  /** El pedido completo, o nulo mientras falte algo. */
  protected readonly pedido = computed<PedidoDifusion | null>(() => {
    const p = this.plantilla();
    if (!p || !this.marcaId() || !this.cuentaId()) return null;
    if (this.listasElegidas().length === 0 && !this.inscritos()) return null;
    const variables = variablesDe(p.variables, this.valores());
    if (!variables) return null;
    if (this.usaNombre() && !this.respaldo().trim()) return null;
    if (this.esInvitacion() && !this.eventoId()) return null;
    return {
      marcaId: this.marcaId(), cuentaId: this.cuentaId(), plantilla: p.nombre, idioma: p.idioma, variables,
      respaldoNombre: this.respaldo().trim(),
      fuentes: { listas: this.listasElegidas(), inscritosAnteriores: this.inscritos() },
      ...(this.esInvitacion() ? { eventoId: this.eventoId() } : {}),
    };
  });
  protected readonly puedeEnviar = computed(
    () => !!this.pedido() && !!this.vista() && this.vista()!.publico > 0 && !this.cargandoVista() && !this.errorVista() && !this.ocupado(),
  );

  private pedidoVista = 0;
  private claveEnvio: string | null = null;
  private destruido = false;

  constructor() {
    void this.cargarInicio();
    // El público se recalcula cuando cambia algo del pedido, esperando a que la persona termine de escribir.
    effect((alLimpiar) => {
      const p = this.pedido();
      untracked(() => {
        this.pedidoVista++;
        this.errorVista.set(null);
        this.cargandoVista.set(!!p);
        if (!p) this.vista.set(null);
      });
      if (!p) return;
      const t = setTimeout(() => void this.pedirVista(p), DEBOUNCE_VISTA_MS);
      alLimpiar(() => clearTimeout(t));
    });
  }

  ngOnDestroy(): void {
    this.destruido = true;
  }

  private async cargarInicio(): Promise<void> {
    const marcas = this.marcasApi.listar().then((ms) => {
      const activas = ms.filter((m) => !m.archivada);
      this.marcas.set(activas);
      if (activas.length) {
        this.marcaId.set(activas[0].id);
        return this.cargarListas();
      }
      return undefined;
    });
    const numeros = this.numerosApi.listar().then((ns) => {
      const activos = ns.filter((n) => n.estado === 'ACTIVO');
      this.numeros.set(activos);
      if (activos.length) {
        this.cuentaId.set((activos.find((n) => n.principal) ?? activos[0]).id);
        return this.cargarPlantillas();
      }
      return undefined;
    });
    const resultados = await Promise.allSettled([marcas, numeros]);
    const fallo = resultados.find((r) => r.status === 'rejected');
    if (fallo) this.errorCarga.set(errorDeDifusion((fallo as PromiseRejectedResult).reason, 'No se pudo cargar todo. Vuelve a intentarlo.'));
    this.cargando.set(false);
  }

  private async cargarListas(): Promise<void> {
    this.listas.set([]);
    this.listasElegidas.set([]);
    if (this.esInvitacion()) void this.cargarEventos();
    try {
      this.listas.set(await this.api.listas(this.marcaId()));
    } catch (e) {
      this.errorCarga.set(errorDeDifusion(e, 'No se pudieron cargar las listas.'));
    }
  }

  private async cargarPlantillas(): Promise<void> {
    this.plantillas.set([]);
    this.plantillaClave.set('');
    this.cargandoPlantillas.set(true);
    try {
      this.plantillas.set(await this.api.plantillas(this.cuentaId()));
    } catch (e) {
      this.errorCarga.set(errorDeDifusion(e, 'No se pudieron cargar las plantillas.'));
    } finally {
      this.cargandoPlantillas.set(false);
    }
  }

  protected elegirMarca(id: string): void {
    this.marcaId.set(id);
    void this.cargarListas();
  }

  /** Los eventos de la marca, para la plantilla que invita a uno. */
  private async cargarEventos(): Promise<void> {
    this.eventos.set([]);
    this.eventoId.set('');
    try {
      this.eventos.set(await this.eventosApi.listar(false, this.marcaId()));
    } catch (e) {
      this.errorCarga.set(errorDeDifusion(e, 'No se pudieron cargar los eventos.'));
    }
  }

  protected elegirNumero(id: string): void {
    this.cuentaId.set(id);
    void this.cargarPlantillas();
  }

  protected elegirPlantilla(clave: string): void {
    this.plantillaClave.set(clave);
    const p = this.plantillas().find((x) => clavePlantilla(x) === clave);
    if (p?.nombre === PLANTILLA_INVITACION && this.eventos().length === 0) void this.cargarEventos();
    const valores: Record<string, ValorVariable> = {};
    for (let n = 1; n <= (p?.variables ?? 0); n++) valores[String(n)] = { modo: n === 1 ? 'nombre' : 'texto', texto: '' };
    this.valores.set(valores);
  }

  protected escribirRespaldo(texto: string): void {
    this.respaldo.set(texto.trim() === TEXTO_TELEFONO ? TOKEN_TELEFONO : texto);
  }

  protected valorDe(n: number): ValorVariable {
    return this.valores()[String(n)] ?? { modo: 'texto', texto: '' };
  }

  protected cambiarModo(n: number, modo: string): void {
    this.valores.update((v) => ({ ...v, [n]: { ...this.valorDe(n), modo: modo === 'nombre' ? 'nombre' : 'texto' } }));
  }

  protected cambiarTexto(n: number, texto: string): void {
    this.valores.update((v) => ({ ...v, [n]: { ...this.valorDe(n), texto } }));
  }

  protected alternarLista(id: string): void {
    this.listasElegidas.update((l) => (l.includes(id) ? l.filter((x) => x !== id) : [...l, id]));
  }

  private async pedirVista(p: PedidoDifusion): Promise<void> {
    const turno = this.pedidoVista;
    try {
      const v = await this.api.vistaPrevia(p);
      if (this.destruido || turno !== this.pedidoVista) return;
      this.vista.set(v);
    } catch (e) {
      if (this.destruido || turno !== this.pedidoVista) return;
      this.errorVista.set(errorDeDifusion(e, 'No se pudo calcular el público.'));
    } finally {
      if (!this.destruido && turno === this.pedidoVista) this.cargandoVista.set(false);
    }
  }

  protected abrirDialogo(): void {
    if (!this.puedeEnviar()) return;
    this.claveEnvio = nuevoId();
    this.errorEnvio.set(null);
    this.confirmando.set(true);
  }

  protected cerrarDialogo(): void {
    if (this.ocupado()) return;
    this.confirmando.set(false);
    this.claveEnvio = null;
  }

  /** Reintentar dentro del mismo diálogo reusa la clave: el CRM no duplica la difusión. */
  protected async enviar(): Promise<void> {
    const p = this.pedido();
    if (!p || this.ocupado()) return;
    this.claveEnvio ??= nuevoId();
    this.ocupado.set(true);
    this.errorEnvio.set(null);
    try {
      const r = await this.api.confirmar(p, this.claveEnvio);
      this.confirmando.set(false);
      await this.router.navigate(['/difusiones', r.id]);
    } catch (e) {
      this.errorEnvio.set(errorDeDifusion(e, 'No se pudo enviar la difusión.'));
    } finally {
      this.ocupado.set(false);
    }
  }
}
