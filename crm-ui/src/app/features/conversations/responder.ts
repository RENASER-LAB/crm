import { CdkMenu, CdkMenuItem, CdkMenuTrigger } from '@angular/cdk/menu';
import { Component, ElementRef, computed, effect, inject, input, signal, untracked, viewChild } from '@angular/core';
import { Icono } from '../../shared/icono';
import { Dialogo } from '../../shared/ui/dialogo';
import { esDeRed } from '../redes/automatizaciones/conversacion-red';
import { CabezaMenu } from './cabeza-menu';
import { CapaDeDialogo } from './capas';
import { ConversacionAbierta } from './conversacion-abierta';
import { EnvioConversacion } from './envio';
import { ContenidoPlantilla, PlantillaAprobada } from './plantilla-aprobada';
import { AVISO_VENTANA_MIN, MAX_TEXTO_BANDEJA, atendidaDesdeCelular, duracionCorta, estadoEntrega, horaDeMensaje, largoTexto, minutosDeVentana } from './presentacion';
import { MAX_LARGO_RAPIDA, RespuestasRapidasStore } from './respuestas-rapidas';

/** Desde cuántos caracteres del máximo se enseña el contador. */
const CERCA_DEL_MAXIMO = 200;

/**
 * El cuadro para escribir, al pie del chat (spec 052). Como en WhatsApp: se escribe y se manda; si el chat lo llevaba el bot,
 * pasa al equipo solo (`envio.ts`). Con ratón, Enter manda; en el celular hace una línea nueva. «/» al empezar busca entre las
 * respuestas rápidas.
 *
 * Desde 2 horas antes avisa que se acaba la ventana de 24 horas. Cuando se cierra, el cuadro se bloquea y ofrece las plantillas
 * aprobadas; lo escrito no se pierde.
 */
