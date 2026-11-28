import { DatePipe } from '@angular/common';
import { Component, computed, effect, inject, input, signal, untracked } from '@angular/core';
import { AgenteApi, leerErrorAgente } from '../../core/agente/agente-api';
import { AgenteMarca as DatosAgente, LIMITE_INSTRUCCIONES, TEXTOS_AGENTE } from '../../core/agente/agente-modelos';
import { Marca } from '../../core/marcas/marcas';
import { Etiqueta } from '../../shared/ui/etiqueta';
import { OpcionPestana, Pestanas } from '../../shared/ui/pestanas';
import { DocumentosMarca } from './documentos-marca';

/** Texto de ejemplo, neutro: no nombra ninguna marca, precio ni enlace. */
export const EJEMPLO_INSTRUCCIONES =
  'Quiénes somos y qué ofrecemos.\nCómo hablamos con quien escribe (tono, trato).\nQué nunca debemos prometer.\nCuándo pasar la conversación al equipo.';

/** Cómo se ve un texto con las variables ya puestas (solo para la vista previa de la consola). */
export function vistaPrevia(texto: string, marca: string): string {
  return texto.replaceAll('{nombre}', 'Ana').replaceAll('{marca}', marca).replaceAll('{asistente}', 'el asistente');
}

/**
 * Pestaña «Agente» de una marca (spec 041, R10): sus instrucciones con versiones y sus documentos. Guardar crea una versión
 * nueva; «Volver a esta versión» crea otra que es copia, así que nada se pierde. Sin instrucciones el agente no atiende.
 */
@Component({
  selector: 'app-agente-marca',
  imports: [DatePipe, Etiqueta, Pestanas, DocumentosMarca],
  template: `
    <section aria-labelledby="t-agente">
      <h2 id="t-agente">Agente con IA</h2>
      <app-pestanas [opciones]="opciones" etiqueta="Agente con IA" variante="subrayado" [(seleccionada)]="pestana">
        @if (pestana() === 'documentos') {
          <app-documentos-marca [marca]="marca()" />
        } @else {
          <div class="card bloque">
            @if (cargando() && !datos()) {
              <p class="muted" role="status">Cargando el agente…</p>
            } @else if (errorCarga()) {
              <div class="fila"><p role="alert">{{ errorCarga() }}</p><button type="button" (click)="cargar()">Reintentar</button></div>
            } @else {
              @if (!tiene()) {
                <p class="aviso" id="sin-instrucciones" role="status">Sin instrucciones: el agente no atiende los números de esta marca.</p>
              }
              <form (submit)="$event.preventDefault(); guardar()" aria-label="Instrucciones del agente">
                <label class="campo">
                  <span class="etiqueta">Instrucciones</span>
                  <textarea name="instrucciones" rows="8" [maxLength]="limite" [value]="instrucciones()" [disabled]="bloqueado()"
                            [placeholder]="ejemplo" (input)="instrucciones.set($any($event.target).value)"></textarea>
                  <small class="muted contador" [class.excede]="instrucciones().length > limite">{{ instrucciones().length }} / {{ limite }}</small>
                </label>
                <details>
                  <summary>Textos fijos del agente</summary>
                  @for (t of textos; track t.clave) {
                    <label class="campo">
                      <span class="etiqueta">{{ t.etiqueta }}</span>
                      <input type="text" [name]="'texto-' + t.clave" maxlength="400" [value]="valoresTexto()[t.clave] ?? ''" [disabled]="bloqueado()"
                             [placeholder]="t.ejemplo" (input)="poner(t.clave, $any($event.target).value)" />
                      @if (previa(t.clave); as p) { <small class="muted" [attr.data-previa]="t.clave">Se verá: {{ p }}</small> }
                    </label>
                  }
                  <small class="muted">Variables: {{ '{nombre}' }}, {{ '{marca}' }} y {{ '{asistente}' }}.</small>
                </details>
                @if (error(); as e) { <p class="error" role="alert">{{ e }}</p> }
                @if (aviso(); as a) { <p class="ok" role="status">{{ a }}</p> }
                <div class="acciones">
                  <button type="submit" class="primary" [disabled]="bloqueado() || !cambiado() || instrucciones().length > limite">
                    {{ ocupado() ? 'Guardando…' : 'Guardar como versión nueva' }}
                  </button>
                  @if (marca().archivada) { <span class="muted">La marca está archivada: restáurala para cambiar su agente.</span> }
                </div>
              </form>

              @if (datos()?.versiones?.length) {
                <h3>Versiones</h3>
                <ul class="versiones" aria-label="Versiones de las instrucciones">
                  @for (v of datos()!.versiones; track v.version) {
                    <li [attr.data-version]="v.version">
                      <span><b>Versión {{ v.version }}</b>
                        <span class="muted"> · {{ v.creadaPor }} · {{ v.creadaEn | date: 'short' }}
                          @if (v.restauradaDe) { · copia de la {{ v.restauradaDe }} }</span></span>
                      @if (v.version === datos()!.version) {
                        <app-etiqueta texto="Vigente" tono="ok" />
                      } @else if (confirmando() === v.version) {
                        <span class="acciones" role="group" aria-label="Confirmar">
                          <span>¿Volver a la versión {{ v.version }}?</span>
                          <button type="button" (click)="confirmando.set(null)" [disabled]="ocupado()">No</button>
                          <button type="button" class="primary" (click)="volver(v.version)" [disabled]="ocupado()">Sí, volver</button>
                        </span>
                      } @else {
                        <button type="button" (click)="confirmando.set(v.version)" [disabled]="bloqueado()">Volver a esta versión</button>
                      }
                    </li>
                  }
                </ul>
              }
            }
          </div>
        }
      </app-pestanas>
    </section>
  `,
  styles: `
    :host { display: block; margin-top: var(--e-5); }
    h2 { font-size: 1.05rem; margin: 0 0 var(--e-2); }
    h3 { font-size: 0.95rem; margin: var(--e-3) 0 0; }
    .bloque { display: grid; gap: var(--e-3); padding: var(--e-4); }
    p { margin: 0; }
    form { display: grid; gap: var(--e-3); }
    .campo { display: grid; gap: 0.25rem; min-width: 0; margin-top: var(--e-2); }
    .contador { justify-self: end; font-variant-numeric: tabular-nums; }
    .contador.excede, .error { color: var(--peligro); }
    .ok { color: var(--ok-texto); }
    .aviso { color: var(--aviso-texto); }
    .acciones, .fila { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; }
    .versiones { list-style: none; margin: 0; padding: 0; display: grid; }
    .versiones li { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: center; justify-content: space-between;
                    padding: var(--e-2) 0; border-top: 1px solid var(--borde); }
    .versiones li:first-child { border-top: 0; }
    summary { cursor: pointer; font-weight: 550; }
  `,
})
export class AgenteMarca {
  private readonly api = inject(AgenteApi);

