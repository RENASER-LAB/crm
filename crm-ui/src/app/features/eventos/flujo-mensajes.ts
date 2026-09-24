import { Component, computed, input, output, signal } from '@angular/core';
import {
  Mensajeria,
  PasoSecuencia,
  Plantillas,
  duracionLegible,
} from '../../core/eventos/gestion-eventos';
import { fechaLocal } from '../../shared/fechas';

/**
 * El flujo de mensajes de un evento, dibujado como en n8n: una fila de nodos conectados, en el
 * orden en que le llegan a la persona. Sirve para editar (el editor) y para mirar con números
 * (el tablero). Toda la lógica vive en funciones puras exportadas; el componente solo pinta.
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

/** Los datos del evento con los que se rellena la vista previa. */
export interface DatosVista {
  nombre: string;
  sede: string | null;
  primerDia: { fecha: string; inicio: string; fin: string } | null;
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
    { clave: 'evento', tipo: 'evento', icono: '🎉', titulo: 'El evento', cuando: '', orden: 0,
      editable: false, minutos: 0 },
    { clave: 'encuesta', tipo: 'encuesta', icono: '⭐', titulo: 'Encuesta',
      cuando: `${momentoLegible(m.encuestaPostMin)} después`, orden: Number.POSITIVE_INFINITY, editable: true,
      minutos: m.encuestaPostMin, plantilla: 'encuesta', desfase: m.encuestaPostMin },
  ];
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

/** «Jueves 24 de setiembre a las 17:00», como la confirmación que manda la agenda. */
export function fechaDeConfirmacion(dia: { fecha: string; inicio: string } | null): string {
  if (!dia) return 'la fecha del evento';
  const texto = new Intl.DateTimeFormat('es-PE', { weekday: 'long', day: 'numeric', month: 'long' })
    .format(fechaLocal(dia.fecha))
    .replace(',', '');
  return `${texto.charAt(0).toUpperCase()}${texto.slice(1)} a las ${dia.inicio.slice(0, 5)}`;
}

/** Sustituye {{1}}, {{2}}… por los valores, en orden. */
export function rellenar(cuerpo: string, valores: readonly string[]): string {
  return cuerpo.replace(/\{\{(\d+)\}\}/g, (hueco, n: string) => valores[Number(n) - 1] ?? hueco);
}

