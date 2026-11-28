import { Component, computed, input, linkedSignal, output, signal } from '@angular/core';
import {
  Acceso,
  Campana,
  CampanaEditar,
  CampanaGuardar,
  CondicionesCampana,
  DiaCampana,
  Modalidad,
  ModoCobro,
} from '../../core/campanas/campanas-api';
import type { DatosCampana } from '../../core/api/models';
import { DiaDetalle } from '../../core/eventos/gestion-eventos';
import { hoyEnLima } from '../../core/kpis/kpis';

/**
 * El formulario de una campaña (specs/011, FR-011, FR-013, FR-014): cuándo, dónde y cuánto, escrito una sola
 * vez. Lo de siempre ya viene resuelto y a la vista en una fila «valor · Cambiar» (cupos, modalidad, entrada,
 * hora de registro, nombre de la campaña); cada campo dice en una frase para qué sirve, y cada error va junto a
 * su campo sin borrar lo escrito.
 *
 * Lo usan el alta en una pantalla (`/eventos/nuevo`, sin botón propio: el alta lo valida y lo lee) y «Editar»
 * en la pestaña Campañas. Al guardar, el lugar viaja en cada día: el backend lo guarda por día.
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
  /** Vacío en el alta = «<ciudad> · <mes>». */
  nombre: string;
  fechas: FechaFormulario[];
  ciudad: string;
  sede: string;
  direccion: string;
  mapsUrl: string;
  /** Enlace de la sesión en línea; solo con Virtual o Mixta (spec 039). */
  enlaceVirtual: string;
  comoLlegar: string;
  /** Vacío = sin límite. Texto: se guarda lo que se escribió aunque todavía no valga. */
  cupos: string;
  modalidad: Modalidad;
  acceso: Acceso;
  precio: string;
  enlacePago: string;
  /** Con el CRM, cada persona recibe su propio código de pago y el enlace no hace falta (specs/018). */
  modoCobro: ModoCobro;
  /** Al confirmarse el pago, marcar a la persona como cliente de la marca (spec 040); por defecto sí en las de pago. */
  marcarCliente: boolean;
  /** Vacío = 30 minutos antes del inicio. */
  horaRegistro: string;
  /** Vacío = el del evento. */
  quienDirige: string;
}

/** Los errores, uno por campo, en llano. `fechas`: uno por fila, por su clave. */
export interface ErroresFormulario {
  nombre: string | null;
  fechas: Record<string, string>;
  sinFechas: string | null;
  ciudad: string | null;
  sede: string | null;
  mapsUrl: string | null;
  enlaceVirtual: string | null;
  comoLlegar: string | null;
  cupos: string | null;
  precio: string | null;
  enlacePago: string | null;
  quienDirige: string | null;
  total: number;
}

export interface OpcionesFormulario {
  /** El alta: el nombre es opcional (sale de la ciudad y el mes). */
  nombreOpcional?: boolean;
  /** Ciudad y lugar obligatorios (el alta y las campañas nuevas). */
  exigirLugar?: boolean;
}

const HORA = /^([01]\d|2[0-3]):[0-5]\d$/;
const FECHA = /^\d{4}-\d{2}-\d{2}$/;
export const MODALIDADES: Record<Modalidad, string> = { PRESENCIAL: 'Presencial', VIRTUAL: 'Virtual', MIXTA: 'Presencial y virtual' };
const MESES = ['enero', 'febrero', 'marzo', 'abril', 'mayo', 'junio', 'julio', 'agosto', 'setiembre', 'octubre', 'noviembre', 'diciembre'];

let siguienteClave = 0;
function nuevaClave(): string {
  return `f${++siguienteClave}`;
}

export function fechaVacia(): FechaFormulario {
  return { clave: nuevaClave(), fecha: '', inicio: '18:00', fin: '21:00', inscritos: 0 };
}

export function formularioVacio(): FormularioCampana {
  return {
    nombre: '', fechas: [fechaVacia()], ciudad: '', sede: '', direccion: '', mapsUrl: '', enlaceVirtual: '', comoLlegar: '',
    cupos: '', modalidad: 'PRESENCIAL', acceso: 'GRATIS', precio: '', enlacePago: '', modoCobro: 'ENLACE_EXTERNO',
    marcarCliente: true, horaRegistro: '', quienDirige: '',
  };
}

function enOrden<T extends { fecha: string; inicio: string }>(dias: readonly T[]): T[] {
  return [...dias].sort((a, b) => a.fecha.localeCompare(b.fecha) || a.inicio.localeCompare(b.inicio));
}

/** Lo que no son las fechas: para «Copiar de una campaña anterior» y para editar. */
export function condicionesDe(c: CondicionesCampana): Pick<
  FormularioCampana,
  'ciudad' | 'comoLlegar' | 'cupos' | 'modalidad' | 'acceso' | 'precio' | 'enlacePago' | 'modoCobro' | 'marcarCliente' | 'horaRegistro'
  | 'quienDirige'
> {
  return {
    ciudad: c.ciudad ?? '',
    comoLlegar: c.comoLlegar ?? '',
    cupos: c.cupos == null ? '' : String(c.cupos),
    modalidad: c.modalidad ?? 'PRESENCIAL',
    acceso: c.acceso ?? 'GRATIS',
    precio: c.precio == null ? '' : String(c.precio),
    enlacePago: c.enlacePago ?? '',
    modoCobro: c.modoCobro ?? 'ENLACE_EXTERNO',
    marcarCliente: c.marcarClienteAlPagar ?? c.acceso === 'PAGO',
    horaRegistro: c.horaRegistro?.slice(0, 5) ?? '',
    quienDirige: c.quienDirige ?? '',
  };
}

