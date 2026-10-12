import { NgTemplateOutlet } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import {
  Component,
  ElementRef,
  Injector,
  OnInit,
  afterNextRender,
  computed,
  inject,
  input,
  output,
  signal,
} from '@angular/core';
import type { Angulo, Contenido, VersionFlyer } from '../../../core/api/models';
import { SettingsStore } from '../../../core/settings/settings-store';
import { FlyerService, nuevaPeticion } from './flyer.service';
import { ANGULOS, avisoDeError, type Aviso } from './textos-flyer';

/** Los límites de FR-002, los mismos que comprueba `ContenidoFlyer` en el servidor. */
const LIMITE = {
  antetitulo: 40,
  titular: 45,
  titularAcento: 45,
  bajada: 100,
  pregunta: 70,
  punto: 46,
  accion: 30,
  pie: 60,
  fotoIdeal: 600,
} as const;
const ANTETITULO_PALABRAS = [2, 3] as const;
const NOTA_PALABRAS = [3, 5] as const;
/** El techo del formato cuadrado, el más estrecho (FR-008): a mano no se acorta, se avisa. */
const TITULAR_MAX_PALABRAS = 8;

type Texto =
  | 'antetitulo'
  | 'titular'
  | 'titularAcento'
  | 'bajada'
  | 'pregunta'
  | 'accion'
  | 'pie'
  | 'notaMargen'
  | 'fotoIdeal';

export interface Borrador extends Record<Texto, string> {
  angulo: Angulo;
  /** Siempre 2: el segundo es opcional. */
  puntos: string[];
  /** Siempre 4, todas opcionales. */
  etiquetas: string[];
}

interface CampoTexto {
  clave: Texto;
  nombre: string;
  ayuda: string;
  max?: number;
  palabras?: readonly [number, number];
  largo?: boolean;
}

/** En el orden de FR-002. Entre la pregunta y el botón van las etiquetas y los puntos. */
const ARRIBA: CampoTexto[] = [
  {
    clave: 'antetitulo',
    nombre: 'Antetítulo',
    ayuda: 'Qué tipo de cosa es, en 2 o 3 palabras: «SESIÓN PRIVADA».',
    max: LIMITE.antetitulo,
    palabras: ANTETITULO_PALABRAS,
  },
  {
    clave: 'titular',
    nombre: 'Titular',
    ayuda: 'La primera mitad: el problema o el deseo, nunca el formato del evento.',
    max: LIMITE.titular,
  },
  {
    clave: 'titularAcento',
    nombre: 'Segunda mitad del titular',
    ayuda: 'Va en otro color; con la primera se lee como una sola frase.',
    max: LIMITE.titularAcento,
  },
  {
    clave: 'bajada',
    nombre: 'Bajada',
    ayuda: 'Qué es y para quién, en una línea.',
    max: LIMITE.bajada,
    largo: true,
  },
  {
    clave: 'pregunta',
    nombre: 'Pregunta (opcional)',
    ayuda: 'Corta y en segunda persona.',
    max: LIMITE.pregunta,
  },
];
const ABAJO: CampoTexto[] = [
  {
    clave: 'accion',
    nombre: 'Botón',
    ayuda: 'La acción, en imperativo o como acceso: «RESERVA TU LUGAR».',
    max: LIMITE.accion,
  },
  {
    clave: 'pie',
    nombre: 'Pie (opcional)',
    ayuda:
      'Una condición o dato práctico, como los cupos. Puede decir por qué canal escribir, nunca el teléfono, el enlace ni el correo.',
    max: LIMITE.pie,
  },
  {
    clave: 'notaMargen',
    nombre: 'Nota al margen (opcional)',
    ayuda: 'Algo que el titular no dice, de 3 a 5 palabras.',
    palabras: NOTA_PALABRAS,
  },
  {
    clave: 'fotoIdeal',
    nombre: 'Dirección de foto (opcional)',
    ayuda: 'Qué foto tomar: qué se ve, dónde, qué hace la persona y con qué expresión.',
    max: LIMITE.fotoIdeal,
    largo: true,
  },
];

const SEGMENTOS =
  typeof Intl.Segmenter === 'function'
    ? new Intl.Segmenter('es', { granularity: 'grapheme' })
    : null;

/** Como lo deja el servidor: sin espacios en los extremos y uno solo entre palabras. */
export function limpio(texto: string | null | undefined): string {
  return (texto ?? '').trim().replace(/\s+/g, ' ');
}

