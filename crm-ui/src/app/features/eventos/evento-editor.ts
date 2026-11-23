import { Component, computed, inject, signal } from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import {
  EventoActualizar,
  EventoDetalle,
  GestionEventos,
  InfoBot,
  Lugar,
  MENSAJERIA_POR_DEFECTO,
  Mensajeria,
  Plantillas,
  ROL_POR_DEFECTO,
  duracionLegible,
  errorLegible,
  slugDesde,
  slugValido,
} from '../../core/eventos/gestion-eventos';
import { formatoDia } from '../../shared/fechas';
import { enlaceEntradaPorWhatsApp } from '../../shared/whatsapp';
import { PlantillaWa, PlantillasApi } from '../../core/plantillas/plantillas-api';
import { SelectorGrupo } from '../campanas/selector-grupo';
import { BienvenidaEditor } from '../bienvenida/bienvenida-editor';
import { SelectorNumeros } from './selector-numeros';
import { DatosVista, FlujoMensajes, PLANTILLAS_POR_DEFECTO, datosDeVista } from './flujo-mensajes';
import { ZonaPeligro } from './zona-peligro';

/**
 * `/eventos/:id`: la ficha de un evento, en una sola página (el alta es `/eventos/nuevo`, `alta-evento.ts`).
 *
 * Un evento es lo que no cambia entre fechas: su nombre, de qué trata, quién lo dirige y sus mensajes
 * automáticos. Las fechas, el horario y el lugar los pone cada campaña (pestaña «Campañas»): aquí solo se ven.
 * Lo que tiene un valor de siempre (tope diario, cierre del registro, mensajes automáticos) se ve en llano en
 * una fila «valor · Cambiar» (specs/011, FR-013), sin «opciones avanzadas». El lugar por defecto de los
 * eventos antiguos se conserva tal cual, sin mostrarse: lo pone cada campaña.
 *
 * Todo se edita en borrador y se guarda con «Guardar». El `PUT` no lleva días: los que ya tenga
 * el evento quedan tal cual.
 */

export interface Borrador {
  nombre: string;
  slug: string;
  descripcion: string;
  publicado: boolean;
  /** Opcional: el evento atiende su enlace de WhatsApp. */
  inscripcionWhatsapp: boolean;
  lugar: Lugar;
  mensajeria: Mensajeria;
  /** La plantilla de WhatsApp de cada paso del flujo (nombres en Meta). */
  plantillas: Plantillas;
  /** Lo que el bot contesta a «¿dónde es?». */
  comoLlegar: string;
  /** Lo que el bot contesta a «¿a qué hora?». */
  horario: string;
  /** Quién dirige y su rol (V37). Vacío en un evento antiguo; el rol vacío = «Facilitador». */
  quienDirige?: string;
  quienDirigeRol?: string;
  /** Los `cuentaId` de los números de WhatsApp que lo atienden, en orden (spec 025). */
  numeros?: string[];
}

/** «hasta 3 h después de empezar», «30 min antes de empezar», «al empezar». */
export function textoCierre(minutos: number): string {
  if (minutos === 0) return 'al empezar';
  return minutos > 0 ? `${duracionLegible(minutos)} antes de empezar` : `hasta ${duracionLegible(minutos)} después de empezar`;
}

/** Lo que impide guardar, en el orden en que aparece en pantalla. */
export function validarBorrador(b: Borrador, esNuevo: boolean, exigeNumeros = false): string[] {
  const errores: string[] = [];
  if (!b.nombre.trim()) errores.push('El evento necesita un nombre.');
  if (esNuevo) {
    if (!slugValido(b.slug)) {
      errores.push('La dirección del registro solo admite minúsculas, números y guiones.');
    }
  }
  if (b.lugar.mapsUrl && !/^https?:\/\//.test(b.lugar.mapsUrl)) {
    errores.push('El enlace de Google Maps del lugar por defecto tiene que empezar por https://');
  }
  if ((b.lugar.lat === null) !== (b.lugar.lng === null)) {
    errores.push('Latitud y longitud van juntas: las dos o ninguna.');
  }
  if (b.mensajeria.topeMensajesDia < 1) errores.push('El tope diario tiene que ser al menos 1.');
  if (exigeNumeros && !(b.numeros ?? []).length) errores.push('Elige al menos un número de WhatsApp que atienda el evento.');
  return errores;
}

/** Los dos textos del bot → `info[]`: una entrada por texto no vacío. */
export function infoDesdeTextos(comoLlegar: string, horario: string): InfoBot[] {
  const info: InfoBot[] = [];
  if (comoLlegar.trim()) info.push({ tipo: 'UBICACION', texto: comoLlegar.trim() });
  if (horario.trim()) info.push({ tipo: 'HORARIO', texto: horario.trim() });
  return info;
}