/**
 * Lo que hay que editar de una campaña. Una campaña de antes, sin fechas propias pero atada a un
 * día del evento, arranca con ese día (y su `id`) para no perderlo al guardar.
 */
export function formularioDe(c: Campana, diasEvento: readonly DiaDetalle[] = []): FormularioCampana {
  let dias: Pick<DiaCampana, 'id' | 'fecha' | 'inicio' | 'fin' | 'inscritos' | 'sede' | 'direccion' | 'mapsUrl' | 'enlaceVirtual'>[] =
    enOrden(c.dias ?? []);
  if (!dias.length && c.diaEventoId) {
    const d = diasEvento.find((x) => x.id === c.diaEventoId);
    if (d) dias = [{ ...d, sede: d.sede ?? null, direccion: d.direccion ?? null, mapsUrl: d.mapsUrl ?? null }];
  }
  const conLugar = dias.find((d) => d.sede?.trim() || d.direccion?.trim() || d.mapsUrl?.trim()) ?? null;
  return {
    ...formularioVacio(),
    ...condicionesDe(c),
    nombre: c.nombre,
    fechas: dias.length
      ? dias.map((d) => ({ clave: nuevaClave(), id: d.id, fecha: d.fecha, inicio: d.inicio.slice(0, 5), fin: d.fin.slice(0, 5), inscritos: d.inscritos }))
      : [fechaVacia()],
    sede: conLugar?.sede ?? '',
    direccion: conLugar?.direccion ?? '',
    mapsUrl: conLugar?.mapsUrl ?? '',
    enlaceVirtual: dias.find((d) => d.enlaceVirtual?.trim())?.enlaceVirtual ?? '',
  };
}

/** «Copiar de una campaña anterior»: todo menos las fechas (y su nombre, que sale de la ciudad y el mes). */
export function copiaDe(c: Campana): FormularioCampana {
  const f = formularioDe(c);
  return { ...f, nombre: '', fechas: [{ ...fechaVacia(), inicio: f.fechas[0]?.inicio ?? '18:00', fin: f.fechas[0]?.fin ?? '21:00' }] };
}

/** Las fechas de la campaña no comparten sede: al guardar, el lugar del formulario vale para todas. */
export function sedesDistintas(c: Pick<Campana, 'dias'>): boolean {
  const lugares = new Set((c.dias ?? []).map((d) => `${d.sede ?? ''}|${d.direccion ?? ''}`.trim().toLowerCase()));
  return lugares.size > 1;
}

/** Las otras campañas que usan alguno de los días de esta (el enlace y la sede son del día). Sin repetir. */
export function compartidoCon(c: Pick<Campana, 'dias'>): string[] {
  return [...new Set((c.dias ?? []).flatMap((d) => d.compartidoCon ?? []))];
}

