import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { IR_A_URL } from '../../../core/redes/tiktok-api';
import { CuentaAuto, FalloRedesAuto, RedAuto, RedesAutoApi, estadoDeCuenta, estaEncendida, nombreRed } from '../../../core/redes-auto/redes-auto-api';
import { formatoHora } from '../../../shared/fechas';
import { Etiqueta } from '../../../shared/ui/etiqueta';
import { EstadoVacio } from '../../../shared/ui/estado-vacio';
import { Icono } from '../../../shared/icono';
import { Interruptor } from './interruptor';
import { iconoDeRed } from './red-icono';

/**
 * Redes ▸ Automatizaciones ▸ **Cuentas** (spec 014, US1, FR-004): conectar, ver si funciona, encender o apagar cada
 * cuenta, volver a conectarla si pide permiso otra vez, y desconectarla.
 *
 * El interruptor es de la cuenta: apagada, no responde a nadie y no gasta cupo; los eventos siguen guardándose.
 */
@Component({
  selector: 'app-auto-cuentas',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Etiqueta, EstadoVacio, Icono, Interruptor],
  template: `
    <header class="cabecera">
      <p class="intro">Cada cuenta se enciende y se apaga sola. Apagada, no responde a nadie.</p>
      <div class="conectar" role="group" aria-label="Conectar una cuenta">
        <button type="button" class="primary" [disabled]="conectando() !== null" (click)="conectar('instagram')">
          {{ conectando() === 'instagram' ? 'Abriendo Instagram…' : 'Conectar Instagram' }}
        </button>
        <button type="button" [disabled]="conectando() !== null" (click)="conectar('facebook')">
          {{ conectando() === 'facebook' ? 'Abriendo Facebook…' : 'Conectar Facebook y Messenger' }}
        </button>
      </div>
    </header>

    @if (aviso(); as a) {
      <p class="aviso" [attr.data-tono]="a.tono" [attr.role]="a.tono === 'mal' ? 'alert' : 'status'">{{ a.texto }}</p>
    }

    @if (error(); as e) {
      <p class="aviso" data-tono="mal" role="alert">
        {{ e }} <button type="button" (click)="cargar()">Reintentar</button>
      </p>
    } @else if (cargando() && !cuentas().length) {
      <p class="cargando" role="status">Cargando cuentas…</p>
    } @else if (!cuentas().length) {
      <app-estado-vacio
        titulo="Todavía no hay cuentas conectadas"
        texto="Conecta la cuenta de Instagram o la página de Facebook donde publican. Verás aquí si funciona y podrás apagarla cuando quieras."
        icono="redes"
      />
    } @else {
      <ul class="filas" aria-label="Cuentas conectadas">
        @for (c of cuentas(); track c.id) {
          <li class="fila" [attr.data-estado]="c.estado">
            <app-icono [nombre]="icono(c)" class="red" />
            <div class="quien">
              <p class="usuario" [title]="'@' + c.usuario">
                <strong>{{ '@' + c.usuario }}</strong>
                <span class="muted">{{ nombre(c) }}</span>
              </p>
              <p class="detalle">
                <app-etiqueta [texto]="estado(c).texto" [tono]="estado(c).tono" />
                @if (c.estado === 'LIMITADA' && c.reanuda_en) {
                  <span>Sigue a las {{ hora(c.reanuda_en) }}.</span>
                }
                @if (c.modo_prueba) {
                  <app-etiqueta texto="Solo responde al equipo" tono="info" />
                }
                @if (c.red === 'tiktok') {
                  <span>TikTok solo entrega el enlace a WhatsApp.</span>
                }
              </p>
            </div>

            <div class="acciones">
              @if (c.estado === 'REQUIERE_RECONEXION') {
                <button type="button" class="primary" [disabled]="conectando() !== null" (click)="conectar(c.red)">
                  Volver a conectar
                </button>
              } @else {
                <app-interruptor
                  [encendido]="encendida(c)"
                  [etiqueta]="'Cuenta @' + c.usuario"
                  [deshabilitado]="cambiando() === c.id"
                  [enCurso]="cambiando() === c.id ? (encendida(c) ? 'Apagando…' : 'Encendiendo…') : null"
                  (cambiar)="alternar(c, $event)"
                />
              }
              @if (desconectando() === c.id) {
                <span class="confirmar" role="group" [attr.aria-label]="'Desconectar @' + c.usuario">
                  <span>¿Desconectar? Dejará de responder y habrá que conectarla otra vez.</span>
                  <button type="button" class="peligro" (click)="desconectar(c)">Sí, desconectar</button>
                  <button type="button" (click)="desconectando.set(null)">No</button>
                </span>
              } @else {
                <button type="button" class="texto" (click)="desconectando.set(c.id)">Desconectar</button>
              }
            </div>
          </li>
        }
      </ul>
    }
  `,
  styles: `
    :host { display: block; }
    .cabecera { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: var(--e-3); margin-bottom: var(--e-4); }
    .intro { margin: 0; color: var(--texto-sec); max-width: 46ch; }
    .conectar { display: flex; flex-wrap: wrap; gap: var(--e-2); }
    .cargando { color: var(--texto-sec); }

    .aviso { margin: 0 0 var(--e-3); padding: var(--e-2) var(--e-3); border-radius: var(--r-md); background: var(--info-fondo); color: var(--info-texto); font-size: var(--fs-sm); font-weight: 550; animation: entra 150ms var(--ease-out); }
    .aviso[data-tono='ok'] { background: var(--ok-fondo); color: var(--ok-texto); }
    .aviso[data-tono='mal'] { background: var(--mal-fondo); color: var(--mal-texto); }
    @keyframes entra { from { opacity: 0; } }

    .filas { list-style: none; margin: 0; padding: 0; display: grid; gap: var(--e-2); }
    .fila {
      display: grid;
      grid-template-columns: auto minmax(0, 1fr) auto;
      align-items: center;
      gap: var(--e-4);
      min-height: 4rem;
      padding: var(--e-3) var(--e-4);
      background: var(--superficie);
      border: 1px solid var(--borde);
      border-radius: var(--r-lg);
    }
    .fila[data-estado='REQUIERE_RECONEXION'] { border-color: var(--mal-texto); }
    .red { width: 1.5rem; height: 1.5rem; color: var(--acento-texto); }
    .usuario { margin: 0; display: flex; gap: var(--e-2); align-items: baseline; min-width: 0; }
    .usuario strong { overflow: hidden; text-overflow: ellipsis; white-space: nowrap; }
    .detalle { margin: var(--e-1) 0 0; display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-2); font-size: var(--fs-xs); color: var(--texto-sec); }
    .acciones { display: flex; flex-wrap: wrap; align-items: center; justify-content: flex-end; gap: var(--e-3); }
    .texto { background: transparent; border-color: transparent; color: var(--texto-sec); font-weight: 500; }
    .confirmar { display: inline-flex; flex-wrap: wrap; align-items: center; gap: var(--e-2); font-size: var(--fs-sm); max-width: 34rem; animation: entra 150ms var(--ease-out); }
    .peligro { background: var(--mal-texto); border-color: var(--mal-texto); color: #fff; }
    @media (hover: hover) and (pointer: fine) { .texto:hover:not(:disabled) { color: var(--mal-texto); } }
  `,
})
export class CuentasAuto implements OnInit {
  private readonly api = inject(RedesAutoApi);
  private readonly irA = inject(IR_A_URL);

