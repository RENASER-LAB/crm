import { describe, expect, it } from 'vitest';
import { pesoLegible, reconocer } from './tipos';

const t = (s: string) => Uint8Array.from(s, (c) => c.charCodeAt(0));
const junta = (...p: (Uint8Array | number[])[]) => Uint8Array.from(p.flatMap((x) => [...x]));
const caja = (tipo: string, ...dentro: Uint8Array[]) => {
  const d = junta(...dentro);
  return junta([0, 0, (d.length + 8) >> 8, (d.length + 8) & 0xff], t(tipo), d);
};
const pista = (clase: string, codec: string) => caja('trak', caja('mdia', caja('hdlr', new Uint8Array(8), t(clase)), caja('minf', caja('hdlr', new Uint8Array(8), t('url ')), caja('stbl', caja('stsd', new Uint8Array(12), t(codec))))));
const mp4 = (marca: string, ...pistas: Uint8Array[]) => junta(caja('ftyp', t(marca), new Uint8Array(4)), caja('mdat', new Uint8Array(500)), caja('moov', ...pistas));
const archivo = (b: Uint8Array, nombre: string, type = '') => new File([b as Uint8Array<ArrayBuffer>], nombre, { type });
const grande = (b: Uint8Array, nombre: string, mb: number) => Object.defineProperty(archivo(b, nombre), 'size', { value: mb * 1024 * 1024 + 1 });
const png = (bits: number, color: number) => junta([0x89], t('PNG'), [13, 10, 26, 10, 0, 0, 0, 13], t('IHDR'), [0, 0, 1, 0, 0, 0, 1, 0, bits, color, 0, 0, 0]);

describe('Qué es de verdad un archivo, antes de subirlo', () => {
  it('lo que WhatsApp acepta, por sus bytes y no por su nombre', async () => {
    const casos: [File, string, string][] = [
      [archivo(Uint8Array.of(0xff, 0xd8, 0xff, 0xe0), 'documento.pdf', 'application/pdf'), 'image', 'image/jpeg'],
      [archivo(png(8, 6), 'a.png'), 'image', 'image/png'],
      [archivo(mp4('mp42', pista('vide', 'avc1'), pista('soun', 'mp4a')), 'a.mp4'), 'video', 'video/mp4'],
      [archivo(mp4('3gp5', pista('vide', 'avc1')), 'a.3gp'), 'video', 'video/3gpp'],
      [archivo(mp4('M4A ', pista('soun', 'mp4a')), 'a.m4a'), 'audio', 'audio/mp4'],
      [archivo(t('ID3xxxx'), 'a.mp3'), 'audio', 'audio/mpeg'],
      [archivo(t('#!AMR'), 'a.amr'), 'audio', 'audio/amr'],
      [archivo(Uint8Array.of(0xff, 0xf1, 1, 2), 'a.aac'), 'audio', 'audio/aac'],
      [archivo(junta(t('OggS'), new Uint8Array(22), [1, 19], t('OpusHead')), 'a.ogg'), 'audio', 'audio/ogg'],
      [archivo(t('%PDF-1.7'), 'sin-extension'), 'document', 'application/pdf'],
      [archivo(junta([0x50, 0x4b, 3, 4], t('xx')), 'Lista.XLSX'), 'document', 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet'],
      [archivo(Uint8Array.of(0xd0, 0xcf, 0x11, 0xe0), 'a.doc'), 'document', 'application/msword'],
      [archivo(new TextEncoder().encode('Hola, ¿qué tal?\n'), 'a.txt'), 'document', 'text/plain'],
    ];
    for (const [f, clase, tipo] of casos) expect(await reconocer(f), f.name).toMatchObject({ clase, tipo });
  });

  it('lo que no, con el motivo en palabras sencillas y lo que se puede hacer', async () => {
    const casos: [File, RegExp][] = [
      [archivo(new Uint8Array(), 'a.pdf'), /vacío/],
      [archivo(mp4('qt  ', pista('vide', 'avc1')), 'a.mov'), /^Este video no se puede mandar\. Ábrelo en tu celular, compártelo por WhatsApp/],
      [archivo(mp4('mp42', pista('vide', 'hvc1'), pista('soun', 'mp4a')), 'a.mp4'), /compártelo por WhatsApp/],
      [archivo(t('GIF89a'), 'a.gif', 'image/gif'), /GIF/],
      [archivo(t('<svg xmlns="x"/>'), 'a.svg', 'image/svg+xml'), /no acepta ese tipo/],
      [archivo(t('<svg xmlns="x"/>'), 'a.svg', 'image/x'), /no acepta ese tipo/],
      [archivo(t('<html>'), 'a.html', 'text/html'), /no acepta ese tipo/],
      [archivo(junta([0x50, 0x4b, 3, 4]), 'a.zip'), /no acepta ese tipo/],
      [archivo(Uint8Array.of(0x7f, 0x45, 0), 'a.txt', 'text/plain'), /No parece un archivo de texto/],
      [archivo(junta(t('RIFF'), [0, 0, 0, 0], t('WAVE')), 'a.wav'), /WAV.*MP3/],
      [archivo(Uint8Array.of(0x1a, 0x45, 0xdf, 0xa3), 'a.webm', 'video/webm'), /compártelo por WhatsApp/],
    ];
    for (const [f, motivo] of casos) expect((await reconocer(f)) as { motivo: string }, f.name).toEqual({ motivo: expect.stringMatching(motivo) });
  });

  it('el límite de peso se dice con lo que pesa y lo que se acepta; una foto grande se achica', async () => {
    expect(await reconocer(grande(t('%PDF-'), 'a.pdf', 100))).toEqual({ motivo: 'Pesa 100 MB y WhatsApp acepta documentos de hasta 100 MB.' });
    expect(await reconocer(grande(t('ID3'), 'a.mp3', 16))).toMatchObject({ motivo: expect.stringContaining('audios de hasta 16 MB') });
    expect(await reconocer(grande(Uint8Array.of(0xff, 0xd8, 0xff), 'a.jpg', 9))).toMatchObject({ clase: 'image' });
  });

  it('un PNG que WhatsApp no aceptaría, y un HEIC, se marcan para rehacer', async () => {
    expect(await reconocer(archivo(png(8, 3), 'a.png'))).toMatchObject({ rehacer: true });
    expect(await reconocer(archivo(png(16, 2), 'a.png'))).toMatchObject({ rehacer: true });
    expect(await reconocer(archivo(png(8, 2), 'a.png'))).toMatchObject({ rehacer: false });
    expect(await reconocer(archivo(junta(caja('ftyp', t('heic'), new Uint8Array(4))), 'IMG_1.HEIC'))).toMatchObject({ clase: 'image', rehacer: true });
  });

  it('el peso se lee como en WhatsApp', () => {
    expect([500, 2048, 1.5 * 1024 * 1024, 42.4 * 1024 * 1024].map(pesoLegible)).toEqual(['500 B', '2 KB', '1.5 MB', '42 MB']);
  });
});