  readonly marca = input.required<Marca>();

  protected readonly opciones: OpcionPestana[] = [
    { valor: 'instrucciones', etiqueta: 'Instrucciones' },
    { valor: 'documentos', etiqueta: 'Documentos' },
  ];
  protected readonly pestana = signal<string | undefined>('instrucciones');
  protected readonly limite = LIMITE_INSTRUCCIONES;
  protected readonly ejemplo = EJEMPLO_INSTRUCCIONES;
  protected readonly textos = TEXTOS_AGENTE;

  protected readonly datos = signal<DatosAgente | null>(null);
  protected readonly instrucciones = signal('');
  protected readonly valoresTexto = signal<Record<string, string>>({});
  protected readonly cargando = signal(true);
  protected readonly errorCarga = signal<string | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<string | null>(null);
  protected readonly ocupado = signal(false);
  protected readonly confirmando = signal<number | null>(null);

  protected readonly tiene = computed(() => !!this.datos()?.version && !!this.datos()?.instrucciones.trim());
  protected readonly bloqueado = computed(() => this.ocupado() || this.marca().archivada);
  protected readonly cambiado = computed(() => {
    const d = this.datos();
    if (!d) return false;
    return this.instrucciones() !== d.instrucciones || JSON.stringify(this.limpios(this.valoresTexto())) !== JSON.stringify(this.limpios(d.textos));
  });

  constructor() {
    effect(() => {
      const id = this.marca().id;
      untracked(() => void this.cargar(id));
    });
  }

  private limpios(t: Record<string, string>): [string, string][] {
    return TEXTOS_AGENTE.map((x) => [x.clave, (t[x.clave] ?? '').trim()]);
  }

  protected async cargar(id: string = this.marca().id): Promise<void> {
    this.cargando.set(true);
    this.errorCarga.set(null);
    try {
      this.poner_datos(await this.api.instrucciones(id));
    } catch (e) {
      this.errorCarga.set(leerErrorAgente(e, 'No pudimos cargar el agente de la marca.').message);
    } finally {
      this.cargando.set(false);
    }
  }

  private poner_datos(d: DatosAgente): void {
    this.datos.set(d);
    this.instrucciones.set(d.instrucciones);
    this.valoresTexto.set({ ...d.textos });
  }

  protected poner(clave: string, valor: string): void {
    this.valoresTexto.update((t) => ({ ...t, [clave]: valor }));
  }

  protected previa(clave: string): string | null {
    const t = this.valoresTexto()[clave] ?? '';
    return t.includes('{') ? vistaPrevia(t, this.marca().nombre) : null;
  }

  protected async guardar(): Promise<void> {
    const d = this.datos();
    if (!d || this.bloqueado()) return;
    await this.ejecutar(
      () => this.api.guardar(this.marca().id, { instrucciones: this.instrucciones(), textos: this.valoresTexto(), versionBase: d.version }),
      'Guardado como versión nueva.',
    );
  }

  protected async volver(n: number): Promise<void> {
    this.confirmando.set(null);
    await this.ejecutar(() => this.api.restaurar(this.marca().id, n), `Listo: volvimos a la versión ${n} como versión nueva.`);
  }

  private async ejecutar(accion: () => Promise<DatosAgente>, exito: string): Promise<void> {
    this.ocupado.set(true);
    this.error.set(null);
    this.aviso.set(null);
    try {
      this.poner_datos(await accion());
      this.aviso.set(exito);
    } catch (e) {
      const f = leerErrorAgente(e);
      this.error.set(f.message);
      if (f.conflicto) await this.cargar(); // alguien se adelantó: se muestra la vigente
    } finally {
      this.ocupado.set(false);
    }
  }
}
