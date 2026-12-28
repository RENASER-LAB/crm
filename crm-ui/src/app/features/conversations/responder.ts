import { CdkMenu, CdkMenuItem, CdkMenuTrigger } from '@angular/cdk/menu';
import { Component, DestroyRef, ElementRef, Injector, ViewContainerRef, afterNextRender, computed, effect, inject, input, inputBinding, outputBinding, signal, untracked, output, viewChild } from '@angular/core';
import { Icono } from '../../shared/icono';
import { Dialogo } from '../../shared/ui/dialogo';
import { esDeRed } from '../redes/automatizaciones/conversacion-red';
import type { OrigenDeArchivos } from './archivos/adjuntos';
import { GrabarVoz } from './archivos/grabar-voz';
import { SubidasDeChat } from './archivos/subidas';
import { CabezaMenu } from './cabeza-menu';
import { Capa, CapaDeDialogo, Capas, conHojas } from './capas';
import { ConversacionAbierta } from './conversacion-abierta';
import { EnvioConversacion } from './envio';
import { ContenidoPlantilla, PlantillaAprobada } from './plantilla-aprobada';
import { MAX_TEXTO_BANDEJA, esPorLaVentana, estadoEntrega, largoTexto, ventanaAbierta } from './presentacion';
import { MAX_LARGO_RAPIDA, RespuestasRapidasStore } from './respuestas-rapidas';
import { ColeccionStickers, recordarSticker } from './stickers/coleccion';
import { CrearSticker } from './stickers/crear-sticker';
import { SelectorStickers, StickerElegido } from './stickers/selector-stickers';
import { DOBLE_CLIC_MS, ignorarElDobleClic } from './toques';

/** Lo que se espera a que el teclado del celular termine de entrar o salir. */
const TECLADO_MS = 400;
/** Lo que se ve es así de más bajo que la pantalla: el teclado está abierto. */
export const ALTO_TECLADO_PX = 120;

type Pestana = 'emojis' | 'stickers';
const CLAVE_PESTANA = 'crm.chats.panel';

function leerPestana(): Pestana {
  try {
    return localStorage.getItem(CLAVE_PESTANA) === 'stickers' ? 'stickers' : 'emojis';
  } catch {
    return 'emojis';
  }
}

function guardarPestana(cual: Pestana): void {
  try {
    localStorage.setItem(CLAVE_PESTANA, cual);
  } catch {
    // Sin almacenamiento se abre en los emojis.
  }
}

/** Desde cuántos caracteres del máximo se enseña el contador. */
const CERCA_DEL_MAXIMO = 200;

/**
 * El cuadro para escribir, al pie del chat (spec 052). Como en WhatsApp: se escribe y se manda; si el chat lo llevaba el bot,
 * pasa al equipo solo (`envio.ts`). Con ratón, Enter manda; en el celular hace una línea nueva. «/» al empezar busca entre las
 * respuestas rápidas.
 *
 * Los emojis los pone `selector-emojis.ts`: un panel encima del cuadro o, en el celular, en el sitio del teclado. En WhatsApp, el mismo panel tiene
 * otra pestaña con los stickers del equipo (`stickers/`, spec 055).
 *
 * Cuando pasan 24 horas desde su último mensaje, el cuadro se bloquea y ofrece las plantillas aprobadas; lo escrito no se pierde. Que
 * falta poco para eso, y quién responde el chat, lo dice la franja de encima (`turno-chat.ts`).
 */
