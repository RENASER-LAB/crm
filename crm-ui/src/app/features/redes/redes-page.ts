import {
  ChangeDetectionStrategy,
  Component,
  DOCUMENT,
  OnInit,
  computed,
  effect,
  inject,
  signal,
} from '@angular/core';
import { fechaHoraLima, fechaLima } from '../../core/redes/formato';
import {
  AvisoRedes,
  CuentaInstagram,
  EstadoRedes,
  PERIODOS,
  Periodo,
  Publicacion,
  RedesApi,
  ResumenCuenta,
  avisoDeError,
} from '../../core/redes/redes-api';
import { miles } from '../../shared/numeros';
import { Avatar } from '../../shared/ui/avatar';
import { OpcionPestana, Pestanas } from '../../shared/ui/pestanas';
import { ContenidoRedes, idFila } from './contenido-redes';
import { FichaPublicacion } from './ficha-publicacion';
import { ResumenRedes } from './resumen-redes';

/** Las cinco pestañas de la sección, en el orden de la spec (FR-002). */
export const PESTANAS_REDES: readonly OpcionPestana[] = [
  { valor: 'resumen', etiqueta: 'Resumen' },
  { valor: 'contenido', etiqueta: 'Contenido' },
  { valor: 'pipeline', etiqueta: 'Pipeline' },
  { valor: 'calendario', etiqueta: 'Calendario' },
  { valor: 'generador', etiqueta: 'Generador' },
];

/** Comodidades de cada navegador, no datos del equipo (FR-002, FR-007). */
export const CLAVE_PESTANA = 'crm.redes.pestana';
export const CLAVE_CUENTA = 'crm.redes.cuenta';
export const CLAVE_DIAS = 'crm.redes.dias';

function leer(clave: string): string | null {
  try {
    return localStorage.getItem(clave);
  } catch {
    return null; // modo privado o almacenamiento bloqueado
  }
}

function guardar(clave: string, valor: string): void {
  try {
    localStorage.setItem(clave, valor);
  } catch {
    /* sin almacenamiento: la sección sigue, solo no se recuerda */
  }
}

function pestanaGuardada(): string {
  const valor = leer(CLAVE_PESTANA);
  return PESTANAS_REDES.some((p) => p.valor === valor) ? valor! : 'resumen';
}

function diasGuardados(): Periodo {
  const n = Number(leer(CLAVE_DIAS));
  return (PERIODOS as readonly number[]).includes(n) ? (n as Periodo) : 30;
}

/** Un aviso de la cabecera: el tono decide el color y si se anuncia con urgencia. */
interface AvisoCabecera {
  tono: 'aviso' | 'mal';
  texto: string;
}

/**
 * `/redes`: las cuentas de Instagram del equipo, el pipeline de contenido, su calendario y el
 * generador de guiones (specs/006-redes-sociales). Trae al CRM el «Renaser Command Center», con el
 * diseño de la consola.
 *
 * La cabecera (T017) elige la cuenta y el periodo, los recuerda en este navegador, pide «Actualizar»
 * a Meta y avisa de la clave y de la copia guardada. Cada pestaña llega con su historia.
 */