/** `info[]` → los dos textos. Varias entradas del mismo tipo se juntan, una por línea. */
export function textosDesdeInfo(info: readonly InfoBot[]): { comoLlegar: string; horario: string } {
  const de = (tipo: InfoBot['tipo']) => info.filter((i) => i.tipo === tipo).map((i) => i.texto.trim()).join('\n');
  return { comoLlegar: de('UBICACION'), horario: de('HORARIO') };
}

function borradorVacio(): Borrador {
  return {
    nombre: '',
    slug: '',
    descripcion: '',
    publicado: false,
    inscripcionWhatsapp: false,
    lugar: { sede: '', direccion: '', mapsUrl: '', lat: null, lng: null },
    mensajeria: { ...MENSAJERIA_POR_DEFECTO, recordatoriosMin: [...MENSAJERIA_POR_DEFECTO.recordatoriosMin] },
    plantillas: { ...PLANTILLAS_POR_DEFECTO },
    comoLlegar: '',
    horario: '',
    quienDirige: '',
    quienDirigeRol: '',
    numeros: [],
  };
}

function borradorDe(d: EventoDetalle): Borrador {
  const { origen: _origen, ...mensajeria } = d.mensajeria;
  return {
    nombre: d.nombre,
    slug: d.slug,
    descripcion: d.descripcion ?? '',
    publicado: d.publicado,
    inscripcionWhatsapp: d.inscripcionWhatsapp ?? false,
    lugar: {
      sede: d.lugar.sede ?? '',
      direccion: d.lugar.direccion ?? '',
      mapsUrl: d.lugar.mapsUrl ?? '',
      lat: d.lugar.lat,
      lng: d.lugar.lng,
    },
    mensajeria: { ...mensajeria, recordatoriosMin: [...mensajeria.recordatoriosMin] },
    plantillas: { ...PLANTILLAS_POR_DEFECTO, ...d.plantillas },
    ...textosDesdeInfo(d.info),
    quienDirige: d.quienDirige ?? '',
    quienDirigeRol: d.quienDirigeRol ?? '',
    numeros: (d.numeros ?? []).map((n) => n.cuentaId),
  };
}

/**
 * Las plantillas solo viajan si cambiaron: el backend exige que cada una esté APROBADA, y una de
 * antes que el catálogo no conozca bloquearía cualquier otro cambio del evento.
 */
export function plantillasSiCambiaron(actual: Plantillas, antes: Plantillas): Plantillas | undefined {
  const claves = Object.keys(PLANTILLAS_POR_DEFECTO) as (keyof Plantillas)[];
  return claves.some((k) => actual[k] !== antes[k]) ? { ...actual } : undefined;
}

/** Los textos vacíos viajan como null: el backend distingue «no dicho» de «dicho vacío». */
function nulo(texto: string | null): string | null {
  const t = texto?.trim() ?? '';
  return t ? t : null;
}

