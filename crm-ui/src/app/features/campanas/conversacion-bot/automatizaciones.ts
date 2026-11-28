import { NgTemplateOutlet } from '@angular/common';
import { Component, computed, effect, inject, input, output, signal, untracked } from '@angular/core';
import type { ConversacionBotFalta } from '../../../core/api/models';
import { errorLegible } from '../../../core/eventos/gestion-eventos';
import { PlantillasApi } from '../../../core/plantillas/plantillas-api';
import {
  DISPARADORES,
  ESTADOS_EJECUCION,
  EjecucionPaso,
  FACTOR,
  FlujosApi,
  MAX_FLUJOS,
  MAX_NOMBRE_FLUJO,
  MAX_VARIANTES_FLUJO,
  PASOS_FLUJO,
  PasoFlujo,
  PersonaDelFlujo,
  RastroSimulacion,
  RecorridoFlujo,
  TipoPasoFlujo,
  UnidadEspera,
  avisosLocalesFlujo,
  contarPasos,
  disparadoresDe,
  enmascarar,
  esperaLlana,
  faltasDeFlujo,
  flujoNuevo,
  motivoLlano,
  pasoNuevo,
  unidadDe,
} from '../../../core/recorridos/flujos-api';
import { ETAPA_LLANA, ErrorConversacion, RecorridoPaso, TipoConversacion, marcadoresDe } from '../../../core/recorridos/recorridos-api';
import { nuevoId } from '../../../shared/id';
import { Etiqueta } from '../../../shared/ui/etiqueta';

/**
 * «Automatizaciones» de la conversación del bot (spec 039, R4): mensajes que el bot manda solo cuando pasa algo
 * —alguien entra con la frase de la campaña, se confirma su inscripción o su pago—, con esperas y una pregunta
 * («¿respondió?») que manda por un camino o por otro. Es una lista de pasos, sin lienzo. Nacen apagadas: nada sale
 * hasta que una persona la enciende y publica. Aquí mismo se prueba: «Simular» dice qué haría sin enviar nada y
 * «Ejecutar con una persona» sí envía, tras confirmar.
 *
 * No guarda por su cuenta: devuelve la lista nueva y la conversación la guarda con el resto del borrador.
 */

type Rama = 'si' | 'no';
/** Dónde está una lista de pasos dentro del flujo: la de arriba, o una rama de la condición `i`. */
interface Ruta {
  i: number;
  rama: Rama;
}
type Panel = { flujo: string; modo: 'simular' | 'ejecutar' | 'ejecuciones' };

