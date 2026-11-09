import { Component, computed, effect, inject, input, output, signal } from '@angular/core';
import { CampanasApi, VarianteDetalle, enlaceDelAnuncio, normalizarRutaUrl } from '../../core/campanas/campanas-api';
import { errorLegible } from '../../core/eventos/gestion-eventos';

/**
 * La «Ruta URL» de una landing, como en Systeme.io: `https://<dominio de landings>/<ruta>` abre su versión
 * aprobada (deploy/landings-subdominio.md). Con varios dominios conectados, el prefijo es un selector: la landing solo
 * se abre en el que elija. Se escribe libre y el CRM la deja sin tildes, en minúsculas y con
 * guiones; aquí se muestra cómo quedará mientras se escribe. El link de siempre (`/l/<código>/`) sigue valiendo.
 *
 * Sin subdominio configurado se puede guardar igual: queda lista para cuando se conecte. Vale también para una landing
 * pegada o subida como un solo archivo: se abre su página final, la misma que se copia para Systeme.io.
 */
@Component({
  selector: 'app-ruta-url',
  template: `
    <div class="cabecera">
      <h3>Enlace de la landing</h3>
    </div>
    <label class="campo">
      <span class="etiqueta">Ruta URL</span>
      <span class="ruta">
        @if (dominios().length > 1) {
          <select class="prefijo" [value]="elegido()" (change)="elegido.set(valorSelect($event))"
                  aria-label="Dominio de la landing" [disabled]="archivada() || guardando()">
            @for (d of dominios(); track d) { <option [value]="d" [selected]="d === elegido()">https://{{ d }}/</option> }
          </select>
        } @else {
          <span class="prefijo" [attr.title]="dominio() ? null : 'El subdominio de las landings todavía no está conectado'">{{ prefijo() }}</span>
        }
        <input [value]="texto()" (input)="texto.set(valor($event))" (keydown.enter)="$event.preventDefault(); guardar()"
               maxlength="200" placeholder="sistema-de-alto-rendimiento" aria-label="Ruta URL de la landing"
               [disabled]="archivada() || guardando()" />
      </span>
      @if (texto().trim() && normalizada() !== texto().trim()) {
        <small class="muted">Se guardará como <code>{{ normalizada() || '—' }}</code></small>
      }
      <small class="muted">Así queda el link de los anuncios, como en Systeme.io. Abre la versión aprobada de esta landing;
        al aprobar otra, el mismo link pasa a mostrarla.</small>
    </label>

    @if (hechaAfuera()) {
      <p class="caja aviso">Esta landing se hizo afuera: en este link se abre la misma página final que copias para
        Systeme.io, con el registro y la medición. Lo que depende de Systeme.io (su pago, sus ventanas emergentes o sus
        contadores) puede no funcionar aquí: ábrela y revísala antes de ponerla en un anuncio.</p>
    }

    <span class="acciones">
      @if (cambiada()) {
        <button type="button" class="primary" (click)="guardar()" [disabled]="guardando() || (!!texto().trim() && !normalizada())">
          {{ guardando() ? 'Guardando…' : normalizada() ? 'Guardar ruta' : 'Quitar ruta' }}</button>
      } @else if (variante().enlacePropio; as link) {
        <button type="button" (click)="copiar(link)">{{ copiado() ? 'Copiado ✓' : 'Copiar enlace' }}</button>
        <a class="boton-enlace" [href]="link" target="_blank" rel="noopener">Abrir</a>
      }
    </span>

    @if (variante().rutaUrl && !dominio() && !cambiada()) {
      <p class="caja aviso">Ruta guardada. Se abrirá en cuanto se conecte el subdominio de las landings; mientras tanto,
        usa el link de siempre.</p>
    }
    <p class="muted siempre">Link de siempre: <code>{{ deSiempre() }}</code></p>
    <p class="mensaje" aria-live="polite">@if (aviso(); as a) { <span [class.error]="a.malo">{{ a.texto }}</span> }</p>
  `,
  styleUrl: './campanas.css',
  styles: `
    :host { display: flex; flex-direction: column; gap: var(--e-2); }
    .ruta { display: flex; align-items: stretch; min-width: 0; border: 1px solid var(--borde-fuerte); border-radius: var(--r-sm); overflow: hidden; }
    .prefijo { display: flex; align-items: center; padding: 0 var(--e-2); background: var(--superficie-2); color: var(--texto-sec);
      border-right: 1px solid var(--borde); white-space: nowrap; overflow: hidden; text-overflow: ellipsis; max-width: 55%; }
    select.prefijo { border: 0; border-radius: 0; font: inherit; cursor: pointer; }
    .ruta input { flex: 1 1 10rem; min-width: 0; border: 0; border-radius: 0; }
    .siempre code { overflow-wrap: anywhere; }
  `,
})
export class RutaUrl {
  private readonly api = inject(CampanasApi);

