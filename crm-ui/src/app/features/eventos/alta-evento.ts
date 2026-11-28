import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, signal, viewChild } from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { GruposApi } from '../../core/grupos/grupos-api';
import { Marca, MarcasApi } from '../../core/marcas/marcas';
import { SelectorGrupo } from '../campanas/selector-grupo';
import { SelectorNumeros } from './selector-numeros';
import {
  Alta,
  Campana,
  CampanasApi,
  CamposInvalidos,
  Conflicto,
  nuevaClave,
} from '../../core/campanas/campanas-api';
import {
  EventoAdminResumen,
  EventoDetalle,
  GestionEventos,
  ROL_POR_DEFECTO,
  errorLegible,
  slugDesde,
  slugValido,
} from '../../core/eventos/gestion-eventos';
import {
  CampanaForm,
  ErroresFormulario,
  FormularioCampana,
  copiaDe,
  datosAlta,
  erroresDelServidor,
  formularioVacio,
} from '../campanas/campana-form';
import { EmpezarDesdePlaybook, PlaybookElegido } from './empezar-desde-playbook';
import type { Playbook } from '../../core/playbooks/playbooks-api';

/**
 * `/eventos/nuevo`: el alta en una sola pantalla (specs/011, historia 2). La persona escribe lo que sabe de
 * memoria —nombre, quién lo dirige, fecha, ciudad y lugar— y pulsa «Crear»: quedan el evento, su primera
 * campaña y su primera landing en un paso. Lo demás viene resuelto y a la vista con un «Cambiar» al lado.
 *
 * Con `?evento=<id>` es «Nueva campaña» de un evento que ya existe: no se vuelve a pedir el nombre, el programa
 * ni quién lo dirige (salvo a un evento antiguo que no lo tiene). Con `?copiar=<campaña>`, todo se llena menos
 * las fechas.
 *
 * Lo escrito se guarda en el navegador mientras tanto (si se cierra la pestaña, vuelve) junto con la clave del
 * alta: un reintento con la misma clave nunca duplica.
 */

export interface EventoNuevo {
  nombre: string;
  quienDirige: string;
  quienDirigeRol: string;
  programa: string;
  /** Vacío = sale del nombre. */
  direccionRegistro: string;
  /** Los `cuentaId` de los números de WhatsApp que lo atienden (spec 025). Un borrador viejo no lo trae. */
  numeros?: string[];
  /** La marca organizadora (spec 029, fase 2). Un borrador viejo no la trae: el servidor usa Paraíso Renaser. */
  marcaId?: string;
}

export interface BorradorAlta {
  clave: string;
  eventoId: string | null;
  evento: EventoNuevo;
  campana: FormularioCampana;
  copiarDe: string | null;
  /** El playbook de fábrica con que se empezó (spec 039); `copiarDe` es su campaña modelo. Un borrador viejo no lo trae. */
  playbook?: PlaybookElegido | null;
  conIa: boolean;
}

export interface ErroresEvento {
  nombre: string | null;
  quienDirige: string | null;
  quienDirigeRol: string | null;
  programa: string | null;
  direccionRegistro: string | null;
}

const CLAVE_BORRADOR = 'renaser.alta-evento.borrador';

export function eventoVacio(): EventoNuevo {
  return { nombre: '', quienDirige: '', quienDirigeRol: '', programa: '', direccionRegistro: '', numeros: [] };
}

export function borradorNuevo(): BorradorAlta {
  return { clave: nuevaClave(), eventoId: null, evento: eventoVacio(), campana: formularioVacio(), copiarDe: null, conIa: true };
}

/**
 * Lo que falta del evento, por campo y en llano. Con un evento existente solo cuenta quién dirige, y solo si
 * el evento todavía no lo dice.
 */
