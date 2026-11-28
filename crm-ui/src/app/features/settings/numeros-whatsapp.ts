import { Component, OnInit, inject, signal } from '@angular/core';
import {
  CambioNumero,
  ClavePunto,
  Comprobacion,
  Conexion,
  EstadoNumero,
  FalloNumero,
  Numero,
  NumerosApi,
  LIMITES_ASISTENTE,
  PROPOSITOS,
  PropositoNumero,
  etiquetaProposito,
  exigeGuia,
  falloNumero,
  numeroLegible,
} from '../../core/numeros/numeros-api';
import { Marca, MarcasApi } from '../../core/marcas/marcas';
import { AgenteNumero } from '../numeros/agente-numero';
import { EstadoAgente } from '../agentes/estado-agente';
import { AsistenteArchivos } from './asistente-archivos';
import { esGuiaSugerida, guiaSugerida } from './guias-por-proposito';
import { ErrorRegistro, RegistroIntegrado, queFalta } from '../../core/numeros/registro-integrado';
import { nuevoId } from '../../shared/id';
import { formatoFechaHora } from '../../shared/fechas';
import { Etiqueta, TonoEtiqueta } from '../../shared/ui/etiqueta';

/** Cómo se lee cada estado: texto y tono. El color nunca va solo. */
export const ESTADOS_NUMERO: Record<EstadoNumero, { texto: string; tono: TonoEtiqueta }> = {
  POR_CONECTAR: { texto: 'Por conectar', tono: 'aviso' },
  ACTIVO: { texto: 'Activo', tono: 'ok' },
  PAUSADO: { texto: 'Pausado', tono: 'neutro' },
  DESCONECTADO: { texto: 'Desconectado', tono: 'mal' },
};

const PUNTOS: Record<ClavePunto, string> = {
  token: 'Permiso de Meta (token)',
  app_suscrita: 'App suscrita a la cuenta',
  conectado: 'Número conectado',
  coexistencia: 'En coexistencia con el celular',
  calidad: 'Calidad del número',
  plantillas: 'Plantillas aprobadas',
  ultimo_aviso: 'Último aviso recibido',
};

export function nombreDelPunto(clave: ClavePunto): string {
  return PUNTOS[clave] ?? clave;
}

/** Los dígitos de un número escrito a mano («+51 969 485 100» → «51969485100»). */
export function soloDigitos(texto: string): string {
  return texto.replace(/\D/g, '');
}

export interface Borrador {
  nombre: string;
  numeroVisible: string;
  proposito: PropositoNumero;
  bienvenida: string;
  guia: string;
  /** La marca del número; vacío = sin marca. Se guarda por su ruta propia, no con el `PATCH` del número. */
  marcaId?: string;
  asistenteNombre?: string;
  asistenteTono?: string;
}

function borradorDe(n: Numero): Borrador {
  return {
    nombre: n.nombre ?? '',
    numeroVisible: n.numeroVisible ?? '',
    proposito: n.proposito,
    bienvenida: n.bienvenida ?? '',
    guia: n.guia ?? '',
    asistenteNombre: n.asistenteNombre ?? '',
    asistenteTono: n.asistenteTono ?? '',
  };
}

/** Lo que impide guardar, en llano. */
export function erroresDeNumero(b: Borrador): string[] {
  const falta: string[] = [];
  const nombre = b.nombre.trim();
  if (!nombre || nombre.length > 60) falta.push('El nombre va de 1 a 60 caracteres.');
  const digitos = soloDigitos(b.numeroVisible);
  if (digitos && !/^[1-9][0-9]{7,14}$/.test(digitos)) falta.push('El número debe tener de 8 a 15 dígitos, con el prefijo del país (ej.: 51969485100).');
  if (b.bienvenida.trim().length > 600) falta.push('La bienvenida va hasta 600 caracteres.');
  if (b.guia.trim().length > 4000) falta.push('La guía va hasta 4000 caracteres.');
  if (exigeGuia(b.proposito) && !b.guia.trim()) falta.push('Este propósito necesita su guía: escribe qué debe contestar el bot.');
  if ((b.asistenteNombre ?? '').trim().length > LIMITES_ASISTENTE.nombre) falta.push(`El nombre del asistente va hasta ${LIMITES_ASISTENTE.nombre} caracteres.`);
  if ((b.asistenteTono ?? '').trim().length > LIMITES_ASISTENTE.tono) falta.push(`El tono va hasta ${LIMITES_ASISTENTE.tono} caracteres.`);
  return falta;
}

