import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import type { Input, ThreadEvent, TurnOptions } from '@openai/codex-sdk';
import { estadoAuth, haySesionChatGPT, modoAuth } from '../src/autenticacion.ts';
import { disenar, errorDeTexto, type ConfigSesion } from '../src/disenar.ts';
import { ErrorCodex, pedirJson, type CrearHiloTexto } from '../src/texto.ts';
import { raizTemporal } from './ayuda.ts';

/** auth.json como lo deja `codex login` con ChatGPT (tokens de mentira). */
const sesionChatGPT = { auth_mode: 'chatgpt', OPENAI_API_KEY: null, tokens: { id_token: 'a.b.c', access_token: 'a.b.c', refresh_token: 'rt', account_id: 'acc' }, last_refresh: '2026-11-07T00:00:00Z' };
const usoFinal: ThreadEvent = { type: 'turn.completed', usage: { input_tokens: 600_000, cached_input_tokens: 500_000, cache_write_input_tokens: 0, output_tokens: 20_000, reasoning_output_tokens: 12_000 } };

const ENTORNO = ['RN_CODEX_HOME', 'LANDINGS_AUTH', 'OPENAI_API_KEY', 'CODEX_API_KEY'] as const;
let antes: Record<string, string | undefined> = {};
let home = '';
beforeEach(() => {
  antes = Object.fromEntries(ENTORNO.map(k => [k, process.env[k]]));
  for (const k of ENTORNO) delete process.env[k];
  home = fs.mkdtempSync(path.join(os.tmpdir(), 'rn-codex-home-'));
  process.env.RN_CODEX_HOME = home;
});
afterEach(() => { for (const k of ENTORNO) { if (antes[k] === undefined) delete process.env[k]; else process.env[k] = antes[k]; } });
const guardarSesion = (contenido: unknown = sesionChatGPT) => fs.writeFileSync(path.join(home, 'auth.json'), typeof contenido === 'string' ? contenido : JSON.stringify(contenido));

describe('modo de autenticación (LANDINGS_AUTH)', () => {
  it('sin LANDINGS_AUTH: chatgpt si hay sesión de ChatGPT en CODEX_HOME/auth.json, si no apikey', () => {
    expect(modoAuth()).toBe('apikey');
    guardarSesion('{roto');
    expect(haySesionChatGPT()).toBe(false);
    expect(modoAuth()).toBe('apikey');
    // Una clave guardada con `codex login --with-api-key` no es una sesión de ChatGPT.
    guardarSesion({ auth_mode: 'apikey', OPENAI_API_KEY: 'sk-x', tokens: null });
    expect(modoAuth()).toBe('apikey');
    guardarSesion();
    expect(haySesionChatGPT()).toBe(true);
    expect(modoAuth()).toBe('chatgpt');
  });

  it('LANDINGS_AUTH manda sobre lo que haya', () => {
    guardarSesion();
    expect(modoAuth('apikey')).toBe('apikey');
    expect(modoAuth(' ChatGPT ', path.join(home, 'otra'))).toBe('chatgpt');
    expect(modoAuth('cualquiera')).toBe('chatgpt');
  });

  it('el estado dice qué falta', () => {
    process.env.LANDINGS_AUTH = 'chatgpt';
    expect(estadoAuth()).toMatchObject({ modo: 'chatgpt', lista: false, mensaje: expect.stringMatching(/^Falta iniciar sesión con ChatGPT en el generador/) });
    guardarSesion();
    expect(estadoAuth()).toEqual({ modo: 'chatgpt', lista: true, mensaje: null });
    process.env.LANDINGS_AUTH = 'apikey';
    expect(estadoAuth().lista).toBe(false);
    process.env.OPENAI_API_KEY = 'sk-prueba';
    expect(estadoAuth()).toEqual({ modo: 'apikey', lista: true, mensaje: null });
  });
});

