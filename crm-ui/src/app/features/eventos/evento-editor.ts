import { Component, computed, inject, signal } from '@angular/core';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import {
  DiaDetalle,
  DiaGuardar,
  EventoActualizar,
  EventoDetalle,
  GestionEventos,
  InfoBot,
  Lugar,
  MENSAJERIA_POR_DEFECTO,
  Mensajeria,
  TipoInfo,
  duracionLegible,
  errorLegible,
  slugDesde,
  slugValido,
} from '../../core/eventos/gestion-eventos';
import { formatoDia } from '../../shared/fechas';

/**
 * `/eventos/nuevo` y `/eventos/:id`: crear y editar un evento en un solo sitio.
 *
 * Los días de un evento que ya existe se guardan al momento, cada uno por su lado: cambiar el
 * horario de un día con inscritos obligaría a reprogramar sus envíos y a reemitir entradas cuyo
 * QR caduca con el `fin` del día, así que el backend lo rechaza y aquí ni se ofrece. Todo lo
 * demás se edita en borrador y se guarda junto con «Guardar cambios».
 */

type Seccion = 'general' | 'lugar' | 'fechas' | 'mensajes' | 'bot' | 'registro';

interface Borrador {
  nombre: string;
  slug: string;
  descripcion: string;
  publicado: boolean;
  lugar: Lugar;
  mensajeria: Mensajeria;
  info: InfoBot[];
  /** Solo al crear: en un evento existente los días viven en `detalle`. */
  dias: DiaGuardar[];
}

interface Paso {
  titulo: string;
  cuando: string;
  offset: number;
}

const SECCIONES: readonly { id: Seccion; titulo: string }[] = [
  { id: 'general', titulo: 'General' },
  { id: 'lugar', titulo: 'Lugar' },
  { id: 'fechas', titulo: 'Fechas' },
  { id: 'mensajes', titulo: 'Mensajes' },
  { id: 'bot', titulo: 'Bot' },
  { id: 'registro', titulo: 'Registro' },
];

const TIPOS_INFO: readonly { tipo: TipoInfo; titulo: string; ayuda: string }[] = [
  {
    tipo: 'UBICACION',
    titulo: 'Cómo llegar',
    ayuda: 'Referencias, estacionamiento, por qué puerta se entra.',
  },
  {
    tipo: 'HORARIO',
    titulo: 'Horario y qué llevar',
    ayuda: 'A qué hora abren puertas, cuánto dura, qué traer.',
  },
];

const HORA = /^([01]\d|2[0-3]):[0-5]\d$/;
const FECHA = /^\d{4}-\d{2}-\d{2}$/;

/** Un día con gente inscrita no se toca: sus envíos y sus entradas dependen de su horario. */
export function puedeModificarDia(dia: Pick<DiaDetalle, 'inscritos'>): boolean {
  return dia.inscritos === 0;
}

/** Los errores de un día, o `null` si está bien. */
export function errorDeDia(d: DiaGuardar): string | null {
  if (!FECHA.test(d.fecha)) return 'Falta la fecha.';
  if (!HORA.test(d.inicio) || !HORA.test(d.fin)) return 'Las horas van como 18:00.';
  if (d.fin <= d.inicio) return 'La hora de fin tiene que ser después del inicio.';
  return null;
}

/** Lo que impide guardar, en el orden en que aparece en pantalla. */
export function validarBorrador(b: Borrador, esNuevo: boolean): string[] {
  const errores: string[] = [];
  if (!b.nombre.trim()) errores.push('El evento necesita un nombre.');
  if (esNuevo && !slugValido(b.slug)) {
    errores.push('El identificador solo admite minúsculas, números y guiones (3 a 60).');
  }
  if (b.lugar.mapsUrl && !/^https?:\/\//.test(b.lugar.mapsUrl)) {
    errores.push('El enlace de Maps tiene que empezar por https://');
  }
  if ((b.lugar.lat === null) !== (b.lugar.lng === null)) {
    errores.push('Latitud y longitud van juntas: las dos o ninguna.');
  }
  if (esNuevo) {
    if (b.dias.length === 0) errores.push('Añade al menos un día.');
    b.dias.forEach((d, i) => {
      const e = errorDeDia(d);
      if (e) errores.push(`Día ${i + 1}: ${e}`);
    });
  }
  const m = b.mensajeria;
  if (m.recordatoriosMin.some((r) => r <= 0)) errores.push('Los recordatorios van antes del inicio.');
  if (m.qrMin < 0 || m.encuestaPostMin < 0) errores.push('Los minutos no pueden ser negativos.');
  if (m.topeMensajesDia < 1) errores.push('El tope diario tiene que ser al menos 1.');
  if (b.info.some((i) => !i.texto.trim())) errores.push('Hay un texto del bot vacío.');
  return errores;
}