/** El enlace de la sesión: https, hasta 500 letras y sin espacios. Vacío vale (lo borra). */
export function errorEnlaceVirtual(texto: string): string | null {
  const t = texto.trim();
  if (!t) return null;
  if (!/^https:\/\//i.test(t)) return 'El enlace tiene que empezar por https://';
  if (/\s/.test(t)) return 'El enlace no puede llevar espacios.';
  if (t.length > 500) return 'El enlace va hasta 500 caracteres.';
  return null;
}

/** Un enlace de Google Maps (el corto de «Compartir» o uno largo de google…/maps), sin preguntarle a nadie. */
export function esEnlaceDeMaps(texto: string): boolean {
  let url: URL;
  try {
    url = new URL(texto.trim());
  } catch {
    return false;
  }
  if (url.protocol !== 'https:' && url.protocol !== 'http:') return false;
  const host = url.hostname.toLowerCase();
  if (host === 'maps.app.goo.gl' || host === 'goo.gl') return url.pathname.length > 1;
  const google = /^(www\.)?google\.[a-z.]{2,8}$/.test(host) || /^maps\.google\.[a-z.]{2,8}$/.test(host);
  return google && (host.startsWith('maps.') || url.pathname.startsWith('/maps'));
}

/** «Arequipa · octubre»: la ciudad y el mes de la primera fecha; lo que se muestra si no se pone nombre. */
export function nombrePorDefecto(f: Pick<FormularioCampana, 'ciudad' | 'fechas'>): string {
  const primera = enOrden(f.fechas.filter((d) => FECHA.test(d.fecha)))[0];
  const mes = primera ? MESES[Number(primera.fecha.slice(5, 7)) - 1] : '';
  const ciudad = f.ciudad.trim() || 'Campaña';
  return mes ? `${ciudad} · ${mes}` : ciudad;
}

function numero(texto: string): number | null {
  const t = texto.trim().replace(',', '.');
  if (!t) return null;
  const n = Number(t);
  return Number.isFinite(n) ? n : NaN;
}

/** Lo que impide guardar, junto al campo que lo causa. Una fecha ya guardada puede estar en el pasado. */
export function erroresDe(f: FormularioCampana, hoy: string = hoyEnLima(), op: OpcionesFormulario = {}): ErroresFormulario {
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
  const nombre = op.nombreOpcional || f.nombre.trim() ? null : 'Ponle un nombre a la campaña.';
  const sinFechas = f.fechas.length ? null : 'Añade al menos una fecha.';
  const ciudad = op.exigirLugar && !f.ciudad.trim() ? 'Escribe la ciudad donde es.' : f.ciudad.trim().length > 80 ? 'La ciudad va hasta 80 caracteres.' : null;
  const sede = op.exigirLugar && !f.sede.trim() ? 'Escribe el nombre del lugar, por ejemplo «Hotel Libertador».' : null;
  const url = f.mapsUrl.trim();
  const mapsUrl = !url
    ? null
    : !/^https?:\/\//i.test(url)
      ? 'El enlace tiene que empezar por https://'
      : !esEnlaceDeMaps(url)
        ? 'Ese enlace no es de Google Maps. Abre el lugar en Google Maps, pulsa «Compartir» y pega aquí el enlace.'
        : null;
  const enlaceVirtual = f.modalidad === 'PRESENCIAL' ? null : errorEnlaceVirtual(f.enlaceVirtual);
  const comoLlegar = f.comoLlegar.trim().length > 1000 ? '«Cómo llegar» va hasta 1000 caracteres.' : null;
  const n = numero(f.cupos);
  const cupos = n === null ? null : !Number.isInteger(n) || n < 1 || n > 100000 ? 'Los cupos van de 1 a 100 000. Déjalo vacío si no hay límite.' : null;
  let precio: string | null = null;
  let enlacePago: string | null = null;
  if (f.acceso === 'PAGO') {
    const p = numero(f.precio);
    if (p === null || Number.isNaN(p) || p <= 0) precio = 'Escribe cuánto paga cada persona: una campaña de pago necesita su precio.';
    else if (Math.round(p * 100) !== p * 100) precio = 'El precio va con hasta dos decimales, por ejemplo 150 o 149.90.';
    const e = f.enlacePago.trim();
    if (f.modoCobro === 'CRM') enlacePago = null; // cada persona recibe su código: no hay enlace fijo
    else if (!e) enlacePago = 'Pega el enlace donde se paga (Hotmart u otro): sin él nadie puede inscribirse.';
    else if (!/^https:\/\//i.test(e)) enlacePago = 'El enlace de pago tiene que empezar por https://';
  }
  const q = f.quienDirige.trim();
  const quienDirige = q && (q.length < 2 || q.length > 120) ? 'Quién dirige va de 2 a 120 caracteres.' : null;
  const sueltos = [nombre, sinFechas, ciudad, sede, mapsUrl, enlaceVirtual, comoLlegar, cupos, precio, enlacePago, quienDirige];
  const total = Object.keys(fechas).length + sueltos.filter(Boolean).length;
  return { nombre, fechas, sinFechas, ciudad, sede, mapsUrl, enlaceVirtual, comoLlegar, cupos, precio, enlacePago, quienDirige, total };
}

function nulo(texto: string): string | null {
  const t = texto.trim();
  return t ? t : null;
}

/** Cuándo, dónde y cuánto, como lo esperan el alta y el guardado. */
export function condicionesDeFormulario(f: FormularioCampana): Required<Omit<CondicionesCampana, 'marcarClienteAlPagar'>> {
  const pago = f.acceso === 'PAGO';
  const n = numero(f.cupos);
  const p = numero(f.precio);
  return {
    ciudad: nulo(f.ciudad),
    comoLlegar: nulo(f.comoLlegar),
    cupos: n === null || Number.isNaN(n) ? null : n,
    modalidad: f.modalidad,
    acceso: f.acceso,
    precio: pago && p !== null && !Number.isNaN(p) ? p : null,
    moneda: pago ? 'PEN' : null,
    enlacePago: pago && f.modoCobro === 'ENLACE_EXTERNO' ? nulo(f.enlacePago) : null,
    modoCobro: pago ? f.modoCobro : 'ENLACE_EXTERNO',
    quienDirige: nulo(f.quienDirige),
    horaRegistro: nulo(f.horaRegistro),
  };
}

/** El cuerpo del guardado de siempre: el lugar va en cada día, en orden de fecha. */
export function cuerpoDe(f: FormularioCampana, extra: Pick<CampanaGuardar, 'saludoWa' | 'diaEventoId'> = {}): CampanaGuardar {
  // El enlace solo viaja con Virtual o Mixta: con Presencial el servidor lo rechazaría. Vacío lo borra.
  const lugar = {
    sede: nulo(f.sede), direccion: nulo(f.direccion), mapsUrl: nulo(f.mapsUrl),
    ...(f.modalidad === 'PRESENCIAL' ? {} : { enlaceVirtual: nulo(f.enlaceVirtual) }),
  };
  return {
    nombre: f.nombre.trim(),
    ...extra,
    dias: enOrden(f.fechas).map((d) => ({ ...(d.id ? { id: d.id } : {}), fecha: d.fecha, inicio: d.inicio, fin: d.fin, ...lugar })),
  };
}

/** El guardado de la spec 011: lo de siempre, cuándo, dónde y cuánto, y la versión que se leyó. */
export function cuerpoEditar(
  f: FormularioCampana,
  version: number,
  extra: Pick<CampanaGuardar, 'saludoWa' | 'diaEventoId'> = {},
): CampanaEditar {
  const pago = f.acceso === 'PAGO';
  return { ...cuerpoDe(f, extra), ...condicionesDeFormulario(f), ...(pago ? { marcarClienteAlPagar: f.marcarCliente } : {}), expectedVersion: version };
}

/** Los datos de la campaña del alta (`DatosCampana` del contrato). */
export function datosAlta(f: FormularioCampana, saludoWa: string | null = null): DatosCampana {
  const c = condicionesDeFormulario(f);
  return {
    nombre: nulo(f.nombre),
    dias: enOrden(f.fechas).map((d) => ({ fecha: d.fecha, inicio: d.inicio, fin: d.fin })),
    ciudad: f.ciudad.trim(),
    sede: f.sede.trim(),
    direccion: nulo(f.direccion),
    mapsUrl: nulo(f.mapsUrl),
    ...(f.modalidad === 'PRESENCIAL' ? {} : { enlaceVirtual: nulo(f.enlaceVirtual) }),
    comoLlegar: c.comoLlegar,
    cupos: c.cupos,
    modalidad: c.modalidad,
    acceso: c.acceso,
    precio: c.precio,
    moneda: c.moneda,
    enlacePago: c.enlacePago,
    modoCobro: c.modoCobro,
    quienDirige: c.quienDirige,
    horaRegistro: c.horaRegistro,
    saludoWa,
  };
}

/**
 * Los errores del servidor (422 `campos`, con claves como `campana.ciudad` o `campana.dias.0.fecha`) en el
 * formato del formulario, para ponerlos junto a su campo.
 */
export function erroresDelServidor(campos: Record<string, string>, f: FormularioCampana): Partial<ErroresFormulario> {
  const e: Partial<ErroresFormulario> & { fechas: Record<string, string> } = { fechas: {} };
  const orden = enOrden(f.fechas);
  for (const [clave, mensaje] of Object.entries(campos)) {
    const k = clave.replace(/^campana\./, '');
    const dia = /^dias\.(\d+)\./.exec(k);
    if (dia) {
      const fila = orden[Number(dia[1])];
      if (fila) e.fechas[fila.clave] = mensaje;
    } else if (k === 'dias') {
      e.sinFechas = mensaje;
    } else if (k in formularioVacio() || k === 'precio' || k === 'enlacePago') {
      (e as Record<string, unknown>)[k] = mensaje;
    }
  }
  return e;
}

/** Los días de una campaña tal como se mandan, sin cambiar nada (para guardar solo el saludo). */
export function diasSinCambios(dias: readonly DiaCampana[]): NonNullable<CampanaGuardar['dias']> {
  return enOrden(dias).map((d) => ({
    id: d.id, fecha: d.fecha, inicio: d.inicio, fin: d.fin, sede: d.sede, direccion: d.direccion, mapsUrl: d.mapsUrl,
    ...(d.enlaceVirtual === undefined ? {} : { enlaceVirtual: d.enlaceVirtual }),
  }));
}

/** Lo que dice cada fila «valor · Cambiar» cuando nadie la tocó. */
export function resumenCupos(f: FormularioCampana): string {
  const n = numero(f.cupos);
  return n === null || Number.isNaN(n) ? 'sin límite' : `${n} personas`;
}

export function resumenEntrada(f: FormularioCampana): string {
  if (f.acceso === 'GRATIS') return 'Gratis';
  const p = numero(f.precio);
  return p === null || Number.isNaN(p) ? 'De pago' : `De pago · S/ ${p.toFixed(2).replace(/\.00$/, '')}`;
}

export function resumenRegistro(f: FormularioCampana): string {
  return f.horaRegistro ? `desde las ${f.horaRegistro}` : '30 minutos antes de empezar';
}

type Fila = 'nombre' | 'cupos' | 'modalidad' | 'entrada' | 'registro' | 'quien';

let siguienteForm = 0;

@Component({
  selector: 'app-campana-form',
  template: `
    <form class="form" novalidate (submit)="$event.preventDefault(); enviar()" [attr.aria-label]="etiqueta()">
      @if (!nombreOpcional()) {
        <label class="campo">
          <span class="etiqueta">Nombre de la campaña</span>
          <input [id]="id + '-nombre'" [value]="f().nombre" (input)="cambiar('nombre', valor($event))" maxlength="120"
                 placeholder="Ej.: Arequipa · octubre" autocomplete="off"
                 [attr.aria-invalid]="ver() && !!e().nombre" [attr.aria-describedby]="id + '-a-nombre'" />
          <small class="muted" [id]="id + '-a-nombre'">Para reconocerla en la lista; la gente no lo ve.</small>
          @if (ver() && e().nombre) { <small class="error-campo">{{ e().nombre }}</small> }
        </label>
      }

      <fieldset class="grupo">
        <legend>Fechas y horario</legend>
        <small class="muted">Cada fecha con su hora de inicio y de fin. Los recordatorios de WhatsApp las mencionan.</small>
        <ol class="fechas">
          @for (d of f().fechas; track d.clave; let i = $index) {
            <li class="fecha" [class.con-error]="ver() && e().fechas[d.clave]">
              <label class="campo dia">
                <span class="etiqueta">Fecha {{ f().fechas.length > 1 ? i + 1 : '' }}</span>
                <input type="date" [min]="d.id ? null : hoy" [value]="d.fecha" (input)="cambiarFecha(d.clave, 'fecha', valor($event))"
                       [attr.aria-invalid]="ver() && !!e().fechas[d.clave]"
                       [attr.aria-describedby]="ver() && e().fechas[d.clave] ? id + '-e-' + d.clave : null" />
              </label>
              <label class="campo hora">
                <span class="etiqueta">Empieza</span>
                <input type="time" [value]="d.inicio" (input)="cambiarFecha(d.clave, 'inicio', valor($event))"
                       [attr.aria-invalid]="ver() && !!e().fechas[d.clave]" />
              </label>
              <label class="campo hora">
                <span class="etiqueta">Termina</span>
                <input type="time" [value]="d.fin" (input)="cambiarFecha(d.clave, 'fin', valor($event))"
                       [attr.aria-invalid]="ver() && !!e().fechas[d.clave]" />
              </label>
              <button type="button" class="quitar" (click)="quitarFecha(d.clave)"
                      [disabled]="f().fechas.length === 1 || d.inscritos > 0"
                      [attr.aria-label]="'Quitar la fecha ' + (i + 1)"
                      [title]="d.inscritos > 0 ? 'Tiene inscritos: no se puede quitar' : 'Quitar esta fecha'">✕</button>
              @if (d.inscritos > 0) {
                <small class="muted nota-fila">{{ d.inscritos }} inscritos: esta fecha no se puede quitar.</small>
              }
              @if (ver() && e().fechas[d.clave]; as m) {
                <small class="error-campo nota-fila" [id]="id + '-e-' + d.clave">{{ m }}</small>
              }
            </li>
          }
        </ol>
        @if (ver() && e().sinFechas) { <small class="error-campo">{{ e().sinFechas }}</small> }
        <button type="button" class="agregar" (click)="agregarFecha()"><span aria-hidden="true">+</span> Añadir otra fecha</button>
      </fieldset>

      <fieldset class="grupo">
        <legend>Dónde</legend>
        <div class="fila">
          <label class="campo">
            <span class="etiqueta">Ciudad</span>
            <input id="campana-ciudad" [value]="f().ciudad" (input)="cambiar('ciudad', valor($event))" placeholder="Ej.: Arequipa" maxlength="80"
                   [attr.aria-invalid]="ver() && !!e().ciudad" autocomplete="address-level2" />
            <small class="muted">La ciudad donde es: va en la landing y en el nombre de la campaña.</small>
            @if (ver() && e().ciudad) { <small class="error-campo">{{ e().ciudad }}</small> }
          </label>
          <label class="campo">
            <span class="etiqueta">Lugar</span>
            <input id="campana-lugar" [value]="f().sede" (input)="cambiar('sede', valor($event))" placeholder="Ej.: Hotel Libertador" maxlength="160"
                   [attr.aria-invalid]="ver() && !!e().sede" />
            <small class="muted">El nombre del sitio, como la gente lo busca.</small>
            @if (ver() && e().sede) { <small class="error-campo">{{ e().sede }}</small> }
          </label>
        </div>
        <label class="campo">
          <span class="etiqueta">Dirección <span class="muted ligero">(opcional)</span></span>
          <input id="campana-direccion" [value]="f().direccion" (input)="cambiar('direccion', valor($event))" placeholder="Ej.: Calle Bolívar 105" maxlength="240" />
        </label>
        <label class="campo">
          <span class="etiqueta">Enlace de Google Maps <span class="muted ligero">(opcional)</span></span>
          <input id="campana-maps" type="url" [value]="f().mapsUrl" (input)="cambiar('mapsUrl', valor($event))" placeholder="https://maps.app.goo.gl/…"
                 [attr.aria-invalid]="ver() && !!e().mapsUrl" />
          <small class="muted">En Google Maps, abre el lugar y pulsa «Compartir». Con él, el bot manda el mapa.</small>
          @if (ver() && e().mapsUrl) { <small class="error-campo">{{ e().mapsUrl }}</small> }
        </label>
        <label class="campo">
          <span class="etiqueta">Cómo llegar <span class="muted ligero">(opcional)</span></span>
          <textarea rows="2" [value]="f().comoLlegar" (input)="cambiar('comoLlegar', valor($event))" maxlength="1000"
                    placeholder="Ej.: Entrada por la puerta lateral; hay estacionamiento al frente."></textarea>
          <small class="muted">Lo que el bot contesta cuando le preguntan cómo llegar.</small>
          @if (ver() && e().comoLlegar) { <small class="error-campo">{{ e().comoLlegar }}</small> }
        </label>
        @if (f().modalidad !== 'PRESENCIAL') {
          <label class="campo">
            <span class="etiqueta">Enlace de la sesión en línea</span>
            <input id="campana-enlace-virtual" type="url" [value]="f().enlaceVirtual" (input)="cambiar('enlaceVirtual', valor($event))"
                   placeholder="https://zoom.us/j/…" maxlength="500" autocomplete="off"
                   [attr.aria-invalid]="ver() && !!e().enlaceVirtual" [attr.aria-describedby]="id + '-a-enlace'" />
            <small class="muted" [id]="id + '-a-enlace'">Zoom, Meet u otro. Los recordatorios que faltan por salir usarán este enlace.</small>
            @if (ver() && e().enlaceVirtual) { <small class="error-campo">{{ e().enlaceVirtual }}</small> }
            @if (diaCompartidoCon().length) {
              <small class="caja aviso" role="status">Este día también lo usan: {{ diaCompartidoCon().join(', ') }}. El enlace cambia en todas.</small>
            }
          </label>
        }
        @if (avisoSedes()) {
          <p class="caja aviso">Estas fechas tenían lugares distintos. Al guardar, este lugar queda para todas.</p>
        }
      </fieldset>

      <fieldset class="grupo resueltos">
        <legend>Lo demás ya está resuelto</legend>
        <small class="muted">Son los valores de siempre. Cambia solo lo que sea distinto en esta campaña.</small>
        <ul class="filas">
          @if (nombreOpcional()) {
            <li class="fila-valor">
              <span class="que">Nombre de la campaña</span>
              <span class="valor" [title]="f().nombre || defecto()">{{ f().nombre || defecto() }}</span>
              <button type="button" class="cambiar" (click)="abrir('nombre')" [attr.aria-expanded]="abierta('nombre')">Cambiar</button>
              @if (abierta('nombre')) {
                <label class="campo editor">
                  <span class="sr-only">Nombre de la campaña</span>
                  <input [value]="f().nombre" (input)="cambiar('nombre', valor($event))" maxlength="120" [placeholder]="defecto()" />
                  <small class="muted">Para reconocerla en la lista; la gente no lo ve.</small>
                </label>
              }
            </li>
          }
          <li class="fila-valor">
            <span class="que">Cupos</span>
            <span class="valor">{{ resumenCupos(f()) }}</span>
            <button type="button" class="cambiar" (click)="abrir('cupos')" [attr.aria-expanded]="abierta('cupos')">Cambiar</button>
            @if (abierta('cupos') || (ver() && e().cupos)) {
              <label class="campo editor">
                <span class="sr-only">Cupos</span>
                <input type="number" min="1" max="100000" inputmode="numeric" [value]="f().cupos" (input)="cambiar('cupos', valor($event))"
                       placeholder="Sin límite" [attr.aria-invalid]="ver() && !!e().cupos" />
                <small class="muted">Cuántas personas caben. Vacío = sin límite.</small>
                @if (ver() && e().cupos) { <small class="error-campo">{{ e().cupos }}</small> }
              </label>
            }
          </li>
          <li class="fila-valor">
            <span class="que">Modalidad</span>
            <span class="valor">{{ modalidades[f().modalidad] }}</span>
            <button type="button" class="cambiar" (click)="abrir('modalidad')" [attr.aria-expanded]="abierta('modalidad')">Cambiar</button>
            @if (abierta('modalidad')) {
              <label class="campo editor">
                <span class="sr-only">Modalidad</span>
                <select [value]="f().modalidad" (change)="cambiar('modalidad', modalidad($event))">
                  <option value="PRESENCIAL">Presencial</option>
                  <option value="VIRTUAL">Virtual</option>
                  <option value="MIXTA">Presencial y virtual</option>
                </select>
              </label>
            }
          </li>
          <li class="fila-valor">
            <span class="que">Entrada</span>
            <span class="valor">{{ resumenEntrada(f()) }}</span>
            <button type="button" class="cambiar" (click)="abrir('entrada')" [attr.aria-expanded]="abierta('entrada')">Cambiar</button>
            @if (abierta('entrada') || (ver() && (e().precio || e().enlacePago))) {
              <div class="editor entrada">
                <span class="opciones" role="radiogroup" aria-label="Entrada">
                  <label><input type="radio" [name]="id + '-acceso'" value="GRATIS" [checked]="f().acceso === 'GRATIS'"
                                (change)="cambiar('acceso', 'GRATIS')" /> Gratis</label>
                  <label><input type="radio" [name]="id + '-acceso'" value="PAGO" [checked]="f().acceso === 'PAGO'"
                                (change)="cambiar('acceso', 'PAGO')" /> De pago</label>
                </span>
                @if (f().acceso === 'PAGO') {
                  <div class="fila">
                    <label class="campo">
                      <span class="etiqueta">Precio en soles</span>
                      <input inputmode="decimal" [value]="f().precio" (input)="cambiar('precio', valor($event))" placeholder="Ej.: 150"
                             [attr.aria-invalid]="ver() && !!e().precio" />
                      @if (ver() && e().precio) { <small class="error-campo">{{ e().precio }}</small> }
                    </label>
                    @if (f().modoCobro === 'ENLACE_EXTERNO') {
                      <label class="campo ancho">
                        <span class="etiqueta">Enlace de pago</span>
                        <input type="url" [value]="f().enlacePago" (input)="cambiar('enlacePago', valor($event))" placeholder="https://pay.hotmart.com/…"
                               [attr.aria-invalid]="ver() && !!e().enlacePago" />
                        @if (ver() && e().enlacePago) { <small class="error-campo">{{ e().enlacePago }}</small> }
                      </label>
                    }
                  </div>
                  <span class="opciones" role="radiogroup" aria-label="¿Cómo se cobra?">
                    <span class="etiqueta">¿Cómo se cobra?</span>
                    <label><input type="radio" [name]="id + '-cobro'" value="CRM" [checked]="f().modoCobro === 'CRM'"
                                  (change)="cambiar('modoCobro', 'CRM')" /> Cobro del CRM</label>
                    <label><input type="radio" [name]="id + '-cobro'" value="ENLACE_EXTERNO" [checked]="f().modoCobro === 'ENLACE_EXTERNO'"
                                  (change)="cambiar('modoCobro', 'ENLACE_EXTERNO')" /> Enlace externo (Hotmart u otro)</label>
                  </span>
                  <label class="casilla"><input type="checkbox" name="marcarCliente" [checked]="f().marcarCliente"
                                                (change)="cambiar('marcarCliente', $any($event.target).checked)" />
                    Al confirmarse el pago, marcar como cliente de la marca</label>
                  @if (f().modoCobro === 'CRM') {
                    <small class="muted">Cada persona recibe por WhatsApp su propio código de pago (Yape o transferencia, según
                      la cuenta de cobro activa en Ajustes → Cobros). Al confirmarse el pago le llega su entrada.</small>
                  } @else {
                    <small class="muted">Quien se inscribe paga por este enlace; la inscripción por WhatsApp queda apagada.</small>
                  }
                }
              </div>
            }
          </li>
          <li class="fila-valor">
            <span class="que">Registro en la puerta</span>
            <span class="valor">{{ resumenRegistro(f()) }}</span>
            <button type="button" class="cambiar" (click)="abrir('registro')" [attr.aria-expanded]="abierta('registro')">Cambiar</button>
            @if (abierta('registro')) {
              <label class="campo editor">
                <span class="sr-only">Hora de registro</span>
                <input type="time" [value]="f().horaRegistro" (input)="cambiar('horaRegistro', valor($event))" />
                <small class="muted">Desde qué hora se recibe a la gente. Vacío = 30 minutos antes.</small>
              </label>
            }
          </li>
          @if (conQuienDirige()) {
            <li class="fila-valor">
              <span class="que">Quién dirige</span>
              <span class="valor" [title]="f().quienDirige || quienDelEvento() || ''">{{ f().quienDirige || quienDelEvento() || 'el del evento' }}</span>
              <button type="button" class="cambiar" (click)="abrir('quien')" [attr.aria-expanded]="abierta('quien')">Cambiar</button>
              @if (abierta('quien') || (ver() && e().quienDirige)) {
                <label class="campo editor">
                  <span class="sr-only">Quién dirige esta campaña</span>
                  <input [value]="f().quienDirige" (input)="cambiar('quienDirige', valor($event))" maxlength="120"
                         [placeholder]="quienDelEvento() ?? 'El del evento'" />
                  <small class="muted">Solo si en esta fecha dirige otra persona. Vacío = el del evento.</small>
                  @if (ver() && e().quienDirige) { <small class="error-campo">{{ e().quienDirige }}</small> }
                </label>
              }
            </li>
          }
        </ul>
      </fieldset>

      @if (!embebido()) {
        <div class="acciones">
          <button type="submit" class="primary" [disabled]="ocupado()">{{ ocupado() ? textoOcupado() : textoGuardar() }}</button>
          @if (conCancelar()) { <button type="button" class="enlace" (click)="cancelar.emit()">Cancelar</button> }
          @if (ver() && e().total > 0) {
            <span class="error-campo" role="alert">Revisa {{ e().total === 1 ? 'el campo marcado' : 'los ' + e().total + ' campos marcados' }}.</span>
          }
        </div>
      }
    </form>
  `,
  styleUrl: './campanas.css',
  styles: `
    .form { display: flex; flex-direction: column; gap: var(--e-5); }
    .grupo { border: none; margin: 0; padding: 0; min-width: 0; display: flex; flex-direction: column; gap: var(--e-2); }
    .grupo legend { padding: 0; margin-bottom: var(--e-1); font-weight: 650; font-size: var(--fs-base); }
    .ligero { font-weight: 400; }
    .fila > .campo.ancho { flex: 2 1 16rem; }
    .fila { align-items: flex-start; }
    .fechas { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: var(--e-2); }
    .fecha {
      display: grid; align-items: end; gap: var(--e-1) var(--e-2);
      grid-template-columns: minmax(0, 1.5fr) minmax(0, 1fr) minmax(0, 1fr) auto;
      padding: var(--e-2) var(--e-3); border-radius: var(--r-sm); background: var(--superficie-2);
    }
    .fecha.con-error { box-shadow: inset 2px 0 0 var(--peligro); }
    .fecha input { width: 100%; min-width: 0; font-variant-numeric: tabular-nums; }
    .nota-fila { grid-column: 1 / -1; }
    .quitar { width: 2.75rem; height: 2.75rem; padding: 0; color: var(--texto-sec); }
    .agregar {
      align-self: flex-start; min-height: 2.5rem; border-style: dashed; background: transparent; color: var(--texto-sec);
      font-size: var(--fs-sm); padding: 0.35rem 0.9rem;
    }
    .filas { list-style: none; margin: 0; padding: 0; border: 1px solid var(--borde); border-radius: var(--r-md); }
    .fila-valor {
      display: grid; grid-template-columns: minmax(8rem, 12rem) minmax(0, 1fr) auto; align-items: center;
      gap: var(--e-1) var(--e-3); min-height: 3rem; padding: var(--e-2) var(--e-3);
    }
    .fila-valor + .fila-valor { border-top: 1px solid var(--borde); }
    .fila-valor .que { color: var(--texto-sec); font-size: var(--fs-sm); }
    .fila-valor .valor { font-weight: 550; min-width: 0; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    .fila-valor .editor { grid-column: 1 / -1; }
    .cambiar { min-height: 2.5rem; padding: 0.35rem 0.9rem; background: transparent; color: var(--acento-texto); border-color: transparent; font-weight: 600; }
    .entrada { display: flex; flex-direction: column; gap: var(--e-2); }
    .opciones { display: flex; flex-wrap: wrap; gap: var(--e-4); }
    .opciones label { display: inline-flex; align-items: center; gap: var(--e-2); min-height: 2.5rem; cursor: pointer; }
    .opciones input { width: 1.15rem; height: 1.15rem; }
    .error-campo { color: var(--peligro); font-size: var(--fs-xs); }
    input[aria-invalid='true'], textarea[aria-invalid='true'] { border-color: var(--peligro); }
    input:focus-visible, button:focus-visible, select:focus-visible, textarea:focus-visible { outline: 2px solid var(--tinta); outline-offset: 2px; }
    @media (hover: hover) and (pointer: fine) {
      .cambiar:hover { background: var(--acento-suave); }
      .agregar:hover:not(:disabled) { color: var(--texto); border-color: var(--tinta); }
      .quitar:hover:not(:disabled) { color: var(--peligro); border-color: var(--peligro); }
    }
    @media (max-width: 34rem) {
      .fecha { grid-template-columns: minmax(0, 1fr) minmax(0, 1fr) auto; }
      .fecha .dia { grid-column: 1 / -1; }
      .fila-valor { grid-template-columns: minmax(0, 1fr) auto; }
      .fila-valor .valor { grid-column: 1; grid-row: 2; }
    }
  `,
})
export class CampanaForm {
  /** El punto de partida; si cambia (otra campaña, o «Copiar de»), el formulario vuelve a empezar desde ahí. */
  readonly inicial = input<FormularioCampana>(formularioVacio());
  readonly textoGuardar = input('Guardar');
  readonly textoOcupado = input('Guardando…');
  readonly etiqueta = input('Campaña');
  readonly ocupado = input(false);
  readonly conCancelar = input(false);
  readonly avisoSedes = input(false);
  /** Otras campañas que usan estos mismos días: el enlace y la sede son del día (FR-02). */
  readonly diaCompartidoCon = input<string[]>([]);
  /** El alta: sin botón propio, nombre opcional y lugar obligatorio. */
  readonly embebido = input(false);
  readonly nombreOpcional = input(false);
  readonly exigirLugar = input(false);
  /** Muestra la fila «Quién dirige» (para cambiarlo solo en esta campaña). */
  readonly conQuienDirige = input(false);
  readonly quienDelEvento = input<string | null>(null);
  /** Errores que mandó el servidor (422 `campos`), junto a su campo. */
  readonly erroresServidor = input<Partial<ErroresFormulario> | null>(null);
  readonly guardar = output<FormularioCampana>();
  readonly cancelar = output<void>();
  /** Cada cambio, para que el alta guarde su borrador local. */
  readonly cambio = output<FormularioCampana>();

  protected readonly id = `cf${++siguienteForm}`;
  protected readonly hoy = hoyEnLima();
  protected readonly modalidades = MODALIDADES;
  protected readonly resumenCupos = resumenCupos;
  protected readonly resumenEntrada = resumenEntrada;
  protected readonly resumenRegistro = resumenRegistro;
  readonly f = linkedSignal(() => this.inicial());
  /** Los errores se enseñan tras el primer intento de guardar; desde ahí, en vivo. */
  protected readonly mostrar = signal(false);
  protected readonly abiertas = signal<ReadonlySet<Fila>>(new Set());
  protected readonly errores = computed(() =>
    erroresDe(this.f(), this.hoy, { nombreOpcional: this.nombreOpcional(), exigirLugar: this.exigirLugar() }),
  );
  /** Los del formulario y, si no hay, los del servidor (que se van en cuanto se corrige el campo). */
  protected readonly e = computed<ErroresFormulario>(() => {
    const propios = this.errores();
    const servidor = this.erroresServidor();
    if (!servidor) return propios;
    const juntos = { ...propios, fechas: { ...(servidor.fechas ?? {}), ...propios.fechas } } as ErroresFormulario;
    for (const k of Object.keys(servidor) as (keyof ErroresFormulario)[]) {
      if (k !== 'fechas' && k !== 'total' && !juntos[k]) (juntos as unknown as Record<string, unknown>)[k] = servidor[k];
    }
    return juntos;
  });
  protected readonly ver = computed(() => this.mostrar() || !!this.erroresServidor());
  protected readonly defecto = computed(() => nombrePorDefecto(this.f()));

  protected valor(e: Event): string {
    return (e.target as HTMLInputElement).value;
  }

  protected modalidad(e: Event): Modalidad {
    return (e.target as HTMLSelectElement).value as Modalidad;
  }

  protected abierta(fila: Fila): boolean {
    return this.abiertas().has(fila);
  }

  /** «Cambiar» abre el campo en su sitio; otra vez, lo cierra (lo escrito se queda). */
  protected abrir(fila: Fila): void {
    this.abiertas.update((s) => {
      const n = new Set(s);
      if (n.has(fila)) n.delete(fila);
      else n.add(fila);
      return n;
    });
  }

  protected cambiar<K extends keyof Omit<FormularioCampana, 'fechas'>>(campo: K, valor: FormularioCampana[K]): void {
    this.f.update((f) => ({ ...f, [campo]: valor }));
    this.cambio.emit(this.f());
  }

  protected cambiarFecha(clave: string, campo: 'fecha' | 'inicio' | 'fin', valor: string): void {
    this.f.update((f) => ({ ...f, fechas: f.fechas.map((d) => (d.clave === clave ? { ...d, [campo]: valor } : d)) }));
    this.cambio.emit(this.f());
  }

  /** La fecha nueva copia el horario de la última: lo normal es repetir la hora. */
  protected agregarFecha(): void {
    this.f.update((f) => {
      const ultima = f.fechas.at(-1);
      const nueva = { ...fechaVacia(), ...(ultima ? { inicio: ultima.inicio, fin: ultima.fin } : {}) };
      return { ...f, fechas: [...f.fechas, nueva] };
    });
    this.cambio.emit(this.f());
  }

  protected quitarFecha(clave: string): void {
    this.f.update((f) => ({ ...f, fechas: f.fechas.filter((d) => d.clave !== clave || d.inscritos > 0) }));
    this.cambio.emit(this.f());
  }

  /** Para el alta: enseña los errores y dice si se puede enviar. */
  validar(): boolean {
    this.mostrar.set(true);
    return this.errores().total === 0;
  }

  protected enviar(): void {
    if (!this.validar()) return;
    this.guardar.emit(this.f());
  }

  /** Tras crear: vacío otra vez y sin errores a la vista. */
  reiniciar(): void {
    this.f.set(formularioVacio());
    this.mostrar.set(false);
    this.abiertas.set(new Set());
  }
}
