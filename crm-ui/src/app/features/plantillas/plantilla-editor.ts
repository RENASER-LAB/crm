import { Component, computed, inject, input, output, signal } from '@angular/core';
import { errorLegible } from '../../core/eventos/gestion-eventos';
import {
  BorradorPlantilla,
  CategoriaPlantilla,
  LIMITES_PLANTILLA,
  NOMBRE_PASO,
  PRESETS,
  PasoPlantilla,
  PlantillaWa,
  PlantillasApi,
  conEjemplos,
  cuantasVariables,
  cuerpoParaMandar,
  ejemplosPara,
  insertarVariable,
  nombreDesdeTitulo,
  validarPlantilla,
} from '../../core/plantillas/plantillas-api';

/**
 * «Nueva plantilla»: se escribe como un mensaje, se ve como llegará y se manda a Meta.
 *
 * El nombre técnico sale solo del título (Meta exige `snake_case`), las variables se insertan con
 * un botón para que no haya huecos en la numeración, y cada una pide su ejemplo porque sin
 * ejemplos Meta la rechaza. Los errores se muestran mientras se escribe, no al pulsar.
 */
@Component({
  selector: 'app-plantilla-editor',
  template: `
    <section class="card editor" aria-labelledby="t-nueva">
      <header class="cabecera">
        <h2 id="t-nueva">Nueva plantilla</h2>
        <button type="button" class="cerrar" (click)="cerrar.emit()" aria-label="Cerrar sin crear">✕</button>
      </header>

      <div class="presets" role="group" aria-label="Empezar desde un paso del flujo">
        <span class="muted">Empezar desde:</span>
        @for (p of pasos; track p) {
          <button type="button" class="chip" [class.activo]="presetActivo() === p" (click)="usarPreset(p)">{{ nombrePaso[p] }}</button>
        }
      </div>
      @if (presetActivo(); as p) {
        <div class="significado">
          <p>Para el paso <strong>{{ nombrePaso[p] }}</strong> del flujo. El CRM rellena cada variable así:</p>
          <ol>
            @for (s of presets[p].significado; track $index) {
              <li><code>{{ marca($index) }}</code> {{ s }}</li>
            }
          </ol>
        </div>
      }

      <div class="rejilla">
        <div class="formulario">
          <div class="fila">
            <label class="campo">
              <span class="rotulo">Título</span>
              <input [value]="titulo()" (input)="ponerTitulo(valor($event))" placeholder="Ej.: Recordatorio 2 horas antes" />
            </label>
            <label class="campo">
              <span class="rotulo">Nombre en Meta</span>
              <input class="mono" [value]="b().nombre" (input)="ponerNombre(valor($event))" spellcheck="false"
                     aria-describedby="ayuda-nombre" />
              <small id="ayuda-nombre" class="muted">Minúsculas y guiones bajos. Sale del título.</small>
            </label>
          </div>

          <fieldset class="categoria">
            <legend class="rotulo">Categoría</legend>
            <div class="opciones">
              @for (c of categorias; track c.valor) {
                <label class="opcion" [class.elegida]="b().categoria === c.valor">
                  <input type="radio" name="categoria" [value]="c.valor" [checked]="b().categoria === c.valor"
                         (change)="cambiar({ categoria: c.valor })" />
                  {{ c.texto }}
                </label>
              }
            </div>
            <small class="muted">Utilidad: avisos de algo que la persona ya pidió (su registro, su entrada). Marketing
              cuesta más por mensaje, y si el texto suena a venta Meta la pasa a Marketing aunque elijas Utilidad.</small>
          </fieldset>

          <div class="campo">
            <div class="rotulo-fila">
              <label class="rotulo" for="cuerpo">Mensaje</label>
              <button type="button" class="insertar" (click)="insertar(area)">+ Insertar variable</button>
            </div>
            <textarea id="cuerpo" #area rows="6" [value]="b().cuerpo" (input)="ponerCuerpo(valor($event))"
                      [placeholder]="ejemploCuerpo"></textarea>
            <small class="muted contador num" [class.error]="b().cuerpo.length > limite">{{ b().cuerpo.length }} / {{ limite }}</small>
          </div>

          @if (b().ejemplos.length) {
            <fieldset class="ejemplos">
              <legend class="rotulo">Ejemplos <span class="muted">(Meta los usa para revisarla)</span></legend>
              @for (e of b().ejemplos; track $index) {
                <label class="ejemplo">
                  <code>{{ marca($index) }}</code>
                  <input [value]="e" (input)="ponerEjemplo($index, valor($event))"
                         [placeholder]="significadoDe($index) ?? 'Ejemplo'" />
                </label>
              }
            </fieldset>
          }

          <fieldset class="botones">
            <legend class="rotulo">Botones de respuesta <span class="muted">(opcional, hasta 3)</span></legend>
            @for (t of b().botones; track $index) {
              <div class="boton-fila">
                <input [value]="t" (input)="ponerBoton($index, valor($event))" [attr.maxlength]="limiteBoton + 10"
                       [attr.aria-label]="'Botón ' + ($index + 1)" placeholder="Ej.: Confirmo" />
                <small class="num muted" [class.error]="t.length > limiteBoton">{{ t.length }}/{{ limiteBoton }}</small>
                <button type="button" class="quitar" (click)="quitarBoton($index)" [attr.aria-label]="'Quitar botón ' + ($index + 1)">✕</button>
              </div>
            }
            @if (b().botones.length < 3) {
              <button type="button" class="mas" (click)="agregarBoton()">+ Botón</button>
            }
          </fieldset>
        </div>

        <aside class="previa" aria-label="Vista previa">
          <span class="rotulo">Así le llega</span>
          <div class="whatsapp">
            <div class="burbuja">
              <p>{{ previa() || 'Escribe el mensaje…' }}</p>
            </div>
            @for (t of botonesPrevia(); track $index) { <div class="boton-wa">{{ t }}</div> }
          </div>
          <p class="muted nota num">{{ variables() }} {{ variables() === 1 ? 'variable' : 'variables' }}</p>
        </aside>
      </div>

      @if (tocado() && errores().length) {
        <ul class="errores error" role="alert">
          @for (e of errores(); track e) { <li>{{ e }}</li> }
        </ul>
      }
      @if (errorEnvio(); as e) { <p class="error envio" role="alert">{{ e }}</p> }

      <footer class="pie">
        <button type="button" (click)="cerrar.emit()">Cancelar</button>
        <button type="button" class="primary" (click)="enviar()" [disabled]="enviando() || (tocado() && errores().length > 0)">
          {{ enviando() ? 'Enviando…' : 'Enviar a revisión' }}
        </button>
      </footer>
    </section>
  `,
  styles: `
    :host { display: block; }
    .editor { padding: var(--e-5); display: flex; flex-direction: column; gap: var(--e-4); overflow: visible; }
    .cabecera { display: flex; justify-content: space-between; align-items: center; }
    h2 { margin: 0; font-size: 1.05rem; }
    .cerrar { border: none; background: none; padding: var(--e-1) var(--e-2); }
    .presets { display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-2); font-size: var(--fs-sm); }
    .significado {
      padding: var(--e-3) var(--e-4); border-radius: var(--r-sm); background: var(--superficie-2);
      font-size: var(--fs-sm);
    }
    .significado p { margin: 0 0 var(--e-1); }
    .significado ol { margin: 0; padding: 0; list-style: none; display: grid; gap: 0.15rem; }
    code, .mono { font-family: var(--mono); font-size: 0.875rem; }
    .rejilla { display: grid; grid-template-columns: minmax(0, 1fr) minmax(15rem, 20rem); gap: var(--e-5); align-items: start; }
    .formulario { display: flex; flex-direction: column; gap: var(--e-4); min-width: 0; }
    .fila { display: flex; flex-wrap: wrap; gap: var(--e-4); }
    .fila > .campo { flex: 1 1 12rem; }
    .campo { display: flex; flex-direction: column; gap: var(--e-1); min-width: 0; }
    .rotulo { font-size: var(--fs-sm); font-weight: 600; }
    .rotulo .muted { font-weight: 400; }
    .rotulo-fila { display: flex; justify-content: space-between; align-items: center; gap: var(--e-2); }
    .insertar { font-size: var(--fs-sm); padding: 0.25rem 0.6rem; }
    textarea { font: inherit; padding: 0.55rem 0.7rem; border: 1px solid var(--borde-fuerte); border-radius: var(--r-sm); resize: vertical; background: var(--superficie); color: inherit; }
    textarea:focus { border-color: var(--tinta); }
    .contador { align-self: flex-end; }
    fieldset { border: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: var(--e-2); min-width: 0; }
    legend { margin-bottom: var(--e-2); padding: 0; }
    .opciones { display: flex; flex-wrap: wrap; gap: var(--e-2); }
    .opcion {
      display: inline-flex; align-items: center; gap: var(--e-2); padding: 0.4rem 0.8rem;
      border: 1px solid var(--borde-fuerte); border-radius: var(--r-sm); font-size: var(--fs-sm); cursor: pointer;
      transition: border-color var(--t-normal) var(--curva);
    }
    .opcion.elegida { border-color: var(--tinta); box-shadow: 0 0 0 1px var(--tinta); }
    .categoria small { max-width: 60ch; }
    .ejemplo { display: grid; grid-template-columns: 2.5rem minmax(0, 1fr); align-items: center; gap: var(--e-2); }
    .boton-fila { display: grid; grid-template-columns: minmax(0, 1fr) auto auto; align-items: center; gap: var(--e-2); }
    .quitar { border: none; background: none; color: var(--texto-sec); padding: var(--e-1) var(--e-2); }
    .mas {
      align-self: flex-start; border-style: dashed; color: var(--texto-sec); font-size: var(--fs-sm);
    }
    .previa { position: sticky; top: var(--e-4); display: flex; flex-direction: column; gap: var(--e-2); }
    .whatsapp {
      padding: var(--e-3); background: #efeae2; border-radius: var(--r-md);
      display: flex; flex-direction: column; gap: 0.25rem;
    }
    .burbuja { background: #fff; color: #111b21; border-radius: 8px; padding: var(--e-2) var(--e-3); box-shadow: var(--sombra-1); }
    .burbuja p { margin: 0; white-space: pre-line; font-size: 0.875rem; line-height: 1.4; overflow-wrap: anywhere; }
    .boton-wa { background: #fff; border-radius: 8px; text-align: center; padding: 0.4rem; color: #027eb5; font-size: 0.875rem; }
    .nota { margin: 0; font-size: var(--fs-sm); }
    .errores { margin: 0; padding-left: var(--e-5); font-size: var(--fs-sm); display: grid; gap: 0.15rem; }
    .envio { margin: 0; font-size: var(--fs-sm); }
    .pie { display: flex; justify-content: flex-end; gap: var(--e-2); padding-top: var(--e-3); border-top: 1px solid var(--borde); }
    button:focus-visible, input:focus-visible, textarea:focus-visible { outline: 2px solid var(--tinta); outline-offset: 2px; }

    @media (max-width: 48rem) {
      .editor { padding: var(--e-4); }
      .rejilla { grid-template-columns: minmax(0, 1fr); }
      .previa { position: static; }
    }
  `,
})
export class PlantillaEditor {
  private readonly api = inject(PlantillasApi);