/** Caracteres tal como se ven, igual que el servidor: una letra con tilde o un emoji cuentan uno. */
export function caracteres(texto: string | null | undefined): number {
  const t = limpio(texto);
  return SEGMENTOS ? Array.from(SEGMENTOS.segment(t)).length : Array.from(t).length;
}

/** Palabras separadas por espacios, como las cuenta la plantilla. */
export function palabras(texto: string | null | undefined): number {
  const t = limpio(texto);
  return t ? t.split(' ').length : 0;
}

/**
 * Lo que se ve que no cumple FR-002 mientras se escribe, por campo (`titular`, `puntos[1]`…). No
 * impide guardar (entrevista de T041): el servidor tiene la última palabra con su 422. Un campo
 * obligatorio vacío no se marca aquí; lo dice el servidor si se intenta guardar.
 */
export function avisosDelBorrador(b: Borrador): Record<string, string> {
  const avisos: Record<string, string> = {};
  for (const c of [...ARRIBA, ...ABAJO]) {
    const valor = b[c.clave];
    if (c.max && caracteres(valor) > c.max) {
      avisos[c.clave] = `Tiene ${caracteres(valor)} caracteres; el máximo es ${c.max}.`;
    } else if (c.palabras && valor.trim()) {
      const n = palabras(valor);
      const [min, max] = c.palabras;
      if (n < min || n > max) {
        avisos[c.clave] =
          `Tiene ${n === 1 ? '1 palabra' : n + ' palabras'}; van de ${min} a ${max}.`;
      }
    }
  }
  b.puntos.forEach((p, i) => {
    if (caracteres(p) > LIMITE.punto) {
      avisos[`puntos[${i}]`] = `Tiene ${caracteres(p)} caracteres; el máximo es ${LIMITE.punto}.`;
    }
  });
  b.etiquetas.forEach((e, i) => {
    if (palabras(e) > 1) {
      avisos[`etiquetas[${i}]`] = 'Cada etiqueta es una sola palabra.';
    }
  });
  return avisos;
}

/**
 * El límite de FR-002 de un campo (`titular`, `puntos[1]`, `etiquetas[0]`…), para el contador de
 * quien escribe fuera de este formulario: el campo sobre el lienzo (specs/005, T032). Son los mismos
 * de `avisosDelBorrador`; una etiqueta es una sola palabra. Null si el campo no tiene límite.
 */
export function limiteDeCampo(
  campo: string,
): { max?: number; palabras?: readonly [number, number] } | null {
  if (/^puntos\[\d+\]$/.test(campo)) {
    return { max: LIMITE.punto };
  }
  if (/^etiquetas\[\d+\]$/.test(campo)) {
    return { palabras: [1, 1] };
  }
  const c = [...ARRIBA, ...ABAJO].find((x) => x.clave === campo);
  return c && (c.max || c.palabras) ? { max: c.max, palabras: c.palabras } : null;
}

/**
 * El editor del texto del flyer (specs/003, US4, FR-002, FR-015, FR-016, T041). Un campo por cada
 * uno de FR-002, con su límite y un contador a la vista. Guardar crea siempre una versión nueva: la
 * de partida no cambia.
 *
 * - Se abre desde una versión, para corregirla, o vacío, para escribir desde cero: junto a
 *   «Generar» y en el aviso de cuando la IA no responde (entrevista de T041).
 * - Pasar un límite pone el contador en rojo y lo dice bajo el campo, pero no impide guardar
 *   (entrevista de T041). El 422 del servidor trae `fallas`, y cada una se marca en su campo. El 422
 *   de una corrección que no cambia nada se avisa sin guardar.
 * - Un titular de más de 8 palabras se avisa y se guarda; la versión sale con `titularSobra`.
 * - No tiene vista previa propia (specs/005, T010): cada cambio sale por `borrador`, ya limpio, y el
 *   lienzo de la pantalla lo pinta al momento (FR-107).
 * - Guardar firma la auditoría con el nombre de Ajustes; sin él, el servidor firma «consola» (T004).
 * - El `idPeticion` se reutiliza si se reintenta sin cambiar nada, y se renueva con cada cambio.
 */
