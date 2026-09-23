import { describe, expect, it } from 'vitest';
import { ColumnaTablero } from '../../core/eventos/gestion-eventos';
import { momentoDe, repartir } from './evento-tablero';

describe('EventoTablero', () => {
  const col = (estado: ColumnaTablero['estado']): ColumnaTablero => ({ estado, etiqueta: estado, personas: [] });

  it('separa el recorrido de las salidas y respeta el orden aunque lleguen desordenadas', () => {
    const { recorrido, salidas } = repartir([col('BAJA'), col('ASISTIO'), col('REGISTRADO'), col('CANCELADO'), col('CONFIRMADO')]);
    expect(recorrido.map((c) => c.estado)).toEqual(['REGISTRADO', 'CONFIRMADO', 'ASISTIO']);
    expect(salidas.map((c) => c.estado)).toEqual(['CANCELADO', 'BAJA']);
  });

  it.each([
    [0, 'al registrarse'],
    [-1440, '24 h antes'],
    [120, '2 h después'],
  ])('offset %i se lee «%s»', (offset, texto) => {
    expect(momentoDe(offset)).toBe(texto);
  });
});