@Component({
  selector: 'app-redes-page',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Pestanas, Avatar, ResumenRedes, ContenidoRedes, FichaPublicacion],
  template: `
    <header class="page-head cabecera">
      <div class="quien">
        @if (foto(); as url) {
          <img
            class="foto"
            [src]="url"
            alt=""
            referrerpolicy="no-referrer"
            (error)="fotoFalla.set(true)"
          />
        } @else if (resumen()?.cuenta?.usuario; as usuario) {
          <app-avatar [nombre]="usuario" tamano="lg" />
        }
        <div>
          <p class="etiqueta-seccion">Redes sociales</p>
          <h1>{{ titulo() }}</h1>
          @if (subtitulo()) {
            <p class="muted sub">{{ subtitulo() }}</p>
          }
        </div>
      </div>
      <div class="acciones controles">
        @if (cuentas().length) {
          <label class="sr-only" for="redes-cuenta">Cuenta de Instagram</label>
          <select
            id="redes-cuenta"
            [value]="ig() ?? ''"
            (change)="elegirCuenta($any($event.target).value)"
          >
            @for (c of cuentas(); track c.igId) {
              <!-- [selected] además de [value] en el <select>: el valor se fija antes de que existan las
                   opciones y el navegador enseñaba la primera, no la abierta. -->
              <option [value]="c.igId" [selected]="c.igId === ig()">
                {{ '@' + c.usuario }} · {{ seguidoresCortos(c) }}
              </option>
            }
          </select>
        }
        <div class="periodos" role="group" aria-label="Periodo">
          @for (d of periodos; track d) {
            <button
              type="button"
              class="chip"
              [class.activo]="dias() === d"
              [attr.aria-pressed]="dias() === d"
              (click)="elegirPeriodo(d)"
            >
              {{ d }} días
            </button>
          }
        </div>
        <button type="button" (click)="actualizar()" [disabled]="cargando()">
          {{ cargando() ? 'Actualizando…' : 'Actualizar' }}
        </button>
      </div>
    </header>

    @for (a of avisos(); track a.texto) {
      <p
        class="aviso-cabecera"
        [attr.data-tono]="a.tono"
        [attr.role]="a.tono === 'mal' ? 'alert' : 'status'"
      >
        {{ a.texto }}
      </p>
    }

    @if (lineaPeriodo(); as linea) {
      <p class="linea-periodo">{{ linea }}</p>
    }

    <app-pestanas
      [opciones]="pestanas"
      etiqueta="Secciones de Redes sociales"
      variante="subrayado"
      [(seleccionada)]="pestana"
    >
      @switch (pestana()) {
        @case ('resumen') {
          @if (resumen(); as r) {
            <app-resumen-redes [resumen]="r" [cargando]="cargando()" />
          } @else if (cargando()) {
            <p class="vacio">Leyendo Instagram…</p>
          } @else {
            <p class="vacio">No hay datos de Instagram para enseñar.</p>
          }
        }
        @case ('contenido') {
          @if (resumen(); as r) {
            <div class="contenido" [class.con-ficha]="abierta()">
              <div class="lista" (keydown.escape)="cerrarFicha()">
                <app-contenido-redes
                  [resumen]="r"
                  [elegida]="abierta()?.publicacion?.id ?? null"
                  (abrir)="abrirFicha($event)"
                />
              </div>
              @if (abierta(); as a) {
                <app-ficha-publicacion
                  [igId]="a.igId"
                  [publicacion]="a.publicacion"
                  [usuario]="r.cuenta.usuario"
                  (cerrar)="cerrarFicha()"
                />
              }
            </div>
          } @else if (cargando()) {
            <p class="vacio">Leyendo Instagram…</p>
          } @else {
            <p class="vacio">No hay publicaciones de Instagram para enseñar.</p>
          }
        }
        @case ('pipeline') {
          <p class="vacio">Aquí irá el pipeline de ideas.</p>
        }
        @case ('calendario') {
          <p class="vacio">Aquí irá el calendario.</p>
        }
        @case ('generador') {
          <p class="vacio">Aquí irá el generador de guiones.</p>
        }
      }
    </app-pestanas>
  `,
  styles: `
    .cabecera {
      align-items: flex-end;
    }
    .quien {
      display: flex;
      align-items: center;
      gap: var(--e-3);
      min-width: 0;
    }
    .quien h1 {
      margin: 0;
      overflow-wrap: anywhere;
    }
    .foto {
      width: 3.25rem;
      height: 3.25rem;
      border-radius: var(--r-full);
      object-fit: cover;
      border: 2px solid var(--acento);
      background: var(--superficie-2);
      flex: none;
    }
    .etiqueta-seccion {
      margin: 0;
      font-size: var(--fs-xs);
      font-weight: 600;
      color: var(--acento-texto);
      text-transform: uppercase;
      letter-spacing: 0.06em;
    }
    .controles {
      flex-wrap: wrap;
    }
    .controles select {
      max-width: 18rem;
    }
    .periodos {
      display: flex;
      gap: var(--e-2);
    }
    .aviso-cabecera {
      margin: 0 0 var(--e-3);
      padding: var(--e-3) var(--e-4);
      border-radius: var(--r-md);
      border: 1px solid;
      font-size: var(--fs-sm);
    }
    .aviso-cabecera[data-tono='aviso'] {
      background: var(--aviso-fondo);
      color: var(--aviso-texto);
      border-color: currentColor;
    }
    .aviso-cabecera[data-tono='mal'] {
      background: var(--mal-fondo);
      color: var(--mal-texto);
      border-color: currentColor;
    }
    /* Contenido con la ficha (specs/008, FR-003): dos columnas desde 1366 px; por debajo, el panel
       tapa la lista él solo (position: fixed en ficha-publicacion.ts). */
    .contenido {
      display: grid;
      grid-template-columns: minmax(0, 1fr);
      gap: var(--e-4);
    }
    .lista {
      min-width: 0;
    }
    @media (min-width: 1366px) {
      .contenido.con-ficha {
        grid-template-columns: minmax(0, 1fr) 30rem;
        align-items: start;
      }
    }
    .linea-periodo {
      margin: 0 0 var(--e-4);
      font-size: var(--fs-sm);
      color: var(--texto-sec);
    }
    .sr-only {
      position: absolute;
      width: 1px;
      height: 1px;
      padding: 0;
      margin: -1px;
      overflow: hidden;
      clip-path: inset(50%);
      white-space: nowrap;
    }
  `,
})
export class RedesPage implements OnInit {
  private readonly api = inject(RedesApi);
  private readonly documento = inject(DOCUMENT);

