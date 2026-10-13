import { describe, expect, it } from 'vitest';
import type { Options, SDKMessage } from '@anthropic-ai/claude-agent-sdk';
import { disenar, errorDeTexto, esfuerzo, kitParaAgente, maxTurnos, opcionesSesion, promptSistema, MODELO } from '../src/disenar.ts';

const asistente = (id: string, usage: object, content: unknown[] = []) => ({ type: 'assistant', message: { id, usage, content }, parent_tool_use_id: null, uuid: 'u', session_id: 's' });
function consultaFalsa(mensajes: unknown[], capturar?: (o: Options) => void) {
  return (p: { prompt: string; options: Options }) => {
    capturar?.(p.options);
    return (async function* () { for (const m of mensajes) yield m as SDKMessage; })();
  };
}

describe('sesión de diseño (sin modelo)', () => {
  it('el esfuerzo sale de ESFUERZO y por defecto es medium', () => {
    expect(esfuerzo(undefined)).toBe('medium');
    expect(esfuerzo('')).toBe('medium');
    expect(esfuerzo('alto')).toBe('medium');
    expect(esfuerzo('high')).toBe('high');
    expect(esfuerzo('low')).toBe('low');
  });

  it('el tope de turnos sale de MAX_TURNOS y por defecto es 40', () => {
    expect(maxTurnos(undefined)).toBe(40);
    expect(maxTurnos('')).toBe(40);
    expect(maxTurnos('60')).toBe(60);
    expect(maxTurnos('5')).toBe(40);
    expect(maxTurnos('muchos')).toBe(40);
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
      expect(s).toContain('# Diseño de la marca (marca/DESIGN.md');
      expect(s).not.toContain('## Quién toca qué');
      expect(s).not.toContain('## Modos de generación del panel');
    } finally { if (antes !== undefined) process.env.RN_RAIZ = antes; }
    expect(kitParaAgente('# Kit\n\n## Rutas\nA\n## Quién toca qué\nB\n## Seguimiento\nC')).toBe('# Kit\n\n## Rutas\nA\n## Seguimiento\nC');
  });

  it('configura el SDK según la spec', async () => {
    const o = opcionesSesion('alquimia-nov', 6, { revisiones: 0, denegaciones: [] });
    expect(o.model).toBe(MODELO);
    expect(MODELO).toBe('claude-opus-5-5');
    expect(o.effort).toBe(esfuerzo());
    expect(o.cwd).toMatch(/sitio$/);
    expect(o.maxBudgetUsd).toBe(6);
    expect(o.maxTurns).toBe(maxTurnos());
    expect(o.env?.IMPECCABLE_CONTEXT_DIR).toMatch(/marca$/);
    expect(o.settingSources).toEqual(['project']);
    expect(o.skills).toEqual(['impeccable']);
    expect(o.disallowedTools).toEqual(expect.arrayContaining(['WebFetch', 'WebSearch']));
    expect(o.allowedTools).toBeUndefined();
    expect(o.systemPrompt).toMatchObject({ type: 'preset', preset: 'claude_code' });
    const d = await o.canUseTool!('Write', { file_path: 'src/kit/Base.astro' }, { signal: new AbortController().signal } as never);
    expect(d!.behavior).toBe('deny');
  });
  it('suma tokens sin contar dos veces el mismo mensaje y toma el uso final', async () => {
    let opciones: Options | undefined;
    const r = await disenar({
      id: 'alquimia-nov', prompt: 'x', presupuestoUsd: 6,
      consulta: consultaFalsa([
        { type: 'system', subtype: 'init', skills: ['impeccable'] },
        asistente('m1', { input_tokens: 10, output_tokens: 5 }, [{ type: 'tool_use', name: 'Write', input: { file_path: '/r/sitio/src/eventos/alquimia-nov/tema.css' } }]),
        asistente('m1', { input_tokens: 10, output_tokens: 5 }),
        { type: 'result', subtype: 'success', is_error: false, num_turns: 7, result: 'Diseño azul eléctrico.', total_cost_usd: 1.1,
          usage: { input_tokens: 100_000, output_tokens: 20_000, cache_read_input_tokens: 500_000, cache_creation_input_tokens: 50_000 } },
      ], o => (opciones = o)),
    });
    expect(opciones?.model).toBe('claude-opus-5-5');
    expect(r.ok).toBe(true);
    expect(r.turnos).toBe(7);
    expect(r.skillCargada).toBe(true);
    expect(r.tokens).toEqual({ entrada: 100_000, salida: 20_000, cache_lectura: 500_000, cache_escritura: 50_000 });
    expect(r.costo_usd).toBe(1.15);
    expect(r.costo_sdk_usd).toBe(1.1);
    expect(r.resumen).toContain('azul');
  });
  it('explica el tope de presupuesto y los errores', async () => {
    const r = await disenar({ id: 'a', prompt: 'x', presupuestoUsd: 3, consulta: consultaFalsa([{ type: 'result', subtype: 'error_max_budget_usd', is_error: true, num_turns: 40, total_cost_usd: 3, usage: {}, errors: [] }]) });
    expect(r.ok).toBe(false);
    expect(r.mensaje).toMatch(/tope de 3 USD/);
    expect(r.causa).toBe('tope');
    const r2 = await disenar({ id: 'a', prompt: 'x', presupuestoUsd: 3, consulta: () => (async function* () { throw new Error('authentication_failed'); })() });
    expect(r2.ok).toBe(false);
    expect(r2.causa).toBe('clave');
    expect(r2.mensaje).toMatch(/clave de Anthropic/);
    const r3 = await disenar({ id: 'a', prompt: 'x', presupuestoUsd: 3, consulta: () => (async function* () { throw new Error('se cayó la red'); })() });
    expect(r3.causa).toBeUndefined();
    expect(r3.mensaje).toMatch(/se cayó la red/);
    const r4 = await disenar({ id: 'a', prompt: 'x', presupuestoUsd: 3, consulta: consultaFalsa([{ type: 'result', subtype: 'error_max_turns', is_error: true, num_turns: 40, usage: {}, errors: [] }]) });
    expect(r4.causa).toBe('tope');
    expect(r4.mensaje).toMatch(/sin turnos/);
  });

  it('sin saldo en Anthropic lo dice claro (como lo manda el SDK)', async () => {
    const r = await disenar({
      id: 'a', prompt: 'x', presupuestoUsd: 3,
      consulta: consultaFalsa([
        asistente('m1', { input_tokens: 10, output_tokens: 5 }, [{ type: 'tool_use', name: 'Write', input: { file_path: '/r/sitio/src/eventos/a/tema.css' } }]),
        { ...asistente('m2', { input_tokens: 0, output_tokens: 0 }, [{ type: 'text', text: 'Credit balance is too low' }]), error: 'billing_error' },
        { type: 'result', subtype: 'success', is_error: true, num_turns: 30, result: 'Credit balance is too low', total_cost_usd: 2.3, usage: {} },
      ]),
    });
    expect(r.ok).toBe(false);
    expect(r.causa).toBe('sin_saldo');
    expect(r.mensaje).toMatch(/^Sin saldo en Anthropic/);
    expect(r.mensaje).toMatch(/Intentar de nuevo/);
    // Sin el tipo de error, alcanza con el texto.
    expect(errorDeTexto('400 Your credit balance is too low to access the Anthropic API')?.causa).toBe('sin_saldo');
    expect(errorDeTexto('529 Overloaded')?.causa).toBe('saturado');
    expect(errorDeTexto('otra cosa')).toBeNull();
  });
});
