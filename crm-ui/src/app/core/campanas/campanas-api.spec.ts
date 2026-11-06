import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import {
  AprobacionBloqueada,
  CampanasApi,
  CamposInvalidos,
  Conflicto,
  errorDeArchivo,
  errorDeCodigo,
  errorDeMotivo,
  estadoDerivado,
  motivoLlano,
  motivosPendientes,
  nombreDeDescarga,
  sinCodigoDelCrm,
  tamanoLegible,
  tonoDeEtiqueta,
} from './campanas-api';
import { varianteDePrueba } from './campanas-prueba';

describe('CampanasApi', () => {
  let http: HttpTestingController;
  let api: CampanasApi;

  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    http = TestBed.inject(HttpTestingController);
    api = TestBed.inject(CampanasApi);
  });

  afterEach(() => http.verify());

  it('el alta va con su clave; un 422 con campos llega como CamposInvalidos', async () => {
    const p = api.alta({ campana: { dias: [{ fecha: '2099-10-02', inicio: '18:00', fin: '21:00' }], ciudad: '', sede: 'x' } }, 'k-1');
    const req = http.expectOne({ method: 'POST', url: '/api/admin/altas' });
    expect(req.request.headers.get('Idempotency-Key')).toBe('k-1');
    req.flush({ detail: 'Escribe la ciudad donde es.', campos: { 'campana.ciudad': 'Escribe la ciudad donde es.' } },
      { status: 422, statusText: 'Unprocessable' });
    const e = await p.catch((x: unknown) => x);
    expect(e).toBeInstanceOf(CamposInvalidos);
    expect((e as CamposInvalidos).campos).toEqual({ 'campana.ciudad': 'Escribe la ciudad donde es.' });
  });

  it('guardar manda la versión leída; si otra persona se adelantó, llega un Conflicto con su código', async () => {
    const p = api.editar('c1', { nombre: 'Riqueza', expectedVersion: 3, cupos: 40 });
    const req = http.expectOne({ method: 'PUT', url: '/api/admin/campanas/c1' });
    expect(req.request.body.expectedVersion).toBe(3);
    req.flush({ detail: 'Otra persona cambió esta campaña. Recarga para ver sus cambios.', codigo: 'version_obsoleta' },
      { status: 409, statusText: 'Conflict' });
    const e = (await p.catch((x: unknown) => x)) as Conflicto;
    expect(e).toBeInstanceOf(Conflicto);
    expect(e.codigo).toBe('version_obsoleta');
    expect(e.message).toContain('Otra persona');
  });

  it('otra landing va con su clave y, si no se pide, sin IA; publicar y la lista para publicar', async () => {
    void api.crearVariante('c1', { nombre: null }, 'k-2');
    const otra = http.expectOne({ method: 'POST', url: '/api/admin/campanas/c1/variantes' });
    expect(otra.request.headers.get('Idempotency-Key')).toBe('k-2');
    expect(otra.request.body).toEqual({ prepararConIA: false, nombre: null });
    otra.flush({});

    void api.publicar('c1', true, 'k-3');
    const pub = http.expectOne({ method: 'POST', url: '/api/admin/campanas/c1/publicar' });
    expect(pub.request.body).toEqual({ publicarAhora: true });
    expect(pub.request.headers.get('Idempotency-Key')).toBe('k-3');
    pub.flush({ campanaId: 'c1', lista: true, piezas: [] });

    void api.preparacion('c1');
    http.expectOne({ method: 'GET', url: '/api/admin/campanas/c1/preparacion' }).flush({ campanaId: 'c1', lista: false, piezas: [] });
    void api.reintentarBorrador('c1', 'b1');
    http.expectOne({ method: 'POST', url: '/api/admin/campanas/c1/borradores/b1/reintentar' }).flush({});
  });

  it('pide la vista previa como texto: nunca se interpreta en el origen de la consola', async () => {
    const p = api.vistaPrevia('v1', 2);
    const req = http.expectOne('/api/admin/variantes/v1/versiones/2/vista-previa');
    expect(req.request.responseType).toBe('text');
    req.flush('<html><body>hola</body></html>');
    expect(await p).toContain('hola');
  });

  it('sube el HTML en el campo «archivo» y distingue versión nueva de «sin cambios»', async () => {
    const archivo = new File(['<html></html>'], 'landing.html', { type: 'text/html' });
    const nueva = api.subirVersion('v1', archivo);
    const req = http.expectOne({ method: 'POST', url: '/api/admin/variantes/v1/versiones' });
    expect((req.request.body as FormData).get('archivo')).toBeInstanceOf(File);
    req.flush(varianteDePrueba(), { status: 201, statusText: 'Created' });
    expect((await nueva).sinCambios).toBe(false);

    const igual = api.subirVersion('v1', archivo);
    http.expectOne('/api/admin/variantes/v1/versiones').flush(varianteDePrueba({ sinCambios: true }), { status: 200, statusText: 'OK' });
    expect((await igual).sinCambios).toBe(true);
  });

  it('un 409 al aprobar se convierte en la lista de motivos', async () => {
    const p = api.aprobar('v1', false);
    const req = http.expectOne('/api/admin/variantes/v1/aprobar');
    expect(req.request.body).toEqual({ confirmoRevisionManual: false });
    req.flush({ motivos: ['HALLAZGOS_ABIERTOS', 'MAPEO_INCOMPLETO'] }, { status: 409, statusText: 'Conflict' });
    const error = await p.catch((e) => e);
    expect(error).toBeInstanceOf(AprobacionBloqueada);
    expect((error as AprobacionBloqueada).motivos).toEqual(['HALLAZGOS_ABIERTOS', 'MAPEO_INCOMPLETO']);
  });

  it('descarga el HTML final con el nombre del Content-Disposition', async () => {
    const p = api.htmlFinal('v1');
    // Listo para el bloque de código de Systeme.io: sin <html>, <head> ni <body>.
    const req = http.expectOne('/api/admin/variantes/v1/html-final?formato=fragmento');
    expect(req.request.params.get('formato')).toBe('fragmento');
    expect(req.request.responseType).toBe('blob');
    req.flush(new Blob(['<html></html>']), {
      headers: { 'Content-Disposition': 'attachment; filename="riqueza-hero-negro-v2.html"' },
    });
    expect((await p).nombre).toBe('riqueza-hero-negro-v2.html');
  });

  it('descartar manda el motivo', async () => {
    const p = api.descartarHallazgo('h1', 'Es la fecha de cierre, a propósito');
    const req = http.expectOne({ method: 'POST', url: '/api/admin/hallazgos/h1/descartar' });
    expect(req.request.body).toEqual({ motivo: 'Es la fecha de cierre, a propósito' });
    req.flush(null);
    await p;
  });
});

