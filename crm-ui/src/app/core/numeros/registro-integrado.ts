import { Injectable } from '@angular/core';
import { ConfigRegistro, Conexion } from './numeros-api';

/**
 * El «registro integrado» de Meta (Embedded Signup) para conectar un número que ya vive en la app WhatsApp
 * Business del celular (coexistencia). Se carga el SDK de Facebook SOLO cuando alguien pulsa «Conectar número»:
 * nunca va en el paquete de la consola.
 *
 * Meta devuelve dos cosas por caminos distintos y en cualquier orden: el `code` (callback de `FB.login`) y la
 * cuenta/número elegidos (evento `message` `WA_EMBEDDED_SIGNUP`). Hacen falta las dos.
 */

export const URL_SDK_FACEBOOK = 'https://connect.facebook.net/en_US/sdk.js';
export const CODE_FALSO = 'codigo-falso-dev';
export const WABA_FALSA = '100000000000001';

/** Un fallo del registro con la frase lista para mostrar. `cancelado` = la persona cerró la ventana. */
export class ErrorRegistro extends Error {
  constructor(
    mensaje: string,
    readonly cancelado = false,
  ) {
    super(mensaje);
    this.name = 'ErrorRegistro';
  }
}

/** Qué falta para poder abrir la ventana de Meta, en llano; vacío si ya se puede. */
export function queFalta(c: ConfigRegistro): string[] {
  if (c.habilitado) return [];
  const falta: string[] = [];
  if (!c.appId) falta.push('el identificador de la app de Meta (app_id)');
  if (!c.configId) falta.push('la configuración del registro integrado (config_id)');
  if (!falta.length) falta.push('activar el registro integrado en el servidor');
  return falta;
}

interface FacebookSdk {
  init(opciones: Record<string, unknown>): void;
  login(callback: (r: { authResponse?: { code?: string } | null }) => void, opciones: Record<string, unknown>): void;
}
type VentanaFacebook = Window & { FB?: FacebookSdk; fbAsyncInit?: () => void };

const EVENTOS_FIN = new Set(['FINISH', 'FINISH_WHATSAPP_BUSINESS_APP_ONBOARDING']);

function esDeFacebook(origen: string): boolean {
  try {
    return /(^|\.)facebook\.com$/.test(new URL(origen).hostname);
  } catch {
    return false;
  }
}

@Injectable({ providedIn: 'root' })
export class RegistroIntegrado {
  private sdk: Promise<FacebookSdk> | null = null;

  /** Abre la ventana de Meta y devuelve lo que el CRM necesita para conectar el número. */
  async iniciar(config: ConfigRegistro): Promise<Conexion> {
    if (config.falso) return { code: CODE_FALSO, wabaId: WABA_FALSA };
    if (!config.habilitado || !config.appId || !config.configId) {
      throw new ErrorRegistro(`Falta ${queFalta(config).join(' y ')}. Avisa a quien administra el sistema.`);
    }
    const fb = await this.cargarSdk(config.appId, config.graphVersion ?? 'v23.0');
    return this.pedirPermiso(fb, config.configId);
  }

  private cargarSdk(appId: string, version: string): Promise<FacebookSdk> {
    if (this.sdk) return this.sdk;
    const ventana = window as VentanaFacebook;
    const inicializar = (): FacebookSdk => {
      ventana.FB!.init({ appId, autoLogAppEvents: true, xfbml: false, version });
      return ventana.FB!;
    };
    this.sdk = new Promise<FacebookSdk>((ok, mal) => {
      if (ventana.FB) return ok(inicializar());
      ventana.fbAsyncInit = () => ok(inicializar());
      const guion = document.createElement('script');
      guion.src = URL_SDK_FACEBOOK;
      guion.async = true;
      guion.defer = true;
      guion.crossOrigin = 'anonymous';
      guion.onerror = () => {
        guion.remove();
        this.sdk = null;
        mal(new ErrorRegistro('No se pudo abrir la ventana de Meta. Revisa tu internet (o que no la bloquee un antivirus) y vuelve a intentar.'));
      };
      document.head.appendChild(guion);
    });
    return this.sdk;
  }

  private pedirPermiso(fb: FacebookSdk, configId: string): Promise<Conexion> {
    return new Promise<Conexion>((ok, mal) => {
      let code: string | null = null;
      let cuenta: { wabaId: string; phoneNumberId?: string } | null = null;
      let cerrado = false;

      const alMensaje = (e: MessageEvent): void => {
        if (!esDeFacebook(e.origin)) return;
        let datos: unknown = e.data;
        if (typeof datos === 'string') {
          try {
            datos = JSON.parse(datos);
          } catch {
            return;
          }
        }
        const m = datos as { type?: string; event?: string; data?: Record<string, unknown> } | null;
        if (m?.type !== 'WA_EMBEDDED_SIGNUP') return;
        if (m.event && EVENTOS_FIN.has(m.event)) {
          const waba = String(m.data?.['waba_id'] ?? '');
          if (!waba) return fallar(new ErrorRegistro('Meta no dijo qué cuenta de WhatsApp Business se eligió. Vuelve a intentar.'));
          const numero = m.data?.['phone_number_id'];
          cuenta = { wabaId: waba, ...(numero ? { phoneNumberId: String(numero) } : {}) };
          revisar();
        } else if (m.event === 'CANCEL') {
          fallar(new ErrorRegistro('Cerraste la ventana de Meta antes de terminar. No se conectó nada.', true));
        } else if (m.event === 'ERROR' || m.data?.['error_message']) {
          fallar(new ErrorRegistro('Meta no pudo terminar el registro. Vuelve a intentar; si sigue igual, avisa a quien administra el sistema.'));
        }
      };
      const cerrar = () => {
        cerrado = true;
        window.removeEventListener('message', alMensaje);
      };
      const fallar = (e: ErrorRegistro) => {
        if (cerrado) return;
        cerrar();
        mal(e);
      };
      const revisar = () => {
        if (cerrado || !code || !cuenta) return;
        cerrar();
        ok({ code, wabaId: cuenta.wabaId, ...(cuenta.phoneNumberId ? { phoneNumberId: cuenta.phoneNumberId } : {}) });
      };
      window.addEventListener('message', alMensaje);

      fb.login(
        (r) => {
          const permiso = r.authResponse?.code;
          if (!permiso) return fallar(new ErrorRegistro('No se dio el permiso en la ventana de Meta. No se conectó nada.', true));
          code = permiso;
          revisar();
        },
        {
          config_id: configId,
          response_type: 'code',
          override_default_response_type: true,
          extras: { setup: {}, featureType: 'whatsapp_business_app_onboarding', sessionInfoVersion: '3' },
        },
      );
    });
  }
}
