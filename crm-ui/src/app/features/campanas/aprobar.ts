import { Component, computed, effect, inject, input, output, signal } from '@angular/core';
import {
  Aprobacion,
  AprobacionBloqueada,
  CampanasApi,
  DiaEventoCampana,
  MotivoBloqueo,
  OpcionMapeo,
  VarianteDetalle,
  guardarArchivo,
  motivoLlano,
  motivosPendientes,
} from '../../core/campanas/campanas-api';
import { errorLegible } from '../../core/eventos/gestion-eventos';
import { formatoDia } from '../../shared/fechas';

export const RECORDATORIO_CORS =
  'Antes de ponerla en un anuncio, pide al equipo técnico que habilite el sitio donde la publiques: ' +
  'si no, el navegador no deja que el registro llegue al CRM.';

/** El mapeo que se edita: el guardado, completado con las opciones del HTML vigente. */
export function mapeoEditable(v: Pick<VarianteDetalle, 'opciones' | 'mapeo'>): OpcionMapeo[] {
  return v.opciones.map(
    (etiqueta) => v.mapeo.find((m) => m.etiqueta === etiqueta) ?? { etiqueta, diaEventoId: null, confirmado: false, confianza: null },
  );
}

/**
 * Aprobar y entregar el HTML final (US3).
 *
 * 1. **A qué día va cada opción** del selector de sesión del HTML. El CRM lo propone (con su
 *    confianza) y una persona lo confirma. Sin selector, todos van al día de la campaña.
 * 2. **Aprobar**: se deshabilita mientras falte algo, y dice qué en lenguaje llano. Si la IA no
 *    estuvo, pide «Revisé las fechas a mano». El servidor vuelve a comprobarlo (409 con motivos).
 * 3. **Entregar**: descargar el HTML final (el nombre lo pone el servidor) o copiarlo para pegarlo directo en
 *    Systeme.io, el endpoint que lleva dentro con botón copiar y el recordatorio de CORS.
 */
