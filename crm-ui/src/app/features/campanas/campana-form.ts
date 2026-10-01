import { Component, computed, input, linkedSignal, output, signal } from '@angular/core';
import { Campana, CampanaGuardar, DiaCampana, errorDeArchivo } from '../../core/campanas/campanas-api';
import { DiaDetalle } from '../../core/eventos/gestion-eventos';
import { hoyEnLima } from '../../core/kpis/kpis';

/**
 * El formulario de una campaña: su nombre, una o varias fechas (cada una con su hora de inicio y
 * de fin) y un lugar que vale para todas sus fechas. Lo usan «Nueva campaña» y «Editar».
 *
 * Al guardar, el lugar viaja en cada día: el backend lo guarda por día, y así los recordatorios de
 * WhatsApp dicen la sede del día al que va cada persona.
 */

export interface FechaFormulario {
  /** Clave local para el `@for`: los días nuevos aún no tienen `id`. */
  clave: string;
  /** El día ya existe en el servidor (se actualiza en vez de crearse). */
  id?: string;
  fecha: string;
  inicio: string;
  fin: string;
  inscritos: number;
}

export interface FormularioCampana {
  nombre: string;
  fechas: FechaFormulario[];
  sede: string;
  direccion: string;
  mapsUrl: string;
}

export interface ErroresFormulario {
  nombre: string | null;
  /** Un error por fila, por su clave. */
  fechas: Record<string, string>;
  /** «Añade al menos una fecha». */
  sinFechas: string | null;
  mapsUrl: string | null;
  total: number;
}

const HORA = /^([01]\d|2[0-3]):[0-5]\d$/;
const FECHA = /^\d{4}-\d{2}-\d{2}$/;

let siguienteClave = 0;
function nuevaClave(): string {
  return `f${++siguienteClave}`;
}

export function fechaVacia(): FechaFormulario {
  return { clave: nuevaClave(), fecha: '', inicio: '18:00', fin: '21:00', inscritos: 0 };
}

export function formularioVacio(): FormularioCampana {
  return { nombre: '', fechas: [fechaVacia()], sede: '', direccion: '', mapsUrl: '' };
}

function enOrden<T extends { fecha: string; inicio: string }>(dias: readonly T[]): T[] {
  return [...dias].sort((a, b) => a.fecha.localeCompare(b.fecha) || a.inicio.localeCompare(b.inicio));
}

/**
 * Lo que hay que editar de una campaña. Una campaña de antes, sin fechas propias pero atada a un
 * día del evento, arranca con ese día (y su `id`) para no perderlo al guardar.
 */
export function formularioDe(c: Campana, diasEvento: readonly DiaDetalle[] = []): FormularioCampana {
  let dias: Pick<DiaCampana, 'id' | 'fecha' | 'inicio' | 'fin' | 'inscritos' | 'sede' | 'direccion' | 'mapsUrl'>[] =
    enOrden(c.dias ?? []);
  if (!dias.length && c.diaEventoId) {
    const d = diasEvento.find((x) => x.id === c.diaEventoId);
    if (d) dias = [{ ...d, sede: d.sede ?? null, direccion: d.direccion ?? null, mapsUrl: d.mapsUrl ?? null }];
  }
  const conLugar = dias.find((d) => d.sede?.trim() || d.direccion?.trim() || d.mapsUrl?.trim()) ?? null;
  return {
    nombre: c.nombre,
    fechas: dias.length
      ? dias.map((d) => ({ clave: nuevaClave(), id: d.id, fecha: d.fecha, inicio: d.inicio.slice(0, 5), fin: d.fin.slice(0, 5), inscritos: d.inscritos }))
      : [fechaVacia()],
    sede: conLugar?.sede ?? '',
    direccion: conLugar?.direccion ?? '',
    mapsUrl: conLugar?.mapsUrl ?? '',
  };
}

/** Las fechas de la campaña no comparten sede: al guardar, el lugar del formulario vale para todas. */
export function sedesDistintas(c: Pick<Campana, 'dias'>): boolean {
  const lugares = new Set((c.dias ?? []).map((d) => `${d.sede ?? ''}|${d.direccion ?? ''}`.trim().toLowerCase()));
  return lugares.size > 1;
}