/** Lo que recibe «María» en ese paso, con los datos reales del evento. */
export function vistaPrevia(nodo: NodoFlujo, datos: DatosVista): VistaPrevia | null {
  if (!nodo.plantilla) return null;
  const evento = datos.nombre.trim() || 'tu evento';
  const valores: Record<keyof Plantillas, string[]> = {
    confirmacion: ['María', evento, fechaDeConfirmacion(datos.primerDia)],
    recordatorio: ['María', evento, tiempoRestante(nodo.minutos), datos.sede?.trim() || 'la sede del evento'],
    ubicacion: ['María', evento],
    qr: ['María', evento],
    encuesta: ['María', evento],
  };
  return {
    texto: rellenar(CUERPOS[nodo.plantilla], valores[nodo.plantilla]),
    botones: nodo.plantilla === 'confirmacion' ? ['Confirmo', 'No podré'] : nodo.plantilla === 'encuesta' ? ['Dar mi opinión'] : [],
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
  template: `
    <div class="lienzo" role="group" [attr.aria-label]="soloLectura() ? 'Flujo de mensajes' : 'Flujo de mensajes: elige un paso para verlo o cambiarlo'">
      <ol class="flujo" (keydown)="mover($event)">
        @for (n of nodos(); track n.clave) {
          @if (n.tipo === 'evento' && !soloLectura()) {
            <li class="mas-li">
              <button type="button" class="mas" (click)="agregar()" [disabled]="!siguiente()"
                      aria-label="Añadir un recordatorio antes del evento" title="Añadir recordatorio">+</button>
            </li>
          }
          <li [class.ancla]="n.tipo === 'evento'">
            <button type="button" class="nodo" [attr.data-tipo]="n.tipo"
                    [class.activo]="seleccion() === n.clave"
                    [attr.aria-expanded]="seleccion() === n.clave"
                    aria-controls="detalle-paso"
                    [attr.aria-label]="n.titulo + (cuandoDe(n) ? ', ' + cuandoDe(n) : '')"
                    (click)="elegir(n)">
              <span class="icono" aria-hidden="true">{{ n.icono }}</span>
              <span class="titulo">{{ n.titulo }}</span>
              <span class="cuando">{{ cuandoDe(n) }}</span>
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
      </ol>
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
            <p class="muted">{{ cuandoDe(n) || 'Añade la fecha en «Lo esencial».' }}</p>
          }
          @case ('ubicacion') {
            <p class="muted">Sale junto con el último recordatorio, con el punto del mapa si el evento lo tiene.</p>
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

        @if (previa(n); as v) {
          <div class="whatsapp" aria-label="Vista previa del mensaje">
            <div class="burbuja">
              @if (v.conImagen) { <div class="qr" aria-hidden="true">▦ QR de la entrada</div> }
              <p>{{ v.texto }}</p>
              <small class="pie">Responde BAJA para dejar de recibir estos mensajes.</small>
            </div>
            @for (b of v.botones; track b) { <div class="boton-wa">{{ b }}</div> }
          </div>
          <p class="nota muted">Así le llega a la persona (con «María» de ejemplo). El texto lo aprueba Meta; aquí se elige el momento.</p>
        }
      </section>
    }
  `,
  styles: `
    :host { display: block; }
    .lienzo {
      overflow-x: auto;
      padding: var(--e-5) var(--e-2);
      background-color: var(--c-50);
      background-image: radial-gradient(var(--c-200) 1px, transparent 1px);
      background-size: 16px 16px;
      border-radius: var(--r-md);
    }
    .flujo { list-style: none; margin: 0; padding: 0; display: flex; align-items: center; min-width: max-content; }
    .flujo > li { display: flex; align-items: center; }
    /* El conector: una línea entre nodos, con punta de flecha. */
    .flujo > li + li::before {
      content: '';
      width: 1.75rem;
      height: 2px;
      background: var(--c-300);
      margin-right: 6px;
      position: relative;
    }
    .flujo > li + li { position: relative; }
    .flujo > li + li::after {
      content: '';
      position: absolute;
      left: calc(1.75rem - 1px);
      top: 50%;
      border: 5px solid transparent;
      border-left-color: var(--c-300);
      transform: translateY(-50%);
    }
    .nodo {
      display: flex; flex-direction: column; align-items: flex-start; gap: 0.15rem;
      width: 9.5rem; min-height: 5.5rem; padding: var(--e-3);
      text-align: left; border-radius: var(--r-md);
      border: 1px solid var(--borde); background: var(--superficie);
      box-shadow: var(--sombra-1); font-weight: 400;
    }
    .nodo:hover:not(:disabled) { background: var(--superficie); border-color: var(--c-400); }
    .nodo:focus-visible, .mas:focus-visible, .chip-boton:focus-visible { outline: 2px solid var(--tinta); outline-offset: 2px; }
    .nodo.activo { border-color: var(--tinta); box-shadow: 0 0 0 1px var(--tinta), var(--sombra-2); }
    .nodo[data-tipo='registro'] { border-style: dashed; }
    .ancla .nodo { background: var(--tinta); color: var(--sobre-tinta); border-color: var(--tinta); }
    .ancla .nodo .cuando { color: color-mix(in srgb, var(--sobre-tinta) 70%, transparent); }
    .icono { font-size: 1.25rem; line-height: 1; }
    .titulo { font-weight: 600; font-size: 0.875rem; }
    .cuando { font-size: 0.8125rem; color: var(--texto-sec); }
    .chips { display: flex; flex-wrap: wrap; gap: 0.25rem; margin-top: 0.25rem; }
    .chip { font-size: 0.6875rem; padding: 0.05rem 0.4rem; border-radius: var(--r-full); background: var(--c-100); color: var(--c-600); }
    .chip.ok { background: var(--ok-fondo); color: var(--ok-texto); }
    .chip.mal { background: var(--mal-fondo); color: var(--mal-texto); }
    .mas {
      width: 2rem; height: 2rem; padding: 0; border-radius: var(--r-full);
      border: 1px dashed var(--c-400); background: var(--superficie); font-size: 1.1rem; line-height: 1;
    }

    .detalle {
      margin-top: var(--e-3); padding: var(--e-4);
      border: 1px solid var(--borde); border-radius: var(--r-md); background: var(--superficie);
      display: flex; flex-direction: column; gap: var(--e-3);
    }
    .detalle header { display: flex; justify-content: space-between; align-items: center; }
    .detalle h3 { margin: 0; font-size: 1rem; }
    .detalle p { margin: 0; }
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
      align-self: flex-start; max-width: 22rem; padding: var(--e-3);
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

    @media (max-width: 40rem) {
      .flujo { flex-direction: column; align-items: stretch; min-width: 0; }
      .flujo > li { flex-direction: column; align-items: stretch; }
      .flujo > li + li::before { width: 2px; height: 1.25rem; margin: 0 auto 6px; }
      .flujo > li + li::after { left: 50%; top: calc(1.25rem - 1px); border-left-color: transparent; border-top-color: var(--c-300); transform: translateX(-50%); }
      .nodo { width: 100%; min-height: 0; }
      .mas-li { align-items: center !important; }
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
  readonly mensajeriaChange = output<Mensajeria>();

  protected readonly momentos = MOMENTOS;
  protected readonly seleccion = signal<string | null>(null);
  protected readonly nodos = computed(() => nodosDeFlujo(this.mensajeria()));
  protected readonly nodoActivo = computed(() => this.nodos().find((n) => n.clave === this.seleccion()) ?? null);
  protected readonly siguiente = computed(() => siguienteRecordatorio(this.mensajeria()));

  protected cuandoDe(n: NodoFlujo): string {
    if (n.tipo !== 'evento') return n.cuando;
    const dia = this.datos().primerDia;
    return dia ? fechaDeConfirmacion(dia) : '';
  }

  protected contador(n: NodoFlujo, secuencia: readonly PasoSecuencia[]): PasoSecuencia | null {
    return contadorDe(n, secuencia, this.plantillas() ?? PLANTILLAS_POR_DEFECTO);
  }

  protected previa(n: NodoFlujo): VistaPrevia | null {
    return vistaPrevia(n, this.datos());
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
