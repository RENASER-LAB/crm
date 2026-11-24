import { Component, computed, effect, inject, input, output, signal } from '@angular/core';
import { DomSanitizer } from '@angular/platform-browser';
import { guardarArchivo } from '../../core/campanas/campanas-api';
import { svgDe } from '../../core/qr/qr-svg';
import { enlaceCampanaPorWhatsApp, errorDeFrase, saludoPorDefecto } from '../../shared/whatsapp';

/**
 * El enlace de WhatsApp de una campaña o de una variante (FR-025, spec 037 R3): abre el chat del bot
 * con la «frase de entrada» que marketing edita, sin código visible. El bot reconoce la campaña por
 * esa frase, así que debe ser única. Botones para copiar el enlace y para ver o descargar el
 * QR (el mismo generador que las entradas, `core/qr`).
 */
@Component({
  selector: 'app-enlace-whatsapp',
  template: `
    <div class="cabecera">
      <h3>{{ titulo() }}</h3>
    </div>
    <label class="campo">
      <span class="etiqueta">Frase de entrada</span>
      <input [value]="saludo()" (input)="saludo.set(valor($event))" maxlength="200"
             [attr.aria-label]="'Frase de entrada de ' + nombre()"
             [attr.aria-invalid]="errorFrase() ? 'true' : null" />
      <small class="muted">Escríbela única: el bot reconoce la campaña por esta frase.</small>
    </label>
    @if (errorFrase(); as e) { <p class="error" role="alert">{{ e }}</p> }
    @for (a of avisos(); track a) { <p class="choque" role="status">{{ a }}</p> }
    <span class="acciones">
      <button type="button" (click)="copiar()">{{ copiado() ? 'Copiado ✓' : 'Copiar enlace' }}</button>
      <button type="button" (click)="verQr.set(!verQr())" [attr.aria-expanded]="verQr()">{{ verQr() ? 'Ocultar QR' : 'Ver QR' }}</button>
      @if (cambiado()) {
        <button type="button" class="primary" [disabled]="!!errorFrase()" (click)="guardar.emit(saludoParaGuardar())">Guardar frase</button>
      }
    </span>
    @if (verQr()) {
      <div class="qr">
        <div class="qr-codigo" [innerHTML]="qr()"></div>
        <button type="button" class="enlace" (click)="descargarQr()">Descargar QR (SVG)</button>
      </div>
    }
    <p class="mensaje" aria-live="polite">@if (aviso()) { <span class="error">{{ aviso() }}</span> }</p>
  `,
  styleUrl: './campanas.css',
  styles: `
    :host { display: flex; flex-direction: column; gap: var(--e-2); }
    .campo input { width: 100%; min-width: 0; }
    .choque { margin: 0; color: var(--aviso-texto, var(--texto)); }
    .qr { display: flex; flex-direction: column; align-items: flex-start; gap: var(--e-1); }
    .qr-codigo { width: min(12rem, 100%); padding: var(--e-2); background: #fff; border: 1px solid var(--borde); border-radius: var(--r-sm); }
  `,
})
export class EnlaceWhatsApp {
  private readonly sanitizer = inject(DomSanitizer);

  readonly codigo = input.required<string>();
  /** Nombre de la campaña o la variante: da el saludo por defecto. */
  readonly nombre = input.required<string>();
  /** El saludo guardado (`saludoWa`), o `null` si nunca se editó. */
  readonly saludoGuardado = input<string | null>(null);
  readonly titulo = input('Enlace de WhatsApp');
  /** Avisos del backend al guardar (la frase choca con otra campaña). */
  readonly avisos = input<readonly string[]>([]);
  /** `null`: volver al saludo por defecto. */
  readonly guardar = output<string | null>();

  protected readonly saludo = signal('');
  protected readonly verQr = signal(false);
  protected readonly copiado = signal(false);
  protected readonly aviso = signal<string | null>(null);
  protected readonly errorFrase = computed(() => errorDeFrase(this.saludo()));

  protected readonly enlace = computed(() => enlaceCampanaPorWhatsApp(this.saludo()));
  protected readonly qr = computed(() =>
    // Lo genera `svgDe` a partir del enlace, no de algo que escriba alguien de fuera.
    this.sanitizer.bypassSecurityTrustHtml(svgDe(this.enlace(), { nivel: 'M', titulo: `QR de WhatsApp de ${this.nombre()}` })),
  );
  private readonly porDefecto = computed(() => saludoPorDefecto(this.nombre()));
  protected readonly cambiado = computed(() => this.saludo().trim() !== (this.saludoGuardado() ?? this.porDefecto()));

  constructor() {
    effect(() => {
      this.saludo.set(this.saludoGuardado() ?? this.porDefecto());
      this.copiado.set(false);
    });
  }

  protected valor(e: Event): string {
    return (e.target as HTMLInputElement).value;
  }

  protected saludoParaGuardar(): string | null {
    const t = this.saludo().trim();
    return t && t !== this.porDefecto() ? t : null;
  }

  protected async copiar(): Promise<void> {
    try {
      await navigator.clipboard.writeText(this.enlace());
      this.copiado.set(true);
      this.aviso.set(null);
    } catch {
      this.aviso.set('No se pudo copiar: ' + this.enlace());
    }
  }

  protected descargarQr(): void {
    const svg = svgDe(this.enlace(), { nivel: 'M' });
    guardarArchivo(new Blob([svg], { type: 'image/svg+xml' }), `whatsapp-${this.codigo()}.svg`);
  }
}