@Component({
  selector: 'app-automatizaciones',
  imports: [NgTemplateOutlet, Etiqueta],
  template: `
    <section class="auto" aria-labelledby="t-auto">
      <div class="cabecera">
        <h4 id="t-auto">Automatizaciones</h4>
        <button type="button" (click)="nuevo()" [disabled]="flujos().length >= maxFlujos">Nueva automatización</button>
      </div>
      <p class="muted">Mensajes que el bot manda solo cuando pasa algo. Nacen apagadas: no sale nada hasta que las enciendas y publiques.</p>

      @for (f of flujos(); track f.id; let i = $index) {
        <article class="flujo" [attr.data-flujo]="f.id" [attr.aria-label]="f.nombre">
          <div class="flujo-cab">
            <label class="campo nombre">
              <span class="sr-only">Nombre de la automatización</span>
              <input type="text" [value]="f.nombre" [attr.maxlength]="maxNombre" (input)="cambiarNombre(f.id, valor($event))" />
            </label>
            <label class="interruptor">
              <input type="checkbox" role="switch" [checked]="f.activo" (change)="encender(f.id, marcado($event))" />
              <span>{{ f.activo ? 'Encendida' : 'Apagada' }}</span>
            </label>
            <button type="button" class="enlace" (click)="alternarAbierto(f.id)" [attr.aria-expanded]="abierto(f.id)">
              {{ abierto(f.id) ? 'Cerrar' : 'Abrir' }}
            </button>
          </div>

          @if (!abierto(f.id)) {
            <p class="muted resumen">{{ disparadores[f.disparador.tipo] }} · {{ f.pasos.length ? contar(f) + ' pasos' : 'sin pasos' }}</p>
          } @else {
            <label class="campo">
              <span class="etiqueta">Cuándo empieza</span>
              <select (change)="cambiarDisparador(f.id, valor($event))">
                @for (d of disparadoresPosibles(); track d) {
                  <option [value]="d" [selected]="d === f.disparador.tipo">{{ disparadores[d] }}</option>
                }
              </select>
            </label>

            @for (a of avisos(f, i); track $index) {
              <p class="aviso-paso" role="status"><span aria-hidden="true">!</span> {{ a.paso ? 'Paso ' + a.paso + ': ' : '' }}{{ a.texto }}</p>
            }

            <ng-container *ngTemplateOutlet="lista; context: { f: f, pasos: f.pasos, ruta: null }" />

            <div class="probar" role="group" aria-label="Probar">
              <button type="button" (click)="simular(f)" [disabled]="!puedeProbar()">Simular</button>
              <button type="button" (click)="abrirEjecutar(f)" [disabled]="!f.activo || !puedeProbar()"
                      [title]="f.activo ? '' : 'Enciende la automatización para ejecutarla'">Ejecutar con una persona</button>
              <button type="button" (click)="verEjecuciones(f)">Ver ejecuciones</button>
              @if (guardando()) { <small class="muted" aria-live="polite">Guardando tus cambios…</small> }
            </div>
            @if (!f.activo) { <small class="muted">Para ejecutarla con una persona, primero enciéndela y publica los cambios.</small> }

            @if (panel()?.flujo === f.id) {
              <div class="panel" aria-live="polite">
                @if (mensaje(); as m) { <p class="caja" [class.mal]="m.malo" role="status">{{ m.texto }}</p> }
                @switch (panel()!.modo) {
                  @case ('simular') {
                    <h5>Lo que haría, sin enviar nada</h5>
                    @if (ocupado()) { <p class="muted">Calculando…</p> }
                    @else if (rastro(); as r) {
                      <ol class="rastro" aria-label="Simulación">
                        @for (p of r.pasos; track $index) {
                          <li>
                            <span class="cuando num">{{ p.enMinutos != null ? 'a los ' + espera(p.enMinutos) : 'al empezar' }}</span>
                            @if (p.rama) { <app-etiqueta [texto]="p.rama === 'si' ? 'Si respondió' : 'Si no respondió'" tono="info" /> }
                            <span class="que">{{ p.descripcion || p.tipo }}</span>
                            @if (p.estado === 'OMITIDO' || p.motivo) { <span class="muted">· {{ motivo(p.motivo) ?? 'Se omite' }}</span> }
                          </li>
                        } @empty { <li class="muted">No hay nada que mostrar.</li> }
                      </ol>
                    }
                  }
                  @case ('ejecutar') {
                    <h5>Ejecutar con una persona de esta conversación</h5>
                    @if (personas() === null) { <p class="muted">Cargando personas…</p> }
                    @else if (!personas()!.length) { <p class="muted">Todavía no hay personas con conversación en esta campaña.</p> }
                    @else {
                      <label class="campo">
                        <span class="etiqueta">Persona</span>
                        <select (change)="elegida.set(valor($event)); confirmando.set(false)">
                          <option value="">Elige una persona…</option>
                          @for (p of personas(); track p.recorridoId) {
                            <option [value]="p.recorridoId" [selected]="p.recorridoId === elegida()">{{ nombrePersona(p) }}</option>
                          }
                        </select>
                      </label>
                      @if (elegida() && !confirmando()) {
                        <button type="button" class="primary" (click)="confirmando.set(true)">Ejecutar</button>
                      }
                      @if (elegida() && confirmando()) {
                        <div class="confirmar" role="group" aria-label="Confirmar">
                          <p><strong>Se le enviará de verdad.</strong> La persona recibirá los mensajes de «{{ f.nombre }}».</p>
                          <span class="acciones">
                            <button type="button" class="primary" [disabled]="ocupado()" (click)="ejecutar(f)">{{ ocupado() ? 'Enviando…' : 'Sí, ejecutar' }}</button>
                            <button type="button" class="enlace" [disabled]="ocupado()" (click)="confirmando.set(false)">Volver</button>
                          </span>
                        </div>
                      }
                    }
                  }
                  @case ('ejecuciones') {
                    <h5>Ejecuciones</h5>
                    @if (ocupado() && !filas().length) { <p class="muted">Cargando…</p> }
                    @else if (!filas().length) { <p class="muted">Todavía no se ejecutó.</p> }
                    @else {
                      <div class="tabla-envoltura">
                        <table>
                          <thead><tr><th>Persona</th><th>Paso</th><th>Estado</th><th>Motivo</th><th>Hora</th></tr></thead>
                          <tbody>
                            @for (e of filas(); track $index) {
                              <tr>
                                <td class="num">{{ mascara(e.persona) }}</td>
                                <td>{{ e.descripcion || (e.paso != null ? 'Paso ' + (e.paso + 1) : '—') }}</td>
                                <td>{{ estadoLlano(e.estado) }}</td>
                                <td>{{ motivo(e.motivo) ?? '—' }}</td>
                                <td class="num">{{ hora(e.hora) }}</td>
                              </tr>
                            }
                          </tbody>
                        </table>
                      </div>
                      @if (siguiente() !== null) { <button type="button" class="enlace" [disabled]="ocupado()" (click)="masEjecuciones(f)">Ver más</button> }
                    }
                  }
                }
              </div>
            }

            <button type="button" class="enlace peligro" (click)="quitar(f.id)">Quitar esta automatización</button>
          }
        </article>
      } @empty {
        <p class="vacio muted">Todavía no hay automatizaciones. Crea una para que el bot escriba solo después de una inscripción o un pago.</p>
      }
    </section>

    <!-- Una lista de pasos: la del flujo o la de una rama. -->
    <ng-template #lista let-f="f" let-pasos="pasos" let-ruta="ruta">
      <ol class="pasos" [class.rama]="ruta">
        @for (p of pasos; track $index; let k = $index) {
          <li class="paso" [attr.data-tipo]="p.tipo">
            <ng-container *ngTemplateOutlet="fila; context: { f: f, p: p, k: k, n: pasos.length, ruta: ruta }" />
          </li>
        }
      </ol>
      @if (contar(f) < maxPasos) {
        <label class="agregar">
          <span class="sr-only">Agregar un paso</span>
          <select (change)="agregar(f.id, ruta, $event)">
            <option value="">+ Agregar un paso…</option>
            @for (t of tiposPara(ruta); track t) { <option [value]="t">{{ pasosNombre[t] }}</option> }
          </select>
        </label>
      }
    </ng-template>

    <ng-template #fila let-f="f" let-p="p" let-k="k" let-n="n" let-ruta="ruta">
      <div class="paso-cab">
        <strong>{{ numero(f, p) }}. {{ pasosNombre[p.tipo] }}</strong>
        <span class="mover" role="group" aria-label="Mover o quitar el paso">
          <button type="button" class="chico" [disabled]="k === 0" (click)="mover(f.id, ruta, k, -1)" aria-label="Subir el paso">↑</button>
          <button type="button" class="chico" [disabled]="k === n - 1" (click)="mover(f.id, ruta, k, 1)" aria-label="Bajar el paso">↓</button>
          <button type="button" class="chico" (click)="quitarPaso(f.id, ruta, k)" aria-label="Quitar el paso">✕</button>
        </span>
      </div>
      @switch (p.tipo) {
        @case ('ESPERAR') {
          <div class="espera">
            <input type="number" min="1" inputmode="numeric" [value]="cantidad(p.minutos)" aria-label="Cuánto esperar"
                   (change)="cambiarEspera(f.id, ruta, k, valor($event), unidadSel($event))" />
            <select aria-label="Unidad de la espera" (change)="cambiarUnidad(f.id, ruta, k, valor($event), p.minutos)">
              <option value="min" [selected]="unidad(p.minutos) === 'min'">minutos</option>
              <option value="h" [selected]="unidad(p.minutos) === 'h'">horas</option>
              <option value="d" [selected]="unidad(p.minutos) === 'd'">días</option>
            </select>
            <small class="muted">= {{ espera(p.minutos) }}</small>
          </div>
        }
        @case ('ENVIAR_TEXTO') {
          @for (v of p.variantes; track $index; let j = $index) {
            <label class="campo">
              <span class="etiqueta">{{ p.variantes.length > 1 ? 'Texto ' + (j + 1) : 'Texto' }}</span>
              <textarea rows="3" [value]="v" (input)="cambiarVariante(f.id, ruta, k, j, valor($event))"></textarea>
            </label>
          }
          <div class="acciones">
            @if (p.variantes.length < maxVariantes) {
              <button type="button" class="chico" (click)="agregarVariante(f.id, ruta, k)">Otra forma de decirlo</button>
            }
            @if (p.variantes.length > 1) {
              <button type="button" class="chico" (click)="quitarVariante(f.id, ruta, k)">Quitar la última</button>
            }
          </div>
          <small class="muted">Puedes usar {{ '{nombre}' }} y datos como {{ datosSugeridos() }}. Solo sale si la persona escribió en las últimas 24 horas.</small>
        }
        @case ('ENVIAR_PLANTILLA') {
          <label class="campo">
            <span class="etiqueta">Plantilla aprobada</span>
            <select (change)="cambiarCampo(f.id, ruta, k, 'plantilla', valor($event))">
              <option value="" [selected]="!p.plantilla">Elige una plantilla…</option>
              @for (n of nombresPlantilla(p.plantilla); track n) { <option [value]="n" [selected]="n === p.plantilla">{{ n }}</option> }
            </select>
          </label>
        }
        @case ('ENVIAR_PASO') {
          <label class="campo">
            <span class="etiqueta">Mensaje de la conversación</span>
            <select (change)="cambiarCampo(f.id, ruta, k, 'paso', valor($event))">
              <option value="" [selected]="!p.paso">Elige un mensaje…</option>
              @for (x of pasosDeConversacion(); track x.id) { <option [value]="x.id" [selected]="x.id === p.paso">{{ x.titulo }}</option> }
            </select>
          </label>
        }
        @case ('ENVIAR_BIENVENIDA') {
          <p class="muted">Manda los mensajes de «Al confirmarse (bienvenida)» de esta campaña.</p>
        }
        @case ('MARCAR_ETAPA') {
          <label class="campo">
            <span class="etiqueta">Etapa</span>
            <select (change)="cambiarCampo(f.id, ruta, k, 'etapa', valor($event))">
              @for (e of etapas; track e.clave) { <option [value]="e.clave" [selected]="e.clave === p.etapa">{{ e.texto }}</option> }
            </select>
          </label>
        }
        @case ('CONDICION') {
          <p class="muted">¿La persona respondió después de que empezó la automatización?</p>
          <div class="ramas">
            <div class="rama-col">
              <strong class="rama-titulo">Si respondió</strong>
              <ng-container *ngTemplateOutlet="lista; context: { f: f, pasos: p.si, ruta: { i: k, rama: 'si' } }" />
            </div>
            <div class="rama-col">
              <strong class="rama-titulo">Si no respondió</strong>
              <ng-container *ngTemplateOutlet="lista; context: { f: f, pasos: p.no, ruta: { i: k, rama: 'no' } }" />
            </div>
          </div>
        }
      }
    </ng-template>
  `,
  styles: `
    :host { display: block; }
    .cabecera { display: flex; align-items: center; justify-content: space-between; gap: var(--e-3); flex-wrap: wrap; }
    h4, h5 { margin: 0; }
    h5 { font-size: var(--fs-sm); margin-bottom: var(--e-2); }
    .flujo { margin-top: var(--e-3); padding: var(--e-3); border: 1px solid var(--borde); border-radius: var(--r-md); display: flex; flex-direction: column; gap: var(--e-2); }
    .flujo-cab { display: flex; align-items: center; gap: var(--e-3); flex-wrap: wrap; }
    .flujo-cab .nombre { flex: 1 1 14rem; }
    .interruptor { display: inline-flex; align-items: center; gap: var(--e-2); min-height: 2.5rem; cursor: pointer; font-weight: 600; }
    .interruptor input { width: 1.15rem; height: 1.15rem; }
    .resumen { margin: 0; }
    .pasos { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: var(--e-2); }
    .paso { padding: var(--e-2) var(--e-3); border-radius: var(--r-sm); background: var(--superficie-2); display: flex; flex-direction: column; gap: var(--e-1); }
    .paso-cab { display: flex; align-items: center; justify-content: space-between; gap: var(--e-2); }
    .mover { display: inline-flex; gap: var(--e-1); }
    .chico { min-height: 2.25rem; min-width: 2.25rem; padding: 0.2rem 0.6rem; font-size: var(--fs-sm); }
    .espera { display: flex; align-items: center; gap: var(--e-2); flex-wrap: wrap; }
    .espera input { width: 6rem; }
    .ramas { display: grid; grid-template-columns: repeat(2, minmax(0, 1fr)); gap: var(--e-3); }
    .rama-col { display: flex; flex-direction: column; gap: var(--e-2); min-width: 0; padding-left: var(--e-2); border-left: 2px solid var(--borde); }
    .agregar select { width: 100%; max-width: 22rem; }
    .probar { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; margin-top: var(--e-2); }
    .panel { padding: var(--e-3); border-radius: var(--r-sm); background: var(--superficie-2); }
    .rastro { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: var(--e-2); }
    .rastro li { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; }
    .cuando { min-width: 6rem; color: var(--texto-sec); }
    .tabla-envoltura { overflow-x: auto; }
    table { border-collapse: collapse; width: 100%; font-size: var(--fs-sm); }
    th, td { text-align: left; padding: var(--e-1) var(--e-2); border-top: 1px solid var(--borde); }
    .aviso-paso { margin: 0; font-size: var(--fs-sm); color: var(--aviso-texto, var(--texto)); }
    .acciones { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; }
    button:focus-visible, select:focus-visible, input:focus-visible, textarea:focus-visible { outline: 2px solid var(--tinta); outline-offset: 2px; }
    @media (max-width: 40rem) { .ramas { grid-template-columns: minmax(0, 1fr); } }
  `,
})
export class Automatizaciones {
  private readonly api = inject(FlujosApi);
  private readonly plantillasApi = inject(PlantillasApi);

