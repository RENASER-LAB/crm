import { Component, computed, inject, signal } from '@angular/core';
import { AtencionPendiente } from '../../core/conversaciones/atencion-pendiente';
import { AccionAtencion, BandejaApi, IntentoAtencion, falloDe, prepararAtencion } from '../../core/conversaciones/bandeja-api';
import { ConversacionAbierta } from './conversacion-abierta';
import { esDeRed } from '../redes/automatizaciones/conversacion-red';
import { atendidaDesdeCelular, textoDeFallo, ventanaAbierta } from './presentacion';

/** El verbo en curso, para el botón pulsado (R13: el botón cambia al instante). */
const EN_CURSO: Record<AccionAtencion, string> = {
  TOMAR: 'Tomando…',
  DEVOLVER: 'Devolviendo…',
  CERRAR: 'Resolviendo…',
};

/** Lo que quedó hecho, en una frase. */
const HECHO: Record<AccionAtencion, string> = {
  TOMAR: 'La tomaste: ya puedes responderle.',
  DEVOLVER: 'Volvió al bot: él sigue atendiendo.',
  CERRAR: 'Quedó resuelta. Si vuelve a escribir, aparecerá otra vez.',
};

/**
 * «Tomar», «Devolver al bot» y «Resolver» en la cabecera de la conversación abierta (spec 011,
 * research R1 filas 15–18). Portado de la bandeja aparte, ya retirada (`app.ts`,
 * `command`), sin su inicio de sesión: el CRM actúa como «Consola del equipo».
 *
 * - Cada pulsación arma UN intento con la revisión que se veía y su `Idempotency-Key`.
 * - Si la respuesta se pierde (sin red, bot caído), el botón pasa a «Verificar»: reintenta ese
 *   MISMO intento —misma clave, misma revisión—, así que nunca toma ni resuelve dos veces.
 * - Un conflicto (otra persona la tomó, cambió la revisión) recarga la conversación y lo dice; el
 *   borrador de la respuesta no se toca.
 * - «Resolver» no se deshace: pide confirmación aquí mismo, nunca con `confirm()` del navegador.
 *   Tomar y devolver no piden nada.
 */
@Component({
  selector: 'app-atencion',
  template: `
    @if (abierta.conversacion(); as c) {
      <div class="acciones" role="group" aria-label="Atender esta conversación">
        @if (incierta(); as intento) {
          <button type="button" class="primary" (click)="ejecutar(intento.cuerpo.action)" [disabled]="enCurso()">
            {{ enCurso() ? 'Verificando…' : 'Verificar' }}
          </button>
          <span class="nota">No sabemos si se hizo «{{ nombre(intento) }}». «Verificar» lo consulta sin repetirlo.</span>
        } @else if (confirmando()) {
          <span class="pregunta">¿Dar por resuelta? Si vuelve a escribir, aparecerá otra vez.</span>
          <button type="button" class="primary" (click)="ejecutar('CERRAR')" [disabled]="bloqueada()">
            {{ boton('CERRAR', 'Sí, resolver') }}
          </button>
          <button type="button" (click)="confirmando.set(false)" [disabled]="bloqueada()">Cancelar</button>
        } @else {
          @if (puedeTomar()) {
            <button type="button" class="primary" (click)="ejecutar('TOMAR')" [disabled]="bloqueada()">
              {{ boton('TOMAR', 'Tomar') }}
            </button>
          }
          @if (esNuestra() || desdeCelular()) {
            <button type="button" (click)="ejecutar('DEVOLVER')" [disabled]="bloqueada()">
              {{ boton('DEVOLVER', 'Devolver al bot') }}
            </button>
          }
          @if (esNuestra()) {
            <button type="button" (click)="confirmando.set(true)" [disabled]="bloqueada()">Resolver</button>
          }
        }
      </div>
    }
  `,
  styles: `
    :host { display: block; }
    .acciones { display: flex; flex-wrap: wrap; align-items: center; gap: var(--e-2); }
    .acciones button { min-height: 2.5rem; padding: 0 var(--e-4); }
    .nota, .pregunta { font-size: var(--fs-sm); color: var(--texto-sec); }
    .pregunta { color: var(--texto); font-weight: 550; }
  `,
})
export class AtencionConversacion {
  protected readonly abierta = inject(ConversacionAbierta);
  private readonly bandeja = inject(BandejaApi);
  private readonly pendientes = inject(AtencionPendiente);