@Component({
  selector: 'app-editor-contenido',
  template: `
    @let b = escrito();
    <form class="editor" (submit)="$event.preventDefault(); guardar()" novalidate>
      <div class="campo">
        <label for="f-angulo">Ángulo</label>
        <select
          id="f-angulo"
          [value]="b.angulo"
          (change)="cambiar('angulo', $any($event.target).value)"
          aria-describedby="ayuda-angulo"
        >
          @for (a of angulos; track a.id) {
            <option [value]="a.id" [selected]="a.id === b.angulo">{{ a.nombre }}</option>
          }
        </select>
        <small class="nota" id="ayuda-angulo">{{ guiaAngulo() }}</small>
      </div>

      @for (c of arriba; track c.clave) {
        <ng-container
          *ngTemplateOutlet="campoTexto; context: { $implicit: c, valor: b[c.clave] }"
        />
      }

      <fieldset class="grupo">
        <legend>Etiquetas (opcionales)</legend>
        <small class="nota"
          >Palabras sueltas para el riel lateral, hasta 4: «MENTE», «RUMBO».</small
        >
        <div class="etiquetas">
          @for (e of b.etiquetas; track $index) {
            <div class="campo">
              <label class="sr-only" [for]="'f-etiquetas-' + $index"
                >Etiqueta {{ $index + 1 }}</label
              >
              <input
                type="text"
                [id]="'f-etiquetas-' + $index"
                [value]="e"
                (input)="cambiarLista('etiquetas', $index, $any($event.target).value)"
                [attr.aria-invalid]="mensaje('etiquetas[' + $index + ']') ? true : null"
                [attr.aria-describedby]="'m-etiquetas-' + $index"
              />
              <small class="mensaje" [id]="'m-etiquetas-' + $index">{{
                mensaje('etiquetas[' + $index + ']')
              }}</small>
            </div>
          }
        </div>
        @if (mensaje('etiquetas'); as m) {
          <small class="mensaje">{{ m }}</small>
        }
      </fieldset>

      <fieldset class="grupo">
        <legend>Puntos</legend>
        <small class="nota"
          >Qué se lleva quien va, concreto y sin adjetivos. Uno o dos, de hasta
          {{ limitePunto }} caracteres.</small
        >
        @for (p of b.puntos; track $index) {
          <div class="campo">
            <span class="cabeza">
              <label [for]="'f-puntos-' + $index"
                >Punto {{ $index + 1 }}{{ $index === 1 ? ' (opcional)' : '' }}</label
              >
              <small
                class="contador"
                [id]="'c-puntos-' + $index"
                [class.pasa]="caracteres(p) > limitePunto"
                >{{ caracteres(p) }}/{{ limitePunto }}</small
              >
            </span>
            <input
              type="text"
              [id]="'f-puntos-' + $index"
              [value]="p"
              (input)="cambiarLista('puntos', $index, $any($event.target).value)"
              [attr.aria-invalid]="mensaje('puntos[' + $index + ']') ? true : null"
              [attr.aria-describedby]="'c-puntos-' + $index + ' m-puntos-' + $index"
            />
            <small class="mensaje" [id]="'m-puntos-' + $index">{{
              mensaje('puntos[' + $index + ']')
            }}</small>
          </div>
        }
        @if (mensaje('puntos'); as m) {
          <small class="mensaje">{{ m }}</small>
        }
      </fieldset>

      @for (c of abajo; track c.clave) {
        <ng-container
          *ngTemplateOutlet="campoTexto; context: { $implicit: c, valor: b[c.clave] }"
        />
      }

      @if (aviso(); as a) {
        <p
          class="caja"
          [class.aviso]="a.tono === 'aviso'"
          [class.mal]="a.tono === 'mal'"
          role="alert"
        >
          {{ a.texto }}
        </p>
      }

      @if (confirmarSalida()) {
        <!--
          La pregunta se lleva el foco a «Seguir escribiendo», lo que no pierde nada; Esc es seguir
          escribiendo y el foco vuelve a «Cancelar» (T035).
        -->
        <div
          class="caja aviso"
          role="group"
          aria-labelledby="p-salir-editor"
          (keydown.escape)="seguir()"
        >
          <p id="p-salir-editor">Lo que escribiste no se ha guardado y se pierde.</p>
          <span class="acciones">
            <button type="button" (click)="cancelado.emit()">Descartar lo escrito</button>
            <button type="button" class="enlace seguir" (click)="seguir()">
              Seguir escribiendo
            </button>
          </span>
        </div>
      } @else {
        <span class="acciones">
          <button type="submit" class="primary" [attr.aria-disabled]="guardando() || null">
            {{ guardando() ? 'Guardando…' : 'Guardar como versión nueva' }}
          </button>
          <button
            type="button"
            class="cancelar"
            (click)="salir()"
            [attr.aria-disabled]="guardando() || null"
          >
            Cancelar
          </button>
        </span>
      }
    </form>

    <ng-template #campoTexto let-c let-valor="valor">
      <div class="campo">
        <span class="cabeza">
          <label [for]="'f-' + c.clave">{{ c.nombre }}</label>
          @if (c.palabras) {
            <small class="contador" [id]="'c-' + c.clave" [class.pasa]="!!mensaje(c.clave)"
              >{{ palabras(valor) }} {{ palabras(valor) === 1 ? 'palabra' : 'palabras' }}</small
            >
          } @else if (c.max) {
            <small class="contador" [id]="'c-' + c.clave" [class.pasa]="caracteres(valor) > c.max"
              >{{ caracteres(valor) }}/{{ c.max }}</small
            >
          }
        </span>
        @if (c.largo) {
          <textarea
            rows="2"
            [value]="valor"
            [id]="'f-' + c.clave"
            [attr.name]="c.clave"
            (input)="cambiar(c.clave, $any($event.target).value)"
            [attr.aria-invalid]="mensaje(c.clave) ? true : null"
            [attr.aria-describedby]="'c-' + c.clave + ' a-' + c.clave + ' m-' + c.clave"
          ></textarea>
        } @else {
          <input
            type="text"
            [value]="valor"
            [id]="'f-' + c.clave"
            [attr.name]="c.clave"
            (input)="cambiar(c.clave, $any($event.target).value)"
            [attr.aria-invalid]="mensaje(c.clave) ? true : null"
            [attr.aria-describedby]="'c-' + c.clave + ' a-' + c.clave + ' m-' + c.clave"
          />
        }
        <small class="nota" [id]="'a-' + c.clave">{{ c.ayuda }}</small>
        <small class="mensaje" [id]="'m-' + c.clave">{{ mensaje(c.clave) }}</small>
        @if (c.clave === 'titularAcento' && palabrasTitular() > techo) {
          <p class="caja aviso" role="status">
            El titular completo tiene {{ palabrasTitular() }} palabras: en el formato cuadrado
            {{
              palabrasTitular() - techo === 1 ? 'sobra 1' : 'sobran ' + (palabrasTitular() - techo)
            }}. Se puede guardar, pero conviene acortarlo.
          </p>
        }
      </div>
    </ng-template>
  `,
  imports: [NgTemplateOutlet],
  styleUrl: '../campanas.css',
  styles: `
    .editor {
      display: flex;
      flex-direction: column;
      gap: var(--e-3);
    }
    .cabeza {
      display: flex;
      justify-content: space-between;
      align-items: baseline;
      gap: var(--e-2);
    }
    .contador {
      font-size: 0.875rem;
      color: var(--texto-sec);
      font-variant-numeric: tabular-nums;
      white-space: nowrap;
    }
    .contador.pasa,
    .mensaje {
      color: var(--mal-texto);
      font-weight: 600;
    }
    .mensaje {
      font-size: 0.875rem;
    }
    .mensaje:empty {
      display: none;
    }
    .grupo {
      border: none;
      margin: 0;
      padding: 0;
      display: flex;
      flex-direction: column;
      gap: var(--e-2);
    }
    .grupo legend {
      font-weight: 600;
      margin-bottom: var(--e-1);
    }
    .etiquetas {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(8rem, 1fr));
      gap: var(--e-2);
    }
    input,
    textarea,
    select {
      min-height: 44px;
    }
    [aria-invalid='true'] {
      border-color: var(--mal-texto);
    }
    .caja p {
      margin: 0 0 var(--e-2);
    }
  `,
})
export class EditorContenido implements OnInit {
  readonly campanaId = input.required<string>();
  /** La versión que se corrige, o null para escribir desde cero. */
  readonly base = input<VersionFlyer | null>(null);
  /** El ángulo con que empieza si se escribe desde cero: el elegido para generar. */
  readonly anguloInicial = input<Angulo>('ESPEJO');