  readonly campanaId = input.required<string>();
  readonly flujos = input<RecorridoFlujo[]>([]);
  readonly tipo = input<TipoConversacion>('GRATUITO');
  /** Los mensajes de la conversación, para «Enviar un mensaje de la conversación». */
  readonly pasos = input<RecorridoPaso[]>([]);
  /** Lo que dijo el servidor al guardar o al publicar. */
  readonly faltas = input<ConversacionBotFalta[]>([]);
  /** Hay cambios que todavía no llegaron al servidor: probar esperaría a lo guardado. */
  readonly guardando = input(false);
  readonly datos = input<Record<string, string | null>>({});
  readonly cambio = output<RecorridoFlujo[]>();

  protected readonly maxFlujos = MAX_FLUJOS;
  protected readonly maxNombre = MAX_NOMBRE_FLUJO;
  protected readonly maxPasos = 10;
  protected readonly maxVariantes = MAX_VARIANTES_FLUJO;
  protected readonly disparadores: Record<string, string> = DISPARADORES;
  protected readonly pasosNombre: Record<string, string> = PASOS_FLUJO;
  protected readonly etapas = Object.entries(ETAPA_LLANA).map(([clave, texto]) => ({ clave, texto }));
  protected readonly espera = esperaLlana;
  protected readonly motivo = motivoLlano;
  protected readonly unidad = unidadDe;