/** Solo viaja lo que cambió; los textos vacíos viajan como `null`. */
export function cambiosDe(n: Numero, b: Borrador): CambioNumero {
  const c: CambioNumero = {};
  if (b.nombre.trim() !== (n.nombre ?? '')) c.nombre = b.nombre.trim();
  const digitos = soloDigitos(b.numeroVisible);
  if (digitos && digitos !== (n.numeroVisible ?? '')) c.numeroVisible = digitos;
  if (b.proposito !== n.proposito) c.proposito = b.proposito;
  if (b.bienvenida.trim() !== (n.bienvenida ?? '')) c.bienvenida = b.bienvenida.trim() || null;
  if (b.guia.trim() !== (n.guia ?? '')) c.guia = b.guia.trim() || null;
  if (b.asistenteNombre !== undefined && b.asistenteNombre.trim() !== (n.asistenteNombre ?? '')) c.asistenteNombre = b.asistenteNombre.trim() || null;
  if (b.asistenteTono !== undefined && b.asistenteTono.trim() !== (n.asistenteTono ?? '')) c.asistenteTono = b.asistenteTono.trim() || null;
  return c;
}

/**
 * «Números de WhatsApp» en Ajustes (spec 025): cada número que atiende el bot, con su estado, su propósito
 * (ventas, eventos, seguimiento o soporte), su marca, «Comprobar conexión», la edición de su bienvenida y su guía, y su asistente
 * (nombre, tono, foto y notas de voz; spec 038). Los tokens son del bot:
 * esta pantalla nunca los recibe ni los muestra.
 */
