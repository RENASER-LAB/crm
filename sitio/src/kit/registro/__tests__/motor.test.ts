import { describe, expect, it, vi } from 'vitest';
import { cuestionarioCorto } from '@rn/contratos';
import { crearMotor, CLAVE_PENDIENTES, ID_PRIVACIDAD } from '../motor';
import { config, entorno, plantilla, RESPUESTAS_OK, FIN } from './ayudas';

/** Avanza el cuestionario hasta el final con las respuestas dadas. */
async function completar(m: ReturnType<typeof crearMotor>, cambios: Record<string, string> = {}) {
  const r: Record<string, string> = { nombre: 'Ana Pérez', telefono: '987 654 321', ...RESPUESTAS_OK, ...cambios };
  for (;;) {
    for (const q of m.preguntas(m.paso)) if (r[q.id] !== undefined && m.respuestas[q.id] === undefined) m.poner(q.id, r[q.id]);
    if (m.esUltimo()) m.poner(ID_PRIVACIDAD, true);
    const res = await m.siguiente();
    if (res.tipo !== 'paso') return res;
  }
}

describe('navegación', () => {
  it('no avanza sin los datos obligatorios del paso', async () => {
    const { env } = entorno();
    const m = crearMotor(config(), env);
    const r = await m.siguiente();
    expect(r).toEqual({ tipo: 'errores', errores: { nombre: expect.any(String), telefono: expect.any(String) } });
    expect(m.paso).toBe(0);
  });

  it('avanza, vuelve atrás sin perder datos y se recupera tras recargar', async () => {
    const t = entorno();
    const m = crearMotor(config(), t.env);
    m.poner('nombre', 'Ana Pérez'); m.poner('telefono', '987654321');
    expect(await m.siguiente()).toEqual({ tipo: 'paso', paso: 1 });
    m.poner('consciente', 'Sí, completamente');
    expect(m.atras()).toBe(0);
    expect(m.respuestas.nombre).toBe('Ana Pérez');
    await m.siguiente();
    const recargado = crearMotor(config(), t.env); // mismo sessionStorage
    expect(recargado.paso).toBe(1);
    expect(recargado.respuestas.consciente).toBe('Sí, completamente');
    expect(recargado.registroId).toBe(m.registroId);
  });

  it('la pregunta de sesión solo aparece con más de una sesión', () => {
    const { env } = entorno();
    expect(crearMotor(config(), env).preguntas(0).map(q => q.id)).not.toContain('sesion');
    const dos = config({ sesiones: [{ id: 'aqp', etiqueta: 'A' }, { id: 'cus', etiqueta: 'C' }] });
    expect(crearMotor(dos, entorno().env).preguntas(0).map(q => q.id)).toContain('sesion');
  });
});

describe('validación', () => {
  it('WhatsApp de 9 dígitos y correo válido', async () => {
    const { env } = entorno();
    const m = crearMotor(config({ cuestionario: plantilla('alto-rendimiento') }), env);
    m.poner('nombre', 'Ana'); m.poner('telefono', '98765432'); m.poner('email', 'ana@'); m.poner('fuente', 'Por un anuncio');
    const r = await m.siguiente();
    expect(r.tipo).toBe('errores');
    if (r.tipo === 'errores') expect(Object.keys(r.errores).sort()).toEqual(['email', 'telefono']);
  });

  it('una opción que no existe no se acepta', async () => {
    const { env } = entorno();
    const m = crearMotor(config({ cuestionario: plantilla('alto-rendimiento') }), env);
    m.poner('nombre', 'Ana'); m.poner('telefono', '987654321'); m.poner('fuente', 'Inventada');
    const r = await m.siguiente();
    expect(r.tipo === 'errores' && r.errores.fuente).toBeTruthy();
  });

  it('la palabra clave se acepta sin tildes ni mayúsculas, y la privacidad es obligatoria', async () => {
    const { env } = entorno();
    const m = crearMotor(config(), env);
    m.poner('nombre', 'Ana'); m.poner('telefono', '987654321');
    await m.siguiente();
    for (const [k, v] of Object.entries(RESPUESTAS_OK)) m.poner(k, v);
    while (!m.esUltimo()) await m.siguiente();
    const r = await m.siguiente();
    expect(r.tipo === 'errores' && Object.keys(r.errores)).toEqual([ID_PRIVACIDAD]);
    m.poner('confirmacion', 'CONTESTARÉ X');
    m.poner(ID_PRIVACIDAD, true);
    const r2 = await m.siguiente();
    expect(r2.tipo === 'errores' && r2.errores.confirmacion).toContain('CONTESTARÉ');
  });
});

