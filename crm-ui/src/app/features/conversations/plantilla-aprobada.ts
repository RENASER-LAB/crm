import { Component, OnInit, inject, input, output, signal } from '@angular/core';
import { BandejaApi, ContenidoEnvio, PlantillaDisponible, falloDe } from '../../core/conversaciones/bandeja-api';
import { textoDeFallo } from './presentacion';

export type ContenidoPlantilla = Extract<ContenidoEnvio, { type: 'template' }>;

/** `recordatorio_evento` → `Recordatorio evento`; una variable `1` → `Dato 1`. */
export function nombrePlantilla(nombre: string): string {
  const t = nombre.replace(/[_-]+/g, ' ').trim();
  return t ? t.charAt(0).toUpperCase() + t.slice(1) : nombre;
}
export function nombreVariable(variable: string): string {
  return /^\d+$/.test(variable) ? `Dato ${variable}` : nombrePlantilla(variable);
}

const MARCA = /\{\{\s*([\w.-]+)\s*\}\}/g;

/** El texto con los datos puestos; el que falta se ve como «…». */
export function conValores(texto: string, valores: Record<string, string>): string {
  return texto.replace(MARCA, (_, v: string) => valores[v]?.trim() || '…');
}

/** Si la plantilla saluda por el nombre («Hola {{1}}») o pide un dato que se llama así, ya va puesto. */
export function datosConocidos(p: PlantillaDisponible, nombre: string | null): Record<string, string> {
  const primero = nombre?.trim().split(/\s+/)[0];
  if (!primero) return {};
  const saludo = p.texto?.match(/hola,?\s*\{\{\s*([\w.-]+)\s*\}\}/i)?.[1];
  const variable = p.variables.find((v) => v === saludo || /^nombre$/i.test(v));
  return variable ? { [variable]: primero } : {};
}

/**
 * Escribir con la ventana de 24 horas cerrada (specs 011 y 052): WhatsApp solo deja mandar una plantilla aprobada. Cada una se
 * ve con el texto que leerá la persona y sus datos ya puestos. Son las del número al que escribió: cada número tiene las suyas.
 *
 * No envía nada por su cuenta: entrega el contenido a `responder.ts`, que lo manda como cualquier mensaje.
 */
@Component({
  selector: 'app-plantilla-aprobada',
  template: `
    @switch (estado()) {
      @case ('cargando') { <p class="nota" aria-live="polite">Cargando las plantillas aprobadas…</p> }
      @case ('error') {
        <p class="nota mala" role="alert">{{ error() }}</p>
        <button type="button" (click)="cargar()">Volver a intentar</button>
      }
      @default {
        @if (plantillas().length === 0) {
          <p class="nota">Este número no tiene plantillas de atención aprobadas. Pide a quien administra el WhatsApp que apruebe una; si es urgente, llámale.</p>
        } @else {
          <p class="nota">Aprobadas por WhatsApp. Cada envío tiene costo.</p>
          <ul>
            @for (p of plantillas(); track p.name + p.language) {
              <li>
                <h3>{{ nombre(p.name) }}</h3>
                @if (p.texto) { <p class="texto">{{ vista(p) }}</p> }
                <!-- Los datos que ya se saben se leen en el texto: solo se piden los que faltan. -->
                @for (v of pedidas(p); track v) {
                  <label>
                    <span>{{ variable(v) }}</span>
                    <input type="text" [value]="valor(p, v)" (input)="poner(p, v, $event)" [disabled]="bloqueado()" maxlength="1000" />
                  </label>
                }
                <p class="acciones">
                <button type="button" class="primary enviar" (click)="enviar(p)" [disabled]="!lista(p) || bloqueado()">Enviar esta plantilla</button>
                @if (pedidas(p).length < p.variables.length) { <button type="button" class="cambiar" (click)="editar(p)" [disabled]="bloqueado()">Cambiar los datos</button> }
                </p>
              </li>
            }
          </ul>
        }
      }
    }
  `,
  styles: `
    :host { display: grid; gap: 0.625rem; padding: 0 1rem 0.5rem; }
    :host > button { justify-self: start; }
    ul { display: grid; gap: 0.625rem; margin: 0; padding: 0; list-style: none; }
    li { display: grid; gap: var(--e-2); padding: 0.875rem; border-radius: 0.875rem; background: var(--superficie-2); }
    h3 { margin: 0; font-size: var(--fs-base); font-weight: 600; }
    .texto { margin: 0; color: var(--texto-sec); font-size: var(--fs-sm); white-space: pre-wrap; overflow-wrap: anywhere; }
    .acciones { display: flex; flex-wrap: wrap; gap: 0 0.5rem; margin: 0; }
    .cambiar { min-height: 2.75rem; padding: 0 0.5rem; border: 0; background: none; color: var(--acento-texto); font-size: var(--fs-sm); }
    label { display: grid; gap: 2px; font-size: var(--fs-sm); }
    label input { width: 100%; font-size: var(--fs-base); }
    .nota { margin: 0; font-size: var(--fs-sm); color: var(--texto-sec); }
    .nota.mala { color: var(--peligro); font-weight: 600; }
    .enviar, .enviar:hover:not(:disabled) { justify-self: start; min-height: 2.75rem; padding: 0 1.125rem; border: 0; border-radius: var(--r-full); background: var(--acento); color: var(--sobre-acento); font-weight: 600; }
  `,
})
export class PlantillaAprobada implements OnInit {
  private readonly bandeja = inject(BandejaApi);