  /** Paso con el que se abre (viene del flujo del evento con «Crear plantilla»). */
  readonly preset = input<PasoPlantilla | null>(null);
  /** Nombres ya usados: un duplicado se avisa antes de mandarlo. */
  readonly existentes = input<readonly string[]>([]);
  /** La cuenta de WhatsApp en la que se crea (spec 032); nulo = la de siempre. */
  readonly cuentaId = input<string | null>(null);
  readonly creada = output<PlantillaWa>();
  readonly cerrar = output<void>();

  protected readonly pasos = Object.keys(PRESETS) as PasoPlantilla[];
  protected readonly presets = PRESETS;
  protected readonly nombrePaso = NOMBRE_PASO;
  protected readonly limite = LIMITES_PLANTILLA.cuerpo;
  protected readonly limiteBoton = LIMITES_PLANTILLA.boton;
  protected readonly categorias: { valor: CategoriaPlantilla; texto: string }[] = [
    { valor: 'UTILIDAD', texto: 'Utilidad' },
    { valor: 'MARKETING', texto: 'Marketing' },
  ];

  protected readonly titulo = signal('');
  protected readonly b = signal<BorradorPlantilla>({ nombre: '', categoria: 'UTILIDAD', cuerpo: '', ejemplos: [], botones: [] });
  protected readonly presetActivo = signal<PasoPlantilla | null>(null);
  protected readonly tocado = signal(false);
  protected readonly enviando = signal(false);
  protected readonly errorEnvio = signal<string | null>(null);
  private nombreTocado = false;