export function erroresEvento(e: EventoNuevo, existente: Pick<EventoDetalle, 'quienDirige'> | null): ErroresEvento {
  const nombre = e.nombre.trim();
  const quien = e.quienDirige.trim();
  const falta: ErroresEvento = { nombre: null, quienDirige: null, quienDirigeRol: null, programa: null, direccionRegistro: null };
  if (!existente) {
    if (!nombre) falta.nombre = 'Escribe el nombre del evento.';
    else if (nombre.length < 3 || nombre.length > 120) falta.nombre = 'El nombre del evento va de 3 a 120 caracteres.';
    const direccion = e.direccionRegistro.trim();
    if (direccion && !slugValido(direccion)) {
      falta.direccionRegistro = 'Solo minúsculas, números y guiones, de 3 a 60 (ej.: alquimia-arequipa).';
    }
    if (e.programa.trim().length > 4000) falta.programa = 'El programa va hasta 4000 caracteres.';
  }
  const pideQuien = !existente || !existente.quienDirige;
  if (pideQuien && !quien) {
    falta.quienDirige = existente
      ? 'Este evento todavía no dice quién lo dirige: escríbelo una vez y queda para todas sus campañas.'
      : 'Escribe quién dirige el evento: sale en la landing y en el flyer.';
  } else if (quien && (quien.length < 2 || quien.length > 120)) {
    falta.quienDirige = 'Quién dirige va de 2 a 120 caracteres.';
  }
  if (e.quienDirigeRol.trim().length > 80) falta.quienDirigeRol = 'El rol va hasta 80 caracteres.';
  return falta;
}

function nulo(t: string): string | null {
  const v = t.trim();
  return v ? v : null;
}

/** El cuerpo del alta (`Alta` del contrato). */
export function cuerpoAlta(b: BorradorAlta): Alta {
  const evento = b.eventoId
    ? b.evento.quienDirige.trim()
      ? { quienDirige: b.evento.quienDirige.trim(), quienDirigeRol: nulo(b.evento.quienDirigeRol) }
      : undefined
    : {
        nombre: b.evento.nombre.trim(),
        programa: nulo(b.evento.programa),
        quienDirige: b.evento.quienDirige.trim(),
        quienDirigeRol: nulo(b.evento.quienDirigeRol),
        slug: nulo(b.evento.direccionRegistro),
        ...(b.evento.numeros?.length ? { numeros: b.evento.numeros } : {}),
        ...(b.evento.marcaId ? { marcaId: b.evento.marcaId } : {}),
      };
  return {
    eventoId: b.eventoId,
    ...(evento ? { evento: evento as Alta['evento'] } : {}),
    campana: datosAlta(b.campana),
    copiarDe: b.copiarDe,
    prepararConIA: b.conIa,
  };
}

/** Los `evento.*` del 422 del servidor, junto a su campo. */
export function erroresEventoDelServidor(campos: Record<string, string>): Partial<ErroresEvento> {
  const e: Partial<ErroresEvento> = {};
  for (const [clave, mensaje] of Object.entries(campos)) {
    const k = clave.replace(/^evento\./, '');
    if (k === 'slug') e.direccionRegistro = mensaje;
    else if (clave.startsWith('evento.') && k in eventoVacio()) (e as Record<string, string>)[k] = mensaje;
  }
  return e;
}

/** Lo escrito, en el navegador: si no se puede (modo privado, sin espacio), la pantalla funciona igual. */
export function leerBorrador(): BorradorAlta | null {
  try {
    const crudo = localStorage.getItem(CLAVE_BORRADOR);
    if (!crudo) return null;
    const b = JSON.parse(crudo) as BorradorAlta;
    return b && typeof b.clave === 'string' && b.campana && b.evento ? b : null;
  } catch {
    return null;
  }
}

export function guardarBorrador(b: BorradorAlta): void {
  try {
    localStorage.setItem(CLAVE_BORRADOR, JSON.stringify(b));
  } catch {
    /* sin almacenamiento: no pasa nada */
  }
}

export function borrarBorrador(): void {
  try {
    localStorage.removeItem(CLAVE_BORRADOR);
  } catch {
    /* sin almacenamiento */
  }
}