@Component({
  selector: 'app-evento-editor',
  imports: [RouterLink, FlujoMensajes, SelectorGrupo, BienvenidaEditor, SelectorNumeros, ZonaPeligro],
  template: `
    @if (cargando()) {
      <p class="card vacio">Cargando el evento…</p>
    } @else if (errorCarga()) {
      <p class="card vacio error">{{ errorCarga() }} <a routerLink="/eventos">Volver a eventos</a></p>
    } @else {
      <header class="barra">
        <a class="volver" routerLink="/eventos" aria-label="Volver a eventos">‹</a>
        <input class="nombre" [value]="borrador().nombre" (input)="nombrar(valor($event))"
               placeholder="Nombre del evento" aria-label="Nombre del evento" />
        <label class="interruptor">
          <input type="checkbox" role="switch" [checked]="borrador().publicado"
                 (change)="cambiar('publicado', marcado($event))" />
          <span>{{ borrador().publicado ? 'Publicado · aparece en el registro' : 'Borrador · no aparece en el registro' }}</span>
        </label>
        <button type="button" class="primary" (click)="guardar()" [disabled]="!hayCambios() || guardando() || detalle()?.archivado">
          {{ guardando() ? 'Guardando…' : esNuevo() ? 'Crear evento' : 'Guardar' }}
        </button>
      </header>

      <!-- Las mismas pestañas que en /campanas y /tablero. Antes eran dos enlaces grises junto al
           botón Guardar y la gente no encontraba dónde se crean las campañas. -->
      @if (detalle(); as d) {
        <nav class="pestanas" aria-label="Secciones del evento">
          <a class="activa" aria-current="page">Evento</a>
          <a [routerLink]="['/eventos', d.id, 'campanas']">Campañas</a>
          <a [routerLink]="['/eventos', d.id, 'tablero']">Tablero</a>
          <a [routerLink]="['/eventos', d.id, 'invitar']">Invitar</a>
        </nav>
      } @else {
        <p class="nota-pestanas">Cuando pulses <strong>Crear evento</strong> aparecerán aquí las pestañas
          <strong>Campañas</strong> (donde se suben las landings) y <strong>Tablero</strong>.</p>
      }

      @if (detalle()?.archivado) {
        <p class="aviso-archivado" role="status">Está archivado: restáuralo para editarlo (más abajo, en «Peligro»).</p>
      }

      <div class="aviso" aria-live="polite">
        @if (aviso(); as a) { <p [class.error]="a.malo">{{ a.texto }}</p> }
      </div>
      @if (errores().length) {
        <ul class="errores error" role="alert">
          @for (e of errores(); track e) { <li>{{ e }}</li> }
        </ul>
      }

      <!-- ============================== Lo esencial -->
      <section class="card seccion" aria-labelledby="t-esencial">
        <h2 id="t-esencial">Lo esencial</h2>
        <div class="fila">
          <label class="campo">
            <span class="etiqueta">Quién lo dirige</span>
            <input [value]="borrador().quienDirige ?? ''" (input)="cambiarQuien('quienDirige', valor($event))" maxlength="120"
                   placeholder="Ej.: Ana Torres" />
            <small class="muted">Sale en la landing y en el flyer de todas sus campañas.</small>
          </label>
          <label class="campo">
            <span class="etiqueta">Su rol</span>
            <input [value]="borrador().quienDirigeRol ?? ''" (input)="cambiarQuien('quienDirigeRol', valor($event))" maxlength="80"
                   [placeholder]="rolPorDefecto" />
            <small class="muted">Vacío = {{ rolPorDefecto }}.</small>
          </label>
        </div>
        <label class="campo">
          <span class="etiqueta">De qué trata <span class="muted opcional">(opcional)</span></span>
          <textarea rows="2" [value]="borrador().descripcion" (input)="cambiar('descripcion', valor($event))"
                    placeholder="Ej.: Taller de liderazgo para emprendedores"></textarea>
          <small class="muted">En pocas líneas. La leen el bot y la IA para entender el evento; no se manda tal cual a nadie.</small>
        </label>

        <!-- Las fechas, el horario y la sede viven en cada campaña: aquí solo se ven. -->
        <div class="fechas-campanas">
          <span class="icono-nota" aria-hidden="true">📅</span>
          <div class="cuerpo-nota">
            <p><strong>Las fechas, horarios y sedes se definen en cada campaña.</strong>
              Así cada campaña puede tener su día, su hora y su sede, y los recordatorios de WhatsApp los mencionan.</p>
            @if (diasDelEvento().length) {
              <ul class="dias-resumen" aria-label="Fechas que ya tiene el evento">
                @for (d of diasDelEvento(); track d.id) {
                  <li>
                    <span class="num">{{ dia(d.fecha) }} · {{ d.inicio }}–{{ d.fin }}</span>
                    @if (d.sede) { <span class="muted">· {{ d.sede }}</span> }
                    @if (d.inscritos > 0) { <span class="muted num">· {{ d.inscritos }} inscritos</span> }
                  </li>
                }
              </ul>
            }
            @if (detalle(); as d) {
              <a class="boton-enlace" [routerLink]="['/eventos', d.id, 'campanas']">Ir a Campañas ›</a>
            } @else {
              <p class="muted">Primero crea el evento con su nombre; después, en la pestaña <strong>Campañas</strong>,
                le pones fechas y sede a cada campaña.</p>
            }
          </div>
        </div>
      </section>

      <!-- ============================== Números de WhatsApp (spec 025) -->
      <section class="card seccion" aria-labelledby="t-numeros">
        <h2 id="t-numeros">Números de WhatsApp</h2>
        <p class="muted ayuda">La gente se inscribe por estos números: la landing, el flyer y el botón de Instagram llevan a ellos.</p>
        <app-selector-numeros [seleccion]="borrador().numeros ?? []" (seleccionChange)="cambiarNumeros($event)"
                              [predeterminar]="esNuevo()" (disponibles)="hayNumeros.set($event)" />
      </section>

      <!-- ============================== Bot -->
      <section class="card seccion" aria-labelledby="t-bot">
        <h2 id="t-bot">Lo que el bot sabe</h2>
        <p class="muted ayuda">El bot usa estos textos cuando le preguntan «¿dónde es?» y «¿a qué hora?».</p>
        <label class="campo">
          <span class="etiqueta">Cómo llegar</span>
          <textarea rows="3" [value]="borrador().comoLlegar" (input)="cambiarTexto('comoLlegar', valor($event))"
                    placeholder="Ej.: Entrada por la puerta lateral; hay estacionamiento al frente."></textarea>
        </label>
        <label class="campo">
          <span class="etiqueta">Horario y recomendaciones</span>
          <textarea rows="3" [value]="borrador().horario" (input)="cambiarTexto('horario', valor($event))"
                    placeholder="Ej.: Las puertas abren 30 minutos antes."></textarea>
        </label>
      </section>

      <!-- ============================== Grupo de WhatsApp (spec 013) -->
      @if (detalle(); as d) {
        <section class="card seccion" aria-labelledby="t-grupo">
          <h2 id="t-grupo">Grupo de WhatsApp</h2>
          <p class="muted ayuda">El que el bot da por defecto a quien llega por este evento. Cada campaña puede tener el suyo, y manda sobre este.</p>
          <app-selector-grupo tipo="evento" [id]="d.id" />
        </section>
      }

      <!-- ============================== Al confirmarse (spec 019) -->
      @if (detalle(); as d) {
        <section class="card seccion" aria-labelledby="t-bienvenida">
          <h2 id="t-bienvenida">Al confirmarse</h2>
          <app-bienvenida-editor dueno="evento" [id]="d.id" />
        </section>
      }

      <!-- ============================== Compartir -->
      @if (detalle(); as d) {
        <section class="card seccion" aria-labelledby="t-compartir">
          <h2 id="t-compartir">Compartir</h2>
          <div class="copiar">
            <input readonly [value]="enlaceAbsoluto(d)" aria-label="Enlace de registro" />
            <button type="button" (click)="copiar(enlaceAbsoluto(d))">Copiar enlace</button>
          </div>
          <label class="interruptor">
            <input type="checkbox" role="switch" [checked]="borrador().inscripcionWhatsapp"
                   (change)="cambiar('inscripcionWhatsapp', marcado($event))" />
            <span>Inscripción por WhatsApp (opcional)</span>
          </label>
          @if (d.inscripcionWhatsapp) {
            <div class="copiar">
              <input readonly [value]="enlaceWhatsApp(d)" aria-label="Enlace para sacar la entrada por WhatsApp" />
              <button type="button" (click)="copiar(enlaceWhatsApp(d))">Copiar enlace de WhatsApp</button>
            </div>
            <p class="muted nota">Para el grupo de WhatsApp: quien lo pulsa le escribe al bot. El bot le pide su
              nombre, le muestra el evento con sus fechas y la autorización, y la persona se inscribe tocando un botón
              «Acepto»; después toca «Entrada» y recibe su QR. No borren lo que va entre paréntesis: así sabe el bot de
              qué evento es.</p>
          } @else {
            <p class="muted nota">Apagada: el bot no atiende el enlace de este evento. Actívala y guarda
              para ver el enlace de WhatsApp.</p>
          }
        </section>
      }

      <!-- ============================== Lo de siempre (FR-013: valor · Cambiar, sin opciones avanzadas) -->
      <section class="card seccion" aria-labelledby="t-siempre">
        <h2 id="t-siempre">Lo de siempre</h2>
        <p class="muted ayuda">Valores que casi nunca cambian. Toca «Cambiar» solo si este evento es distinto.</p>
        <ul class="filas">
          <li class="fila-valor">
            <span class="que">Tope diario</span>
            <span class="valor">{{ borrador().mensajeria.topeMensajesDia }} mensajes por persona</span>
            <button type="button" class="cambiar" (click)="alternar('tope')" [attr.aria-expanded]="abierto('tope')">Cambiar</button>
            @if (abierto('tope')) {
              <label class="campo editor">
                <span class="sr-only">Máximo de mensajes por día</span>
                <input type="number" min="1" max="20" [value]="borrador().mensajeria.topeMensajesDia"
                       (input)="cambiarNumero('topeMensajesDia', valor($event))" />
                <small class="muted">Cuántos mensajes automáticos puede recibir una persona en un día, como máximo.</small>
              </label>
            }
          </li>
          <li class="fila-valor">
            <span class="que">Recordar a quien no confirmó</span>
            <span class="valor">{{ (borrador().mensajeria.recordarSinConfirmar ?? false) ? 'Sí' : 'No' }}</span>
            <label class="interruptor">
              <span class="sr-only">Recordar a quien no confirmó</span>
              <input type="checkbox" role="switch" [checked]="borrador().mensajeria.recordarSinConfirmar ?? false"
                     (change)="cambiarRecordarSinConfirmar(marcado($event))" />
            </label>
            <small class="muted ayuda-fila">Quien tiene entrada recibe recordatorios, ubicación y encuesta aunque no haya
              tocado «Confirmo». Nunca lo que ya pasó. Son más mensajes: si la gente los reporta, WhatsApp puede limitar
              el número. Quien todavía debe el pago no recibe nada.</small>
          </li>
          <li class="fila-valor">
            <span class="que">Cierre del registro</span>
            <span class="valor">{{ cierre() }}</span>
            <button type="button" class="cambiar" (click)="alternar('cierre')" [attr.aria-expanded]="abierto('cierre')">Cambiar</button>
            @if (abierto('cierre')) {
              <label class="campo editor">
                <span class="sr-only">Cierre del registro, en minutos antes del inicio</span>
                <input type="number" [value]="borrador().mensajeria.cierreRegistroMin"
                       (input)="cambiarNumero('cierreRegistroMin', valor($event))" />
                <small class="muted">Minutos antes de empezar en que se deja de inscribir. Negativo = sigue abierto después de empezar.</small>
              </label>
            }
          </li>
          <li class="fila-valor">
            <span class="que">Mensajes automáticos</span>
            <span class="valor">{{ mensajesDeSiempre() ? 'los de siempre' : 'cambiados para este evento' }}</span>
            <button type="button" class="cambiar" (click)="verFlujo.set(!verFlujo())" [attr.aria-expanded]="verFlujo()"
                    aria-label="Cambiar los mensajes automáticos">
              {{ verFlujo() ? 'Ocultar' : 'Cambiar' }}</button>
          </li>
        </ul>
      </section>

      <!-- ============================== Flujo (se abre con «Mensajes automáticos · Cambiar») -->
      @if (verFlujo()) {
      <section class="card seccion" aria-labelledby="t-flujo">
        <h2 id="t-flujo">Flujo de mensajes</h2>
        <p class="muted ayuda">Lo que recibe cada persona por WhatsApp, en orden. Toca un paso para verlo, cambiar cuándo sale
          o elegir su plantilla.</p>
        <app-flujo-mensajes [mensajeria]="borrador().mensajeria" [datos]="vista()"
                            [plantillas]="borrador().plantillas" [catalogo]="catalogo()"
                            (mensajeriaChange)="cambiarMensajeria($event)"
                            (plantillasChange)="cambiarPlantillas($event)" />
        @if (detalle()) {
          <p class="muted nota">Los cambios valen para quien se inscriba después; lo ya programado no se mueve.</p>
        }
      </section>
      }

      @if (detalle(); as d) {
        <app-zona-peligro [evento]="d" (cambio)="alCambiarElEstado($event)" (eliminado)="alEliminar()" />
      }

    }
  `,
  styles: `
    :host { display: block; max-width: 56rem; }
    /* Los ejemplos no pueden parecer datos cargados: un campo vacío con un ejemplo realista se
       leía como ya lleno, y nadie escribía la dirección. */
    input::placeholder, textarea::placeholder { font-style: italic; color: var(--texto-ter); opacity: 1; }
    .barra {
      position: sticky; top: 0; z-index: var(--z-nav);
      display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-3);
      padding: var(--e-3) 0; margin-bottom: var(--e-3);
      background: var(--bg); border-bottom: 1px solid var(--borde);
    }
    .volver { color: var(--texto-sec); text-decoration: none; font-size: 1.5rem; line-height: 1; }
    .nombre {
      flex: 1 1 16rem; min-width: 0; font-size: 1.5rem; font-weight: 650;
      border-color: transparent; background: transparent; padding: var(--e-1) var(--e-2);
    }
    .nombre:hover, .nombre:focus { border-color: var(--c-300); background: var(--superficie); }
    .interruptor { display: inline-flex; align-items: center; gap: var(--e-2); font-size: 0.875rem; }
    .interruptor input { width: 1.1rem; height: 1.1rem; accent-color: var(--tinta); }
    .pestanas { display: flex; gap: var(--e-1); margin: 0 0 var(--e-4); border-bottom: 1px solid var(--borde); overflow-x: auto; }
    .pestanas a { display: inline-flex; align-items: center; min-height: 2.75rem; padding: var(--e-2) var(--e-3); color: var(--texto-sec); text-decoration: none; border-bottom: 2px solid transparent; white-space: nowrap; }
    .pestanas a:hover { color: var(--texto); }
    .pestanas a.activa { color: var(--texto); border-bottom-color: var(--tinta); font-weight: 600; }
    .nota-pestanas { margin: 0 0 var(--e-4); font-size: 0.875rem; color: var(--texto-sec); }
    .aviso p { margin: 0 0 var(--e-3); font-size: 0.875rem; }
    .aviso-archivado { margin: 0 0 var(--e-3); padding: var(--e-3) var(--e-4); border-radius: var(--r-sm);
                       background: var(--superficie-2); font-size: 0.875rem; }
    .errores { margin: 0 0 var(--e-3); padding-left: var(--e-5); font-size: 0.875rem; }

    .seccion { padding: var(--e-5); margin-bottom: var(--e-4); display: flex; flex-direction: column; gap: var(--e-4); overflow: visible; }
    h2 { margin: 0; font-size: 1.05rem; }
    .ayuda { margin: calc(-1 * var(--e-2)) 0 0; font-size: 0.875rem; }
    .nota { margin: 0; font-size: 0.875rem; }
    .campo { display: flex; flex-direction: column; gap: var(--e-1); }
    /* El reparto de ancho solo dentro de una fila: en la columna de la sección, esos 12rem se
       volvían alto mínimo y dejaban huecos en blanco debajo de cada campo. */
    .fila > .campo { flex: 1 1 12rem; }
    .fila > .campo.ancho { flex: 2 1 18rem; }
    .fila { display: flex; flex-wrap: wrap; gap: var(--e-4); }
    textarea { font: inherit; padding: 0.45rem 0.7rem; border: 1px solid var(--c-300); border-radius: var(--r-sm); resize: vertical; }

    .opcional { font-weight: 400; }
    .fechas-campanas {
      display: flex; gap: var(--e-3); align-items: flex-start;
      padding: var(--e-3) var(--e-4); border-radius: var(--r-sm); background: var(--superficie-2);
    }
    .icono-nota { font-size: 1.1rem; line-height: 1.4; }
    .cuerpo-nota { display: flex; flex-direction: column; align-items: flex-start; gap: var(--e-2); min-width: 0; font-size: 0.875rem; }
    .cuerpo-nota p { margin: 0; max-width: 65ch; }
    .dias-resumen { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: 0.15rem; }
    .num { font-variant-numeric: tabular-nums; }
    .lugar-defecto { border: 1px solid var(--borde); border-radius: var(--r-sm); margin: 0; padding: var(--e-3) var(--e-4) var(--e-4);
                     display: flex; flex-direction: column; gap: var(--e-3); min-width: 0; }
    .lugar-defecto legend { font-weight: 600; font-size: 0.875rem; padding: 0 var(--e-1); }
    button.enlace { border: none; background: none; padding: var(--e-1); color: var(--texto-sec); text-decoration: underline; font-weight: 400; }
    button.enlace.peligro { color: var(--peligro); }

    .copiar { display: flex; gap: var(--e-2); flex-wrap: wrap; }
    .copiar input { flex: 1 1 18rem; color: var(--texto-sec); }
    code { font-family: var(--mono); font-size: 0.875rem; }

    .filas { list-style: none; margin: 0; padding: 0; border: 1px solid var(--borde); border-radius: var(--r-md); }
    .fila-valor { display: grid; grid-template-columns: minmax(8rem, 12rem) minmax(0, 1fr) auto; align-items: center;
                  gap: var(--e-1) var(--e-3); min-height: 3rem; padding: var(--e-2) var(--e-3); }
    .fila-valor + .fila-valor { border-top: 1px solid var(--borde); }
    .fila-valor .que { color: var(--texto-sec); font-size: var(--fs-sm); }
    .fila-valor .valor { font-weight: 550; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    .fila-valor .editor { grid-column: 1 / -1; }
    .fila-valor .ayuda-fila { grid-column: 1 / -1; font-size: var(--fs-sm); }
    .cambiar { min-height: 2.5rem; padding: 0.35rem 0.9rem; background: transparent; color: var(--acento-texto);
               border-color: transparent; font-weight: 600; }
    .sr-only { position: absolute; width: 1px; height: 1px; overflow: hidden; clip: rect(0 0 0 0); white-space: nowrap; }
    @media (hover: hover) and (pointer: fine) { .cambiar:hover { background: var(--acento-suave); } }

    @media (max-width: 40rem) {
      .seccion { padding: var(--e-4); }
      .nombre { font-size: 1.2rem; }
    }
  `,
})
export class EventoEditor {
  private readonly gestion = inject(GestionEventos);
  private readonly plantillasApi = inject(PlantillasApi);
  private readonly router = inject(Router);