@Component({
  selector: 'app-numeros-whatsapp',
  imports: [Etiqueta, AsistenteArchivos, AgenteNumero, EstadoAgente],
  template: `
    <div class="card bloque">
      <p class="muted ayuda">
        Los números por los que el bot atiende. Cada evento elige por cuáles se inscribe la gente. Un número de
        <strong>eventos</strong> inscribe y vende; los demás conversan con su propia guía y el cerebro de su marca.
      </p>

      <app-estado-agente />

      @if (mensaje(); as m) {
        <p class="aviso" [class.malo]="m.malo" [attr.role]="m.malo ? 'alert' : 'status'">{{ m.texto }}</p>
      }

      <div class="acciones">
        <button type="button" class="primary" (click)="conectar()" [disabled]="conectando()">
          {{ conectando() ? 'Conectando…' : 'Conectar número' }}
        </button>
        @if (pendiente()) {
          <button type="button" (click)="reintentar()" [disabled]="conectando()">Reintentar la conexión</button>
        }
      </div>

      @if (cargando()) {
        <p class="muted" role="status">Cargando los números…</p>
      } @else if (error(); as e) {
        <div class="fila-error" role="status">
          <p>{{ e }}</p>
          <button type="button" (click)="cargar()">Reintentar</button>
        </div>
      } @else if (!numeros().length) {
        <p class="aviso" role="status">Todavía no hay números conectados.</p>
      } @else {
        <ul class="lista" aria-label="Números de WhatsApp">
          @for (n of numeros(); track n.id) {
            <li class="numero" [attr.data-estado]="n.estado">
              <div class="cabecera">
                <strong class="nombre">{{ n.nombre || 'Sin nombre' }}</strong>
                <span class="tel">{{ legible(n) }}</span>
              </div>
              <div class="chips">
                <app-etiqueta [texto]="estado(n).texto" [tono]="estado(n).tono" />
                <app-etiqueta [texto]="proposito(n.proposito)" tono="info" />
                @if (marcaDe(n.id); as m) { <app-etiqueta [texto]="m" tono="neutro" /> }
                @if (n.asistenteNombre) { <app-etiqueta [texto]="'Asistente: ' + n.asistenteNombre" tono="neutro" /> }
                @if (n.principal) { <app-etiqueta texto="Principal" tono="acento" /> }
                @if (n.coexistencia) { <app-etiqueta texto="En coexistencia" tono="neutro" /> }
              </div>
              <p class="muted ultimo">
                {{ n.ultimoAviso ? 'Último aviso: ' + fecha(n.ultimoAviso) : 'Todavía no ha recibido avisos.' }}
              </p>
              @if (n.estado === 'DESCONECTADO') {
                <p class="aviso malo" role="alert">
                  Este número se desconectó y no contesta. Pulsa «Comprobar conexión» o vuelve a conectarlo.
                </p>
              }

              <div class="acciones">
                <button type="button" (click)="comprobar(n)" [disabled]="ocupado(n.id)">
                  {{ comprobando() === n.id ? 'Comprobando…' : 'Comprobar conexión' }}
                </button>
                <button type="button" (click)="editar(n)" [attr.aria-expanded]="editando() === n.id">
                  {{ editando() === n.id ? 'Cerrar' : 'Editar' }}
                </button>
                @if (n.estado === 'ACTIVO') {
                  <button type="button" (click)="cambiarEstado(n, 'PAUSADO')" [disabled]="ocupado(n.id)">Pausar</button>
                } @else if (n.estado === 'PAUSADO') {
                  <button type="button" (click)="cambiarEstado(n, 'ACTIVO')" [disabled]="ocupado(n.id)">Reanudar</button>
                }
              </div>

              <app-agente-numero [numero]="n" (cambiado)="cargar()" />

              @if (resultado(n.id); as r) {
                <ul class="puntos" [attr.aria-label]="'Comprobación de ' + (n.nombre || 'este número')">
                  @for (p of r.puntos; track p.clave) {
                    <li [class.mal]="!p.ok" [attr.data-ok]="p.ok">
                      <span class="marca" aria-hidden="true">{{ p.ok ? '✓' : '✕' }}</span>
                      <span><strong>{{ punto(p.clave) }}</strong>
                        <span class="visually">{{ p.ok ? ': bien' : ': falta' }}</span>
                        @if (p.detalle) { <small class="muted"> — {{ p.detalle }}</small> }
                      </span>
                    </li>
                  }
                </ul>
                <p class="aviso" [class.malo]="!r.listo" role="status">
                  {{ r.listo ? 'Todo listo: el número puede contestar.' : 'Falta algo para que conteste. Arregla los puntos en rojo y vuelve a comprobar.' }}
                </p>
              }

              @if (editando() === n.id) {
                <form class="editor" (submit)="guardar($event, n)">
                  <div class="par">
                    <label class="campo">
                      <span class="etiqueta">Nombre</span>
                      <input name="nombre" [value]="b().nombre" (input)="poner('nombre', $event)" maxlength="60" />
                    </label>
                    <label class="campo">
                      <span class="etiqueta">Número que ve la gente</span>
                      <input name="numero" inputmode="tel" [value]="b().numeroVisible" (input)="poner('numeroVisible', $event)"
                             placeholder="+51 969 485 100" />
                    </label>
                  </div>
                  <div class="par">
                    <label class="campo">
                      <span class="etiqueta">Para qué se usa</span>
                      <select name="proposito" [value]="b().proposito" (change)="cambiarProposito($event)">
                        @for (p of propositos; track p.valor) {
                          <option [value]="p.valor" [selected]="b().proposito === p.valor">{{ p.etiqueta }}: {{ p.ayuda }}</option>
                        }
                      </select>
                    </label>
                    @if (marcas().length) {
                      <label class="campo">
                        <span class="etiqueta">Marca</span>
                        <select name="marca" (change)="poner('marcaId', $event)">
                          <option value="" [selected]="!b().marcaId">Sin marca</option>
                          @for (m of marcas(); track m.id) {
                            <option [value]="m.id" [selected]="b().marcaId === m.id">{{ m.nombre }}</option>
                          }
                        </select>
                      </label>
                    }
                  </div>
                  <label class="campo">
                    <span class="etiqueta">Bienvenida <span class="muted">(opcional)</span></span>
                    <textarea name="bienvenida" rows="2" maxlength="600" [value]="b().bienvenida" (input)="poner('bienvenida', $event)"
                              placeholder="Lo primero que lee quien escribe a este número."></textarea>
                  </label>
                  <label class="campo">
                    <span class="etiqueta">Guía del bot {{ exige(b().proposito) ? '(obligatoria)' : '(opcional)' }}</span>
                    <textarea name="guia" rows="5" maxlength="4000" [value]="b().guia" (input)="poner('guia', $event)"
                              placeholder="Quiénes son, qué ofrecen y cómo conversar. No pongan precios de otros eventos."></textarea>
                  </label>
                  <fieldset class="asistente">
                    <legend class="etiqueta">Asistente</legend>
                    <div class="par">
                      <label class="campo">
                        <span class="etiqueta">Nombre <span class="muted">(opcional)</span></span>
                        <input name="asistenteNombre" [value]="b().asistenteNombre" (input)="poner('asistenteNombre', $event)"
                               [maxLength]="limites.nombre" placeholder="Cómo se presenta; sin nombre dice «el asistente»" />
                      </label>
                      <label class="campo">
                        <span class="etiqueta">Tono <span class="muted">(opcional)</span></span>
                        <input name="asistenteTono" [value]="b().asistenteTono" (input)="poner('asistenteTono', $event)"
                               [maxLength]="limites.tono" placeholder="Ej.: cercano y directo" />
                      </label>
                    </div>
                    <app-asistente-archivos [numero]="n" (cambiado)="cargar()" />
                  </fieldset>
                  @for (e of erroresForm(); track e) { <p class="error" role="alert">{{ e }}</p> }
                  <div class="acciones">
                    <button type="submit" class="primary" [disabled]="guardando()">{{ guardando() ? 'Guardando…' : 'Guardar' }}</button>
                    <button type="button" (click)="editando.set(null)" [disabled]="guardando()">Cancelar</button>
                  </div>
                </form>
              }
            </li>
          }
        </ul>
      }
    </div>
  `,
  styles: `
    .bloque { display: grid; gap: var(--e-3); }
    .lista { display: grid; gap: var(--e-3); margin: 0; padding: 0; list-style: none; }
    .numero { display: grid; gap: var(--e-2); padding: var(--e-3); border: 1px solid var(--borde); border-radius: var(--r-sm); min-width: 0; }
    .numero[data-estado='DESCONECTADO'] { border-color: var(--mal-texto); }
    .cabecera { display: flex; flex-wrap: wrap; align-items: baseline; gap: var(--e-1) var(--e-3); }
    .nombre { overflow-wrap: anywhere; }
    .tel { font-variant-numeric: tabular-nums; }
    .chips, .acciones { display: flex; flex-wrap: wrap; gap: var(--e-2); }
    .ultimo { margin: 0; font-size: var(--fs-sm); }
    .aviso { margin: 0; }
    .malo, .error { color: var(--mal-texto); }
    .error { margin: 0; }
    .puntos { display: grid; gap: var(--e-1); margin: 0; padding: 0; list-style: none; }
    .puntos li { display: flex; gap: var(--e-2); align-items: baseline; color: var(--ok-texto); }
    .puntos li.mal { color: var(--mal-texto); }
    .puntos small { color: var(--texto-sec); overflow-wrap: anywhere; }
    .visually { position: absolute; width: 1px; height: 1px; overflow: hidden; clip: rect(0 0 0 0); white-space: nowrap; }
    .editor { display: grid; gap: var(--e-2); border-top: 1px solid var(--borde); padding-top: var(--e-3); }
    .par { display: grid; grid-template-columns: repeat(auto-fit, minmax(14rem, 1fr)); gap: var(--e-2) var(--e-3); }
    .campo { display: grid; gap: 0.25rem; min-width: 0; }
    .asistente { display: grid; gap: var(--e-2); border: 1px solid var(--borde); border-radius: var(--r-sm); padding: var(--e-3); margin: 0; min-width: 0; }
    @media (max-width: 640px) { .acciones button { flex: 1 1 auto; } }
  `,
})
export class NumerosWhatsapp implements OnInit {
  private readonly api = inject(NumerosApi);
  private readonly registro = inject(RegistroIntegrado);
  private readonly marcasApi = inject(MarcasApi);

