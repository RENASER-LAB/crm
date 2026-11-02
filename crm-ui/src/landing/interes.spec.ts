import { describe, expect, it, vi } from 'vitest';
import {
  CLAVE_ALMACEN,
  ConfigInteres,
  cuerpoInteres,
  ESPERA_MS,
  EntornoInteres,
  LecturaActual,
  SeguimientoDeInteres,
} from './interes';

const CONFIG: ConfigInteres = {
  apiBase: 'https://crm.prueba/',
  consentimiento: { version: '2026-11-v1', texto: 'Autorizo…' },
  sesiones: {
    'Sábado 15': { fecha: '2026-11-15', eventoSlug: 'riqueza-15' },
    'Domingo 16': { fecha: '2026-11-16', eventoSlug: 'riqueza-16' },
  },
};

const LISTA: LecturaActual = { nombre: 'Ana Pérez', telefono: '+51999888777', sesion: '', casillaMarcada: true };
const valido = (t: string): boolean => /^\+[1-9]\d{7,14}$/.test(t);

/** Un entorno de mentira: el tiempo avanza a mano y todo lo que sale se anota. */
function montar(opciones: { lectura?: () => LecturaActual; respuesta?: () => Promise<Response>; sinAlmacen?: boolean } = {}) {
  let lectura = LISTA;
  let pendiente: { accion: () => void; ms: number } | null = null;
  const llamadas: Array<{ url: string; init: RequestInit }> = [];
  const guardado = new Map<string, string>();
  const pixel = vi.fn();
  const entorno: EntornoInteres = {
    fetch: (url, init) => {
      llamadas.push({ url, init });
      return opciones.respuesta
        ? opciones.respuesta()
        : Promise.resolve(new Response(JSON.stringify({ clave: 'clave-1' }), { status: init.method === 'PUT' ? 202 : 204 }));
    },
    almacen: opciones.sinAlmacen
      ? {
          getItem: () => {
            throw new Error('bloqueado');
          },
          setItem: () => {
            throw new Error('bloqueado');
          },
          removeItem: () => {
            throw new Error('bloqueado');
          },
        }
      : {
          getItem: (k) => guardado.get(k) ?? null,
          setItem: (k, v) => void guardado.set(k, v),
          removeItem: (k) => void guardado.delete(k),
        },
    pixel,
    programar: (accion, ms) => {
      pendiente = { accion, ms };
      return 1;
    },
    cancelar: () => {
      pendiente = null;
    },
    busqueda: '?utm_source=meta&utm_campaign=nov',
  };
  const seguimiento = new SeguimientoDeInteres(CONFIG, () => (opciones.lectura ? opciones.lectura() : lectura), valido, entorno);
  return {
    seguimiento,
    llamadas,
    guardado,
    pixel,
    cambiar: (l: Partial<LecturaActual>) => (lectura = { ...lectura, ...l }),
    dispararEspera: async () => {
      const p = pendiente;
      pendiente = null;
      p?.accion();
      await new Promise((r) => setTimeout(r, 0));
    },
    hayEspera: () => pendiente,
  };
}

describe('cuerpo de PUT /api/interesados', () => {
  it('sin sesión elegida es DATOS y va al primer evento de la landing', () => {
    const c = cuerpoInteres(CONFIG, LISTA, null, 'riqueza-15', null, '?utm_source=meta');
    expect(c).toMatchObject({ eventoSlug: 'riqueza-15', etapa: 'DATOS', telefono: '+51999888777' });
    expect(c['dia']).toBeUndefined();
    expect(c['clave']).toBeUndefined();
    expect(c['consentimiento']).toEqual({ aceptado: true, textoVersion: '2026-11-v1', textoAceptado: 'Autorizo…' });
  });

  it('con sesión es DIA con su evento y su día, y lleva la clave y la campaña', () => {
    const c = cuerpoInteres({ ...CONFIG, campana: { codigo: 'ab12', version: 3 } }, LISTA, CONFIG.sesiones['Domingo 16'], 'x', 'k1', '?utm_source=meta');
    expect(c).toMatchObject({ eventoSlug: 'riqueza-16', etapa: 'DIA', dia: '2026-11-16', clave: 'k1' });
    expect((c['origen'] as Record<string, unknown>)['campana']).toBe('ab12');
    expect((c['origen'] as Record<string, unknown>)['utm_source']).toBe('meta');
  });
});

