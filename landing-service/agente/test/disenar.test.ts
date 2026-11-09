import fs from 'node:fs';
import path from 'node:path';
import { describe, expect, it } from 'vitest';
import type { ThreadEvent, TurnOptions } from '@openai/codex-sdk';
import { disenar, errorDeTexto, esfuerzo, lineaUtil, kitParaAgente, maxPasos, modelo, opcionesSesion, promptSistema, sandbox, type ConfigSesion, type CrearHilo } from '../src/disenar.ts';
import { raizTemporal } from './ayuda.ts';

/** Un hilo de Codex falso: devuelve estos eventos (o lanza este error) y guarda lo que recibió. */
function hiloFalso(eventos: (ThreadEvent | Error | ((s: AbortSignal) => void))[], visto: { config?: ConfigSesion; prompt?: string; signal?: AbortSignal } = {}): CrearHilo {
  return c => {
    visto.config = c;
    return {
      async runStreamed(prompt: string, op?: TurnOptions) {
        visto.prompt = prompt; visto.signal = op?.signal;
        return { events: (async function* () {
          for (const e of eventos) {
            if (op?.signal?.aborted) throw new Error('The operation was aborted');
            if (e instanceof Error) throw e;
            if (typeof e === 'function') { e(op!.signal!); continue; }
            yield e;
          }
        })() };
      },
    };
  };
}
const comando = (command: string, id = 'c'): ThreadEvent => ({ type: 'item.completed', item: { id, type: 'command_execution', command, aggregated_output: '', exit_code: 0, status: 'completed' } });
const usoFinal: ThreadEvent = { type: 'turn.completed', usage: { input_tokens: 600_000, cached_input_tokens: 500_000, cache_write_input_tokens: 0, output_tokens: 20_000, reasoning_output_tokens: 12_000 } };