  protected readonly pestanas = PESTANAS_REDES;
  protected readonly periodos = PERIODOS;
  protected readonly pestana = signal<string | undefined>(pestanaGuardada());

  readonly estado = signal<EstadoRedes | null>(null);
  readonly cuentas = signal<CuentaInstagram[]>([]);
  readonly ig = signal<string | null>(null);
  readonly dias = signal<Periodo>(diasGuardados());
  readonly resumen = signal<ResumenCuenta | null>(null);
  readonly cargando = signal(false);
  readonly error = signal<AvisoRedes | null>(null);
  /** La publicación cuya ficha está abierta en Contenido (specs/008, historia 1). */
  readonly abierta = signal<{ igId: string; publicacion: Publicacion } | null>(null);
  /** La URL de la foto caduca: si no carga, van las iniciales. */
  protected readonly fotoFalla = signal(false);
  private readonly copiaDeCuentas = signal<{ copia: boolean; generadoEn?: string } | null>(null);
  /** Solo cuenta la última petición: un cambio rápido de cuenta no pinta una respuesta vieja. */
  private peticion = 0;

  protected readonly titulo = computed(() => {
    const usuario =
      this.resumen()?.cuenta.usuario ?? this.cuentas().find((c) => c.igId === this.ig())?.usuario;
    return usuario ? '@' + usuario : 'Redes sociales';
  });

  protected readonly subtitulo = computed(() => {
    const c = this.resumen()?.cuenta;
    if (!c) return '';
    return [
      c.nombre ?? c.paginaNombre,
      c.seguidores != null ? `${miles(c.seguidores)} seguidores` : null,
      c.publicaciones != null ? `${miles(c.publicaciones)} publicaciones` : null,
    ]
      .filter(Boolean)
      .join(' · ');
  });

  protected readonly foto = computed(() =>
    this.fotoFalla() ? null : (this.resumen()?.cuenta.foto ?? null),
  );

  protected readonly lineaPeriodo = computed(() => {
    const r = this.resumen();
    if (!r) return '';
    return `Periodo ${fechaLima(r.periodo.desde)} – ${fechaLima(r.periodo.hasta)} · comparado con los ${r.periodo.dias} días anteriores · datos de Meta del ${fechaHoraLima(r.generadoEn)}`;
  });

  readonly avisos = computed<AvisoCabecera[]>(() => {
    const lista: AvisoCabecera[] = [];
    const e = this.estado();
    if (e?.clave === 'INVALIDA') {
      lista.push({
        tono: 'mal',
        texto: 'La clave de Meta no es válida: hay que generar una nueva y ponerla en el servidor.',
      });
    } else if (e?.clave === 'FALTA') {
      lista.push({
        tono: 'aviso',
        texto:
          'Falta la clave de Meta en el servidor. Mientras tanto, el pipeline, el calendario y el generador funcionan.',
      });
    } else if (e?.clave === 'TEMPORAL') {
      lista.push({
        tono: 'aviso',
        texto: `La clave de Meta es temporal: vence el ${fechaHoraLima(e.venceEn)}. Hay que cambiarla por la permanente del usuario del sistema para que la sección no se corte.`,
      });
    }
    const r = this.resumen();
    if (r?.copia) {
      lista.push({
        tono: 'aviso',
        texto: `Se muestra la última copia guardada, del ${fechaHoraLima(r.generadoEn)}, porque Meta no respondió: ${r.copiaMotivo ?? 'sin motivo'}.`,
      });
    } else if (this.copiaDeCuentas()?.copia && !r) {
      lista.push({
        tono: 'aviso',
        texto: `La lista de cuentas es la última copia guardada, del ${fechaHoraLima(this.copiaDeCuentas()?.generadoEn)}.`,
      });
    }
    const err = this.error();
    if (err && !lista.some((a) => a.texto === err.texto))
      lista.push({ tono: 'mal', texto: err.texto });
    return lista;
  });

