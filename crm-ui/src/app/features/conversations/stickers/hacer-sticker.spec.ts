import { afterEach, describe, expect, it, vi } from 'vitest';
import { SinSticker, abrirParaSticker } from './hacer-sticker';

/** La cabecera de un WebP; `mueve`, si trae animación. */
function webp(bytes: number, mueve = false, lado = 512): File {
  const b = new Uint8Array(bytes);
  b.set(new TextEncoder().encode('RIFF'), 0);
  b.set(new TextEncoder().encode('WEBPVP8X'), 8);
  b[20] = mueve ? 0x02 : 0;
  for (const en of [24, 27]) b.set([(lado - 1) & 0xff, (lado - 1) >> 8], en);
  return new File([b], 's.webp', { type: 'image/webp' });
}
const conFoto = (width: number, height: number) => vi.stubGlobal('createImageBitmap', vi.fn(async () => ({ width, height, close: vi.fn() })));

// Convertir de verdad necesita un navegador: lo prueba `stickers-pantalla.spec.ts`.
describe('Lo que se elige para hacer un sticker (spec 055)', () => {
  afterEach(() => vi.unstubAllGlobals());

  it('uno ya hecho se guarda tal cual, también si se mueve', async () => {
    conFoto(512, 512);
    const fijo = webp(5000), animado = webp(300_000, true);
    expect(await abrirParaSticker(fijo)).toEqual({ talCual: fijo, animado: false });
    expect(await abrirParaSticker(animado)).toEqual({ talCual: animado, animado: true });
  });

  it('un WebP de otra medida o que pesa de más se convierte como cualquier foto', async () => {
    conFoto(800, 600);
    expect(await abrirParaSticker(webp(5000))).toMatchObject({ foto: { width: 800 } });
    conFoto(512, 512);
    expect(await abrirParaSticker(webp(150_000))).toMatchObject({ foto: { width: 512 } });
  });

  it('si no sirve, dice por qué', async () => {
    await expect(abrirParaSticker(webp(600_000, true))).rejects.toThrow('más de 500 KB');
    await expect(abrirParaSticker(webp(5000, true, 256))).rejects.toThrow('512 × 512');
    vi.stubGlobal('createImageBitmap', vi.fn(async () => { throw new DOMException(''); }));
    await expect(abrirParaSticker(new File(['hola'], 'x.jpg'))).rejects.toBeInstanceOf(SinSticker);
  });
});
