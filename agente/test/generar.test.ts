import fs from 'node:fs';
import path from 'node:path';
import sharp from 'sharp';
import { describe, expect, it } from 'vitest';
import { generar } from '../src/index.ts';
import { briefBase, raizTemporal } from './ayuda.ts';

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

    // Pedido de cambios: guarda la versión 1 y sube a la 2.
    const inf2 = await generar(briefBase() as never, { simular: true, cambios: 'Más grande el botón', baseMedios: raiz });
    expect(inf2.version).toBe(2);
    expect(fs.existsSync(path.join(raiz, 'trabajo/prueba-dos/versiones/1/evento/evento.json'))).toBe(true);
  }, 300_000);

  it('devuelve un informe de fallo legible si el brief está mal', async () => {
    raizTemporal();
    const inf = await generar(briefBase({ ponentes: ['nadie'] }) as never, { simular: true });
    expect(inf.estado).toBe('fallo');
    expect(inf.etapa_fallo).toBe('validando');
    expect(inf.mensaje).toMatch(/nadie/);
  });
});