/** La secuencia de envíos tal como la verá la persona, ordenada en el tiempo. */
export function pasosDe(m: Mensajeria): Paso[] {
  const recordatorios = [...m.recordatoriosMin].sort((a, b) => b - a);
  const ultimo = recordatorios.at(-1);
  const pasos: Paso[] = [
    { titulo: 'Confirmación de registro', cuando: 'al registrarse', offset: Number.NEGATIVE_INFINITY },
    ...recordatorios.map((r) => ({
      titulo: r === ultimo ? 'Recordatorio + ubicación' : 'Recordatorio',
      cuando: `${duracionLegible(r)} antes`,
      offset: -r,
    })),
    { titulo: 'Entrada con QR', cuando: `${duracionLegible(m.qrMin)} antes`, offset: -m.qrMin },
    {
      titulo: 'Encuesta',
      cuando: `${duracionLegible(m.encuestaPostMin)} después del fin`,
      offset: Number.POSITIVE_INFINITY,
    },
  ];
  return pasos.sort((a, b) => a.offset - b.offset);
}

function borradorVacio(): Borrador {
  return {
    nombre: '',
    slug: '',
    descripcion: '',
    publicado: false,
    lugar: { sede: '', direccion: '', mapsUrl: '', lat: null, lng: null },
    mensajeria: { ...MENSAJERIA_POR_DEFECTO, recordatoriosMin: [...MENSAJERIA_POR_DEFECTO.recordatoriosMin] },
    info: [],
    dias: [],
  };
}

function borradorDe(d: EventoDetalle): Borrador {
  const { origen: _origen, ...mensajeria } = d.mensajeria;
  return {
    nombre: d.nombre,
    slug: d.slug,
    descripcion: d.descripcion ?? '',
    publicado: d.publicado,
    lugar: {
      sede: d.lugar.sede ?? '',
      direccion: d.lugar.direccion ?? '',
      mapsUrl: d.lugar.mapsUrl ?? '',
      lat: d.lugar.lat,
      lng: d.lugar.lng,
    },
    mensajeria: { ...mensajeria, recordatoriosMin: [...mensajeria.recordatoriosMin] },
    info: d.info.map((i) => ({ ...i })),
    dias: [],
  };
}

/** Los textos vacíos viajan como null: el backend distingue «no dicho» de «dicho vacío». */
function nulo(texto: string | null): string | null {
  const t = texto?.trim() ?? '';
  return t ? t : null;
}

