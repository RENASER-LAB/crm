import {
  Component,
  ElementRef,
  Injector,
  afterNextRender,
  computed,
  effect,
  inject,
  input,
  signal,
  viewChild,
} from '@angular/core';
import { RouterLink, RouterLinkActive } from '@angular/router';
import { Sesion } from '../core/auth/sesion';
import { AtencionPendiente } from '../core/conversaciones/atencion-pendiente';
import { InformesNuevos } from '../core/coach/informes-nuevos';
import { CapturasPendientes } from '../core/pagos/capturas-pendientes';
import { AJUSTES, PROXIMAMENTE, itemsTabbar, masActivo, seccionesVisibles } from '../core/navegacion/navegacion';
import { AnalisisHabilitado } from '../core/analisis-contenido/analisis-habilitado';
import { Icono } from './icono';
import { Contador } from './ui/contador';
import { Proximamente } from './ui/proximamente';

/**
 * Navegación del celular: cuatro pestañas fijas abajo (lo que más se usa, con el escáner a
 * mano para la puerta) y «Más», que abre una hoja con todo el CRM agrupado igual que la
 * barra lateral del escritorio, «Próximamente» incluido (specs/004). En pantallas anchas no
 * se muestra.
 */
@Component({
  selector: 'app-menu-movil',
  imports: [RouterLink, RouterLinkActive, Icono, Contador, Proximamente],
  template: `
    <nav class="tabbar" aria-label="Accesos rápidos">
      @for (t of tabs; track t.ruta) {
        <a [routerLink]="t.ruta" routerLinkActive="activo" ariaCurrentWhenActive="page" [class.puerta]="t.puerta">
          <span class="tab-icono">
            <app-icono [nombre]="t.icono" />
            @if (t.aviso === 'atencion') {
              <app-contador [valor]="atencion.total()" tipo="urgente" etiqueta="necesitan a una persona" />
            }
            @if (t.aviso === 'pagos') {
              <app-contador [valor]="capturas.total()" tipo="urgente" etiqueta="pagos por validar" />
            }
            @if (t.aviso === 'coach') {
              <app-contador [valor]="informesNuevos.total()" tipo="urgente" etiqueta="informes por abrir" />
            }
          </span>
          <span>{{ t.etiqueta }}</span>
        </a>
      }
      <button #botonMas type="button" [class.activo]="masMarcado()" (click)="abrir()"
              aria-haspopup="dialog" [attr.aria-expanded]="abierto()">
        <span class="tab-icono"><app-icono nombre="mas" /></span>
        <span>Más</span>
      </button>
    </nav>

    @if (abierto()) {
      <div class="velo" (click)="cerrar()" aria-hidden="true"></div>
      <div #hoja class="hoja" role="dialog" aria-modal="true" aria-labelledby="hoja-titulo"
           (keydown.escape)="cerrar()">
        <div class="cabeza">
          <h2 id="hoja-titulo">Todo el CRM</h2>
          <button type="button" class="cerrar" (click)="cerrar()" aria-label="Cerrar">
            <app-icono nombre="cerrar" />
          </button>
        </div>
        @for (s of secciones(); track s.id) {
          @if (s.titulo) { <p class="titulo">{{ s.titulo }}</p> }
          <ul>
            @for (i of s.items; track i.ruta) {
              <li>
                <a [routerLink]="i.ruta" routerLinkActive="activo" ariaCurrentWhenActive="page" [class.puerta]="i.puerta">
                  <app-icono [nombre]="i.icono" />
                  <span>{{ i.etiqueta }}</span>
                  @if (i.aviso === 'atencion') {
                    <app-contador [valor]="atencion.total()" tipo="urgente" etiqueta="necesitan a una persona" />
                  }
                  @if (i.aviso === 'pagos') {
                    <app-contador [valor]="capturas.total()" tipo="urgente" etiqueta="pagos por validar" />
                  }
                  @if (i.aviso === 'coach') {
                    <app-contador [valor]="informesNuevos.total()" tipo="urgente" etiqueta="informes por abrir" />
                  }
                </a>
              </li>
            }
          </ul>
        }
        <p class="titulo">Próximamente</p>
        <ul class="proximos">
          @for (i of proximamente; track i.etiqueta) {
            <li>
              <app-proximamente class="item-proximo" [nombre]="i.etiqueta" [mostrarEtiqueta]="false">
                <app-icono [nombre]="i.icono" />
                <span>{{ i.etiqueta }}</span>
              </app-proximamente>
            </li>
          }
        </ul>
        <ul class="pie">
          <li>
            <a [routerLink]="ajustes.ruta" routerLinkActive="activo" ariaCurrentWhenActive="page">
              <app-icono [nombre]="ajustes.icono" />
              <span>{{ ajustes.etiqueta }}</span>
            </a>
          </li>
          @if (sesion.activa()) {
            <li>
              <button type="button" (click)="sesion.salir()"><app-icono nombre="salir" /><span>Salir</span></button>
            </li>
          }
        </ul>
      </div>
    }
  `,
  styles: `
    :host { display: contents; }
    @media (min-width: 900px) { :host { display: none; } }

    .tabbar {
      position: fixed; inset: auto 0 0 0; z-index: var(--z-nav);
      display: grid; grid-template-columns: repeat(5, minmax(0, 1fr));
      height: calc(var(--tabbar-alto) + env(safe-area-inset-bottom));
      padding-bottom: env(safe-area-inset-bottom);
      background: var(--superficie); border-top: 1px solid var(--borde);
    }
    .tabbar a, .tabbar button {
      display: flex; flex-direction: column; align-items: center; justify-content: center; gap: 2px;
      min-width: 0; padding: 0; border: 0; border-radius: 0; background: none;
      color: var(--texto-sec); font-size: 0.75rem; font-weight: 550; text-decoration: none;
    }
    .tabbar button:hover:not(:disabled) { background: none; }
    .tabbar .activo { color: var(--texto); }
    .tabbar .activo .tab-icono { background: var(--acento-suave); }
    .puerta app-icono { color: var(--puerta-ok); }
    .tab-icono { position: relative; display: grid; place-items: center; width: 3rem; height: 1.8rem; border-radius: var(--r-full); }
    .tab-icono app-contador { position: absolute; top: -0.45rem; right: -0.1rem; }

    .velo { position: fixed; inset: 0; z-index: var(--z-modal); background: rgb(0 0 0 / 0.35); }
    .hoja {
      position: fixed; inset: auto 0 0 0; z-index: var(--z-modal); max-height: 85dvh; overflow-y: auto;
      padding: var(--e-3) var(--e-4) calc(var(--e-5) + env(safe-area-inset-bottom));
      background: var(--superficie); border-radius: var(--r-lg) var(--r-lg) 0 0; box-shadow: var(--sombra-2);
      animation: subir var(--t-normal) var(--curva);
    }
    @keyframes subir { from { transform: translateY(100%); } }
    .cabeza { display: flex; align-items: center; justify-content: space-between; margin-bottom: var(--e-2); }
    .cerrar { border: 0; background: none; padding: var(--e-2); }
    .titulo {
      margin: var(--e-3) 0 var(--e-1); padding: 0 var(--e-2);
      font-size: var(--fs-xs); font-weight: 600; letter-spacing: 0.04em; text-transform: uppercase; color: var(--texto-sec);
    }
    ul { list-style: none; margin: 0; padding: 0; }
    .hoja li a, .hoja li button {
      display: flex; align-items: center; gap: var(--e-3); width: 100%; min-height: 2.75rem; padding: 0.4rem var(--e-2);
      border: 0; border-radius: var(--r-sm); background: none; color: var(--texto); font-weight: 500; text-align: left; text-decoration: none;
    }
    .hoja li a.activo { background: var(--acento-suave); font-weight: 600; }
    .hoja li a app-contador { margin-left: auto; }
    /* Lo que el CRM todavía no hace: se ve, no navega; al tocarlo lo dice. 44 px, como el resto. */
    .item-proximo {
      --proximamente-gap: var(--e-3);
      --proximamente-alto: 2.75rem;
      --proximamente-opacidad: 1;
      padding: 0 var(--e-2);
      color: var(--texto-sec);
      font-weight: 500;
    }
    .pie { margin-top: var(--e-3); padding-top: var(--e-2); border-top: 1px solid var(--borde); }
  `,
})
export class MenuMovil {
  /** La URL actual, para marcar «Más» y cerrar la hoja al navegar. */
  readonly url = input('');