/** Lo que impide guardar, junto al campo que lo causa. Una fecha ya guardada puede estar en el pasado. */
export function erroresDe(f: FormularioCampana, hoy: string = hoyEnLima()): ErroresFormulario {
  const fechas: Record<string, string> = {};
  const vistas = new Set<string>();
  for (const d of f.fechas) {
    let e: string | null = null;
    if (!FECHA.test(d.fecha)) e = 'Elige la fecha.';
    else if (!d.id && d.fecha < hoy) e = 'Esa fecha ya pasó.';
    else if (!HORA.test(d.inicio) || !HORA.test(d.fin)) e = 'Pon la hora de inicio y la de fin (ej.: 18:00).';
    else if (d.fin <= d.inicio) e = 'La hora de fin tiene que ser después del inicio.';
    else if (vistas.has(`${d.fecha} ${d.inicio}`)) e = 'Esta fecha y hora ya está en la lista.';
    if (FECHA.test(d.fecha)) vistas.add(`${d.fecha} ${d.inicio}`);
    if (e) fechas[d.clave] = e;
  }
  const nombre = f.nombre.trim() ? null : 'Ponle un nombre a la campaña.';
  const sinFechas = f.fechas.length ? null : 'Añade al menos una fecha.';
  const url = f.mapsUrl.trim();
  const mapsUrl = url && !/^https?:\/\//i.test(url) ? 'El enlace tiene que empezar por https://' : null;
  const total = Object.keys(fechas).length + [nombre, sinFechas, mapsUrl].filter(Boolean).length;
  return { nombre, fechas, sinFechas, mapsUrl, total };
}

function nulo(texto: string): string | null {
  const t = texto.trim();
  return t ? t : null;
}

/** El cuerpo que se manda: el lugar va en cada día, en orden de fecha. */
export function cuerpoDe(f: FormularioCampana, extra: Pick<CampanaGuardar, 'saludoWa' | 'diaEventoId'> = {}): CampanaGuardar {
  const lugar = { sede: nulo(f.sede), direccion: nulo(f.direccion), mapsUrl: nulo(f.mapsUrl) };
  return {
    nombre: f.nombre.trim(),
    ...extra,
    dias: enOrden(f.fechas).map((d) => ({ ...(d.id ? { id: d.id } : {}), fecha: d.fecha, inicio: d.inicio, fin: d.fin, ...lugar })),
  };
}

/** Los días de una campaña tal como se mandan, sin cambiar nada (para guardar solo el saludo). */
export function diasSinCambios(dias: readonly DiaCampana[]): NonNullable<CampanaGuardar['dias']> {
  return enOrden(dias).map((d) => ({
    id: d.id, fecha: d.fecha, inicio: d.inicio, fin: d.fin, sede: d.sede, direccion: d.direccion, mapsUrl: d.mapsUrl,
  }));
}

let siguienteForm = 0;