@Component({
  selector: 'app-alta-evento',
  imports: [RouterLink, CampanaForm, SelectorGrupo, SelectorNumeros, EmpezarDesdePlaybook],
  template: `
    <header class="barra">
      <a class="volver" [routerLink]="volverA()" aria-label="Volver">‹</a>
      <div class="titulo">
        <h1>{{ existente() ? 'Nueva campaña' : 'Nuevo evento' }}</h1>
        <p class="muted">
          @if (existente(); as ev) { <span class="nombre-evento" [title]="ev.nombre">{{ ev.nombre }}</span> · }
          Escribe lo que sabes; lo demás ya viene resuelto.
        </p>
      </div>
    </header>

    @if (restaurado()) {
      <p class="caja info" role="status">
        Seguimos con lo que dejaste escrito.
        <button type="button" class="enlace" (click)="empezarDeCero()">Empezar de cero</button>
      </p>
    }

    @if (cargando()) {
      <p class="card vacio">Cargando el evento…</p>
    } @else {
      <!-- ============================== El evento -->
      <section class="card seccion" aria-labelledby="t-evento">
        <h2 id="t-evento">El evento</h2>
        @if (existente(); as ev) {
          <div class="elegido">
            <span><strong [title]="ev.nombre">{{ ev.nombre }}</strong>
              @if (ev.quienDirige) { <span class="muted"> · con {{ ev.quienDirige }}</span> }</span>
            @if (!fijo()) { <button type="button" class="cambiar" (click)="soltarEvento()">Usar otro evento</button> }
          </div>
          @if (!ev.quienDirige) {
            <label class="campo">
              <span class="etiqueta">Quién lo dirige</span>
              <input [value]="b().evento.quienDirige" (input)="cambiarEvento('quienDirige', valor($event))" maxlength="120"
                     [attr.aria-invalid]="ver() && !!ee().quienDirige" placeholder="Ej.: Ana Torres" />
              <small class="muted">Este evento todavía no lo dice: escríbelo una vez y queda para todas sus campañas.</small>
              @if (ver() && ee().quienDirige) { <small class="error-campo">{{ ee().quienDirige }}</small> }
            </label>
          }
        } @else {
          <label class="campo">
            <span class="etiqueta">Marca</span>
            <select id="evento-marca" aria-label="Marca del evento" [value]="b().evento.marcaId ?? ''" (change)="elegirMarca(valor($event))">
              @for (m of marcasActivas(); track m.id) {
                <option [value]="m.id" [selected]="m.id === b().evento.marcaId">{{ m.nombre }}</option>
              }
            </select>
            <small class="muted">La marca organiza el evento: de ella son las inscripciones. Se anuncia desde las cuentas que elijas, de cualquier marca.</small>
          </label>
          <label class="campo">
            <span class="etiqueta">Nombre del evento</span>
            <input class="grande" [value]="b().evento.nombre" (input)="cambiarEvento('nombre', valor($event))" maxlength="120"
                   [attr.aria-invalid]="ver() && !!ee().nombre" placeholder="Ej.: Alquimia para crear riqueza" autocomplete="off" />
            <small class="muted">Como lo verá la gente en la landing y en WhatsApp.</small>
            @if (ver() && ee().nombre) { <small class="error-campo">{{ ee().nombre }}</small> }
          </label>
          <label class="campo">
            <span class="etiqueta">Quién lo dirige</span>
            <input id="evento-quien-dirige" [value]="b().evento.quienDirige" (input)="cambiarEvento('quienDirige', valor($event))" maxlength="120"
                   [attr.aria-invalid]="ver() && !!ee().quienDirige" placeholder="Ej.: Ana Torres" />
            <small class="muted">Sale en la landing y en el flyer.</small>
            @if (ver() && ee().quienDirige) { <small class="error-campo">{{ ee().quienDirige }}</small> }
          </label>
          <label class="campo">
            <span class="etiqueta">De qué trata <span class="muted ligero">(opcional)</span></span>
            <textarea rows="2" [value]="b().evento.programa" (input)="cambiarEvento('programa', valor($event))"
                      placeholder="Ej.: Un taller de dos días para ordenar tus finanzas y tu propósito."></textarea>
            <small class="muted">En pocas líneas. La IA lo usa para escribir la landing y el flyer.</small>
            @if (ver() && ee().programa) { <small class="error-campo">{{ ee().programa }}</small> }
          </label>
          <app-selector-numeros [seleccion]="b().evento.numeros ?? []" (seleccionChange)="cambiarNumeros($event)"
                                [predeterminar]="true" (disponibles)="hayNumeros.set($event)" />
          @if (ver() && numerosFaltan()) { <small class="error-campo">Elige al menos un número de WhatsApp que atienda el evento.</small> }
          <ul class="filas">
            <li class="fila-valor">
              <span class="que">Rol de quien dirige</span>
              <span class="valor">{{ b().evento.quienDirigeRol || rolPorDefecto }}</span>
              <button type="button" class="cambiar" (click)="alternar('rol')" [attr.aria-expanded]="abierto('rol')">Cambiar</button>
              @if (abierto('rol') || (ver() && ee().quienDirigeRol)) {
                <label class="campo editor">
                  <span class="sr-only">Rol de quien dirige</span>
                  <input [value]="b().evento.quienDirigeRol" (input)="cambiarEvento('quienDirigeRol', valor($event))" maxlength="80"
                         [placeholder]="rolPorDefecto" />
                  @if (ver() && ee().quienDirigeRol) { <small class="error-campo">{{ ee().quienDirigeRol }}</small> }
                </label>
              }
            </li>
            <li class="fila-valor">
              <span class="que">Dirección del registro</span>
              <span class="valor mono" [title]="'/pase?evento=' + direccion()">/pase?evento={{ direccion() || '…' }}</span>
              <button type="button" class="cambiar" (click)="alternar('direccion')" [attr.aria-expanded]="abierto('direccion')">Cambiar</button>
              @if (abierto('direccion') || (ver() && ee().direccionRegistro)) {
                <label class="campo editor">
                  <span class="sr-only">Dirección del registro</span>
                  <input [value]="b().evento.direccionRegistro" (input)="cambiarEvento('direccionRegistro', valor($event).toLowerCase())"
                         spellcheck="false" [placeholder]="sugerida()" />
                  <small class="muted">Va en el enlace para inscribirse. Después ya no se puede cambiar.</small>
                  @if (ver() && ee().direccionRegistro) { <small class="error-campo">{{ ee().direccionRegistro }}</small> }
                </label>
              }
            </li>
            <li class="fila-valor">
              <span class="que">Mensajes automáticos</span>
              <span class="valor">los de siempre</span>
              <span class="muted nota-fila-derecha">Se ajustan después en la pestaña Evento</span>
            </li>
          </ul>
          <div class="otro">
            @if (!eligiendoEvento()) {
              <button type="button" class="enlace" (click)="abrirEventos()">¿El evento ya existe? Elígelo</button>
            } @else {
              <label class="campo">
                <span class="etiqueta">Evento que ya existe</span>
                <select (change)="elegirEvento(valor($event))">
                  <option value="">Elige un evento…</option>
                  @for (ev of eventos(); track ev.id) { <option [value]="ev.id">{{ ev.nombre }}</option> }
                </select>
                <small class="muted">La nueva campaña usa su nombre y quién lo dirige: no se vuelven a escribir.</small>
              </label>
            }
          </div>
        }
      </section>

      <!-- ============================== La campaña -->
      <section class="card seccion" aria-labelledby="t-campana">
        <div class="cabecera">
          <h2 id="t-campana">{{ existente() ? 'La nueva fecha' : 'La primera fecha' }}</h2>
          @if (!copiando()) {
            <button type="button" class="cambiar" (click)="abrirCopia()">Copiar de una campaña anterior</button>
          }
        </div>
        <app-empezar-desde-playbook [elegido]="b().playbook ?? null" [formulario]="b().campana"
                                    (elegir)="usarPlaybook($event)" (quitar)="quitarPlaybook()" />
        @if (copiando()) {
          <div class="copia">
            <label class="campo">
              <span class="etiqueta">Copiar de una campaña anterior</span>
              <select (change)="copiar(valor($event))" [disabled]="campanasParaCopiar() === null">
                <option value="">{{ campanasParaCopiar() === null ? 'Cargando campañas…' : 'Elige una campaña…' }}</option>
                @for (c of campanasParaCopiar() ?? []; track c.id) { <option [value]="c.id">{{ c.nombre }}</option> }
              </select>
              <small class="muted">Se llena todo menos las fechas.</small>
            </label>
            @if (b().copiarDe) { <p class="caja ok" role="status">Copiado. Elige las fechas de esta campaña.</p> }
          </div>
        }
        <app-campana-form #form [inicial]="inicialCampana()" [embebido]="true" [nombreOpcional]="true" [exigirLugar]="true"
                          [conQuienDirige]="!!existente()" [quienDelEvento]="existente()?.quienDirige ?? null"
                          [erroresServidor]="erroresCampana()" etiqueta="La campaña" (cambio)="cambiarCampana($event)" />
        <!-- Spec 013: la campaña aún no existe; el grupo elegido se le asigna al crearla. -->
        <app-selector-grupo tipo="campana" [id]="null" (elegido)="grupoElegido.set($event)" />
      </section>

      <!-- ============================== La IA y crear -->
      <section class="card seccion final" aria-labelledby="t-ia">
        <h2 id="t-ia" class="sr-only">Preparar y crear</h2>
        <label class="ia">
          <input type="checkbox" [checked]="b().conIa" (change)="cambiarIa(marcado($event))" />
          <span>
            <strong>Preparar con IA la landing y el flyer</strong>
            <small class="muted">Con estos datos. Los revisas antes de publicar: nada se publica solo.</small>
          </span>
        </label>
        <div class="acciones">
          <button type="button" class="primary crear" (click)="crear()" [disabled]="creando()">
            {{ creando() ? 'Creando…' : existente() ? 'Crear campaña' : 'Crear' }}
          </button>
          <a class="enlace" [routerLink]="volverA()">Cancelar</a>
        </div>
        <p class="mensaje" aria-live="polite">
          @if (aviso(); as a) { <span [class.error]="a.malo">{{ a.texto }}</span> }
        </p>
      </section>
    }
  `,
  styleUrl: '../campanas/campanas.css',
  styles: `
    :host { display: block; max-width: 52rem; }
    .barra { display: flex; align-items: center; gap: var(--e-3); margin-bottom: var(--e-4); }
    .volver { display: inline-grid; place-items: center; width: 2.75rem; height: 2.75rem; color: var(--texto-sec);
              text-decoration: none; font-size: 1.6rem; line-height: 1; border-radius: var(--r-sm); }
    .titulo { min-width: 0; }
    .titulo h1 { margin: 0; font-size: var(--fs-xl); }
    .titulo p { margin: 0; }
    .nombre-evento { display: inline-block; max-width: 28rem; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; vertical-align: bottom; }
    .seccion { gap: var(--e-4); }
    h2 { font-size: var(--fs-md); }
    .grande { font-size: var(--fs-md); }
    .ligero { font-weight: 400; }
    .elegido { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: var(--e-2);
               padding: var(--e-3); border-radius: var(--r-sm); background: var(--superficie-2); min-width: 0; }
    .elegido strong { overflow-wrap: anywhere; }
    .filas { list-style: none; margin: 0; padding: 0; border: 1px solid var(--borde); border-radius: var(--r-md); }
    .fila-valor { display: grid; grid-template-columns: minmax(8rem, 12rem) minmax(0, 1fr) auto; align-items: center;
                  gap: var(--e-1) var(--e-3); min-height: 3rem; padding: var(--e-2) var(--e-3); }
    .fila-valor + .fila-valor { border-top: 1px solid var(--borde); }
    .fila-valor .que { color: var(--texto-sec); font-size: var(--fs-sm); }
    .fila-valor .valor { font-weight: 550; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    .fila-valor .editor { grid-column: 1 / -1; }
    .nota-fila-derecha { font-size: var(--fs-xs); text-align: right; }
    .mono { font-family: var(--mono); font-size: var(--fs-sm); }
    .cambiar { min-height: 2.5rem; padding: 0.35rem 0.9rem; background: transparent; color: var(--acento-texto);
               border-color: transparent; font-weight: 600; }
    .otro { display: flex; }
    .copia { display: flex; flex-direction: column; gap: var(--e-2); }
    .ia { display: flex; align-items: flex-start; gap: var(--e-3); padding: var(--e-3); border-radius: var(--r-md);
          background: var(--acento-suave); cursor: pointer; }
    .ia input { width: 1.25rem; height: 1.25rem; margin-top: 0.15rem; flex: none; }
    .ia strong, .ia small { display: block; }
    .crear { min-height: 3rem; min-width: 10rem; font-size: var(--fs-md); }
    .caja.info { margin-bottom: var(--e-4); display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-2);
                 background: var(--info-fondo); color: var(--info-texto); }
    .error-campo { color: var(--peligro); font-size: var(--fs-xs); }
    input[aria-invalid='true'] { border-color: var(--peligro); }
    @media (hover: hover) and (pointer: fine) {
      .cambiar:hover { background: var(--acento-suave); }
      .volver:hover { background: var(--superficie-2); color: var(--texto); }
    }
    @media (max-width: 34rem) {
      .fila-valor { grid-template-columns: minmax(0, 1fr) auto; }
      .fila-valor .valor { grid-column: 1; grid-row: 2; }
      .crear { flex: 1 1 auto; }
    }
  `,
})
export class AltaEvento {
  private readonly gestion = inject(GestionEventos);
  private readonly campanas = inject(CampanasApi);
  private readonly grupos = inject(GruposApi);
  private readonly marcas = inject(MarcasApi);
  private readonly router = inject(Router);
  private readonly ruta = inject(ActivatedRoute);
  private readonly form = viewChild<CampanaForm>('form');

