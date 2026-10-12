import { DOCUMENT } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { DestroyRef, Injectable, computed, inject, signal, untracked } from '@angular/core';
import type {
  Formato,
  Maquetacion,
  MaquetacionCambiada,
  VersionFlyer,
} from '../../../core/api/models';
import { SettingsStore } from '../../../core/settings/settings-store';
import { FlyerService, nuevaPeticion } from './flyer.service';
import {
  SIN_CAMBIOS,
  maquetacionDelFormato,
  normalizar,
  type AjusteBloque,
  type IdBloque,
  type MaquetacionFormato,
} from './maquetacion';
import type { FormatoFlyer } from './svg-flyer';
import { avisoDeError, type Aviso } from './textos-flyer';

/**
 * Lo que dice la barra (FR-113). `GUARDANDO` cubre también la espera de 1,5 s tras un cambio:
 * `SIN_GUARDAR` es que un intento falló y el cambio sigue solo en la pantalla.
 */
export type EstadoGuardado = 'GUARDADO' | 'GUARDANDO' | 'SIN_GUARDAR' | 'CONFLICTO';

/** Se guarda solo a los 1,5 s del último cambio (research R4). */
export const ESPERA_GUARDADO_MS = 1500;
/** Sin red, o con el servidor caído, se vuelve a intentar a los 5 s. */
export const ESPERA_REINTENTO_MS = 5000;
/** La pila de deshacer, por versión y formato (research R3, FR-114). */
export const PASOS_DESHACER = 50;

const FORMATOS: readonly FormatoFlyer[] = ['vertical', 'cuadrado', 'historia'];

/** La pantalla que lleva el editor: el `canDeactivate` de su ruta le pide salir (`app.routes.ts`). */
export interface ConEditorMaquetacion {
  readonly editorMaquetacion: EditorMaquetacion;
}

/** El estado de una versión en un formato. Inmutable: cada cambio es otra entrada. */
interface Entrada {
  /** La que se ve y se edita. */
  maquetacion: MaquetacionFormato;
  /** La que tiene el servidor en `revision`: si no es igual a la que se ve, hay algo por guardar. */
  guardada: MaquetacionFormato;
  revision: number;
  deshacer: readonly MaquetacionFormato[];
  rehacer: readonly MaquetacionFormato[];
  enviando: boolean;
  /** El último intento falló (sin red, servidor caído, 422 o campaña archivada). */
  fallo: boolean;
  /** La de la otra persona, tras un 409 por revisión. */
  conflicto: Maquetacion | null;
  /**
   * El gesto del último cambio (T033): otro cambio del mismo gesto (un color mientras se elige en el
   * cuadro) pisa ese paso en vez de apilar otro. Nulo tras deshacer, rehacer o cualquier otro cambio.
   */
  grupo?: string | null;
}

/** Lo que no se pinta: a dónde se guarda, el temporizador y el envío en curso. */
interface Envio {
  campanaId: string;
  versionId: string;
  formato: FormatoFlyer;
  temporizador: ReturnType<typeof setTimeout> | null;
  /** El de lo que se está guardando: se repite al reintentar, y un cambio nuevo lo olvida. */
  idPeticion: string | null;
  vuelo: Promise<void> | null;
  /** Llegó la hora de guardar mientras había un envío en curso: al acabar, se guarda otra vez. */
  otraVez: boolean;
}

const igual = (a: MaquetacionFormato, b: MaquetacionFormato) =>
  JSON.stringify(a) === JSON.stringify(b);

const claveDe = (versionId: string, formato: FormatoFlyer) => `${versionId}|${formato}`;

/** La pila con un paso más, sin pasar del tope: se olvida el más antiguo. */
const apilar = (pila: readonly MaquetacionFormato[], paso: MaquetacionFormato) =>
  [...pila, paso].slice(-PASOS_DESHACER);