  /**
   * El contenido tal como va, al abrir y en cada cambio: el editor no tiene vista previa propia, lo
   * pinta el lienzo al momento (specs/005, FR-107, T010).
   */
  readonly borrador = output<Contenido>();
  /**
   * El ángulo elegido, al abrir y en cada cambio: escrita desde cero, la versión va en el diseño de
   * su ángulo, y el lienzo lo sigue (T060).
   */
  readonly anguloElegido = output<Angulo>();
  readonly guardada = output<VersionFlyer>();
  readonly cancelado = output<void>();

  private readonly flyer = inject(FlyerService);
  private readonly ajustes = inject(SettingsStore);
  private readonly anfitrion = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly injector = inject(Injector);

  protected readonly angulos = ANGULOS;
  protected readonly arriba = ARRIBA;
  protected readonly abajo = ABAJO;
  protected readonly limitePunto = LIMITE.punto;
  protected readonly techo = TITULAR_MAX_PALABRAS;
  protected readonly caracteres = caracteres;
  protected readonly palabras = palabras;

  /** Lo escrito en el formulario, casilla por casilla. */
  protected readonly escrito = signal<Borrador>(vacio('ESPEJO'));
  protected readonly guardando = signal(false);
  protected readonly aviso = signal<Aviso | null>(null);
  protected readonly confirmarSalida = signal(false);
  /** Las `fallas` del último 422, por campo; se borra la de un campo al tocarlo. */
  private readonly fallas = signal<Record<string, string>>({});
  private readonly tocado = signal(false);
  /** Se reutiliza al reintentar sin cambios; un cambio pide uno nuevo. */
  private peticion: string | null = null;