  protected readonly rolPorDefecto = ROL_POR_DEFECTO;
  /** Cuántos números de WhatsApp hay para elegir: sin ninguno cargado no se exige elegir. */
  protected readonly hayNumeros = signal(0);
  protected readonly marcasActivas = signal<Marca[]>([]);
  protected readonly b = signal<BorradorAlta>(borradorNuevo());
  /** La campaña de partida del formulario: cambia al restaurar el borrador o al copiar de otra. */
  protected readonly inicialCampana = signal<FormularioCampana>(formularioVacio());
  /** El grupo de WhatsApp elegido para la campaña que se está creando (spec 013). */
  protected readonly grupoElegido = signal<string | null>(null);
  protected readonly existente = signal<EventoDetalle | null>(null);
  /** Vino de «Nueva campaña» de un evento: no se cambia de evento aquí. */
  protected readonly fijo = signal(false);
  protected readonly cargando = signal(false);
  protected readonly creando = signal(false);
  protected readonly restaurado = signal(false);
  protected readonly mostrar = signal(false);
  protected readonly aviso = signal<{ texto: string; malo: boolean } | null>(null);
  protected readonly erroresServidorEvento = signal<Partial<ErroresEvento>>({});
  protected readonly erroresCampana = signal<Partial<ErroresFormulario> | null>(null);
  protected readonly abiertos = signal<ReadonlySet<string>>(new Set());
  protected readonly eligiendoEvento = signal(false);
  protected readonly eventos = signal<EventoAdminResumen[]>([]);
  protected readonly copiando = signal(false);
  protected readonly campanasParaCopiar = signal<Campana[] | null>(null);