function estadoDe(e: Entrada | undefined): EstadoGuardado {
  if (!e) {
    return 'GUARDADO';
  }
  if (e.conflicto) {
    return 'CONFLICTO';
  }
  if (e.enviando) {
    return 'GUARDANDO';
  }
  if (igual(e.maquetacion, e.guardada)) {
    return 'GUARDADO';
  }
  return e.fallo ? 'SIN_GUARDAR' : 'GUARDANDO';
}

/**
 * La maquetación de la versión abierta, con signals (specs/005, T027; research R3 y R4; FR-113,
 * FR-114, FR-126 y FR-127). Se provee en la pantalla del flyer (`providers: [EditorMaquetacion]`),
 * que la expone como `editorMaquetacion` para el `canDeactivate` de su ruta.
 *
 * - **Por versión y formato** guarda la maquetación que se ve, la revisión que el servidor dio y su
 *   pila de deshacer y rehacer (hasta 50 pasos, en memoria: al recargar empieza vacía). Un formato
 *   no toca los otros dos (FR-112).
 * - **Cada cambio** es un paso (los seguidos de un mismo gesto con `grupo`, uno solo: T033), y se
 *   guarda solo a los 1,5 s del último con
 *   `FlyerService.guardarMaquetacion`. `vaciar()` guarda ya lo pendiente; `abrir` lo hace al cambiar
 *   de versión o de formato, y la pantalla también cuando la pestaña del navegador se oculta.
 * - **Reintentar** repite el mismo `idPeticion` mientras no haya otro cambio, así el servidor no deja
 *   dos rastros (FR-126). Sin red queda «Sin guardar» y se reintenta solo.
 * - **Un 409 con `actual`** (otra persona guardó) pasa a `CONFLICTO`: no se guarda nada hasta elegir
 *   `cargarLaSuya()` o `quedarmeConLaMia()`, que reenvía la propia sobre la revisión nueva y pisa la
 *   otra. Un 409 sin `actual` es la campaña archivada: desde ahí nada se cambia (FR-127).
 * - **Al salir** (`salir()`), primero guarda; solo si eso falla pregunta, en la propia pantalla
 *   (`preguntaSalida` y `responderSalida`), sin `confirm()`. Al cerrar la pestaña con algo sin
 *   guardar, avisa el navegador (`beforeunload`).
 * - **La copia de la maquetación a una versión nueva** (FR-118) la hace el servidor; aquí solo se
 *   carga la de cada versión al abrirla.
 */
@Injectable()
export class EditorMaquetacion {
  private readonly flyer = inject(FlyerService);
  private readonly ajustes = inject(SettingsStore);

  private readonly entradas = signal<Readonly<Record<string, Entrada>>>({});
  private readonly envios = new Map<string, Envio>();
  private readonly abierta = signal<{
    campanaId: string;
    versionId: string;
    formato: FormatoFlyer;
  } | null>(null);
  private readonly archivadaW = signal(false);
  private readonly avisoW = signal<Aviso | null>(null);
  private readonly preguntaW = signal(false);
  private resolverSalida: ((salir: boolean) => void) | null = null;
  private destruido = false;

  private readonly entrada = computed(() => {
    const a = this.abierta();
    return a ? this.entradas()[claveDe(a.versionId, a.formato)] : undefined;
  });