@Component({
  selector: 'app-aprobar',
  template: `
    @let v = variante();
    <h2>{{ esSitio() ? 'Aprobar y publicar' : 'Aprobar y descargar' }}</h2>

    <!-- 1. A qué día va cada opción -->
    @if (v.opciones.length) {
      <div class="bloque">
        <h3>¿A qué día del evento va cada opción del formulario?</h3>
        <p class="ayuda">El CRM lo propone leyendo la fecha de cada opción. Revísalo y confírmalo. Solo se ofrecen las
          fechas de esta campaña: para otra fecha, crea otra campaña.</p>
        <ul class="mapeo">
          @for (m of mapeo(); track m.etiqueta; let i = $index) {
            <li>
              <span class="opcion">«{{ m.etiqueta }}»</span>
              <select [attr.aria-label]="'Día para ' + m.etiqueta" (change)="elegirDia(i, valor($event))">
                <option value="" [selected]="!m.diaEventoId">Elige el día…</option>
                @for (d of v.diasEvento; track d.id) {
                  <option [value]="d.id" [selected]="d.id === m.diaEventoId">{{ dia(d) }}</option>
                }
              </select>
              <small class="muted">
                @if (m.confirmado) { Confirmado }
                @else if (m.confianza !== null) { Propuesto ({{ porcentaje(m.confianza) }}) }
                @else { Sin proponer }
              </small>
            </li>
          }
        </ul>
        <span class="acciones">
          <button type="button" (click)="confirmarMapeo()" [disabled]="!mapeoListo() || guardandoMapeo() || !mapeoCambiado()">
            {{ guardandoMapeo() ? 'Guardando…' : 'Confirmar días' }}</button>
        </span>
      </div>
    } @else if (v.versionVigente && esSitio()) {
      <p class="caja">Hecha con el generador de landings: su formulario manda el día de cada sesión: no hay fechas que confirmar.</p>
    } @else if (v.versionVigente) {
      <p class="caja" [class.aviso]="!diaCampana()">
        @if (diaCampana(); as d) { Esta página no pide elegir fecha: todos se registran el {{ diaDeId(d) }}, el día de la campaña. }
        @else { Esta página no pide elegir fecha y la campaña no tiene día: ponle una fecha a la campaña para poder aprobar. }
      </p>
    }

    <!-- 2. Aprobar -->
    @if (!yaAprobadaLaVigente()) {
      <div class="bloque">
        @if (v.revision?.estado === 'NO_DISPONIBLE') {
          <label class="casilla">
            <input type="checkbox" [checked]="confirmoManual()" (change)="confirmoManual.set(marcado($event))" />
            <span>Revisé las fechas a mano <small class="muted">(la IA no estuvo disponible; queda en la auditoría)</small></span>
          </label>
        }
        @if (motivos().length) {
          <div class="caja aviso" role="status">Todavía no se puede aprobar:
            <ul>@for (m of motivos(); track m) { <li>{{ llano(m) }}</li> }</ul>
          </div>
        }
        <span class="acciones">
          <button type="button" class="primary" (click)="aprobar()" [disabled]="motivos().length > 0 || aprobando()">
            {{ aprobando() ? 'Aprobando…' : 'Aprobar v' + v.versionVigente + (esSitio() ? ' y publicar' : ' y descargar') }}</button>
        </span>
      </div>
    }

    <!-- 3. Entregar -->
    @if (v.versionAprobada) {
      <div class="bloque entrega">
        <p class="caja ok">Aprobada la v{{ v.versionAprobada }}.
          @if (v.versionVigente && v.versionVigente > v.versionAprobada) {
            La descarga sigue siendo la v{{ v.versionAprobada }} hasta que apruebes la v{{ v.versionVigente }}.
          }
        </p>
        @if (aprobadaEsSitio()) {
          <!-- Un sitio del generador (specs/010): el CRM lo sirve en su dominio; este es el link de los anuncios. -->
          <div class="vinculo">
            <h3>Publicada</h3>
            <p><a [href]="urlPublica()" target="_blank" rel="noopener"><code>{{ urlPublica() }}</code></a></p>
            <p class="muted">Pon este link en el anuncio. Al aprobar otra versión, el mismo link pasa a mostrarla.</p>
          </div>
        } @else {
        <span class="acciones">
          <button type="button" class="primary" (click)="descargar()" [disabled]="descargando()">
            {{ descargando() ? 'Preparando…' : 'Descargar la página final (v' + v.versionAprobada + ')' }}</button>
          <button type="button" (click)="copiarPagina()" [disabled]="copiando()">
            {{ copiando() ? 'Copiando…' : 'Copiar la página final' }}</button>
        </span>
        <p class="ayuda">Para Systeme.io: copia la página final y pégala en su bloque de código, en lugar de todo lo
          que tenía.</p>
        }
        @if (endpoint(); as ep) {
          <!-- Lo que el HTML final trae dentro, a la vista: a qué evento y a qué día registra cada
               opción. Antes solo se veía la URL genérica y parecía que faltaba el endpoint del evento. -->
          <div class="vinculo" aria-labelledby="t-vinculo">
            <h3 id="t-vinculo">Registro vinculado</h3>
            <dl>
              @if (evento(); as e) {
                <dt>Evento del CRM</dt>
                <dd><strong>{{ e.nombre }}</strong></dd>
              }
              <dt>Dirección del registro</dt>
              <dd class="copiar">
                <input readonly [value]="'POST ' + ep" aria-label="Dirección donde llegan los registros" />
                <button type="button" (click)="copiar(ep)">Copiar</button>
              </dd>
              @if (!aprobadaEsSitio()) {
              <dt>Cada opción registra en</dt>
              <dd>
                <ul class="destinos">
                  @for (d of destinos(); track d.etiqueta) {
                    <li><span>«{{ d.etiqueta }}»</span> <span aria-hidden="true">→</span> <strong>{{ d.dia }}</strong></li>
                  } @empty {
                    <li class="muted">Sin opciones confirmadas.</li>
                  }
                </ul>
              </dd>
              }
              <dt>Atribución</dt>
              <dd>código <code>{{ v.codigo }}</code> · versión {{ v.versionAprobada }} · más las UTM del anuncio</dd>
              @if (v.medicion; as m) {
                <!-- specs/025: la página final lleva el guion de medición; las etapas se leen del CRM en cada visita. -->
                <dt>Medición <span class="nuevo">Nuevo</span></dt>
                <dd>
                  @if (aprobadaEsSitio()) {
                    El generador de landings mide esta página: sus etapas llegan a Meta y al CRM.
                  } @else if (m.configurada) {
                    La página final lleva el código de medición. Las etapas y el Pixel se leen del CRM en cada visita.
                  } @else {
                    Sin medición todavía: configúrala en «Medición en Meta y en el CRM» y vuelve a descargar la página final.
                  }
                </dd>
              }
            </dl>
          </div>
        }
        @if (!aprobadaEsSitio()) { <p class="caja aviso">{{ cors() }}</p> }
      </div>
    }
    <p class="mensaje" aria-live="polite">@if (aviso(); as a) { <span [class.error]="a.malo">{{ a.texto }}</span> }</p>
  `,
  styleUrl: './campanas.css',
  styles: `
    :host { display: flex; flex-direction: column; gap: var(--e-3); }
    .bloque { display: flex; flex-direction: column; gap: var(--e-2); }
    .vinculo { padding: var(--e-3) var(--e-4); border: 1px solid var(--borde); border-radius: var(--r-md); background: var(--superficie-2); }
    .vinculo h3 { margin: 0 0 var(--e-2); font-size: 0.9375rem; }
    .vinculo dl { display: grid; grid-template-columns: max-content minmax(0, 1fr); gap: var(--e-2) var(--e-3); margin: 0; font-size: 0.875rem; }
    .vinculo dt { color: var(--texto-sec); font-weight: 600; }
    .vinculo dd { margin: 0; min-width: 0; }
    .nuevo { margin-left: 0.3rem; padding: 0.05rem 0.5rem; border-radius: var(--r-full); font-size: 0.75rem; font-weight: 650;
      background: color-mix(in srgb, var(--acento) 10%, transparent); color: var(--acento); }
    .vinculo dd.copiar { display: flex; gap: var(--e-2); }
    .vinculo dd.copiar input { flex: 1; min-width: 0; font-family: var(--mono, monospace); font-size: 0.875rem; }
    .destinos { margin: 0; padding: 0; list-style: none; display: flex; flex-direction: column; gap: 0.2rem; }
    .destinos li { display: flex; flex-wrap: wrap; align-items: baseline; gap: 0.4rem; }
    @media (max-width: 640px) { .vinculo dl { grid-template-columns: 1fr; gap: 0.15rem; } .vinculo dt { margin-top: var(--e-2); } }
    .mapeo { list-style: none; margin: 0; padding: 0; display: flex; flex-direction: column; gap: var(--e-2); }
    .mapeo li { display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-1) var(--e-3); padding-bottom: var(--e-2); border-bottom: 1px dashed var(--borde); }
    .opcion { flex: 1 1 12rem; font-weight: 600; overflow-wrap: anywhere; }
    .mapeo select { flex: 1 1 12rem; min-width: 0; }
    .otro-dia { flex-basis: 100%; }
    .casilla { display: flex; align-items: flex-start; gap: var(--e-2); font-size: 0.875rem; }
    .casilla input { width: 1.1rem; height: 1.1rem; margin-top: 0.1rem; accent-color: var(--tinta); }
  `,
})
export class Aprobar {
  private readonly api = inject(CampanasApi);

