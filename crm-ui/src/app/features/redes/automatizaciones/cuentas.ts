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
        <button type="button" class="texto" [attr.aria-expanded]="conClave()" aria-controls="con-clave" (click)="conClave.set(!conClave())">
          Ya tengo la clave
        </button>
      </div>
    </header>

    @if (conClave()) {
      <form id="con-clave" class="con-clave" (submit)="$event.preventDefault(); guardarClave()" aria-label="Conectar con una clave que ya tengo">
        <p class="nota">Usa la clave de larga duración que el dueño ya generó en Meta. Se guarda cifrada y no vuelve a mostrarse.</p>
        <div class="par">
          <label>
            <span class="etiqueta">Red</span>
            <select [value]="clave().red" (change)="ponerClave('red', $any($event.target).value)">
              <option value="INSTAGRAM">Instagram</option>
              <option value="FACEBOOK">Facebook</option>
            </select>
          </label>
          <label>
            <span class="etiqueta">Usuario o nombre de la página</span>
            <input type="text" [value]="clave().usuario" (input)="ponerClave('usuario', $any($event.target).value)" placeholder="renaser.pe" maxlength="100" />
          </label>
        </div>
        <div class="par">
          <label>
            <span class="etiqueta">Número de la cuenta (el que da Meta)</span>
            <input type="text" inputmode="numeric" [value]="clave().idExterno" (input)="ponerClave('idExterno', $any($event.target).value)" maxlength="40" />
          </label>
          <label>
            <span class="etiqueta">Clave</span>
            <input type="password" autocomplete="off" [value]="clave().credencial" (input)="ponerClave('credencial', $any($event.target).value)" />
          </label>
        </div>
        @if (errorClave(); as e) { <p class="error" role="alert">{{ e }}</p> }
        <div class="pie">
          <button type="button" (click)="conClave.set(false)">Cancelar</button>
          <button type="submit" class="primary" [disabled]="guardandoClave()">{{ guardandoClave() ? 'Conectando…' : 'Conectar la cuenta' }}</button>
        </div>
      </form>
    }

    @if (aviso(); as a) {
      <p class="mensaje" [attr.data-tono]="a.tono" [attr.role]="a.tono === 'mal' ? 'alert' : 'status'">{{ a.texto }}</p>
    }

    @if (error(); as e) {
      <p class="mensaje" data-tono="mal" role="alert">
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
                @if (c.motivo) { <span>{{ c.motivo }}</span> }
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
    .con-clave { display: grid; gap: var(--e-3); padding: var(--e-4); margin-bottom: var(--e-4); background: var(--superficie); border: 1px solid var(--borde); border-radius: var(--r-lg); animation: entra 150ms var(--ease-out); }
    .con-clave label { display: grid; gap: var(--e-1); }
    .par { display: grid; grid-template-columns: 1fr 1fr; gap: var(--e-3); }
    .nota { margin: 0; color: var(--texto-sec); font-size: var(--fs-sm); }
    .error { margin: 0; color: var(--mal-texto); font-size: var(--fs-sm); font-weight: 550; }
    .pie { display: flex; justify-content: flex-end; gap: var(--e-2); }

    .mensaje { margin: 0 0 var(--e-3); padding: var(--e-2) var(--e-3); border-radius: var(--r-md); background: var(--info-fondo); color: var(--info-texto); font-size: var(--fs-sm); font-weight: 550; animation: entra 150ms var(--ease-out); }
    .mensaje[data-tono='ok'] { background: var(--ok-fondo); color: var(--ok-texto); }
    .mensaje[data-tono='mal'] { background: var(--mal-fondo); color: var(--mal-texto); }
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
  protected readonly conClave = signal(false);
  protected readonly clave = signal({ red: 'INSTAGRAM' as 'INSTAGRAM' | 'FACEBOOK', usuario: '', idExterno: '', credencial: '' });
  protected readonly guardandoClave = signal(false);
  protected readonly errorClave = signal<string | null>(null);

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

  protected ponerClave(campo: 'red' | 'usuario' | 'idExterno' | 'credencial', valor: string): void {
    this.clave.update((c) => ({ ...c, [campo]: valor }));
  }

  protected async guardarClave(): Promise<void> {
    const c = this.clave();
    if (!c.usuario.trim() || !c.idExterno.trim() || !c.credencial.trim()) {
      this.errorClave.set('Faltan datos: escribe el usuario, el número de la cuenta y la clave.');
      return;
    }
    this.guardandoClave.set(true);
    this.errorClave.set(null);
    try {
      const nueva = await this.api.conectarConClave({ red: c.red, usuario: c.usuario.trim(), idExterno: c.idExterno.trim(), credencial: c.credencial.trim() });
      this.cuentas.update((l) => [...l.filter((x) => x.id !== nueva.id), nueva]);
      this.clave.set({ red: 'INSTAGRAM', usuario: '', idExterno: '', credencial: '' });
      this.conClave.set(false);
      this.aviso.set({ tono: 'ok', texto: `@${nueva.usuario} quedó conectada.` });
    } catch (e) {
      this.errorClave.set(mensaje(e));
    } finally {
      this.guardandoClave.set(false);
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