describe('seguimiento del interés', () => {
  it('con nombre, celular válido y casilla avisa 1,5 s después de que deja de escribir', async () => {
    const m = montar();
    m.seguimiento.alCambiar();
    expect(m.hayEspera()?.ms).toBe(ESPERA_MS);
    expect(m.llamadas).toHaveLength(0);
    await m.dispararEspera();
    expect(m.llamadas).toHaveLength(1);
    expect(m.llamadas[0].url).toBe('https://crm.prueba/api/interesados');
    expect(m.llamadas[0].init.method).toBe('PUT');
    expect(JSON.parse(String(m.llamadas[0].init.body))).toMatchObject({ etapa: 'DATOS', eventoSlug: 'riqueza-15' });
    expect(m.guardado.get(CLAVE_ALMACEN)).toBe('clave-1');
  });

  it('cada tecla reinicia la espera y no avisa mientras siga escribiendo', () => {
    const m = montar();
    m.seguimiento.alCambiar();
    m.seguimiento.alCambiar();
    expect(m.llamadas).toHaveLength(0);
    expect(m.hayEspera()).not.toBeNull();
  });

  it('al elegir un día avisa DIA con ese evento y reusa la clave', async () => {
    const m = montar();
    m.seguimiento.alCambiar();
    await m.dispararEspera();
    m.cambiar({ sesion: 'Sábado 15' });
    m.seguimiento.alCambiar();
    await m.dispararEspera();
    expect(m.llamadas).toHaveLength(2);
    expect(JSON.parse(String(m.llamadas[1].init.body))).toMatchObject({ etapa: 'DIA', dia: '2026-11-15', clave: 'clave-1' });
  });

  it('sin casilla, sin nombre o con celular inválido no avisa nada', async () => {
    for (const mala of [{ casillaMarcada: false }, { nombre: 'An' }, { telefono: '+51123' }, { telefono: '' }]) {
      const m = montar();
      m.cambiar(mala);
      m.seguimiento.alCambiar();
      expect(m.hayEspera()).toBeNull();
      expect(m.llamadas).toHaveLength(0);
    }
  });

  it('al desmarcar la casilla retira con la clave guardada y la olvida', async () => {
    const m = montar();
    m.seguimiento.alCambiar();
    await m.dispararEspera();
    m.cambiar({ casillaMarcada: false });
    m.seguimiento.alCambiar();
    await new Promise((r) => setTimeout(r, 0));
    expect(m.llamadas[1].init.method).toBe('DELETE');
    expect(m.llamadas[1].url).toBe('https://crm.prueba/api/interesados/clave-1');
    expect(m.guardado.has(CLAVE_ALMACEN)).toBe(false);
    expect(m.hayEspera()).toBeNull();
  });

  it('desmarcar sin haber guardado nada no llama a nadie', async () => {
    const m = montar();
    m.cambiar({ casillaMarcada: false });
    m.seguimiento.alCambiar();
    await new Promise((r) => setTimeout(r, 0));
    expect(m.llamadas).toHaveLength(0);
  });

  it('avisa Lead al pixel una sola vez', async () => {
    const m = montar();
    m.seguimiento.alCambiar();
    await m.dispararEspera();
    m.cambiar({ sesion: 'Sábado 15' });
    m.seguimiento.alCambiar();
    await m.dispararEspera();
    expect(m.pixel).toHaveBeenCalledTimes(1);
    expect(m.pixel).toHaveBeenCalledWith('track', 'Lead');
  });

  it('un error de red, del almacenamiento o del pixel nunca lanza', async () => {
    const m = montar({ respuesta: () => Promise.reject(new Error('sin red')), sinAlmacen: true });
    m.seguimiento.alCambiar();
    await expect(m.dispararEspera()).resolves.toBeUndefined();
    m.cambiar({ casillaMarcada: false });
    expect(() => m.seguimiento.alCambiar()).not.toThrow();

    const roto = montar();
    roto.pixel.mockImplementation(() => {
      throw new Error('fbq roto');
    });
    roto.seguimiento.alCambiar();
    await expect(roto.dispararEspera()).resolves.toBeUndefined();
  });

  it('una respuesta con error no guarda clave ni avisa Lead', async () => {
    const m = montar({ respuesta: () => Promise.resolve(new Response('{}', { status: 422 })) });
    m.seguimiento.alCambiar();
    await m.dispararEspera();
    expect(m.guardado.has(CLAVE_ALMACEN)).toBe(false);
    expect(m.pixel).not.toHaveBeenCalled();
  });

  it('al pulsar Registrarme se calla, y vuelve si el registro falla', async () => {
    const m = montar();
    m.seguimiento.alCambiar();
    m.seguimiento.detener();
    expect(m.hayEspera()).toBeNull();
    m.seguimiento.alCambiar();
    expect(m.hayEspera()).toBeNull();
    m.seguimiento.reanudar();
    m.seguimiento.alCambiar();
    expect(m.hayEspera()).not.toBeNull();
  });

  it('retoma la clave que dejó la misma visita en sessionStorage', async () => {
    const m = montar();
    m.guardado.set(CLAVE_ALMACEN, 'previa');
    const otro = new SeguimientoDeInteres(CONFIG, () => ({ ...LISTA, casillaMarcada: false }), valido, {
      fetch: (url, init) => {
        m.llamadas.push({ url, init });
        return Promise.resolve(new Response(null, { status: 204 }));
      },
      almacen: { getItem: (k) => m.guardado.get(k) ?? null, setItem: () => {}, removeItem: () => {} },
      pixel: undefined,
      programar: () => 1,
      cancelar: () => {},
      busqueda: '',
    });
    otro.alCambiar();
    await new Promise((r) => setTimeout(r, 0));
    expect(m.llamadas[0].url).toContain('/api/interesados/previa');
  });
});
