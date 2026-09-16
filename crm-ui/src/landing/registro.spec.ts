import { describe, expect, it } from 'vitest';
import { correoValido, normalizarTelefono, telefonoValido, validar } from './registro';

const PE = '+51';

describe('normalización del teléfono', () => {
  it('acepta las formas en que de verdad se escribe un móvil peruano', () => {
    const esperado = '+51999888777';

    for (const escrito of [
      '999888777',
      '999 888 777',
      '999-888-777',
      '+51 999 888 777',
      '+51999888777',
      '51999888777',
      '0051999888777',
      '(+51) 999-888-777',
      ' 999 888 777 ',
    ]) {
      expect(normalizarTelefono(escrito, PE), escrito).toBe(esperado);
    }
  });

  it('quita el cero de marcación nacional', () => {
    expect(normalizarTelefono('0999888777', PE)).toBe('+51999888777');
  });

  it('respeta un número de otro país escrito con +', () => {
    expect(normalizarTelefono('+34 600 123 456', PE)).toBe('+34600123456');
    expect(normalizarTelefono('+1 415 555 0123', PE)).toBe('+14155550123');
  });

  it('un campo vacío o sin dígitos no inventa un prefijo', () => {
    expect(normalizarTelefono('', PE)).toBe('');
    expect(normalizarTelefono('   ', PE)).toBe('');
    expect(normalizarTelefono('no tengo', PE)).toBe('');
  });
});

describe('validez E.164', () => {
  it('acepta un móvil peruano normalizado', () => {
    expect(telefonoValido('+51999888777')).toBe(true);
  });

  it('rechaza lo que el backend rechazaría', () => {
    for (const malo of ['', '+51', '999888777', '+510', '+5199988877712345', '+51 999888777']) {
      expect(telefonoValido(malo), malo).toBe(false);
    }
  });
});

describe('validez del correo', () => {
  it('acepta un correo normal', () => {
    expect(correoValido('ana.quispe@gmail.com')).toBe(true);
    expect(correoValido('a@b.pe')).toBe(true);
  });

  it('rechaza lo que se escribe mal a menudo', () => {
    for (const malo of ['ana@gmail', 'ana gmail.com', '@gmail.com', 'ana@.com', '']) {
      expect(correoValido(malo), malo).toBe(false);
    }
  });
});

describe('validación del formulario', () => {
  const bueno = {
    nombre: 'Ana Quispe',
    correo: 'ana@correo.com',
    telefono: '+51999888777',
    sesion: 'Poder Creador — Sábado 19',
  };

  it('con todo correcto y la casilla marcada no hay problema', () => {
    expect(validar(bueno, true)).toBeNull();
  });

  it('sin consentimiento no deja enviar: es lo que el CRM rechazaría con 422', () => {
    expect(validar(bueno, false)).toContain('casilla');
  });

  it('pide cada campo que falta', () => {
    expect(validar({ ...bueno, nombre: 'An' }, true)).toContain('nombre');
    expect(validar({ ...bueno, correo: 'x' }, true)).toContain('correo');
    expect(validar({ ...bueno, telefono: '999888777' }, true)).toContain('número');
    expect(validar({ ...bueno, sesion: '' }, true)).toContain('sesión');
  });

  it('avisa del teléfono antes que del consentimiento: primero lo corregible', () => {
    // Si se avisara del consentimiento primero, la persona marca la casilla,
    // reenvía y recibe un segundo error. Un error por intento.
    expect(validar({ ...bueno, telefono: 'x' }, false)).toContain('número');
  });
});