  private readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id');
  protected readonly esNuevo = signal(!this.id || this.id === 'nuevo');

  protected readonly detalle = signal<EventoDetalle | null>(null);
  protected readonly borrador = signal<Borrador>(borradorVacio());
  /** Lo último guardado: sin diferencias, «Guardar» no se activa. */
  private readonly guardado = signal<Borrador>(borradorVacio());
  protected readonly cargando = signal(!this.esNuevo());
  protected readonly errorCarga = signal<string | null>(null);
  protected readonly guardando = signal(false);
  protected readonly errores = signal<string[]>([]);
  protected readonly aviso = signal<{ texto: string; malo: boolean } | null>(null);
  /** Las plantillas de WhatsApp para elegir en el flujo. `null` mientras llegan. */
  protected readonly catalogo = signal<PlantillaWa[] | null>(null);
  protected readonly rolPorDefecto = ROL_POR_DEFECTO;
  /** Cuántos números de WhatsApp hay para elegir: sin ninguno cargado no se exige elegir. */
  protected readonly hayNumeros = signal(0);
  /** El flujo de mensajes se abre con «Mensajes automáticos · Cambiar». */
  protected readonly verFlujo = signal(false);
  protected readonly abiertos = signal<ReadonlySet<string>>(new Set());
  protected readonly cierre = computed(() => textoCierre(this.borrador().mensajeria.cierreRegistroMin));
  /** La secuencia y las plantillas son las de siempre (nadie las cambió para este evento). */
  protected readonly mensajesDeSiempre = computed(() => {
    const b = this.borrador();
    const m = b.mensajeria;
    const d = MENSAJERIA_POR_DEFECTO;
    return m.qrMin === d.qrMin && m.encuestaPostMin === d.encuestaPostMin
      && m.recordatoriosMin.join() === d.recordatoriosMin.join()
      && (Object.keys(PLANTILLAS_POR_DEFECTO) as (keyof Plantillas)[]).every((k) => b.plantillas[k] === PLANTILLAS_POR_DEFECTO[k]);
  });

