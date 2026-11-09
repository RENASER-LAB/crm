import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import sharp from 'sharp';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import type { Input } from '@openai/codex-sdk';
import { ErrorImagen, ajustarTamano, bordesOcupados, carpetaGeneradas, crearImagen, opcionesImagen, type CrearHiloImagen } from '../src/imagenes.ts';
import { LIMITE_SUSCRIPCION } from '../src/autenticacion.ts';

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

/** Un PNG cuadrado de verdad, como los que deja la herramienta de imágenes (que no recibe tamaño). */
const pngCuadrado = () => sharp({ create: { width: 64, height: 64, channels: 3, background: '#c08040' } }).png().toBuffer();
const pedido = { prompt: 'Retrato fotográfico de la misma persona', referencias: [{ nombre: 'k1.jpg', datos: Buffer.from('a') }, { nombre: 'k2.png', datos: Buffer.from('b') }], ancho: 1024, alto: 1536 };

/** Un hilo falso que deja la imagen donde la deja Codex (CODEX_HOME/generated_images/<hilo>/<llamada>.png). */
function hiloQueGenera(visto: { c?: Parameters<CrearHiloImagen>[0]; input?: Input; refs?: string[] }, extra: { items?: (p: string) => unknown[]; respuesta?: string } = {}): CrearHiloImagen {
  return c => {
    visto.c = c;
    return {
      id: 'hilo-123',
      async run(input) {
        visto.input = input;
        visto.refs = (input as { type: string; path?: string }[]).filter(i => i.type === 'local_image').map(i => i.path!);
        // Las referencias existen mientras corre el hilo.
        for (const r of visto.refs) expect(fs.existsSync(r)).toBe(true);
        const destino = path.join(carpetaGeneradas(home), 'hilo-123', 'ig_1.png');
        fs.mkdirSync(path.dirname(destino), { recursive: true });
        fs.writeFileSync(destino, await pngCuadrado());
        return { finalResponse: extra.respuesta ?? 'LISTO', items: extra.items?.(destino) ?? [] };
      },
    };
  };
}

describe('fotos con la suscripción de ChatGPT (herramienta de imágenes de Codex)', () => {
  it('solo habilita la herramienta de imágenes, sin shell, sin red y sin clave', () => {
    process.env.OPENAI_API_KEY = 'sk-no-debe-llegar';
    const o = opcionesImagen('/tmp/x');
    expect((o.codex as { apiKey?: string }).apiKey).toBeUndefined();
    expect(o.codex.env.OPENAI_API_KEY).toBeUndefined();
    expect(o.codex.env.CODEX_HOME).toBe(home);
    expect(o.codex.config.features).toMatchObject({ image_generation: true, shell_tool: false, unified_exec: false, multi_agent: false, browser_use: false });
    expect(o.hilo).toMatchObject({ sandboxMode: 'read-only', networkAccessEnabled: false, webSearchMode: 'disabled', approvalPolicy: 'never', workingDirectory: '/tmp/x' });
  });

  it('pasa las referencias como rutas locales, recorta a 1024×1536 y borra la copia de CODEX_HOME', async () => {
    const visto: Parameters<typeof hiloQueGenera>[0] = {};
    const { png } = await crearImagen(pedido, { crearHilo: hiloQueGenera(visto) });
    const meta = await sharp(png).metadata();
    expect([meta.format, meta.width, meta.height]).toEqual(['png', 1024, 1536]);
    expect(visto.refs).toHaveLength(2);
    const texto = (visto.input as { type: string; text?: string }[])[0].text!;
    for (const r of visto.refs!) expect(texto).toContain(r);
    expect(texto).toContain(pedido.prompt);
    // Ni las referencias temporales ni la foto generada quedan en disco.
    for (const r of visto.refs!) expect(fs.existsSync(r)).toBe(false);
    expect(fs.existsSync(path.join(carpetaGeneradas(home), 'hilo-123', 'ig_1.png'))).toBe(false);
  });

  it('pide fondo transparente solo si el pedido lo dice, con la orientación del tamaño, y conserva la transparencia', async () => {
    const visto: Parameters<typeof hiloQueGenera>[0] = {};
    const { png } = await crearImagen({ ...pedido, ancho: 1536, alto: 960, transparente: true }, { crearHilo: hiloQueGenera(visto) });
    const texto = (visto.input as { type: string; text?: string }[])[0].text!;
    expect(texto).toContain('Formato: horizontal, 1536×960');
    expect(texto).toContain('Fondo transparente: sí.');
    expect((visto.c!.codex!.config as { developer_instructions: string }).developer_instructions).toMatch(/transparent_background en true solo si el pedido dice «Fondo transparente: sí»/);
    expect((await sharp(png).metadata()).width).toBe(1536);
    const otro: Parameters<typeof hiloQueGenera>[0] = {};
    await crearImagen(pedido, { crearHilo: hiloQueGenera(otro) });
    expect((otro.input as { type: string; text?: string }[])[0].text).toContain('Fondo transparente: no.');
  });

  it('usa la ruta que informa Codex (saved_path) y el prompt revisado', async () => {
    const otra = path.join(home, 'otra.png');
    fs.writeFileSync(otra, await pngCuadrado());
    const r = await crearImagen(pedido, { crearHilo: hiloQueGenera({}, { items: () => [{ type: 'image_generation', saved_path: otra, revised_prompt: 'retrato revisado' }] }) });
    expect(r.prompt).toBe('retrato revisado');
    expect(fs.existsSync(otra)).toBe(false);
  });

  it('sin sesión de ChatGPT, con la sesión vencida o en el límite del plan: error claro y sin respaldo', async () => {
    process.env.LANDINGS_AUTH = 'chatgpt';
    await expect(crearImagen(pedido)).rejects.toMatchObject({ sinRespaldo: true, message: expect.stringMatching(/^Falta iniciar sesión con ChatGPT/) });
    const falla = (m: string): CrearHiloImagen => () => ({ id: null, async run() { throw new Error(m); } });
    await expect(crearImagen(pedido, { crearHilo: falla('Codex Exec exited with code 1: Your access token could not be refreshed.') }))
      .rejects.toMatchObject({ sinRespaldo: true, causa: 'clave', message: expect.stringMatching(/venció/) });
    await expect(crearImagen(pedido, { crearHilo: falla('image generation failed: usageLimitExceeded { limitId: "imagegen" }') }))
      .rejects.toMatchObject({ sinRespaldo: true, message: LIMITE_SUSCRIPCION });
    // El modelo informa el límite en su respuesta, sin imagen.
    const sinImagen: CrearHiloImagen = () => ({ id: 'h', async run() { return { finalResponse: 'ERROR: You have hit your usage limit for image generation.', items: [] }; } });
    await expect(crearImagen(pedido, { crearHilo: sinImagen })).rejects.toMatchObject({ sinRespaldo: true, message: LIMITE_SUSCRIPCION });
  });

  it('otros fallos (herramienta no disponible, sin imagen, error de OpenAI) permiten pasar a la clave', async () => {
    const sinHerramienta: CrearHiloImagen = () => ({ id: 'h', async run() { return { finalResponse: 'ERROR: la herramienta image_gen no está disponible.', items: [] }; } });
    const e = await crearImagen(pedido, { crearHilo: sinHerramienta }).catch(x => x);
    expect(e).toBeInstanceOf(ErrorImagen);
    expect(e).toMatchObject({ sinRespaldo: false, message: expect.stringMatching(/no devolvió la foto: la herramienta image_gen no está disponible/) });
    const caido: CrearHiloImagen = () => ({ id: null, async run() { throw new Error('unexpected status 502 Bad Gateway'); } });
    await expect(crearImagen(pedido, { crearHilo: caido })).rejects.toMatchObject({ sinRespaldo: false, causa: 'saturado' });
  });
});

