import { ChangeDetectionStrategy, Component, OnInit, inject, signal } from '@angular/core';
import { CuentaAuto, FalloRedesAuto, OpcionesConexion, RedConectable, RedesAutoApi, ResultadoImportacion, estadoDeCuenta, estaEncendida, noContestaMensajes, nombreRed, propositoLegible } from '../../../core/redes-auto/redes-auto-api';
import { formatoHora } from '../../../shared/fechas';
import { Etiqueta } from '../../../shared/ui/etiqueta';
import { EstadoVacio } from '../../../shared/ui/estado-vacio';
import { Icono } from '../../../shared/icono';
import { Interruptor } from './interruptor';
import { PropositoCuentaEditor } from './proposito-cuenta';
import { iconoDeRed } from './red-icono';

/**
 * Redes ▸ Automatizaciones ▸ **Cuentas** (spec 014, US1, FR-004): conectar, ver si funciona, encender o apagar cada
 * cuenta, volver a conectarla si pide permiso otra vez, y desconectarla.
 *
 * Conectar es un solo botón, igual para Instagram y Facebook: la lista sale del token de Meta que el servidor ya tiene
 * (sin pegar nada) o, como opción, de uno que se pega; se elige la cuenta y listo. El token nunca vuelve a la pantalla.
 *
 * El interruptor es de la cuenta: apagada, no responde a nadie y no gasta cupo; los eventos siguen guardándose.
 *
 * «Traer conversaciones recientes» solo LEE de Meta y deja los mensajes directos recientes en la Bandeja, marcados como
 * importados: sirve aunque la cuenta esté apagada y nunca hace que el bot ni una regla le escriba a nadie. Al conectar
 * una cuenta ya se trae sola una vez; aquí se ve cómo salió y, si falló, qué hacer.
 */
