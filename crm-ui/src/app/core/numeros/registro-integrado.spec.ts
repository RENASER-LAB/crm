import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { CODE_FALSO, ErrorRegistro, RegistroIntegrado, URL_SDK_FACEBOOK, WABA_FALSA, queFalta } from './registro-integrado';

type Ventana = Window & { FB?: unknown; fbAsyncInit?: () => void };
const ventana = window as Ventana;

const CONFIG = { habilitado: true, appId: '111', configId: '222', graphVersion: 'v23.0' };

function mensaje(origin: string, datos: unknown): void {
  window.dispatchEvent(new MessageEvent('message', { origin, data: typeof datos === 'string' ? datos : JSON.stringify(datos) }));
}
const tick = () => new Promise((r) => setTimeout(r, 0));

describe('RegistroIntegrado · ventana de Meta (spec 025, AC-17)', () => {
  let servicio: RegistroIntegrado;
  let login: ReturnType<typeof vi.fn>;
  let init: ReturnType<typeof vi.fn>;

  beforeEach(() => {
    TestBed.configureTestingModule({});
    servicio = TestBed.inject(RegistroIntegrado);
    login = vi.fn();
    init = vi.fn();
    ventana.FB = { init, login };
  });
  afterEach(() => {
    delete ventana.FB;
    delete ventana.fbAsyncInit;
    document.querySelectorAll(`script[src="${URL_SDK_FACEBOOK}"]`).forEach((s) => s.remove());
  });

  it('en dev no carga el SDK y devuelve un code falso', async () => {
    delete ventana.FB;
    const r = await servicio.iniciar({ habilitado: true, falso: true });
    expect(r).toEqual({ code: CODE_FALSO, wabaId: WABA_FALSA });
    expect(document.querySelector(`script[src="${URL_SDK_FACEBOOK}"]`)).toBeNull();
  });

  it('dice qué falta cuando no está habilitado y no abre nada', async () => {
    expect(queFalta({ habilitado: false })).toEqual([
      'el identificador de la app de Meta (app_id)',
      'la configuración del registro integrado (config_id)',
    ]);
    expect(queFalta({ habilitado: false, appId: '1' })).toEqual(['la configuración del registro integrado (config_id)']);
    expect(queFalta(CONFIG)).toEqual([]);
    await expect(servicio.iniciar({ habilitado: false })).rejects.toThrow(/Falta el identificador/);
    expect(login).not.toHaveBeenCalled();
  });

  it('inicia el SDK con appId y versión, pide el code con la configuración y combina code + mensaje', async () => {
    login.mockImplementation((cb: (r: unknown) => void) => cb({ authResponse: { code: 'code-de-meta' } }));
    const r = servicio.iniciar(CONFIG);
    await tick();
    expect(init).toHaveBeenCalledWith(expect.objectContaining({ appId: '111', version: 'v23.0' }));
    const [, opciones] = login.mock.calls[0];
    expect(opciones).toEqual({
      config_id: '222',
      response_type: 'code',
      override_default_response_type: true,
      extras: { setup: {}, featureType: 'whatsapp_business_app_onboarding', sessionInfoVersion: '3' },
    });
    // Un mensaje de otro origen se ignora.
    mensaje('https://malo.example', { type: 'WA_EMBEDDED_SIGNUP', event: 'FINISH', data: { waba_id: '999' } });
    mensaje('https://www.facebook.com', {
      type: 'WA_EMBEDDED_SIGNUP',
      event: 'FINISH_WHATSAPP_BUSINESS_APP_ONBOARDING',
      data: { waba_id: '555666', phone_number_id: '777888' },
    });
    expect(await r).toEqual({ code: 'code-de-meta', wabaId: '555666', phoneNumberId: '777888' });
  });

  it('acepta el mensaje antes que el code y el evento FINISH sin número', async () => {
    let devolver: (r: unknown) => void = () => undefined;
    login.mockImplementation((cb: (r: unknown) => void) => (devolver = cb));
    const r = servicio.iniciar(CONFIG);
    await tick();
    mensaje('https://web.facebook.com', JSON.stringify({ type: 'WA_EMBEDDED_SIGNUP', event: 'FINISH', data: { waba_id: '12345' } }));
    devolver({ authResponse: { code: 'c-1' } });
    expect(await r).toEqual({ code: 'c-1', wabaId: '12345' });
  });

  it('cancelar o no dar el permiso termina con un mensaje claro y marcado como cancelado', async () => {
    let devolver: (r: unknown) => void = () => undefined;
    login.mockImplementation((cb: (r: unknown) => void) => (devolver = cb));
    const a = servicio.iniciar(CONFIG);
    await tick();
    mensaje('https://www.facebook.com', { type: 'WA_EMBEDDED_SIGNUP', event: 'CANCEL', data: { current_step: 'x' } });
    const fa = await a.catch((e) => e);
    expect(fa).toBeInstanceOf(ErrorRegistro);
    expect(fa.cancelado).toBe(true);
    expect(fa.message).toContain('Cerraste la ventana');

    const b = servicio.iniciar(CONFIG);
    await tick();
    devolver({ authResponse: null });
    const fb = await b.catch((e) => e);
    expect(fb.cancelado).toBe(true);
    expect(fb.message).toContain('No se dio el permiso');
  });

  it('un error de Meta no es una cancelación', async () => {
    login.mockImplementation(() => undefined);
    const r = servicio.iniciar(CONFIG);
    await tick();
    mensaje('https://www.facebook.com', { type: 'WA_EMBEDDED_SIGNUP', event: 'ERROR', data: { error_message: 'raro' } });
    const f = await r.catch((e) => e);
    expect(f.cancelado).toBe(false);
    expect(f.message).toContain('Meta no pudo terminar');
    expect(f.message).not.toContain('raro');
  });

  it('el SDK se inyecta como script solo al pulsar, y si falla la carga lo dice', async () => {
    delete ventana.FB;
    expect(document.querySelector(`script[src="${URL_SDK_FACEBOOK}"]`)).toBeNull();
    const r = servicio.iniciar(CONFIG);
    const guion = document.querySelector<HTMLScriptElement>(`script[src="${URL_SDK_FACEBOOK}"]`);
    expect(guion).not.toBeNull();
    guion!.onerror?.(new Event('error'));
    await expect(r).rejects.toThrow(/No se pudo abrir la ventana de Meta/);
  });
});
