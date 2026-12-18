import { ChangeDetectionStrategy, Component, ElementRef, afterRenderEffect, computed, input, model, output, signal, viewChild } from '@angular/core';
import { Icono } from '../../shared/icono';
import { Contador } from '../../shared/ui/contador';
import { Dialogo } from '../../shared/ui/dialogo';
import { CapaDeDialogo } from './capas';
import { Linea } from './linea-chat';
import { siglasDeNumero } from './presentacion';

@Component({
  selector: 'app-numeros-chat',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Icono, Contador, Dialogo, CapaDeDialogo],
  template: `
    <nav #fila aria-label="Números de WhatsApp">
      <button type="button" class="numero todas" [attr.aria-pressed]="!elegido()" (click)="elegir.emit('')">
        <app-icono nombre="conversaciones" /><span>Todas</span>
      </button>
      @for (n of lineas(); track n.id) {
        <button type="button" class="numero" [attr.aria-pressed]="elegido() === n.id" [title]="n.completa"
                [attr.data-color]="n.color" (click)="elegir.emit(n.id)">
          <b><span class="punto"></span>{{ n.terminacion || siglas(n.nombre) }}</b>
          <span class="nombre">{{ n.nombre }}</span>
          <app-contador class="globo" [valor]="sinLeer()[n.id]" tipo="info" etiqueta="chats sin leer" />
        </button>
      }
    </nav>
    @if (verLineas()) {
      <app-dialogo appCapa titulo="Líneas de WhatsApp" (cerrar)="cerrar()">
        <input data-foco type="search" placeholder="Buscar nombre o número" aria-label="Buscar línea" (input)="busqueda.set($any($event.target).value)" />
        <div class="opciones">
          @if (!busqueda().trim()) {
            <button type="button" [attr.aria-pressed]="!elegido()" (click)="seleccionar('')"><app-icono nombre="conversaciones" />Todas las líneas</button>
          }
          @for (n of encontradas(); track n.id) {
            <button type="button" [attr.aria-pressed]="elegido() === n.id" [attr.data-color]="n.color" (click)="seleccionar(n.id)">
              <span class="punto"></span><span><strong>{{ n.nombre }}</strong>{{ n.telefono }}</span>
              <app-contador [valor]="sinLeer()[n.id]" tipo="info" etiqueta="chats sin leer" />
            </button>
          } @empty { <p>No se encontró esa línea.</p> }
        </div>
        <button type="button" (click)="cerrar()">Cerrar</button>
      </app-dialogo>
    }
  `,
  styles: `
    :host { display: block; min-width: 0; }
    nav { display: flex; gap: 0.375rem; overflow-x: auto; padding: 0.25rem 0.875rem; margin-block: -0.25rem; scrollbar-width: thin; }
    .numero {
      position: relative; display: flex; flex-direction: column; align-items: center; justify-content: center; flex: 1 0 4.25rem;
      min-width: 0; min-height: 3.5rem; gap: 0.125rem; padding: 0.25rem; border: 1px solid var(--borde); border-radius: 0.75rem;
      background: var(--superficie); color: var(--texto-sec); font-size: var(--fs-xs); font-weight: 550; line-height: 1.3;
    }
    .numero b { display: flex; align-items: center; gap: 0.35rem; font-size: 1rem; font-variant-numeric: tabular-nums; color: var(--tinta-linea); }
    .nombre { max-width: 100%; overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    .punto { flex: none; width: 0.5rem; height: 0.5rem; border-radius: 50%; background: var(--marca-numero); }
    .globo { --contador-lado: 1rem; --contador-relleno: 0.2rem; position: absolute; top: -0.25rem; right: -0.15rem; font-size: 0.675rem; }
    .numero[aria-pressed=true] { border-color: var(--marca-numero); background: var(--fondo-linea); color: var(--tinta-linea); font-weight: 650; }
    .todas { flex: 0.8 0 3.75rem; }
    .todas app-icono { width: 1.25rem; height: 1.25rem; }
    .todas[aria-pressed=true] { background: var(--acento); border-color: var(--acento); color: var(--sobre-acento); }
    @container lista (max-width: 360px) {
      nav { padding-inline: 0.625rem; gap: 0.25rem; }
      .numero { flex-basis: 4rem; font-size: 0.75rem; }
      .todas { flex-basis: 3.5rem; }
    }
    .opciones { display: grid; gap: var(--e-2); overflow-y: auto; }
    .opciones button { display: flex; align-items: center; gap: var(--e-3); text-align: left; color: var(--texto-sec); font-weight: 450; }
    .opciones strong { display: block; color: var(--texto); overflow-wrap: anywhere; }
    .opciones app-contador { margin-left: auto; }
    .opciones [aria-pressed=true] { background: var(--fondo-linea, var(--acento-suave)); border-color: var(--marca-numero, var(--acento)); }
  `,
})
export class NumerosChat {
  readonly lineas = input.required<readonly Linea[]>();
  readonly elegido = input('');
  readonly sinLeer = input<Record<string, number>>({});
  readonly verLineas = model(false);
  readonly elegir = output<string>();
  protected readonly siglas = siglasDeNumero;
  protected readonly busqueda = signal('');
  protected readonly encontradas = computed(() => {
    const q = this.busqueda().trim().toLocaleLowerCase('es-PE').replace(/\s/g, '');
    return this.lineas().filter((n) => n.completa.toLocaleLowerCase('es-PE').replace(/\s/g, '').includes(q));
  });

  private readonly fila = viewChild.required<ElementRef<HTMLElement>>('fila');

  constructor() {
    // Una línea elegida en el diálogo, por enlace o al recargar puede quedar fuera de la fila.
    afterRenderEffect(() => {
      this.elegido();
      this.lineas();
      this.fila().nativeElement.querySelector('[aria-pressed=true]')?.scrollIntoView?.({ block: 'nearest', inline: 'nearest' });
    });
  }

  protected seleccionar(id: string): void {
    this.cerrar();
    this.elegir.emit(id);
  }

  protected cerrar(): void {
    this.busqueda.set('');
    this.verLineas.set(false);
  }
}
