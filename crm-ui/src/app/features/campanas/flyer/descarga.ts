import { InjectionToken } from '@angular/core';
import type { Foco, Formato } from '../../../core/api/models';
import { exportarPng } from './exportar-png';
import type { FocoFoto, FormatoFlyer } from './plantilla';

/** Compone el PNG de un SVG. Inyectable: en las pruebas no hay letras ni lienzo. */
export const EXPORTAR_PNG = new InjectionToken<(svg: string) => Promise<Blob>>('EXPORTAR_PNG', {
  providedIn: 'root',
  factory: () => (svg: string) => exportarPng(svg),
});

/** Le da el archivo a la persona. Inyectable: en las pruebas no hay descargas. */
export const GUARDAR_ARCHIVO = new InjectionToken<(archivo: Blob, nombre: string) => void>(
  'GUARDAR_ARCHIVO',
  {
    providedIn: 'root',
    factory: () => (archivo: Blob, nombre: string) => {
      const url = URL.createObjectURL(archivo);
      const a = document.createElement('a');
      a.href = url;
      a.download = nombre;
      a.click();
      setTimeout(() => URL.revokeObjectURL(url), 5000);
    },
  },
);

export const FORMATOS: { id: FormatoFlyer; nombre: string; medidas: string }[] = [
  { id: 'vertical', nombre: 'Vertical', medidas: '1080 × 1350' },
  { id: 'cuadrado', nombre: 'Cuadrado', medidas: '1080 × 1080' },
  { id: 'historia', nombre: 'Historia', medidas: '1080 × 1920' },
];

/** Del formato de la plantilla al del contrato. */
export function formatoDeApi(f: FormatoFlyer): Formato {
  return f.toUpperCase() as Formato;
}

/** Del encuadre del contrato al de la plantilla. */
export function focoDePlantilla(f: Foco | undefined): FocoFoto {
  return f === 'IZQUIERDA' ? 'izquierda' : f === 'DERECHA' ? 'derecha' : 'centro';
}

/** «flyer-sabado-26-v4-historia.png»: la campaña sin tildes ni signos, la versión y el formato. */
export function nombreDeArchivo(
  campana: string | undefined,
  numero: number | undefined,
  formato: FormatoFlyer,
): string {
  const base =
    (campana ?? 'campana')
      .normalize('NFD')
      .replace(/[̀-ͯ]/g, '')
      .toLowerCase()
      .replace(/[^a-z0-9]+/g, '-')
      .replace(/^-+|-+$/g, '') || 'campana';
  return `flyer-${base}-v${numero ?? 0}-${formato}.png`;
}