  protected readonly disparadoresPosibles = computed(() => disparadoresDe(this.tipo()));
  protected readonly datosSugeridos = computed(() => marcadoresDe(this.tipo()).slice(0, 3).map((m) => `{{${m.marca}}}`).join(', '));
  protected readonly pasosDeConversacion = computed(() => this.pasos());
  protected readonly abiertos = signal<ReadonlySet<string>>(new Set());
  protected readonly plantillas = signal<string[] | null>(null);
  private pidioPlantillas = false;

  protected readonly panel = signal<Panel | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly mensaje = signal<{ texto: string; malo: boolean } | null>(null);
  protected readonly rastro = signal<RastroSimulacion | null>(null);
  protected readonly personas = signal<PersonaDelFlujo[] | null>(null);
  protected readonly elegida = signal('');
  protected readonly confirmando = signal(false);
  protected readonly filas = signal<EjecucionPaso[]>([]);
  protected readonly siguiente = signal<number | null>(null);
  /** La clave de la ejecución en curso: un reintento con la misma no envía dos veces. */
  private claveEjecucion: string | null = null;

  constructor() {
    effect(() => {
      // Las plantillas se piden una sola vez, y solo si algún flujo ya tiene un paso de plantilla.
      const hay = this.flujos().some((f) => JSON.stringify(f.pasos).includes('"ENVIAR_PLANTILLA"'));
      if (hay || this.abiertos().size) untracked(() => void this.cargarPlantillas());
    });
  }