describe('diseño con la suscripción de ChatGPT', () => {
  it('no le pasa ninguna clave a Codex (CODEX_API_KEY ganaría sobre auth.json) y el costo queda en 0', async () => {
    raizTemporal();
    process.env.RN_CODEX_HOME = home;
    guardarSesion();
    process.env.OPENAI_API_KEY = 'sk-no-debe-llegar';
    process.env.CODEX_API_KEY = 'sk-tampoco';
    let visto: ConfigSesion | undefined;
    const r = await disenar({
      id: 'prueba', prompt: 'x', presupuestoUsd: 0.01,
      crearHilo: c => { visto = c; return { async runStreamed() { return { events: (async function* () { yield usoFinal; })() }; } }; },
    });
    expect(r.ok, r.mensaje).toBe(true);
    expect(visto?.codex.apiKey).toBeUndefined();
    expect(visto?.codex.env?.OPENAI_API_KEY).toBeUndefined();
    expect(visto?.codex.env?.CODEX_API_KEY).toBeUndefined();
    expect(visto?.codex.env?.CODEX_HOME).toBe(home);
    expect(visto?.codex.config).toMatchObject({ cli_auth_credentials_store: 'file' });
    // forced_login_method="chatgpt" haría que Codex borre auth.json si alguna vez le llega una clave.
    expect(visto?.codex.config).not.toHaveProperty('forced_login_method');
    expect(r.tokens.entrada).toBe(100_000);
    expect(r.costo_usd).toBe(0);
    expect(r.denegaciones).toEqual([]);
  });

  it('en modo apikey sí pasa la clave', async () => {
    raizTemporal();
    process.env.RN_CODEX_HOME = home;
    guardarSesion();
    process.env.LANDINGS_AUTH = 'apikey';
    process.env.OPENAI_API_KEY = 'sk-prueba';
    let visto: ConfigSesion | undefined;
    const r = await disenar({ id: 'prueba', prompt: 'x', presupuestoUsd: 3, crearHilo: c => { visto = c; return { async runStreamed() { return { events: (async function* () { yield usoFinal; })() }; } }; } });
    expect(r.ok).toBe(true);
    expect(visto?.codex.apiKey).toBe('sk-prueba');
    expect(r.costo_usd).toBe(0.45);
  });

  it('sin sesión no arranca y lo dice claro', async () => {
    process.env.LANDINGS_AUTH = 'chatgpt';
    process.env.OPENAI_API_KEY = 'sk-no-se-usa';
    const r = await disenar({ id: 'a', prompt: 'x', presupuestoUsd: 3 });
    expect(r.ok).toBe(false);
    expect(r.causa).toBe('clave');
    expect(r.mensaje).toMatch(/^Falta iniciar sesión con ChatGPT en el generador/);
  });

  it('la sesión vencida y el límite de la suscripción se dicen claro', async () => {
    raizTemporal();
    process.env.RN_CODEX_HOME = home;
    const correr = (e: Error) => disenar({ id: 'prueba', prompt: 'x', presupuestoUsd: 3, modo: 'chatgpt', crearHilo: () => ({ async runStreamed() { throw e; } }) });
    const vencida = await correr(new Error('Codex Exec exited with code 1: ERROR: Your access token could not be refreshed. Please log out and sign in again.'));
    expect(vencida.causa).toBe('clave');
    expect(vencida.mensaje).toMatch(/sesión de ChatGPT del generador venció/);
    const limite = await correr(new Error("Codex Exec exited with code 1: ERROR: You've hit your usage limit. Upgrade to Pro"));
    expect(limite.causa).toBe('saturado');
    expect(limite.mensaje).toMatch(/límite de uso de la suscripción de ChatGPT/);
    expect(errorDeTexto('unexpected status 401 Unauthorized', 'm', 'chatgpt')?.mensaje).toMatch(/sesión de ChatGPT/);
    // En modo apikey, un 401 sigue siendo la clave.
    expect(errorDeTexto('unexpected status 401 Unauthorized', 'm', 'apikey')?.mensaje).toMatch(/OPENAI_API_KEY/);
  });
});

describe('respuesta JSON con Codex (cuestionario del panel)', () => {
  const pedido = { instrucciones: 'Arma cuestionarios', entrada: 'Evento: Alquimia', esquema: { type: 'object', properties: {}, required: [], additionalProperties: false } };

  it('corre sin herramientas, sin red, con salida estructurada y sin clave en modo chatgpt', async () => {
    guardarSesion();
    process.env.OPENAI_API_KEY = 'sk-no-debe-llegar';
    const visto: { c?: Parameters<CrearHiloTexto>[0]; input?: Input; op?: TurnOptions } = {};
    const texto = await pedirJson(pedido, { crearHilo: c => { visto.c = c; return { async run(input, op) { visto.input = input; visto.op = op; return { finalResponse: '{"ok":true}' }; } }; } });
    expect(texto).toBe('{"ok":true}');
    expect(visto.input).toBe('Evento: Alquimia');
    expect(visto.op?.outputSchema).toEqual(pedido.esquema);
    expect(visto.c?.codex?.apiKey).toBeUndefined();
    expect(visto.c?.codex?.env?.OPENAI_API_KEY).toBeUndefined();
    expect(visto.c?.codex?.config).toMatchObject({ developer_instructions: 'Arma cuestionarios', cli_auth_credentials_store: 'file' });
    expect(visto.c?.hilo).toMatchObject({ sandboxMode: 'read-only', networkAccessEnabled: false, webSearchMode: 'disabled', approvalPolicy: 'never', model: 'gpt-6.1-sol' });
    // La carpeta de trabajo es temporal y se borra.
    expect(fs.existsSync(visto.c!.hilo.workingDirectory!)).toBe(false);
  });

  it('sin sesión o con la sesión vencida lanza un error claro', async () => {
    process.env.LANDINGS_AUTH = 'chatgpt';
    await expect(pedirJson(pedido)).rejects.toThrow(/^Falta iniciar sesión con ChatGPT en el generador/);
    const fallo = pedirJson(pedido, { modo: 'chatgpt', crearHilo: () => ({ async run() { throw new Error('Codex Exec exited with code 1: Your access token could not be refreshed.'); } }) });
    await expect(fallo).rejects.toBeInstanceOf(ErrorCodex);
    await expect(fallo).rejects.toMatchObject({ causa: 'clave', message: expect.stringMatching(/venció/) });
  });

  it('con imágenes, las manda como local_image junto al texto y puede bajar el esfuerzo', async () => {
    let input: Input | undefined, esfuerzoHilo: unknown;
    await pedirJson({ ...pedido, imagenes: ['/tmp/a.jpg', '/tmp/b.jpg'], esfuerzo: 'low' }, { modo: 'chatgpt', crearHilo: c => { esfuerzoHilo = c.hilo.modelReasoningEffort; return { async run(i) { input = i; return { finalResponse: '{}' }; } }; } });
    expect(input).toEqual([{ type: 'text', text: 'Evento: Alquimia' }, { type: 'local_image', path: '/tmp/a.jpg' }, { type: 'local_image', path: '/tmp/b.jpg' }]);
    expect(esfuerzoHilo).toBe('low');
  });

  it('en modo apikey pasa la clave', async () => {
    process.env.OPENAI_API_KEY = 'sk-prueba';
    let clave: string | undefined;
    await pedirJson(pedido, { crearHilo: c => { clave = c.codex?.apiKey; return { async run() { return { finalResponse: '{}' }; } }; } });
    expect(clave).toBe('sk-prueba');
  });
});
