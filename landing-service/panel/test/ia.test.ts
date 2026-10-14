import path from 'node:path';
import { promises as fs } from 'node:fs';
import { describe, it, expect } from 'vitest';
import { appDePrueba, multipart, repoTemporal, PLANTILLA } from './ayuda.ts';
import { promptFoto } from '../src/ia.ts';

const foto = Buffer.from('/9j/4AAQSkZJRgABAQ', 'base64');

describe('proponer cuestionario', () => {
  it('sin clave responde 503 con un mensaje claro', async () => {
    const { app } = await appDePrueba(await repoTemporal());
    const res = await app.inject({ method: 'POST', url: '/api/cuestionarios/proponer', payload: { campana: 'Alquimia' } });
    expect(res.statusCode).toBe(503);
    expect(res.json().error).toMatch(/ANTHROPIC_API_KEY/);
    await app.close();
  });

  it('sin saldo en Anthropic lo dice claro', async () => {
    const error = (status: number, mensaje: string) => Object.assign(new Error(`${status} ${mensaje}`), { status });
    for (const [e, codigo, texto] of [
      [error(400, '{"type":"error","error":{"type":"invalid_request_error","message":"Your credit balance is too low to access the Anthropic API."}}'), 402, /^Sin saldo en Anthropic/],
      [error(401, 'invalid x-api-key'), 502, /clave de Anthropic/],
      [error(529, 'Overloaded'), 503, /saturado/],
    ] as const) {
      const claude = { beta: { messages: { create: async () => { throw e; } } } };
      const { app } = await appDePrueba(await repoTemporal(), { claude });
      const res = await app.inject({ method: 'POST', url: '/api/cuestionarios/proponer', payload: { campana: 'Alquimia' } });
      expect(res.statusCode).toBe(codigo);
      expect(res.json().error).toMatch(texto);
      await app.close();
    }
  });

  it('pide salida estructurada con fallbacks y limpia lo prohibido', async () => {
    const pedidos: any[] = [];
    const propuesta = { version: 3, titulo: 'Solicita tu acceso', intro: { etiqueta: 'Registro', texto: 'Filtro' }, puntaje_minimo: null, consentimiento_datos: false,
      pasos: [
        { titulo: 'Tus datos', preguntas: [
          { id: 'Nombre', tipo: 'nombre', etiqueta: 'Nombre completo', requerida: true, opciones: [], palabra: null },
          { id: 'tel', tipo: 'whatsapp', etiqueta: 'Tu WhatsApp', requerida: true, opciones: [], palabra: null } ] },
        { titulo: 'Tu salud', preguntas: [{ id: 'salud', tipo: 'texto_largo', etiqueta: '¿Tienes alguna enfermedad?', requerida: false, opciones: [], palabra: null }] },
        { titulo: 'Compromiso', preguntas: [
          { id: 'compromiso', tipo: 'opcion_unica', etiqueta: '¿Vienes seguro?', requerida: true, opciones: [{ texto: 'Sí', descalifica: false, puntos: 0 }, { texto: 'No', descalifica: true, puntos: 0 }], palabra: null },
          { id: 'clave', tipo: 'palabra_clave', etiqueta: 'Escribe CONTESTARÉ', requerida: true, opciones: [], palabra: 'CONTESTARÉ' } ] },
      ] };
    const claude = { beta: { messages: { create: async (p: any) => { pedidos.push(p); return { stop_reason: 'end_turn', content: [{ type: 'text', text: JSON.stringify(propuesta) }] }; } } } };
    const { app } = await appDePrueba(await repoTemporal(), { claude });
    const res = await app.inject({ method: 'POST', url: '/api/cuestionarios/proponer', payload: { campana: 'Alquimia', filtro: true } });
    expect(res.statusCode, res.body).toBe(200);
    const { cuestionario, avisos } = res.json();
    expect(pedidos[0]).toMatchObject({ model: 'claude-opus-5-5', fallbacks: 'default', betas: ['server-side-fallback-2026-07-01'] });
    expect(pedidos[0].output_config.format.type).toBe('json_schema');
    expect(pedidos[0].messages[0].content).toContain(PLANTILLA.titulo);
    expect(cuestionario.pasos.map((p: any) => p.titulo)).toEqual(['Tus datos', 'Compromiso']);
    expect(cuestionario.pasos[0].preguntas.map((q: any) => q.id)).toEqual(['nombre', 'telefono']);
    expect(cuestionario.pasos[0].preguntas[0].opciones).toBeUndefined();
    expect(cuestionario).toMatchObject({ version: 1, consentimiento_datos: true });
    expect(avisos[0]).toMatch(/salud/);

    const sinFiltro = (await app.inject({ method: 'POST', url: '/api/cuestionarios/proponer', payload: { campana: 'Alquimia', filtro: false } })).json();
    expect(sinFiltro.cuestionario.pasos[1].preguntas[0].opciones.some((o: any) => o.descalifica)).toBe(false);
    await app.close();
  });

  it('una negativa del modelo se explica', async () => {
    const claude = { beta: { messages: { create: async () => ({ stop_reason: 'refusal', content: [] }) } } };
    const { app } = await appDePrueba(await repoTemporal(), { claude });
    const res = await app.inject({ method: 'POST', url: '/api/cuestionarios/proponer', payload: { campana: 'Alquimia' } });
    expect(res.statusCode).toBe(422);
    await app.close();
  });
});