describe('utilidades de campañas', () => {
  it('lee el nombre del archivo del Content-Disposition, simple o extendido', () => {
    expect(nombreDeDescarga('attachment; filename="a-b-v1.html"')).toBe('a-b-v1.html');
    expect(nombreDeDescarga('attachment; filename=a.html')).toBe('a.html');
    expect(nombreDeDescarga("attachment; filename*=UTF-8''campa%C3%B1a-v1.html")).toBe('campaña-v1.html');
    expect(nombreDeDescarga(null)).toBeNull();
  });

  it('dice cada motivo del 409 en lenguaje llano', () => {
    expect(motivoLlano('HALLAZGOS_ABIERTOS')).toContain('incongruencias');
    expect(motivoLlano('FALTA_CONFIRMACION_MANUAL')).toContain('Revisé las fechas a mano');
    expect(motivoLlano('ALGO_NUEVO')).toContain('ALGO_NUEVO');
  });

  it('elige el tono del chip por el estado derivado', () => {
    expect(tonoDeEtiqueta('Aprobada v2')).toBe('ok');
    expect(tonoDeEtiqueta('Aprobada v2 · v3 sin aprobar')).toBe('aviso');
    expect(tonoDeEtiqueta('Con hallazgos')).toBe('mal');
    expect(tonoDeEtiqueta('CON_HALLAZGOS')).toBe('mal');
    expect(tonoDeEtiqueta('En revisión')).toBe('info');
    expect(tonoDeEtiqueta('Revisión desactualizada')).toBe('aviso');
    expect(tonoDeEtiqueta('Sin HTML')).toBe('neutro');
  });

  it('calcula el estado derivado como la tabla del modelo de datos', () => {
    expect(estadoDerivado(varianteDePrueba())).toBe('Lista para aprobar');
    expect(estadoDerivado(varianteDePrueba({ versionVigente: null }))).toBe('Sin página');
    expect(estadoDerivado(varianteDePrueba({ versionAprobada: 1 }))).toBe('Aprobada v1');
    expect(estadoDerivado(varianteDePrueba({ versionVigente: 3, versionAprobada: 2 }))).toBe('Aprobada v2 · v3 sin aprobar');
    expect(estadoDerivado(varianteDePrueba({ estado: 'ARCHIVADA' }))).toBe('Archivada');
    expect(
      estadoDerivado(varianteDePrueba({ mapeo: [{ etiqueta: 'Miércoles 16', diaEventoId: 'd16', confirmado: false, confianza: 0.9 }] })),
    ).toBe('Faltan las fechas del formulario');
  });

  it('bloquea aprobar mientras quede un bloqueante abierto, y no por un aviso', () => {
    const hallazgo = {
      id: 'h1', tipo: 'DIA_SEMANA_INCORRECTO', origen: 'DETERMINISTA' as const, fragmento: 'Jueves 18',
      esperado: 'El 18 es viernes', sugerencia: 'Viernes 18', motivoDescarte: null,
    };
    const conBloqueo = varianteDePrueba({
      revision: { estado: 'CON_HALLAZGOS', version: 1, motor: 'DETERMINISTA', error: null,
        hallazgos: [{ ...hallazgo, severidad: 'BLOQUEANTE', estado: 'ABIERTO' }] },
    });
    expect(motivosPendientes(conBloqueo, null, false)).toEqual(['HALLAZGOS_ABIERTOS']);

    const descartado = varianteDePrueba({
      revision: { estado: 'CON_HALLAZGOS', version: 1, motor: 'DETERMINISTA', error: null,
        hallazgos: [{ ...hallazgo, severidad: 'BLOQUEANTE', estado: 'DESCARTADO', motivoDescarte: 'a propósito' },
          { ...hallazgo, id: 'h2', tipo: 'OFRECE_OTROS_DIAS', severidad: 'AVISO', estado: 'ABIERTO' }] },
    });
    expect(motivosPendientes(descartado, null, false)).toEqual([]);
  });

  it('sin IA exige la confirmación manual; sin selector exige el día de la campaña', () => {
    const sinIa = varianteDePrueba({ revision: { estado: 'NO_DISPONIBLE', version: 1, motor: 'DETERMINISTA', error: 'timeout', hallazgos: [] } });
    expect(motivosPendientes(sinIa, null, false)).toEqual(['FALTA_CONFIRMACION_MANUAL']);
    expect(motivosPendientes(sinIa, null, true)).toEqual([]);

    const sinSelector = varianteDePrueba({ opciones: [], mapeo: [] });
    expect(motivosPendientes(sinSelector, null, false)).toEqual(['MAPEO_INCOMPLETO']);
    expect(motivosPendientes(sinSelector, 'd16', false)).toEqual([]);
  });

  it('valida el archivo y el motivo antes de ir al servidor', () => {
    expect(errorDeArchivo({ name: 'landing.html', size: 900_000 })).toBeNull();
    expect(errorDeArchivo({ name: 'landing.pdf', size: 10 })).toContain('no es una página web');
    expect(errorDeArchivo({ name: 'landing.html', size: 6 * 1024 * 1024 })).toContain('5 MB');
    expect(errorDeMotivo('ok')).not.toBeNull();
    expect(errorDeMotivo('Es la fecha de cierre')).toBeNull();
    expect(errorDeMotivo('x'.repeat(501))).not.toBeNull();
  });

  it('valida el código pegado como si fuera un archivo', () => {
    expect(errorDeCodigo('   ')).toContain('Pega el código');
    expect(errorDeCodigo('Hola, esto es texto')).toContain('no parece el código de una página');
    expect(errorDeCodigo('<style>#x{}</style><div id="x">Hola</div>')).toBeNull();
    // 5 MB contados en bytes: las tildes ocupan dos.
    expect(errorDeCodigo('<div>' + 'á'.repeat(2.6 * 1024 * 1024))).toContain('el máximo es 5 MB');
  });

  describe('la página final del CRM pegada de vuelta', () => {
    // El bloque de Systeme.io de diseño: con su propio guion, que el CRM no toca.
    const diseno =
      '<style>#renaser-week{--g:#b5f78c}</style>\n<div id="renaser-week"><section id="registro">' +
      '<form id="rwForm"><input id="rwNombre"><button>Reservar</button></form></section></div>\n' +
      "<script>fetch(CRM + '/api/intake', { method: 'POST' });</script>";
    // Lo que MontadorLanding añade antes de </body>: medición (specs/025) y el guion de registro con sus estilos.
    const delCrm =
      '<script src="https://crm.renaser.pe/l/K7Q2/medicion.js?v=3" async></script>\n' +
      '<style>.renaser-consentimiento{display:flex}</style>\n' +
      '<script>var RenaserRegistro=(()=>{return {iniciarRegistro(){}}})();\n' +
      'RenaserRegistro.iniciarRegistro({"apiBase":"https://crm.renaser.pe","modo":"FINAL"});</script>\n';

    it('quita el registro y la medición del CRM y deja el diseño intacto', () => {
      const final = `<!doctype html>\n<html lang="es">\n<head><meta charset="utf-8"></head>\n<body>\n${diseno}\n${delCrm}</body>\n</html>\n`;
      expect(sinCodigoDelCrm(final)).toEqual({
        html: `<!doctype html>\n<html lang="es">\n<head><meta charset="utf-8"></head>\n<body>\n${diseno}\n</body>\n</html>\n`,
        quitado: true,
      });
      // Sin la medición (antes de specs/025) también.
      expect(sinCodigoDelCrm(diseno + delCrm.slice(delCrm.indexOf('<style>')))).toEqual({ html: diseno, quitado: true });
    });

    it('un diseño sin código del CRM no cambia, aunque registre por su cuenta', () => {
      expect(sinCodigoDelCrm(diseno)).toEqual({ html: diseno, quitado: false });
    });
  });

  it('dice los tamaños como una persona', () => {
    expect(tamanoLegible(900_000)).toBe('879 kB');
    expect(tamanoLegible(1536)).toBe('1,5 kB');
    expect(tamanoLegible(1_200_000)).toBe('1,1 MB');
  });
});

describe('nombreDesdeArchivo', () => {
  it('quita la extensión y los guiones bajos', async () => {
    const { nombreDesdeArchivo } = await import('./campanas-api');
    expect(nombreDesdeArchivo('RENASER_WEEK_V8_Hero_Final (1).html')).toBe('RENASER WEEK V8 Hero Final (1)');
    expect(nombreDesdeArchivo('.html')).toBe('Landing');
    expect(nombreDesdeArchivo('a'.repeat(120) + '.htm').length).toBe(80);
  });
});