describe('ajustar el tamaño sin cortar cabezas', () => {
  /** Foto 400×800 con una franja roja arriba (la cabeza) sobre gris. */
  const alta = () => sharp({ create: { width: 400, height: 800, channels: 3, background: '#808080' } })
    .composite([{ input: { create: { width: 400, height: 40, channels: 3, background: '#ff0000' } }, left: 0, top: 0 }]).png().toBuffer();

  it('si la foto vino más alta, recorta por abajo: la parte de arriba queda entera', async () => {
    const png = await ajustarTamano(await alta(), 400, 400);
    const { data, info } = await sharp(png).raw().toBuffer({ resolveWithObject: true });
    expect([info.width, info.height]).toEqual([400, 400]);
    expect([data[0], data[1], data[2]]).toEqual([255, 0, 0]);
  });

  it('con fondo transparente no recorta: encaja la persona entera, apoyada abajo', async () => {
    const recortada = await sharp({ create: { width: 400, height: 800, channels: 4, background: { r: 0, g: 0, b: 0, alpha: 0 } } })
      .composite([{ input: { create: { width: 200, height: 800, channels: 4, background: '#c08040' } }, left: 100, top: 0 }]).png().toBuffer();
    const png = await ajustarTamano(recortada, 800, 400, { transparente: true });
    expect((await sharp(png).metadata()).width).toBe(800);
    const b = await bordesOcupados(png);
    // Entera: llega arriba y abajo (era de alto completo), y los lados quedan libres.
    expect(b).toMatchObject({ izquierda: 0, derecha: 0 });
    expect(b!.arriba).toBeGreaterThan(0);
    expect(b!.abajo).toBeGreaterThan(0);
  });

  it('bordesOcupados: null sin alfa; ve a quién llega al borde de arriba', async () => {
    expect(await bordesOcupados(await alta())).toBeNull();
    const busto = await sharp({ create: { width: 100, height: 100, channels: 4, background: { r: 0, g: 0, b: 0, alpha: 0 } } })
      .composite([{ input: { create: { width: 50, height: 70, channels: 4, background: '#c08040' } }, left: 25, top: 30 }]).png().toBuffer();
    expect(await bordesOcupados(busto)).toEqual({ arriba: 0, abajo: 0.5, izquierda: 0, derecha: 0 });
  });
});