  /** El formato abierto, o null sin versión. */
  readonly formato = computed(() => this.abierta()?.formato ?? null);
  /** La versión abierta, o null: la capa de edición solo se monta sobre ella (T028). */
  readonly versionId = computed(() => this.abierta()?.versionId ?? null);
  /** La maquetación que se ve en el formato abierto: con ella se compone el lienzo. */
  readonly maquetacion = computed(() => this.entrada()?.maquetacion ?? SIN_CAMBIOS);
  /** La revisión del servidor en el formato abierto: 0 si aún no tiene fila. */
  readonly revision = computed(() => this.entrada()?.revision ?? 0);
  /** Lo que dice la barra en el formato abierto (FR-113). */
  readonly estado = computed(() => estadoDe(this.entrada()));
  readonly puedeDeshacer = computed(() => this.editable() && !!this.entrada()?.deshacer.length);
  readonly puedeRehacer = computed(() => this.editable() && !!this.entrada()?.rehacer.length);
  /** La maquetación de la otra persona, con quién y cuándo la guardó, mientras hay conflicto. */
  readonly conflicto = computed(() => this.entrada()?.conflicto ?? null);
  /** Campaña archivada: la maquetación se ve y se descarga, pero no se cambia (FR-127). */
  readonly archivada = this.archivadaW.asReadonly();
  readonly editable = computed(() => !!this.abierta() && !this.archivadaW());
  /** Lo que salió mal al guardar (422, archivada o sin red); null tras un guardado bueno. */
  readonly aviso = this.avisoW.asReadonly();
  /** Algún formato de alguna versión tiene algo sin guardar o en conflicto. */
  readonly pendiente = computed(() =>
    Object.values(this.entradas()).some((e) => estadoDe(e) !== 'GUARDADO'),
  );
  /** Salir de la pantalla espera respuesta: el guardado falló y hay que preguntar. */
  readonly preguntaSalida = this.preguntaW.asReadonly();

  constructor() {
    const ventana = inject(DOCUMENT).defaultView;
    const alCerrar = (ev: BeforeUnloadEvent) => {
      if (this.pendiente()) {
        void this.vaciar();
        ev.preventDefault();
        ev.returnValue = '';
      }
    };
    const alOcultar = () => {
      if (ventana?.document.visibilityState === 'hidden') {
        void this.vaciar();
      }
    };
    ventana?.addEventListener('beforeunload', alCerrar);
    ventana?.document.addEventListener('visibilitychange', alOcultar);
    inject(DestroyRef).onDestroy(() => {
      ventana?.removeEventListener('beforeunload', alCerrar);
      ventana?.document.removeEventListener('visibilitychange', alOcultar);
      // Lo que quede pendiente se intenta una última vez, sin reintentos ni temporizadores.
      void this.vaciar();
      this.destruido = true;
      this.envios.forEach((_, clave) => this.quitarTemporizador(clave));
    });
  }

  /**
   * Abre una versión en un formato: carga sus tres maquetaciones (`VersionFlyer.maquetaciones`) y
   * guarda ya lo pendiente de la que estaba abierta. Se llama otra vez al cambiar de formato o al
   * releer la versión: lo que se está editando no se pisa, y una revisión más nueva del servidor
   * solo entra si aquí no hay nada por guardar.
   */
  abrir(campanaId: string, version: VersionFlyer, formato: FormatoFlyer, archivada: boolean): void {
    // Sin seguir lo que lee: la pantalla lo llama desde un `effect` sobre la versión y el formato.
    untracked(() => this.cargar(campanaId, version, formato, archivada));
  }

  private cargar(
    campanaId: string,
    version: VersionFlyer,
    formato: FormatoFlyer,
    archivada: boolean,
  ): void {
    const versionId = version.id;
    if (!versionId) {
      return;
    }
    this.archivadaW.set(archivada);
    const filas = version.maquetaciones ?? [];
    const nuevas = { ...this.entradas() };
    for (const f of FORMATOS) {
      const clave = claveDe(versionId, f);
      if (!this.envios.has(clave)) {
        this.envios.set(clave, {
          campanaId,
          versionId,
          formato: f,
          temporizador: null,
          idPeticion: null,
          vuelo: null,
          otraVez: false,
        });
      }
      const delServidor = maquetacionDelFormato(filas, f) ?? normalizar(SIN_CAMBIOS);
      const revision = filas.find((m) => m.formato?.toLowerCase() === f)?.revision ?? 0;
      const e = nuevas[clave];
      if (!e) {
        nuevas[clave] = {
          maquetacion: delServidor,
          guardada: delServidor,
          revision,
          deshacer: [],
          rehacer: [],
          enviando: false,
          fallo: false,
          conflicto: null,
        };
      } else if (revision > e.revision && estadoDe(e) === 'GUARDADO') {
        nuevas[clave] = {
          ...e,
          maquetacion: delServidor,
          guardada: delServidor,
          revision,
          grupo: null,
        };
      }
    }
    this.entradas.set(nuevas);
    const antes = this.abierta();
    if (antes && (antes.versionId !== versionId || antes.formato !== formato)) {
      void this.vaciar();
    }
    this.abierta.set({ campanaId, versionId, formato });
  }

