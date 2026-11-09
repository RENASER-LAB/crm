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
    expect(res.json().error).toMatch(/OPENAI_API_KEY/);
    await app.close();
  });

  it('los errores de OpenAI se dicen claro', async () => {
    const error = (status: number, mensaje: string, code?: string) => Object.assign(new Error(`${status} ${mensaje}`), { status, code });
    for (const [e, codigo, texto] of [
      [error(429, 'You exceeded your current quota, please check your plan and billing details.', 'insufficient_quota'), 402, /^Sin saldo en OpenAI/],
      [error(401, 'Incorrect API key provided: sk-xxx.', 'invalid_api_key'), 502, /revisa OPENAI_API_KEY en el \.env del servidor/],
      [error(404, 'The model `gpt-6.1-sol` does not exist or you do not have access to it.', 'model_not_found'), 502, /modelo gpt-6\.1-sol no está disponible/],
      [error(429, 'Rate limit reached for requests', 'rate_limit_exceeded'), 503, /límite de uso/],
      [error(503, 'The server is overloaded'), 503, /saturado/],
    ] as const) {
      const openai = { responses: { create: async () => { throw e; } } };
      const { app } = await appDePrueba(await repoTemporal(), { openai });
      const res = await app.inject({ method: 'POST', url: '/api/cuestionarios/proponer', payload: { campana: 'Alquimia' } });
      expect(res.statusCode).toBe(codigo);
      expect(res.json().error).toMatch(texto);
      await app.close();
    }
  });

  it('pide salida estructurada a gpt-6.1-sol con esfuerzo medium y limpia lo prohibido', async () => {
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
    const openai = { responses: { create: async (p: any) => { pedidos.push(p); return { status: 'completed', output: [{ type: 'message', content: [{ type: 'output_text', text: JSON.stringify(propuesta) }] }], output_text: JSON.stringify(propuesta) }; } } };
    const { app } = await appDePrueba(await repoTemporal(), { openai });
    const res = await app.inject({ method: 'POST', url: '/api/cuestionarios/proponer', payload: { campana: 'Alquimia', filtro: true } });
    expect(res.statusCode, res.body).toBe(200);
    const { cuestionario, avisos } = res.json();
    expect(pedidos[0]).toMatchObject({ model: 'gpt-6.1-sol', reasoning: { effort: 'medium' }, text: { format: { type: 'json_schema', strict: true } } });
    expect(pedidos[0].instructions).toMatch(/cuestionarios de registro/);
    expect(pedidos[0].input).toContain(PLANTILLA.titulo);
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
    const openai = { responses: { create: async () => ({ status: 'completed', output: [{ type: 'message', content: [{ type: 'refusal', refusal: 'No puedo.' }] }], output_text: '' }) } };
    const { app } = await appDePrueba(await repoTemporal(), { openai });
    const res = await app.inject({ method: 'POST', url: '/api/cuestionarios/proponer', payload: { campana: 'Alquimia' } });
    expect(res.statusCode).toBe(422);
    await app.close();
  });

  it('una respuesta cortada se explica', async () => {
    const openai = { responses: { create: async () => ({ status: 'incomplete', incomplete_details: { reason: 'max_output_tokens' }, output: [], output_text: '{"ver' }) } };
    const { app } = await appDePrueba(await repoTemporal(), { openai });
    const res = await app.inject({ method: 'POST', url: '/api/cuestionarios/proponer', payload: { campana: 'Alquimia' } });
    expect(res.statusCode).toBe(502);
    expect(res.json().error).toMatch(/cortada/);
    await app.close();
  });
});