  private readonly avisos = computed(() => avisosDelBorrador(this.escrito()));
  protected readonly palabrasTitular = computed(
    () => palabras(this.escrito().titular) + palabras(this.escrito().titularAcento),
  );
  protected readonly guiaAngulo = computed(
    () => ANGULOS.find((a) => a.id === this.escrito().angulo)?.guia ?? '',
  );

  ngOnInit(): void {
    const base = this.base();
    this.escrito.set(base ? desdeVersion(base) : vacio(this.anguloInicial()));
    this.borrador.emit(contenidoDe(this.escrito()));
    this.anguloElegido.emit(this.escrito().angulo);
  }

  /** Lo que se dice bajo un campo: primero lo que dijo el servidor, si no, lo que se ve al escribir. */
  protected mensaje(campo: string): string {
    return this.fallas()[campo] ?? this.avisos()[campo] ?? '';
  }

  protected cambiar(clave: Texto | 'angulo', valor: string): void {
    this.escrito.update((b) => ({ ...b, [clave]: valor }));
    this.olvidar(clave);
    if (clave === 'angulo') {
      this.anguloElegido.emit(valor as Angulo);
    }
  }

  protected cambiarLista(lista: 'puntos' | 'etiquetas', i: number, valor: string): void {
    this.escrito.update((b) => ({
      ...b,
      [lista]: b[lista].map((x, j) => (j === i ? valor : x)),
    }));
    this.olvidar(`${lista}[${i}]`, lista);
  }

  protected salir(): void {
    if (this.guardando()) {
      return;
    }
    if (this.tocado()) {
      this.confirmarSalida.set(true);
      this.enfocarDespues('.seguir');
    } else {
      this.cancelado.emit();
    }
  }

  /** «Seguir escribiendo» o Esc: la pregunta se va y el foco vuelve a «Cancelar». */
  protected seguir(): void {
    this.confirmarSalida.set(false);
    this.enfocarDespues('button.cancelar');
  }

  private enfocarDespues(selector: string): void {
    afterNextRender(
      () => this.anfitrion.nativeElement.querySelector<HTMLElement>(selector)?.focus(),
      { injector: this.injector },
    );
  }

  protected async guardar(): Promise<void> {
    if (this.guardando()) {
      return;
    }
    const b = this.escrito();
    const { contenido, puntos, etiquetas } = paraEnviar(b);
    this.peticion ??= nuevaPeticion();
    this.guardando.set(true);
    this.aviso.set(null);
    try {
      const v = await this.flyer.escribir(
        this.campanaId(),
        {
          angulo: b.angulo,
          contenido,
          versionBaseId: this.base()?.id ?? null,
          fotoIdeal: limpio(b.fotoIdeal) || null,
          actor: this.ajustes.staffUsuario().trim() || null,
        },
        this.peticion,
      );
      this.guardada.emit(v);
    } catch (e) {
      const fallas = fallasDe(e);
      if (fallas.length) {
        const porCampo: Record<string, string> = {};
        for (const f of fallas) {
          porCampo[enElFormulario(f.campo, puntos, etiquetas)] = f.mensaje;
        }
        this.fallas.set(porCampo);
        this.aviso.set({
          tono: 'aviso',
          texto:
            fallas.length === 1
              ? 'No se guardó: hay 1 cosa por corregir, marcada en su campo.'
              : `No se guardó: hay ${fallas.length} cosas por corregir, marcadas en su campo.`,
        });
        afterNextRender(
          () =>
            this.anfitrion.nativeElement
              .querySelector<HTMLElement>('[aria-invalid="true"]')
              ?.focus(),
          { injector: this.injector },
        );
      } else {
        this.aviso.set(avisoDeError(e, 'guardar la versión'));
      }
    } finally {
      this.guardando.set(false);
    }
  }