  constructor() {
    effect(() => {
      const valor = this.pestana();
      if (valor) guardar(CLAVE_PESTANA, valor);
      // Fuera de Contenido no hay ficha: al volver, no se abre sola ni se lleva el foco.
      if (valor !== 'contenido') this.abierta.set(null);
    });
  }

  ngOnInit(): void {
    void this.cargar(false);
  }

  protected seguidoresCortos(c: CuentaInstagram): string {
    return c.seguidores != null ? `${miles(c.seguidores)} seg.` : 'sin dato';
  }

  /** Tocar una fila abre su ficha; con una abierta, la cambia sin cerrarla (FR-001, FR-002). */
  abrirFicha(publicacion: Publicacion): void {
    const igId = this.ig();
    if (!igId) return;
    this.abierta.set({ igId, publicacion });
  }

  /** Cierra la ficha y devuelve el foco al botón de su fila (FR-002). */
  cerrarFicha(): void {
    const a = this.abierta();
    if (!a) return;
    this.abierta.set(null);
    this.documento.getElementById(idFila(a.publicacion.id))?.focus();
  }

  elegirCuenta(igId: string): void {
    if (!igId || igId === this.ig()) return;
    // La ficha abierta es de la otra cuenta.
    this.abierta.set(null);
    this.ig.set(igId);
    guardar(CLAVE_CUENTA, igId);
    void this.cargarResumen(false);
  }

  elegirPeriodo(dias: Periodo): void {
    if (dias === this.dias()) return;
    this.dias.set(dias);
    guardar(CLAVE_DIAS, String(dias));
    void this.cargarResumen(false);
  }

  actualizar(): Promise<void> {
    return this.cargar(true);
  }

  /** El estado, las cuentas y el resumen de la elegida. */
  private async cargar(actualizar: boolean): Promise<void> {
    this.cargando.set(true);
    this.error.set(null);
    const [estado, cuentas] = await Promise.allSettled([
      this.api.estado(actualizar),
      this.api.cuentas(actualizar),
    ]);
    if (estado.status === 'fulfilled') this.estado.set(estado.value);
    if (cuentas.status === 'rejected') {
      this.error.set(avisoDeError(cuentas.reason));
      this.cargando.set(false);
      return;
    }
    const lista = cuentas.value.cuentas;
    this.cuentas.set(lista);
    this.copiaDeCuentas.set({ copia: cuentas.value.copia, generadoEn: cuentas.value.generadoEn });
    const guardada = leer(CLAVE_CUENTA);
    const elegida = [guardada, this.ig(), cuentas.value.porDefecto, lista[0]?.igId].find(
      (id) => !!id && lista.some((c) => c.igId === id),
    );
    this.ig.set(elegida ?? null);
    if (!elegida) {
      this.cargando.set(false);
      return;
    }
    await this.cargarResumen(actualizar);
  }

  private async cargarResumen(actualizar: boolean): Promise<void> {
    const ig = this.ig();
    if (!ig) return;
    const esta = ++this.peticion;
    this.cargando.set(true);
    this.error.set(null);
    try {
      const r = await this.api.resumen(ig, this.dias(), actualizar);
      if (esta !== this.peticion) return;
      this.fotoFalla.set(false);
      this.resumen.set(r);
    } catch (e) {
      if (esta !== this.peticion) return;
      this.resumen.set(null);
      this.error.set(avisoDeError(e));
    } finally {
      if (esta === this.peticion) this.cargando.set(false);
    }
  }
}
