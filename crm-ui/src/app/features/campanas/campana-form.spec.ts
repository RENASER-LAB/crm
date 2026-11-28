import { describe, expect, it } from 'vitest';
import { campanaDePrueba } from '../../core/campanas/campanas-prueba';
import { DiaDetalle } from '../../core/eventos/gestion-eventos';
import { FormularioCampana, compartidoCon, cuerpoDe, cuerpoEditar, diasSinCambios, erroresDe, formularioDe, formularioVacio, sedesDistintas } from './campana-form';

const HOY = '2026-10-01';

function con(cambios: Partial<FormularioCampana>): FormularioCampana {
  return { ...formularioVacio(), nombre: 'Riqueza', ...cambios };
}

describe('Formulario de campaña · errores', () => {
  it('uno bien rellenado no tiene errores', () => {
    const f = con({});
    f.fechas[0].fecha = '2026-10-02';
    expect(erroresDe(f, HOY).total).toBe(0);
  });

  it('cada fila dice su propio error', () => {
    const f = con({});
    const [a] = f.fechas;
    const b = { ...a, clave: 'b', fecha: '2026-09-30' };
    const c = { ...a, clave: 'c', fecha: '2026-10-05', inicio: '20:00', fin: '19:00' };
    const e = erroresDe({ ...f, fechas: [a, b, c] }, HOY);
    expect(e.fechas[a.clave]).toBe('Elige la fecha.');
    expect(e.fechas['b']).toBe('Esa fecha ya pasó.');
    expect(e.fechas['c']).toBe('La hora de fin tiene que ser después del inicio.');
    expect(e.total).toBe(3);
  });

  it('una fecha ya guardada sí puede estar en el pasado', () => {
    const f = con({});
    f.fechas[0] = { ...f.fechas[0], id: 'd1', fecha: '2026-09-16' };
    expect(erroresDe(f, HOY).total).toBe(0);
  });

  it('sin nombre, sin fechas, misma fecha y hora dos veces, o un enlace sin https', () => {
    const fila = { ...formularioVacio().fechas[0], fecha: '2026-10-02' };
    const e = erroresDe(con({ nombre: ' ', fechas: [fila, { ...fila, clave: 'x' }], mapsUrl: 'maps.google.com' }), HOY);
    expect(e.nombre).toBe('Ponle un nombre a la campaña.');
    expect(e.fechas['x']).toBe('Esta fecha y hora ya está en la lista.');
    expect(e.mapsUrl).toContain('https://');
    expect(erroresDe(con({ fechas: [] }), HOY).sinFechas).toBe('Añade al menos una fecha.');
  });
});

describe('Formulario de campaña · cuerpo', () => {
  it('el lugar va en cada día, los días en orden y solo los guardados llevan id', () => {
    const f = con({ sede: ' Hotel Libertador ', direccion: '', mapsUrl: '' });
    const a = { ...f.fechas[0], fecha: '2026-10-05' };
    const b = { ...f.fechas[0], clave: 'b', id: 'd9', fecha: '2026-10-02' };
    expect(cuerpoDe({ ...f, fechas: [a, b] }, { saludoWa: null })).toEqual({
      nombre: 'Riqueza',
      saludoWa: null,
      dias: [
        { id: 'd9', fecha: '2026-10-02', inicio: '18:00', fin: '21:00', sede: 'Hotel Libertador', direccion: null, mapsUrl: null },
        { fecha: '2026-10-05', inicio: '18:00', fin: '21:00', sede: 'Hotel Libertador', direccion: null, mapsUrl: null },
      ],
    });
  });

  it('editar arranca con las fechas y el lugar de la campaña', () => {
    const f = formularioDe(campanaDePrueba());
    expect(f.fechas.map((d) => [d.id, d.fecha, d.inicio, d.fin, d.inscritos])).toEqual([['d16', '2026-09-16', '19:00', '22:00', 3]]);
    expect(f.sede).toBe('Hotel Libertador');
    expect(f.mapsUrl).toBe('https://maps.app.goo.gl/abc');
  });

  it('una campaña de antes, sin fechas propias, arranca con su día del evento', () => {
    const dia: DiaDetalle = { id: 'd16', fecha: '2026-09-16', inicio: '19:00', fin: '22:00', inscritos: 0 };
    const f = formularioDe(campanaDePrueba({ dias: undefined, diaEventoId: 'd16' }), [dia]);
    expect(f.fechas).toHaveLength(1);
    expect(f.fechas[0].id).toBe('d16');
    expect(formularioDe(campanaDePrueba({ dias: [], diaEventoId: null })).fechas[0].fecha).toBe('');
  });

  it('guardar solo el saludo manda los días tal cual', () => {
    const c = campanaDePrueba();
    expect(diasSinCambios(c.dias!)).toEqual([
      { id: 'd16', fecha: '2026-09-16', inicio: '19:00', fin: '22:00', sede: 'Hotel Libertador', direccion: 'Calle Bolívar 105', mapsUrl: 'https://maps.app.goo.gl/abc' },
    ]);
  });

  it('avisa cuando las fechas tenían sedes distintas', () => {
    const [d] = campanaDePrueba().dias!;
    expect(sedesDistintas({ dias: [d, { ...d, id: 'x' }] })).toBe(false);
    expect(sedesDistintas({ dias: [d, { ...d, id: 'x', sede: 'Cusco' }] })).toBe(true);
  });
});