  private async cargarPlantillas(): Promise<void> {
    if (this.pidioPlantillas) return;
    this.pidioPlantillas = true;
    try {
      this.plantillas.set((await this.plantillasApi.listar()).filter((p) => p.estado === 'APROBADA').map((p) => p.nombre));
    } catch {
      this.plantillas.set([]); // se sigue viendo la elegida
    }
  }

  protected valor(e: Event): string {
    return (e.target as HTMLInputElement).value;
  }

  protected marcado(e: Event): boolean {
    return (e.target as HTMLInputElement).checked;
  }

  // ------------------------------------------------------------------ lo que se ve

  protected abierto(id: string): boolean {
    return this.abiertos().has(id);
  }

  protected alternarAbierto(id: string): void {
    this.abiertos.update((s) => {
      const n = new Set(s);
      if (!n.delete(id)) n.add(id);
      return n;
    });
  }

  protected contar(f: RecorridoFlujo): number {
    return contarPasos(f.pasos);
  }

  protected tiposPara(ruta: Ruta | null): TipoPasoFlujo[] {
    const todos = Object.keys(PASOS_FLUJO) as TipoPasoFlujo[];
    // Una condición no lleva otra condición adentro.
    return ruta ? todos.filter((t) => t !== 'CONDICION') : todos;
  }

