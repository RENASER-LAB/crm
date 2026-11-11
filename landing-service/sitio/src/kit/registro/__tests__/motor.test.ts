import { describe, expect, it, vi } from 'vitest';
import { cuestionarioCorto } from '@rn/contratos';
import { crearMotor, CLAVE_PENDIENTES, ID_PRIVACIDAD, marcaDePrueba } from '../motor';
import { almacen, config, entorno, plantilla, RESPUESTAS_OK, FIN } from './ayudas';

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

  it('avisa las etapas del embudo: cada paso terminado, el registro y si calificó', async () => {
    const t = entorno();
    const m = crearMotor(config(), t.env);
    await completar(m);
    expect(t.etapas).toEqual([...Array.from({ length: m.total - 1 }, (_, i) => `paso:${i + 1}`), 'registro', 'califico']);
    const nc = entorno();
    await completar(crearMotor(config(), nc.env), { compromiso: 'No, estoy en duda' });
    expect(nc.etapas.slice(-2)).toEqual([`paso:${m.total - 1}`, 'registro']);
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

describe('CRM', () => {
  const CRM = { url: 'https://crm.example/api/intake', evento: 'alto-rendimiento', requierePago: false, textoVersion: 'landing-abc', textoAceptado: 'Acepto la política de privacidad y que me contacten por WhatsApp sobre este evento.' };
  /** fetch que guarda a qué URL fue cada envío y responde lo que diga `estado`. */
  function conUrl(estado: (url: string) => number = () => 200) {
    const llamadas: { url: string; body: any }[] = [];
    const t = entorno({ fetch: vi.fn(async (u: string, i: RequestInit) => { llamadas.push({ url: u, body: JSON.parse(String(i.body)) }); const s = estado(u); return { ok: s < 400, status: s }; }) });
    return { ...t, llamadas, alCrm: () => llamadas.filter(x => x.url === CRM.url).map(x => x.body) };
  }

  it('quien califica también va al CRM, con su consentimiento y en el formato de /api/intake', async () => {
    const t = conUrl();
    await completar(crearMotor(config({ crm: CRM }), t.env));
    expect(t.alCrm()).toEqual([{
      eventoSlug: 'alto-rendimiento', nombre: 'Ana Pérez', telefono: '+51987654321', dias: [],
      consentimiento: { aceptado: true, textoVersion: 'landing-abc', textoAceptado: CRM.textoAceptado, canalOrigen: 'LANDING' },
      origen: { utm_source: 'facebook', utm_campaign: 'alquimia', utm_content: null },
    }]);
    // El envío de siempre sigue yendo a PUBLIC_REGISTRO_URL.
    expect(t.llamadas.filter(x => x.url === 'https://registros.example/api')).toHaveLength(2);
  });

  it('quien no califica no va al CRM; sin crm, nada va al CRM', async () => {
    const t = conUrl();
    await completar(crearMotor(config({ crm: CRM }), t.env), { compromiso: 'No estoy seguro(a) todavía' });
    expect(t.alCrm()).toEqual([]);
    const sin = conUrl();
    await completar(crearMotor(config(), sin.env));
    expect(sin.llamadas.every(x => x.url !== CRM.url)).toBe(true);
  });

  it('evento de pago: avisa que requiere pago y guarda al comprador para el checkout', async () => {
    const t = conUrl();
    await completar(crearMotor(config({ crm: { ...CRM, requierePago: true }, pago: true }), t.env));
    expect(t.alCrm()[0]).toMatchObject({ requierePago: true });
    expect(JSON.parse(t.env.sesion!.getItem('rn-comprador')!)).toEqual({ nombre: 'Ana Pérez', email: null, telefono: '987654321' });
    // Sin evento de pago no se guarda nada.
    const libre = conUrl();
    await completar(crearMotor(config({ crm: CRM }), libre.env));
    expect(libre.env.sesion!.getItem('rn-comprador')).toBeNull();
  });

  it('de una campaña del CRM: manda su código y la fecha de la sesión aunque sea una sola', async () => {
    const t = conUrl();
    await completar(crearMotor(config({ crm: { ...CRM, campana: 'cs2rxphq' }, sesiones: [{ id: 'aqp', etiqueta: 'Arequipa', fecha: '2026-11-14' }] }), t.env));
    expect(t.alCrm()[0]).toMatchObject({ dias: ['2026-11-14'], origen: { campana: 'cs2rxphq', utm_source: 'facebook' } });
  });

  it('con varias sesiones manda el día elegido', async () => {
    const t = conUrl();
    const sesiones = [{ id: 'aqp', etiqueta: 'Arequipa', fecha: '2026-11-14' }, { id: 'cus', etiqueta: 'Cusco', fecha: '2026-11-21' }];
    await completar(crearMotor(config({ crm: CRM, sesiones }), t.env), { sesion: 'cus' });
    expect(t.alCrm()[0].dias).toEqual(['2026-11-21']);
  });

  it('si el CRM rechaza (4xx) no reintenta; si la red falla, queda pendiente y se manda en la próxima visita', async () => {
    const rechazo = conUrl(u => (u === CRM.url ? 422 : 200));
    const r = await completar(crearMotor(config({ crm: CRM }), rechazo.env));
    expect(r).toMatchObject({ tipo: 'fin', calificado: true });
    expect(rechazo.alCrm()).toHaveLength(1);
    expect(rechazo.env.local!.getItem('rn-pendientes-crm')).toBeNull();

    let caido = true;
    const red = conUrl(u => (u === CRM.url && caido ? 503 : 200));
    await completar(crearMotor(config({ crm: CRM }), red.env));
    expect(red.alCrm()).toHaveLength(2);
    expect(JSON.parse(red.env.local!.getItem('rn-pendientes-crm')!)).toHaveLength(1);
    caido = false;
    const m = crearMotor(config({ crm: CRM }), red.env);
    expect(await m.reintentarPendientes()).toBe(1);
    expect(red.env.local!.getItem('rn-pendientes-crm')).toBeNull();
  });
  describe('inscripción de prueba del CRM (specs/033 del CRM)', () => {
    const conMarca = (estado?: (url: string) => number) => {
      const t = conUrl(estado);
      t.env.rastreo = { ...t.env.rastreo, prueba: () => 'Pr0eba_x' };
      return t;
    };

    it('el cuerpo al CRM lleva la marca al final; sin marca, el de siempre', async () => {
      const t = conMarca();
      const r = await completar(crearMotor(config({ crm: CRM }), t.env));
      expect(r).toMatchObject({ tipo: 'fin', calificado: true, destino: '/gracias/', envio: 'prueba' });
      expect(t.alCrm()).toHaveLength(1);
      const { prueba, ...resto } = t.alCrm()[0];
      expect(prueba).toBe('Pr0eba_x');
      expect(Object.keys(t.alCrm()[0]).at(-1)).toBe('prueba');
      const normal = conUrl();
      await completar(crearMotor(config({ crm: CRM }), normal.env));
      expect(normal.alCrm()[0]).toEqual(resto);
      expect('prueba' in normal.alCrm()[0]).toBe(false);
    });

    it('no escribe en PUBLIC_REGISTRO_URL ni mide: ni Lead, ni «Se registró», ni etapas', async () => {
      const t = conMarca();
      await completar(crearMotor(config({ crm: CRM }), t.env));
      expect(t.llamadas.filter(x => x.url === 'https://registros.example/api')).toEqual([]);
      expect(t.pixel).toEqual([]);
      expect(t.etapas).toEqual([]);
      expect(t.navegaciones).toEqual(['/gracias/']);
    });

    it('si el CRM no responde, no la deja pendiente para otra visita', async () => {
      const t = conMarca(u => (u === CRM.url ? 503 : 200));
      const r = await completar(crearMotor(config({ crm: CRM }), t.env));
      expect(r).toMatchObject({ tipo: 'fin', calificado: true });
      expect(t.alCrm()).toHaveLength(2); // el reintento de siempre, en la misma visita
      expect(t.env.local!.getItem('rn-pendientes-crm')).toBeNull();
      expect(t.env.local!.getItem(CLAVE_PENDIENTES)).toBeNull();
    });

    it('la marca se lee de la URL, se guarda para la visita y se ignora si no tiene la forma', () => {
      const a = almacen();
      expect(marcaDePrueba('?utm_source=fb&renaser_prueba=Ab_9-z', a)).toBe('Ab_9-z');
      expect(marcaDePrueba('?utm_source=fb', a)).toBe('Ab_9-z');
      expect(marcaDePrueba('', almacen())).toBeNull();
      expect(marcaDePrueba('?renaser_prueba=' + 'a'.repeat(65), almacen())).toBeNull();
      expect(marcaDePrueba('?renaser_prueba=a%20b', null)).toBeNull();
      const roto = { getItem: () => { throw new Error('x'); }, setItem: () => { throw new Error('x'); } };
      expect(marcaDePrueba('?renaser_prueba=abc', roto)).toBe('abc');
      expect(marcaDePrueba('', roto)).toBeNull();
    });
  });
});