  readonly variante = input.required<VarianteDetalle>();
  /** La landing ya guardada con su ruta nueva. */
  readonly guardada = output<VarianteDetalle>();

  protected readonly texto = signal('');
  protected readonly guardando = signal(false);
  protected readonly copiado = signal(false);
  protected readonly aviso = signal<{ texto: string; malo: boolean } | null>(null);

  /** El dominio elegido en el selector (solo cuenta con más de uno conectado). */
  protected readonly elegido = signal('');

  protected readonly dominios = computed(() => this.variante().dominiosLandings ?? []);
  protected readonly dominio = computed(() => (this.dominios().length > 1 ? this.elegido() : null) || this.variante().dominioLandings || null);
  protected readonly prefijo = computed(() => `https://${this.dominio() ?? 'subdominio-por-conectar'}/`);
  protected readonly normalizada = computed(() => normalizarRutaUrl(this.texto()));
  /** Cambió la ruta, o el dominio de una ruta que se queda. */
  protected readonly cambiada = computed(() => this.normalizada() !== (this.variante().rutaUrl ?? '')
    || (this.dominios().length > 1 && !!this.normalizada() && this.elegido() !== (this.variante().dominioLandings ?? '')));
  protected readonly archivada = computed(() => this.variante().estado === 'ARCHIVADA');
  protected readonly deSiempre = computed(() => enlaceDelAnuncio({ codigo: this.variante().codigo }));
  /**
   * Aprobada y hecha afuera (pegada o subida como un solo archivo): el CRM la sirve igual, en /l/ y por ruta, con su
   * página final; lo propio de Systeme.io puede no funcionar fuera de Systeme.io.
   */
  protected readonly hechaAfuera = computed(() => {
    const v = this.variante();
    return v.versionAprobada !== null && !v.versiones.find((x) => x.numero === v.versionAprobada)?.sitio;
  });

  constructor() {
    effect(() => {
      const v = this.variante();
      this.texto.set(v.rutaUrl ?? '');
      this.elegido.set(v.dominioLandings ?? v.dominiosLandings?.[0] ?? '');
      this.copiado.set(false);
    });
  }

  protected valor(e: Event): string {
    return (e.target as HTMLInputElement).value;
  }

  protected valorSelect(e: Event): string {
    return (e.target as HTMLSelectElement).value;
  }

  protected async guardar(): Promise<void> {
    if (!this.cambiada() || this.guardando()) return;
    const ruta = this.normalizada() || null;
    this.guardando.set(true);
    try {
      const v = await this.api.fijarRutaUrl(this.variante().id, ruta,
        ruta && this.dominios().length > 1 ? this.elegido() || null : null);
      this.aviso.set({ texto: v.rutaUrl ? `Ruta guardada: ${v.enlacePropio ?? this.prefijo() + v.rutaUrl}` : 'Ruta quitada.', malo: false });
      this.guardada.emit(v);
    } catch (e) {
      this.aviso.set({ texto: e instanceof Error && e.message ? e.message : errorLegible(e, 'No se pudo guardar la ruta.'), malo: true });
    } finally {
      this.guardando.set(false);
    }
  }

  protected async copiar(link: string): Promise<void> {
    try {
      await navigator.clipboard.writeText(link);
      this.copiado.set(true);
    } catch {
      this.aviso.set({ texto: `No se pudo copiar: ${link}`, malo: true });
    }
  }
}
