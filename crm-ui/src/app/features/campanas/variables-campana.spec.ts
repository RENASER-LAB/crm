import { describe, expect, it } from 'vitest';
import { campanaDePrueba } from '../../core/campanas/campanas-prueba';
import { resumenFaltan, variablesDe } from './variables-campana';

const estados = (vs: ReturnType<typeof variablesDe>) => Object.fromEntries(vs.map((v) => [v.clave, v.estado]));

describe('Variables de la campaña', () => {
  it('presencial gratis: fecha, lugar y cupos listos; falta la frase de entrada', () => {
    const vs = variablesDe(campanaDePrueba({ acceso: 'GRATIS', modalidad: 'PRESENCIAL', cupos: 80 }));
    expect(estados(vs)).toEqual({ fecha: 'lista', lugar: 'lista', cupos: 'lista', frase: 'falta' });
    expect(vs.find((v) => v.clave === 'cupos')?.detalle).toBe('80 personas');
    expect(resumenFaltan(vs)).toBe('Falta: frase de entrada');
  });

  it('virtual: en vez del lugar se pide el enlace de la sesión; con Mixta, las dos cosas', () => {
    const dia = campanaDePrueba().dias![0];
    const sinEnlace = variablesDe(campanaDePrueba({ modalidad: 'VIRTUAL', dias: [dia] }));
    expect(sinEnlace.find((v) => v.clave === 'lugar')).toMatchObject({ nombre: 'Enlace de la sesión', estado: 'falta' });
    const conEnlace = variablesDe(campanaDePrueba({ modalidad: 'VIRTUAL', dias: [{ ...dia, enlaceVirtual: 'https://zoom.us/j/1' }] }));
    expect(conEnlace.find((v) => v.clave === 'lugar')?.estado).toBe('lista');
    const mixta = variablesDe(campanaDePrueba({ modalidad: 'MIXTA', dias: [{ ...dia, sede: 'Hotel' }] }));
    expect(mixta.find((v) => v.clave === 'lugar')).toMatchObject({ nombre: 'Lugar y enlace', estado: 'falta' });
  });

  it('el precio solo se pide si es de pago', () => {
    expect(variablesDe(campanaDePrueba({ acceso: 'GRATIS' })).some((v) => v.clave === 'precio')).toBe(false);
    const pago = variablesDe(campanaDePrueba({ acceso: 'PAGO', precio: null }));
    expect(pago.find((v) => v.clave === 'precio')?.estado).toBe('falta');
    expect(variablesDe(campanaDePrueba({ acceso: 'PAGO', precio: 150 })).find((v) => v.clave === 'precio')?.detalle).toBe('S/ 150');
  });

  it('sin fechas falta la fecha; sin cupos dice «sin límite»', () => {
    const vs = variablesDe(campanaDePrueba({ dias: [], cupos: null }));
    expect(estados(vs)['fecha']).toBe('falta');
    expect(vs.find((v) => v.clave === 'cupos')?.detalle).toBe('Sin límite');
  });

  it('imágenes y grupo salen solo si se pudieron saber, y cada falta lleva a su lugar', () => {
    expect(variablesDe(campanaDePrueba()).map((v) => v.clave)).not.toContain('grupo');
    const vs = variablesDe(campanaDePrueba({ saludoWa: 'Hola, quiero ir' }), { flyerListo: false, bienvenidaConImagen: true, grupo: false });
    expect(vs.find((v) => v.clave === 'imagenes')).toMatchObject({ estado: 'lista', detalle: 'Bienvenida' });
    expect(vs.find((v) => v.clave === 'grupo')).toMatchObject({ estado: 'falta', destino: 'grupo' });
    expect(vs.find((v) => v.clave === 'frase')).toMatchObject({ estado: 'lista', destino: 'frase' });
    expect(vs.find((v) => v.clave === 'fecha')?.destino).toBe('editar');
    expect(resumenFaltan(vs)).toBe('Falta: grupo de whatsapp');
    expect(resumenFaltan(variablesDe(campanaDePrueba({ saludoWa: 'x' })))).toBeNull();
  });
});