@Component({
  selector: 'app-auto-cuentas',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [Etiqueta, EstadoVacio, Icono, Interruptor, PropositoCuentaEditor],
  template: `
    <header class="cabecera">
      <p class="intro">Cada cuenta se enciende y se apaga sola. Apagada, no responde a nadie.</p>
      <button type="button" class="primary" [attr.aria-expanded]="abierto()" aria-controls="conectar-cuenta" (click)="abrir('instagram')">
        Conectar
      </button>
    </header>

    @if (abierto()) {
      <section id="conectar-cuenta" class="panel" aria-label="Conectar una cuenta">
        <div class="redes" role="group" aria-label="Red">
          <button type="button" [class.activa]="red() === 'instagram'" [attr.aria-pressed]="red() === 'instagram'" (click)="cambiarRed('instagram')">Instagram</button>
          <button type="button" [class.activa]="red() === 'facebook'" [attr.aria-pressed]="red() === 'facebook'" (click)="cambiarRed('facebook')">Facebook y Messenger</button>
        </div>

        @if (buscando()) {
          <p class="nota" role="status">Buscando las cuentas…</p>
        } @else if (opciones(); as o) {
          @if (o.aviso) { <p class="aviso-token" role="alert">{{ o.aviso }}</p> }
          @if (o.cuentas.length) {
            <fieldset class="lista">
              <legend class="etiqueta">Elige la cuenta</legend>
              @for (c of o.cuentas; track c.idExterno) {
                <label class="opcion" [class.ocupada]="c.conectada">
                  <input type="radio" name="cuenta-a-conectar" [value]="c.idExterno" [disabled]="c.conectada" [checked]="elegida() === c.idExterno" (change)="elegida.set(c.idExterno)" />
                  <span><strong>{{ red() === 'instagram' ? '@' + c.usuario : c.usuario }}</strong>
                    @if (red() === 'instagram') { <span class="muted">Página {{ c.pagina }}</span> }
                    @if (c.conectada) { <span class="muted">Ya está conectada</span> }
                  </span>
                </label>
              }
            </fieldset>
          }
          @if (pegando()) {
            <form class="token" (submit)="$event.preventDefault(); verConToken()" aria-label="Usar otra clave">
              <label>
                <span class="etiqueta">Token de System User</span>
                <input type="password" autocomplete="off" [value]="token()" (input)="token.set($any($event.target).value)" />
              </label>
              <button type="submit" [disabled]="!token().trim()">Ver las cuentas</button>
            </form>
          } @else if (o.tokenDelServidor) {
            <button type="button" class="texto" (click)="pegando.set(true)">Usar otra clave</button>
          }
        }

        @if (errorConectar(); as e) { <p class="error" role="alert">{{ e }}</p> }
        <div class="pie">
          <button type="button" (click)="cerrar()">Cancelar</button>
          <button type="button" class="primary" [disabled]="!elegida() || guardando()" (click)="conectarElegida()">
            {{ guardando() ? 'Conectando…' : 'Conectar la cuenta' }}
          </button>
        </div>
      </section>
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
              @if (c.historial; as h) {
                <p class="historial" [attr.data-estado]="h.estado">
                  @if (h.estado === 'OK') {
                    Conversaciones: se trajeron {{ h.mensajes }} {{ h.mensajes === 1 ? 'mensaje' : 'mensajes' }} de {{ h.conversaciones }}
                    {{ h.conversaciones === 1 ? 'conversación' : 'conversaciones' }}.
                  } @else {
                    No se pudieron traer las conversaciones.
                  }
                  @if (h.aviso) { <span class="aviso-hist" [attr.role]="h.estado === 'ERROR' ? 'alert' : null">{{ h.aviso }}</span> }
                </p>
              }
            </div>

            <div class="acciones">
              @if (c.estado === 'REQUIERE_RECONEXION') {
                <button type="button" class="primary" (click)="abrir(c.red === 'instagram' ? 'instagram' : 'facebook')">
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
              @if (c.estado !== 'REQUIERE_RECONEXION') {
                <button type="button" class="texto traer" [disabled]="trayendo() === c.id" [attr.aria-label]="'Traer conversaciones recientes de @' + c.usuario" (click)="traer(c)">
                  {{ trayendo() === c.id ? 'Trayendo…' : 'Traer conversaciones recientes' }}
                </button>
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

            @if (c.red !== 'tiktok') {
              <div class="proposito">
                <p class="que-hace">
                  <span class="muted">¿Qué hace?</span>
                  <app-etiqueta [texto]="queHace(c).texto" [tono]="queHace(c).tono" />
                  <button type="button" class="texto elegir" [attr.aria-expanded]="eligiendo() === c.id" [attr.aria-label]="'Elegir qué hace @' + c.usuario" (click)="eligiendo.set(eligiendo() === c.id ? null : c.id)">
                    {{ c.proposito && c.proposito.tipo !== 'NINGUNO' ? 'Cambiar' : 'Elegir' }}
                  </button>
                </p>
                @if (avisoNinguno() === c.id) {
                  <p class="mensaje" data-tono="aviso" role="alert">
                    Esta cuenta todavía no sabe qué contestar. Si la enciendes así, no responderá a los mensajes que le escriban (los comentarios con reglas sí).
                    <button type="button" class="primary" (click)="avisoNinguno.set(null); eligiendo.set(c.id)">Elegir qué hace</button>
                    <button type="button" (click)="encenderIgual(c)">Encender sin contestar mensajes</button>
                  </p>
                }
                @if (eligiendo() === c.id) {
                  <app-auto-proposito [cuenta]="c" (guardado)="propositoGuardado($event)" (cerrar)="eligiendo.set(null)" />
                }
              </div>
            }
          </li>
        }
      </ul>
    }
  `,
  styles: `
    :host { display: block; }
    .cabecera { display: flex; flex-wrap: wrap; align-items: center; justify-content: space-between; gap: var(--e-3); margin-bottom: var(--e-4); }
    .intro { margin: 0; color: var(--texto-sec); max-width: 46ch; }
    .cargando { color: var(--texto-sec); }
    .panel { display: grid; gap: var(--e-3); padding: var(--e-4); margin-bottom: var(--e-4); background: var(--superficie); border: 1px solid var(--borde); border-radius: var(--r-lg); animation: entra 150ms var(--ease-out); }
    .panel label { display: grid; gap: var(--e-1); }
    .redes { display: flex; flex-wrap: wrap; gap: var(--e-2); }
    .redes .activa { background: var(--acento-fondo, var(--superficie)); border-color: var(--acento-texto); font-weight: 600; }
    .lista { display: grid; gap: var(--e-2); margin: 0; padding: 0; border: 0; }
    .opcion { display: flex !important; align-items: center; gap: var(--e-3); padding: var(--e-2) var(--e-3); border: 1px solid var(--borde); border-radius: var(--r-md); cursor: pointer; }
    .opcion.ocupada { opacity: 0.6; cursor: default; }
    .opcion span { display: flex; flex-wrap: wrap; gap: var(--e-2); align-items: baseline; }
    .token { display: flex; flex-wrap: wrap; align-items: end; gap: var(--e-3); }
    .token label { flex: 1 1 18rem; }
    .nota { margin: 0; color: var(--texto-sec); font-size: var(--fs-sm); }
    .aviso-token { margin: 0; padding: var(--e-2) var(--e-3); border-radius: var(--r-md); background: var(--info-fondo); color: var(--info-texto); font-size: var(--fs-sm); font-weight: 550; }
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
    .historial { margin: var(--e-1) 0 0; display: flex; flex-wrap: wrap; gap: var(--e-2); font-size: var(--fs-xs); color: var(--texto-sec); }
    .historial[data-estado='ERROR'] .aviso-hist { color: var(--mal-texto); font-weight: 550; }
    .texto.traer { color: var(--acento-texto); }
    .acciones { display: flex; flex-wrap: wrap; align-items: center; justify-content: flex-end; gap: var(--e-3); }
    .proposito { grid-column: 1 / -1; display: grid; gap: var(--e-2); padding-top: var(--e-2); border-top: 1px solid var(--borde); }
    .que-hace { margin: 0; display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-2); font-size: var(--fs-sm); }
    .texto.elegir { color: var(--acento-texto); }
    .mensaje[data-tono='aviso'] { background: var(--aviso-fondo, var(--info-fondo)); color: var(--aviso-texto, var(--info-texto)); display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-2); }
    .texto { background: transparent; border-color: transparent; color: var(--texto-sec); font-weight: 500; }
    .confirmar { display: inline-flex; flex-wrap: wrap; align-items: center; gap: var(--e-2); font-size: var(--fs-sm); max-width: 34rem; animation: entra 150ms var(--ease-out); }
    .peligro { background: var(--mal-texto); border-color: var(--mal-texto); color: #fff; }
    @media (hover: hover) and (pointer: fine) { .texto:hover:not(:disabled) { color: var(--mal-texto); } }
  `,
})
export class CuentasAuto implements OnInit {
  private readonly api = inject(RedesAutoApi);