  protected readonly cuentas = signal<CuentaAuto[]>([]);
  protected readonly cargando = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<{ tono: 'ok' | 'mal' | 'info'; texto: string } | null>(null);
  protected readonly cambiando = signal<string | null>(null);
  protected readonly conectando = signal<RedAuto | null>(null);
  protected readonly desconectando = signal<string | null>(null);

  ngOnInit(): void {
    void this.cargar();
  }

  protected async cargar(): Promise<void> {
    this.cargando.set(true);
    try {
      this.cuentas.set(await this.api.cuentas());
      this.error.set(null);
    } catch (e) {
      this.error.set(mensaje(e));
    } finally {
      this.cargando.set(false);
    }
  }

  protected async conectar(red: RedAuto): Promise<void> {
    this.conectando.set(red);
    this.aviso.set(null);
    try {
      const { url } = await this.api.iniciarConexion(red);
      this.irA(url);
    } catch (e) {
      this.aviso.set({ tono: 'mal', texto: `No pudimos abrir ${nombreRed(red)}. ${mensaje(e)}` });
      this.conectando.set(null);
    }
  }

  protected async alternar(c: CuentaAuto, encender: boolean): Promise<void> {
    this.cambiando.set(c.id);
    this.aviso.set(null);
    try {
      const nueva = encender ? await this.api.reanudar(c.id) : await this.api.pausar(c.id);
      this.cuentas.update((l) => l.map((x) => (x.id === c.id ? { ...x, ...nueva } : x)));
      this.aviso.set({ tono: 'ok', texto: encender ? `@${c.usuario} quedó encendida.` : `@${c.usuario} quedó apagada: no responderá a nadie.` });
    } catch (e) {
      this.aviso.set({ tono: 'mal', texto: `No pudimos cambiar @${c.usuario}. ${mensaje(e)}` });
    } finally {
      this.cambiando.set(null);
    }
  }

  protected async desconectar(c: CuentaAuto): Promise<void> {
    this.desconectando.set(null);
    try {
      await this.api.desconectar(c.id);
      this.cuentas.update((l) => l.filter((x) => x.id !== c.id));
      this.aviso.set({ tono: 'ok', texto: `@${c.usuario} quedó desconectada.` });
    } catch (e) {
      this.aviso.set({ tono: 'mal', texto: `No pudimos desconectar @${c.usuario}. ${mensaje(e)}` });
    }
  }

  protected estado = (c: CuentaAuto) => estadoDeCuenta(c.estado);
  protected encendida = (c: CuentaAuto) => estaEncendida(c.estado);
  protected icono = (c: CuentaAuto) => iconoDeRed(c.red);
  protected nombre = (c: CuentaAuto) => nombreRed(c.red);
  protected hora = (iso: string) => formatoHora(iso);
}

function mensaje(e: unknown): string {
  return e instanceof FalloRedesAuto ? e.message : 'Vuelve a intentarlo.';
}