  /** El número del paso, igual que lo cuentan los avisos: de arriba abajo, cada rama después de su condición. */
  protected numero(f: RecorridoFlujo, p: PasoFlujo): number {
    let n = 0;
    let hallado = 0;
    const ver = (l: readonly PasoFlujo[]): void => {
      for (const x of l) {
        n++;
        if (x === p) hallado = n;
        if (x.tipo === 'CONDICION') {
          ver(x.si);
          ver(x.no);
        }
      }
    };
    ver(f.pasos);
    return hallado;
  }

  protected avisos(f: RecorridoFlujo, i: number): { paso: number | null; texto: string }[] {
    const locales = avisosLocalesFlujo(f, this.tipo(), this.pasos(), this.plantillas());
    const servidor = faltasDeFlujo(this.faltas(), f, i);
    const vistos = new Set(locales.map((a) => `${a.paso}|${a.texto}`));
    return [...locales, ...servidor.filter((a) => !vistos.has(`${a.paso}|${a.texto}`))];
  }

  protected nombresPlantilla(elegida: string): string[] {
    const n = new Set(this.plantillas() ?? []);
    if (elegida) n.add(elegida);
    return [...n];
  }

  protected cantidad(min: number): number {
    return min / FACTOR[unidadDe(min)];
  }

  protected unidadSel(e: Event): UnidadEspera {
    const fila = (e.target as HTMLElement).closest('.espera');
    return ((fila?.querySelector('select') as HTMLSelectElement | null)?.value ?? 'min') as UnidadEspera;
  }

  protected nombrePersona(p: PersonaDelFlujo): string {
    return `${p.nombre?.trim() || 'Sin nombre'} (${enmascarar(p.telefono)})`;
  }

  protected mascara = enmascarar;
  protected estadoLlano(e: string): string {
    return ESTADOS_EJECUCION[e] ?? e;
  }

  protected hora(h: string | null | undefined): string {
    if (!h) return '—';
    const d = new Date(h);
    return Number.isNaN(d.getTime())
      ? h
      : d.toLocaleString('es-PE', { day: 'numeric', month: 'short', hour: '2-digit', minute: '2-digit', timeZone: 'America/Lima' });
  }