  protected readonly cuentas = signal<CuentaAuto[]>([]);
  protected readonly cargando = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly aviso = signal<{ tono: 'ok' | 'mal' | 'info'; texto: string } | null>(null);
  protected readonly cambiando = signal<string | null>(null);
  protected readonly desconectando = signal<string | null>(null);
  protected readonly trayendo = signal<string | null>(null);
  /** La cuenta cuyo «¿qué hace?» está abierto, y la que pidió encenderse sin propósito (hay que confirmar). */
  protected readonly eligiendo = signal<string | null>(null);
  protected readonly avisoNinguno = signal<string | null>(null);

  // Conectar: un solo flujo para las dos redes (elegir red ▸ ver las cuentas ▸ elegir ▸ conectar).
  protected readonly abierto = signal(false);
  protected readonly red = signal<RedConectable>('instagram');
  protected readonly opciones = signal<OpcionesConexion | null>(null);
  protected readonly buscando = signal(false);
  protected readonly pegando = signal(false);
  protected readonly token = signal('');
  protected readonly elegida = signal<string | null>(null);
  protected readonly guardando = signal(false);
  protected readonly errorConectar = signal<string | null>(null);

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

  protected abrir(red: RedConectable): void {
    this.aviso.set(null);
    this.abierto.set(true);
    this.pegando.set(false);
    this.token.set('');
    void this.cambiarRed(red);
  }

  protected cerrar(): void {
    this.abierto.set(false);
    this.token.set('');
    this.opciones.set(null);
    this.elegida.set(null);
    this.errorConectar.set(null);
  }

  /** Cambia de red y vuelve a listar: con el token del servidor, o con el pegado si ya se pegó uno. */
  protected async cambiarRed(red: RedConectable): Promise<void> {
    this.red.set(red);
    await this.listar();
  }

  protected async verConToken(): Promise<void> {
    await this.listar();
  }

  private async listar(): Promise<void> {
    const pegado = this.pegando() ? this.token().trim() : '';
    this.buscando.set(true);
    this.elegida.set(null);
    this.errorConectar.set(null);
    try {
      const o = await this.api.opcionesDeConexion(this.red(), pegado || undefined);
      this.opciones.set(o);
      // Sin token en el servidor, o uno que no sirve: el campo para pegar aparece solo.
      if (o.aviso || !o.tokenDelServidor) this.pegando.set(true);
      const libres = o.cuentas.filter((c) => !c.conectada);
      if (libres.length === 1) this.elegida.set(libres[0].idExterno);
    } catch (e) {
      this.opciones.set(null);
      this.errorConectar.set(mensaje(e));
    } finally {
      this.buscando.set(false);
    }
  }