  /** La maquetación de otro formato de la versión abierta (para descargarlo), o la del diseño. */
  maquetacionDel(formato: FormatoFlyer): MaquetacionFormato {
    const a = this.abierta();
    return (a && this.entradas()[claveDe(a.versionId, formato)]?.maquetacion) || SIN_CAMBIOS;
  }

  /**
   * La maquetación que se ve de cualquier versión ya abierta en esta visita, o null si no se abrió:
   * la tira pinta con ella las miniaturas, aunque su resumen aún no traiga lo último (T029).
   */
  maquetacionDe(versionId: string, formato: FormatoFlyer): MaquetacionFormato | null {
    return this.entradas()[claveDe(versionId, formato)]?.maquetacion ?? null;
  }

  /**
   * Un cambio en el formato abierto: un paso de deshacer, y se guarda a los 1,5 s. No hace nada en
   * una campaña archivada ni si no cambia nada. Devuelve si se aplicó.
   *
   * @param grupo el gesto al que pertenece (T033): los cambios seguidos del mismo gesto, como los
   *   colores por los que pasa el cuadro de color antes de cerrarse, son **un** solo paso de deshacer.
   *   Sin él, cada cambio es un paso.
   */
  cambiar(
    nueva: MaquetacionFormato | ((actual: MaquetacionFormato) => MaquetacionFormato),
    grupo?: string,
  ): boolean {
    const clave = this.claveAbierta();
    const e = clave ? this.entradas()[clave] : undefined;
    if (!clave || !e || this.archivadaW()) {
      return false;
    }
    const siguiente = normalizar(typeof nueva === 'function' ? nueva(e.maquetacion) : nueva);
    if (igual(siguiente, e.maquetacion)) {
      return false;
    }
    const mismoGesto = !!grupo && e.grupo === grupo && e.deshacer.length > 0;
    // Del mismo gesto: se pisa el paso. Si vuelve a como estaba antes del gesto, el paso desaparece.
    const vuelta = mismoGesto && igual(siguiente, e.deshacer[e.deshacer.length - 1]);
    this.poner(clave, {
      maquetacion: siguiente,
      deshacer: vuelta
        ? e.deshacer.slice(0, -1)
        : mismoGesto
          ? e.deshacer
          : apilar(e.deshacer, e.maquetacion),
      rehacer: [],
      grupo: vuelta ? null : (grupo ?? null),
    });
    this.cambiado(clave);
    return true;
  }

  /**
   * Cambia unos campos de un bloque; un campo `undefined` vuelve al del diseño. Con `grupo`, los
   * cambios seguidos del mismo gesto son un solo paso (ver `cambiar`).
   */
  ajustar(id: IdBloque, cambios: AjusteBloque, grupo?: string): boolean {
    return this.cambiar(
      (m) => ({
        ...m,
        bloques: { ...m.bloques, [id]: { ...m.bloques[id], ...cambios } },
      }),
      grupo,
    );
  }

  /** «Restablecer bloque» (FR-114): vuelve a la maquetación del diseño. */
  restablecerBloque(id: IdBloque): boolean {
    return this.cambiar((m) => {
      const bloques = { ...m.bloques };
      delete bloques[id];
      return { ...m, bloques };
    });
  }

  /** «Restablecer formato» (FR-114): el formato entero vuelve al diseño. */
  restablecerFormato(): boolean {
    return this.cambiar(SIN_CAMBIOS);
  }

  /** El color del fondo, o null para el del diseño (FR-115). `grupo`, como en `cambiar`. */
  cambiarFondo(fondo: string | null, grupo?: string): boolean {
    return this.cambiar((m) => ({ ...m, fondo }), grupo);
  }

  deshacer(): boolean {
    return this.moverPaso('deshacer', 'rehacer');
  }