  // ------------------------------------------------------------------ editar

  /** Aplica el cambio a una copia y devuelve la lista nueva: quien la guarda es la conversación. */
  private mutar(id: string, fn: (f: RecorridoFlujo) => void): void {
    const copia = structuredClone(this.flujos()) as RecorridoFlujo[];
    const f = copia.find((x) => x.id === id);
    if (!f) return;
    fn(f);
    this.cambio.emit(copia);
  }

  private listaDe(f: RecorridoFlujo, ruta: Ruta | null): PasoFlujo[] {
    if (!ruta) return f.pasos;
    const c = f.pasos[ruta.i];
    return c?.tipo === 'CONDICION' ? c[ruta.rama] : [];
  }

  protected nuevo(): void {
    if (this.flujos().length >= MAX_FLUJOS) return;
    const f = flujoNuevo(this.flujos(), this.tipo());
    this.cambio.emit([...structuredClone(this.flujos()) as RecorridoFlujo[], f]);
    this.abiertos.update((s) => new Set(s).add(f.id));
  }

  protected quitar(id: string): void {
    this.cambio.emit((structuredClone(this.flujos()) as RecorridoFlujo[]).filter((f) => f.id !== id));
    if (this.panel()?.flujo === id) this.panel.set(null);
  }

  protected cambiarNombre(id: string, nombre: string): void {
    this.mutar(id, (f) => (f.nombre = nombre));
  }

  protected encender(id: string, activo: boolean): void {
    this.mutar(id, (f) => (f.activo = activo));
  }

  protected cambiarDisparador(id: string, d: string): void {
    this.mutar(id, (f) => (f.disparador = { tipo: d as RecorridoFlujo['disparador']['tipo'] }));
  }

  protected agregar(id: string, ruta: Ruta | null, e: Event): void {
    const select = e.target as HTMLSelectElement;
    const tipo = select.value as TipoPasoFlujo | '';
    select.value = '';
    if (!tipo) return;
    this.mutar(id, (f) => this.listaDe(f, ruta).push(pasoNuevo(tipo, this.pasos()[0]?.id)));
  }

  protected quitarPaso(id: string, ruta: Ruta | null, k: number): void {
    this.mutar(id, (f) => this.listaDe(f, ruta).splice(k, 1));
  }

  protected mover(id: string, ruta: Ruta | null, k: number, delta: number): void {
    this.mutar(id, (f) => {
      const l = this.listaDe(f, ruta);
      const j = k + delta;
      if (j < 0 || j >= l.length) return;
      [l[k], l[j]] = [l[j], l[k]];
    });
  }

  private paso(f: RecorridoFlujo, ruta: Ruta | null, k: number): PasoFlujo | undefined {
    return this.listaDe(f, ruta)[k];
  }

  protected cambiarEspera(id: string, ruta: Ruta | null, k: number, cantidad: string, unidad: UnidadEspera): void {
    const n = Number(cantidad.replace(',', '.'));
    this.mutar(id, (f) => {
      const p = this.paso(f, ruta, k);
      if (p?.tipo === 'ESPERAR') p.minutos = Number.isFinite(n) ? Math.round(n * FACTOR[unidad]) : 0;
    });
  }

  /** Cambiar la unidad conserva el número que se ve («3 horas» sigue siendo 3, ahora de otra cosa). */
  protected cambiarUnidad(id: string, ruta: Ruta | null, k: number, unidad: string, minutos: number): void {
    const n = minutos / FACTOR[unidadDe(minutos)];
    this.mutar(id, (f) => {
      const p = this.paso(f, ruta, k);
      if (p?.tipo === 'ESPERAR') p.minutos = Math.round(n * FACTOR[unidad as UnidadEspera]);
    });
  }

  protected cambiarVariante(id: string, ruta: Ruta | null, k: number, j: number, texto: string): void {
    this.mutar(id, (f) => {
      const p = this.paso(f, ruta, k);
      if (p?.tipo === 'ENVIAR_TEXTO') p.variantes[j] = texto;
    });
  }