@Component({
  selector: 'app-evento-editor',
  imports: [RouterLink],
  template: `
    <header class="page-head">
      <a class="volver" routerLink="/eventos">‹ Eventos</a>
      <h1>{{ esNuevo() ? 'Nuevo evento' : (borrador().nombre || 'Evento') }}</h1>
      @if (!esNuevo()) {
        <span class="badge" [attr.data-publicado]="borrador().publicado">
          {{ borrador().publicado ? 'Publicado' : 'Borrador' }}
        </span>
      }
      <div class="acciones">
        @if (detalle(); as d) {
          <a class="enlace" [routerLink]="['/eventos', d.id, 'tablero']">Tablero</a>
        }
        <button type="button" class="primary" (click)="guardar()" [disabled]="guardando() || cargando()">
          {{ guardando() ? 'Guardando…' : esNuevo() ? 'Crear evento' : 'Guardar cambios' }}
        </button>
      </div>
    </header>

    @if (cargando()) {
      <p class="card vacio">Cargando el evento…</p>
    } @else if (errorCarga(); as e) {
      <p class="card vacio error">{{ e }}</p>
    } @else {
      @if (errores().length > 0) {
        <ul class="aviso malo" role="alert">
          @for (e of errores(); track e) { <li>{{ e }}</li> }
        </ul>
      }
      @if (aviso(); as a) {
        <p class="aviso" [class.malo]="a.malo" role="status">{{ a.texto }}</p>
      }

      <nav class="pestanas" role="tablist" aria-label="Secciones del evento">
        @for (s of secciones; track s.id) {
          <button type="button" role="tab" [attr.aria-selected]="seccion() === s.id"
                  [class.activa]="seccion() === s.id" (click)="seccion.set(s.id)">
            {{ s.titulo }}
          </button>
        }
      </nav>

      <section class="card panel">
        @switch (seccion()) {
          @case ('general') {
            <label class="campo">
              <span>Nombre</span>
              <input [value]="borrador().nombre" (input)="nombrar($any($event.target).value)"
                     placeholder="Dirige tu Vida · Vie 18" maxlength="120" />
            </label>
            <label class="campo">
              <span>Identificador (slug)</span>
              @if (esNuevo()) {
                <input class="mono" [value]="borrador().slug" (input)="editarSlug($any($event.target).value)"
                       placeholder="dirige-tu-vida-18" maxlength="60" />
                <small class="muted">Se usa en la landing y en el enlace de registro. No se puede cambiar después.</small>
              } @else {
                <input class="mono" [value]="borrador().slug" disabled />
                <small class="muted">Fijo: la landing y los enlaces ya repartidos dependen de él.</small>
              }
            </label>
            <label class="campo">
              <span>Descripción</span>
              <textarea rows="4" [value]="borrador().descripcion"
                        (input)="cambiar('descripcion', $any($event.target).value)"
                        placeholder="De qué trata la sesión, para quién es."></textarea>
            </label>
            <label class="interruptor">
              <input type="checkbox" [checked]="borrador().publicado"
                     (change)="cambiar('publicado', $any($event.target).checked)" />
              <span>
                <b>Publicado</b>
                <small class="muted">Solo los eventos publicados aparecen en la página de registro.</small>
              </span>
            </label>
          }
          @case ('lugar') {
            <div class="dos">
              <label class="campo">
                <span>Sede</span>
                <input [value]="borrador().lugar.sede ?? ''" (input)="cambiarLugar('sede', $any($event.target).value)"
                       placeholder="Arequipa" />
              </label>
              <label class="campo">
                <span>Dirección</span>
                <input [value]="borrador().lugar.direccion ?? ''"
                       (input)="cambiarLugar('direccion', $any($event.target).value)"
                       placeholder="Av. Ejército 101, Yanahuara" />
              </label>
            </div>
            <label class="campo">
              <span>Enlace de Google Maps</span>
              <input type="url" [value]="borrador().lugar.mapsUrl ?? ''"
                     (input)="cambiarLugar('mapsUrl', $any($event.target).value)"
                     placeholder="https://maps.app.goo.gl/…" />
            </label>
            <div class="dos">
              <label class="campo">
                <span>Latitud <small class="muted">(opcional)</small></span>
                <input type="number" step="any" [value]="borrador().lugar.lat ?? ''"
                       (input)="cambiarCoordenada('lat', $any($event.target).value)" />
              </label>
              <label class="campo">
                <span>Longitud <small class="muted">(opcional)</small></span>
                <input type="number" step="any" [value]="borrador().lugar.lng ?? ''"
                       (input)="cambiarCoordenada('lng', $any($event.target).value)" />
              </label>
            </div>
            <small class="muted">Con coordenadas, el mensaje de ubicación lleva el pin del mapa. Sin ellas sale sin pin: mejor eso que un pin equivocado.</small>

            <figure class="vista">
              <figcaption class="etiqueta">Así lo verá el asistente</figcaption>
              <div class="burbuja">
                <p><b>{{ borrador().nombre || 'Tu evento' }}</b> es en {{ borrador().lugar.sede || '…' }}@if (borrador().lugar.direccion) {, {{ borrador().lugar.direccion }}}.</p>
                @if (borrador().lugar.mapsUrl) {
                  <p>Cómo llegar: <a [href]="borrador().lugar.mapsUrl" target="_blank" rel="noopener">{{ borrador().lugar.mapsUrl }}</a></p>
                }
              </div>
            </figure>
          }
          @case ('fechas') {
            <ul class="dias">
              @for (d of diasVisibles(); track d.clave) {
                <li>
                  @if (editandoDia() === d.clave) {
                    <input type="date" [value]="edicion().fecha" (input)="editarCampoDia('fecha', $any($event.target).value)" />
                    <input type="time" [value]="edicion().inicio" (input)="editarCampoDia('inicio', $any($event.target).value)" />
                    <input type="time" [value]="edicion().fin" (input)="editarCampoDia('fin', $any($event.target).value)" />
                    <button type="button" class="primary" (click)="confirmarEdicionDia()">Guardar</button>
                    <button type="button" (click)="editandoDia.set(null)">Cancelar</button>
                  } @else {
                    <span class="dia">
                      <b>{{ dia(d.fecha) }}</b>
                      <span class="num">{{ d.inicio }}–{{ d.fin }}</span>
                      @if (d.inscritos > 0) {
                        <span class="muted">· {{ d.inscritos }} inscrito{{ d.inscritos === 1 ? '' : 's' }}</span>
                      }
                    </span>
                    <span class="botones">
                      <button type="button" (click)="empezarEdicionDia(d)" [disabled]="!puedeModificar(d)"
                              [title]="puedeModificar(d) ? '' : bloqueo">Editar</button>
                      <button type="button" (click)="quitarDia(d)" [disabled]="!puedeModificar(d)"
                              [title]="puedeModificar(d) ? '' : bloqueo">Quitar</button>
                    </span>
                  }
                </li>
              } @empty {
                <li class="muted">Todavía no hay días.</li>
              }
            </ul>
            @if (hayDiasBloqueados()) {
              <p class="muted nota">{{ bloqueo }}</p>
            }

            <form class="nuevo-dia" (submit)="$event.preventDefault(); agregarDia()">
              <label class="campo"><span>Fecha</span>
                <input type="date" [value]="nuevoDia().fecha" (input)="cambiarNuevoDia('fecha', $any($event.target).value)" />
              </label>
              <label class="campo"><span>Inicio</span>
                <input type="time" [value]="nuevoDia().inicio" (input)="cambiarNuevoDia('inicio', $any($event.target).value)" />
              </label>
              <label class="campo"><span>Fin</span>
                <input type="time" [value]="nuevoDia().fin" (input)="cambiarNuevoDia('fin', $any($event.target).value)" />
              </label>
              <button type="submit">Añadir día</button>
            </form>
            <small class="muted">La entrada con QR caduca a la hora de fin de su día.</small>
          }
          @case ('mensajes') {
            @if (detalle(); as d) {
              <p class="origen">
                Configuración:
                <b>{{ origenLegible(d.mensajeria.origen) }}</b>
              </p>
            }
            <p class="aviso">Los cambios aplican a nuevas inscripciones; lo ya programado no cambia.</p>

            <ol class="linea">
              @for (p of pasos(); track $index) {
                <li><span class="punto"></span><b>{{ p.titulo }}</b><span class="muted"> · {{ p.cuando }}</span></li>
              }
            </ol>

            <fieldset>
              <legend>Recordatorios antes del inicio</legend>
              <div class="chips">
                @for (r of borrador().mensajeria.recordatoriosMin; track $index) {
                  <span class="chip">
                    {{ duracion(r) }}
                    <button type="button" aria-label="Quitar recordatorio" (click)="quitarRecordatorio($index)">×</button>
                  </span>
                } @empty {
                  <span class="muted">Sin recordatorios.</span>
                }
              </div>
              <div class="en-linea">
                <input type="number" min="1" [value]="nuevoRecordatorio()" (input)="nuevoRecordatorio.set(+$any($event.target).value)" />
                <select [value]="unidadRecordatorio()" (change)="unidadRecordatorio.set($any($event.target).value)">
                  <option value="h">horas</option>
                  <option value="min">minutos</option>
                </select>
                <button type="button" (click)="agregarRecordatorio()">Añadir</button>
              </div>
            </fieldset>

            <div class="dos">
              <label class="campo">
                <span>Entrada con QR · minutos antes</span>
                <input type="number" min="0" [value]="borrador().mensajeria.qrMin"
                       (input)="cambiarMensajeria('qrMin', +$any($event.target).value)" />
                <small class="muted">{{ duracion(borrador().mensajeria.qrMin) }} antes del inicio.</small>
              </label>
              <label class="campo">
                <span>Encuesta · minutos después</span>
                <input type="number" min="0" [value]="borrador().mensajeria.encuestaPostMin"
                       (input)="cambiarMensajeria('encuestaPostMin', +$any($event.target).value)" />
                <small class="muted">{{ duracion(borrador().mensajeria.encuestaPostMin) }} después del fin.</small>
              </label>
              <label class="campo">
                <span>Tope de mensajes por día</span>
                <input type="number" min="1" [value]="borrador().mensajeria.topeMensajesDia"
                       (input)="cambiarMensajeria('topeMensajesDia', +$any($event.target).value)" />
                <small class="muted">Antispam: por encima, WhatsApp puede limitar el número.</small>
              </label>
              <label class="campo">
                <span>Cierre del registro · minutos</span>
                <input type="number" [value]="borrador().mensajeria.cierreRegistroMin"
                       (input)="cambiarMensajeria('cierreRegistroMin', +$any($event.target).value)" />
                <small class="muted">{{ cierreLegible(borrador().mensajeria.cierreRegistroMin) }}</small>
              </label>
            </div>

            @if (detalle(); as d) {
              <details class="plantillas">
                <summary>Plantillas de Meta (solo lectura)</summary>
                <dl>
                  <dt>Confirmación</dt><dd class="mono">{{ d.plantillas.confirmacion }}</dd>
                  <dt>Recordatorio</dt><dd class="mono">{{ d.plantillas.recordatorio }}</dd>
                  <dt>Ubicación</dt><dd class="mono">{{ d.plantillas.ubicacion }}</dd>
                  <dt>Entrada</dt><dd class="mono">{{ d.plantillas.qr }}</dd>
                  <dt>Encuesta</dt><dd class="mono">{{ d.plantillas.encuesta }}</dd>
                </dl>
              </details>
            }
          }
          @case ('bot') {
            <p class="muted">Cuando alguien pregunta por WhatsApp dónde es o a qué hora, el bot responde con los datos del evento y con estos textos. No inventa: si algo no está aquí, no lo dice.</p>
            @for (t of tiposInfo; track t.tipo) {
              <fieldset>
                <legend>{{ t.titulo }}</legend>
                <small class="muted">{{ t.ayuda }}</small>
                @for (i of borrador().info; track $index) {
                  @if (i.tipo === t.tipo) {
                    <div class="info">
                      <textarea rows="3" [value]="i.texto" (input)="cambiarInfo($index, $any($event.target).value)"></textarea>
                      <button type="button" (click)="quitarInfo($index)">Quitar</button>
                    </div>
                  }
                }
                <button type="button" (click)="agregarInfo(t.tipo)">Añadir texto</button>
              </fieldset>
            }
          }
          @case ('registro') {
            @if (detalle(); as d) {
              <label class="campo">
                <span>Enlace de registro</span>
                <span class="copiable">
                  <input class="mono" readonly [value]="enlaceAbsoluto(d)" />
                  <button type="button" (click)="copiar(enlaceAbsoluto(d))">Copiar</button>
                </span>
                <small class="muted">Para compartir por WhatsApp o redes. {{ borrador().publicado ? '' : 'Ojo: el evento está en borrador y no aparecerá hasta publicarlo.' }}</small>
              </label>
              <label class="campo">
                <span>Slug para la landing</span>
                <span class="copiable">
                  <input class="mono" readonly [value]="d.slug" />
                  <button type="button" (click)="copiar(d.slug)">Copiar</button>
                </span>
                <small class="muted">El formulario de la landing lo manda como <code>eventoSlug</code>.</small>
              </label>
            } @else {
              <p class="muted">El enlace de registro se genera al crear el evento.</p>
            }
          }
        }
      </section>
    }
  `,
  styles: `
    :host { display: block; }

    .volver { color: var(--texto-sec); text-decoration: none; width: 100%; font-size: 0.875rem; }
    .volver:hover { color: var(--texto); }
    .enlace { color: var(--texto); font-weight: 550; text-decoration: none; padding: 0.45rem 0.7rem; }
    .enlace:hover { text-decoration: underline; }
    .badge[data-publicado='true'] { background: #dcf5e3; color: #146c32; }

    .aviso {
      margin: 0 0 var(--e-3);
      padding: var(--e-2) var(--e-3);
      border-radius: var(--r-sm);
      background: var(--c-100);
      font-size: 0.875rem;
    }
    .aviso.malo { background: #fbe1de; color: #9b2d21; }
    ul.aviso { padding-left: var(--e-5); }

    .pestanas {
      display: flex;
      gap: var(--e-1);
      overflow-x: auto;
      margin-bottom: var(--e-3);
      scrollbar-width: none;
    }
    .pestanas button { border-color: transparent; background: transparent; white-space: nowrap; color: var(--texto-sec); }
    .pestanas button.activa { background: var(--superficie); border-color: var(--borde); color: var(--texto); }

    .panel { padding: var(--e-4); display: flex; flex-direction: column; gap: var(--e-4); }

    .campo { display: flex; flex-direction: column; gap: var(--e-1); min-width: 0; }
    .campo > span:first-child { font-size: 0.875rem; font-weight: 550; }
    textarea {
      font: inherit;
      color: inherit;
      padding: 0.45rem 0.7rem;
      border: 1px solid var(--c-300);
      border-radius: var(--r-sm);
      background: var(--superficie);
      resize: vertical;
      width: 100%;
    }
    input:disabled { background: var(--c-50); color: var(--texto-sec); }
    .mono { font-family: var(--mono); font-size: 0.875rem; }
    .dos { display: grid; gap: var(--e-3); grid-template-columns: repeat(auto-fit, minmax(min(100%, 14rem), 1fr)); }

    .interruptor { display: flex; gap: var(--e-3); align-items: start; }
    .interruptor span { display: flex; flex-direction: column; }
    .interruptor input { margin-top: 0.2rem; }

    .vista { margin: 0; display: flex; flex-direction: column; gap: var(--e-2); }
    .burbuja {
      max-width: 26rem;
      padding: var(--e-3);
      border-radius: var(--r-md);
      background: #dcf8c6;
      color: #111;
      font-size: 0.9375rem;
    }
    .burbuja p { margin: 0; }
    .burbuja p + p { margin-top: var(--e-1); }
    .burbuja a { color: #075e54; word-break: break-all; }

    .dias { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; }
    .dias li {
      display: flex;
      flex-wrap: wrap;
      gap: var(--e-2);
      align-items: center;
      padding: var(--e-2) 0;
      border-bottom: 1px solid var(--borde);
    }
    .dia { display: flex; gap: var(--e-2); flex-wrap: wrap; align-items: baseline; }
    .botones { margin-left: auto; display: flex; gap: var(--e-2); }
    .nota { margin: 0; font-size: 0.875rem; }
    .nuevo-dia { display: flex; flex-wrap: wrap; gap: var(--e-3); align-items: end; }

    .origen { margin: 0; }
    .linea { list-style: none; margin: 0; padding: 0 0 0 var(--e-3); border-left: 2px solid var(--borde); }
    .linea li { position: relative; padding: var(--e-1) 0 var(--e-1) var(--e-3); }
    .punto {
      position: absolute;
      left: calc(-1 * var(--e-3) - 5px);
      top: 0.7rem;
      width: 8px;
      height: 8px;
      border-radius: var(--r-full);
      background: var(--tinta);
    }

    fieldset {
      border: 1px solid var(--borde);
      border-radius: var(--r-md);
      padding: var(--e-3);
      margin: 0;
      display: flex;
      flex-direction: column;
      gap: var(--e-2);
    }
    legend { font-weight: 550; padding: 0 var(--e-1); }
    fieldset > button { align-self: start; }
    .chips { display: flex; flex-wrap: wrap; gap: var(--e-2); }
    .chip {
      display: inline-flex;
      align-items: center;
      gap: var(--e-1);
      padding: 0.15rem 0.2rem 0.15rem 0.6rem;
      border-radius: var(--r-full);
      background: var(--c-100);
      font-size: 0.875rem;
    }
    .chip button { border: 0; background: transparent; padding: 0 0.4rem; line-height: 1; }
    .en-linea { display: flex; gap: var(--e-2); flex-wrap: wrap; }
    .en-linea input { width: 6rem; }

    .info { display: flex; gap: var(--e-2); align-items: start; }
    .info button { flex: none; }

    .plantillas summary { cursor: pointer; font-weight: 550; }
    .plantillas dl { display: grid; grid-template-columns: max-content 1fr; gap: var(--e-1) var(--e-3); margin: var(--e-2) 0 0; }
    .plantillas dd { margin: 0; }

    .copiable { display: flex; gap: var(--e-2); }
    .copiable input { flex: 1; min-width: 0; }
  `,
})
export class EventoEditor {
  private readonly gestion = inject(GestionEventos);
  private readonly router = inject(Router);

