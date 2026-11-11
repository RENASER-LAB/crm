import { afterEach, describe, expect, it, vi } from 'vitest';
import {
  AVISO_VISTA_PREVIA,
  ConfigRegistro,
  correoValido,
  cuerpoHoja,
  cuerpoIntake,
  hojasDelDiseno,
  iniciarRegistro,
  marcaDePrueba,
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

  it('con marca de prueba (specs/033) añade `prueba` al final; sin marca el campo no aparece', () => {
    const conMarca = cuerpoIntake({ consentimiento }, datos, sesion, '', 'aB3_-x9');
    expect(conMarca['prueba']).toBe('aB3_-x9');
    expect(Object.keys(conMarca).at(-1)).toBe('prueba');
    const { prueba, ...resto } = conMarca;
    expect(prueba).toBeDefined();
    expect(JSON.stringify(resto)).toBe(JSON.stringify(cuerpoIntake({ consentimiento }, datos, sesion, '')));
    expect('prueba' in cuerpoIntake({ consentimiento }, datos, sesion, '', null)).toBe(false);
  });

  it('con campaña y sin UTM en la URL, las UTM van nulas', () => {
    const cuerpo = cuerpoIntake({ consentimiento, campana: { codigo: '7k2m9qxa', version: 1 } }, datos, sesion, '');
    expect(cuerpo['origen']).toMatchObject({ utm_campaign: null, utm_content: null, campana: '7k2m9qxa', campana_version: 1 });
  });
});