  protected readonly errores = computed(() => validarPlantilla(this.b(), this.existentes()));
  protected readonly variables = computed(() => cuantasVariables(this.b().cuerpo));
  protected readonly previa = computed(() => conEjemplos(this.b().cuerpo, this.b().ejemplos));
  protected readonly botonesPrevia = computed(() => this.b().botones.map((t) => t.trim()).filter(Boolean));

  ngOnInit(): void {
    const p = this.preset();
    if (p) this.usarPreset(p);
  }

  protected readonly ejemploCuerpo = 'Hola {{1}}, te recordamos que…';

  /** `{{n}}` para mostrar: escrito en la plantilla, Angular lo leería como interpolación. */
  protected marca(i: number): string {
    return `{{${i + 1}}}`;
  }

  protected valor(e: Event): string {
    return (e.target as HTMLInputElement).value;
  }

  protected usarPreset(p: PasoPlantilla): void {
    const preset = PRESETS[p];
    this.presetActivo.set(p);
    this.nombreTocado = false;
    this.ponerTitulo(preset.titulo);
    this.b.update((b) => ({ ...b, categoria: 'UTILIDAD', cuerpo: preset.cuerpo, ejemplos: [...preset.ejemplos], botones: [...preset.botones] }));
  }

  protected significadoDe(i: number): string | null {
    const p = this.presetActivo();
    return p ? (PRESETS[p].significado[i] ?? null) : null;
  }