  protected readonly secciones = SECCIONES;
  protected readonly tiposInfo = TIPOS_INFO;
  protected readonly bloqueo =
    'Un día con inscritos no se puede cambiar ni quitar: sus mensajes y entradas dependen de su horario.';

  private readonly id = inject(ActivatedRoute).snapshot.paramMap.get('id');
  protected readonly esNuevo = signal(!this.id || this.id === 'nuevo');

  protected readonly seccion = signal<Seccion>('general');
  protected readonly detalle = signal<EventoDetalle | null>(null);
  protected readonly borrador = signal<Borrador>(borradorVacio());
  protected readonly cargando = signal(!this.esNuevo());
  protected readonly errorCarga = signal<string | null>(null);
  protected readonly guardando = signal(false);
  protected readonly errores = signal<string[]>([]);
  protected readonly aviso = signal<{ texto: string; malo: boolean } | null>(null);

  /** Mientras no se toque a mano, el slug sigue al nombre. */
  private slugTocado = false;

  protected readonly nuevoDia = signal<DiaGuardar>({ fecha: '', inicio: '18:00', fin: '21:00' });
  protected readonly editandoDia = signal<string | null>(null);
  protected readonly edicion = signal<DiaGuardar>({ fecha: '', inicio: '', fin: '' });