describe('Formulario de campaña · enlace de la sesión (spec 039)', () => {
  const conFecha = (c: Partial<FormularioCampana>): FormularioCampana => {
    const f = con(c);
    f.fechas[0].fecha = '2026-10-02';
    return f;
  };

  it('con Presencial no viaja ni se valida; con Virtual o Mixta viaja en cada día y vacío lo borra', () => {
    const presencial = cuerpoDe(conFecha({ enlaceVirtual: 'https://zoom.us/j/1' }));
    expect(presencial.dias![0]).not.toHaveProperty('enlaceVirtual');
    expect(erroresDe(conFecha({ enlaceVirtual: 'sin https' }), HOY).enlaceVirtual).toBeNull();

    const virtual = cuerpoDe(conFecha({ modalidad: 'VIRTUAL', enlaceVirtual: ' https://zoom.us/j/1 ' }));
    expect(virtual.dias![0].enlaceVirtual).toBe('https://zoom.us/j/1');
    expect(cuerpoDe(conFecha({ modalidad: 'MIXTA', enlaceVirtual: '' })).dias![0].enlaceVirtual).toBeNull();
  });

  it('pide https, sin espacios y hasta 500 letras', () => {
    const virtual = (e: string) => erroresDe(conFecha({ modalidad: 'VIRTUAL', enlaceVirtual: e }), HOY);
    expect(virtual('meet.google.com/abc').enlaceVirtual).toContain('https://');
    expect(virtual('https://zoom.us/j/1 2').enlaceVirtual).toContain('espacios');
    expect(virtual('https://x.pe/' + 'a'.repeat(500)).enlaceVirtual).toContain('500');
    expect(virtual('https://zoom.us/j/1').enlaceVirtual).toBeNull();
    expect(virtual('').total).toBe(0);
  });

  it('editar arranca con el enlace guardado y avisa de las campañas que comparten el día', () => {
    const c = campanaDePrueba({ modalidad: 'VIRTUAL', dias: [{ ...campanaDePrueba().dias![0], enlaceVirtual: 'https://zoom.us/j/9', compartidoCon: ['Lima · octubre'] }] });
    expect(formularioDe(c).enlaceVirtual).toBe('https://zoom.us/j/9');
    expect(compartidoCon(c)).toEqual(['Lima · octubre']);
    expect(compartidoCon(campanaDePrueba())).toEqual([]);
  });
});

describe('Formulario de campaña · marcar como cliente al pagar (spec 040)', () => {
  it('en una campaña de pago viaja la opción, activada por defecto; en una gratuita no viaja', () => {
    expect(formularioVacio().marcarCliente).toBe(true);
    expect(cuerpoEditar(con({ acceso: 'PAGO', precio: '50', modoCobro: 'CRM' }), 3)).toMatchObject({ marcarClienteAlPagar: true });
    expect(cuerpoEditar(con({ acceso: 'PAGO', precio: '50', modoCobro: 'CRM', marcarCliente: false }), 3)).toMatchObject({ marcarClienteAlPagar: false });
    expect('marcarClienteAlPagar' in cuerpoEditar(con({ acceso: 'GRATIS' }), 3)).toBe(false);
  });

  it('editar parte de lo guardado; sin valor guardado, activada solo si es de pago', () => {
    const base = campanaDePrueba();
    expect(formularioDe({ ...base, acceso: 'PAGO', marcarClienteAlPagar: false }).marcarCliente).toBe(false);
    expect(formularioDe({ ...base, acceso: 'PAGO' }).marcarCliente).toBe(true);
    expect(formularioDe({ ...base, acceso: 'GRATIS' }).marcarCliente).toBe(false);
  });
});
