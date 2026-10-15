import { ChangeDetectionStrategy, Component, DestroyRef, OnInit, computed, inject, signal } from '@angular/core';
import {
  CuentaAuto,
  Cupo,
  FalloRedesAuto,
  Legible,
  RedesAutoApi,
  SaludCuenta,
  estadoDeCuenta,
  estadoDeToken,
  nombreRed,
} from '../../../core/redes-auto/redes-auto-api';
import { formatoFechaHora } from '../../../shared/fechas';
import { haceCuanto } from '../../../shared/numeros';
import { EstadoVacio } from '../../../shared/ui/estado-vacio';
import { Etiqueta } from '../../../shared/ui/etiqueta';
import { Icono } from '../../../shared/icono';
import { iconoDeRed } from './red-icono';

/** Una cuenta con lo que se supo de su salud (o por qué no se supo). */
export interface FilaSalud {
  cuenta: CuentaAuto;
  salud: SaludCuenta | null;
  error: string | null;
}

/** Una cuenta está «bien» si funciona, su permiso sirve, recibe avisos y no tiene error reciente. */
export function resumenDeSalud(f: FilaSalud): Legible {
  const { cuenta, salud } = f;
  if (cuenta.estado === 'PAUSADA') return { texto: 'Apagada a propósito', tono: 'neutro' };
  if (cuenta.estado === 'REQUIERE_RECONEXION') return { texto: 'Hay que volver a conectarla', tono: 'mal' };
  if (!salud) return { texto: 'No pudimos revisarla', tono: 'aviso' };
  if (salud.token?.estado === 'VENCIDO' || salud.token?.estado === 'INVALIDO') return { texto: 'El permiso ya no sirve', tono: 'mal' };
  if (salud.webhook && !salud.webhook.suscrito) return { texto: 'No recibe avisos de la red', tono: 'mal' };
  if (cuenta.estado === 'LIMITADA') return { texto: 'Descansando por el tope de mensajes', tono: 'aviso' };
  if (salud.token?.estado === 'POR_VENCER') return { texto: 'El permiso vence pronto', tono: 'aviso' };
  if (salud.ultimo_error) return { texto: 'Tuvo un error reciente', tono: 'aviso' };
  return { texto: 'Todo bien', tono: 'ok' };
}

export function textoCupo(c: Cupo | undefined): string {
  return c ? `${c.usados} de ${c.tope}` : '—';
}

/**
 * Redes ▸ Automatizaciones ▸ **Salud** (spec 014, US4, fase 3): de un vistazo, todas las cuentas. Permiso, avisos de
 * la red, mensajes esperando, cupo de la hora, último error y señal de vida del servicio. Cada dato, con texto.
 */