  protected readonly sugerida = computed(() => slugDesde(this.b().evento.nombre));
  protected readonly direccion = computed(() => this.b().evento.direccionRegistro.trim() || this.sugerida());
  /** Un evento nuevo necesita al menos un número (si hay de dónde elegir). */
  protected readonly numerosFaltan = computed(
    () => !this.existente() && this.hayNumeros() > 0 && !(this.b().evento.numeros ?? []).length,
  );
  protected readonly ver = computed(() => this.mostrar() || Object.keys(this.erroresServidorEvento()).length > 0);
  protected readonly ee = computed<ErroresEvento>(() => {
    const propios = erroresEvento(this.b().evento, this.existente());
    const servidor = this.erroresServidorEvento();
    return {
      nombre: propios.nombre ?? servidor.nombre ?? null,
      quienDirige: propios.quienDirige ?? servidor.quienDirige ?? null,
      quienDirigeRol: propios.quienDirigeRol ?? servidor.quienDirigeRol ?? null,
      programa: propios.programa ?? servidor.programa ?? null,
      direccionRegistro: propios.direccionRegistro ?? servidor.direccionRegistro ?? null,
    };
  });

  constructor() {
    const q = this.ruta.snapshot.queryParamMap;
    const eventoId = q.get('evento');
    const copiar = q.get('copiar');
    const guardado = leerBorrador();
    if (guardado && (!eventoId || guardado.eventoId === eventoId)) {
      this.b.set(guardado);
      this.inicialCampana.set(guardado.campana);
      this.restaurado.set(true);
    }
    const id = eventoId ?? this.b().eventoId;
    if (id) {
      this.fijo.set(!!eventoId);
      void this.cargarEvento(id);
    }
    if (copiar) void this.copiar(copiar);
    if (!id) void this.cargarMarcas(q.get('marca'));
  }