describe('marca de la inscripción de prueba (specs/033)', () => {
  function almacen(inicial: Record<string, string> = {}) {
    const m = new Map(Object.entries(inicial));
    return { m, getItem: (k: string) => m.get(k) ?? null, setItem: (k: string, v: string) => void m.set(k, v) };
  }

  it('la lee de la URL y la guarda para el resto de la visita', () => {
    const a = almacen();
    expect(marcaDePrueba('?utm_source=fb&renaser_prueba=Zx_9-k', a)).toBe('Zx_9-k');
    expect(a.m.get('renaser_prueba')).toBe('Zx_9-k');
    // En otra página del sitio, ya sin el parámetro.
    expect(marcaDePrueba('?utm_source=fb', a)).toBe('Zx_9-k');
  });

  it('sin marca en la URL ni guardada, no hay prueba', () => {
    expect(marcaDePrueba('?utm_source=fb', almacen())).toBeNull();
    expect(marcaDePrueba('', null)).toBeNull();
  });

  it('ignora lo que no tiene la forma de una marca (base64url, hasta 64)', () => {
    const a = almacen();
    expect(marcaDePrueba('?renaser_prueba=' + 'a'.repeat(65), a)).toBeNull();
    expect(marcaDePrueba('?renaser_prueba=con%20espacio', a)).toBeNull();
    expect(marcaDePrueba('?renaser_prueba=', a)).toBeNull();
    expect(a.m.size).toBe(0);
    expect(marcaDePrueba('', almacen({ renaser_prueba: '<script>' }))).toBeNull();
  });

  it('un almacenamiento que falla no rompe nada: vale la de la URL', () => {
    const roto = {
      getItem: () => {
        throw new Error('bloqueado');
      },
      setItem: () => {
        throw new Error('bloqueado');
      },
    };
    expect(marcaDePrueba('?renaser_prueba=abc', roto)).toBe('abc');
    expect(marcaDePrueba('', roto)).toBeNull();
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

/**
 * Diseño entrega su HTML tal cual: el CRM detecta los campos y los pasa en `formulario`. Caso de un
 * formulario por pasos con ids propios, sesión en radios, nombre y apellido separados y sin correo.
 */
describe('formulario detectado por el CRM', () => {
  const ventana = window as unknown as { __renaserVigila?: boolean; __renaserFetch?: typeof fetch };

  const config: ConfigRegistro = {
    apiBase: 'https://crm.example',
    baseEntrada: 'https://crm.example',
    sesiones: { 'Viernes 2 · 6:00 p. m.': { fecha: '2026-10-02', eventoSlug: 'ar-cusco' } },
    consentimiento: { version: 'v3', texto: 'Autorizo' },
    prefijoPais: '+51',
    campana: { codigo: 'q1zyfqm2', version: 2 },
    modo: 'final',
    formulario: {
      formulario: '#f',
      nombre: '#n',
      apellido: '#a',
      correo: null,
      telefono: '#t',
      sesion: { tipo: 'RADIO', selector: '#f input[type=radio][name="turno"]' },
      envio: '#fin',
    },
    whatsapp: { numero: '+51 928 439 930', saludo: 'Hola, ya me registré, quiero mi entrada' },
  };

  function pintar(): void {
    document.body.innerHTML = `
      <form id="f">
        <div class="paso"><input id="n" value="Ana" /><input id="a" value="Quispe Mamani" /><input id="t" value="999 888 777" /></div>
        <div class="paso">
          <label><input type="radio" name="turno" value="x"> Viernes 2 · 6:00 p. m.</label>
          <label><input type="radio" name="como" value="y"> Por un anuncio</label>
        </div>
        <div class="nav"><button id="next" type="button">Siguiente</button><button id="fin" type="submit">Confirmar</button></div>
      </form>`;
  }

  function responder(cuerpo: unknown = { asistenteId: 'a1', estado: 'REGISTRADO', tickets: [] }) {
    return vi.fn().mockResolvedValue({ ok: true, status: 201, json: () => Promise.resolve(cuerpo) });
  }

  afterEach(() => {
    document.body.innerHTML = '';
    vi.unstubAllGlobals();
    vi.restoreAllMocks();
    delete ventana.__renaserVigila;
    delete ventana.__renaserFetch;
    window.history.replaceState({}, '', '/');
  });

  it('«Siguiente» sigue siendo de diseño: no registra', () => {
    const fetch = responder();
    vi.stubGlobal('fetch', fetch);
    pintar();
    iniciarRegistro(config);

    document.getElementById('next')!.click();

    expect(fetch).not.toHaveBeenCalled();
  });

  it('el botón final registra: nombre + apellido, sesión del radio, sin correo y con la campaña', async () => {
    const fetch = responder();
    vi.stubGlobal('fetch', fetch);
    pintar();
    iniciarRegistro(config);
    document.querySelector<HTMLInputElement>('input[name="turno"]')!.checked = true;
    (document.getElementById('renaser-consentimiento') as HTMLInputElement).checked = true;

    document.getElementById('fin')!.click();
    await new Promise((r) => setTimeout(r, 0));

    expect(fetch).toHaveBeenCalledOnce();
    const [url, init] = fetch.mock.calls[0];
    expect(url).toBe('https://crm.example/api/intake');
    const cuerpo = JSON.parse(init.body);
    expect(cuerpo.nombre).toBe('Ana Quispe Mamani');
    expect(cuerpo.telefono).toBe('+51999888777');
    expect('email' in cuerpo).toBe(false);
    expect(cuerpo.eventoSlug).toBe('ar-cusco');
    expect(cuerpo.dias).toEqual(['2026-10-02']);
    expect(cuerpo.origen.campana).toBe('q1zyfqm2');
  });

  it('cuando el CRM confirma la inscripción avisa a la medición (specs/025), sin datos de la persona', async () => {
    vi.stubGlobal('fetch', responder());
    const avisos: unknown[] = [];
    const oyente = (e: Event) => avisos.push((e as CustomEvent).detail);
    window.addEventListener('renaser:registro', oyente);
    try {
      pintar();
      iniciarRegistro(config);
      document.querySelector<HTMLInputElement>('input[name="turno"]')!.checked = true;
      (document.getElementById('renaser-consentimiento') as HTMLInputElement).checked = true;
      document.getElementById('fin')!.click();
      await new Promise((r) => setTimeout(r, 0));
      expect(avisos).toEqual([{ campana: 'q1zyfqm2' }]);
    } finally {
      window.removeEventListener('renaser:registro', oyente);
    }
  });

  it('después de registrar ofrece abrir el chat del bot con el mensaje ya escrito', async () => {
    vi.stubGlobal('fetch', responder());
    pintar();
    iniciarRegistro(config);
    document.querySelector<HTMLInputElement>('input[name="turno"]')!.checked = true;
    (document.getElementById('renaser-consentimiento') as HTMLInputElement).checked = true;

    document.getElementById('fin')!.click();
    await new Promise((r) => setTimeout(r, 0));

    const enlace = document.querySelector<HTMLAnchorElement>('.renaser-whatsapp');
    expect(enlace?.href).toBe(
      'https://wa.me/51928439930?text=' +
        encodeURIComponent('Hola, ya me registré, quiero mi entrada (ar-cusco) (c:q1zyfqm2)'),
    );
    expect(enlace?.textContent).toBe('Recibir mi entrada por WhatsApp');
  });

  it('sin sesión elegida no registra y lo dice', async () => {
    const fetch = responder();
    vi.stubGlobal('fetch', fetch);
    pintar();
    iniciarRegistro(config);
    (document.getElementById('renaser-consentimiento') as HTMLInputElement).checked = true;

    document.getElementById('fin')!.click();
    await new Promise((r) => setTimeout(r, 0));

    expect(fetch).not.toHaveBeenCalled();
    expect(document.querySelector('.renaser-aviso')?.textContent).toContain('Elige la sesión');
  });

  it('corta el envío del guion de diseño a Google Sheets y deja pasar el resto', async () => {
    const fetch = responder();
    vi.stubGlobal('fetch', fetch);
    pintar();
    iniciarRegistro(config);

    const respuesta = await window.fetch('https://script.google.com/macros/s/AKfy/exec', { method: 'POST' });
    expect(respuesta.status).toBe(204);
    expect(fetch).not.toHaveBeenCalled();

    await window.fetch('https://fonts.example/a.css');
    expect(fetch).toHaveBeenCalledOnce();
  });

  it('sigue llenando las hojas de Google del guion de diseño, además de registrar en el CRM', async () => {
    const fetch = responder();
    vi.stubGlobal('fetch', fetch);
    window.history.replaceState({}, '', '/?utm_campaign=aqp&utm_content=video-1');
    pintar();
    const diseno = document.createElement('script');
    diseno.type = 'text/x-no-ejecutar'; // jsdom lo ejecutaría; aquí solo importa que se lea
    diseno.textContent = GUION_DE_DISENO;
    document.body.append(diseno);
    iniciarRegistro(config);
    document.querySelector<HTMLInputElement>('input[name="turno"]')!.checked = true;
    (document.getElementById('renaser-consentimiento') as HTMLInputElement).checked = true;

    document.getElementById('fin')!.click();
    await new Promise((r) => setTimeout(r, 0));

    const urls = fetch.mock.calls.map(([url]) => String(url));
    expect(urls).toEqual([HOJA_1, HOJA_2, 'https://crm.example/api/intake']);
    const [, init] = fetch.mock.calls[0];
    expect(init.mode).toBe('no-cors');
    expect(init.keepalive).toBe(true);
    expect(Object.fromEntries(init.body as URLSearchParams)).toEqual({
      nombre: 'Ana', apellido: 'Quispe Mamani', nombre_completo: 'Ana Quispe Mamani', email: '', correo: '',
      telefono: '+51999888777', sesion: 'Viernes 2 · 6:00 p. m.',
      origen: 'landing cusco · AR sábado 24 | aqp | video-1', hoja: 'Alto Rendimiento 26',
    });
  });

  it('si el CRM falla y la persona reintenta, la hoja recibe una sola copia', async () => {
    const fetch = vi.fn()
      .mockResolvedValueOnce({ ok: true, status: 0 })
      .mockResolvedValueOnce({ ok: true, status: 0 })
      .mockResolvedValueOnce({ ok: false, status: 500, json: () => Promise.resolve(null) })
      .mockResolvedValue({ ok: true, status: 201, json: () => Promise.resolve({ asistenteId: 'a1', tickets: [] }) });
    vi.stubGlobal('fetch', fetch);
    pintar();
    const diseno = document.createElement('script');
    diseno.type = 'text/x-no-ejecutar'; // jsdom lo ejecutaría; aquí solo importa que se lea
    diseno.textContent = GUION_DE_DISENO;
    document.body.append(diseno);
    iniciarRegistro(config);
    document.querySelector<HTMLInputElement>('input[name="turno"]')!.checked = true;
    (document.getElementById('renaser-consentimiento') as HTMLInputElement).checked = true;

    document.getElementById('fin')!.click();
    await new Promise((r) => setTimeout(r, 0));
    expect(document.querySelector('.renaser-aviso')?.textContent).toContain('No pudimos completar el registro');
    document.getElementById('fin')!.click();
    await new Promise((r) => setTimeout(r, 0));

    const urls = fetch.mock.calls.map(([url]) => String(url));
    expect(urls.filter((u) => u.includes('script.google'))).toEqual([HOJA_1, HOJA_2]);
    expect(urls.filter((u) => u.endsWith('/api/intake')).length).toBe(2);
  });

  it('abierta con la marca de prueba: el intake la lleva, y no se copia a las hojas de diseño', async () => {
    sessionStorage.removeItem('renaser_prueba');
    window.history.replaceState({}, '', '/?renaser_prueba=Pr0eba_x');
    const fetch = responder({ asistenteId: null, estado: 'REGISTRADO', diasInscritos: [], tickets: [] });
    vi.stubGlobal('fetch', fetch);
    pintar();
    const diseno = document.createElement('script');
    diseno.type = 'text/x-no-ejecutar';
    diseno.textContent = GUION_DE_DISENO;
    document.body.append(diseno);
    iniciarRegistro(config);
    document.querySelector<HTMLInputElement>('input[name="turno"]')!.checked = true;
    (document.getElementById('renaser-consentimiento') as HTMLInputElement).checked = true;

    document.getElementById('fin')!.click();
    await new Promise((r) => setTimeout(r, 0));

    const urls = fetch.mock.calls.map(([url]) => String(url));
    expect(urls).toEqual(['https://crm.example/api/intake']);
    expect(JSON.parse(fetch.mock.calls[0][1].body).prueba).toBe('Pr0eba_x');
    // La página de gracias de siempre.
    expect(document.querySelector('.renaser-listo')).not.toBeNull();
    sessionStorage.removeItem('renaser_prueba');
  });

  it('sin la marca, el intake no lleva `prueba`', async () => {
    sessionStorage.removeItem('renaser_prueba');
    const fetch = responder();
    vi.stubGlobal('fetch', fetch);
    pintar();
    iniciarRegistro(config);
    document.querySelector<HTMLInputElement>('input[name="turno"]')!.checked = true;
    (document.getElementById('renaser-consentimiento') as HTMLInputElement).checked = true;

    document.getElementById('fin')!.click();
    await new Promise((r) => setTimeout(r, 0));

    expect('prueba' in JSON.parse(fetch.mock.calls[0][1].body)).toBe(false);
  });

  it('en la vista previa no sale ningún envío, ni siquiera los de diseño', async () => {
    const fetch = responder();
    vi.stubGlobal('fetch', fetch);
    pintar();
    iniciarRegistro({ ...config, modo: 'vista-previa' });

    await window.fetch('https://cualquier.sitio/x');
    expect(fetch).not.toHaveBeenCalled();
  });
});

// El guion de diseño de las landings (`rwHandler v4`), en lo que importa: a qué hojas manda y qué fijo.
const HOJA_1 = 'https://script.google.com/macros/s/AKfycbzidmm-Ob4fyT_x/exec';
const HOJA_2 = 'https://script.google.com/macros/s/AKfycbzO2WdD-ThBZAA/exec';
const GUION_DE_DISENO = `
  var ENDPOINT = '${HOJA_1}';
  var d = new URLSearchParams();
  d.append('nombre', nom); d.append('telefono', tel);
  d.append('origen', 'landing cusco · AR sábado 24' + (ORIGEN_AD ? ' | ' + ORIGEN_AD : '')); d.append('hoja', 'Alto Rendimiento 26');
  tareas.push(fetch(ENDPOINT, { method:'POST', mode:'no-cors', body:d, keepalive:true }).catch(function(){}));
  tareas.push(fetch('${HOJA_2}', { method:'POST', mode:'no-cors', body:d, keepalive:true }).catch(function(){}));
  tareas.push(fetch(ENDPOINT, { method:'POST', body:d }));`;

describe('las hojas de Google del guion de diseño', () => {
  it('lee a qué hojas mandaba, sin repetir, y lo fijo que les mandaba', () => {
    expect(hojasDelDiseno(['var x = 1;', GUION_DE_DISENO])).toEqual({
      urls: [HOJA_1, HOJA_2],
      hoja: 'Alto Rendimiento 26',
      origen: 'landing cusco · AR sábado 24',
    });
  });

  it('sin hojas en la página no hay nada que copiar', () => {
    expect(hojasDelDiseno(["fetch('https://crm.example/api/intake')"])).toBeNull();
  });

  it('los campos de siempre, con las UTM y el destino del anuncio en origen', () => {
    const hojas = { urls: [HOJA_1], hoja: null, origen: null };
    const datos = { nombre: 'Luz', correo: 'luz@correo.pe', telefono: '+51999888777', sesion: 'Sábado 24' };
    const cuerpo = Object.fromEntries(cuerpoHoja(hojas, datos, '?utm_campaign=c1&destino=Grupo'));
    expect(cuerpo).toEqual({
      nombre: 'Luz', apellido: '', nombre_completo: 'Luz', email: 'luz@correo.pe', correo: 'luz@correo.pe',
      telefono: '+51999888777', sesion: 'Sábado 24', origen: 'landing | c1 | destino=grupo',
    });
  });
});

describe('panelDePrueba (specs/033)', () => {
  it('dice que es una prueba y no promete QR ni mensajes', async () => {
    const { panelDePrueba } = await import('./registro');
    const html = panelDePrueba();
    expect(html).toContain('Inscripción de prueba');
    expect(html).not.toContain('QR');
  });
});
