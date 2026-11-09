import fs from 'node:fs';
import path from 'node:path';
import sharp from 'sharp';
import { describe, expect, it } from 'vitest';
import { generar } from '../src/index.ts';
import { prepararBrief } from '../src/brief.ts';
import { simularDiseno } from '../src/simular.ts';
import { tokensVacios } from '../src/costo.ts';
import type { ResultadoDiseno } from '../src/disenar.ts';
import { briefBase, raizTemporal } from './ayuda.ts';

const corte = (extra: Partial<ResultadoDiseno>): ResultadoDiseno => ({
  ok: false, mensaje: 'Sin saldo en OpenAI: la cuenta se quedó sin créditos.', causa: 'sin_saldo', escrituras: 0, turnos: 12, revisiones: 0,
  tokens: tokensVacios(), costo_usd: 0, costo_sdk_usd: 0, skillCargada: true, denegaciones: [], resumen: '', ...extra,
});

describe('generar de punta a punta (simulado, sin modelo)', () => {
  it('valida, prepara medios, simula el diseño, revisa y exporta', async () => {
    const raiz = raizTemporal();
    const foto = path.join(raiz, 'foto.jpg');
    await sharp({ create: { width: 2400, height: 3000, channels: 3, background: '#335' } }).withMetadata({ exif: { IFD0: { Copyright: 'secreto' } } }).jpeg().toFile(foto);
    const etapas: string[] = [];
    const inf = await generar(briefBase({ medios: { ponentes: { kelin: ['foto.jpg'] }, grupales: ['no-existe.jpg'] } }) as never, {
      simular: true, baseMedios: raiz, alEtapa: e => { if (etapas.at(-1) !== e) etapas.push(e); },
    });
    expect(inf.estado, inf.mensaje + JSON.stringify(inf.controles.filter(c => !c.ok))).toBe('listo');
    expect(etapas).toEqual(['validando', 'medios', 'referencias', 'disenando', 'revisando', 'exportando', 'listo']);
    const evento = path.join(raiz, 'sitio/src/eventos/prueba-dos');
    expect(fs.existsSync(path.join(evento, 'evento.json'))).toBe(true);
    expect(fs.existsSync(path.join(evento, 'registro/cuestionario.json'))).toBe(true);
    const meta = await sharp(path.join(evento, 'medios/kelin-1.webp')).metadata();
    expect(meta.width).toBeLessThanOrEqual(2000);
    expect(meta.height).toBeLessThanOrEqual(2000);
    expect(meta.exif).toBeUndefined();
    expect(inf.avisos.join(' ')).toMatch(/no-existe\.jpg/);
    expect(fs.existsSync(path.join(raiz, 'trabajo/prueba-dos/informe.json'))).toBe(true);
    expect(fs.existsSync(path.join(raiz, 'trabajo/prueba-dos/referencias/referencias.json'))).toBe(true);
    expect(inf.zip).toMatch(/prueba-dos\.zip$/);
    expect(inf.costo_usd).toBe(0);
    expect(fs.existsSync(path.join(raiz, 'trabajo/prueba-dos/hoja-fotos.jpg'))).toBe(true);
    expect(fs.readFileSync(path.join(raiz, 'trabajo/prueba-dos/prompt.md'), 'utf8')).toContain('Hoja de contactos');

    // Pedido de cambios: guarda la versión 1 y sube a la 2.
    const inf2 = await generar(briefBase() as never, { simular: true, cambios: 'Más grande el botón', baseMedios: raiz });
    expect(inf2.version).toBe(2);
    expect(fs.existsSync(path.join(raiz, 'trabajo/prueba-dos/versiones/1/evento/evento.json'))).toBe(true);
  }, 300_000);

  it('si el diseño se corta después de escribir, revisa lo hecho y lo entrega con un aviso', async () => {
    raizTemporal();
    const inf = await generar(briefBase() as never, {
      disenador: async () => ({ ...simularDiseno(prepararBrief(briefBase(), { retomar: true })), ...corte({ causa: 'tope', escrituras: 3, mensaje: 'El diseño se quedó sin turnos antes de terminar.' }) }),
    });
    expect(inf.estado, inf.mensaje).toBe('listo');
    expect(inf.causa).toBe('tope');
    expect(inf.avisos[0]).toMatch(/se cortó antes de terminar \(se llegó al tope/);
  }, 300_000);

  it('sin saldo y sin nada escrito falla claro, y el reintento sigue desde lo que quedó', async () => {
    const raiz = raizTemporal();
    const landing = path.join(raiz, 'sitio/src/eventos/prueba-dos/landing/Landing.astro');
    const inf = await generar(briefBase() as never, {
      disenador: async () => { fs.mkdirSync(path.dirname(landing), { recursive: true }); fs.writeFileSync(landing, '<p>a medias</p>'); return corte({}); },
    });
    expect(inf.estado).toBe('fallo');
    expect(inf.causa).toBe('sin_saldo');
    expect(inf.mensaje).toMatch(/^Sin saldo en OpenAI/);
    // Sin retomar, el evento a medias cuenta como existente.
    expect((await generar(briefBase() as never, { disenador: async () => corte({}) })).mensaje).toMatch(/Ya existe/);
    let prompt = '';
    const re = await generar(briefBase() as never, { retomar: true, disenador: async p => { prompt = p; return corte({}); } });
    expect(re.etapa_fallo).toBe('disenando');
    expect(prompt).toContain('Intento anterior: sigue desde ahí');
    expect(fs.readFileSync(landing, 'utf8')).toBe('<p>a medias</p>');
  });

  it('QA visual: con hallazgos, el agente hace una ronda de arreglos y se vuelve a revisar (motor simulado)', async () => {
    const raiz = raizTemporal();
    const prompts: string[] = [];
    let miradas = 0;
    const hallazgo = { pagina: 'landing', vista: 'escritorio', tipo: 'imagen_recortada', gravedad: 'alta', donde: 'portada', detalle: 'La foto de Kelin queda cortada arriba.', arreglo: 'object-position: center top' };
    const inf = await generar(briefBase() as never, {
      disenador: async p => { prompts.push(p); return { ...simularDiseno(prepararBrief(briefBase(), { retomar: true })), escrituras: 1, tokens: { ...tokensVacios(), entrada: 10 } }; },
      qaVisual: { disponible: () => null, revisar: async () => JSON.stringify({ hallazgos: miradas++ === 0 ? [hallazgo] : [] }) },
    });
    expect(inf.estado, inf.mensaje).toBe('listo');
    expect(prompts).toHaveLength(2);
    expect(prompts[1]).toContain('Arreglos de la revisión visual (ronda 1 de 2)');
    expect(prompts[1]).toContain('La foto de Kelin queda cortada arriba.');
    expect(miradas).toBe(2);
    expect(inf.tokens.entrada).toBe(20);
    const guardado = JSON.parse(fs.readFileSync(path.join(raiz, 'trabajo/prueba-dos/informe.json'), 'utf8'));
    expect(guardado.qa_visual).toMatchObject({ ia: true, rondas: 1, hallazgos_iniciales: 1, pendientes: [] });
  }, 400_000);

  it('devuelve un informe de fallo legible si el brief está mal', async () => {
    raizTemporal();
    const inf = await generar(briefBase({ ponentes: ['nadie'] }) as never, { simular: true });
    expect(inf.estado).toBe('fallo');
    expect(inf.etapa_fallo).toBe('validando');
    expect(inf.mensaje).toMatch(/nadie/);
  });
});