  protected async conectarElegida(): Promise<void> {
    const id = this.elegida();
    const o = this.opciones();
    if (!id || !o) return;
    this.guardando.set(true);
    this.errorConectar.set(null);
    try {
      // Si la lista salió del token del servidor, no se manda ninguno: el CRM usa el suyo.
      const pegado = o.usaTokenDelServidor ? undefined : this.token().trim() || undefined;
      const nueva = await this.api.conectarCuenta(this.red(), id, pegado);
      this.cuentas.update((l) => [...l.filter((x) => x.id !== nueva.id), nueva]);
      this.cerrar();
      this.aviso.set({ tono: 'ok', texto: `@${nueva.usuario} quedó conectada. Enciéndela cuando esté lista.` });
    } catch (e) {
      this.errorConectar.set(mensaje(e));
    } finally {
      this.guardando.set(false);
    }
  }

  protected async alternar(c: CuentaAuto, encender: boolean, confirmado = false): Promise<void> {
    // Una cuenta sin propósito no contesta mensajes: encenderla así necesita un aviso claro (spec 016, FR-013).
    if (encender && !confirmado && c.red !== 'tiktok' && noContestaMensajes(c)) {
      this.avisoNinguno.set(c.id);
      return;
    }
    this.avisoNinguno.set(null);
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

  protected encenderIgual(c: CuentaAuto): Promise<void> {
    return this.alternar(c, true, true);
  }

  protected propositoGuardado(nueva: CuentaAuto): void {
    this.cuentas.update((l) => l.map((x) => (x.id === nueva.id ? { ...x, proposito: nueva.proposito } : x)));
    this.eligiendo.set(null);
    this.aviso.set({ tono: 'ok', texto: `Listo: @${nueva.usuario} ahora está en «${propositoLegible(nueva).texto}».` });
  }

  /** Lee de Meta los mensajes directos recientes y los deja en la Bandeja. Solo lee: sirve con la cuenta apagada. */
  protected async traer(c: CuentaAuto): Promise<void> {
    this.trayendo.set(c.id);
    this.aviso.set(null);
    try {
      const r = await this.api.importarConversaciones(c.id);
      this.aviso.set(avisoDeImportacion(c, r));
      if (r.estado !== 'ESPERA') {
        const historial = { estado: r.estado === 'OK' ? ('OK' as const) : ('ERROR' as const), en: new Date().toISOString(), conversaciones: r.conversaciones, mensajes: r.mensajesNuevos, aviso: r.aviso };
        this.cuentas.update((l) => l.map((x) => (x.id === c.id ? { ...x, historial } : x)));
      }
    } catch (e) {
      this.aviso.set({ tono: 'mal', texto: `No pudimos traer las conversaciones de @${c.usuario}. ${mensaje(e)}` });
    } finally {
      this.trayendo.set(null);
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

  protected queHace = (c: CuentaAuto) => propositoLegible(c);
  protected estado = (c: CuentaAuto) => estadoDeCuenta(c.estado);
  protected encendida = (c: CuentaAuto) => estaEncendida(c.estado);
  protected icono = (c: CuentaAuto) => iconoDeRed(c.red);
  protected nombre = (c: CuentaAuto) => nombreRed(c.red);
  protected hora = (iso: string) => formatoHora(iso);
}

function avisoDeImportacion(c: CuentaAuto, r: ResultadoImportacion): { tono: 'ok' | 'mal' | 'info'; texto: string } {
  if (r.estado === 'ERROR') return { tono: 'mal', texto: r.aviso ?? `No se pudieron traer las conversaciones de @${c.usuario}.` };
  if (r.estado === 'ESPERA') return { tono: 'info', texto: r.aviso ?? 'Ya se trajeron hace un momento. Espera unos minutos.' };
  const base =
    r.mensajesNuevos > 0
      ? `Se trajeron ${r.mensajesNuevos} ${r.mensajesNuevos === 1 ? 'mensaje' : 'mensajes'} de ${r.conversaciones} ${r.conversaciones === 1 ? 'conversación' : 'conversaciones'} de @${c.usuario}. Ya están en la Bandeja, marcados como importados.`
      : `No hay mensajes nuevos de @${c.usuario}${r.mensajesRepetidos > 0 ? ': ya estaban en la Bandeja' : ''}.`;
  return { tono: 'ok', texto: r.aviso ? `${base} ${r.aviso}` : base };
}

function mensaje(e: unknown): string {
  return e instanceof FalloRedesAuto ? e.message : 'Vuelve a intentarlo.';
}