  protected ponerTitulo(t: string): void {
    this.titulo.set(t);
    if (!this.nombreTocado) this.b.update((b) => ({ ...b, nombre: nombreDesdeTitulo(t) }));
  }

  protected ponerNombre(n: string): void {
    this.nombreTocado = true;
    this.b.update((b) => ({ ...b, nombre: n.toLowerCase() }));
  }

  protected cambiar(cambio: Partial<BorradorPlantilla>): void {
    this.b.update((b) => ({ ...b, ...cambio }));
  }

  protected ponerCuerpo(cuerpo: string): void {
    this.b.update((b) => ({ ...b, cuerpo, ejemplos: ejemplosPara(cuerpo, b.ejemplos) }));
  }

  protected insertar(area: HTMLTextAreaElement): void {
    const r = insertarVariable(this.b().cuerpo, area.selectionStart ?? this.b().cuerpo.length, area.selectionEnd ?? undefined);
    this.ponerCuerpo(r.cuerpo);
    area.value = r.cuerpo;
    area.focus();
    area.setSelectionRange(r.cursor, r.cursor);
  }

  protected ponerEjemplo(i: number, v: string): void {
    this.b.update((b) => ({ ...b, ejemplos: b.ejemplos.map((e, j) => (j === i ? v : e)) }));
  }

  protected ponerBoton(i: number, v: string): void {
    this.b.update((b) => ({ ...b, botones: b.botones.map((t, j) => (j === i ? v : t)) }));
  }

  protected agregarBoton(): void {
    this.b.update((b) => (b.botones.length >= 3 ? b : { ...b, botones: [...b.botones, ''] }));
  }

  protected quitarBoton(i: number): void {
    this.b.update((b) => ({ ...b, botones: b.botones.filter((_, j) => j !== i) }));
  }

  protected async enviar(): Promise<void> {
    this.tocado.set(true);
    this.errorEnvio.set(null);
    if (this.errores().length) return;
    this.enviando.set(true);
    try {
      this.creada.emit(await this.api.crear(cuerpoParaMandar(this.b()), this.cuentaId()));
    } catch (e) {
      this.errorEnvio.set(errorLegible(e, 'No se pudo enviar la plantilla.').replace('Ese cambio choca con datos que ya existen.', 'Ya existe una plantilla con ese nombre.'));
    } finally {
      this.enviando.set(false);
    }
  }
}