@Component({
  selector: 'app-responder',
  host: { '[class.con-bloqueo]': 'ventanaCerrada()', '[class.con-emojis]': 'emojis()', '(keydown.escape)': 'alEscapar($event)' },
  imports: [CdkMenu, CdkMenuItem, CdkMenuTrigger, Icono, Dialogo, CapaDeDialogo, CabezaMenu, PlantillaAprobada, GrabarVoz, SelectorStickers, CrearSticker],
  template: `
    @if (error(); as e) {
      <p class="nota mala" role="alert">
        <span>{{ e }}</span>
        @if (abierta.envioIncierto()) {
          <button type="button" class="primary verificar" (click)="envio.verificar()" [attr.aria-disabled]="abierta.envioEnCurso() || null">
            {{ abierta.envioEnCurso() ? 'Comprobando…' : 'Comprobar' }}
          </button>
          <button type="button" class="descartar" (click)="envio.descartar()" [disabled]="abierta.envioEnCurso()" title="Quita este aviso. El mensaje no se manda otra vez.">Descartar</button>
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
          <p><b>Pasaron 24 horas desde su último mensaje</b> WhatsApp ya no deja escribirle con normalidad. Mándale una plantilla y, cuando te responda, podrás escribirle otra vez.@if (abierta.borrador().trim()) { Lo que escribiste queda guardado. }</p>
          <button type="button" class="primary" (click)="plantillas.set(true)" [disabled]="abierta.ocupada()">Elegir plantilla</button>
        </div>
      }
    } @else {
      @if (!emojis() && (deRapidas().length || editando() || conBarra())) {
        <div class="rapidas" role="group" aria-label="Respuestas rápidas">
          @if (editando()) {
            <ul class="editor">
              @for (r of rapidas.lista(); track $index) {
                <li>
                  <textarea rows="2" [value]="r" [attr.maxlength]="maxRapida" (change)="rapidas.cambiar($index, valor($event))" aria-label="Texto de la respuesta rápida"></textarea>
                  <button type="button" class="quitar" (click)="quitar($index)">Quitar</button>
                </li>
              }
              <li>
                <textarea #nueva rows="2" [attr.maxlength]="maxRapida" placeholder="Nueva respuesta rápida" aria-label="Nueva respuesta rápida"></textarea>
                <button type="button" (click)="agregar(nueva)">Agregar</button>
              </li>
            </ul>
            @if (antes()) { <p class="sec deshacer" role="status">Listo, se quitó.<button type="button" class="enlace" (click)="deshacer()">Deshacer</button></p> }
            @if (!rapidas.persistida()) { <p class="sec">No se pudo guardar en este navegador: se perderán al cerrar la pestaña.</p> }
            <p class="acciones">
              <button type="button" class="enlace" (click)="restablecer()">Volver a las de siempre</button>
              <button type="button" class="enlace" (click)="listo()">Listo</button>
            </p>
          } @else {
            <p class="sec cabeza"><span>Respuestas rápidas@if (!tactil && !conBarra()) { <span> · también escribiendo «/»</span> }</span>
              @if (!conBarra()) { <button type="button" class="redondo cruz" (click)="cerrarRapidas(true)" aria-label="Cerrar las respuestas rápidas"><app-icono nombre="cerrar" /></button> }
            </p>
            @if (!deRapidas().length) { <p class="ninguna" role="status">Ninguna dice eso. Para mandar el texto tal cual, quita la «/» del inicio.</p> }
            <ul>
              @for (r of deRapidas(); track $index) {
                <li><button type="button" class="rapida" [id]="'rapida-' + $index" [class.primera]="conBarra() && $index === marcada()" (click)="insertar(r)">{{ r }}</button></li>
              }
            </ul>
            <p class="acciones"><button type="button" class="enlace" (click)="editar()">Editar respuestas rápidas</button></p>
          }
        </div>
      }
      <!-- Un cuadro por chat: lo que se teclea en este es de este, aunque en ese mismo instante se esté pasando a otro. -->
      @for (chat of chats(); track chat) {
      @if (grabando()) {
        <app-grabar-voz [chat]="chat" (cerrar)="dejarDeGrabar()" />
      } @else {
      <form class="caja" (submit)="$event.preventDefault(); enviar(chat)">
        <div class="interior">
        <button type="button" class="redondo mas" [class.sin-plantilla]="!conPlantillas()" [disabled]="!!abierta.envioIncierto()" [cdkMenuTriggerFor]="adjuntar" cdkMenuTriggerTransformOriginOn=".menu-chat" title="Agregar" aria-label="Agregar"><app-icono nombre="agregar" /></button>
        <button type="button" class="redondo cara" (click)="alternarEmojis()" [disabled]="!!abierta.envioIncierto()" [attr.aria-expanded]="emojis()" [title]="emojis() && tactil ? 'Teclado' : 'Emojis'" aria-label="Emojis">
          <app-icono [nombre]="emojis() && tactil ? 'teclado' : 'emoji'" />
        </button>
        <button #rayo type="button" class="redondo rapido" [disabled]="!!abierta.envioIncierto()" (click)="alternarMenu()" [attr.aria-expanded]="menuAbierto()" title="Respuestas rápidas" aria-label="Respuestas rápidas">
          <app-icono nombre="rayo" />
        </button>
        <div class="campo">
          <textarea #campo rows="1" [value]="abierta.borrador()" (input)="alEscribir($event, chat)" (focus)="alEnfocar()" (keydown)="alTeclear($event, chat)" [attr.data-chat]="chat"
                    [disabled]="!!abierta.envioIncierto()" [placeholder]="abierta.envioIncierto() ? 'Primero pulsa «Comprobar»' : 'Escribe un mensaje'"
                    [attr.aria-activedescendant]="conBarra() && deRapidas().length ? 'rapida-' + marcada() : null"
                    [attr.enterkeyhint]="tactil ? 'enter' : 'send'" aria-label="Mensaje"></textarea>
          @if (cerca()) { <span class="contador" [class.pasado]="largo() > max" role="status">{{ largo() }}/{{ max }}</span> }
        </div>
        </div>
        <span class="accion">
        @if (conVoz()) {
          <button type="button" class="redondo voz" (click)="grabar()" [disabled]="abierta.incierta()" title="Nota de voz" aria-label="Grabar una nota de voz"><app-icono nombre="microfono" /></button>
        }
        <button type="submit" class="redondo enviar" [disabled]="!puedeEnviar()" title="Enviar" aria-label="Enviar">
          <svg viewBox="0 0 24 24" fill="currentColor" aria-hidden="true"><path d="M4 4.7c0-1 1-1.6 1.9-1.2l14.3 7.2c1 .5 1 2 0 2.5L5.9 20.5c-.9.4-1.9-.2-1.9-1.2l1-5.7 8.3-1.6L5 10.4z" /></svg>
        </button>
        </span>
      </form>
      }
      }
      @if (emojis()) {
        <div class="emojis" role="group" [attr.aria-label]="panel() === 'stickers' ? 'Stickers' : 'Emojis'" (focusin)="alBuscar($event, true)" (focusout)="alBuscar($event, false)">
          <div class="panel" id="panel-chat" [attr.role]="conPestanas() ? 'tabpanel' : null" [attr.aria-labelledby]="conPestanas() ? 'pestana-' + panel() : null">
          @if (panel() === 'stickers') {
            @for (chat of chats(); track chat) { <app-selector-stickers [chat]="chat" [tactil]="tactil" [detenido]="abierta.incierta()" (elegir)="mandarSticker($event)" (crear)="creando.set($event)" /> }
          } @else {
            @switch (selector()) {
              @case ('cargando') { <p class="sec" role="status">Cargando los emojis…</p> }
              @case ('fallo') { <p class="sec" role="alert">No se pudieron cargar los emojis. <button type="button" class="otra-vez" (click)="cargarSelector()">Reintentar</button></p> }
            }
            <ng-container #sitioEmojis />
          }
          </div>
          @if (conPestanas()) {
            <div class="cambio" role="tablist" aria-label="Emojis o stickers" (keydown)="cambiarConFlechas($event)">
              <button type="button" role="tab" id="pestana-emojis" aria-controls="panel-chat" [attr.aria-selected]="panel() === 'emojis'" [tabindex]="panel() === 'emojis' ? 0 : -1" (click)="cambiarPanel('emojis')">Emojis</button>
              <button type="button" role="tab" id="pestana-stickers" aria-controls="panel-chat" [attr.aria-selected]="panel() === 'stickers'" [tabindex]="panel() === 'stickers' ? 0 : -1" (click)="cambiarPanel('stickers')">Stickers</button>
            </div>
          }
        </div>
      }
    }
    @if (plantillas()) {
      <app-dialogo appCapa titulo="Elige una plantilla" [hoja]="true" (cerrar)="plantillas.set(false)">
        <app-plantilla-aprobada [cuenta]="abierta.conversacion()?.cuentaId ?? null" [persona]="persona()" [bloqueado]="abierta.ocupada()"
                                (elegida)="enviarPlantilla($event)" />
      </app-dialogo>
    }
    @if (creando(); as archivo) { <app-crear-sticker [archivo]="archivo" (otra)="creando.set($event)" (cerrar)="creando.set(null)" /> }
    <ng-template #adjuntar>
      <div class="menu-chat" cdkMenu>
        <app-cabeza-menu titulo="Agregar" />
        @if (conPlantillas()) {
          <button type="button" cdkMenuItem (cdkMenuItemTriggered)="pedirArchivos.emit('fotos')"><app-icono class="circulo azul" nombre="imagen" />Fotos y videos</button>
          @if (tactil) { <button type="button" cdkMenuItem (cdkMenuItemTriggered)="pedirArchivos.emit('camara')"><app-icono class="circulo rosa" nombre="camara" />Cámara</button> }
          <button type="button" cdkMenuItem (cdkMenuItemTriggered)="pedirArchivos.emit('documento')"><app-icono class="circulo verde" nombre="documento" />Documento</button>
          <button type="button" cdkMenuItem (cdkMenuItemTriggered)="plantillas.set(true)" [cdkMenuItemDisabled]="abierta.ocupada()"><app-icono class="circulo morado" nombre="plantillas" />Plantilla</button>
        }
        <button type="button" cdkMenuItem (cdkMenuItemTriggered)="alternarMenu()"><app-icono class="circulo" nombre="rayo" />Respuestas rápidas</button>
      </div>
    </ng-template>
  `,
  styles: `
    :host { position: relative; display: grid; grid-template-columns: minmax(0, 1fr); flex: none; gap: var(--e-2); padding: 0.375rem 0.75rem calc(0.625rem + env(safe-area-inset-bottom)); background: var(--chat-campo); }
    .nota { display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-2) var(--e-3); margin: 0; padding: 0.55rem 0.875rem; border-radius: 0.75rem; font-size: var(--fs-sm); line-height: 1.4; }
    .nota.mala { background: var(--mal-fondo); color: var(--mal-texto); font-weight: 550; }
    .nota button, .otra-vez { border-radius: var(--r-full); font-size: var(--fs-sm); }
    .verificar[aria-disabled] { opacity: 0.6; cursor: progress; }
    .descartar, .descartar:hover:not(:disabled) { border-color: currentColor; background: none; color: inherit; }
    .tarjeta { display: flex; flex-wrap: wrap; align-items: center; gap: 0.75rem; margin: 0; padding: 0.875rem 1rem; border-radius: 0.875rem; background: var(--aviso-fondo); color: var(--aviso-texto); font-size: var(--fs-sm); line-height: 1.4; }
    .tarjeta app-icono { width: 1.5rem; height: 1.5rem; }
    .tarjeta p { flex: 1 1 12rem; margin: 0; }
    .tarjeta p b { display: block; font-size: var(--fs-base); }
    .tarjeta button { min-height: 2.875rem; padding: 0 1.25rem; border-radius: var(--r-full); font-weight: 600; }
    .tarjeta.enviada, .tarjeta.cerrada { background: var(--superficie); color: var(--texto); }
    .tarjeta.enviada p { color: var(--texto-sec); }
    .tarjeta.enviada b { color: var(--texto); }
    .primary, .primary:hover:not(:disabled) { background: var(--acento); border-color: var(--acento); color: var(--sobre-acento); }

    /* Una sola píldora con todo dentro. En el celular, el botón de enviar queda fuera. */
    .caja { display: flex; align-items: flex-end; min-height: 3.25rem; padding: 0.25rem 0.375rem; border-radius: 1.625rem; background: var(--chat-escribir); box-shadow: 0 1px 1px rgb(0 0 0 / 0.08); }
    .interior { display: flex; flex: 1; align-items: flex-end; min-width: 0; }
    .redondo { display: grid; place-items: center; flex: none; width: 2.5rem; height: 2.75rem; min-height: 0; padding: 0; border: 0; border-radius: var(--r-full); background: none; color: var(--texto-sec); }
    .redondo app-icono { width: 1.5rem; height: 1.5rem; }
    .cara[aria-expanded='true'],
    .rapido[aria-expanded='true'] { background: var(--acento-suave); color: var(--acento-texto); }
    /* Con las respuestas rápidas a la vista, «+» sin plantillas no diría nada nuevo. */
    .mas.sin-plantilla { display: none; }
    .enviar, .enviar:hover:not(:disabled) { width: 2.5rem; height: 2.5rem; margin: 0.125rem 0 0.125rem 0.375rem; background: var(--acento); color: var(--sobre-acento); transition: transform var(--dur-rapida) var(--ease-out); }
    .enviar svg { width: 1.375rem; height: 1.375rem; margin-left: 2px; }
    /* Sin nada escrito no hay qué mandar: no se ve, pero guarda su sitio para que el texto no salte. */
    .enviar:disabled { visibility: hidden; }
    /* Sin nada escrito, el micrófono está en el sitio de enviar. */
    .accion { display: grid; flex: none; > * { grid-area: 1 / 1; } }
    .voz { width: 2.5rem; height: 2.5rem; margin: 0.125rem 0 0.125rem 0.375rem; transition: transform var(--dur-rapida) var(--ease-out); }
    .voz:active:not(:disabled) { transform: scale(0.97); }
    .campo { position: relative; flex: 1; min-width: 0; display: flex; }
    .campo textarea {
      flex: 1; min-width: 0; min-height: 2.75rem; max-height: clamp(2.75rem, calc(var(--alto-visible, 100dvh) - 14.5rem), 9rem); padding: 0.625rem 0.5rem; border: 0; border-radius: 0.5rem;
      background: none; color: var(--texto); font: inherit; font-size: var(--fs-base); line-height: 1.45; resize: none; field-sizing: content; overflow-y: auto;
    }
    .campo textarea:placeholder-shown { height: 2.75rem; white-space: nowrap; overflow: hidden; text-overflow: ellipsis; }
    .campo textarea:disabled { opacity: 1; cursor: default; }
    .campo textarea::placeholder { color: var(--texto-sec); opacity: 1; }
    /* Como en WhatsApp, quien escribe lo ve por el cursor: un borde estaría siempre puesto. */
    .campo textarea:focus-visible { outline: none; }
    .contador { position: absolute; right: 0.9rem; bottom: 100%; padding: 0 0.4rem; border-radius: var(--r-sm); background: var(--superficie); font-size: var(--fs-xs); color: var(--texto-sec); font-variant-numeric: tabular-nums; }
    .contador.pasado { color: var(--mal-texto); font-weight: 650; }

    /* Encima del cuadro, y crece desde su botón. */
    .emojis { position: absolute; left: 0.75rem; bottom: calc(100% + 0.375rem); z-index: 3; display: flex; flex-direction: column; width: min(23.5rem, calc(100% - 1.5rem)); height: max(7.25rem, min(27.75rem, calc(var(--alto-visible, 100dvh) - 13rem))); overflow: hidden; border-radius: 0.875rem; background: var(--superficie); box-shadow: var(--sombra-2); transform-origin: 3.5rem 100%; transition: opacity 140ms var(--ease-out), transform 140ms var(--ease-out); }
    @starting-style { .emojis { opacity: 0; transform: scale(0.96); } }
    .panel { flex: 1; min-width: 0; min-height: 0; }
    .panel > .sec { padding: 1rem; }
    .cambio { display: flex; flex: none; justify-content: center; gap: 0.25rem; padding: 0.25rem; border-top: 1px solid var(--borde); }
    .cambio button { flex: 0 1 8rem; min-height: 2.25rem; padding: 0 0.75rem; border: 0; border-radius: var(--r-full); background: none; color: var(--texto-sec); font-size: var(--fs-sm); font-weight: 600; }
    .cambio [aria-selected='true'], .cambio [aria-selected='true']:hover:not(:disabled) { background: var(--acento-suave); color: var(--acento-texto); }
    .circulo { box-sizing: border-box; width: 2rem; height: 2rem; margin-left: -0.25rem; padding: 0.375rem; border-radius: 50%; background: #b4470c; color: #fff; }
    .circulo.morado { background: #7a3fc4; }
    .circulo.azul { background: #1f5fbf; }
    .circulo.rosa { background: #b8317f; }
    .circulo.verde { background: #0a7568; }

    /* Con el teclado abierto queda menos alto a la vista: el cuadro donde se escribe no puede salirse. */
    .rapidas { display: grid; gap: var(--e-1); max-height: min(40dvh, max(2.75rem, calc(var(--alto-visible, 100dvh) - 13rem))); overflow-y: auto; padding: 0.625rem 0.375rem; border: 1px solid var(--borde); border-radius: 0.875rem; background: var(--chat-escribir); }
    .rapidas > .sec { padding: 0 0.7rem; }
    .rapidas > .cabeza { display: flex; align-items: center; justify-content: space-between; padding-right: 0; }
    .cruz { min-height: 2.75rem; }
    .cruz app-icono { width: 1.125rem; height: 1.125rem; }
    .deshacer { display: flex; align-items: center; }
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
    /* En una pantalla muy baja (o al 200 %), que lo explicado no se coma los mensajes. */
    @media (max-height: 480px) {
      .bloqueo { flex-wrap: nowrap; padding: 0.375rem 0.75rem; }
      .bloqueo p { display: -webkit-box; -webkit-box-orient: vertical; -webkit-line-clamp: 2; overflow: hidden; }
      .bloqueo.tarjeta button { flex: none; }
      /* Al costado: abajo se comerían los pocos renglones que caben. */
      .emojis { flex-direction: row; }
      .cambio { flex-direction: column; justify-content: flex-start; border-top: 0; border-left: 1px solid var(--borde); }
      .cambio button { flex: 0 0 auto; min-height: 2.75rem; }
    }
    @container chats (max-width: 700px) {
      /* Como en WhatsApp: el cuadro flota sobre el fondo del chat. */
      :host { padding: 0.375rem 0.375rem calc(0.5rem + env(safe-area-inset-bottom)); background: none; }
      .caja { gap: 0.375rem; min-height: 0; padding: 0; border-radius: 0; background: none; box-shadow: none; }
      .interior { padding: 0.125rem 0.25rem; border-radius: 1.5rem; background: var(--chat-escribir); box-shadow: 0 1px 1px rgb(0 0 0 / 0.08); }
      .interior .redondo { width: 2.75rem; }
      .mas { order: 1; }
      .enviar, .enviar:hover:not(:disabled) { width: 3rem; height: 3rem; margin: 0; }
      .enviar:disabled { visibility: visible; background: var(--chat-escribir); color: var(--texto-sec); opacity: 1; box-shadow: 0 1px 1px rgb(0 0 0 / 0.08); }
      .enviar:disabled svg { opacity: 0.6; }
      .voz, .voz:hover:not(:disabled) { width: 3rem; height: 3rem; margin: 0; background: var(--acento); color: var(--sobre-acento); }
      .voz ~ .enviar:disabled { visibility: hidden; }
      /* En el sitio del teclado y de su mismo alto, debajo del cuadro: los mensajes siguen a la vista y nada salta al cambiar. */
      .emojis { position: static; width: auto; height: max(8rem, min(var(--alto-teclado, 19rem), calc(var(--alto-visible, 100dvh) - 17rem))); margin: 0 -0.375rem calc(-0.5rem - env(safe-area-inset-bottom)); padding-bottom: env(safe-area-inset-bottom); border-radius: 0; box-shadow: 0 -1px 0 var(--borde); transition: none; }
      @starting-style { .emojis { opacity: 1; transform: none; } }
      .cambio button { min-height: 2.75rem; }
      /* Con el panel abierto en una pantalla baja, de lo escrito se ve un renglón: si no, el panel se saldría por abajo. */
      @media (max-height: 480px) { :host(.con-emojis) .campo textarea { max-height: 2.75rem; } }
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

  private readonly subidas = inject(SubidasDeChat);
  private readonly stickers = inject(ColeccionStickers);
  private readonly capas = inject(Capas);
  private readonly raiz = inject<ElementRef<HTMLElement>>(ElementRef).nativeElement;
  private readonly inyector = inject(Injector);

  readonly ahora = input(Date.now());
  /** Por qué no se le puede escribir de ningún modo (en una red, la ventana cerrada); nulo si se puede. */
  readonly motivo = input<string | null>(null);
  /** Cómo se llama la persona, para las plantillas. */
  readonly persona = input<string | null>(null);

  /** Se pidió elegir archivos: los enseña `archivos/adjuntos.ts`, encima del chat (spec 053). */
  readonly pedirArchivos = output<OrigenDeArchivos>();

  protected readonly max = MAX_TEXTO_BANDEJA;
  protected readonly maxRapida = MAX_LARGO_RAPIDA;
  /** Pantalla táctil: Enter hace una línea nueva y se manda con el botón, como en WhatsApp. */
  protected readonly tactil = !!globalThis.matchMedia?.('(pointer: coarse)').matches;

  protected readonly menuAbierto = signal(false);
  protected readonly editando = signal(false);
  protected readonly plantillas = signal(false);
  protected readonly emojis = signal(false);
  protected readonly selector = signal<'cargando' | 'listo' | 'fallo'>('cargando');
  /** La pestaña que se usó la última vez en este navegador. Los stickers, como los archivos, son de WhatsApp. */
  private readonly pestana = signal(leerPestana());
  protected readonly panel = computed(() => (this.conPlantillas() ? this.pestana() : 'emojis'));
  /** En el celular, con el teclado abierto para buscar un emoji, no sobra sitio para las pestañas. */
  protected readonly buscando = signal(false);
  /** La foto con la que se está haciendo un sticker. */
  protected readonly creando = signal<File | null>(null);
  private ultimoSticker = { id: '', cuando: -Infinity };
  /** Los emojis pesan: se traen la primera vez que se abren. */
  protected traerSelector = () => import('./selector-emojis');

  private readonly hasta = this.abierta.ventanaHasta;

  protected readonly impedimento = computed(() => {
    const c = this.abierta.conversacion();
    if (!c) return null;
    if (c.responsable === 'OTRA_PERSONA') return 'Lo tiene otra persona, fuera de esta pantalla. Para no escribirle dos veces, aquí no se puede responder.';
    if (this.motivo()) return this.motivo();
    return this.hasta() ? null : 'Esta persona todavía no ha escrito a este número: desde aquí no se le puede escribir.';
  });
  protected readonly ventanaCerrada = computed(() => !ventanaAbierta(this.hasta(), this.ahora()));
  /** Que pasaron las 24 horas ya lo dice la tarjeta de abajo, con lo que se puede hacer. */
  protected readonly error = computed(() => (this.ventanaCerrada() && !this.abierta.envioIncierto() && esPorLaVentana(this.envio.error()) ? null : this.envio.error()));
  /** Con la ventana cerrada, lo último del chat ya es una plantilla que salió: ahora toca esperar a que conteste. */
  protected readonly plantillaEnviada = computed(() => {
    const m = this.abierta.mensajes().at(-1);
    return m?.direction === 'SALIENTE' && m.content['type'] === 'template' && !estadoEntrega(m)?.problema;
  });
  protected readonly conPestanas = computed(() => this.conPlantillas() && !this.buscando());
  /** Las plantillas son de WhatsApp: en Instagram, Facebook y TikTok no existen. */
  protected readonly conPlantillas = computed(() => {
    const c = this.abierta.conversacion();
    return !!c && !esDeRed(c);
  });

  protected readonly largo = computed(() => largoTexto(this.abierta.borrador()));
  protected readonly cerca = computed(() => this.largo() > MAX_TEXTO_BANDEJA - CERCA_DEL_MAXIMO);
  protected readonly puedeEnviar = computed(() => this.largo() > 0 && this.largo() <= MAX_TEXTO_BANDEJA && !this.conBarra() && !this.abierta.incierta());

  /** Las notas de voz, como los archivos, son de WhatsApp. */
  protected readonly conVoz = computed(() => this.conPlantillas() && !this.abierta.borrador().trim());
  protected readonly grabando = signal(false);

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

  /** Cuál de las respuestas de «/» se pondría con Enter. */
  protected readonly marcada = signal(0);
  /** La lista de antes de quitar una o de volver a las de siempre, para deshacerlo. */
  protected readonly antes = signal<readonly string[] | null>(null);
  protected readonly chats = computed(() => {
    const id = this.abierta.conversacion()?.conversation_id;
    return id ? [id] : [];
  });

  private readonly campo = viewChild<ElementRef<HTMLTextAreaElement>>('campo');
  private readonly rayo = viewChild<ElementRef<HTMLButtonElement>>('rayo');
  private readonly sitioEmojis = viewChild('sitioEmojis', { read: ViewContainerRef });
  private readonly nueva = viewChild<ElementRef<HTMLTextAreaElement>>('nueva');
  private capa: Capa | null = null;
  private capaEmojis: Capa | null = null;
  /** Dónde va el próximo emoji en el celular: el cuadro no se enfoca entre uno y otro, porque abriría el teclado. */
  private cursor: number | null = null;
  private chat: string | null = null;
  private enfocado: string | null = null;
  /** Deja de esperar al teclado. */
  private yaNoEsperar: () => void = () => undefined;

  constructor() {
    inject(DestroyRef).onDestroy(() => this.yaNoEsperar());
    effect(() => {
      if (this.sitioEmojis()) untracked(() => void this.cargarSelector());
    });
    // Sin confirmar, el cuadro se apaga y perdería el foco: pasa a «Comprobar» y, al terminar, vuelve al cuadro.
    let incierto = '';
    effect(() => {
      const ahora = this.abierta.envioIncierto() ? this.abierta.conversacion()?.conversation_id ?? '' : '';
      const antes = incierto;
      incierto = ahora;
      if (ahora === antes) return;
      afterNextRender(() => {
        const foco = document.activeElement;
        if (foco !== document.body && !this.raiz.contains(foco)) return;
        if (ahora) this.raiz.querySelector<HTMLElement>('.verificar')?.focus({ preventScroll: true });
        else this.enfocar();
      }, { injector: this.inyector });
    });
    effect(() => {
      const id = this.abierta.conversacion()?.conversation_id ?? null;
      const campo = this.campo()?.nativeElement;
      untracked(() => {
        // El cuadro de antes sigue en la página hasta que se pinta el de este chat.
        if (id !== this.enfocado && campo?.dataset['chat'] === id) {
          this.enfocado = id;
          // Con teclado se escribe directo; en el celular, enfocar abriría el teclado encima del chat.
          if (!this.tactil) campo.focus({ preventScroll: true });
        }
        if (id === this.chat) return;
        this.chat = id;
        this.yaNoEsperar();
        this.ocultarRapidas();
        this.capa = null;
        this.emojis.set(false);
        this.capaEmojis = null;
        this.cursor = null;
        this.plantillas.set(false);
        this.creando.set(null);
        // Al quitarse, apaga el micrófono y no manda nada.
        this.grabando.set(false);
      });
    });
    // Donde flotan sobre los mensajes, un clic fuera los cierra. En el celular se quedan, como el teclado, mientras se leen los mensajes.
    effect((alLimpiar) => {
      if (!this.emojis() || (this.tactil && conHojas())) return;
      const fuera = (e: Event) => this.esFuera(e) && this.cerrarEmojis();
      document.addEventListener('pointerdown', fuera, true);
      alLimpiar(() => document.removeEventListener('pointerdown', fuera, true));
    });
    // Un toque en los mensajes o en la lista las cierra. Mientras se editan no: se perdería lo escrito.
    effect((alLimpiar) => {
      if (!this.menuAbierto() || this.editando()) return;
      const fuera = (e: Event) => this.esFuera(e) && this.cerrarRapidas();
      document.addEventListener('pointerdown', fuera, true);
      alLimpiar(() => document.removeEventListener('pointerdown', fuera, true));
    });
  }

  /** Los menús del propio cuadro se pintan en una capa aparte: también son de aquí. */
  private esFuera(e: Event): boolean {
    const donde = e.target as HTMLElement;
    return !this.raiz.contains(donde) && !donde.closest?.('.cdk-overlay-container');
  }

  protected valor(e: Event): string {
    return (e.target as HTMLTextAreaElement).value;
  }

  protected alEscribir(e: Event, chat: string): void {
    this.marcada.set(0);
    this.cursor = null;
    this.abierta.escribir(this.valor(e), chat);
  }

  /** Con un IME a medio escribir, Enter no envía. */
  protected alTeclear(e: KeyboardEvent, chat: string): void {
    const rapidas = this.conBarra() ? this.deRapidas() : [];
    if (rapidas.length && !e.isComposing && (e.key === 'ArrowDown' || e.key === 'ArrowUp')) {
      e.preventDefault();
      this.marcada.update((i) => (i + (e.key === 'ArrowDown' ? 1 : rapidas.length - 1)) % rapidas.length);
      this.raiz.querySelector(`#rapida-${this.marcada()}`)?.scrollIntoView?.({ block: 'nearest' });
      return;
    }
    if (e.key !== 'Enter' || e.shiftKey || e.isComposing || this.tactil) return;
    e.preventDefault();
    // Enter se quedó apretado: ya mandó lo que había.
    if (e.repeat) return;
    if (rapidas.length) this.insertar(rapidas[this.marcada()] ?? rapidas[0]);
    else void this.enviar(chat);
  }

  protected alEscapar(e: Event): void {
    if (this.plantillas() || this.creando() || (!this.menuAbierto() && !this.conBarra() && !this.emojis())) return;
    e.stopPropagation();
    if (this.emojis()) return this.cerrarEmojis(true);
    if (this.conBarra()) this.abierta.escribir('');
    if (this.menuAbierto()) this.cerrarRapidas(true);
  }

  protected alternarMenu(): void {
    if (this.menuAbierto()) return this.cerrarRapidas();
    if (this.abierta.envioIncierto()) return;
    this.cerrarEmojis();
    this.menuAbierto.set(true);
    // Sin ninguna respuesta guardada, lo útil es agregar la primera.
    this.editando.set(this.rapidas.lista().length === 0);
    this.capa = this.capas.abrir('rapidas', () => this.ocultarRapidas());
  }

  protected grabar(): void {
    this.cerrarRapidas();
    this.cerrarEmojis();
    this.grabando.set(true);
  }

  protected dejarDeGrabar(): void {
    this.grabando.set(false);
    afterNextRender(() => this.enfocar(), { injector: this.inyector });
  }

  protected cerrarRapidas(alRayo = false): void {
    if (!this.menuAbierto()) return;
    // El foco se va con el panel: vuelve a lo que lo abrió, o al cuadro donde el rayo no se ve.
    if (alRayo) {
      const rayo = this.rayo()?.nativeElement;
      if (rayo?.checkVisibility?.() ?? true) rayo?.focus();
      else if (!this.tactil) this.enfocar();
    }
    this.ocultarRapidas();
    this.capas.cerrada(this.capa);
    this.capa = null;
  }

  /** Lo que se estaba escribiendo en el editor se guarda, se cierre como se cierre. */
  private ocultarRapidas(): void {
    this.guardarEditor();
    this.antes.set(null);
    this.menuAbierto.set(false);
    this.editando.set(false);
  }

  private guardarEditor(): void {
    if (!this.editando()) return;
    // Un texto que se estaba cambiando se guarda al dejar su campo.
    if (this.raiz.querySelector('.editor')?.contains(document.activeElement)) (document.activeElement as HTMLElement).blur();
    const nueva = this.nueva()?.nativeElement;
    if (nueva) this.agregar(nueva);
  }

  protected listo(): void {
    this.guardarEditor();
    this.antes.set(null);
    this.editando.set(false);
  }

  protected editar(): void {
    if (!this.menuAbierto()) this.alternarMenu();
    this.editando.set(true);
  }

  protected quitar(indice: number): void {
    this.antes.set(this.rapidas.lista());
    this.rapidas.quitar(indice);
  }

  protected restablecer(): void {
    this.antes.set(this.rapidas.lista());
    this.rapidas.restablecer();
  }

  protected deshacer(): void {
    const antes = this.antes();
    if (antes) this.rapidas.reponer(antes);
    this.antes.set(null);
  }

  protected alternarEmojis(): void {
    const campo = this.campo()?.nativeElement;
    // En el celular el panel se va cuando el teclado ya llegó (`alEnfocar`).
    if (this.emojis()) return this.tactil && document.activeElement !== campo ? campo?.focus({ preventScroll: true }) : this.cerrarEmojis(true);
    this.cerrarRapidas();
    const abrir = () => {
      this.emojis.set(true);
      this.buscando.set(false);
      this.stickers.sinAvisos();
      this.capaEmojis = this.capas.abrir('emojis', () => this.emojis.set(false));
    };
    if (!this.tactil) return abrir();
    // El panel ocupa el sitio del teclado.
    const vista = globalThis.visualViewport;
    const conTeclado = !!vista && window.innerHeight - vista.height > ALTO_TECLADO_PX;
    campo?.blur();
    if (conTeclado) this.conElTeclado(abrir);
    else abrir();
  }

  /** El teclado y el panel se cambian en el mismo instante, cuando cambia el alto a la vista: antes, el cuadro saltaría dos veces. */
  private conElTeclado(hacer: () => void): void {
    this.yaNoEsperar();
    const vista = globalThis.visualViewport;
    if (!vista) return hacer();
    const listo = () => {
      this.yaNoEsperar();
      hacer();
    };
    const t = setTimeout(listo, TECLADO_MS);
    vista.addEventListener('resize', listo);
    this.yaNoEsperar = () => {
      clearTimeout(t);
      vista.removeEventListener('resize', listo);
      this.yaNoEsperar = () => undefined;
    };
  }

  protected async cargarSelector(): Promise<void> {
    const sitio = this.sitioEmojis();
    if (!sitio) return;
    this.selector.set('cargando');
    try {
      const { SelectorEmojis } = await this.traerSelector();
      if (sitio !== this.sitioEmojis() || sitio.length) return;
      sitio.createComponent(SelectorEmojis, {
        bindings: [
          inputBinding('tactil', () => this.tactil),
          outputBinding<string>('elegir', (e) => this.ponerEmoji(e)),
          outputBinding<void>('borrar', () => this.borrarAtras()),
        ],
      });
      this.selector.set('listo');
    } catch {
      if (sitio === this.sitioEmojis()) this.selector.set('fallo');
    }
  }

  /** `alCuadro`: se sigue escribiendo; en el celular vuelve el teclado. */
  cerrarEmojis(alCuadro = false): void {
    if (!this.emojis()) return;
    this.emojis.set(false);
    this.capas.cerrada(this.capaEmojis);
    this.capaEmojis = null;
    if (alCuadro) this.campo()?.nativeElement.focus({ preventScroll: true });
  }

  /** En el celular, tocar el cuadro trae el teclado: los emojis le dejan el sitio. */
  protected alEnfocar(): void {
    const campo = this.campo()?.nativeElement;
    if (campo && this.cursor !== null) campo.setSelectionRange(this.cursor, this.cursor);
    this.cursor = null;
    if (this.tactil && this.emojis()) this.conElTeclado(() => this.cerrarEmojis());
  }

  protected cambiarPanel(cual: Pestana): void {
    this.pestana.set(cual);
    guardarPestana(cual);
  }

  protected cambiarConFlechas(e: KeyboardEvent): void {
    if (e.key !== 'ArrowLeft' && e.key !== 'ArrowRight') return;
    e.preventDefault();
    const otra = [...(e.currentTarget as HTMLElement).querySelectorAll<HTMLElement>('[role=tab]')].find((b) => b !== e.target);
    otra?.focus();
    otra?.click();
  }

  protected alBuscar(e: FocusEvent, entra: boolean): void {
    if (this.tactil && (e.target as HTMLInputElement).type === 'search') this.buscando.set(entra);
  }

  /**
   * Sale al tocarlo, así que un toque doble sin querer no puede mandar dos; varios distintos seguidos salen todos. En la computadora el panel se cierra; en el celular se queda, como en
   * WhatsApp. Lo escrito no se toca.
   */
  protected mandarSticker({ chat, sticker }: StickerElegido): void {
    const cuando = performance.now();
    if (sticker.id === this.ultimoSticker.id && cuando - this.ultimoSticker.cuando < DOBLE_CLIC_MS) return;
    // Por qué no sale lo dice el panel.
    if (this.abierta.incierta() || !this.subidas.mandarSticker(chat, sticker)) return;
    this.ultimoSticker = { id: sticker.id, cuando };
    recordarSticker(sticker.id);
    if (this.tactil) return;
    // El segundo clic no cae en el mensaje que queda debajo.
    ignorarElDobleClic();
    this.cerrarEmojis(true);
  }

  /** El panel sigue abierto: se pueden poner varios seguidos. */
  protected ponerEmoji(emoji: string): void {
    const campo = this.campo()?.nativeElement;
    if (!campo || campo.disabled) return;
    const actual = this.abierta.borrador();
    const inicio = this.cursor ?? campo.selectionStart ?? actual.length;
    const fin = this.cursor ?? campo.selectionEnd ?? actual.length;
    this.colocar(campo, actual, emoji, inicio, fin);
  }

  /** El ⌫ del panel, en el celular: borra lo elegido o lo de antes del cursor; un emoji, entero. */
  protected borrarAtras(): void {
    const campo = this.campo()?.nativeElement;
    if (!campo || campo.disabled) return;
    const actual = this.abierta.borrador();
    let inicio = this.cursor ?? campo.selectionStart ?? actual.length;
    const fin = this.cursor ?? campo.selectionEnd ?? actual.length;
    if (inicio === fin) inicio -= [...new Intl.Segmenter('es').segment(actual.slice(0, fin))].at(-1)?.segment.length ?? 0;
    this.colocar(campo, actual, '', inicio, fin);
  }

  private colocar(campo: HTMLTextAreaElement, actual: string, texto: string, inicio: number, fin: number): void {
    const nuevo = actual.slice(0, inicio) + texto + actual.slice(fin);
    const cursor = inicio + texto.length;
    if (this.tactil && this.emojis()) {
      this.abierta.escribir(nuevo);
      campo.value = nuevo;
      this.cursor = cursor;
      return;
    }
    campo.focus();
    if (campo.value !== actual) campo.value = actual;
    campo.setSelectionRange(inicio, fin);
    // Como si se hubiera tecleado: Ctrl+Z lo quita y no se lleva lo demás.
    if (!document.execCommand?.('insertText', false, texto)) campo.value = nuevo;
    this.abierta.escribir(nuevo);
    campo.setSelectionRange(cursor, cursor);
  }

  /** Pasaron las 24 horas: lo que no salió solo puede ser una plantilla. */
  elegirPlantilla(): void {
    if (this.conPlantillas() && !this.abierta.ocupada()) this.plantillas.set(true);
  }

  /** El cursor, al cuadro. En el celular abriría el teclado encima del chat: ahí no se hace. */
  enfocar(): void {
    if (!this.tactil) this.campo()?.nativeElement.focus({ preventScroll: true });
  }

  /** Pone la respuesta rápida donde está el cursor, sin borrar lo que ya se escribió (salvo el «/…» que la buscó). */
  protected insertar(rapida: string): void {
    if (this.abierta.envioIncierto()) return;
    const campo = this.campo()?.nativeElement;
    const actual = this.abierta.borrador();
    const inicio = this.conBarra() ? 0 : (campo?.selectionStart ?? actual.length);
    const fin = this.conBarra() ? actual.length : (campo?.selectionEnd ?? actual.length);
    this.marcada.set(0);
    this.cerrarRapidas();
    if (campo) this.colocar(campo, actual, rapida, inicio, fin);
    else this.abierta.escribir(actual.slice(0, inicio) + rapida + actual.slice(fin));
  }

  protected agregar(campo: HTMLTextAreaElement): void {
    if (!campo.value.trim()) return;
    this.antes.set(null);
    this.rapidas.agregar(campo.value);
    campo.value = '';
  }

  /** `chat`: de quién es el cuadro que lo pide. Si ya se pasó a otro, no se manda nada. */
  async enviar(chat = this.abierta.conversacion()?.conversation_id): Promise<void> {
    if (!this.puedeEnviar() || chat !== this.abierta.conversacion()?.conversation_id) return;
    const texto = this.abierta.borrador().trim();
    this.abierta.escribir('');
    // Sin esperar a que se pinte: lo siguiente que se teclee ya es otro mensaje.
    const campo = this.campo()?.nativeElement;
    if (campo) campo.value = '';
    this.cerrarRapidas();
    this.cursor = null;
    // En el celular se puede seguir con los emojis sin que salga el teclado.
    if (!this.tactil) this.cerrarEmojis();
    if (!this.emojis()) this.campo()?.nativeElement.focus();
    await this.envio.mandar({ type: 'text', body: texto }, texto);
  }

  protected async enviarPlantilla(p: { contenido: ContenidoPlantilla; texto: string }): Promise<void> {
    // Un ratón que rebota pulsa dos veces: cada plantilla cuesta.
    if (!this.plantillas()) return;
    this.plantillas.set(false);
    await this.envio.mandar(p.contenido, p.texto);
  }
}