@Component({
  selector: 'app-responder',
  imports: [CdkMenu, CdkMenuItem, CdkMenuTrigger, Icono, Dialogo, CapaDeDialogo, CabezaMenu, PlantillaAprobada],
  template: `
    @if (envio.error(); as e) {
      <p class="nota mala" role="alert">
        <span>{{ e }}</span>
        @if (abierta.envioIncierto()) {
          <button type="button" class="primary verificar" (click)="envio.verificar()" [disabled]="abierta.envioEnCurso()">
            {{ abierta.envioEnCurso() ? 'Verificando…' : 'Verificar' }}
          </button>
        }
      </p>
    }
    @if (impedimento(); as m) {
      <div class="tarjeta cerrada" role="note"><app-icono nombre="reloj" /><p>{{ m }}</p></div>
    } @else if (ventanaCerrada()) {
      @if (plantillaEnviada()) {
        <div class="tarjeta enviada" role="status">
          <app-icono nombre="visto" />
          <p><b>Plantilla enviada</b> Cuando {{ persona() || 'la persona' }} responda, se abrirá el chat por 24 horas.</p>
          <button type="button" class="enlace" (click)="plantillas.set(true)" [disabled]="abierta.ocupada()">Enviar otra</button>
        </div>
      } @else {
        <div class="tarjeta bloqueo">
          <app-icono nombre="reloj" />
          <p><b>Pasaron 24 horas desde su último mensaje</b> WhatsApp solo permite enviarle una plantilla. Cuando responda, podrás escribirle otra vez.@if (abierta.borrador().trim()) { Lo que escribiste queda guardado. }</p>
          <button type="button" class="primary" (click)="plantillas.set(true)" [disabled]="abierta.ocupada()">Elegir plantilla</button>
        </div>
      }
    } @else {
      @if (avisoVentana(); as a) {
        <p class="tarjeta aviso" role="status"><app-icono nombre="reloj" /><span>@if (a.quedan) { <b>Quedan {{ a.quedan }}</b> }{{ a.texto }}</span></p>
      }
      @if (deRapidas().length || editando() || conBarra()) {
        <div class="rapidas" role="group" aria-label="Respuestas rápidas">
          @if (editando()) {
            <ul class="editor">
              @for (r of rapidas.lista(); track $index) {
                <li>
                  <textarea rows="2" [value]="r" [attr.maxlength]="maxRapida" (change)="rapidas.cambiar($index, valor($event))" aria-label="Texto de la respuesta rápida"></textarea>
                  <button type="button" class="quitar" (click)="rapidas.quitar($index)">Quitar</button>
                </li>
              }
              <li>
                <textarea #nueva rows="2" [attr.maxlength]="maxRapida" placeholder="Nueva respuesta rápida" aria-label="Nueva respuesta rápida"></textarea>
                <button type="button" (click)="agregar(nueva)">Agregar</button>
              </li>
            </ul>
            @if (!rapidas.persistida()) { <p class="sec">No se pudo guardar en este navegador: se perderán al cerrar la pestaña.</p> }
            <p class="acciones">
              <button type="button" class="enlace" (click)="rapidas.restablecer()">Volver a las de siempre</button>
              <button type="button" class="enlace" (click)="editando.set(false)">Listo</button>
            </p>
          } @else {
            <p class="sec">Respuestas rápidas</p>
            @if (!deRapidas().length) { <p class="ninguna" role="status">Ninguna dice eso. Para mandar el texto tal cual, quita la «/» del inicio.</p> }
            <ul>
              @for (r of deRapidas(); track $index) {
                <li><button type="button" class="rapida" [class.primera]="conBarra() && $first" (click)="insertar(r)">{{ r }}</button></li>
              }
            </ul>
            <p class="acciones"><button type="button" class="enlace" (click)="editar()">Editar respuestas rápidas</button></p>
          }
        </div>
      }
      <form class="caja" (submit)="$event.preventDefault(); enviar()">
        <button type="button" class="redondo mas" [class.sin-plantilla]="!conPlantillas()" [cdkMenuTriggerFor]="adjuntar" title="Agregar" aria-label="Agregar"><app-icono nombre="agregar" /></button>
        <button type="button" class="redondo rapido" (click)="alternarMenu()" [attr.aria-expanded]="menuAbierto()" title="Respuestas rápidas" aria-label="Respuestas rápidas">
          <app-icono nombre="rayo" />
        </button>
        <div class="campo">
          <textarea #campo rows="1" [value]="abierta.borrador()" (input)="abierta.escribir(valor($event))" (keydown)="alTeclear($event)"
                    [disabled]="!!abierta.envioIncierto()" [placeholder]="tactil ? 'Mensaje' : 'Escribe un mensaje o / para respuestas rápidas'"
                    [attr.enterkeyhint]="tactil ? 'enter' : 'send'" aria-label="Mensaje"></textarea>
          @if (cerca()) { <span class="contador" [class.pasado]="largo() > max" role="status">{{ largo() }}/{{ max }}</span> }
        </div>
        <button type="submit" class="redondo enviar" [disabled]="!puedeEnviar()" aria-label="Enviar"><app-icono nombre="enviar" /></button>
      </form>
    }
    @if (plantillas()) {
      <app-dialogo appCapa titulo="Elige una plantilla" [hoja]="true" (cerrar)="plantillas.set(false)">
        <app-plantilla-aprobada [cuenta]="abierta.conversacion()?.cuentaId ?? null" [persona]="persona()" [bloqueado]="abierta.ocupada()"
                                (elegida)="enviarPlantilla($event)" />
      </app-dialogo>
    }
    <ng-template #adjuntar>
      <div class="menu-chat" cdkMenu>
        <app-cabeza-menu titulo="Agregar" />
        @if (conPlantillas()) {
          <button type="button" cdkMenuItem (cdkMenuItemTriggered)="plantillas.set(true)" [cdkMenuItemDisabled]="abierta.ocupada()"><app-icono nombre="plantillas" />Plantilla</button>
        }
        <button type="button" cdkMenuItem (cdkMenuItemTriggered)="alternarMenu()"><app-icono nombre="rayo" />Respuestas rápidas</button>
      </div>
    </ng-template>
  `,
  styles: `
    :host { position: relative; display: grid; grid-template-columns: minmax(0, 1fr); gap: var(--e-2); padding: 0.625rem 0.875rem calc(0.875rem + env(safe-area-inset-bottom)); background: var(--superficie); border-top: 1px solid var(--borde); }
    .nota { display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-2) var(--e-3); margin: 0; padding: 0.55rem 0.875rem; border-radius: 0.75rem; font-size: var(--fs-sm); line-height: 1.4; }
    .nota.mala { background: var(--mal-fondo); color: var(--mal-texto); font-weight: 550; }
    .tarjeta { display: flex; flex-wrap: wrap; align-items: center; gap: 0.75rem; margin: 0; padding: 0.875rem 1rem; border-radius: 0.875rem; background: var(--aviso-fondo); color: var(--aviso-texto); font-size: var(--fs-sm); line-height: 1.4; }
    .tarjeta app-icono { width: 1.5rem; height: 1.5rem; }
    .tarjeta p { flex: 1 1 12rem; margin: 0; }
    .tarjeta p b { display: block; font-size: var(--fs-base); }
    .tarjeta button { min-height: 2.875rem; padding: 0 1.25rem; border-radius: var(--r-full); font-weight: 600; }
    .tarjeta.enviada { background: var(--chat-campo); color: var(--texto); }
    .tarjeta.enviada p { color: var(--texto-sec); }
    .tarjeta.enviada b { color: var(--texto); }
    .tarjeta.aviso { flex-wrap: nowrap; gap: 0.625rem; padding: 0.56rem 0.875rem; border-radius: 0.75rem; }
    .tarjeta.aviso app-icono { width: 1.25rem; height: 1.25rem; }
    .primary, .primary:hover:not(:disabled) { background: var(--acento); border-color: var(--acento); color: var(--sobre-acento); }

    .caja { display: flex; align-items: flex-end; gap: 0.25rem; }
    .redondo { display: grid; place-items: center; flex: none; width: 2.75rem; height: 3rem; padding: 0; border: 0; border-radius: var(--r-full); background: none; color: var(--texto-sec); }
    .redondo app-icono { width: 1.375rem; height: 1.375rem; }
    .mas app-icono { width: 1.5625rem; height: 1.5625rem; }
    .rapido[aria-expanded='true'] { background: var(--acento-suave); color: var(--acento-texto); }
    /* Con las respuestas rápidas a la vista, «+» sin plantillas no diría nada nuevo. */
    .mas.sin-plantilla { display: none; }
    .enviar, .enviar:hover:not(:disabled) { width: 3rem; margin-left: 0.375rem; background: var(--acento); color: var(--sobre-acento); }
    .campo { position: relative; flex: 1; min-width: 0; display: flex; }
    .campo textarea {
      flex: 1; min-width: 0; min-height: 3rem; max-height: 9rem; padding: 0.72rem 1.125rem; border: 1px solid transparent; border-radius: 1.5rem;
      background: var(--chat-campo); color: var(--texto); font: inherit; font-size: var(--fs-base); line-height: 1.45; resize: none; field-sizing: content; overflow-y: auto;
    }
    /* Vacío, siempre de una línea: la ayuda larga no lo hace crecer. */
    .campo textarea:placeholder-shown { height: 3rem; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
    .campo textarea::placeholder { color: var(--texto-sec); opacity: 1; }
    /* Como en WhatsApp, quien escribe lo ve por el cursor: un borde estaría siempre puesto. */
    .campo textarea:focus-visible { outline: none; }
    .contador { position: absolute; right: 0.9rem; bottom: 100%; padding: 0 0.4rem; border-radius: var(--r-sm); background: var(--superficie); font-size: var(--fs-xs); color: var(--texto-sec); font-variant-numeric: tabular-nums; }
    .contador.pasado { color: var(--mal-texto); font-weight: 650; }

    .rapidas { display: grid; gap: var(--e-1); max-height: 40dvh; overflow-y: auto; padding: 0.625rem 0.375rem; border-radius: 0.875rem; background: var(--chat-campo); }
    .rapidas > .sec { padding: 0 0.7rem; }
    .rapidas .ninguna { margin: 0; padding: 0.4rem 0.7rem; font-size: var(--fs-sm); }
    .rapidas ul { display: grid; gap: 2px; margin: 0; padding: 0; list-style: none; }
    .rapida { width: 100%; min-height: 2.75rem; padding: 0.4rem 0.7rem; border: 0; background: none; text-align: left; font-size: var(--fs-base); font-weight: 400; }
    .rapida.primera { background: var(--acento-suave); }
    .editor li { display: flex; align-items: flex-start; gap: var(--e-2); padding: 2px 0; }
    .editor textarea { flex: 1; min-width: 0; padding: 0.4rem 0.6rem; border: 1px solid var(--borde-fuerte); border-radius: var(--r-sm); background: var(--superficie); color: inherit; font: inherit; font-size: var(--fs-base); resize: vertical; }
    .quitar { color: var(--peligro); }
    .acciones { display: flex; justify-content: space-between; gap: var(--e-2); margin: 0; }
    .enlace { padding: 0 0.7rem; border: 0; background: none; color: var(--acento-texto); font-size: var(--fs-sm); }
    .sec { margin: 0; font-size: var(--fs-xs); color: var(--texto-sec); }
    @container chats (max-width: 700px) {
      :host { padding: 0.625rem 0.5rem calc(0.875rem + env(safe-area-inset-bottom)); }
      .caja { gap: 2px; }
      .rapido { display: none; }
      .mas.sin-plantilla { display: grid; }
      .bloqueo button { flex: 1 1 100%; }
    }
  `,
})
export class Responder {
  protected readonly abierta = inject(ConversacionAbierta);
  protected readonly envio = inject(EnvioConversacion);
  protected readonly rapidas = inject(RespuestasRapidasStore);

