import { Component, computed, inject, input, output, signal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import {
  DiaDetalle,
  Lugar,
  Mensajeria,
  PasoSecuencia,
  Plantillas,
  duracionLegible,
} from '../../core/eventos/gestion-eventos';
import { PlantillaWa, VARIABLES_POR_PASO, plantillasParaPaso } from '../../core/plantillas/plantillas-api';
import { fechaLocal } from '../../shared/fechas';

/**
 * El flujo de mensajes de un evento: los pasos en el orden en que le llegan a la persona,
 * agrupados en tres fases («Al registrarse», «Antes del evento», «El evento y después»). Las
 * fases se reparten el ancho y bajan de línea cuando no caben: nunca hay scroll horizontal.
 * Sirve para editar (el editor) y para mirar con números (el tablero). Toda la lógica vive en
 * funciones puras exportadas; el componente solo pinta.
 */

export type TipoNodo = 'registro' | 'confirmacion' | 'recordatorio' | 'entrada' | 'ubicacion' | 'evento' | 'encuesta';

export interface NodoFlujo {
  clave: string;
  tipo: TipoNodo;
  icono: string;
  titulo: string;
  cuando: string;
  /** Minutos respecto del inicio (negativo = antes). Solo sirve para ordenar. */
  orden: number;
  /** Se le puede cambiar el momento. */
  editable: boolean;
  /** Minutos que se editan: antes del inicio o después del fin, siempre en positivo. */
  minutos: number;
  /** Solo para recordatorios: su posición en `recordatoriosMin`. */
  indice?: number;
  /** Cómo lo cuenta la agenda: la plantilla y su desfase respecto del evento. */
  plantilla?: keyof Plantillas;
  desfase?: number;
}

/** Los datos con los que se rellena la vista previa: el evento y un día de ejemplo con su sede. */
export interface DatosVista {
  nombre: string;
  sede: string | null;
  direccion?: string | null;
  primerDia: { fecha: string; inicio: string; fin: string } | null;
}

export type ClaveFase = 'registro' | 'antes' | 'despues';

export interface FaseFlujo {
  clave: ClaveFase;
  titulo: string;
  nodos: NodoFlujo[];
}

export interface VistaPrevia {
  texto: string;
  botones: string[];
  conImagen: boolean;
}

export const PLANTILLAS_POR_DEFECTO: Plantillas = {
  confirmacion: 'confirmacion_registro',
  recordatorio: 'recordatorio_evento',
  ubicacion: 'ubicacion_evento',
  qr: 'entrada_evento',
  encuesta: 'encuesta_post_evento',
};

/** Los cuerpos aprobados en Meta (meta/plantillas/*.json), tal cual. */
export const CUERPOS: Record<keyof Plantillas, string> = {
  confirmacion: 'Hola {{1}}, registramos tu inscripción a {{2}} del {{3}}.\n¿Confirmas tu asistencia?',
  recordatorio: 'Hola {{1}}, te recordamos que {{2}} comienza en {{3}}.\nLa cita es en {{4}}. Te esperamos.',
  ubicacion: 'Hola {{1}}, te compartimos la ubicación de {{2}}.\nEnseguida recibes el punto exacto en el mapa.',
  qr: 'Hola {{1}}, aquí tienes tu entrada para {{2}}.\nMuéstrala en la puerta el día del evento.',
  encuesta: 'Hola {{1}}, gracias por acompañarnos en {{2}}.\nCuéntanos qué te pareció: nos toma menos de un minuto.',
};

/** Los momentos que se ofrecen con un clic. */
export const MOMENTOS: readonly { minutos: number; texto: string }[] = [
  { minutos: 30, texto: '30 min' },
  { minutos: 60, texto: '1 h' },
  { minutos: 120, texto: '2 h' },
  { minutos: 360, texto: '6 h' },
  { minutos: 1440, texto: '1 día' },
  { minutos: 2880, texto: '2 días' },
];

/** Si dos envíos caen a la vez, este es el orden en que se leen. */
const DESEMPATE: Record<TipoNodo, number> = {
  registro: 0, confirmacion: 1, recordatorio: 2, entrada: 3, ubicacion: 4, evento: 5, encuesta: 6,
};

/** «1 día», «2 días», «1 h 30 min», «30 min»: como lo diría una persona. */
export function momentoLegible(minutos: number): string {
  if (minutos > 0 && minutos % 1440 === 0) {
    const d = minutos / 1440;
    return d === 1 ? '1 día' : `${d} días`;
  }
  return duracionLegible(minutos);
}

/** El orden real en que le llegan los mensajes a la persona. */
export function nodosDeFlujo(m: Mensajeria): NodoFlujo[] {
  const recordatorios = m.recordatoriosMin.map((minutos, indice) => ({ minutos, indice }));
  const masCercano = recordatorios.length ? Math.min(...m.recordatoriosMin) : null;

  const antes: NodoFlujo[] = [
    ...recordatorios.map(({ minutos, indice }) => ({
      clave: `recordatorio-${indice}`,
      tipo: 'recordatorio' as const,
      icono: '⏰',
      titulo: 'Recordatorio',
      cuando: `${momentoLegible(minutos)} antes`,
      orden: -minutos,
      editable: true,
      minutos,
      indice,
      plantilla: 'recordatorio' as const,
      desfase: -minutos,
    })),
    {
      clave: 'entrada', tipo: 'entrada', icono: '🎟️', titulo: 'Entrada con QR',
      cuando: `${momentoLegible(m.qrMin)} antes`, orden: -m.qrMin, editable: true,
      minutos: m.qrMin, plantilla: 'qr', desfase: -m.qrMin,
    },
  ];
  if (masCercano !== null) {
    // La agenda manda la ubicación junto con el último recordatorio: no se edita por separado.
    antes.push({
      clave: 'ubicacion', tipo: 'ubicacion', icono: '📍', titulo: 'Ubicación',
      cuando: `${momentoLegible(masCercano)} antes`, orden: -masCercano, editable: false,
      minutos: masCercano, plantilla: 'ubicacion', desfase: -masCercano,
    });
  }
  antes.sort((a, b) => a.orden - b.orden || DESEMPATE[a.tipo] - DESEMPATE[b.tipo]);

  return [
    { clave: 'registro', tipo: 'registro', icono: '⚡', titulo: 'Se registra', cuando: 'en la landing',
      orden: Number.NEGATIVE_INFINITY, editable: false, minutos: 0 },
    { clave: 'confirmacion', tipo: 'confirmacion', icono: '💬', titulo: 'Confirmación', cuando: 'al instante',
      orden: Number.NEGATIVE_INFINITY, editable: false, minutos: 0, plantilla: 'confirmacion', desfase: 0 },
    ...antes,
    // Cada campaña tiene sus fechas, horario y sede: el evento no tiene una hora propia.
    { clave: 'evento', tipo: 'evento', icono: '🎉', titulo: 'El evento', cuando: 'Fecha y hora de cada campaña',
      orden: 0, editable: false, minutos: 0 },
    { clave: 'encuesta', tipo: 'encuesta', icono: '⭐', titulo: 'Encuesta',
      cuando: `${momentoLegible(m.encuestaPostMin)} después`, orden: Number.POSITIVE_INFINITY, editable: true,
      minutos: m.encuestaPostMin, plantilla: 'encuesta', desfase: m.encuestaPostMin },
  ];
}

/** Los pasos repartidos en sus tres fases, sin cambiar su orden. */
export function fasesDeFlujo(nodos: readonly NodoFlujo[]): FaseFlujo[] {
  const fase = (n: NodoFlujo): ClaveFase =>
    n.tipo === 'registro' || n.tipo === 'confirmacion' ? 'registro' : n.tipo === 'evento' || n.tipo === 'encuesta' ? 'despues' : 'antes';
  const titulos: Record<ClaveFase, string> = {
    registro: 'Al registrarse',
    antes: 'Antes del evento',
    despues: 'El evento y después',
  };
  return (['registro', 'antes', 'despues'] as const).map((clave) => ({
    clave,
    titulo: titulos[clave],
    nodos: nodos.filter((n) => fase(n) === clave),
  }));
}

/** Añade un recordatorio. Uno repetido no cambia nada. Quedan del más lejano al más cercano. */
export function conRecordatorio(m: Mensajeria, minutos: number): Mensajeria {
  if (minutos <= 0 || m.recordatoriosMin.includes(minutos)) return m;
  return { ...m, recordatoriosMin: [...m.recordatoriosMin, minutos].sort((a, b) => b - a) };
}

export function sinRecordatorio(m: Mensajeria, indice: number): Mensajeria {
  return { ...m, recordatoriosMin: m.recordatoriosMin.filter((_, i) => i !== indice) };
}

/** El primer momento de la lista que aún no es un recordatorio: lo que propone el «+». */
export function siguienteRecordatorio(m: Mensajeria): number | null {
  const orden = [1440, 120, 60, 2880, 360, 30];
  return orden.find((x) => !m.recordatoriosMin.includes(x)) ?? null;
}

/** Cambia el momento de un nodo editable. */
export function conMomento(m: Mensajeria, nodo: NodoFlujo, minutos: number): Mensajeria {
  const n = Math.max(0, Math.round(minutos));
  switch (nodo.tipo) {
    case 'recordatorio': {
      if (n <= 0) return m;
      const lista = m.recordatoriosMin.map((r, i) => (i === nodo.indice ? n : r));
      return { ...m, recordatoriosMin: [...new Set(lista)].sort((a, b) => b - a) };
    }
    case 'entrada':
      return { ...m, qrMin: n };
    case 'encuesta':
      return { ...m, encuestaPostMin: n };
    default:
      return m;
  }
}

/** «2 horas», «1 hora y 30 minutos»: como lo escribe la agenda en el recordatorio. */
export function tiempoRestante(minutos: number): string {
  if (minutos < 60) return `${minutos} ${minutos === 1 ? 'minuto' : 'minutos'}`;
  const h = Math.floor(minutos / 60);
  const resto = minutos % 60;
  let texto = `${h} ${h === 1 ? 'hora' : 'horas'}`;
  if (resto > 0) texto += ` y ${resto} ${resto === 1 ? 'minuto' : 'minutos'}`;
  return texto;
}

/** «de 17:00 a 20:00»; sin un fin posterior al inicio, «a las 17:00». Como la agenda. */
export function horarioLegible(inicio: string, fin?: string | null): string {
  const i = inicio.slice(0, 5);
  const f = fin?.slice(0, 5);
  return f && f > i ? `de ${i} a ${f}` : `a las ${i}`;
}

function fechaLarga(fecha: string): string {
  return new Intl.DateTimeFormat('es-PE', { weekday: 'long', day: 'numeric', month: 'long' })
    .format(fechaLocal(fecha))
    .replace(',', '');
}

/** «Jueves 2 de octubre de 17:00 a 20:00», como la confirmación que manda la agenda. */
export function fechaDeConfirmacion(dia: { fecha: string; inicio: string; fin?: string | null } | null): string {
  if (!dia) return 'la fecha del evento';
  const texto = fechaLarga(dia.fecha);
  return `${texto.charAt(0).toUpperCase()}${texto.slice(1)} ${horarioLegible(dia.inicio, dia.fin)}`;
}

/** «jueves 2 de octubre, de 17:00 a 20:00», como lo escribe la agenda en el recordatorio. */
export function fechaDeRecordatorio(dia: { fecha: string; inicio: string; fin?: string | null } | null): string {
  if (!dia) return 'el día y la hora de su campaña';
  return `${fechaLarga(dia.fecha)}, ${horarioLegible(dia.inicio, dia.fin)}`;
}

/** «Arequipa, Av. Ejército 101»: la sede y la dirección del día, lo que haya. */
export function lugarDeRecordatorio(sede: string | null | undefined, direccion: string | null | undefined): string {
  const partes = [sede?.trim(), direccion?.trim()].filter((x): x is string => !!x);
  return partes.length ? partes.join(', ') : 'la sede del evento';
}

/**
 * Los datos de ejemplo de la vista previa: el primer día del evento con la sede de ese día (la de
 * su campaña) o, si no tiene, el lugar por defecto del evento.
 */
export function datosDeVista(
  nombre: string,
  lugar: Partial<Pick<Lugar, 'sede' | 'direccion'>> | null | undefined,
  dias: readonly Pick<DiaDetalle, 'fecha' | 'inicio' | 'fin' | 'sede' | 'direccion'>[],
): DatosVista {
  const primero = [...dias].sort((x, y) => x.fecha.localeCompare(y.fecha) || x.inicio.localeCompare(y.inicio))[0];
  const conSede = !!primero?.sede?.trim();
  return {
    nombre,
    sede: conSede ? primero!.sede! : (lugar?.sede ?? null),
    direccion: conSede ? (primero!.direccion ?? null) : (primero?.direccion?.trim() ? primero.direccion : (lugar?.direccion ?? null)),
    primerDia: primero ? { fecha: primero.fecha, inicio: primero.inicio, fin: primero.fin } : null,
  };
}

/** Sustituye {{1}}, {{2}}… por los valores, en orden. */
export function rellenar(cuerpo: string, valores: readonly string[]): string {
  return cuerpo.replace(/\{\{(\d+)\}\}/g, (hueco, n: string) => valores[Number(n) - 1] ?? hueco);
}

/** Una opción del selector «Plantilla» de un paso. */
export interface OpcionPlantilla {
  nombre: string;
  /** Lo que se lee en el selector. */
  texto: string;
  /** La que tiene ahora el evento aunque no esté en el catálogo (o ya no sirva). */
  fuera: boolean;
}

/**
 * Las plantillas que se pueden elegir para un paso: las aprobadas con el número de variables que
 * ese paso rellena. La que tiene ahora el evento va siempre, primero, aunque el catálogo no la
 * traiga (p. ej. una de antes, creada a mano en Meta): así el selector nunca cambia solo.
 */
export function opcionesDePaso(
  catalogo: readonly PlantillaWa[],
  paso: keyof Plantillas,
  actual: string,
): OpcionPlantilla[] {
  const aptas = plantillasParaPaso(catalogo, paso).map((p) => ({ nombre: p.nombre, texto: p.nombre, fuera: false }));
  if (aptas.some((o) => o.nombre === actual)) return aptas;
  return [{ nombre: actual, texto: `${actual} (la actual)`, fuera: true }, ...aptas];
}

/** La plantilla del catálogo con ese nombre, si existe y tiene las variables del paso. */
export function plantillaDePaso(
  catalogo: readonly PlantillaWa[] | null,
  paso: keyof Plantillas,
  nombre: string,
): PlantillaWa | null {
  return catalogo?.find((p) => p.nombre === nombre && p.variables === VARIABLES_POR_PASO[paso]) ?? null;
}

/**
 * Lo que recibe «María» en ese paso, con los datos reales del evento. Con `plantilla`, su texto y
 * sus botones (la elegida en el selector); sin ella, el texto aprobado de siempre.
 */
export function vistaPrevia(
  nodo: NodoFlujo,
  datos: DatosVista,
  plantilla?: Pick<PlantillaWa, 'cuerpo' | 'botones'> | null,
): VistaPrevia | null {
  if (!nodo.plantilla) return null;
  const evento = datos.nombre.trim() || 'tu evento';
  const valores: Record<keyof Plantillas, string[]> = {
    confirmacion: ['María', evento, fechaDeConfirmacion(datos.primerDia)],
    recordatorio: [
      'María',
      evento,
      // La plantilla aprobada tiene 4 huecos: la fecha y el horario del día van junto al «en 2 horas».
      `${tiempoRestante(nodo.minutos)} (${fechaDeRecordatorio(datos.primerDia)})`,
      lugarDeRecordatorio(datos.sede, datos.direccion),
    ],
    ubicacion: ['María', evento],
    qr: ['María', evento],
    encuesta: ['María', evento],
  };
  const porDefecto =
    nodo.plantilla === 'confirmacion' ? ['Confirmo', 'No podré'] : nodo.plantilla === 'encuesta' ? ['Dar mi opinión'] : [];
  return {
    texto: rellenar(plantilla?.cuerpo ?? CUERPOS[nodo.plantilla], valores[nodo.plantilla]),
    botones: plantilla ? plantilla.botones : porDefecto,
    conImagen: nodo.plantilla === 'qr',
  };
}

/** Los números de un paso en el tablero: su plantilla y su momento. */
export function contadorDe(
  nodo: NodoFlujo,
  secuencia: readonly PasoSecuencia[],
  plantillas: Plantillas,
): PasoSecuencia | null {
  if (!nodo.plantilla || nodo.desfase === undefined) return null;
  const nombre = plantillas[nodo.plantilla];
  return secuencia.find((p) => p.plantilla === nombre && p.offsetMin === nodo.desfase) ?? null;
}

@Component({
  selector: 'app-flujo-mensajes',
  imports: [RouterLink],
  template: `
    <div class="lienzo" role="group" [attr.aria-label]="soloLectura() ? 'Flujo de mensajes' : 'Flujo de mensajes: elige un paso para verlo o cambiarlo'">
      <div class="fases" (keydown)="mover($event)">
        @for (f of fases(); track f.clave; let i = $index) {
          <section class="fase" [attr.data-fase]="f.clave" [attr.aria-labelledby]="'fase-' + f.clave">
            <h3 class="fase-titulo" [id]="'fase-' + f.clave">
              <span class="fase-num" aria-hidden="true">{{ i + 1 }}</span>{{ f.titulo }}
            </h3>
            <ol class="pasos">
              @for (n of f.nodos; track n.clave) {
                <li [class.ancla]="n.tipo === 'evento'">
                  <button type="button" class="nodo" [attr.data-tipo]="n.tipo"
                          [class.activo]="seleccion() === n.clave"
                          [attr.aria-expanded]="seleccion() === n.clave"
                          aria-controls="detalle-paso"
                          [attr.aria-label]="n.titulo + (n.cuando ? ', ' + n.cuando : '')"
                          (click)="elegir(n)">
                    <span class="icono" aria-hidden="true">{{ n.icono }}</span>
                    <span class="texto">
                      <span class="titulo">{{ n.titulo }}</span>
                      <span class="cuando">{{ n.cuando }}</span>
                    </span>
                    @if (contadores(); as sec) {
                      @if (contador(n, sec); as c) {
                        <span class="chips num">
                          <span class="chip ok">{{ c.enviados }} enviados</span>
                          @if (c.pendientes > 0) { <span class="chip">{{ c.pendientes }} pendientes</span> }
                          @if (c.fallidos + c.suprimidos > 0) { <span class="chip mal">{{ c.fallidos + c.suprimidos }} sin salir</span> }
                        </span>
                      }
                    }
                  </button>
                </li>
              }
              @if (f.clave === 'antes' && !soloLectura()) {
                <li class="mas-li">
                  <button type="button" class="mas" (click)="agregar()" [disabled]="!siguiente()"
                          aria-label="Añadir un recordatorio antes del evento">
                    <span aria-hidden="true">+</span> Recordatorio
                  </button>
                </li>
              }
            </ol>
          </section>
        }
      </div>
    </div>

    @if (nodoActivo(); as n) {
      <section id="detalle-paso" class="detalle" [attr.aria-label]="n.titulo" (keydown.escape)="seleccion.set(null)">
        <header>
          <h3><span aria-hidden="true">{{ n.icono }}</span> {{ n.titulo }}</h3>
          <button type="button" class="cerrar" (click)="seleccion.set(null)" aria-label="Cerrar">✕</button>
        </header>

        @switch (n.tipo) {
          @case ('registro') {
            <p class="muted">La persona deja su nombre y su WhatsApp en la landing. Desde ahí arranca todo.</p>
          }
          @case ('evento') {
            <p class="muted">Cada campaña tiene sus fechas, su horario y su sede. Los recordatorios se cuentan
              desde el inicio de la fecha en que se inscribió cada persona.</p>
          }
          @case ('ubicacion') {
            <p class="muted">Sale junto con el último recordatorio, con el punto del mapa de la sede de ese día.</p>
          }
          @case ('confirmacion') {
            <p class="muted">Sale al instante, apenas se registra.</p>
          }
        }

        @if (n.editable && !soloLectura()) {
          <fieldset class="momentos">
            <legend>{{ n.tipo === 'encuesta' ? '¿Cuánto después del final?' : '¿Cuánto antes del inicio?' }}</legend>
            <div class="opciones">
              @for (o of momentos; track o.minutos) {
                <button type="button" class="chip-boton" [class.elegido]="o.minutos === n.minutos"
                        [attr.aria-pressed]="o.minutos === n.minutos" (click)="fijar(n, o.minutos)">{{ o.texto }}</button>
              }
            </div>
            <div class="otro">
              <label>Otro
                <input type="number" min="0" inputmode="numeric" [value]="horasDe(n.minutos)" #h aria-label="Horas"> h
              </label>
              <label>
                <input type="number" min="0" max="59" inputmode="numeric" [value]="n.minutos % 60" #mm aria-label="Minutos"> min
              </label>
              <button type="button" (click)="fijar(n, +h.value * 60 + +mm.value)">Aplicar</button>
            </div>
          </fieldset>
          @if (n.tipo === 'recordatorio') {
            <button type="button" class="quitar" (click)="quitar(n)">Quitar este recordatorio</button>
          }
        }

        @if (n.plantilla && !soloLectura()) {
          <div class="plantilla">
            <label class="plantilla-campo">
              <span class="rotulo">Plantilla</span>
              <select [value]="nombreDe(n.plantilla)" (change)="elegirPlantilla(n.plantilla, valorDe($event))">
                @for (o of opciones(n.plantilla); track o.nombre) {
                  <option [value]="o.nombre" [selected]="o.nombre === nombreDe(n.plantilla)">{{ o.texto }}</option>
                }
              </select>
            </label>
            <a class="crear" routerLink="/plantillas" [queryParams]="{ nueva: n.plantilla, volver: urlActual() }">Crear plantilla</a>
            <p class="muted nota">
              @if (catalogo() === null) {
                Cargando las plantillas aprobadas…
              } @else {
                Solo salen las aprobadas por Meta con {{ variablesDe(n.plantilla) }} variables, las que este paso rellena.
              }
            </p>
          </div>
        }

        @if (previa(n); as v) {
          <div class="whatsapp" aria-label="Vista previa del mensaje">
            <div class="burbuja">
              @if (v.conImagen) { <div class="qr" aria-hidden="true">▦ QR de la entrada</div> }
              <p>{{ v.texto }}</p>
              <small class="pie">Responde BAJA para dejar de recibir estos mensajes.</small>
            </div>
            @for (b of v.botones; track b) { <div class="boton-wa">{{ b }}</div> }
          </div>
          <p class="nota muted">Así le llega a la persona (con «María» de ejemplo). El texto lo aprueba Meta; aquí se eligen la plantilla y el momento.</p>
        }
      </section>
    }
  `,
  styles: `
    :host { display: block; min-width: 0; }
    .lienzo {
      padding: var(--e-4);
      background-color: var(--c-50);
      background-image: radial-gradient(var(--c-200) 1px, transparent 1px);
      background-size: 16px 16px;
      border-radius: var(--r-md);
    }
    /* Tres fases que se reparten el ancho y bajan de línea cuando no caben: sin scroll horizontal. */
    .fases {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(min(100%, 12.5rem), 1fr));
      gap: var(--e-4) var(--e-3);
      align-items: start;
    }
    .fase { min-width: 0; display: flex; flex-direction: column; gap: var(--e-2); }
    .fase-titulo {
      display: flex; align-items: center; gap: var(--e-2); margin: 0;
      font-size: var(--fs-xs); font-weight: 650; letter-spacing: 0.02em; color: var(--texto-sec);
    }
    .fase-num {
      display: inline-grid; place-items: center; width: 1.25rem; height: 1.25rem; flex: none;
      border-radius: var(--r-full); background: var(--superficie); border: 1px solid var(--borde-fuerte);
      font-size: 0.6875rem; font-variant-numeric: tabular-nums; color: var(--texto);
    }
    /* La línea que une la fase con la siguiente, después del título. */
    .fase-titulo::after { content: ''; flex: 1; height: 1px; background: var(--c-300); }

    .pasos { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: var(--e-2); }
    .pasos > li { position: relative; min-width: 0; }
    /* El conector: una línea vertical corta entre un paso y el siguiente, a la altura del icono. */
    .pasos > li + li::before {
      content: ''; position: absolute; left: calc(var(--e-3) + 0.6rem); top: calc(-1 * var(--e-2));
      width: 2px; height: var(--e-2); background: var(--c-300);
    }

    .nodo {
      display: grid; grid-template-columns: auto 1fr; align-items: center; column-gap: var(--e-2);
      width: 100%; min-width: 0; padding: var(--e-2) var(--e-3);
      text-align: left; border-radius: var(--r-sm);
      border: 1px solid var(--borde); background: var(--superficie);
      box-shadow: var(--sombra-1); font-weight: 400;
    }
    .nodo:hover:not(:disabled) { background: var(--superficie); border-color: var(--c-400); }
    .nodo:focus-visible, .mas:focus-visible, .chip-boton:focus-visible { outline: 2px solid var(--tinta); outline-offset: 2px; }
    .nodo.activo { border-color: var(--tinta); box-shadow: 0 0 0 1px var(--tinta), var(--sombra-2); }
    .nodo[data-tipo='registro'] { border-style: dashed; box-shadow: none; }
    .ancla .nodo { background: var(--tinta); color: var(--sobre-tinta); border-color: var(--tinta); }
    .ancla .nodo:hover:not(:disabled) { background: var(--tinta-suave); border-color: var(--tinta-suave); }
    .ancla .nodo .cuando { color: color-mix(in srgb, var(--sobre-tinta) 72%, transparent); }
    .icono { font-size: 1.1rem; line-height: 1; width: 1.25rem; text-align: center; }
    .texto { display: flex; flex-direction: column; min-width: 0; }
    .titulo { font-weight: 600; font-size: 0.875rem; line-height: 1.25; }
    .cuando { font-size: 0.8125rem; color: var(--texto-sec); line-height: 1.3; text-wrap: pretty; }
    .chips { grid-column: 2; display: flex; flex-wrap: wrap; gap: 0.25rem; margin-top: 0.3rem; }
    .chip { font-size: 0.6875rem; padding: 0.05rem 0.4rem; border-radius: var(--r-full); background: var(--c-100); color: var(--c-600); font-variant-numeric: tabular-nums; }
    .chip.ok { background: var(--ok-fondo); color: var(--ok-texto); }
    .chip.mal { background: var(--mal-fondo); color: var(--mal-texto); }
    .mas {
      width: 100%; padding: 0.35rem var(--e-3); border-radius: var(--r-sm);
      border: 1px dashed var(--c-400); background: transparent; color: var(--texto-sec);
      font-size: 0.8125rem; text-align: left;
    }
    .mas:hover:not(:disabled) { background: var(--superficie); color: var(--texto); border-color: var(--tinta); }

    .detalle {
      margin-top: var(--e-3); padding: var(--e-4);
      border: 1px solid var(--borde); border-radius: var(--r-md); background: var(--superficie);
      display: flex; flex-direction: column; gap: var(--e-3);
    }
    .detalle header { display: flex; justify-content: space-between; align-items: center; }
    .detalle h3 { margin: 0; font-size: 1rem; }
    .detalle p { margin: 0; max-width: 65ch; }
    .cerrar { border: none; background: none; padding: var(--e-1) var(--e-2); }
    .momentos { border: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: var(--e-2); }
    .momentos legend { font-weight: 600; font-size: 0.875rem; margin-bottom: var(--e-2); }
    .opciones { display: flex; flex-wrap: wrap; gap: var(--e-2); }
    .chip-boton { border-radius: var(--r-full); padding: 0.3rem 0.8rem; font-size: 0.875rem; }
    .chip-boton.elegido { background: var(--tinta); border-color: var(--tinta); color: var(--sobre-tinta); }
    .otro { display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-2); font-size: 0.875rem; }
    .otro input { width: 4.5rem; }
    .quitar { align-self: flex-start; color: var(--peligro); }
    .whatsapp {
      align-self: flex-start; width: 100%; max-width: 22rem; padding: var(--e-3);
      background: #efeae2; border-radius: var(--r-md);
      display: flex; flex-direction: column; gap: 0.25rem;
    }
    .burbuja { background: #fff; color: #111b21; border-radius: 8px; padding: var(--e-2) var(--e-3); box-shadow: var(--sombra-1); }
    .burbuja p { white-space: pre-line; font-size: 0.875rem; line-height: 1.4; }
    .pie { display: block; margin-top: 0.3rem; color: #71717a; font-size: 0.75rem; }
    .qr { height: 5rem; margin-bottom: var(--e-2); border-radius: 6px; background: #f4f4f5;
          display: grid; place-items: center; color: #71717a; font-size: 0.8125rem; }
    .boton-wa { background: #fff; border-radius: 8px; text-align: center; padding: 0.4rem; color: #027eb5; font-size: 0.875rem; }
    .nota { font-size: 0.8125rem; }
    .plantilla { display: flex; flex-wrap: wrap; align-items: flex-end; gap: var(--e-2) var(--e-3); }
    .plantilla-campo { display: flex; flex-direction: column; gap: var(--e-1); flex: 1 1 14rem; min-width: 0; max-width: 24rem; }
    .plantilla-campo select { font-family: var(--mono); font-size: 0.8125rem; min-width: 0; }
    .rotulo { font-weight: 600; font-size: 0.875rem; }
    .crear { font-size: 0.875rem; color: var(--texto); text-underline-offset: 3px; padding-bottom: 0.5rem; }
    .plantilla .nota { flex-basis: 100%; }

    @media (max-width: 40rem) {
      .lienzo { padding: var(--e-3); }
    }
  `,
})
export class FlujoMensajes {
  readonly mensajeria = input.required<Mensajeria>();
  readonly datos = input<DatosVista>({ nombre: '', sede: null, primerDia: null });
  /** Con contadores, cada nodo enseña sus números (tablero). */
  readonly contadores = input<readonly PasoSecuencia[] | null>(null);
  readonly plantillas = input<Plantillas | null>(null);
  readonly soloLectura = input(false);
  /** Las plantillas de WhatsApp de la cuenta. `null`: aún no han llegado (o no hacen falta). */
  readonly catalogo = input<readonly PlantillaWa[] | null>(null);
  readonly mensajeriaChange = output<Mensajeria>();
  readonly plantillasChange = output<Plantillas>();

  private readonly router = inject(Router, { optional: true });

  protected readonly momentos = MOMENTOS;
  protected readonly seleccion = signal<string | null>(null);
  protected readonly nodos = computed(() => nodosDeFlujo(this.mensajeria()));
  protected readonly nodoActivo = computed(() => this.nodos().find((n) => n.clave === this.seleccion()) ?? null);
  protected readonly fases = computed(() => fasesDeFlujo(this.nodos()));
  protected readonly siguiente = computed(() => siguienteRecordatorio(this.mensajeria()));

  protected contador(n: NodoFlujo, secuencia: readonly PasoSecuencia[]): PasoSecuencia | null {
    return contadorDe(n, secuencia, this.plantillas() ?? PLANTILLAS_POR_DEFECTO);
  }

  protected previa(n: NodoFlujo): VistaPrevia | null {
    const elegida = n.plantilla ? plantillaDePaso(this.catalogo(), n.plantilla, this.nombreDe(n.plantilla)) : null;
    return vistaPrevia(n, this.datos(), elegida);
  }

  protected nombreDe(paso: keyof Plantillas): string {
    return (this.plantillas() ?? PLANTILLAS_POR_DEFECTO)[paso];
  }

  protected opciones(paso: keyof Plantillas): OpcionPlantilla[] {
    return opcionesDePaso(this.catalogo() ?? [], paso, this.nombreDe(paso));
  }

  protected variablesDe(paso: keyof Plantillas): number {
    return VARIABLES_POR_PASO[paso];
  }

  protected urlActual(): string | null {
    return this.router?.url.split(/[?#]/)[0] ?? null;
  }

  protected valorDe(e: Event): string {
    return (e.target as HTMLSelectElement).value;
  }

  protected elegirPlantilla(paso: keyof Plantillas, nombre: string): void {
    if (this.soloLectura() || !nombre) return;
    this.plantillasChange.emit({ ...(this.plantillas() ?? PLANTILLAS_POR_DEFECTO), [paso]: nombre });
  }

  protected horasDe(minutos: number): number {
    return Math.floor(minutos / 60);
  }

  protected elegir(n: NodoFlujo): void {
    this.seleccion.update((actual) => (actual === n.clave ? null : n.clave));
  }

  protected fijar(n: NodoFlujo, minutos: number): void {
    if (!Number.isFinite(minutos)) return;
    this.emitir(conMomento(this.mensajeria(), n, minutos));
    // Un recordatorio se reordena al cambiar de momento y su clave deja de apuntar a él.
    if (n.tipo === 'recordatorio') this.seleccion.set(null);
  }

  protected quitar(n: NodoFlujo): void {
    if (n.indice === undefined) return;
    this.emitir(sinRecordatorio(this.mensajeria(), n.indice));
    this.seleccion.set(null);
  }

  protected agregar(): void {
    const minutos = this.siguiente();
    if (minutos === null) return;
    this.emitir(conRecordatorio(this.mensajeria(), minutos));
  }

  /** Flechas izquierda/derecha (o arriba/abajo) recorren los nodos. */
  protected mover(e: KeyboardEvent): void {
    const claves = ['ArrowRight', 'ArrowDown', 'ArrowLeft', 'ArrowUp'];
    if (!claves.includes(e.key)) return;
    const lista = e.currentTarget as HTMLElement;
    const botones = Array.from(lista.querySelectorAll<HTMLButtonElement>('button:not(:disabled)'));
    const i = botones.indexOf(document.activeElement as HTMLButtonElement);
    if (i < 0) return;
    e.preventDefault();
    const paso = e.key === 'ArrowRight' || e.key === 'ArrowDown' ? 1 : -1;
    botones[(i + paso + botones.length) % botones.length].focus();
  }

  private emitir(m: Mensajeria): void {
    if (!this.soloLectura()) this.mensajeriaChange.emit(m);
  }
}