describe('sesión de diseño con Codex (sin modelo)', () => {
  it('modelo, esfuerzo, pasos y sandbox salen del entorno, con valores por defecto', () => {
    expect(modelo(undefined)).toBe('gpt-6.1-sol');
    expect(modelo('  ')).toBe('gpt-6.1-sol');
    expect(modelo('gpt-6-luna')).toBe('gpt-6-luna');
    expect(esfuerzo(undefined)).toBe('medium');
    expect(esfuerzo('alto')).toBe('medium');
    expect(esfuerzo('ultra')).toBe('medium');
    expect(esfuerzo('high')).toBe('high');
    expect(maxPasos(undefined)).toBe(120);
    expect(maxPasos('60')).toBe(60);
    expect(maxPasos('5')).toBe(120);
    expect(sandbox(undefined)).toBe('workspace-write');
    expect(sandbox('danger-full-access')).toBe('danger-full-access');
    expect(sandbox('otro')).toBe('workspace-write');
  });

  it('el prompt de sistema trae el KIT y la marca ya leídos, sin lo que el agente no usa', () => {
    const antes = process.env.RN_RAIZ;
    delete process.env.RN_RAIZ;
    try {
      const s = promptSistema();
      expect(s).toContain('# Contrato del kit (contratos/KIT.md, ya leído');
      expect(s).toContain('Uso en una página del evento');
      expect(s).toContain('# Producto (marca/PRODUCT.md');
      expect(s).toContain('RENASER vende VERDAD');
      expect(s).not.toContain('## Quién toca qué');
      // Va como un argumento de la línea de comandos de Codex: tiene que caber (límite de Linux, 128 KB).
      expect(Buffer.byteLength(s)).toBeLessThan(120_000);
    } finally { if (antes !== undefined) process.env.RN_RAIZ = antes; }
    expect(kitParaAgente('# Kit\n\n## Rutas\nA\n## Quién toca qué\nB\n## Seguimiento\nC')).toBe('# Kit\n\n## Rutas\nA\n## Seguimiento\nC');
  });

  it('configura Codex según la spec, sin pasarle secretos', () => {
    process.env.CRM_CLAVE = 'no-debe-pasar';
    process.env.OPENAI_API_KEY = 'sk-no-debe-pasar-por-env';
    try {
      const c = opcionesSesion('alquimia-nov', { apiKey: 'sk-prueba', contadorRevisiones: '/tmp/x' });
      expect(c.hilo).toMatchObject({ model: 'gpt-6.1-sol', modelReasoningEffort: esfuerzo(), skipGitRepoCheck: true, approvalPolicy: 'never', webSearchMode: 'disabled', networkAccessEnabled: true, sandboxMode: 'workspace-write' });
      expect(c.hilo.workingDirectory).toMatch(/sitio$/);
      expect(c.hilo.additionalDirectories).toEqual([expect.stringMatching(/trabajo\/alquimia-nov$/), expect.stringMatching(/salida$/)]);
      expect(c.codex.apiKey).toBe('sk-prueba');
      expect(c.codex.env?.CRM_CLAVE).toBeUndefined();
      expect(c.codex.env?.OPENAI_API_KEY).toBeUndefined();
      expect(c.codex.env?.IMPECCABLE_CONTEXT_DIR).toMatch(/marca$/);
      expect(c.codex.env?.RN_REVISIONES_ARCHIVO).toBe('/tmp/x');
      expect(c.codex.env?.RN_MAX_REVISIONES).toBe('4');
      expect(c.codex.config).toMatchObject({ project_doc_max_bytes: 0, features: { multi_agent: false, image_generation: false } });
      expect(String(c.codex.config?.developer_instructions)).toContain('Diseñador de las páginas de eventos');
    } finally { delete process.env.CRM_CLAVE; delete process.env.OPENAI_API_KEY; }
  });

  it('sin clave de OpenAI no arranca y lo dice claro', async () => {
    const antes = process.env.OPENAI_API_KEY;
    delete process.env.OPENAI_API_KEY;
    try {
      const r = await disenar({ id: 'a', prompt: 'x', presupuestoUsd: 3 });
      expect(r.ok).toBe(false);
      expect(r.causa).toBe('clave');
      expect(r.mensaje).toMatch(/OPENAI_API_KEY/);
    } finally { if (antes !== undefined) process.env.OPENAI_API_KEY = antes; }
  });

  it('termina bien: tokens, costo estimado, pasos, revisiones, escrituras y la skill', async () => {
    const raiz = raizTemporal();
    const evento = path.join(raiz, 'sitio/src/eventos/prueba');
    const progreso: string[] = [];
    const visto: { config?: ConfigSesion; prompt?: string } = {};
    const r = await disenar({
      id: 'prueba', prompt: 'Diseña', presupuestoUsd: 3, apiKey: 'sk-prueba', alProgreso: t => progreso.push(t),
      crearHilo: hiloFalso([
        { type: 'thread.started', thread_id: 'hilo-1' },
        { type: 'turn.started' },
        { type: 'item.started', item: { id: 'f', type: 'file_change', changes: [{ path: `${evento}/tema.css`, kind: 'add' }], status: 'completed' } },
        () => fs.writeFileSync(path.join(evento, 'tema.css'), ':root{--rn-acento:#f0f}'),
        { type: 'item.completed', item: { id: 'f', type: 'file_change', changes: [{ path: `${evento}/tema.css`, kind: 'add' }], status: 'completed' } },
        { type: 'item.started', item: { id: 'c', type: 'command_execution', command: "/bin/bash -lc 'npm run revisar -- prueba'", aggregated_output: '', status: 'in_progress' } },
        // La revisión cuenta sus rondas en el archivo que le pasa la sesión (revisar/cli.ts).
        () => fs.writeFileSync(path.join(raiz, 'trabajo/prueba/revisiones-sesion.txt'), '1'),
        comando('npm run revisar -- prueba'),
        { type: 'item.completed', item: { id: 'm', type: 'agent_message', text: 'Diseño azul eléctrico.' } },
        usoFinal,
      ], visto),
    });
    expect(r.ok, r.mensaje).toBe(true);
    expect(visto.prompt).toBe('Diseña');
    expect(visto.config?.hilo.workingDirectory).toBe(path.join(raiz, 'sitio'));
    expect(r.hilo).toBe('hilo-1');
    expect(r.turnos).toBe(2);
    expect(r.revisiones).toBe(1);
    expect(r.escrituras).toBe(1);
    expect(r.resumen).toContain('azul');
    expect(r.tokens).toEqual({ entrada: 100_000, salida: 20_000, cache_lectura: 500_000, cache_escritura: 0 });
    expect(r.costo_usd).toBe(0.45);
    expect(r.denegaciones).toEqual([]);
    expect(progreso).toEqual(expect.arrayContaining(['Escribiendo tema.css', 'Revisando que todo funcione']));
    // La skill se copia a CODEX_HOME/skills, donde Codex la busca.
    expect(r.skillCargada).toBe(fs.existsSync(path.join(raiz, '.claude/skills/impeccable/SKILL.md')));
  });

  it('deshace lo que el agente no podía tocar', async () => {
    const raiz = raizTemporal();
    const evento = path.join(raiz, 'sitio/src/eventos/prueba');
    // Un archivo del sitio fuera de la carpeta del evento (como el kit).
    const archivoKit = path.join(raiz, 'sitio/exportar.mjs');
    const original = fs.readFileSync(archivoKit, 'utf8');
    const datos = path.join(evento, 'evento.json');
    const datosAntes = fs.readFileSync(datos, 'utf8');
    const r = await disenar({
      id: 'prueba', prompt: 'x', presupuestoUsd: 3, apiKey: 'sk-prueba',
      crearHilo: hiloFalso([
        () => {
          fs.writeFileSync(archivoKit, 'roto');
          fs.writeFileSync(datos, '{}');
          fs.writeFileSync(path.join(raiz, 'sitio/src/intruso.astro'), 'x');
          fs.writeFileSync(path.join(evento, 'nuevo.astro'), '<p>ok</p>');
        },
        usoFinal,
      ]),
    });
    expect(r.ok).toBe(true);
    expect(fs.readFileSync(archivoKit, 'utf8')).toBe(original);
    expect(fs.readFileSync(datos, 'utf8')).toBe(datosAntes);
    expect(fs.existsSync(path.join(raiz, 'sitio/src/intruso.astro'))).toBe(false);
    expect(fs.existsSync(path.join(evento, 'nuevo.astro'))).toBe(true);
    expect(r.escrituras).toBe(1);
    expect(r.denegaciones).toHaveLength(3);
    expect(r.denegaciones.join(' ')).toMatch(/evento\.json/);
  });

  it('corta al llegar al tope de pasos', async () => {
    raizTemporal();
    process.env.MAX_PASOS = '20';
    try {
      const eventos = Array.from({ length: 30 }, (_, i) => comando(`cat archivo-${i}`, `c${i}`));
      const r = await disenar({ id: 'prueba', prompt: 'x', presupuestoUsd: 3, apiKey: 'sk', crearHilo: hiloFalso(eventos) });
      expect(r.ok).toBe(false);
      expect(r.causa).toBe('tope');
      expect(r.turnos).toBe(20);
      expect(r.mensaje).toMatch(/tope de 20 pasos/);
    } finally { delete process.env.MAX_PASOS; }
  });

  it('explica los errores de OpenAI en palabras simples', async () => {
    raizTemporal();
    const correr = (ev: ThreadEvent | Error) => disenar({ id: 'prueba', prompt: 'x', presupuestoUsd: 3, apiKey: 'sk', crearHilo: hiloFalso([ev]) });
    const sinSaldo = await correr({ type: 'turn.failed', error: { message: 'You exceeded your current quota, please check your plan and billing details.' } });
    expect(sinSaldo.causa).toBe('sin_saldo');
    expect(sinSaldo.mensaje).toMatch(/^Sin saldo en OpenAI/);
    expect(sinSaldo.mensaje).toMatch(/Intentar de nuevo/);
    const clave = await correr(new Error('Codex Exec exited with code 1: unexpected status 401 Unauthorized: Incorrect API key provided'));
    expect(clave.causa).toBe('clave');
    expect(clave.mensaje).toMatch(/OPENAI_API_KEY en el \.env del servidor/);
    const red = await correr(new Error('se cayó la red'));
    expect(red.causa).toBeUndefined();
    expect(red.mensaje).toMatch(/se cayó la red/);
    const error = await correr({ type: 'error', message: 'stream error: 503 Service Unavailable' });
    expect(error.causa).toBe('saturado');

    expect(errorDeTexto('Rate limit reached for gpt-6.1-sol')?.causa).toBe('saturado');
    expect(errorDeTexto('Rate limit reached for gpt-6.1-sol')?.mensaje).toMatch(/límite de uso/);
    expect(errorDeTexto('429 insufficient_quota')?.causa).toBe('sin_saldo');
    expect(errorDeTexto('The model `gpt-6.1-sol` does not exist or you do not have access to it.', 'gpt-6.1-sol')?.mensaje).toMatch(/modelo gpt-6\.1-sol no está disponible/);
    expect(errorDeTexto('server overloaded')?.causa).toBe('saturado');
    expect(errorDeTexto('otra cosa')).toBeNull();
    expect(lineaUtil('Codex Exec exited with code 1: WARNING: proceeding, even though...\nError: no hay espacio\nmás')).toBe('Error: no hay espacio');
  });

  it('se cancela desde afuera', async () => {
    raizTemporal();
    const ac = new AbortController();
    const r = await disenar({ id: 'prueba', prompt: 'x', presupuestoUsd: 3, apiKey: 'sk', signal: ac.signal, crearHilo: hiloFalso([() => ac.abort(), comando('ls')]) });
    expect(r.ok).toBe(false);
    expect(r.mensaje).toBe('Se canceló el diseño.');
  });
});