  rehacer(): boolean {
    return this.moverPaso('rehacer', 'deshacer');
  }

  /**
   * Guarda ya todo lo pendiente, sin esperar los 1,5 s, y espera a que acabe. Devuelve si todo quedó
   * guardado (no, si algo falló o quedó en conflicto).
   */
  async vaciar(): Promise<boolean> {
    const claves = Object.entries(this.entradas())
      .filter(([, e]) => estadoDe(e) === 'GUARDANDO' || estadoDe(e) === 'SIN_GUARDAR')
      .map(([clave]) => clave);
    claves.forEach((clave) => this.quitarTemporizador(clave));
    await Promise.all(claves.map((clave) => this.guardar(clave)));
    return !this.pendiente();
  }

  /** «Reintentar» en el formato abierto: con el mismo `idPeticion` si no hubo otro cambio. */
  async reintentar(): Promise<boolean> {
    const clave = this.claveAbierta();
    if (!clave) {
      return true;
    }
    this.quitarTemporizador(clave);
    await this.guardar(clave);
    return this.estado() === 'GUARDADO';
  }

  /** Tras un conflicto, la de la otra persona pasa a ser la que se ve (y la propia, un paso atrás). */
  cargarLaSuya(): void {
    const clave = this.claveAbierta();
    const e = clave ? this.entradas()[clave] : undefined;
    if (!clave || !e?.conflicto) {
      return;
    }
    const suya = this.deLaOtra(e.conflicto);
    this.quitarTemporizador(clave);
    this.envio(clave).idPeticion = null;
    this.poner(clave, {
      maquetacion: suya,
      guardada: suya,
      revision: e.conflicto.revision,
      deshacer: igual(suya, e.maquetacion) ? e.deshacer : apilar(e.deshacer, e.maquetacion),
      rehacer: [],
      fallo: false,
      conflicto: null,
      grupo: null,
    });
  }

  /** Tras un conflicto, reenvía la propia sobre la revisión de la otra persona, y la pisa. */
  async quedarmeConLaMia(): Promise<boolean> {
    const clave = this.claveAbierta();
    const e = clave ? this.entradas()[clave] : undefined;
    if (!clave || !e?.conflicto) {
      return false;
    }
    this.envio(clave).idPeticion = null;
    this.poner(clave, {
      guardada: this.deLaOtra(e.conflicto),
      revision: e.conflicto.revision,
      conflicto: null,
    });
    await this.reintentar();
    return this.estado() === 'GUARDADO';
  }

  /**
   * Para el `canDeactivate` de la ruta: primero guarda; si no queda nada pendiente, sale sin
   * preguntar. Si el guardado falla, pregunta en la pantalla y espera `responderSalida`.
   */
  async salir(): Promise<boolean> {
    if (!this.pendiente() || (await this.vaciar())) {
      return true;
    }
    this.resolverSalida?.(false);
    this.preguntaW.set(true);
    return new Promise<boolean>((resolver) => (this.resolverSalida = resolver));
  }

  /** La respuesta a «hay cambios sin guardar: ¿salir igual?». */
  responderSalida(salir: boolean): void {
    this.resolverSalida?.(salir);
    this.resolverSalida = null;
    this.preguntaW.set(false);
  }

  private claveAbierta(): string | null {
    const a = this.abierta();
    return a ? claveDe(a.versionId, a.formato) : null;
  }

  private envio(clave: string): Envio {
    return this.envios.get(clave)!;
  }

  private poner(clave: string, cambios: Partial<Entrada>): void {
    this.entradas.update((todas) => ({ ...todas, [clave]: { ...todas[clave], ...cambios } }));
  }

  private deLaOtra(m: Maquetacion): MaquetacionFormato {
    return normalizar({ bloques: m.bloques ?? {}, fondo: m.fondo ?? null });
  }