@Component({
  selector: 'app-auto-salud',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Etiqueta, EstadoVacio, Icono],
  template: `
    <header class="cabecera">
      @if (!cargando() || filas().length) {
        <p class="resumen" role="status">{{ resumenGeneral() }}</p>
      }
      <button type="button" (click)="cargar()" [disabled]="cargando()">{{ cargando() ? 'Actualizando…' : 'Actualizar' }}</button>
    </header>

    @if (error(); as e) {
      <p class="error" role="alert">{{ e }} <button type="button" (click)="cargar()">Reintentar</button></p>
    } @else if (cargando() && !filas().length) {
      <p class="cargando" role="status">Revisando las cuentas…</p>
    } @else if (!filas().length) {
      <app-estado-vacio titulo="No hay cuentas para revisar" texto="Conecta una cuenta en «Cuentas» y aquí verás si funciona." icono="redes" />
    } @else {
      <ul class="cuentas" aria-label="Salud de cada cuenta">
        @for (f of filas(); track f.cuenta.id) {
          <li class="cuenta">
            <header class="titulo">
              <app-icono [nombre]="icono(f)" class="red" />
              <strong>{{ '@' + f.cuenta.usuario }}</strong>
              <span class="muted">{{ nombre(f) }}</span>
              <app-etiqueta [texto]="estado(f).texto" [tono]="estado(f).tono" />
              <app-etiqueta class="veredicto" [texto]="veredicto(f).texto" [tono]="veredicto(f).tono" />
            </header>

            @if (f.error; as e) {
              <p class="error" role="alert">{{ e }}</p>
            } @else if (f.salud; as s) {
              @if (s.desactualizada) {
                <p class="nota" role="status">El servicio de redes no respondió: estos datos son lo último que guardó el CRM.</p>
              }
              <dl class="datos">
                <div>
                  <dt>Permiso de la red</dt>
                  <dd>
                    <app-etiqueta [texto]="token(s).texto" [tono]="token(s).tono" />
                    @if (s.token?.vence_en) { <small>vence {{ fecha(s.token?.vence_en) }}</small> }
                  </dd>
                </div>
                <div>
                  <dt>Avisos de la red</dt>
                  <dd>
                    @if (s.webhook) {
                      <app-etiqueta [texto]="s.webhook.suscrito ? 'Recibiéndolos' : 'No llegan'" [tono]="s.webhook.suscrito ? 'ok' : 'mal'" />
                      <small>último {{ hace(s.webhook.ultimo_evento_en) }}</small>
                    } @else { — }
                  </dd>
                </div>
                <div>
                  <dt>Mensajes esperando</dt>
                  <dd class="num">{{ s.cola ? s.cola.pendientes : '—' }}</dd>
                </div>
                <div>
                  <dt>Cupo de esta hora</dt>
                  <dd class="cupos">
                    <span>Privados {{ cupo(s.cupo?.privada) }}</span>
                    <span>Mensajes {{ cupo(s.cupo?.dm) }}</span>
                    <span>Públicas {{ cupo(s.cupo?.publica) }}</span>
                    @if (s.cupo?.reanuda_en) { <small>sigue a las {{ hora(s.cupo?.reanuda_en) }}</small> }
                  </dd>
                </div>
                <div>
                  <dt>Último error</dt>
                  <dd>
                    @if (s.ultimo_error; as u) { {{ u.texto }} <small>{{ hace(u.en) }}</small> } @else { Ninguno }
                  </dd>
                </div>
                <div>
                  <dt>Servicio de redes</dt>
                  <dd>{{ s.latido_en ? 'Activo ' + hace(s.latido_en) : 'Sin señal' }}</dd>
                </div>
              </dl>
            }
          </li>
        }
      </ul>
    }
  `,
  styles: `
    :host { display: block; }
    .cabecera { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: var(--e-3); margin-bottom: var(--e-4); }
    .resumen { margin: 0; font-weight: 600; }
    .cargando { color: var(--texto-sec); }
    .nota { margin: 0; font-size: var(--fs-sm); color: var(--aviso-texto); font-weight: 550; }
    .error { padding: var(--e-2) var(--e-3); border-radius: var(--r-md); background: var(--mal-fondo); color: var(--mal-texto); font-weight: 550; margin: 0; }
    .cuentas { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--e-3); }
    .cuenta { padding: var(--e-4) var(--e-5); background: var(--superficie); border: 1px solid var(--borde); border-radius: var(--r-lg); display: grid; gap: var(--e-3); }
    .titulo { display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-2); }
    .red { width: 1.4rem; height: 1.4rem; color: var(--acento-texto); }
    .veredicto { margin-left: auto; }
    .datos { display: grid; grid-template-columns: repeat(3, minmax(0, 1fr)); gap: var(--e-4) var(--e-5); margin: 0; }
    @media (max-width: 62rem) { .datos { grid-template-columns: repeat(2, minmax(0, 1fr)); } }
    .datos div { min-width: 0; }
    dt { font-size: var(--fs-xs); color: var(--texto-sec); margin-bottom: var(--e-1); }
    dd { margin: 0; display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-2); font-size: var(--fs-sm); overflow-wrap: anywhere; }
    dd small { color: var(--texto-sec); font-size: var(--fs-xs); }
    .cupos { gap: var(--e-1) var(--e-3); font-variant-numeric: tabular-nums; }
  `,
})
export class SaludAuto implements OnInit {
  private readonly api = inject(RedesAutoApi);

  protected readonly filas = signal<FilaSalud[]>([]);
  protected readonly cargando = signal(true);
  protected readonly error = signal<string | null>(null);
  private readonly reloj = setInterval(() => void this.cargar(true), 60_000);

  protected readonly resumenGeneral = computed(() => {
    const filas = this.filas();
    if (!filas.length) return '';
    const bien = filas.filter((f) => resumenDeSalud(f).tono === 'ok').length;
    const apagadas = filas.filter((f) => f.cuenta.estado === 'PAUSADA').length;
    const mal = filas.length - bien - apagadas;
    if (mal === 0) return bien === filas.length ? 'Todas las cuentas están bien.' : `${bien} bien y ${apagadas} apagada${apagadas === 1 ? '' : 's'} a propósito.`;
    return `${bien} de ${filas.length} cuentas están bien. ${mal} necesita${mal === 1 ? '' : 'n'} atención.`;
  });

  constructor() {
    inject(DestroyRef).onDestroy(() => clearInterval(this.reloj));
  }

  ngOnInit(): void {
    void this.cargar();
  }

  protected async cargar(silencioso = false): Promise<void> {
    if (!silencioso) this.cargando.set(true);
    try {
      const cuentas = await this.api.cuentas();
      const filas = await Promise.all(
        cuentas.map(async (cuenta): Promise<FilaSalud> => {
          try {
            return { cuenta, salud: await this.api.salud(cuenta.id), error: null };
          } catch (e) {
            return { cuenta, salud: null, error: `No pudimos revisar esta cuenta. ${e instanceof FalloRedesAuto ? e.message : ''}`.trim() };
          }
        }),
      );
      this.filas.set(filas);
      this.error.set(null);
    } catch (e) {
      if (!this.filas().length) this.error.set(e instanceof FalloRedesAuto ? e.message : 'No se pudo cargar.');
    } finally {
      this.cargando.set(false);
    }
  }

  protected estado = (f: FilaSalud) => estadoDeCuenta(f.cuenta.estado);
  protected veredicto = (f: FilaSalud) => resumenDeSalud(f);
  protected token = (s: SaludCuenta) => estadoDeToken(s.token?.estado);
  protected icono = (f: FilaSalud) => iconoDeRed(f.cuenta.red);
  protected nombre = (f: FilaSalud) => nombreRed(f.cuenta.red);
  protected cupo = textoCupo;
  protected hace = (iso: string | null | undefined) => (iso ? haceCuanto(iso) : 'sin registro');
  protected fecha = (iso: string | null | undefined) => formatoFechaHora(iso);
  protected hora = (iso: string | null | undefined) => formatoFechaHora(iso);
}