  /** Las marcas para elegir; viene marcada la de `?marca=`, la del borrador o, si no hay, Paraíso Renaser. */
  private async cargarMarcas(pedida: string | null): Promise<void> {
    try {
      const todas = (await this.marcas.listar()).filter((m) => !m.archivada);
      this.marcasActivas.set(todas);
      const actual = pedida ?? this.b().evento.marcaId;
      const elegida = todas.find((m) => m.id === actual) ?? todas.find((m) => m.slug === 'paraiso-renaser') ?? todas[0];
      if (elegida) await this.elegirMarca(elegida.id);
    } catch {
      /* sin la lista, el servidor usa Paraíso Renaser */
    }
  }

  /** Al cambiar de marca se proponen los números que tiene asignados (si no tiene ninguno, se queda lo elegido). */
  protected async elegirMarca(id: string): Promise<void> {
    this.actualizar((b) => ({ ...b, evento: { ...b.evento, marcaId: id } }));
    try {
      const propuestos = await this.gestion.numerosPropuestos(id);
      if (propuestos.length && this.b().evento.marcaId === id) this.cambiarNumeros(propuestos.map((n) => n.cuentaId));
    } catch {
      /* los números se eligen a mano */
    }
  }

  protected volverA(): unknown[] {
    const e = this.existente();
    if (e) return ['/eventos', e.id, 'campanas'];
    const marca = this.b().evento.marcaId;
    return marca ? ['/marcas', marca] : ['/marcas'];
  }