  /** Mientras no se toque a mano, el slug sigue al nombre. */
  private slugTocado = false;

  protected readonly hayCambios = computed(() => JSON.stringify(this.borrador()) !== JSON.stringify(this.guardado()));

  /** Los días que ya tiene el evento (los crean sus campañas), en orden. Solo se muestran. */
  protected readonly diasDelEvento = computed(() =>
    [...(this.detalle()?.dias ?? [])].sort((x, y) => x.fecha.localeCompare(y.fecha) || x.inicio.localeCompare(y.inicio)),
  );

  /** Lo que la vista previa del flujo necesita para parecerse al mensaje real. */
  protected readonly vista = computed<DatosVista>(() => {
    const b = this.borrador();
    return datosDeVista(b.nombre, b.lugar, this.detalle()?.dias ?? []);
  });

  constructor() {
    if (!this.esNuevo() && this.id) void this.cargar(this.id);
    void this.cargarCatalogo();
  }

  // ------------------------------------------------------------------ campos

  protected valor(e: Event): string {
    return (e.target as HTMLInputElement).value;
  }

  protected marcado(e: Event): boolean {
    return (e.target as HTMLInputElement).checked;
  }

  protected nombrar(nombre: string): void {
    this.borrador.update((b) => ({
      ...b,
      nombre,
      slug: this.esNuevo() && !this.slugTocado ? slugDesde(nombre) : b.slug,
    }));
  }

