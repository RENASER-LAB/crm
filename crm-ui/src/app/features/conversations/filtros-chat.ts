import { CdkMenu, CdkMenuItem, CdkMenuTrigger } from '@angular/cdk/menu';
import { ChangeDetectionStrategy, Component, ElementRef, computed, input, output, viewChild } from '@angular/core';
import { FiltroBandeja, IdVistaBandeja, VISTAS_A_LA_VISTA, VISTAS_BANDEJA, VISTAS_EN_MAS } from '../../core/conversaciones/filtros';
import { Icono, NombreIcono } from '../../shared/icono';
import { CabezaMenu } from './cabeza-menu';

/** De dónde son los chats, cuando la lista junta varias cuentas: «Solo de Instagram». */
export interface Origen {
  clave: string;
  etiqueta: string;
  icono: NombreIcono;
}

const ICONO: Partial<Record<IdVistaBandeja, NombreIcono>> = {
  bot: 'bot', tomadas: 'persona', resueltas: 'visto', postulantes: 'equipo',
};

/**
 * El buscador y los filtros de la lista, como en WhatsApp: tres a la vista y el resto en «Más». Lo que se elige ahí, y los
 * archivados, se ven como una pantalla aparte: su nombre y la flecha para volver a todos los chats.
 */
@Component({
  selector: 'app-filtros-chat',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [CdkMenu, CdkMenuItem, CdkMenuTrigger, Icono, CabezaMenu],
  template: `
    <div class="buscador">
      <app-icono nombre="buscar" />
      <input #campo type="search" [value]="texto()" (input)="busca.emit(campo.value)" enterkeyhint="search" autocomplete="off"
             [placeholder]="ayuda()" aria-label="Buscar por nombre, teléfono o mensaje" />
    </div>
    @if (aparte(); as titulo) {
      <button type="button" class="aparte" (click)="quitar.emit()"><app-icono nombre="atras" /><span class="sr-only">Volver a todos los chats. Ahora: </span>{{ titulo }}</button>
    } @else {
      <div class="chips" role="group" aria-label="Qué chats ver">
        @for (v of vistas; track v.id) {
          <button type="button" class="filtro" [class.activo]="elegida(v.id)" [attr.aria-pressed]="elegida(v.id)" (click)="vista.emit(v.id)">
            {{ v.etiqueta }}@if (v.id === 'esperan' && porResponder(); as n) { <b class="num">{{ n > 99 ? '99+' : n }}</b> }
          </button>
        }
        <button type="button" class="filtro mas" [cdkMenuTriggerFor]="menu" cdkMenuTriggerTransformOriginOn=".menu-chat" aria-label="Más filtros">Más<app-icono nombre="desplegar" /></button>
      </div>
    }
    <ng-template #menu>
      <div class="menu-chat" cdkMenu>
        <app-cabeza-menu titulo="Ver solo" />
        @for (v of enMas; track v.id) {
          <button type="button" cdkMenuItem (cdkMenuItemTriggered)="vista.emit(v.id)"><app-icono [nombre]="icono(v.id)" />{{ v.etiqueta }}</button>
        }
        @if (origenes().length) {
          <hr class="aparte" />
          @for (o of origenes(); track o.clave) {
            <button type="button" cdkMenuItem (cdkMenuItemTriggered)="origen.emit(o.clave)"><app-icono [nombre]="o.icono" />{{ o.etiqueta }}</button>
          }
        }
      </div>
    </ng-template>
  `,
  styles: `
    :host { display: grid; grid-template-columns: minmax(0, 1fr); gap: 0.5rem; flex: none; padding: 0.375rem 0 0.5rem; }
    .buscador { position: relative; margin: 0 0.75rem; }
    .buscador app-icono { position: absolute; left: 0.875rem; top: 50%; width: 1.25rem; height: 1.25rem; transform: translateY(-50%); color: var(--texto-sec); pointer-events: none; }
    input { width: 100%; min-height: 2.5rem; padding: 0 0.875rem 0 2.875rem; border-color: transparent; border-radius: var(--r-full); background: var(--superficie-2); color: var(--texto); font-size: var(--fs-base); }
    input:placeholder-shown { text-overflow: ellipsis; }
    input::placeholder { color: var(--texto-sec); opacity: 1; }
    input:focus { outline: none; border-color: var(--acento); }
    input:focus-visible { box-shadow: 0 0 0 1px var(--acento); }
    input::-webkit-search-cancel-button { filter: grayscale(1); cursor: pointer; }
    .chips { display: flex; gap: 0.375rem; padding: 2px 0.75rem; overflow-x: auto; scrollbar-width: none; }
    .filtro { display: inline-flex; align-items: center; justify-content: center; gap: 0.35rem; flex: none; min-height: 2rem; padding: 0 0.75rem; border: 1px solid var(--borde-fuerte); border-radius: var(--r-full); background: none; color: var(--texto-sec); font-size: 0.875rem; font-weight: 500; white-space: nowrap; transition: transform var(--dur-rapida) var(--ease-out); }
    .filtro app-icono { width: 0.9rem; height: 0.9rem; }
    .mas app-icono { transform: rotate(90deg); }
    .num { font-weight: 600; font-variant-numeric: tabular-nums; }
    .activo, .activo:hover:not(:disabled) { border-color: transparent; background: var(--acento-suave); color: var(--acento-texto); }
    button.aparte { display: flex; align-items: center; gap: 1.25rem; min-height: 2.75rem; padding: 0 1.25rem; border: 0; border-radius: 0; background: none; color: var(--texto); font-size: 1.0625rem; font-weight: 600; text-align: left; }
    button.aparte app-icono { color: var(--texto-sec); }
    @media (pointer: coarse) {
      :host { gap: 0.375rem; }
      input { min-height: 2.75rem; }
      /* El chip se ve de 32 px, pero se toca en 44. */
      .filtro { position: relative; }
      .filtro::after { content: ''; position: absolute; inset: -0.45rem -0.1rem; }
      .chips { margin-block: -0.45rem; padding-block: 0.45rem; }
    }
    @container lista (max-width: 400px) { .chips { gap: 0.25rem; } .filtro { gap: 0.25rem; padding: 0 0.4375rem; } }
    @container lista (max-width: 340px) { .chips { gap: 2px; padding-inline: 0.25rem; } .filtro { padding: 0 0.34rem; letter-spacing: -0.01em; } }
  `,
})
export class FiltrosChat {
  readonly filtro = input.required<FiltroBandeja>();
  /** Lo escrito en el buscador, desde la primera letra: el filtro llega un momento después. */
  readonly texto = input('');
  /** «Buscar en Ventas». */
  readonly ayuda = input('Buscar');
  readonly porResponder = input(0);
  readonly origenes = input<readonly Origen[]>([]);
  readonly soloDe = input('');