  protected valor(e: Event): string {
    return (e.target as HTMLInputElement).value;
  }

  protected marcado(e: Event): boolean {
    return (e.target as HTMLInputElement).checked;
  }

  protected abierto(fila: string): boolean {
    return this.abiertos().has(fila);
  }

  protected alternar(fila: string): void {
    this.abiertos.update((s) => {
      const n = new Set(s);
      if (n.has(fila)) n.delete(fila);
      else n.add(fila);
      return n;
    });
  }

  protected cambiarEvento(campo: keyof EventoNuevo, valor: string): void {
    this.actualizar((b) => ({ ...b, evento: { ...b.evento, [campo]: valor } }));
    if (this.erroresServidorEvento()[campo as keyof ErroresEvento]) {
      this.erroresServidorEvento.update((e) => ({ ...e, [campo]: undefined }));
    }
  }

  protected cambiarNumeros(numeros: string[]): void {
    this.actualizar((b) => ({ ...b, evento: { ...b.evento, numeros } }));
  }

  protected cambiarCampana(f: FormularioCampana): void {
    this.actualizar((b) => ({ ...b, campana: f }));
    this.erroresCampana.set(null);
  }

  protected cambiarIa(conIa: boolean): void {
    this.actualizar((b) => ({ ...b, conIa }));
  }

  protected empezarDeCero(): void {
    borrarBorrador();
    const limpio = { ...borradorNuevo(), eventoId: this.fijo() ? this.b().eventoId : null };
    this.b.set(limpio);
    this.inicialCampana.set(formularioVacio());
    this.form()?.reiniciar();
    this.restaurado.set(false);
    this.mostrar.set(false);
    this.aviso.set(null);
    if (!this.fijo()) this.existente.set(null);
  }

  // ------------------------------------------------------------------ evento existente

  protected async abrirEventos(): Promise<void> {
    this.eligiendoEvento.set(true);
    try {
      this.eventos.set(await this.gestion.listar());
    } catch (e) {
      this.aviso.set({ texto: errorLegible(e, 'No se pudo cargar la lista de eventos.'), malo: true });
    }
  }

  protected async elegirEvento(id: string): Promise<void> {
    if (!id) return;
    this.actualizar((b) => ({ ...b, eventoId: id }));
    await this.cargarEvento(id);
  }

  protected soltarEvento(): void {
    this.existente.set(null);
    this.actualizar((b) => ({ ...b, eventoId: null }));
    this.eligiendoEvento.set(false);
  }

  private async cargarEvento(id: string): Promise<void> {
    this.cargando.set(true);
    try {
      this.existente.set(await this.gestion.detalle(id));
      if (this.b().eventoId !== id) this.actualizar((b) => ({ ...b, eventoId: id }));
    } catch (e) {
      this.aviso.set({ texto: errorLegible(e, 'No se pudo cargar el evento.'), malo: true });
      this.actualizar((b) => ({ ...b, eventoId: null }));
    } finally {
      this.cargando.set(false);
    }
  }

  // ------------------------------------------------------------------ copiar

  protected async abrirCopia(): Promise<void> {
    this.copiando.set(true);
    this.campanasParaCopiar.set(null);
    try {
      const e = this.existente();
      if (e) {
        this.campanasParaCopiar.set(await this.campanas.listar(e.id));
        return;
      }
      // Sin evento elegido: las campañas de los eventos más recientes.
      const eventos = (await this.gestion.listar()).slice(0, 8);
      const listas = await Promise.all(eventos.map((ev) => this.campanas.listar(ev.id).catch(() => [] as Campana[])));
      this.campanasParaCopiar.set(
        listas.flatMap((l, i) => l.map((c) => ({ ...c, nombre: `${eventos[i].nombre} · ${c.nombre}` }))),
      );
    } catch (e) {
      this.campanasParaCopiar.set([]);
      this.aviso.set({ texto: errorLegible(e, 'No se pudieron cargar las campañas.'), malo: true });
    }
  }

