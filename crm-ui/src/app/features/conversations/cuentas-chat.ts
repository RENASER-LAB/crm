import { ChangeDetectionStrategy, Component, computed, inject, input, output } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Icono, NombreIcono } from '../../shared/icono';
import { iconoDeRed } from '../redes/automatizaciones/red-icono';
import { esCelular } from './capas';
import { ConteoCuentas } from './conteo-cuentas';
import { CuentaChat, TODOS } from './cuentas';
import { MenuCrm } from './menu-crm';

/** Cuántas cuentas se ven en un celular sin desplazarse, además de «Todos juntos». */
const CABEN = 6;

/**
 * Los WhatsApp de la empresa, como varios celulares sobre la mesa: se elige uno y dentro todo es suyo.
 *
 * En la computadora es una columna que siempre está a la vista; donde no cabe es la primera pantalla. De cada uno se ve cuántos
 * chats faltan leer y, con palabras, si alguien espera respuesta: así lo urgente se nota aunque se esté mirando otro.
 */
@Component({
  selector: 'app-cuentas-chat',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [RouterLink, Icono],
  host: { '[class.columna]': 'columna()' },
  template: `
    <header>
      <!-- En la columna es el nombre de la navegación: un título ahí iría antes que el de la lista, que es el de la página. -->
      <div class="titulo" id="tus-whatsapp" [attr.role]="columna() ? null : 'heading'" [attr.aria-level]="columna() ? null : 1">Tus WhatsApp</div>
      <ng-content select=".redondo" />
    </header>
    @if (!columna()) {
      <button type="button" class="buscar" (click)="buscar.emit()"><app-icono nombre="buscar" />Buscar en todos</button>
      <!-- Con pocos, cada uno ya lo dice; con muchos, el que tiene a alguien esperando puede quedar más abajo. -->
      @if (cuentas().length > CABEN && porResponder(); as n) {
        <button type="button" class="te-toca" (click)="urgente.emit()">
          <app-icono nombre="campana" /><span>Te toca responder a <b>{{ n > 99 ? '99+' : n }} {{ n === 1 ? 'persona' : 'personas' }}</b></span><app-icono nombre="desplegar" />
        </button>
      }
    }
    <nav aria-labelledby="tus-whatsapp" [attr.aria-busy]="siluetas() > 0">
      <ul>
        <!-- Todavía no llegan: se guarda su sitio para que nada salte. -->
        @for (s of vacias(); track $index) { <li class="cuenta silueta" aria-hidden="true"><span class="celular"></span><span class="datos"><span class="nombre">&nbsp;</span></span></li> }
        @for (k of cuentas(); track k.clave; let i = $index) {
          @let n = conteo.de(k.id);
          <li [class.aparte]="k.red !== 'whatsapp' && cuentas()[i - 1]?.red === 'whatsapp'">
            <button type="button" class="cuenta" [class.activa]="columna() && elegida() === k.clave" [attr.aria-current]="columna() && elegida() === k.clave ? 'true' : null"
                    [attr.data-cuenta]="k.color" (click)="elegir.emit(k.clave)">
              <span class="celular"><app-icono [nombre]="icono(k)" /></span>
              <span class="datos">
                <span class="nombre" [title]="k.nombre">{{ k.nombre }}</span>
                @if (k.detalle) { <span class="numero">{{ k.detalle }}</span> }
                @if (n.esperan) { <span class="esperan">{{ n.esperan > 99 ? '99+' : n.esperan }} por responder</span> }
                @if (porRevisar()[k.clave]; as r) { <span class="revisar">{{ r }} sin confirmar</span> }
              </span>
              @if (n.sinLeer) { <span class="globo"><span aria-hidden="true">{{ n.sinLeer > 99 ? '99+' : n.sinLeer }}</span><span class="sr-only">{{ n.sinLeer }} sin leer</span></span> }
            </button>
          </li>
        }
        @if (!siluetas()) {
        <li class="aparte">
          <button type="button" class="cuenta" [class.activa]="columna() && elegida() === todos" [attr.aria-current]="columna() && elegida() === todos ? 'true' : null"
                  data-cuenta="todos" (click)="elegir.emit(todos)">
            <span class="celular"><app-icono nombre="conversaciones" /></span>
            <span class="datos">
              <span class="nombre">Todos juntos</span>
              <span class="numero">En una sola lista</span>
              @if (sueltos(); as n) { <span class="esperan">{{ n > 99 ? '99+' : n }} por responder</span> }
            </span>
          </button>
        </li>
        }
      </ul>
    </nav>
    <ng-content select=".bloqueo" />
    <footer>
      @if (celular()) { <a routerLink="/inicio"><app-icono nombre="atras" />Volver al CRM</a> }
      @else { <button type="button" (click)="menuCrm.abrir()"><app-icono nombre="menu" />Menú del CRM</button> }
    </footer>
  `,
  styles: `
    :host { --fondo: var(--superficie); display: flex; flex-direction: column; min-width: 0; min-height: 0; background: var(--fondo); }
    header { display: flex; align-items: center; gap: 0.5rem; flex: none; min-height: 3.75rem; padding: 0 0.5rem 0 1rem; }
    .titulo { flex: 1; font-size: 1.375rem; font-weight: 700; letter-spacing: -0.02em; }
    .buscar { display: flex; align-items: center; gap: 0.75rem; flex: none; min-height: 2.75rem; margin: 0 1rem 0.625rem; padding: 0 1rem; border: 0; border-radius: var(--r-full); background: var(--superficie-2); color: var(--texto-sec); font-weight: 400; text-align: left; }
    .te-toca { display: flex; align-items: center; gap: 0.75rem; flex: none; min-height: 2.75rem; margin: 0 1rem 0.5rem; padding: 0.375rem 0.75rem 0.375rem 1rem; border: 0; border-radius: 0.75rem; background: var(--aviso-fondo); color: var(--aviso-texto); font-size: var(--fs-sm); font-weight: 450; text-align: left; }
    .te-toca span { flex: 1; }

    /* Con muchos números, la sombra al pie dice que hay más abajo; al llegar al último se tapa. */
    nav { flex: 1; min-height: 0; overflow-y: auto; overscroll-behavior: contain; background: linear-gradient(transparent, var(--fondo) 60%) bottom / 100% 2rem no-repeat local, linear-gradient(transparent, var(--sombra-pie)) bottom / 100% 0.75rem no-repeat; }
    ul { margin: 0; padding: 0; list-style: none; }
    .aparte { margin-top: 0.375rem; padding-top: 0.375rem; border-top: 1px solid var(--borde); }
    .cuenta { position: relative; display: flex; align-items: center; gap: 0.875rem; width: 100%; min-height: 4.75rem; padding: 0.625rem 1rem; border: 0; border-radius: 0; background: none; color: inherit; font-weight: 400; text-align: left; user-select: none; transition: none; }
    .cuenta:active, :host(.columna) .cuenta:active { transform: none; background: var(--fila-pulsada); }
    .cuenta:focus-visible, footer :focus-visible { outline-offset: -2px; }
    .celular { display: grid; place-items: center; flex: none; width: 3.0625rem; height: 3.0625rem; border-radius: 0.875rem; background: var(--cuenta); color: #fff; }
    .celular app-icono { width: 1.625rem; height: 1.625rem; }
    .silueta .celular, .silueta .nombre { background: color-mix(in srgb, var(--texto) 8%, transparent); }
    .silueta .nombre { width: 60%; border-radius: var(--r-sm); }
    .datos { display: grid; flex: 1; min-width: 0; }
    .nombre { display: -webkit-box; -webkit-box-orient: vertical; -webkit-line-clamp: 2; overflow: hidden; font-size: 1.0625rem; font-weight: 600; line-height: 1.25; overflow-wrap: anywhere; }
    .numero { overflow: hidden; font-size: var(--fs-xs); line-height: 1.4; color: var(--texto-sec); text-overflow: ellipsis; white-space: nowrap; font-variant-numeric: tabular-nums; }
    .esperan { font-size: var(--fs-xs); font-weight: 650; line-height: 1.4; color: var(--urge-texto); }
    .revisar { color: var(--mal-texto); font-size: var(--fs-xs); font-weight: 650; line-height: 1.4; }
    .globo { display: grid; place-items: center; flex: none; min-width: 1.375rem; height: 1.375rem; padding: 0 0.375rem; border-radius: var(--r-full); background: var(--chat-globo); color: var(--sobre-globo); font-size: 0.8125rem; font-weight: 650; font-variant-numeric: tabular-nums; }

    footer { flex: none; padding: 0.375rem 0.5rem calc(0.375rem + env(safe-area-inset-bottom)); border-top: 1px solid var(--borde); }
    footer :is(a, button) { display: flex; align-items: center; gap: 0.75rem; width: 100%; min-height: 2.75rem; padding: 0 0.75rem; border: 0; border-radius: 0.5rem; background: none; color: var(--texto-sec); font-size: var(--fs-sm); font-weight: 500; text-align: left; text-decoration: none; }

    /* La columna de la computadora: más apretada, para que ocho números quepan sin desplazarse. */
    :host(.columna) { --fondo: var(--superficie-2); border-right: 1px solid var(--borde); }
    :host(.columna) .titulo { font-size: 1.0625rem; font-weight: 650; }
    :host(.columna) .cuenta { gap: 0.625rem; min-height: 3.25rem; padding: 0.4rem 0.75rem; }
    :host(.columna) .celular { width: 2.25rem; height: 2.25rem; border-radius: 0.625rem; }
    :host(.columna) .celular app-icono { width: 1.25rem; height: 1.25rem; }
    :host(.columna) .nombre { font-size: var(--fs-sm); }
    :host(.columna) .aparte { border-color: var(--borde-fuerte); }
    /* La elegida se une con sus chats, que están al lado. */
    :host(.columna) .activa { background: var(--superficie); }
    :host(.columna) .activa::before { content: ''; position: absolute; inset: 0 auto 0 0; width: 4px; background: var(--cuenta-base); }
    @media (hover: hover) and (pointer: fine) {
      .cuenta:hover:not(.activa), footer :is(a, button):hover { background: color-mix(in srgb, var(--texto) 5%, transparent); }
    }
  `,
})
export class CuentasChat {
  protected readonly conteo = inject(ConteoCuentas);
  protected readonly menuCrm = inject(MenuCrm);