@Component({
  selector: 'app-campana-form',
  template: `
    <form class="form" novalidate (submit)="$event.preventDefault(); enviar()" [attr.aria-label]="etiqueta()">
      <label class="campo">
        <span class="etiqueta">Nombre</span>
        <input [id]="id + '-nombre'" [value]="f().nombre" (input)="cambiar('nombre', valor($event))" maxlength="120"
               placeholder="Ej.: Riqueza · Mié 16" autocomplete="off"
               [attr.aria-invalid]="mostrar() && !!errores().nombre"
               [attr.aria-describedby]="mostrar() && errores().nombre ? id + '-e-nombre' : null" />
        @if (mostrar() && errores().nombre) { <small class="error-campo" [id]="id + '-e-nombre'">{{ errores().nombre }}</small> }
      </label>

      <fieldset class="grupo">
        <legend>Fechas y horario</legend>
        <ol class="fechas">
          @for (d of f().fechas; track d.clave; let i = $index) {
            <li class="fecha" [class.con-error]="mostrar() && errores().fechas[d.clave]">
              <label class="campo dia">
                <span class="etiqueta">Fecha {{ f().fechas.length > 1 ? i + 1 : '' }}</span>
                <input type="date" [min]="d.id ? null : hoy" [value]="d.fecha" (input)="cambiarFecha(d.clave, 'fecha', valor($event))"
                       [attr.aria-invalid]="mostrar() && !!errores().fechas[d.clave]"
                       [attr.aria-describedby]="mostrar() && errores().fechas[d.clave] ? id + '-e-' + d.clave : null" />
              </label>
              <label class="campo hora">
                <span class="etiqueta">Empieza</span>
                <input type="time" [value]="d.inicio" (input)="cambiarFecha(d.clave, 'inicio', valor($event))"
                       [attr.aria-invalid]="mostrar() && !!errores().fechas[d.clave]" />
              </label>
              <label class="campo hora">
                <span class="etiqueta">Termina</span>
                <input type="time" [value]="d.fin" (input)="cambiarFecha(d.clave, 'fin', valor($event))"
                       [attr.aria-invalid]="mostrar() && !!errores().fechas[d.clave]" />
              </label>
              <button type="button" class="quitar" (click)="quitarFecha(d.clave)"
                      [disabled]="f().fechas.length === 1 || d.inscritos > 0"
                      [attr.aria-label]="'Quitar la fecha ' + (i + 1)"
                      [title]="d.inscritos > 0 ? 'Tiene inscritos: no se puede quitar' : 'Quitar esta fecha'">✕</button>
              @if (d.inscritos > 0) {
                <small class="muted nota-fila">🔒 {{ d.inscritos }} inscritos: esta fecha no se puede quitar.</small>
              }
              @if (mostrar() && errores().fechas[d.clave]; as e) {
                <small class="error-campo nota-fila" [id]="id + '-e-' + d.clave">{{ e }}</small>
              }
            </li>
          }
        </ol>
        @if (mostrar() && errores().sinFechas) { <small class="error-campo">{{ errores().sinFechas }}</small> }
        <button type="button" class="agregar" (click)="agregarFecha()"><span aria-hidden="true">+</span> Añadir otra fecha</button>
      </fieldset>

      <fieldset class="grupo">
        <legend>Lugar <span class="muted ligero">· vale para todas las fechas</span></legend>
        <div class="fila">
          <label class="campo">
            <span class="etiqueta">Sede</span>
            <input [value]="f().sede" (input)="cambiar('sede', valor($event))" placeholder="Ej.: Hotel Libertador" />
          </label>
          <label class="campo ancho">
            <span class="etiqueta">Dirección</span>
            <input [value]="f().direccion" (input)="cambiar('direccion', valor($event))" placeholder="Ej.: Calle Bolívar 105, Arequipa" />
          </label>
        </div>
        <label class="campo">
          <span class="etiqueta">Enlace de Google Maps</span>
          <input type="url" [value]="f().mapsUrl" (input)="cambiar('mapsUrl', valor($event))" placeholder="Opcional · https://maps.app.goo.gl/…"
                 [attr.aria-invalid]="mostrar() && !!errores().mapsUrl"
                 [attr.aria-describedby]="mostrar() && errores().mapsUrl ? id + '-e-maps' : null" />
          @if (mostrar() && errores().mapsUrl) { <small class="error-campo" [id]="id + '-e-maps'">{{ errores().mapsUrl }}</small> }
        </label>
        <small class="muted">Si lo dejas vacío, los mensajes usan el lugar por defecto del evento.</small>
        @if (avisoSedes()) {
          <p class="caja aviso">Estas fechas tenían sedes distintas. Al guardar, este lugar queda para todas.</p>
        }
      </fieldset>

      @if (conHtml()) {
        <fieldset class="grupo">
          <legend>Landing (HTML) <span class="muted ligero">· opcional, también puedes subirla después</span></legend>
          <label class="subir-html" [class.elegido]="!!archivo()">
            <input type="file" accept=".html,.htm,text/html" (change)="elegirArchivo($event)"
                   [attr.aria-invalid]="!!errorArchivo()"
                   [attr.aria-describedby]="errorArchivo() ? id + '-e-html' : null" />
            <span aria-hidden="true">⬆</span>
            <span>{{ archivo()?.name ?? 'Elige el .html de la landing de esta campaña' }}</span>
          </label>
          @if (errorArchivo()) { <small class="error-campo" [id]="id + '-e-html'">{{ errorArchivo() }}</small> }
          <small class="muted">Al crear la campaña se sube, se revisa y te lleva a su vista previa.</small>
        </fieldset>
      }

      <div class="acciones">
        <button type="submit" class="primary" [disabled]="ocupado()">{{ textoGuardar() }}</button>
        @if (conCancelar()) { <button type="button" class="enlace" (click)="cancelar.emit()">Cancelar</button> }
        @if (mostrar() && errores().total > 0) {
          <span class="error-campo" role="alert">Revisa {{ errores().total === 1 ? 'el campo marcado' : 'los ' + errores().total + ' campos marcados' }}.</span>
        }
      </div>
    </form>
  `,
  styleUrl: './campanas.css',
  styles: `
    .form { display: flex; flex-direction: column; gap: var(--e-4); }
    .grupo { border: none; margin: 0; padding: 0; min-width: 0; display: flex; flex-direction: column; gap: var(--e-2); }
    .subir-html { position: relative; display: flex; align-items: center; gap: var(--e-2); padding: var(--e-3);
                  border: 1px dashed var(--c-400); border-radius: var(--r-md); cursor: pointer; font-size: 0.875rem; }
    .subir-html:hover, .subir-html:focus-within { border-color: var(--tinta); }
    .subir-html.elegido { border-style: solid; }
    .subir-html input { position: absolute; inset: 0; opacity: 0; cursor: pointer; }
    .grupo legend { padding: 0; margin-bottom: var(--e-2); font-weight: 600; font-size: 0.875rem; }
    .ligero { font-weight: 400; }
    .fila > .campo.ancho { flex: 2 1 16rem; }
    .fechas { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: var(--e-2); }
    .fecha {
      display: grid; align-items: end; gap: var(--e-1) var(--e-2);
      grid-template-columns: minmax(0, 1.5fr) minmax(0, 1fr) minmax(0, 1fr) auto;
      padding: var(--e-2) var(--e-3); border-radius: var(--r-sm); background: var(--superficie-2);
    }
    .fecha.con-error { box-shadow: inset 2px 0 0 var(--peligro); }
    .fecha input { width: 100%; min-width: 0; font-variant-numeric: tabular-nums; }
    .nota-fila { grid-column: 1 / -1; }
    .quitar { width: 2.5rem; height: 2.5rem; padding: 0; color: var(--texto-sec); }
    @media (pointer: coarse), (max-width: 40rem) { .quitar { width: 2.75rem; height: 2.75rem; } }
    .quitar:hover:not(:disabled) { color: var(--peligro); border-color: var(--peligro); }
    .agregar {
      align-self: flex-start; border-style: dashed; background: transparent; color: var(--texto-sec);
      font-size: 0.875rem; padding: 0.35rem 0.8rem;
    }
    .agregar:hover:not(:disabled) { color: var(--texto); border-color: var(--tinta); }
    .error-campo { color: var(--peligro); font-size: 0.875rem; }
    input[aria-invalid='true'] { border-color: var(--peligro); }
    input:focus-visible, button:focus-visible { outline: 2px solid var(--tinta); outline-offset: 2px; }
    @media (max-width: 34rem) {
      .fecha { grid-template-columns: minmax(0, 1fr) minmax(0, 1fr) auto; }
      .fecha .dia { grid-column: 1 / -1; }
    }
  `,
})
export class CampanaForm {
  /** El punto de partida; si cambia (otra campaña), el formulario vuelve a empezar desde ahí. */
  readonly inicial = input<FormularioCampana>(formularioVacio());
  readonly textoGuardar = input('Guardar');
  readonly etiqueta = input('Campaña');
  readonly ocupado = input(false);
  readonly conCancelar = input(false);
  readonly avisoSedes = input(false);
  /** Al crear: la campaña puede nacer con su landing. */
  readonly conHtml = input(false);
  readonly guardar = output<FormularioCampana>();
  readonly cancelar = output<void>();