  protected readonly propositos = PROPOSITOS;
  protected readonly limites = LIMITES_ASISTENTE;
  protected readonly exige = exigeGuia;
  protected readonly proposito = etiquetaProposito;
  /** Marcas vigentes (para el selector) y la marca que tiene cada número (por el id de su cuenta de WhatsApp). */
  protected readonly marcas = signal<Marca[]>([]);
  private readonly marcaPorNumero = signal<Record<string, { id: string | null; nombre: string | null }>>({});

  protected readonly numeros = signal<Numero[]>([]);
  protected readonly cargando = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly mensaje = signal<{ texto: string; malo: boolean } | null>(null);
  protected readonly conectando = signal(false);
  /** La conexión que quedó en el aire (se perdió la respuesta): reintentar manda la MISMA clave. */
  protected readonly pendiente = signal<{ conexion: Conexion; clave: string } | null>(null);
  protected readonly comprobando = signal<string | null>(null);
  private readonly resultados = signal<Record<string, Comprobacion>>({});
  protected readonly editando = signal<string | null>(null);
  protected readonly b = signal<Borrador>({ nombre: '', numeroVisible: '', proposito: 'EVENTOS', bienvenida: '', guia: '' });
  protected readonly erroresForm = signal<string[]>([]);
  protected readonly guardando = signal(false);
  private readonly cambiando = signal<string | null>(null);