describe('calificación y Pixel', () => {
  it('calificado: Lead y CompleteRegistration con los mismos eventID que viajan en el envío', async () => {
    const t = entorno();
    const r = await completar(crearMotor(config(), t.env));
    expect(r).toMatchObject({ tipo: 'fin', calificado: true, destino: '/gracias/', envio: 'enviado' });
    const final = t.enviados.at(-1);
    expect(final).toMatchObject({ completo: true, calificado: true, paso: 9 });
    expect(t.pixel).toEqual([
      ['estandar', 'Lead', final.event_ids.lead],
      ['estandar', 'CompleteRegistration', final.event_ids.complete_registration],
      ['personalizado', 'Lead'],
    ]);
    expect(final.event_ids.lead).not.toBe(final.event_ids.complete_registration);
    expect(t.navegaciones).toEqual(['/gracias/']);
  });

  it('con filtro, una respuesta que descalifica no manda Lead y va al mensaje amable', async () => {
    const t = entorno();
    const r = await completar(crearMotor(config(), t.env), { compromiso: 'No, estoy en duda' });
    expect(r).toMatchObject({ tipo: 'fin', calificado: false, destino: '/gracias/?r=nc' });
    expect(t.enviados.at(-1)).toMatchObject({ completo: true, calificado: false, event_ids: {} });
    expect(t.pixel).toEqual([['personalizado', 'No_Calificado']]);
  });

  it('sin filtro, la misma respuesta califica', async () => {
    const t = entorno();
    const r = await completar(crearMotor(config({ filtro: false }), t.env), { compromiso: 'No, estoy en duda' });
    expect(r).toMatchObject({ tipo: 'fin', calificado: true });
    expect(t.pixel.map(p => p[1])).toContain('Lead');
  });

  it('el Pixel que falla no frena el registro', async () => {
    const t = entorno();
    t.env.pixel = { estandar: () => { throw new Error('sin fbq'); }, personalizado: () => {} };
    const r = await completar(crearMotor(config(), t.env));
    expect(r.tipo).toBe('fin');
    expect(t.warn).toHaveBeenCalled();
  });
});

describe('envíos', () => {
  it('manda el paso 1 una sola vez y el final, con el contrato completo', async () => {
    const t = entorno();
    const m = crearMotor(config(), t.env);
    m.poner('nombre', '  Ana Pérez '); m.poner('telefono', '987 654 321');
    await m.siguiente();
    m.atras(); await m.siguiente(); // volver y pasar de nuevo no repite el envío parcial
    expect(t.enviados).toHaveLength(1);
    expect(t.enviados[0]).toMatchObject({
      evento: 'alquimia-aqp-nov-2026', pagina: 'registro', version_cuestionario: 1, paso: 1, completo: false,
      calificado: null, puntaje: null, respuestas: { nombre: 'Ana Pérez', telefono: '51987654321' },
      utm: { source: 'facebook', campaign: 'alquimia' }, fbclid: 'abc123', fbp: 'fb.1.1700000000000.123', fbc: null, event_ids: {},
    });
    await completar(m);
    expect(t.enviados).toHaveLength(2);
    expect(t.enviados[1].registro_id).toBe(t.enviados[0].registro_id);
    expect(t.enviados[1].respuestas[ID_PRIVACIDAD]).toBe(true);
  });

  it('si falla, reintenta una vez y deja el envío pendiente; la próxima visita lo manda', async () => {
    const fallo = entorno({ fetch: vi.fn(async () => ({ ok: false, status: 500 })) });
    const r = await completar(crearMotor(config(), fallo.env));
    expect(r).toMatchObject({ tipo: 'fin', envio: 'pendiente', calificado: true });
    expect(fallo.env.fetch).toHaveBeenCalledTimes(4); // parcial ×2 y final ×2
    const pendientes = JSON.parse(fallo.env.local!.getItem(CLAVE_PENDIENTES)!);
    expect(pendientes.map((p: any) => p.completo)).toEqual([false, true]);

    const ok = entorno({ local: fallo.env.local });
    expect(await crearMotor(config(), ok.env).reintentarPendientes()).toBe(2);
    expect(ok.env.local!.getItem(CLAVE_PENDIENTES)).toBeNull();
  });

  it('modo demo: sin URL no se envía nada, pero el recorrido y el Pixel siguen', async () => {
    const t = entorno();
    const r = await completar(crearMotor(config({ registroUrl: '' }), t.env));
    expect(r).toMatchObject({ tipo: 'fin', envio: 'demo' });
    expect(t.env.fetch).not.toHaveBeenCalled();
    expect(t.info).toHaveBeenCalledWith(expect.stringContaining('Modo demo'), expect.anything());
    expect(t.pixel.map(p => p[1])).toContain('Lead');
  });

  it('el campo trampa lleno simula éxito sin enviar ni medir', async () => {
    const t = entorno();
    const m = crearMotor(config(), t.env);
    m.ponerTrampa('http://spam.example');
    const r = await completar(m);
    expect(r).toMatchObject({ tipo: 'fin', envio: 'ninguno' });
    expect(t.env.fetch).not.toHaveBeenCalled();
    expect(t.pixel).toEqual([]);
    expect(t.navegaciones).toEqual(['/gracias/']);
  });

  it('después del evento no acepta el envío', async () => {
    const t = entorno({ ahora: () => FIN + 1 });
    expect(await crearMotor(config(), t.env).siguiente()).toEqual({ tipo: 'pasado' });
  });
});

describe('modo corto', () => {
  it('un solo paso: sin envío parcial, sin filtro y con base en la ruta de gracias', async () => {
    const t = entorno();
    const m = crearMotor(config({ pagina: 'landing', cuestionario: cuestionarioCorto(false), filtro: false, base: '/alquimia/' }), t.env);
    m.poner('nombre', 'Ana'); m.poner('telefono', '987654321'); m.poner(ID_PRIVACIDAD, true);
    const r = await m.siguiente();
    expect(r).toMatchObject({ tipo: 'fin', calificado: true, destino: '/alquimia/gracias/' });
    expect(t.enviados).toHaveLength(1);
    expect(t.enviados[0]).toMatchObject({ pagina: 'landing', paso: 1, completo: true, calificado: true });
  });
});