  protected readonly id = `cf${++siguienteForm}`;
  protected readonly hoy = hoyEnLima();
  protected readonly f = linkedSignal(() => this.inicial());
  /** Los errores se enseñan tras el primer intento de guardar; desde ahí, en vivo. */
  protected readonly mostrar = signal(false);
  protected readonly errores = computed(() => erroresDe(this.f(), this.hoy));

  /** El .html elegido al crear; lo sube quien recibe `guardar`. */
  readonly archivo = signal<File | null>(null);
  protected readonly errorArchivo = signal<string | null>(null);

  protected elegirArchivo(e: Event): void {
    const archivo = (e.target as HTMLInputElement).files?.[0] ?? null;
    const problema = archivo ? errorDeArchivo(archivo) : null;
    this.errorArchivo.set(problema);
    this.archivo.set(problema ? null : archivo);
  }

  protected valor(e: Event): string {
    return (e.target as HTMLInputElement).value;
  }

  protected cambiar(campo: 'nombre' | 'sede' | 'direccion' | 'mapsUrl', valor: string): void {
    this.f.update((f) => ({ ...f, [campo]: valor }));
  }

  protected cambiarFecha(clave: string, campo: 'fecha' | 'inicio' | 'fin', valor: string): void {
    this.f.update((f) => ({ ...f, fechas: f.fechas.map((d) => (d.clave === clave ? { ...d, [campo]: valor } : d)) }));
  }

  /** La fecha nueva copia el horario de la última: lo normal es repetir la hora. */
  protected agregarFecha(): void {
    this.f.update((f) => {
      const ultima = f.fechas.at(-1);
      const nueva = { ...fechaVacia(), ...(ultima ? { inicio: ultima.inicio, fin: ultima.fin } : {}) };
      return { ...f, fechas: [...f.fechas, nueva] };
    });
  }

  protected quitarFecha(clave: string): void {
    this.f.update((f) => ({ ...f, fechas: f.fechas.filter((d) => d.clave !== clave || d.inscritos > 0) }));
  }

  protected enviar(): void {
    this.mostrar.set(true);
    if (this.errores().total > 0 || this.errorArchivo()) return;
    this.guardar.emit(this.f());
  }

  /** Tras crear: vacío otra vez y sin errores a la vista. */
  reiniciar(): void {
    this.f.set(formularioVacio());
    this.mostrar.set(false);
    this.archivo.set(null);
    this.errorArchivo.set(null);
  }
}
