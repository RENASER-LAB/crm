import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  AVISO_VISTA_PREVIA,
  ConfigRegistro,
  correoValido,
  cuerpoIntake,
  iniciarRegistro,
  normalizarTelefono,
  telefonoValido,
  validar,
} from './registro';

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

describe('cuerpo del intake (contrato)', () => {
  const consentimiento = { version: 'v3', texto: 'Autorizo a RENASER…' };
  const datos = { nombre: 'Ana Quispe', correo: 'ana@correo.com', telefono: '+51999888777', sesion: 'Miércoles 16' };
  const sesion = { fecha: '2026-09-16', eventoSlug: 'renaser-week' };

  it('sin campaña sale idéntico al de siempre: las landings publicadas no cambian', () => {
    const cuerpo = cuerpoIntake({ consentimiento }, datos, sesion, '?utm_source=fb&utm_campaign=x&utm_content=y');
    // El cuerpo exacto de antes de campañas, campo por campo y en el mismo orden.
    expect(JSON.stringify(cuerpo)).toBe(
      JSON.stringify({
        eventoSlug: 'renaser-week',
        nombre: 'Ana Quispe',
        telefono: '+51999888777',
        email: 'ana@correo.com',
        dias: ['2026-09-16'],
        consentimiento: { aceptado: true, textoVersion: 'v3', textoAceptado: 'Autorizo a RENASER…', canalOrigen: 'LANDING' },
        origen: { utm_source: 'fb', ctwa_clid: null },
      }),
    );
  });

  it('sin utm_source en la URL sigue diciendo «landing»', () => {
    const cuerpo = cuerpoIntake({ consentimiento }, datos, sesion, '');
    expect(cuerpo['origen']).toEqual({ utm_source: 'landing', ctwa_clid: null });
  });

  it('con campaña añade el código, la versión y las UTM de la URL en origen', () => {
    const cuerpo = cuerpoIntake(
      { consentimiento, campana: { codigo: '7k2m9qxa', version: 2 } },
      datos,
      sesion,
      '?utm_source=meta&utm_campaign=riqueza&utm_content=hero-negro&ctwa_clid=abc',
    );
    expect(cuerpo['origen']).toEqual({
      utm_source: 'meta',
      ctwa_clid: 'abc',
      utm_campaign: 'riqueza',
      utm_content: 'hero-negro',
      campana: '7k2m9qxa',
      campana_version: 2,
    });
  });

  it('con campaña y sin UTM en la URL, las UTM van nulas', () => {
    const cuerpo = cuerpoIntake({ consentimiento, campana: { codigo: '7k2m9qxa', version: 1 } }, datos, sesion, '');
    expect(cuerpo['origen']).toMatchObject({ utm_campaign: null, utm_content: null, campana: '7k2m9qxa', campana_version: 1 });
  });
});

describe('modo vista previa', () => {
  afterEach(() => {
    document.body.innerHTML = '';
    vi.restoreAllMocks();
  });

  const config: ConfigRegistro = {
    apiBase: 'https://crm.example',
    baseEntrada: 'https://crm.example',
    sesiones: { 'Miércoles 16': { fecha: '2026-09-16', eventoSlug: 'renaser-week' } },
    consentimiento: { version: 'v3', texto: 'Autorizo' },
    prefijoPais: '+51',
    campana: { codigo: '7k2m9qxa', version: 1 },
    modo: 'vista-previa',
  };

  function pintarFormulario(conSelector = true): HTMLFormElement {
    document.body.innerHTML = `
      <form>
        <input id="fullname" value="Ana Quispe" />
        <input id="email" value="ana@correo.com" />
        <input id="phone" value="999888777" />
        ${conSelector ? '<select id="session"><option>Miércoles 16</option></select>' : ''}
        <button type="submit">Enviar</button>
      </form>`;
    return document.querySelector('form')!;
  }

  it('no registra a nadie: no hay fetch y avisa de que el registro está desactivado', () => {
    const fetch = vi.fn();
    vi.stubGlobal('fetch', fetch);
    const formulario = pintarFormulario();
    iniciarRegistro(config);
    (document.getElementById('renaser-consentimiento') as HTMLInputElement).checked = true;

    formulario.dispatchEvent(new Event('submit', { bubbles: true, cancelable: true }));

    expect(fetch).not.toHaveBeenCalled();
    expect(document.querySelector('.renaser-aviso')?.textContent).toBe(AVISO_VISTA_PREVIA);
    vi.unstubAllGlobals();
  });

  it('el aviso se ve desde el principio, sin tener que enviar', () => {
    pintarFormulario();
    iniciarRegistro(config);
    const aviso = document.querySelector<HTMLElement>('.renaser-aviso');
    expect(aviso?.hidden).toBe(false);
    expect(aviso?.textContent).toBe(AVISO_VISTA_PREVIA);
  });

  it('sin selector de sesión se conecta igual si la campaña tiene un solo día', () => {
    pintarFormulario(false);
    iniciarRegistro(config);
    expect(document.getElementById('renaser-consentimiento')).not.toBeNull();
  });
});
