import fs from 'node:fs';
import os from 'node:os';
import path from 'node:path';
import sharp from 'sharp';
import { describe, expect, it } from 'vitest';
import { hojaDeFotos } from '../src/hoja.ts';

describe('hoja de contactos', () => {
  it('junta las fotos en una sola imagen chica y salta las que no existen', async () => {
    const dir = fs.mkdtempSync(path.join(os.tmpdir(), 'rn-hoja-'));
    const a = path.join(dir, 'a.jpg'), b = path.join(dir, 'b.png');
    await sharp({ create: { width: 3000, height: 2000, channels: 3, background: '#a33' } }).jpeg().toFile(a);
    await sharp({ create: { width: 800, height: 1200, channels: 3, background: '#33a' } }).png().toFile(b);
    const destino = path.join(dir, 'hoja.jpg');
    const r = await hojaDeFotos([
      { archivo: a, nombre: 'kelin-1.webp', detalle: 'kelin · evento' },
      { archivo: path.join(dir, 'no-existe.jpg'), nombre: 'x', detalle: 'x' },
      { archivo: b, nombre: 'marca/fotos/kelin/1.png', detalle: 'Kelin · marca' },
    ], destino);
    expect(r).toBe(destino);
    const m = await sharp(destino).metadata();
    expect(m.format).toBe('jpeg');
    expect([m.width, m.height]).toEqual([10 + 2 * 230, 10 + 321]);
    expect(await hojaDeFotos([{ archivo: path.join(dir, 'no-existe.jpg'), nombre: 'x', detalle: 'x' }], path.join(dir, 'vacia.jpg'))).toBeNull();
  });
});