  protected agregarVariante(id: string, ruta: Ruta | null, k: number): void {
    this.mutar(id, (f) => {
      const p = this.paso(f, ruta, k);
      if (p?.tipo === 'ENVIAR_TEXTO' && p.variantes.length < MAX_VARIANTES_FLUJO) p.variantes.push('');
    });
  }

  protected quitarVariante(id: string, ruta: Ruta | null, k: number): void {
    this.mutar(id, (f) => {
      const p = this.paso(f, ruta, k);
      if (p?.tipo === 'ENVIAR_TEXTO' && p.variantes.length > 1) p.variantes.pop();
    });
  }

  protected cambiarCampo(id: string, ruta: Ruta | null, k: number, campo: 'plantilla' | 'paso' | 'etapa', valor: string): void {
    this.mutar(id, (f) => {
      const p = this.paso(f, ruta, k) as unknown as Record<string, unknown> | undefined;
      if (p) p[campo] = valor;
    });
  }

  // ------------------------------------------------------------------ probar

  protected puedeProbar(): boolean {
    return !this.guardando();
  }

  private abrirPanel(f: RecorridoFlujo, modo: Panel['modo']): void {
    this.panel.set({ flujo: f.id, modo });
    this.mensaje.set(null);
    this.rastro.set(null);
    this.confirmando.set(false);
  }

  protected async simular(f: RecorridoFlujo): Promise<void> {
    this.abrirPanel(f, 'simular');
    this.ocupado.set(true);
    try {
      this.rastro.set(await this.api.simular(this.campanaId(), f.id));
    } catch (e) {
      this.mensaje.set({ texto: textoError(e, 'No se pudo simular. Vuelve a intentarlo.'), malo: true });
    } finally {
      this.ocupado.set(false);
    }
  }

  protected async abrirEjecutar(f: RecorridoFlujo): Promise<void> {
    this.abrirPanel(f, 'ejecutar');
    this.elegida.set('');
    this.claveEjecucion = null;
    this.personas.set(null);
    try {
      this.personas.set(await this.api.personas(this.campanaId()));
    } catch {
      this.personas.set([]);
      this.mensaje.set({ texto: 'No se pudo cargar la lista de personas.', malo: true });
    }
  }

  protected async ejecutar(f: RecorridoFlujo): Promise<void> {
    const recorridoId = this.elegida();
    if (!recorridoId || this.ocupado()) return;
    this.claveEjecucion ??= nuevoId();
    this.ocupado.set(true);
    this.mensaje.set(null);
    try {
      await this.api.ejecutar(this.campanaId(), f.id, recorridoId, this.claveEjecucion);
      this.claveEjecucion = null;
      this.confirmando.set(false);
      this.mensaje.set({ texto: 'Listo: la automatización empezó con esa persona. Mira cómo va en «Ver ejecuciones».', malo: false });
    } catch (e) {
      this.mensaje.set({ texto: textoError(e, 'No se pudo ejecutar. Vuelve a intentarlo.'), malo: true });
    } finally {
      this.ocupado.set(false);
    }
  }

  protected async verEjecuciones(f: RecorridoFlujo): Promise<void> {
    this.abrirPanel(f, 'ejecuciones');
    this.filas.set([]);
    this.siguiente.set(null);
    await this.cargarEjecuciones(f, 0);
  }

  protected async masEjecuciones(f: RecorridoFlujo): Promise<void> {
    const p = this.siguiente();
    if (p !== null) await this.cargarEjecuciones(f, p);
  }

  private async cargarEjecuciones(f: RecorridoFlujo, pagina: number): Promise<void> {
    this.ocupado.set(true);
    try {
      const r = await this.api.ejecuciones(this.campanaId(), f.id, pagina);
      this.filas.update((a) => [...a, ...r.items]);
      this.siguiente.set(r.siguiente ?? null);
    } catch (e) {
      this.mensaje.set({ texto: textoError(e, 'No se pudieron cargar las ejecuciones.'), malo: true });
    } finally {
      this.ocupado.set(false);
    }
  }
}

function textoError(e: unknown, respaldo: string): string {
  if (e instanceof ErrorConversacion) return e.message;
  return errorLegible(e, respaldo);
}
