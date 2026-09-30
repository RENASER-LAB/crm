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
  errorLegible,
  slugDesde,
  slugValido,
} from '../../core/eventos/gestion-eventos';
import { formatoDia } from '../../shared/fechas';
import { enlaceEntradaPorWhatsApp } from '../../shared/whatsapp';
import { DatosVista, FlujoMensajes } from './flujo-mensajes';

/**
 * `/eventos/nuevo` y `/eventos/:id`: una sola página, de lo esencial a lo avanzado.
 *
 * Lo que casi todos necesitan está a la vista (fecha, lugar, el flujo de mensajes, lo que el bot
 * sabe, el enlace para compartir); lo que casi nadie toca vive en «Opciones avanzadas».
 *
 * Los días de un evento que ya existe se guardan al momento, cada uno por su lado: un día con
 * inscritos no se toca, porque sus mensajes y el QR de sus entradas dependen de su horario. Todo
 * lo demás se edita en borrador y se guarda con «Guardar».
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
  /** Lo que el bot contesta a «¿dónde es?». */
  comoLlegar: string;
  /** Lo que el bot contesta a «¿a qué hora?». */
  horario: string;
  /** Solo al crear: en un evento existente los días viven en el servidor. */
  dias: DiaGuardar[];
}

const HORA = /^([01]\d|2[0-3]):[0-5]\d$/;
const FECHA = /^\d{4}-\d{2}-\d{2}$/;

export const BLOQUEO_DIA = 'Tiene inscritos: no se quita ni cambia de fecha. La hora sí se puede cambiar.';

/** Un día con gente inscrita no se quita ni cambia de fecha (la hora sí: la agenda y las entradas la siguen). */
export function puedeModificarDia(dia: Pick<DiaDetalle, 'inscritos'>): boolean {
  return dia.inscritos === 0;
}

/** Los errores de un día, o `null` si está bien. */
/** Hoy en Lima, como `YYYY-MM-DD`: la zona de los eventos, no la del navegador. */
export function hoyEnLima(): string {
  return new Intl.DateTimeFormat('en-CA', { timeZone: 'America/Lima' }).format(new Date());
}

export function errorDeDia(d: DiaGuardar, hoy: string = hoyEnLima()): string | null {
  if (!FECHA.test(d.fecha)) return 'Falta la fecha.';
  if (d.fecha < hoy) return 'Esa fecha ya pasó.';
  if (!HORA.test(d.inicio) || !HORA.test(d.fin)) return 'Las horas van como 18:00.';
  if (d.fin <= d.inicio) return 'La hora de fin tiene que ser después del inicio.';
  return null;
}

/**
 * Los días con los que se crea el evento. Si alguien escribió la fecha y no pulsó «Añadir día»,
 * esa fila también cuenta: nadie espera que un día que se ve en pantalla se quede fuera.
 */
export function diasParaCrear(dias: readonly DiaGuardar[], pendiente: DiaGuardar): DiaGuardar[] {
  const yaEsta = dias.some((d) => d.fecha === pendiente.fecha);
  const todos = pendiente.fecha && !yaEsta ? [...dias, pendiente] : [...dias];
  return todos.sort((x, y) => x.fecha.localeCompare(y.fecha));
}