describe('proponer cuestionario con la suscripción de ChatGPT (Codex)', () => {
  const propuesta = { version: 1, titulo: 'Solicita tu acceso', intro: { etiqueta: 'Registro', texto: 'Filtro' }, puntaje_minimo: null, consentimiento_datos: true,
    pasos: [{ titulo: 'Tus datos', preguntas: [
      { id: 'nombre', tipo: 'nombre', etiqueta: 'Nombre completo', requerida: true, opciones: [], palabra: null },
      { id: 'telefono', tipo: 'whatsapp', etiqueta: 'Tu WhatsApp', requerida: true, opciones: [], palabra: null } ] }] };
  const lista = { modo: 'chatgpt' as const, lista: true, mensaje: null };

  it('usa Codex con salida estructurada y no necesita la clave', async () => {
    const pedidos: any[] = [];
    const codex = { estado: () => lista, pedirJson: async (p: any) => { pedidos.push(p); return JSON.stringify(propuesta); } };
    const { app } = await appDePrueba(await repoTemporal(), { codex });
    const estado = (await app.inject('/api/estado')).json();
    expect(estado.ia).toEqual(lista);
    expect(estado.claves.openai).toBe(false);
    const res = await app.inject({ method: 'POST', url: '/api/cuestionarios/proponer', payload: { campana: 'Alquimia', filtro: true } });
    expect(res.statusCode, res.body).toBe(200);
    expect(res.json().cuestionario.pasos[0].preguntas.map((q: any) => q.id)).toEqual(['nombre', 'telefono']);
    expect(pedidos[0].instrucciones).toMatch(/cuestionarios de registro/);
    expect(pedidos[0].entrada).toContain(PLANTILLA.titulo);
    expect(pedidos[0].esquema).toMatchObject({ type: 'object', additionalProperties: false });
    await app.close();
  });

  it('sin sesión de ChatGPT lo dice claro, en el estado y al proponer', async () => {
    const codex = { estado: () => ({ modo: 'chatgpt' as const, lista: false, mensaje: 'Falta iniciar sesión con ChatGPT en el generador: copia el auth.json.' }), pedirJson: async () => { throw new Error('no debe llamarse'); } };
    const { app } = await appDePrueba(await repoTemporal(), { codex, claves: { openai: 'sk-prueba' } });
    expect((await app.inject('/api/estado')).json().ia).toMatchObject({ modo: 'chatgpt', lista: false });
    const res = await app.inject({ method: 'POST', url: '/api/cuestionarios/proponer', payload: { campana: 'Alquimia' } });
    expect(res.statusCode).toBe(503);
    expect(res.json().error).toMatch(/^Falta iniciar sesión con ChatGPT en el generador/);
    await app.close();
  });

  it('los errores de Codex (sesión vencida, límite del plan) pasan en palabras simples', async () => {
    for (const [causa, codigo] of [['clave', 503], ['saturado', 503], [undefined, 502]] as const) {
      const codex = { estado: () => lista, pedirJson: async () => { throw Object.assign(new Error('La sesión de ChatGPT del generador venció.'), { causa }); } };
      const { app } = await appDePrueba(await repoTemporal(), { codex });
      const res = await app.inject({ method: 'POST', url: '/api/cuestionarios/proponer', payload: { campana: 'Alquimia' } });
      expect(res.statusCode).toBe(codigo);
      expect(res.json().error).toMatch(/^La sesión de ChatGPT del generador venció/);
      await app.close();
    }
  });

  it('en modo apikey (o sin Codex) sigue con la clave y su mensaje', async () => {
    const codex = { estado: () => ({ modo: 'apikey' as const, lista: false, mensaje: 'x' }), pedirJson: async () => '{}' };
    const { app } = await appDePrueba(await repoTemporal(), { codex });
    expect((await app.inject('/api/estado')).json().ia).toMatchObject({ modo: 'apikey', lista: false });
    const res = await app.inject({ method: 'POST', url: '/api/cuestionarios/proponer', payload: { campana: 'Alquimia' } });
    expect(res.statusCode).toBe(503);
    expect(res.json().error).toMatch(/OPENAI_API_KEY/);
    await app.close();
  });

});