  private olvidar(...campos: string[]): void {
    this.peticion = null;
    this.tocado.set(true);
    this.confirmarSalida.set(false);
    if (campos.some((c) => c in this.fallas())) {
      this.fallas.update((f) => {
        const resto = { ...f };
        campos.forEach((c) => delete resto[c]);
        return resto;
      });
    }
    this.borrador.emit(contenidoDe(this.escrito()));
  }
}

function vacio(angulo: Angulo): Borrador {
  return {
    angulo,
    antetitulo: '',
    titular: '',
    titularAcento: '',
    bajada: '',
    pregunta: '',
    puntos: ['', ''],
    etiquetas: ['', '', '', ''],
    accion: '',
    pie: '',
    notaMargen: '',
    fotoIdeal: '',
  };
}

export function desdeVersion(v: VersionFlyer): Borrador {
  const c = v.contenido;
  const relleno = (lista: string[] | null | undefined, largo: number) =>
    Array.from({ length: largo }, (_, i) => lista?.[i] ?? '');
  return {
    angulo: v.angulo ?? 'ESPEJO',
    antetitulo: c?.antetitulo ?? '',
    titular: c?.titular ?? '',
    titularAcento: c?.titularAcento ?? '',
    bajada: c?.bajada ?? '',
    pregunta: c?.pregunta ?? '',
    puntos: relleno(c?.puntos, 2),
    etiquetas: relleno(c?.etiquetas, 4),
    accion: c?.accion ?? '',
    pie: c?.pie ?? '',
    notaMargen: c?.notaMargen ?? '',
    fotoIdeal: v.fotoIdeal ?? '',
  };
}

/** Para el lienzo: lo escrito, sin las casillas vacías. */
function contenidoDe(b: Borrador): Contenido {
  return paraEnviar(b).contenido;
}

/**
 * El contenido que se manda, con los opcionales vacíos en null y sin los puntos ni las etiquetas en
 * blanco. Guarda en qué casilla estaba cada uno, para marcar las `fallas` donde se escribieron.
 */
export function paraEnviar(b: Borrador): {
  contenido: Contenido;
  puntos: number[];
  etiquetas: number[];
} {
  const llenos = (lista: string[]) =>
    lista.map((x, i) => [limpio(x), i] as const).filter(([x]) => x !== '');
  const puntos = llenos(b.puntos);
  const etiquetas = llenos(b.etiquetas);
  return {
    contenido: {
      antetitulo: limpio(b.antetitulo),
      titular: limpio(b.titular),
      titularAcento: limpio(b.titularAcento),
      bajada: limpio(b.bajada),
      pregunta: limpio(b.pregunta) || null,
      etiquetas: etiquetas.length ? etiquetas.map(([x]) => x) : null,
      puntos: puntos.map(([x]) => x),
      accion: limpio(b.accion),
      pie: limpio(b.pie) || null,
      notaMargen: limpio(b.notaMargen) || null,
    },
    puntos: puntos.map(([, i]) => i),
    etiquetas: etiquetas.map(([, i]) => i),
  };
}

/** `puntos[0]` del servidor es el primer punto escrito, que puede estar en la segunda casilla. */
export function enElFormulario(campo: string, puntos: number[], etiquetas: number[]): string {
  const m = /^(puntos|etiquetas)\[(\d+)\]$/.exec(campo);
  if (!m) {
    return campo;
  }
  const casilla = (m[1] === 'puntos' ? puntos : etiquetas)[Number(m[2])];
  return casilla === undefined ? m[1] : `${m[1]}[${casilla}]`;
}

export function fallasDe(e: unknown): { campo: string; mensaje: string }[] {
  if (!(e instanceof HttpErrorResponse) || e.status !== 422) {
    return [];
  }
  const fallas = (e.error as { fallas?: unknown } | null)?.fallas;
  return Array.isArray(fallas)
    ? fallas.filter(
        (f): f is { campo: string; mensaje: string } =>
          typeof f?.campo === 'string' && typeof f?.mensaje === 'string',
      )
    : [];
}