  readonly variante = input.required<VarianteDetalle>();
  /** El día al que está atada la campaña, o `null`. */
  readonly diaCampana = input<string | null>(null);
  /** El evento de la campaña, para decir a cuál registra el HTML final. */
  readonly evento = input<{ nombre: string; slug: string } | null>(null);
  readonly cambio = output<void>();

  protected readonly llano = motivoLlano;
  protected readonly mapeo = signal<OpcionMapeo[]>([]);
  protected readonly confirmoManual = signal(false);
  protected readonly guardandoMapeo = signal(false);
  protected readonly aprobando = signal(false);
  protected readonly descargando = signal(false);
  protected readonly copiando = signal(false);
  protected readonly aprobacion = signal<Aprobacion | null>(null);
  /** Lo que devolvió el 409 del servidor, si pasó algo que la consola no vio venir. */
  private readonly motivosServidor = signal<MotivoBloqueo[]>([]);
  protected readonly aviso = signal<{ texto: string; malo: boolean } | null>(null);

  protected readonly mapeoListo = computed(() => this.mapeo().every((m) => !!m.diaEventoId));
  protected readonly mapeoCambiado = computed(
    () => JSON.stringify(this.mapeo()) !== JSON.stringify(mapeoEditable(this.variante())) || this.mapeo().some((m) => !m.confirmado),
  );
  protected readonly yaAprobadaLaVigente = computed(() => {
    const v = this.variante();
    return v.versionAprobada !== null && v.versionAprobada === v.versionVigente;
  });
  protected readonly motivos = computed(() => {
    const locales = motivosPendientes(this.variante(), this.diaCampana(), this.confirmoManual());
    return [...new Set([...locales, ...this.motivosServidor()])];
  });
  protected readonly endpoint = computed(() => this.aprobacion()?.endpointRegistro ?? this.variante().endpointRegistro ?? null);
  /** La vigente es un sitio del generador: se aprueba y se publica, no se descarga. */
  protected readonly esSitio = computed(() => {
    const v = this.variante();
    return !!v.versiones.find(x => x.numero === v.versionVigente)?.sitio;
  });
  protected readonly aprobadaEsSitio = computed(() => {
    const v = this.variante();
    return !!v.versiones.find(x => x.numero === v.versionAprobada)?.sitio;
  });
  /** El link de los anuncios: el de la «Ruta URL» si la tiene; si no, `/l/<código>/` en el dominio del CRM. */
  protected readonly urlPublica = computed(() => this.variante().enlacePropio
    || `${location.origin}${this.aprobacion()?.urlPublica ?? `/l/${this.variante().codigo}/`}`);
  protected readonly cors = computed(() => this.aprobacion()?.corsRecordatorio || RECORDATORIO_CORS);