  protected editarSlug(slug: string): void {
    this.slugTocado = true;
    this.borrador.update((b) => ({ ...b, slug: slug.toLowerCase() }));
  }

  protected cambiar<K extends 'descripcion' | 'publicado' | 'inscripcionWhatsapp'>(campo: K, valor: Borrador[K]): void {
    this.borrador.update((b) => ({ ...b, [campo]: valor }));
  }

  protected cambiarTexto(campo: 'comoLlegar' | 'horario', valor: string): void {
    this.borrador.update((b) => ({ ...b, [campo]: valor }));
  }

  protected cambiarLugar(campo: 'sede' | 'direccion' | 'mapsUrl', valor: string): void {
    this.borrador.update((b) => ({ ...b, lugar: { ...b.lugar, [campo]: valor } }));
  }

  protected cambiarCoordenada(campo: 'lat' | 'lng', valor: string): void {
    const n = valor === '' ? null : Number(valor);
    this.borrador.update((b) => ({
      ...b,
      lugar: { ...b.lugar, [campo]: n === null || Number.isNaN(n) ? null : n },
    }));
  }

  protected cambiarMensajeria(m: Mensajeria): void {
    this.borrador.update((b) => ({ ...b, mensajeria: m }));
  }

  protected cambiarPlantillas(p: Plantillas): void {
    this.borrador.update((b) => ({ ...b, plantillas: p }));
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

  protected cambiarQuien(campo: 'quienDirige' | 'quienDirigeRol', valor: string): void {
    this.borrador.update((b) => ({ ...b, [campo]: valor }));
  }

  protected cambiarNumeros(numeros: string[]): void {
    this.borrador.update((b) => ({ ...b, numeros }));
  }

  protected cambiarRecordarSinConfirmar(encendido: boolean): void {
    this.borrador.update((b) => ({ ...b, mensajeria: { ...b.mensajeria, recordarSinConfirmar: encendido } }));
  }

  protected cambiarNumero(campo: 'topeMensajesDia' | 'cierreRegistroMin', valor: string): void {
    const n = Math.round(Number(valor));
    this.borrador.update((b) => ({ ...b, mensajeria: { ...b.mensajeria, [campo]: Number.isFinite(n) ? n : 0 } }));
  }

  protected origenLegible(origen: string): string {
    return origen === 'CRM'
      ? 'editada en el CRM'
      : origen === 'VAULT'
        ? 'leída de la nota del vault (al guardar pasa a editarse aquí)'
        : 'valores por defecto';
  }

  // ------------------------------------------------------------------ días

  protected dia(fecha: string): string {
    return formatoDia(fecha);
  }

  // ------------------------------------------------------------------ compartir

  protected enlaceWhatsApp(d: EventoDetalle): string {
    return enlaceEntradaPorWhatsApp(d.slug);
  }

  protected enlaceAbsoluto(d: EventoDetalle): string {
    return `${location.origin}${d.enlaceRegistro}`;
  }

  protected async copiar(texto: string): Promise<void> {
    try {
      await navigator.clipboard.writeText(texto);
      this.avisar('Copiado.', false);
    } catch {
      this.avisar('No se pudo copiar: selecciónalo y cópialo a mano.', true);
    }
  }

  // ------------------------------------------------------------------ guardar

  protected async guardar(): Promise<void> {
    const b = this.borrador();
    const errores = validarBorrador(b, this.esNuevo(), this.hayNumeros() > 0);
    this.errores.set(errores);
    if (errores.length > 0) return;

    const cuerpo: EventoActualizar = {
      nombre: b.nombre.trim(),
      descripcion: nulo(b.descripcion),
      publicado: b.publicado,
      inscripcionWhatsapp: b.inscripcionWhatsapp,
      lugar: {
        sede: nulo(b.lugar.sede),
        direccion: nulo(b.lugar.direccion),
        mapsUrl: nulo(b.lugar.mapsUrl),
        lat: b.lugar.lat,
        lng: b.lugar.lng,
      },
      mensajeria: b.mensajeria,
      info: infoDesdeTextos(b.comoLlegar, b.horario),
      // Siempre van (vacío = sin dato o el rol de siempre); el backend solo audita si cambian.
      quienDirige: (b.quienDirige ?? '').trim(),
      quienDirigeRol: (b.quienDirigeRol ?? '').trim(),
    };
    const plantillas = plantillasSiCambiaron(b.plantillas, this.guardado().plantillas);
    if (plantillas) cuerpo.plantillas = plantillas;
    // Ausente = sin cambios: solo viajan si el evento es nuevo o si se cambió la selección.
    const numeros = b.numeros ?? [];
    if (numeros.length && (this.esNuevo() || numeros.join() !== (this.guardado().numeros ?? []).join())) cuerpo.numeros = numeros;

    this.guardando.set(true);
    try {
      const d = this.detalle();
      if (d) {
        this.aplicar(await this.gestion.actualizar(d.id, cuerpo));
        this.avisar('Cambios guardados.', false);
      } else {
        const { plantillas: elegidas, ...sinPlantillas } = cuerpo;
        let creado = await this.gestion.crear({ ...sinPlantillas, slug: b.slug, dias: [] });
        // El POST no lleva plantillas (el contrato las acepta en el PUT): si se eligieron, van después.
        if (elegidas) creado = await this.gestion.actualizar(creado.id, { ...sinPlantillas, plantillas: elegidas });
        this.aplicar(creado);
        await this.router.navigate(['/eventos', creado.id], { replaceUrl: true });
      }
    } catch (e) {
      this.avisar(errorLegible(e, 'No se pudo guardar el evento.'), true);
    } finally {
      this.guardando.set(false);
    }
  }

  // ------------------------------------------------------------------ archivar y eliminar (spec 030)

  protected alCambiarElEstado(d: EventoDetalle): void {
    this.aplicar(d);
    this.avisar(d.archivado ? 'Evento archivado. Se puede restaurar desde «Peligro».' : 'Evento restaurado.', false);
  }

  protected async alEliminar(): Promise<void> {
    await this.router.navigate(['/eventos'], { replaceUrl: true });
  }

  // ------------------------------------------------------------------ interno

  private async cargar(id: string): Promise<void> {
    try {
      this.aplicar(await this.gestion.detalle(id));
    } catch (e) {
      this.errorCarga.set(errorLegible(e, 'No se pudo cargar el evento.'));
    } finally {
      this.cargando.set(false);
    }
  }

  /** Si falla, el selector muestra solo la plantilla actual: el resto del editor sigue igual. */
  private async cargarCatalogo(): Promise<void> {
    try {
      this.catalogo.set(await this.plantillasApi.listar());
    } catch {
      this.catalogo.set([]);
    }
  }

  private aplicar(d: EventoDetalle): void {
    const b = borradorDe(d);
    this.detalle.set(d);
    this.borrador.set(b);
    this.guardado.set(b);
    this.esNuevo.set(false);
    this.errores.set([]);
  }

  private avisar(texto: string, malo: boolean): void {
    this.aviso.set({ texto, malo });
  }
}