  readonly ahora = input(Date.now());
  /** Por qué no se le puede escribir de ningún modo (en una red, la ventana cerrada); nulo si se puede. */
  readonly motivo = input<string | null>(null);
  /** Cómo se llama la persona, para las plantillas. */
  readonly persona = input<string | null>(null);

  protected readonly max = MAX_TEXTO_BANDEJA;
  protected readonly maxRapida = MAX_LARGO_RAPIDA;
  /** Pantalla táctil: Enter hace una línea nueva y se manda con el botón, como en WhatsApp. */
  protected readonly tactil = !!globalThis.matchMedia?.('(pointer: coarse)').matches;

  protected readonly menuAbierto = signal(false);
  protected readonly editando = signal(false);
  protected readonly plantillas = signal(false);

  private readonly hasta = computed(() => this.abierta.atencion()?.window_until ?? this.abierta.conversacion()?.window_until);
  private readonly quedan = computed(() => minutosDeVentana(this.hasta(), this.ahora()));

  protected readonly impedimento = computed(() => {
    const c = this.abierta.conversacion();
    if (!c) return null;
    if (c.responsable === 'OTRA_PERSONA') return 'Lo tiene otra persona, fuera de esta consola. Para no escribirle dos veces, aquí no se puede responder.';
    if (this.motivo()) return this.motivo();
    return this.hasta() ? null : 'Esta persona todavía no ha escrito a este número: desde aquí no se le puede escribir.';
  });
  protected readonly ventanaCerrada = computed(() => this.quedan() === null);
  protected readonly avisoVentana = computed(() => {
    const c = this.abierta.conversacion();
    const m = this.quedan();
    if (c && atendidaDesdeCelular(c, this.ahora())) {
      return { quedan: null, texto: `Lo atienden desde el celular: el bot no contesta hasta las ${horaDeMensaje(c.celular_hasta)}. Pulsa «Bot» para que conteste antes.` };
    }
    return m !== null && m <= AVISO_VENTANA_MIN ? { quedan: duracionCorta(m), texto: ' para escribir con normalidad.' } : null;
  });
  /** Con la ventana cerrada, lo último del chat ya es una plantilla que salió: ahora toca esperar a que conteste. */
  protected readonly plantillaEnviada = computed(() => {
    const m = this.abierta.mensajes().at(-1);
    return m?.direction === 'SALIENTE' && m.content['type'] === 'template' && !estadoEntrega(m)?.problema;
  });
  /** Las plantillas son de WhatsApp: en Instagram, Facebook y TikTok no existen. */
  protected readonly conPlantillas = computed(() => {
    const c = this.abierta.conversacion();
    return !!c && !esDeRed(c);
  });