  constructor() {
    effect(() => {
      this.mapeo.set(mapeoEditable(this.variante()));
      this.motivosServidor.set([]);
    });
  }

  protected valor(e: Event): string {
    return (e.target as HTMLSelectElement).value;
  }

  protected marcado(e: Event): boolean {
    return (e.target as HTMLInputElement).checked;
  }

  protected dia(d: DiaEventoCampana): string {
    return `${formatoDia(d.fecha)} · ${d.inicio}`;
  }

  /** Opción del formulario → día del evento, tal como lo lleva el HTML final. */
  protected readonly destinos = computed(() => {
    const v = this.variante();
    if (!v.opciones.length) {
      const d = this.diaCampana();
      return d ? [{ etiqueta: 'Formulario sin selector', dia: this.diaDeId(d) }] : [];
    }
    return v.mapeo
      .filter((m) => m.confirmado && m.diaEventoId)
      .map((m) => ({ etiqueta: m.etiqueta, dia: this.diaDeId(m.diaEventoId!) }));
  });

  protected diaDeId(id: string): string {
    const d = this.variante().diasEvento.find((x) => x.id === id);
    return d ? formatoDia(d.fecha) : 'día de la campaña';
  }

  protected porcentaje(confianza: number): string {
    return `${Math.round(confianza * 100)} %`;
  }

  protected elegirDia(i: number, diaEventoId: string): void {
    this.mapeo.update((l) => l.map((m, j) => (j === i ? { ...m, diaEventoId: diaEventoId || null, confirmado: false } : m)));
  }

