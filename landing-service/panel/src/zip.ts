import { createWriteStream } from 'node:fs';
import { ZipArchive } from 'archiver';

/** Comprime una carpeta en un .zip (el contenido queda en la raíz del zip). */
export function comprimir(carpeta: string, destino: string): Promise<void> {
  return new Promise((resolve, reject) => {
    const out = createWriteStream(destino);
    const zip = new ZipArchive({ zlib: { level: 9 } });
    out.on('close', () => resolve());
    zip.on('error', reject);
    zip.pipe(out);
    zip.directory(carpeta, false);
    void zip.finalize();
  });
}