  protected readonly largo = computed(() => largoTexto(this.abierta.borrador()));
  protected readonly cerca = computed(() => this.largo() > MAX_TEXTO_BANDEJA - CERCA_DEL_MAXIMO);
  protected readonly puedeEnviar = computed(() => this.largo() > 0 && this.largo() <= MAX_TEXTO_BANDEJA && !this.conBarra() && !this.abierta.incierta());

  /** «/hor» al empezar: busca entre las respuestas rápidas. */
  protected readonly conBarra = computed(() => this.abierta.borrador().startsWith('/') && !this.abierta.borrador().includes('\n'));
  protected readonly deRapidas = computed(() => {
    const todas = this.rapidas.lista();
    if (this.conBarra()) {
      const busca = this.abierta.borrador().slice(1).trim().toLocaleLowerCase('es-PE');
      return todas.filter((r) => r.toLocaleLowerCase('es-PE').includes(busca));
    }
    return this.menuAbierto() ? todas : [];
  });

  private readonly campo = viewChild<ElementRef<HTMLTextAreaElement>>('campo');
  private chat: string | null = null;
  private enfocado: string | null = null;

  constructor() {
    effect(() => {
      const id = this.abierta.conversacion()?.conversation_id ?? null;
      const campo = this.campo()?.nativeElement;
      untracked(() => {
        if (id !== this.enfocado && campo) {
          this.enfocado = id;
          // Con teclado se escribe directo; en el celular, enfocar abriría el teclado encima del chat.
          if (!this.tactil) campo.focus({ preventScroll: true });
        }
        if (id === this.chat) return;
        this.chat = id;
        this.menuAbierto.set(false);
        this.editando.set(false);
        this.plantillas.set(false);
      });
    });
  }