  readonly vista = output<IdVistaBandeja>();
  readonly busca = output<string>();
  readonly origen = output<string>();
  readonly quitar = output<void>();

  private readonly campo = viewChild.required<ElementRef<HTMLInputElement>>('campo');

  protected readonly vistas = VISTAS_A_LA_VISTA.map(vistaDe);
  /** Los archivados no van en el menú: tienen su renglón arriba de la lista. */
  protected readonly enMas = VISTAS_EN_MAS.filter((id) => id !== 'archivadas').map(vistaDe);
  protected readonly buscando = computed(() => this.filtro().q.trim().length > 0);
  /** Lo que se está viendo aparte: «Archivados», «Resueltos», «Instagram» o dos a la vez, como «Por responder · Instagram». */
  protected readonly aparte = computed(() => {
    const { vista } = this.filtro();
    const origen = this.origenes().find((o) => o.clave === this.soloDe())?.etiqueta;
    const deVista = !this.buscando() && (VISTAS_EN_MAS.includes(vista) || (origen && vista !== 'todas')) ? vistaDe(vista).etiqueta : '';
    return [deVista, origen].filter(Boolean).join(' · ');
  });

  /** Al buscar se busca en todos los chats: ninguna vista queda marcada. */
  protected elegida(vista: IdVistaBandeja): boolean {
    return !this.buscando() && this.filtro().vista === vista;
  }

  protected icono(vista: IdVistaBandeja): NombreIcono {
    return ICONO[vista] ?? 'filtros';
  }

  enfocar(): void {
    this.campo().nativeElement.focus({ preventScroll: true });
  }
}

function vistaDe(id: IdVistaBandeja) {
  return VISTAS_BANDEJA.find((v) => v.id === id)!;
}