  ngOnInit(): void {
    void this.cargar();
    void this.cargarMarcas();
  }

  /** Sin marcas encendidas o sin permiso, la pantalla sigue sin el selector: no es un error del número. */
  private async cargarMarcas(): Promise<void> {
    try {
      const [marcas, cuentas] = await Promise.all([this.marcasApi.listar(), this.marcasApi.cuentas()]);
      this.marcas.set(marcas.filter((m) => !m.archivada));
      const mapa: Record<string, { id: string | null; nombre: string | null }> = {};
      for (const c of cuentas.cuentas) {
        if (c.tipo === 'whatsapp') mapa[c.id] = { id: c.marcaId ?? null, nombre: c.marcaNombre ?? null };
      }
      this.marcaPorNumero.set(mapa);
    } catch {
      this.marcas.set([]);
    }
  }

  protected marcaDe(numeroId: string): string | null {
    return this.marcaPorNumero()[numeroId]?.nombre ?? null;
  }

  protected async cargar(): Promise<void> {
    if (!this.numeros().length) this.cargando.set(true);
    this.error.set(null);
    try {
      this.numeros.set(await this.api.listar());
    } catch (e) {
      this.error.set(falloNumero(e, 'No se pudieron cargar los números.').message);
    } finally {
      this.cargando.set(false);
    }
  }

  // ------------------------------------------------------------------ para la vista

  protected estado(n: Numero) {
    return ESTADOS_NUMERO[n.estado] ?? { texto: n.estado, tono: 'neutro' as TonoEtiqueta };
  }
  protected legible(n: Numero): string {
    return numeroLegible(n.numeroVisible);
  }
  protected fecha(instante: string): string {
    return formatoFechaHora(instante);
  }
  protected punto(clave: ClavePunto): string {
    return nombreDelPunto(clave);
  }
  protected resultado(id: string): Comprobacion | null {
    return this.resultados()[id] ?? null;
  }
  protected ocupado(id: string): boolean {
    return this.comprobando() === id || this.cambiando() === id;
  }

  // ------------------------------------------------------------------ conectar

  protected async conectar(): Promise<void> {
    if (this.conectando()) return;
    this.conectando.set(true);
    this.mensaje.set(null);
    this.pendiente.set(null);
    try {
      const config = await this.api.registroIntegrado();
      if (!config.falso && !config.habilitado) {
        this.mensaje.set({
          texto: `Todavía no se puede conectar: falta ${queFalta(config).join(' y ')}. Avisa a quien administra el sistema.`,
          malo: true,
        });
        return;
      }
      const conexion = await this.registro.iniciar(config);
      await this.enviar(conexion, nuevoId());
    } catch (e) {
      this.mensaje.set({
        texto: e instanceof ErrorRegistro ? e.message : falloNumero(e, 'No se pudo iniciar la conexión.').message,
        malo: !(e instanceof ErrorRegistro && e.cancelado),
      });
    } finally {
      this.conectando.set(false);
    }
  }

  protected async reintentar(): Promise<void> {
    const p = this.pendiente();
    if (!p || this.conectando()) return;
    this.conectando.set(true);
    this.mensaje.set(null);
    try {
      await this.enviar(p.conexion, p.clave);
    } finally {
      this.conectando.set(false);
    }
  }

  private async enviar(conexion: Conexion, clave: string): Promise<void> {
    try {
      const n = await this.api.conectar(conexion, clave);
      this.pendiente.set(null);
      await this.cargar();
      this.mensaje.set({
        texto: `Se conectó ${n.nombre || numeroLegible(n.numeroVisible)}. Pulsa «Comprobar conexión» para dejarlo activo.`,
        malo: false,
      });
    } catch (e) {
      const f = falloNumero(e, 'No se pudo conectar el número.');
      // Sin respuesta (red o servidor caído): se puede reintentar sin duplicar. Lo demás exige empezar de nuevo.
      this.pendiente.set(f.status === 0 || f.status >= 500 ? { conexion, clave } : null);
      this.mensaje.set({ texto: f.message, malo: true });
    }
  }

