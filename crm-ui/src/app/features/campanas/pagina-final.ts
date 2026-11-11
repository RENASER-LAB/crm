import { Component, computed, inject, input, signal } from '@angular/core';
import { CampanasApi, VarianteDetalle, guardarArchivo } from '../../core/campanas/campanas-api';
import { errorLegible } from '../../core/eventos/gestion-eventos';
import { formatoDia } from '../../shared/fechas';

export const RECORDATORIO_CORS =
  'Antes de ponerla en un anuncio, pide al equipo técnico que habilite el sitio donde la publiques: ' +
  'si no, el navegador no deja que el registro llegue al CRM.';

/**
 * La página final de una landing subida, lo último del recorrido: se copia (o se descarga) cuando ya se aprobó la
 * versión y se revisó la medición, para pegarla en el bloque de código de Systeme.io.
 *
 * Siempre lleva la medición del CRM: el Pixel y las etapas no van dentro, el guion los lee del CRM en cada visita.
 * Elegirlos o cambiarlos después de pegarla no pide volver a copiarla.
 *
 * Los sitios del generador de landings no pasan por aquí: se publican en el CRM (ver `Aprobar`).
 */
@Component({
  selector: 'app-pagina-final',
  template: `
    @let v = variante();
    @if (!enPasos()) { <h3>La página final para Systeme.io</h3> }
    @if (v.versionAprobada === null) {
      <p class="caja">Aparece aquí cuando apruebes una versión en el Paso 3.</p>
    } @else {
      @if (!enPasos()) {
        <p class="ayuda">Cópiala cuando hayas terminado de revisar todo. Pégala en el bloque de código de Systeme.io, en lugar
          de todo lo que tenía.</p>
      }
      @if (v.versionVigente && v.versionVigente > v.versionAprobada) {
        <p class="caja aviso">La página final sigue siendo la v{{ v.versionAprobada }} hasta que apruebes la
          v{{ v.versionVigente }}.</p>
      }
      <span class="acciones">
        <button type="button" class="primary" (click)="copiarPagina()" [disabled]="copiando()">
          {{ copiando() ? 'Copiando…' : enPasos() ? 'Copiar código final' : 'Copiar la página final (v' + v.versionAprobada + ')' }}</button>
        <button type="button" (click)="descargar()" [disabled]="descargando()">
          {{ descargando() ? 'Preparando…' : 'Descargar' }}</button>
      </span>

      @if (!enPasos() && v.endpointRegistro; as ep) {
        <!-- Lo que la página final trae dentro, a la vista: a qué evento y a qué día registra cada opción. -->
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
            <dt>Atribución</dt>
            <dd>código <code>{{ v.codigo }}</code> · versión {{ v.versionAprobada }} · más las UTM del anuncio</dd>
            @if (v.medicion; as m) {
              <dt>Medición</dt>
              <dd>
                @if (m.configurada) {
                  La página final lleva el código de medición. Las etapas y el Pixel se leen del CRM en cada visita.
                } @else {
                  La página final ya lleva el código de medición, pero todavía no elegiste las etapas ni el Pixel:
                  guárdalos en «Medición en Meta y en el CRM» cuando quieras, sin volver a copiar la página.
                }
              </dd>
            }
          </dl>
        </div>
      }
      @if (!enPasos()) { <p class="caja aviso">{{ RECORDATORIO_CORS }}</p> }
    }
    <p class="mensaje" aria-live="polite">@if (aviso(); as a) { <span [class.error]="a.malo">{{ a.texto }}</span> }</p>
  `,
  styleUrl: './campanas.css',
  styles: `
    :host { display: flex; flex-direction: column; gap: var(--e-2); }
    :host > h3 { margin: 0; }
    .vinculo { padding: var(--e-3) var(--e-4); border: 1px solid var(--borde); border-radius: var(--r-md); background: var(--superficie-2); }
    .vinculo h3 { margin: 0 0 var(--e-2); font-size: 0.9375rem; }
    .vinculo dl { display: grid; grid-template-columns: max-content minmax(0, 1fr); gap: var(--e-2) var(--e-3); margin: 0; font-size: 0.875rem; }
    .vinculo dt { color: var(--texto-sec); font-weight: 600; }
    .vinculo dd { margin: 0; min-width: 0; }
    .vinculo dd.copiar { display: flex; gap: var(--e-2); }
    .vinculo dd.copiar input { flex: 1; min-width: 0; font-family: var(--mono, monospace); font-size: 0.875rem; }
    .destinos { margin: 0; padding: 0; list-style: none; display: flex; flex-direction: column; gap: 0.2rem; }
    .destinos li { display: flex; flex-wrap: wrap; align-items: baseline; gap: 0.4rem; }
    @media (max-width: 640px) { .vinculo dl { grid-template-columns: 1fr; gap: 0.15rem; } .vinculo dt { margin-top: var(--e-2); } }
  `,
})
export class PaginaFinal {
  private readonly api = inject(CampanasApi);

  readonly variante = input.required<VarianteDetalle>();
  /** El día al que está atada la campaña, o `null`: sin selector en la página, todos van a ese día. */
  readonly diaCampana = input<string | null>(null);
  /** El evento de la campaña, para decir a cuál registra la página final. */
  readonly evento = input<{ nombre: string; slug: string } | null>(null);
  /**
   * Dentro del paso 5 de la spec 033: solo «Copiar código final» (y descargar). El dominio ya se comprobó en el paso 4,
   * así que sobra el recordatorio de habilitarlo.
   */
  readonly enPasos = input(false);

  protected readonly RECORDATORIO_CORS = RECORDATORIO_CORS;
  protected readonly descargando = signal(false);
  protected readonly copiando = signal(false);
  protected readonly aviso = signal<{ texto: string; malo: boolean } | null>(null);

  /** Opción del formulario → día del evento, tal como lo lleva la página final. */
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

  private diaDeId(id: string): string {
    const d = this.variante().diasEvento.find((x) => x.id === id);
    return d ? formatoDia(d.fecha) : 'día de la campaña';
  }

  protected async descargar(): Promise<void> {
    this.descargando.set(true);
    try {
      const { blob, nombre } = await this.api.htmlFinal(this.variante().id);
      guardarArchivo(blob, nombre);
      this.aviso.set({ texto: `Descargado: ${nombre}.`, malo: false });
    } catch (e) {
      this.aviso.set({ texto: errorLegible(e, 'No se pudo descargar la página final. Inténtalo de nuevo.'), malo: true });
    } finally {
      this.descargando.set(false);
    }
  }

  /** La misma página final que la descarga, al portapapeles: se pega directo en el bloque de código de Systeme.io. */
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
      this.aviso.set({ texto: 'Dirección copiada.', malo: false });
    } catch {
      this.aviso.set({ texto: 'No se pudo copiar: selecciónala y cópiala a mano.', malo: true });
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