  protected async copiar(campanaId: string): Promise<void> {
    if (!campanaId) return;
    try {
      const c = await this.campanas.campana(campanaId);
      const f = copiaDe(c);
      this.inicialCampana.set(f);
      this.actualizar((b) => ({ ...b, campana: f, copiarDe: c.id, playbook: null }));
      this.copiando.set(true);
    } catch (e) {
      this.aviso.set({ texto: errorLegible(e, 'No se pudo copiar esa campaña.'), malo: true });
    }
  }

  // ------------------------------------------------------------------ playbook (spec 039)

  /** Llena el formulario con las condiciones del modelo (todo menos las fechas) y deja `copiarDe` en el modelo. */
  protected async usarPlaybook(p: Playbook): Promise<void> {
    if (!p.modeloId) return;
    try {
      const c = await this.campanas.campana(p.modeloId);
      const f = copiaDe(c);
      this.inicialCampana.set(f);
      const elegido: PlaybookElegido = { tipo: p.tipo, nombre: p.nombre, modeloId: p.modeloId, variables: p.variables.map((v) => v.clave) };
      this.actualizar((b) => ({ ...b, campana: f, copiarDe: p.modeloId, playbook: elegido }));
      this.copiando.set(false);
    } catch (e) {
      this.aviso.set({ texto: errorLegible(e, 'No se pudo abrir ese playbook.'), malo: true });
    }
  }

  /** Lo escrito se queda; solo se suelta el modelo (la campaña ya no copiará su recorrido). */
  protected quitarPlaybook(): void {
    this.actualizar((b) => ({ ...b, copiarDe: null, playbook: null }));
  }

  // ------------------------------------------------------------------ crear

  protected async crear(): Promise<void> {
    this.mostrar.set(true);
    const formOk = this.form()?.validar() ?? true;
    const ev = this.ee();
    const eventoOk = Object.values(ev).every((v) => !v) && !this.numerosFaltan();
    if (!formOk || !eventoOk) {
      this.aviso.set({ texto: 'Revisa los campos marcados en rojo.', malo: true });
      return;
    }
    const b = this.b();
    this.creando.set(true);
    this.aviso.set(null);
    try {
      const creada = await this.campanas.alta(cuerpoAlta(b), b.clave);
      borrarBorrador();
      if (this.grupoElegido()) {
        // Si falla, la campaña ya existe: el grupo se elige después en su lista (el renglón avisa que falta).
        try {
          await this.grupos.asignarACampana(creada.campanaId, this.grupoElegido());
        } catch {
          /* sin bloquear la creación */
        }
      }
      await this.router.navigate(['/eventos', creada.eventoId, 'campanas'], { queryParams: { campana: creada.campanaId } });
    } catch (e) {
      this.mostrarError(e);
    } finally {
      this.creando.set(false);
    }
  }

  private mostrarError(e: unknown): void {
    if (e instanceof CamposInvalidos) {
      this.erroresServidorEvento.set(erroresEventoDelServidor(e.campos));
      this.erroresCampana.set(erroresDelServidor(e.campos, this.b().campana));
      this.aviso.set({ texto: 'Revisa los campos marcados en rojo.', malo: true });
      return;
    }
    if (e instanceof Conflicto) {
      if (e.codigo === 'clave_reutilizada') this.actualizar((b) => ({ ...b, clave: nuevaClave() }));
      this.aviso.set({ texto: e.message, malo: true });
      return;
    }
    const sinConexion = e instanceof HttpErrorResponse && (e.status === 0 || e.status >= 502);
    this.aviso.set({
      texto: sinConexion
        ? 'No hubo respuesta del CRM. Lo escrito sigue aquí: vuelve a pulsar «Crear» en un momento (no se duplica).'
        : errorLegible(e, 'No se pudo crear.'),
      malo: true,
    });
  }

  private actualizar(cambio: (b: BorradorAlta) => BorradorAlta): void {
    this.b.update(cambio);
    guardarBorrador(this.b());
  }
}