  /** Se está preguntando «¿Dar por resuelta?». */
  protected readonly confirmando = signal(false);
  protected readonly incierta = this.abierta.tomaIncierta;
  protected readonly enCurso = computed(() => this.abierta.accionEnCurso() !== null);
  /** Hay algo en marcha (aquí o en el cuadro de respuesta): los botones esperan. */
  protected readonly bloqueada = computed(() => this.abierta.enCurso() || this.abierta.envioIncierto() !== null);

  /** Se puede tomar si nadie de fuera la tiene y no es ya nuestra (tomada). */
  protected readonly puedeTomar = computed(() => {
    const c = this.abierta.conversacion();
    if (!c || c.responsable === 'OTRA_PERSONA') return false;
    return c.state !== 'TOMADA';
  });
  /** Es de la consola: se puede devolver al bot o resolver. */
  protected readonly esNuestra = computed(() => {
    const c = this.abierta.conversacion();
    return !!c && c.responsable === 'CONSOLA' && (c.state === 'TOMADA' || c.state === 'PENDIENTE_HUMANO');
  });

  /** «Atendida desde el celular» (spec 025): el bot espera; «Devolver al bot» lo hace contestar de nuevo. */
  protected readonly desdeCelular = computed(() => {
    const c = this.abierta.conversacion();
    return !!c && c.responsable !== 'OTRA_PERSONA' && atendidaDesdeCelular(c, Date.now());
  });

  protected boton(accion: AccionAtencion, texto: string): string {
    return this.abierta.accionEnCurso() === accion ? EN_CURSO[accion] : texto;
  }

  protected nombre(intento: IntentoAtencion): string {
    return { TOMAR: 'Tomar', DEVOLVER: 'Devolver al bot', CERRAR: 'Resolver' }[intento.cuerpo.action];
  }

  /**
   * Tomar, devolver o resolver. Con una acción incierta, solo se puede verificar ESA acción: se manda
   * el mismo intento, aunque la conversación haya cambiado de revisión mientras tanto.
   */
  async ejecutar(accion: AccionAtencion): Promise<void> {
    const c = this.abierta.conversacion();
    if (!c || this.abierta.enCurso() || this.abierta.envioIncierto()) return;
    const previo = this.abierta.tomaIncierta();
    if (previo && previo.cuerpo.action !== accion) return;
    const intento = previo ?? prepararAtencion(c, accion);

    this.abierta.accionEnCurso.set(accion);
    this.abierta.error.set(null);
    this.abierta.aviso.set(null);
    try {
      const estado = await this.bandeja.atencion(intento);
      this.abierta.tomaIncierta.set(null);
      this.confirmando.set(false);
      this.abierta.aplicar(estado);
      this.abierta.aviso.set(
        estado.state === 'PENDIENTE_HUMANO'
          ? 'Hay un mensaje del bot saliendo ahora mismo. En cuanto termine podrás responder.'
          : accion === 'TOMAR' && !ventanaAbierta(estado.window_until, Date.now()) && !esDeRed(c)
            ? 'La tomaste. Pasaron más de 24 horas: escríbele con una plantilla aprobada.'
            : HECHO[accion],
      );
      void this.pendientes.consultar();
      void this.abierta.cargarHilo({ silencioso: true });
    } catch (e) {
      const fallo = falloDe(e);
      this.abierta.tomaIncierta.set(fallo.incierto ? intento : null);
      if (fallo.incierto) {
        this.abierta.error.set(`${fallo.message} No sabemos si se hizo: pulsa «Verificar».`);
      } else {
        this.abierta.error.set(textoDeFallo(fallo));
        this.confirmando.set(false);
        // Conflicto: otra persona la tomó o cambió algo. Se recarga; el borrador se queda.
        if (fallo.status === 409) {
          this.abierta.atencion.set(null);
          await this.abierta.refrescar();
          this.abierta.cambio();
        }
      }
    } finally {
      this.abierta.accionEnCurso.set(null);
    }
  }
}