describe('fotos con IA', () => {
  const campos = { borrador_id: 'borrador-123456', ponente: 'kelin', consentimiento: 'true', cambios: 'Ropa,Pose', texto: 'blazer claro' };
  const refs = [{ campo: 'referencias', nombre: 'k1.jpg', datos: foto }, { campo: 'referencias', nombre: 'k2.jpg', datos: foto }];

  it('sin clave responde 503', async () => {
    const { app } = await appDePrueba(await repoTemporal());
    const res = await app.inject({ method: 'POST', url: '/api/fotos-ia', ...multipart(campos, refs) });
    expect(res.statusCode).toBe(503);
    expect(res.json().error).toMatch(/OPENAI_API_KEY/);
    await app.close();
  });

  it('exige autorización, consentimiento y 2 fotos reales', async () => {
    const llamadas: any[] = [];
    const fetchFalso = (async (url: string, init: any) => { llamadas.push({ url, form: init.body }); return new Response(JSON.stringify({ data: [{ b64_json: Buffer.from('png').toString('base64') }], usage: { total_tokens: 10 } }), { status: 200 }); }) as typeof fetch;
    const raiz = await repoTemporal();
    const sinPermiso = await appDePrueba(raiz, { fetch: fetchFalso, claves: { anthropic: false, openai: 'sk-prueba' } });
    expect((await sinPermiso.app.inject({ method: 'POST', url: '/api/fotos-ia', ...multipart(campos, refs) })).statusCode).toBe(403);
    await sinPermiso.app.close();

    const raiz2 = await repoTemporal(m => { m.ponentes[0].ia_autorizada = true; });
    const { app } = await appDePrueba(raiz2, { fetch: fetchFalso, claves: { anthropic: false, openai: 'sk-prueba' } });
    expect((await app.inject({ method: 'POST', url: '/api/fotos-ia', ...multipart({ ...campos, consentimiento: 'false' }, refs) })).statusCode).toBe(400);
    expect((await app.inject({ method: 'POST', url: '/api/fotos-ia', ...multipart(campos, refs.slice(0, 1)) })).json().error).toMatch(/al menos 2 fotos reales/);
    const res = await app.inject({ method: 'POST', url: '/api/fotos-ia', ...multipart(campos, refs) });
    expect(res.statusCode, res.body).toBe(200);
    const { fotos, costo_usd } = res.json();
    expect(fotos).toHaveLength(4);
    expect(costo_usd).toBeCloseTo(0.33, 2);
    expect(llamadas).toHaveLength(4);
    const f0 = llamadas[0].form as FormData;
    expect(f0.get('model')).toBe('gpt-image-2.5-sunburst');
    expect(String(f0.get('prompt'))).toMatch(/^Retrato fotográfico de la misma persona/);
    expect(f0.getAll('image[]')).toHaveLength(2);
    const img = await app.inject(fotos[0].url);
    expect(img.statusCode).toBe(200);
    const registro = JSON.parse(await fs.readFile(path.join(raiz2, 'trabajo', '_borradores', 'borrador-123456', 'fotos-ia.json'), 'utf8'));
    expect(registro[0]).toMatchObject({ ponente: 'kelin', modelo: 'gpt-image-2.5-sunburst' });
    expect((await app.inject({ method: 'DELETE', url: fotos[0].url })).statusCode).toBe(200);
    expect((await app.inject(fotos[0].url)).statusCode).toBe(404);
    await app.close();
  });

  it('el prompt empieza por la identidad y nunca pide cuerpo entero', () => {
    const p = promptFoto(['ropa'], '', 2);
    expect(p.indexOf('misma persona')).toBeLessThan(p.indexOf('ropa'));
    expect(p).toMatch(/Nunca de cuerpo entero/);
    expect(p).toMatch(/sin texto, sin logos/);
  });
});