  /** La cuenta del número al que escribió la persona. */
  readonly cuenta = input<string | null>(null);
  /** Cómo se llama la persona, si se sabe. */
  readonly persona = input<string | null>(null);
  readonly bloqueado = input(false);
  /** La plantilla elegida con sus datos, lista para mandar, y cómo se lee. */
  readonly elegida = output<{ contenido: ContenidoPlantilla; texto: string }>();

  protected readonly estado = signal<'cargando' | 'listo' | 'error'>('cargando');
  protected readonly error = signal<string | null>(null);
  protected readonly plantillas = signal<PlantillaDisponible[]>([]);
  private readonly valores = signal<Record<string, Record<string, string>>>({});

  /** Los datos que se saben de cada plantilla, y las que se pidió cambiar a mano. */
  private readonly conocidos = signal<Record<string, Record<string, string>>>({});
  private readonly abiertas = signal<readonly string[]>([]);

  ngOnInit(): void {
    void this.cargar();
  }

  protected pedidas(p: PlantillaDisponible): string[] {
    if (this.abiertas().includes(clave(p))) return p.variables;
    return p.variables.filter((v) => !this.conocidos()[clave(p)]?.[v] || !p.texto);
  }
  protected editar(p: PlantillaDisponible): void {
    this.abiertas.update((a) => [...a, clave(p)]);
  }

  async cargar(): Promise<void> {
    this.estado.set('cargando');
    try {
      const lista = await this.bandeja.plantillas(this.cuenta());
      const conocidos = Object.fromEntries(lista.map((p) => [clave(p), datosConocidos(p, this.persona())]));
      this.conocidos.set(conocidos);
      this.valores.set(conocidos);
      this.plantillas.set(lista);
      this.estado.set('listo');
    } catch (e) {
      this.error.set(textoDeFallo(falloDe(e)));
      this.estado.set('error');
    }
  }

  protected valor(p: PlantillaDisponible, variable: string): string {
    return this.valores()[clave(p)]?.[variable] ?? '';
  }

  protected poner(p: PlantillaDisponible, variable: string, e: Event): void {
    const valor = (e.target as HTMLInputElement).value;
    this.valores.update((v) => ({ ...v, [clave(p)]: { ...v[clave(p)], [variable]: valor } }));
  }

  /** Todos los datos llenos. */
  protected lista(p: PlantillaDisponible): boolean {
    return p.variables.every((v) => this.valor(p, v).trim().length > 0);
  }

  protected vista(p: PlantillaDisponible): string {
    return conValores(p.texto ?? '', this.valores()[clave(p)] ?? {});
  }

  protected enviar(p: PlantillaDisponible): void {
    if (!this.lista(p) || this.bloqueado()) return;
    const variables = Object.fromEntries(p.variables.map((v) => [v, this.valor(p, v).trim()]));
    this.elegida.emit({
      contenido: { type: 'template', name: p.name, language: p.language, ...(p.variables.length ? { variables } : {}) },
      texto: p.texto ? this.vista(p) : `Plantilla: ${nombrePlantilla(p.name)}`,
    });
  }

  protected nombre(n: string): string {
    return nombrePlantilla(n);
  }
  protected variable(v: string): string {
    return nombreVariable(v);
  }
}

const clave = (p: PlantillaDisponible) => `${p.name}|${p.language}`;