  private moverPaso(desde: 'deshacer' | 'rehacer', hacia: 'deshacer' | 'rehacer'): boolean {
    const clave = this.claveAbierta();
    const e = clave ? this.entradas()[clave] : undefined;
    if (!clave || !e || this.archivadaW() || !e[desde].length) {
      return false;
    }
    const pasos: Pick<Entrada, 'deshacer' | 'rehacer'> = {
      deshacer: e.deshacer,
      rehacer: e.rehacer,
    };
    pasos[desde] = e[desde].slice(0, -1);
    pasos[hacia] = apilar(e[hacia], e.maquetacion);
    this.poner(clave, { maquetacion: e[desde][e[desde].length - 1], ...pasos, grupo: null });
    this.cambiado(clave);
    return true;
  }

  /** Lo que se ve cambió: un `idPeticion` nuevo y a guardar a los 1,5 s del último cambio. */
  private cambiado(clave: string): void {
    this.envio(clave).idPeticion = null;
    this.programar(clave, ESPERA_GUARDADO_MS);
  }

  private programar(clave: string, ms: number): void {
    if (this.destruido) {
      return;
    }
    this.quitarTemporizador(clave);
    const envio = this.envio(clave);
    envio.temporizador = setTimeout(() => {
      envio.temporizador = null;
      void this.guardar(clave);
    }, ms);
  }

  private quitarTemporizador(clave: string): void {
    const envio = this.envios.get(clave);
    if (envio?.temporizador) {
      clearTimeout(envio.temporizador);
      envio.temporizador = null;
    }
  }

  /** Un envío a la vez por versión y formato; si ya hay uno, al acabar se guarda otra vez. */
  private guardar(clave: string): Promise<void> {
    const envio = this.envio(clave);
    if (envio.vuelo) {
      envio.otraVez = true;
      return envio.vuelo;
    }
    envio.vuelo = this.enviar(clave).finally(() => (envio.vuelo = null));
    return envio.vuelo;
  }

  private async enviar(clave: string): Promise<void> {
    const envio = this.envio(clave);
    do {
      envio.otraVez = false;
      const e = this.entradas()[clave];
      if (!e || e.conflicto || this.archivadaW() || igual(e.maquetacion, e.guardada)) {
        return;
      }
      const enviada = e.maquetacion;
      const idPeticion = (envio.idPeticion ??= nuevaPeticion());
      this.poner(clave, { enviando: true });
      try {
        const guardada = await this.flyer.guardarMaquetacion(
          envio.campanaId,
          envio.versionId,
          envio.formato.toUpperCase() as Formato,
          { revision: e.revision, bloques: enviada.bloques, fondo: enviada.fondo },
          this.ajustes.staffUsuario().trim() || null,
          idPeticion,
        );
        if (envio.idPeticion === idPeticion) {
          envio.idPeticion = null;
        }
        this.poner(clave, {
          enviando: false,
          fallo: false,
          guardada: enviada,
          revision: guardada.revision ?? e.revision,
        });
        this.avisoW.set(null);
      } catch (error) {
        this.poner(clave, { enviando: false });
        this.fallo(clave, error);
        return;
      }
    } while (envio.otraVez);
  }

  private fallo(clave: string, error: unknown): void {
    if (error instanceof HttpErrorResponse && error.status === 409) {
      const actual = (error.error as MaquetacionCambiada | null)?.actual;
      if (actual) {
        this.envio(clave).idPeticion = null;
        this.poner(clave, { conflicto: actual, fallo: false });
        return;
      }
      this.archivadaW.set(true);
      this.poner(clave, { fallo: true });
      this.envios.forEach((_, c) => this.quitarTemporizador(c));
      this.avisoW.set({
        tono: 'aviso',
        texto: 'La campaña está archivada: su maquetación se ve y se descarga, pero no se cambia.',
      });
      return;
    }
    this.poner(clave, { fallo: true });
    this.avisoW.set(avisoDeError(error, 'guardar la maquetación'));
    // Un 4xx no se arregla repitiendo lo mismo: se reintenta solo sin red o con el servidor caído.
    const pasajero =
      !(error instanceof HttpErrorResponse) || error.status === 0 || error.status >= 500;
    if (pasajero) {
      this.programar(clave, ESPERA_REINTENTO_MS);
    }
  }
}
