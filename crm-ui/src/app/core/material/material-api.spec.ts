import { HttpErrorResponse } from '@angular/common/http';
import { describe, expect, it } from 'vitest';
import { errorDeArchivo, errorDeDatos, errorDeMaterial, pesoLegible, tipoDeArchivo } from './material-api';

const TOPES = { maxImagenMb: 2, maxAudioMb: 16, maxVideoMb: 16, maxPdfMb: 100, textoEnvio: null };
const archivo = (type: string, mb: number) => ({ type, size: mb * 1024 * 1024 });

describe('Material de la marca (spec 040, C6)', () => {
  it('reconoce el tipo por el formato que admite WhatsApp', () => {
    expect(tipoDeArchivo({ type: 'image/png' })).toBe('IMAGEN');
    expect(tipoDeArchivo({ type: 'video/3gpp' })).toBe('VIDEO');
    expect(tipoDeArchivo({ type: 'audio/amr' })).toBe('AUDIO');
    expect(tipoDeArchivo({ type: 'application/pdf' })).toBe('PDF');
    expect(tipoDeArchivo({ type: 'image/gif' })).toBeNull();
  });

  it('rechaza en llano un formato no admitido o un archivo sobre el tope de la marca', () => {
    expect(errorDeArchivo(archivo('image/gif', 1), TOPES)).toContain('no se puede enviar por WhatsApp');
    expect(errorDeArchivo(archivo('image/png', 3), TOPES)).toBe('Ese archivo pesa más de 2 MB, el tope de esta marca para imagen.');
    expect(errorDeArchivo(archivo('image/png', 2), TOPES)).toBeNull();
    expect(errorDeArchivo(archivo('application/pdf', 50), TOPES)).toBeNull();
  });

  it('valida nombre, palabras clave (máx. 20, de 2 a 40 letras) y que el enlace sea https', () => {
    const base = { tipo: 'PDF' as const, nombre: 'Ficha', palabras: ['ficha'] };
    expect(errorDeDatos(base)).toBeNull();
    expect(errorDeDatos({ ...base, nombre: '  ' })).toContain('nombre');
    expect(errorDeDatos({ ...base, palabras: Array.from({ length: 21 }, (_, i) => `palabra${i}`) })).toContain('20 palabras');
    expect(errorDeDatos({ ...base, palabras: ['a'] })).toContain('de 2 a 40');
    expect(errorDeDatos({ tipo: 'ENLACE', nombre: 'Web', palabras: [], enlaceUrl: 'http://x.pe' })).toContain('https://');
    expect(errorDeDatos({ tipo: 'ENLACE', nombre: 'Web', palabras: [], enlaceUrl: 'https://x.pe' })).toBeNull();
  });

  it('dice el peso y traduce los rechazos del CRM', () => {
    expect(pesoLegible(2.5 * 1024 * 1024)).toBe('2.5 MB');
    expect(pesoLegible(300)).toBe('1 KB');
    const e = (status: number, code: string, message?: string) => new HttpErrorResponse({ status, error: { code, message } });
    expect(errorDeMaterial(e(409, 'marca_archivada'))).toContain('archivada');
    expect(errorDeMaterial(e(400, 'archivo_invalido'))).toContain('no sirve para WhatsApp');
    expect(errorDeMaterial(e(422, 'otro', 'Tope sobre el techo'))).toBe('Tope sobre el techo');
    expect(errorDeMaterial(new Error('x'))).toContain('Revisa la conexión');
  });
});