/** Lo que impide guardar, en el orden en que aparece en pantalla. */
export function validarBorrador(b: Borrador, esNuevo: boolean): string[] {
  const errores: string[] = [];
  if (!b.nombre.trim()) errores.push('El evento necesita un nombre.');
  if (esNuevo) {
    if (b.dias.length === 0) errores.push('Añade al menos un día.');
    b.dias.forEach((d, i) => {
      const e = errorDeDia(d);
      if (e) errores.push(`Día ${i + 1}: ${e}`);
    });
    if (!slugValido(b.slug)) {
      errores.push('El identificador (en Opciones avanzadas) solo admite minúsculas, números y guiones.');
    }
  }
  if (b.lugar.mapsUrl && !/^https?:\/\//.test(b.lugar.mapsUrl)) {
    errores.push('El enlace de Google Maps tiene que empezar por https://');
  }
  if ((b.lugar.lat === null) !== (b.lugar.lng === null)) {
    errores.push('Latitud y longitud van juntas: las dos o ninguna.');
  }
  if (b.mensajeria.topeMensajesDia < 1) errores.push('El tope diario tiene que ser al menos 1.');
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
    comoLlegar: '',
    horario: '',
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
    inscripcionWhatsapp: d.inscripcionWhatsapp ?? false,
    lugar: {
      sede: d.lugar.sede ?? '',
      direccion: d.lugar.direccion ?? '',
      mapsUrl: d.lugar.mapsUrl ?? '',
      lat: d.lugar.lat,
      lng: d.lugar.lng,
    },
    mensajeria: { ...mensajeria, recordatoriosMin: [...mensajeria.recordatoriosMin] },
    ...textosDesdeInfo(d.info),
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
  imports: [RouterLink, FlujoMensajes],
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
        <button type="button" class="primary" (click)="guardar()" [disabled]="!hayCambios() || guardando()">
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
        </nav>
      } @else {
        <p class="nota-pestanas">Cuando pulses <strong>Crear evento</strong> aparecerán aquí las pestañas
          <strong>Campañas</strong> (donde se suben las landings) y <strong>Tablero</strong>.</p>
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

        <div class="campo">
          <span class="etiqueta">Cuándo</span>
          <ul class="dias">
            @for (d of diasVisibles(); track d.clave) {
              <li>
                @if (editandoDia() === d.clave) {
                  <input type="date" [min]="hoy" [value]="edicion().fecha" [disabled]="soloHora()"
                         (input)="editarCampoDia('fecha', valor($event))" aria-label="Fecha" />
                  <input type="time" [value]="edicion().inicio" (input)="editarCampoDia('inicio', valor($event))" aria-label="Empieza" />
                  <span class="muted">a</span>
                  <input type="time" [value]="edicion().fin" (input)="editarCampoDia('fin', valor($event))" aria-label="Termina" />
                  <button type="button" (click)="confirmarEdicionDia()">Listo</button>
                  <button type="button" class="enlace" (click)="editandoDia.set(null)">Cancelar</button>
                  @if (soloHora()) {
                    <small class="muted aviso-hora">Tiene inscritos: la fecha no se mueve. Los recordatorios y las
                      entradas se ajustan solos a la nueva hora, pero a los inscritos no les llega aviso:
                      avísales por el grupo.</small>
                  }
                } @else {
                  <span class="dia">{{ dia(d.fecha) }} · {{ d.inicio }}–{{ d.fin }}</span>
                  @if (d.inscritos > 0) {
                    <span class="muted inscritos" [title]="bloqueo">🔒 {{ d.inscritos }} inscritos</span>
                    <button type="button" class="enlace" (click)="empezarEdicionDia(d)">Cambiar hora</button>
                  } @else {
                    <button type="button" class="enlace" (click)="empezarEdicionDia(d)">Cambiar</button>
                    <button type="button" class="enlace peligro" (click)="quitarDia(d)">Quitar</button>
                  }
                }
              </li>
            }
            <li class="nuevo">
              <input type="date" [min]="hoy" [value]="nuevoDia().fecha" (input)="cambiarNuevoDia('fecha', valor($event))" aria-label="Fecha del nuevo día" />
              <input type="time" [value]="nuevoDia().inicio" (input)="cambiarNuevoDia('inicio', valor($event))" aria-label="Empieza" />
              <span class="muted">a</span>
              <input type="time" [value]="nuevoDia().fin" (input)="cambiarNuevoDia('fin', valor($event))" aria-label="Termina" />
              <button type="button" (click)="agregarDia()">+ Añadir día</button>
            </li>
          </ul>
        </div>

        <div class="fila">
          <label class="campo">
            <span class="etiqueta">Ciudad o sede</span>
            <input [value]="borrador().lugar.sede ?? ''" (input)="cambiarLugar('sede', valor($event))" placeholder="Ej.: Arequipa" />
          </label>
          <label class="campo ancho">
            <span class="etiqueta">Dirección</span>
            <input [value]="borrador().lugar.direccion ?? ''" (input)="cambiarLugar('direccion', valor($event))"
                   placeholder="Ej.: Av. Principal 123, 2.º piso" />
          </label>
        </div>
        <label class="campo">
          <span class="etiqueta">Enlace de Google Maps</span>
          <input type="url" [value]="borrador().lugar.mapsUrl ?? ''" (input)="cambiarLugar('mapsUrl', valor($event))"
                 placeholder="Opcional · pega aquí el enlace de Google Maps" />
        </label>
      </section>

      <!-- ============================== Flujo -->
      <section class="card seccion" aria-labelledby="t-flujo">
        <h2 id="t-flujo">Flujo de mensajes</h2>
        <p class="muted ayuda">Lo que recibe cada persona por WhatsApp, en orden. Toca un paso para verlo o cambiar cuándo sale.</p>
        <app-flujo-mensajes [mensajeria]="borrador().mensajeria" [datos]="vista()"
                            [plantillas]="detalle()?.plantillas ?? null"
                            (mensajeriaChange)="cambiarMensajeria($event)" />
        @if (detalle()) {
          <p class="muted nota">Los cambios valen para quien se inscriba después; lo ya programado no se mueve.</p>
        }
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
            <p class="muted nota">Para el grupo de WhatsApp: quien lo pulsa le escribe al bot, se inscribe
              ahí mismo (nombre y «SÍ, ACEPTO») y recibe su QR. No borren lo que va entre paréntesis.</p>
          } @else {
            <p class="muted nota">Apagada: el bot no atiende el enlace de este evento. Actívala y guarda
              para ver el enlace de WhatsApp.</p>
          }
          <p class="muted nota">Para la landing, el identificador es <code>{{ d.slug }}</code>
            <button type="button" class="enlace" (click)="copiar(d.slug)">copiar</button></p>
        </section>
      }

      <!-- ============================== Avanzado -->
      <details class="card seccion avanzado">
        <summary>Opciones avanzadas</summary>
        <div class="avanzado-cuerpo">
          @if (esNuevo()) {
            <label class="campo">
              <span class="etiqueta">Identificador (slug)</span>
              <input [value]="borrador().slug" (input)="editarSlug(valor($event))" spellcheck="false" />
              <small class="muted">Va en el enlace de registro. No se puede cambiar después.</small>
            </label>
          }
          <label class="campo">
            <span class="etiqueta">Descripción interna</span>
            <textarea rows="2" [value]="borrador().descripcion" (input)="cambiar('descripcion', valor($event))"></textarea>
          </label>
          <div class="fila">
            <label class="campo">
              <span class="etiqueta">Máximo de mensajes por día</span>
              <input type="number" min="1" [value]="borrador().mensajeria.topeMensajesDia"
                     (input)="cambiarNumero('topeMensajesDia', valor($event))" />
            </label>
            <label class="campo">
              <span class="etiqueta">Cierre del registro (min antes del inicio)</span>
              <input type="number" [value]="borrador().mensajeria.cierreRegistroMin"
                     (input)="cambiarNumero('cierreRegistroMin', valor($event))" />
              <small class="muted">Negativo = sigue abierto después de empezar.</small>
            </label>
          </div>
          <div class="fila">
            <label class="campo">
              <span class="etiqueta">Latitud</span>
              <input type="number" step="any" [value]="borrador().lugar.lat ?? ''" (input)="cambiarCoordenada('lat', valor($event))" />
            </label>
            <label class="campo">
              <span class="etiqueta">Longitud</span>
              <input type="number" step="any" [value]="borrador().lugar.lng ?? ''" (input)="cambiarCoordenada('lng', valor($event))" />
            </label>
          </div>
          @if (detalle(); as d) {
            <p class="muted nota">
              Plantillas de Meta: {{ d.plantillas.confirmacion }}, {{ d.plantillas.recordatorio }}, {{ d.plantillas.ubicacion }},
              {{ d.plantillas.qr }}, {{ d.plantillas.encuesta }}.<br />
              Configuración: {{ origenLegible(d.mensajeria.origen) }}.
            </p>
          }
        </div>
      </details>
    }
  `,
  styles: `
    :host { display: block; max-width: 56rem; }
    /* Los ejemplos no pueden parecer datos cargados: un campo vacío con un ejemplo realista se
       leía como ya lleno, y nadie escribía la dirección. */
    input::placeholder, textarea::placeholder { font-style: italic; color: var(--c-400); opacity: 1; }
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
    .pestanas a { padding: var(--e-2) var(--e-3); color: var(--texto-sec); text-decoration: none; border-bottom: 2px solid transparent; white-space: nowrap; }
    .pestanas a:hover { color: var(--texto); }
    .pestanas a.activa { color: var(--texto); border-bottom-color: var(--tinta); font-weight: 600; }
    .nota-pestanas { margin: 0 0 var(--e-4); font-size: 0.875rem; color: var(--texto-sec); }
    .aviso p { margin: 0 0 var(--e-3); font-size: 0.875rem; }
    .errores { margin: 0 0 var(--e-3); padding-left: var(--e-5); font-size: 0.875rem; }

    .seccion { padding: var(--e-5); margin-bottom: var(--e-4); display: flex; flex-direction: column; gap: var(--e-4); overflow: visible; }
    h2 { margin: 0; font-size: 1.05rem; }
    .ayuda { margin: calc(-1 * var(--e-2)) 0 0; font-size: 0.875rem; }
    .nota { margin: 0; font-size: 0.8125rem; }
    .campo { display: flex; flex-direction: column; gap: var(--e-1); }
    /* El reparto de ancho solo dentro de una fila: en la columna de la sección, esos 12rem se
       volvían alto mínimo y dejaban huecos en blanco debajo de cada campo. */
    .fila > .campo { flex: 1 1 12rem; }
    .fila > .campo.ancho { flex: 2 1 18rem; }
    .fila { display: flex; flex-wrap: wrap; gap: var(--e-4); }
    textarea { font: inherit; padding: 0.45rem 0.7rem; border: 1px solid var(--c-300); border-radius: var(--r-sm); resize: vertical; }

    .dias { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: var(--e-2); }
    .dias li { display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-2); }
    .dias .dia { font-weight: 550; min-width: 12rem; }
    .dias .nuevo { padding-top: var(--e-2); border-top: 1px dashed var(--borde); }
    .inscritos { font-size: 0.8125rem; }
    button.enlace { border: none; background: none; padding: var(--e-1); color: var(--texto-sec); text-decoration: underline; font-weight: 400; }
    button.enlace.peligro { color: var(--peligro); }

    .copiar { display: flex; gap: var(--e-2); flex-wrap: wrap; }
    .copiar input { flex: 1 1 18rem; color: var(--texto-sec); }
    code { font-family: var(--mono); font-size: 0.8125rem; }

    .avanzado summary { cursor: pointer; font-weight: 600; }
    .avanzado-cuerpo { display: flex; flex-direction: column; gap: var(--e-4); margin-top: var(--e-4); }

    @media (max-width: 40rem) {
      .seccion { padding: var(--e-4); }
      .nombre { font-size: 1.2rem; }
    }
  `,
})
export class EventoEditor {
  private readonly gestion = inject(GestionEventos);
  private readonly router = inject(Router);

  protected readonly bloqueo = BLOQUEO_DIA;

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

  /** Mientras no se toque a mano, el slug sigue al nombre. */
  private slugTocado = false;

  protected readonly nuevoDia = signal<DiaGuardar>({ fecha: '', inicio: '18:00', fin: '21:00' });
  /** El calendario no ofrece días que ya pasaron. */
  protected readonly hoy = hoyEnLima();
  protected readonly editandoDia = signal<string | null>(null);
  /** El día que se edita tiene inscritos: solo se puede cambiar la hora. */
  protected readonly soloHora = signal(false);
  protected readonly edicion = signal<DiaGuardar>({ fecha: '', inicio: '', fin: '' });

  protected readonly hayCambios = computed(() => JSON.stringify(this.borrador()) !== JSON.stringify(this.guardado()));

  /** Los días en pantalla: los del servidor si el evento existe, los del borrador si no. */
  protected readonly diasVisibles = computed(() => {
    const d = this.detalle();
    if (d) return d.dias.map((x) => ({ ...x, clave: x.id }));
    return this.borrador().dias.map((x, i) => ({ ...x, id: '', inscritos: 0, clave: `nuevo-${i}` }));
  });

  /** Lo que la vista previa del flujo necesita para parecerse al mensaje real. */
  protected readonly vista = computed<DatosVista>(() => {
    const b = this.borrador();
    const primero = [...this.diasVisibles()].sort((x, y) => x.fecha.localeCompare(y.fecha))[0];
    return { nombre: b.nombre, sede: b.lugar.sede, primerDia: primero ? { fecha: primero.fecha, inicio: primero.inicio, fin: primero.fin } : null };
  });

  constructor() {
    if (!this.esNuevo() && this.id) void this.cargar(this.id);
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
    } else {
      await this.conDetalle(() => this.gestion.agregarDia(d.id, dia), 'Día añadido.');
    }
    this.nuevoDia.update((x) => ({ ...x, fecha: '' }));
  }

  protected empezarEdicionDia(d: DiaDetalle & { clave: string }): void {
    // Con inscritos, la hora sí: la agenda y las entradas la siguen (el backend lo hace). La fecha no.
    this.soloHora.set(!puedeModificarDia(d));
    this.edicion.set({ fecha: d.fecha, inicio: d.inicio, fin: d.fin });
    this.editandoDia.set(d.clave);
  }

  protected editarCampoDia(campo: keyof DiaGuardar, valor: string): void {
    this.edicion.update((d) => ({ ...d, [campo]: valor }));
  }

  protected async confirmarEdicionDia(): Promise<void> {
    const clave = this.editandoDia();
    const dia = this.edicion();
    if (!clave) return;
    const error = errorDeDia(dia);
    if (error) return this.avisar(error, true);

    const d = this.detalle();
    if (!d) {
      const i = Number(clave.replace('nuevo-', ''));
      this.borrador.update((b) => ({ ...b, dias: b.dias.map((x, j) => (j === i ? dia : x)) }));
    } else {
      await this.conDetalle(() => this.gestion.editarDia(d.id, clave, dia), 'Día actualizado.');
    }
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
    const b = this.esNuevo()
      ? { ...this.borrador(), dias: diasParaCrear(this.borrador().dias, this.nuevoDia()) }
      : this.borrador();
    const errores = validarBorrador(b, this.esNuevo());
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
    };

    this.guardando.set(true);
    try {
      const d = this.detalle();
      if (d) {
        this.aplicar(await this.gestion.actualizar(d.id, cuerpo));
        this.avisar('Cambios guardados.', false);
      } else {
        const creado = await this.gestion.crear({ ...cuerpo, slug: b.slug, dias: b.dias });
        this.aplicar(creado);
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
      this.detalle.set(await op());
      this.avisar(ok, false);
    } catch (e) {
      this.avisar(errorLegible(e), true);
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