describe('fotos con IA con la suscripción de ChatGPT', () => {
  const lista = { modo: 'chatgpt' as const, lista: true, mensaje: null };
  const campos = { borrador_id: 'borrador-123456', ponente: 'kelin', consentimiento: 'true', cambios: 'Ropa', texto: 'blazer claro' };
  const refs = [{ campo: 'referencias', nombre: 'k1.jpg', datos: foto }, { campo: 'referencias', nombre: 'k2.jpg', datos: foto }];
  const fetchQueCuenta = (llamadas: unknown[]) => (async (url: string) => { llamadas.push(url); return new Response(JSON.stringify({ data: [{ b64_json: Buffer.from('png-api').toString('base64') }] }), { status: 200 }); }) as typeof fetch;
  const app = async (codex: any, claves: { openai: string | null } = { openai: null }, llamadas: unknown[] = []) => {
    const raiz = await repoTemporal(m => { m.ponentes[0].ia_autorizada = true; });
    return { ...(await appDePrueba(raiz, { codex, claves, fetch: fetchQueCuenta(llamadas) })), raiz };
  };
  const crear = (a: any) => a.app.inject({ method: 'POST', url: '/api/fotos-ia', ...multipart(campos, refs) });

  it('crea las 4 fotos con Codex, sin clave y sin costo', async () => {
    const pedidos: any[] = [];
    const codex = { estado: () => lista, pedirJson: async () => '{}', crearImagen: async (p: any) => { pedidos.push(p); return { png: Buffer.from('png-codex'), prompt: 'revisado' }; } };
    const a = await app(codex);
    expect((await a.app.inject('/api/estado')).json().fotos).toEqual({ ...lista, respaldo: false });
    const res = await crear(a);
    expect(res.statusCode, res.body).toBe(200);
    const { fotos, costo_usd, via, aviso } = res.json();
    expect([fotos.length, costo_usd, via, aviso]).toEqual([4, 0, 'chatgpt', undefined]);
    expect(pedidos).toHaveLength(4);
    expect(pedidos[0]).toMatchObject({ ancho: 1024, alto: 1536, prompt: expect.stringMatching(/^Retrato fotográfico de la misma persona/) });
    expect(pedidos[0].referencias.map((r: any) => r.nombre)).toEqual(['k1.jpg', 'k2.jpg']);
    expect((await a.app.inject(fotos[0].url)).body).toBe('png-codex');
    const registro = JSON.parse(await fs.readFile(path.join(a.raiz, 'trabajo', '_borradores', 'borrador-123456', 'fotos-ia.json'), 'utf8'));
    expect(registro[0]).toMatchObject({ modelo: 'codex image_gen (suscripción de ChatGPT)', via: 'chatgpt', costo_usd: 0 });
    await a.app.close();
  });

  it('sin sesión de ChatGPT lo dice claro (aunque haya clave) y no gasta', async () => {
    const llamadas: unknown[] = [];
    const codex = { estado: () => ({ modo: 'chatgpt' as const, lista: false, mensaje: 'Falta iniciar sesión con ChatGPT en el generador: copia el auth.json.' }), pedirJson: async () => '{}', crearImagen: async () => { throw new Error('no debe llamarse'); } };
    const a = await app(codex, { openai: 'sk-prueba' }, llamadas);
    expect((await a.app.inject('/api/estado')).json().fotos).toMatchObject({ modo: 'chatgpt', lista: false, respaldo: true });
    const res = await crear(a);
    expect(res.statusCode).toBe(503);
    expect(res.json().error).toMatch(/^Falta iniciar sesión con ChatGPT en el generador.*no se pueden crear fotos con IA/);
    expect(llamadas).toHaveLength(0);
    await a.app.close();
  });

  it('en el límite del plan o con la sesión vencida no pasa a la clave', async () => {
    const llamadas: unknown[] = [];
    const error = Object.assign(new Error('Se llegó al límite de uso de la suscripción de ChatGPT.'), { causa: 'saturado', sinRespaldo: true });
    const codex = { estado: () => lista, pedirJson: async () => '{}', crearImagen: async () => { throw error; } };
    const a = await app(codex, { openai: 'sk-prueba' }, llamadas);
    const res = await crear(a);
    expect(res.statusCode).toBe(503);
    expect(res.json().error).toMatch(/^Se llegó al límite de uso de la suscripción de ChatGPT/);
    expect(llamadas).toHaveLength(0);
    await a.app.close();
  });

  it('si la suscripción falla por otra cosa, sigue con la clave y lo avisa', async () => {
    const llamadas: unknown[] = [];
    let intentos = 0;
    const codex = { estado: () => lista, pedirJson: async () => '{}', crearImagen: async () => { intentos++; throw Object.assign(new Error('La suscripción de ChatGPT no devolvió la foto.'), { sinRespaldo: false }); } };
    const a = await app(codex, { openai: 'sk-prueba' }, llamadas);
    const res = await crear(a);
    expect(res.statusCode, res.body).toBe(200);
    const { fotos, costo_usd, via, aviso } = res.json();
    expect([fotos.length, via, intentos, llamadas.length]).toEqual([4, 'apikey', 1, 4]);
    expect(costo_usd).toBeCloseTo(0.33, 2);
    expect(aviso).toMatch(/no pudo crear las fotos \(La suscripción de ChatGPT no devolvió la foto\), así que se crearon con la clave/);
    await a.app.close();
  });

  it('sin clave de respaldo, el fallo se dice tal cual', async () => {
    const codex = { estado: () => lista, pedirJson: async () => '{}', crearImagen: async () => { throw Object.assign(new Error('La suscripción de ChatGPT no devolvió la foto.'), { sinRespaldo: false }); } };
    const a = await app(codex);
    const res = await crear(a);
    expect(res.statusCode).toBe(502);
    expect(res.json().error).toBe('La suscripción de ChatGPT no devolvió la foto.');
    await a.app.close();
  });

  it('en modo apikey usa la Images API aunque Codex sepa crear imágenes', async () => {
    const llamadas: unknown[] = [];
    const codex = { estado: () => ({ modo: 'apikey' as const, lista: true, mensaje: null }), pedirJson: async () => '{}', crearImagen: async () => { throw new Error('no debe llamarse'); } };
    const a = await app(codex, { openai: 'sk-prueba' }, llamadas);
    expect((await a.app.inject('/api/estado')).json().fotos).toEqual({ modo: 'apikey', lista: true, mensaje: null, respaldo: false });
    const res = await crear(a);
    expect(res.statusCode, res.body).toBe(200);
    expect(res.json().via).toBe('apikey');
    expect(llamadas).toEqual(Array(4).fill('https://api.openai.com/v1/images/edits'));
    await a.app.close();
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
    const sinPermiso = await appDePrueba(raiz, { fetch: fetchFalso, claves: { openai: 'sk-prueba' } });
    expect((await sinPermiso.app.inject({ method: 'POST', url: '/api/fotos-ia', ...multipart(campos, refs) })).statusCode).toBe(403);
    await sinPermiso.app.close();

    const raiz2 = await repoTemporal(m => { m.ponentes[0].ia_autorizada = true; });
    const { app } = await appDePrueba(raiz2, { fetch: fetchFalso, claves: { openai: 'sk-prueba' } });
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

describe('motor de Codex del agente', () => {
  it('el panel carga el cuestionario y las fotos de agente/src', async () => {
    const { cargarMotorCodex } = await import('../src/codex.ts');
    const motor = await cargarMotorCodex(path.resolve(import.meta.dirname, '..', '..'));
    expect(typeof motor?.pedirJson).toBe('function');
    expect(typeof motor?.crearImagen).toBe('function');
  });
});