  // ------------------------------------------------------------------ comprobar, pausar

  protected async comprobar(n: Numero): Promise<void> {
    if (this.ocupado(n.id)) return;
    this.comprobando.set(n.id);
    this.mensaje.set(null);
    try {
      const r = await this.api.comprobar(n.id);
      this.resultados.update((m) => ({ ...m, [n.id]: r }));
    } catch (e) {
      this.mensaje.set({ texto: falloNumero(e, 'No se pudo comprobar la conexión.').message, malo: true });
    } finally {
      this.comprobando.set(null);
    }
  }

  protected async cambiarEstado(n: Numero, estado: 'ACTIVO' | 'PAUSADO'): Promise<void> {
    if (this.ocupado(n.id)) return;
    this.cambiando.set(n.id);
    this.mensaje.set(null);
    try {
      await this.api.actualizar(n.id, n.revision, { estado });
      await this.cargar();
      this.mensaje.set({
        texto: estado === 'PAUSADO' ? 'Número pausado: no contesta hasta que lo reanuden.' : 'Número reanudado.',
        malo: false,
      });
    } catch (e) {
      await this.alFallar(e, 'No se pudo cambiar el estado del número.');
    } finally {
      this.cambiando.set(null);
    }
  }

  // ------------------------------------------------------------------ editar

  protected editar(n: Numero): void {
    if (this.editando() === n.id) {
      this.editando.set(null);
      return;
    }
    this.b.set({ ...borradorDe(n), marcaId: this.marcaPorNumero()[n.id]?.id ?? '' });
    this.erroresForm.set([]);
    this.editando.set(n.id);
  }

  protected poner(campo: keyof Borrador, e: Event): void {
    const valor = (e.target as HTMLInputElement).value;
    this.b.update((b) => ({ ...b, [campo]: valor }));
  }

  /** Al cambiar el propósito se ofrece la guía sugerida, pero solo si la guía está vacía o es la sugerida sin tocar. */
  protected cambiarProposito(e: Event): void {
    const nuevo = (e.target as HTMLSelectElement).value as PropositoNumero;
    this.b.update((b) => {
      const libre = !b.guia.trim() || esGuiaSugerida(b.guia);
      return { ...b, proposito: nuevo, guia: libre ? guiaSugerida(nuevo) : b.guia };
    });
  }

  protected async guardar(evento: Event, n: Numero): Promise<void> {
    evento.preventDefault();
    const errores = erroresDeNumero(this.b());
    this.erroresForm.set(errores);
    if (errores.length || this.guardando()) return;
    const cambio = cambiosDe(n, this.b());
    const marcaNueva = this.b().marcaId ?? '';
    const marcaCambia = this.marcas().length > 0 && marcaNueva !== (this.marcaPorNumero()[n.id]?.id ?? '');
    if (!Object.keys(cambio).length && !marcaCambia) {
      this.editando.set(null);
      return;
    }
    this.guardando.set(true);
    this.mensaje.set(null);
    try {
      if (marcaCambia) {
        await this.marcasApi.asignar('whatsapp', n.id, marcaNueva || null);
        await this.cargarMarcas();
      }
      if (Object.keys(cambio).length) await this.api.actualizar(n.id, n.revision, cambio);
      this.editando.set(null);
      await this.cargar();
      this.mensaje.set({ texto: 'Cambios guardados.', malo: false });
    } catch (e) {
      const f = falloNumero(e, 'No se pudo guardar el número.');
      if (f.revisionVieja) this.editando.set(null);
      await this.alFallar(f, 'No se pudo guardar el número.');
    } finally {
      this.guardando.set(false);
    }
  }

  /** Un 409 de revisión recarga la lista (con lo que cambió el otro) y lo dice; los demás solo se muestran. */
  private async alFallar(e: unknown, porDefecto: string): Promise<void> {
    const f: FalloNumero = falloNumero(e, porDefecto);
    if (f.status === 409) await this.cargar();
    this.mensaje.set({ texto: f.message, malo: true });
  }
}