  readonly cuentas = input.required<readonly CuentaChat[]>();
  /** La clave de la que se está viendo. */
  readonly elegida = input('');
  /** Al lado de los chats, en la computadora; si no, a pantalla completa. */
  readonly columna = input(false);
  /** Cuántas cuentas había la última vez, mientras no se sabe cuáles hay ahora. */
  readonly siluetas = input(0);
  protected readonly vacias = computed(() => Array.from({ length: this.siluetas() }, (_, i) => i));
  /** Cuántas personas esperan respuesta, entre todas las cuentas. */
  readonly porResponder = input(0);
  /** Por la clave de cada cuenta, cuántos chats tienen un mensaje que no se sabe si llegó. */
  readonly porRevisar = input<Readonly<Record<string, number>>>({});

  readonly elegir = output<string>();
  readonly buscar = output<void>();
  readonly urgente = output<void>();

  protected readonly CABEN = CABEN;
  protected readonly todos = TODOS;
  protected readonly celular = esCelular;

  /** Quienes esperan en una cuenta que no está en la columna (TikTok, un número que se quitó): solo se ven en «Todos juntos». */
  protected readonly sueltos = computed(() =>
    Object.entries(this.conteo.porCuenta()).reduce((n, [id, c]) => (this.cuentas().some((k) => k.id === id) ? n : n + c.esperan), 0),
  );

  protected icono(k: CuentaChat): NombreIcono {
    return k.red === 'whatsapp' ? 'celular' : iconoDeRed(k.red);
  }
}