  protected readonly nuevoRecordatorio = signal(24);
  protected readonly unidadRecordatorio = signal<'h' | 'min'>('h');

  protected readonly pasos = computed(() => pasosDe(this.borrador().mensajeria));

  /** Los días en pantalla: los del servidor si el evento existe, los del borrador si no. */
  protected readonly diasVisibles = computed(() => {
    const d = this.detalle();
    if (d) return d.dias.map((x) => ({ ...x, clave: x.id }));
    return this.borrador().dias.map((x, i) => ({ ...x, id: '', inscritos: 0, clave: `nuevo-${i}` }));
  });

  protected readonly hayDiasBloqueados = computed(() =>
    this.diasVisibles().some((d) => !puedeModificarDia(d)),
  );

  constructor() {
    if (!this.esNuevo() && this.id) void this.cargar(this.id);
  }

  // ------------------------------------------------------------------ general / lugar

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

  protected cambiar<K extends 'descripcion' | 'publicado'>(campo: K, valor: Borrador[K]): void {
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

  // ------------------------------------------------------------------ días

  protected puedeModificar(d: Pick<DiaDetalle, 'inscritos'>): boolean {
    return puedeModificarDia(d);
  }

  protected dia(fecha: string): string {
    return formatoDia(fecha);
  }

  protected cambiarNuevoDia(campo: keyof DiaGuardar, valor: string): void {
    this.nuevoDia.update((d) => ({ ...d, [campo]: valor }));
  }

  protected async agregarDia(): Promise<void> {
    const dia = this.nuevoDia();
    const error = errorDeDia(dia);
    if (error) return this.avisar(error, true);

    const d = this.detalle();
    if (!d) {
      this.borrador.update((b) => ({ ...b, dias: [...b.dias, dia].sort((x, y) => x.fecha.localeCompare(y.fecha)) }));
      this.nuevoDia.update((x) => ({ ...x, fecha: '' }));
      return;
    }
    await this.conDetalle(() => this.gestion.agregarDia(d.id, dia), 'Día añadido.');
    this.nuevoDia.update((x) => ({ ...x, fecha: '' }));
  }

  protected empezarEdicionDia(d: DiaDetalle & { clave: string }): void {
    if (!puedeModificarDia(d)) return this.avisar(this.bloqueo, true);
    this.edicion.set({ fecha: d.fecha, inicio: d.inicio, fin: d.fin });
    this.editandoDia.set(d.clave);
  }

  protected editarCampoDia(campo: keyof DiaGuardar, valor: string): void {
    this.edicion.update((d) => ({ ...d, [campo]: valor }));
  }

  protected async confirmarEdicionDia(): Promise<void> {
    const clave = this.editandoDia();
    const dia = this.edicion();
    const error = errorDeDia(dia);
    if (!clave) return;
    if (error) return this.avisar(error, true);

    const d = this.detalle();
    if (!d) {
      const i = Number(clave.replace('nuevo-', ''));
      this.borrador.update((b) => ({ ...b, dias: b.dias.map((x, j) => (j === i ? dia : x)) }));
      this.editandoDia.set(null);
      return;
    }
    await this.conDetalle(() => this.gestion.editarDia(d.id, clave, dia), 'Día actualizado.');
    this.editandoDia.set(null);
  }

  protected async quitarDia(dia: DiaDetalle & { clave: string }): Promise<void> {
    if (!puedeModificarDia(dia)) return this.avisar(this.bloqueo, true);

    const d = this.detalle();
    if (!d) {
      const i = Number(dia.clave.replace('nuevo-', ''));
      this.borrador.update((b) => ({ ...b, dias: b.dias.filter((_, j) => j !== i) }));
      return;
    }
    await this.conDetalle(() => this.gestion.quitarDia(d.id, dia.id), 'Día quitado.');
  }

  // ------------------------------------------------------------------ mensajes

  protected duracion(min: number): string {
    return duracionLegible(min);
  }

  protected cierreLegible(min: number): string {
    if (min === 0) return 'Se cierra justo al empezar.';
    return min > 0
      ? `Se cierra ${duracionLegible(min)} antes del inicio.`
      : `Sigue abierto hasta ${duracionLegible(min)} después del inicio (negativo = después).`;
  }

  protected origenLegible(origen: string): string {
    return origen === 'CRM'
      ? 'editada en el CRM'
      : origen === 'VAULT'
        ? 'leída de la nota del vault (al guardar pasa a editarse aquí)'
        : 'valores por defecto';
  }

  protected cambiarMensajeria(
    campo: 'qrMin' | 'encuestaPostMin' | 'topeMensajesDia' | 'cierreRegistroMin',
    valor: number,
  ): void {
    this.borrador.update((b) => ({
      ...b,
      mensajeria: { ...b.mensajeria, [campo]: Number.isFinite(valor) ? Math.round(valor) : 0 },
    }));
  }

  protected agregarRecordatorio(): void {
    const n = this.nuevoRecordatorio();
    if (!Number.isFinite(n) || n <= 0) return this.avisar('El recordatorio va en positivo.', true);
    const minutos = Math.round(this.unidadRecordatorio() === 'h' ? n * 60 : n);
    this.borrador.update((b) => {
      if (b.mensajeria.recordatoriosMin.includes(minutos)) return b;
      const lista = [...b.mensajeria.recordatoriosMin, minutos].sort((x, y) => y - x);
      return { ...b, mensajeria: { ...b.mensajeria, recordatoriosMin: lista } };
    });
  }

  protected quitarRecordatorio(indice: number): void {
    this.borrador.update((b) => ({
      ...b,
      mensajeria: {
        ...b.mensajeria,
        recordatoriosMin: b.mensajeria.recordatoriosMin.filter((_, i) => i !== indice),
      },
    }));
  }

  // ------------------------------------------------------------------ bot

  protected agregarInfo(tipo: TipoInfo): void {
    this.borrador.update((b) => ({ ...b, info: [...b.info, { tipo, texto: '' }] }));
  }

  protected cambiarInfo(indice: number, texto: string): void {
    this.borrador.update((b) => ({ ...b, info: b.info.map((i, j) => (j === indice ? { ...i, texto } : i)) }));
  }

  protected quitarInfo(indice: number): void {
    this.borrador.update((b) => ({ ...b, info: b.info.filter((_, j) => j !== indice) }));
  }

  // ------------------------------------------------------------------ registro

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
    const errores = validarBorrador(b, this.esNuevo());
    this.errores.set(errores);
    if (errores.length > 0) return;

    const cuerpo: EventoActualizar = {
      nombre: b.nombre.trim(),
      descripcion: nulo(b.descripcion),
      publicado: b.publicado,
      lugar: {
        sede: nulo(b.lugar.sede),
        direccion: nulo(b.lugar.direccion),
        mapsUrl: nulo(b.lugar.mapsUrl),
        lat: b.lugar.lat,
        lng: b.lugar.lng,
      },
      mensajeria: b.mensajeria,
      info: b.info.map((i) => ({ tipo: i.tipo, texto: i.texto.trim() })),
    };

    this.guardando.set(true);
    try {
      const d = this.detalle();
      if (d) {
        this.aplicar(await this.gestion.actualizar(d.id, cuerpo));
        this.avisar('Cambios guardados.', false);
      } else {
        const creado = await this.gestion.crear({ ...cuerpo, slug: b.slug, dias: b.dias });
        await this.router.navigate(['/eventos', creado.id], { replaceUrl: true });
      }
    } catch (e) {
      this.avisar(errorLegible(e, 'No se pudo guardar el evento.'), true);
    } finally {
      this.guardando.set(false);
    }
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

  /** Tras una operación de días: el servidor devuelve el evento entero y manda él. */
  private async conDetalle(op: () => Promise<EventoDetalle>, ok: string): Promise<void> {
    try {
      const d = await op();
      this.detalle.set(d);
      this.avisar(ok, false);
    } catch (e) {
      this.avisar(errorLegible(e), true);
    }
  }

  private aplicar(d: EventoDetalle): void {
    this.detalle.set(d);
    this.borrador.set(borradorDe(d));
    this.esNuevo.set(false);
    this.errores.set([]);
  }

  private avisar(texto: string, malo: boolean): void {
    this.aviso.set({ texto, malo });
  }
}