  protected readonly sesion = inject(Sesion);
  protected readonly atencion = inject(AtencionPendiente);
  protected readonly capturas = inject(CapturasPendientes);
  protected readonly informesNuevos = inject(InformesNuevos);
  private readonly analisis = inject(AnalisisHabilitado);
  protected readonly secciones = computed(() => seccionesVisibles({ analisisContenido: this.analisis.habilitado() }));
  protected readonly proximamente = PROXIMAMENTE;
  protected readonly ajustes = AJUSTES;
  protected readonly tabs = itemsTabbar();
  protected readonly masMarcado = computed(() => masActivo(this.url()));
  protected readonly abierto = signal(false);

  private readonly hoja = viewChild<ElementRef<HTMLElement>>('hoja');
  private readonly botonMas = viewChild<ElementRef<HTMLElement>>('botonMas');
  private readonly injector = inject(Injector);

  constructor() {
    effect(() => {
      this.url();
      this.abierto.set(false);
    });
  }

  protected abrir(): void {
    this.abierto.set(true);
    afterNextRender(() => this.hoja()?.nativeElement.querySelector<HTMLElement>('a, button')?.focus(), {
      injector: this.injector,
    });
  }

  protected cerrar(): void {
    this.abierto.set(false);
    this.botonMas()?.nativeElement.focus();
  }
}