  protected async confirmarMapeo(): Promise<void> {
    const opciones = this.mapeo().map((m) => ({ ...m, confirmado: true }));
    this.guardandoMapeo.set(true);
    try {
      await this.api.guardarMapeo(this.variante().id, opciones);
      this.mapeo.set(opciones);
      this.aviso.set({ texto: 'Días confirmados.', malo: false });
      this.cambio.emit();
    } catch (e) {
      this.aviso.set({ texto: errorLegible(e, 'No se pudo guardar el mapeo.'), malo: true });
    } finally {
      this.guardandoMapeo.set(false);
    }
  }

  protected async aprobar(): Promise<void> {
    const v = this.variante();
    this.aprobando.set(true);
    this.aviso.set(null);
    try {
      const r = await this.api.aprobar(v.id, this.confirmoManual());
      this.aprobacion.set(r);
      if (r.urlPublica) {
        this.aviso.set({ texto: `Aprobada la v${r.version}. Ya está publicada en ${v.enlacePropio || location.origin + r.urlPublica}`, malo: false });
        this.cambio.emit();
        return;
      }
      this.aviso.set({ texto: `Aprobada la v${r.version}. Descargando el HTML final…`, malo: false });
      this.cambio.emit();
      await this.descargar();
    } catch (e) {
      if (e instanceof AprobacionBloqueada) {
        this.motivosServidor.set(e.motivos);
        this.aviso.set({ texto: 'El CRM no dejó aprobar todavía: revisa la lista de arriba.', malo: true });
      } else {
        this.aviso.set({ texto: errorLegible(e, 'No se pudo aprobar.'), malo: true });
      }
    } finally {
      this.aprobando.set(false);
    }
  }

  protected async descargar(): Promise<void> {
    this.descargando.set(true);
    try {
      const { blob, nombre } = await this.api.htmlFinal(this.variante().id);
      guardarArchivo(blob, nombre);
      this.aviso.set({ texto: `Descargado: ${nombre}.`, malo: false });
    } catch (e) {
      this.aviso.set({ texto: errorLegible(e, 'No se pudo descargar el HTML final. Inténtalo de nuevo.'), malo: true });
    } finally {
      this.descargando.set(false);
    }
  }

  /** La misma página final que la descarga, al portapapeles: se pega directo en el bloque HTML de Systeme.io. */
  protected async copiarPagina(): Promise<void> {
    this.copiando.set(true);
    try {
      await copiarAlPortapapeles(this.api.htmlFinal(this.variante().id).then((r) => r.blob.text()));
      this.aviso.set({
        texto: `Página final (v${this.variante().versionAprobada}) copiada. Pégala en el bloque de código de Systeme.io.`,
        malo: false,
      });
    } catch (e) {
      this.aviso.set({
        texto: errorLegible(e, 'No se pudo copiar la página final: descárgala y copia su contenido.'),
        malo: true,
      });
    } finally {
      this.copiando.set(false);
    }
  }

  protected async copiar(texto: string): Promise<void> {
    try {
      await navigator.clipboard.writeText(texto);
      this.aviso.set({ texto: 'Endpoint copiado.', malo: false });
    } catch {
      this.aviso.set({ texto: 'No se pudo copiar: selecciónalo y cópialo a mano.', malo: true });
    }
  }
}

/**
 * Copia un texto que todavía se está pidiendo al servidor. Con `ClipboardItem` la copia queda atada al clic aunque
 * el texto llegue después (Safari la rechaza si se espera antes); sin él, se espera y se usa `writeText`.
 */
export async function copiarAlPortapapeles(texto: Promise<string>): Promise<void> {
  if (typeof ClipboardItem !== 'undefined' && navigator.clipboard?.write) {
    try {
      const blob = texto.then((t) => new Blob([t], { type: 'text/plain' }));
      await navigator.clipboard.write([new ClipboardItem({ 'text/plain': blob })]);
      return;
    } catch {
      // Un navegador que no acepta la promesa dentro del ClipboardItem: se reintenta con el texto ya listo.
    }
  }
  await navigator.clipboard.writeText(await texto);
}