  protected valor(e: Event): string {
    return (e.target as HTMLTextAreaElement).value;
  }

  /** Con un IME a medio escribir, Enter no envía. */
  protected alTeclear(e: KeyboardEvent): void {
    if (e.key === 'Escape' && (this.menuAbierto() || this.conBarra())) {
      e.stopPropagation();
      this.menuAbierto.set(false);
      if (this.conBarra()) this.abierta.escribir('');
      return;
    }
    if (e.key !== 'Enter' || e.shiftKey || e.isComposing || this.tactil) return;
    e.preventDefault();
    if (this.conBarra() && this.deRapidas().length) this.insertar(this.deRapidas()[0]);
    else void this.enviar();
  }

  protected alternarMenu(): void {
    // Sin ninguna respuesta guardada, lo útil es agregar la primera.
    const abrir = !this.menuAbierto();
    this.menuAbierto.set(abrir);
    this.editando.set(abrir && this.rapidas.lista().length === 0);
  }

  protected editar(): void {
    this.menuAbierto.set(true);
    this.editando.set(true);
  }

  /** Pone la respuesta rápida donde está el cursor, sin borrar lo que ya se escribió (salvo el «/…» que la buscó). */
  protected insertar(rapida: string): void {
    const campo = this.campo()?.nativeElement;
    const actual = this.conBarra() ? '' : this.abierta.borrador();
    const inicio = actual ? (campo?.selectionStart ?? actual.length) : 0;
    const fin = actual ? (campo?.selectionEnd ?? actual.length) : 0;
    const nuevo = actual.slice(0, inicio) + rapida + actual.slice(fin);
    this.abierta.escribir(nuevo);
    this.menuAbierto.set(false);
    if (campo) {
      campo.value = nuevo;
      campo.focus();
      campo.setSelectionRange(inicio + rapida.length, inicio + rapida.length);
    }
  }

  protected agregar(campo: HTMLTextAreaElement): void {
    if (!campo.value.trim()) return;
    this.rapidas.agregar(campo.value);
    campo.value = '';
  }

  async enviar(): Promise<void> {
    if (!this.puedeEnviar()) return;
    const texto = this.abierta.borrador().trim();
    this.abierta.escribir('');
    this.menuAbierto.set(false);
    if (this.campo()) this.campo()!.nativeElement.focus();
    await this.envio.mandar({ type: 'text', body: texto }, texto);
  }

  protected async enviarPlantilla(p: { contenido: ContenidoPlantilla; texto: string }): Promise<void> {
    this.plantillas.set(false);
    await this.envio.mandar(p.contenido, p.texto);
  }
}
