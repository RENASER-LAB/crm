import { provideHttpClient } from '@angular/common/http';
import {
  HttpTestingController,
  TestRequest,
  provideHttpClientTesting,
} from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import {
  Cuentas,
  EstadoRedes,
  FichaFacebook,
  FichaInstagram,
  Paginas,
  Publicacion,
  PublicacionesPagina,
  ResumenCuenta,
  ResumenPagina,
} from '../../core/redes/redes-api';
import { CLAVE_ORDEN_FACEBOOK, CLAVE_ORDEN_INSTAGRAM, idFila } from './contenido-redes';
import {
  CLAVE_CUENTA,
  CLAVE_DIAS,
  CLAVE_PESTANA,
  RedesPage,
  leerEleccion,
  separador,
} from './redes-page';

const UNO = '10000000000000001';
const DOS = '10000000000000002';

const ESTADO: EstadoRedes = { modo: 'fake', clave: 'VALIDA' };
const CUENTAS: Cuentas = {
  cuentas: [
    { igId: UNO, usuario: 'cuenta.prueba.uno', seguidores: 2360 },
    { igId: DOS, usuario: 'cuenta.prueba.dos', seguidores: 74 },
  ],
  porDefecto: UNO,
  copia: false,
};

function resumen(
  igId: string,
  dias: 7 | 14 | 30,
  extra: Partial<ResumenCuenta> = {},
): ResumenCuenta {
  return {
    generadoEn: '2026-10-10T15:00:00Z',
    copia: false,
    periodo: { dias, desde: '2026-09-10T15:00:00Z', hasta: '2026-10-10T15:00:00Z' },
    cuenta: {
      igId,
      usuario: igId === UNO ? 'cuenta.prueba.uno' : 'cuenta.prueba.dos',
      nombre: 'Cuenta de prueba',
      seguidores: igId === UNO ? 2360 : 74,
      publicaciones: 148,
    },
    totales: { alcance: 12300 },
    serieAlcance: [],
    alcancePorFormato: [],
    publicaciones: [],
    conversaciones: { cantidad: 23 },
    ...extra,
  };
}

const CLAVES = [
  CLAVE_PESTANA,
  CLAVE_CUENTA,
  CLAVE_DIAS,
  CLAVE_ORDEN_INSTAGRAM,
  CLAVE_ORDEN_FACEBOOK,
];

/** Sin páginas y sin permisos que falten: Instagram como en la 006. */
const SIN_PAGINAS: Paginas = { paginas: [], faltanFacebook: [], copia: false };

const PAG_UNO = '20000000000000001';
const PAG_DOS = '20000000000000002';
const PAGINAS: Paginas = {
  paginas: [
    { paginaId: PAG_UNO, nombre: 'Página de prueba uno', puedeVerEstadisticas: true },
    { paginaId: PAG_DOS, nombre: 'Página de prueba dos', puedeVerEstadisticas: false },
  ],
  faltanFacebook: [],
  generadoEn: '2026-10-10T15:00:00Z',
  copia: false,
};

function publicacionesDe(paginaId: string, extra: Partial<PublicacionesPagina> = {}) {
  return {
    paginaId,
    publicaciones: [
      {
        id: `${paginaId}_1`,
        tipo: 'FOTO',
        texto: 'Una foto de la página',
        publicadaEn: '2026-10-08T04:30:00Z',
        compartida: false,
        espectadores: 900,
      },
      {
        id: `${paginaId}_2`,
        tipo: 'EVENTO',
        texto: 'Un evento',
        publicadaEn: '2026-09-01T12:00:00Z',
        compartida: false,
        espectadores: 1200,
      },
    ],
    generadoEn: '2026-10-10T15:00:00Z',
    copia: false,
    ...extra,
  } satisfies PublicacionesPagina;
}

/** El resumen de una página (historia 4): lo justo para ver que se pinta. */
function resumenPaginaDe(
  paginaId: string,
  dias: 7 | 14 | 30,
  extra: Partial<ResumenPagina> = {},
): ResumenPagina {
  return {
    generadoEn: '2026-10-13T15:00:00Z',
    copia: false,
    pagina: { paginaId, nombre: 'Página de prueba', seguidores: 2360 },
    periodo: { dias, desde: '2026-10-06T15:00:00Z', hasta: '2026-10-13T15:00:00Z' },
    indicadores: {
      visualizaciones: { actual: { valor: 12000 }, anterior: { valor: 10000 } },
      espectadores:
        dias === 7
          ? { actual: { valor: 4100 }, anterior: { valor: 3900 } }
          : { actual: { motivo: 'PERIODO' }, anterior: { motivo: 'PERIODO' } },
    },
    serieVisualizaciones: [{ fecha: '2026-10-12', valor: 2400 }],
    serieSeguidores: [{ fecha: '2026-10-12', ganados: 4, perdidos: 1 }],
    reacciones: { partes: [] },
    publico: {},
    seguidoresPorPais: { motivo: 'SIN_DATO' },
    avisos: [],
    ...extra,
  };
}

const PUBLICACIONES: Publicacion[] = [
  {
    id: 'uno-1',
    tipo: 'POST',
    texto: 'Un post',
    publicadaEn: '2026-10-01T12:30:00Z',
    alcance: 900,
  },
  {
    id: 'uno-3',
    tipo: 'REEL',
    texto: 'Un reel',
    publicadaEn: '2026-09-20T12:30:00Z',
    alcance: 500,
  },
];

function fichaDe(p: Publicacion): FichaInstagram {
  return {
    red: 'INSTAGRAM',
    id: p.id,
    igId: UNO,
    usuario: 'cuenta.prueba.uno',
    tipo: p.tipo,
    publicadaEn: p.publicadaEn,
    enlace: `https://www.instagram.com/p/${p.id}/`,
    texto: p.texto,
    medios: [],
    resumen: {},
    interacciones: {},
    perfil: {},
    reproduccion: null,
    avisos: [],
    generadoEn: '2026-10-12T15:00:00Z',
    copia: false,
  };
}

/** La página de Redes sociales: pestañas (T004) y cabecera (T017). */
describe('RedesPage', () => {
  let http: HttpTestingController;
  let f: ComponentFixture<RedesPage>;
  const el = () => f.nativeElement as HTMLElement;
  const texto = () => (el().textContent ?? '').replace(/\s+/g, ' ');
  const pestanas = () => [...el().querySelectorAll<HTMLElement>('[role="tab"]')];
  const asentar = async () => {
    for (let i = 0; i < 4; i++) await new Promise((r) => setTimeout(r));
    f.detectChanges();
  };
  /** El resumen de una cuenta de Instagram (el de una página también acaba en /resumen). */
  const pedidoDeResumen = (): TestRequest =>
    http.expectOne(
      (r) => r.url.startsWith('/api/admin/redes/cuentas/') && r.url.endsWith('/resumen'),
    );
  const pedidoDeResumenPagina = (paginaId: string): TestRequest =>
    http.expectOne((r) => r.url === `/api/admin/redes/paginas/${paginaId}/resumen`);
  const pedidoDePaginas = (): TestRequest =>
    http.expectOne((r) => r.url === '/api/admin/redes/paginas');
  const selector = () => el().querySelector<HTMLSelectElement>('#redes-cuenta')!;
  const elegir = (valor: string) => {
    selector().value = valor;
    selector().dispatchEvent(new Event('change'));
  };

  /**
   * Monta la página y responde el estado, las cuentas y las páginas (specs/008: van aparte); el
   * resumen queda a cargo de cada prueba.
   */
  async function montar(
    estado: EstadoRedes = ESTADO,
    cuentas: Cuentas = CUENTAS,
    paginas: Paginas = SIN_PAGINAS,
  ) {
    f = TestBed.createComponent(RedesPage);
    f.detectChanges();
    pedidoDePaginas().flush(paginas);
    http.expectOne((r) => r.url === '/api/admin/redes/estado').flush(estado);
    http.expectOne((r) => r.url === '/api/admin/redes/cuentas').flush(cuentas);
    await asentar();
  }

  async function abrir(estado: EstadoRedes = ESTADO, extra: Partial<ResumenCuenta> = {}) {
    await montar(estado);
    const pedido = pedidoDeResumen();
    pedido.flush(resumen(UNO, Number(pedido.request.params.get('dias')) as 30, extra));
    await asentar();
  }

  beforeEach(() => {
    CLAVES.forEach((c) => localStorage.removeItem(c));
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting()],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.verify();
    CLAVES.forEach((c) => localStorage.removeItem(c));
  });

  it('tiene su título y las cinco pestañas, con Resumen abierta la primera vez', async () => {
    await abrir();
    expect(el().querySelector('[role="tablist"]')?.getAttribute('aria-label')).toBe(
      'Secciones de Redes sociales',
    );
    expect(pestanas().map((p) => p.textContent?.trim())).toEqual([
      'Resumen',
      'Contenido',
      'Pipeline',
      'Calendario',
      'Generador',
    ]);
    expect(pestanas()[0].getAttribute('aria-selected')).toBe('true');
  });

  it('al cambiar de pestaña la recuerda en este navegador (FR-002), y una que ya no existe abre Resumen', async () => {
    await abrir();
    pestanas()[2].click();
    f.detectChanges();
    TestBed.tick();
    expect(localStorage.getItem(CLAVE_PESTANA)).toBe('pipeline');
    expect(el().querySelector('.vacio')?.textContent).toContain('pipeline');

    localStorage.setItem(CLAVE_PESTANA, 'agenda');
    await abrir();
    expect(pestanas()[0].getAttribute('aria-selected')).toBe('true');
  });

  it('abre la cuenta por defecto con 30 días y enseña quién es, el periodo y la fecha de los datos', async () => {
    await montar();
    const pedido = pedidoDeResumen();
    expect(pedido.request.url).toBe(`/api/admin/redes/cuentas/${UNO}/resumen`);
    expect(pedido.request.params.get('dias')).toBe('30');
    pedido.flush(resumen(UNO, 30));
    await asentar();

    expect(el().querySelector('h1')?.textContent).toBe('@cuenta.prueba.uno');
    expect(texto()).toContain('Cuenta de prueba · 2,360 seguidores · 148 publicaciones');
    expect(texto()).toContain(
      'Periodo 10/09/2026 – 10/10/2026 · comparado con los 30 días anteriores',
    );
    const opciones = [...el().querySelectorAll('option')].map((o) => o.textContent?.trim());
    expect(opciones).toEqual(['@cuenta.prueba.uno · 2,360 seg.', '@cuenta.prueba.dos · 74 seg.']);
    expect(el().querySelector('[aria-pressed="true"]')?.textContent?.trim()).toBe('30 días');
  });

  it('recuerda la cuenta y el periodo elegidos en este navegador (FR-007)', async () => {
    localStorage.setItem(CLAVE_CUENTA, DOS);
    localStorage.setItem(CLAVE_DIAS, '14');
    await montar();
    const pedido = pedidoDeResumen();
    expect(pedido.request.url).toContain(DOS);
    expect(pedido.request.params.get('dias')).toBe('14');
    pedido.flush(resumen(DOS, 14));
    await asentar();
    // El selector enseña la cuenta abierta, aunque no sea la primera de la lista (antes enseñaba
    // la primera: el valor se fijaba antes de que existieran las opciones). Un valor de solo
    // dígitos es el que guardaba la 006: se lee como Instagram (specs/008).
    expect(selector().selectedIndex).toBe(1);
    expect(selector().value).toBe(`ig:${DOS}`);
  });

  it('cambiar el periodo o la cuenta pide el resumen otra vez y lo recuerda', async () => {
    await abrir();
    [...el().querySelectorAll<HTMLButtonElement>('.periodos button')][0].click();
    const porPeriodo = pedidoDeResumen();
    expect(porPeriodo.request.params.get('dias')).toBe('7');
    porPeriodo.flush(resumen(UNO, 7));
    await asentar();
    expect(localStorage.getItem(CLAVE_DIAS)).toBe('7');

    elegir(`ig:${DOS}`);
    const porCuenta = pedidoDeResumen();
    expect(porCuenta.request.url).toContain(DOS);
    porCuenta.flush(resumen(DOS, 7));
    await asentar();
    expect(localStorage.getItem(CLAVE_CUENTA)).toBe(`ig:${DOS}`);
    expect(el().querySelector('h1')?.textContent).toBe('@cuenta.prueba.dos');
  });

  it('«Actualizar» vuelve a pedir todo a Meta con actualizar=true y se desactiva mientras carga', async () => {
    await abrir();
    const boton = [...el().querySelectorAll('button')].find(
      (b) => b.textContent?.trim() === 'Actualizar',
    )!;
    boton.click();
    f.detectChanges();
    expect(boton.disabled).toBe(true);
    expect(boton.textContent?.trim()).toBe('Actualizando…');

    const estado = http.expectOne((r) => r.url === '/api/admin/redes/estado');
    const cuentas = http.expectOne((r) => r.url === '/api/admin/redes/cuentas');
    const paginas = pedidoDePaginas();
    expect(estado.request.params.get('actualizar')).toBe('true');
    expect(cuentas.request.params.get('actualizar')).toBe('true');
    expect(paginas.request.params.get('actualizar')).toBe('true');
    paginas.flush(SIN_PAGINAS);
    estado.flush(ESTADO);
    cuentas.flush(CUENTAS);
    await asentar();
    const pedido = pedidoDeResumen();
    expect(pedido.request.params.get('actualizar')).toBe('true');
    pedido.flush(resumen(UNO, 30));
    await asentar();
    expect(boton.disabled).toBe(false);
  });

  it('avisa de la clave temporal con su fecha, y de la copia guardada con su motivo (FR-013, FR-014)', async () => {
    await abrir(
      { modo: 'meta', clave: 'TEMPORAL', venceEn: '2026-10-12T03:00:00Z' },
      { copia: true, copiaMotivo: 'Meta no respondió.' },
    );
    const avisos = [...el().querySelectorAll('.aviso-cabecera')].map((a) => a.textContent?.trim());
    expect(avisos[0]).toContain('La clave de Meta es temporal: vence el 11/10/2026');
    expect(avisos[1]).toContain('Se muestra la última copia guardada');
    expect(avisos[1]).toContain('Meta no respondió.');
    expect(el().querySelector('.aviso-cabecera')?.getAttribute('role')).toBe('status');
  });

  it('una clave inválida, o sin cuentas por un 503, se avisa con urgencia y sin inventar cifras', async () => {
    f = TestBed.createComponent(RedesPage);
    f.detectChanges();
    http
      .expectOne((r) => r.url === '/api/admin/redes/estado')
      .flush({ modo: 'meta', clave: 'INVALIDA' });
    http
      .expectOne((r) => r.url === '/api/admin/redes/cuentas')
      .flush({ codigo: 'CLAVE_INVALIDA' }, { status: 503, statusText: 'No disponible' });
    pedidoDePaginas().flush(
      { codigo: 'CLAVE_INVALIDA' },
      { status: 503, statusText: 'No disponible' },
    );
    await asentar();

    const alertas = [...el().querySelectorAll('[role="alert"]')].map((a) => a.textContent?.trim());
    expect(alertas[0]).toContain('La clave de Meta no es válida');
    expect(alertas[1]).toContain('venció o no es válida');
    // El mismo fallo de las páginas no se repite (specs/008).
    expect(el().querySelectorAll('.aviso-cabecera')).toHaveLength(2);
    expect(el().querySelector('select')).toBeNull();
    expect(texto()).not.toContain('seguidores');
  });

  it('la foto va sin referrer y, si no carga (la URL de Meta caduca), quedan las iniciales', async () => {
    await montar();
    pedidoDeResumen().flush(
      resumen(UNO, 30, {
        cuenta: { igId: UNO, usuario: 'cuenta.prueba.uno', foto: 'https://cdn.prueba/foto.jpg' },
      }),
    );
    await asentar();
    const foto = el().querySelector('img.foto')!;
    expect(foto.getAttribute('referrerpolicy')).toBe('no-referrer');
    foto.dispatchEvent(new Event('error'));
    f.detectChanges();
    expect(el().querySelector('img.foto')).toBeNull();
    expect(el().querySelector('app-avatar')).not.toBeNull();
  });

  it('una respuesta vieja no pisa a la de la cuenta elegida después', async () => {
    await montar();
    const primera = pedidoDeResumen();
    elegir(`ig:${DOS}`);
    const segunda = pedidoDeResumen();
    segunda.flush(resumen(DOS, 30));
    await asentar();
    primera.flush(resumen(UNO, 30));
    await asentar();
    expect(el().querySelector('h1')?.textContent).toBe('@cuenta.prueba.dos');
  });

  describe('la ficha en Contenido (specs/008, T026)', () => {
    const pedidoDeFicha = (id: string): TestRequest =>
      http.expectOne((r) => r.url === `/api/admin/redes/cuentas/${UNO}/publicaciones/${id}`);
    const fila = (id: string) => el().querySelector<HTMLButtonElement>('#' + idFila(id))!;
    const panel = () => el().querySelector('app-ficha-publicacion');
    const escape = (en: Element) =>
      en.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));

    async function abrirContenido() {
      localStorage.setItem(CLAVE_PESTANA, 'contenido');
      await abrir(ESTADO, { publicaciones: PUBLICACIONES });
      expect(panel()).toBeNull();
    }

    it('tocar una fila abre su ficha al lado, con la fila marcada y la lista intacta', async () => {
      await abrirContenido();
      const filas = [...el().querySelectorAll('tbody tr')];
      fila('uno-1').click();
      f.detectChanges();
      pedidoDeFicha('uno-1').flush(fichaDe(PUBLICACIONES[0]));
      await asentar();

      expect(panel()).not.toBeNull();
      expect(el().querySelector('.contenido')?.classList).toContain('con-ficha');
      // Con la ficha al lado, la tabla se queda con el texto y el alcance (specs/008, 1366 px).
      expect(el().querySelector('app-contenido-redes table')?.classList).toContain('compacta');
      expect(fila('uno-1').getAttribute('aria-current')).toBe('true');
      expect(el().querySelector('aside h2')?.textContent?.trim()).toBe(
        'Post de @cuenta.prueba.uno',
      );
      expect(document.activeElement).toBe(el().querySelector('aside h2'));
      // La lista no se volvió a pintar (SC-004).
      expect([...el().querySelectorAll('tbody tr')]).toEqual(filas);
      // El enlace a Instagram está en la ficha (FR-004).
      expect(el().querySelector('aside a')?.getAttribute('href')).toBe(
        'https://www.instagram.com/p/uno-1/',
      );
    });

    it('tocar otra fila cambia la ficha sin cerrarla', async () => {
      await abrirContenido();
      fila('uno-1').click();
      f.detectChanges();
      pedidoDeFicha('uno-1').flush(fichaDe(PUBLICACIONES[0]));
      await asentar();
      const aside = el().querySelector('aside');

      fila('uno-3').click();
      f.detectChanges();
      pedidoDeFicha('uno-3').flush(fichaDe(PUBLICACIONES[1]));
      await asentar();
      expect(el().querySelector('aside')).toBe(aside);
      expect(el().querySelector('aside h2')?.textContent?.trim()).toBe(
        'Reel de @cuenta.prueba.uno',
      );
      expect(fila('uno-1').getAttribute('aria-current')).toBeNull();
      expect(fila('uno-3').getAttribute('aria-current')).toBe('true');
    });

    it('Escape cierra el panel y el foco vuelve al botón de la fila', async () => {
      await abrirContenido();
      fila('uno-3').click();
      f.detectChanges();
      pedidoDeFicha('uno-3').flush(fichaDe(PUBLICACIONES[1]));
      await asentar();

      escape(el().querySelector('aside h2')!);
      f.detectChanges();
      expect(panel()).toBeNull();
      expect(el().querySelector('.contenido')?.classList).not.toContain('con-ficha');
      expect(el().querySelector('app-contenido-redes table')?.classList).not.toContain('compacta');
      expect(document.activeElement).toBe(fila('uno-3'));
      expect(fila('uno-3').getAttribute('aria-current')).toBeNull();
    });

    it('«Cerrar», o Escape desde la lista, también lo cierran y devuelven el foco', async () => {
      await abrirContenido();
      fila('uno-1').click();
      f.detectChanges();
      pedidoDeFicha('uno-1').flush(fichaDe(PUBLICACIONES[0]));
      await asentar();
      [...el().querySelectorAll('aside button')]
        .find((b) => b.textContent?.trim() === 'Cerrar')!
        .dispatchEvent(new MouseEvent('click', { bubbles: true }));
      f.detectChanges();
      expect(panel()).toBeNull();
      expect(document.activeElement).toBe(fila('uno-1'));

      fila('uno-3').click();
      f.detectChanges();
      pedidoDeFicha('uno-3').flush(fichaDe(PUBLICACIONES[1]));
      await asentar();
      fila('uno-1').focus();
      escape(fila('uno-1'));
      f.detectChanges();
      expect(panel()).toBeNull();
      expect(document.activeElement).toBe(fila('uno-3'));
    });

    it('cambiar de cuenta o de pestaña cierra la ficha', async () => {
      await abrirContenido();
      fila('uno-1').click();
      f.detectChanges();
      pedidoDeFicha('uno-1').flush(fichaDe(PUBLICACIONES[0]));
      await asentar();

      pestanas()[0].click();
      f.detectChanges();
      TestBed.tick();
      pestanas()[1].click();
      f.detectChanges();
      TestBed.tick();
      expect(panel()).toBeNull();

      fila('uno-1').click();
      f.detectChanges();
      pedidoDeFicha('uno-1').flush(fichaDe(PUBLICACIONES[0]));
      await asentar();
      elegir(`ig:${DOS}`);
      f.detectChanges();
      expect(panel()).toBeNull();
      pedidoDeResumen().flush(resumen(DOS, 30));
      await asentar();
    });
  });

  describe('las páginas de Facebook (specs/008, T033 y T034)', () => {
    const pedidoDePublicaciones = (paginaId: string): TestRequest =>
      http.expectOne((r) => r.url === `/api/admin/redes/paginas/${paginaId}/publicaciones`);
    const grupos = () =>
      [...el().querySelectorAll('optgroup')].map((g) => ({
        grupo: g.label,
        opciones: [...g.querySelectorAll('option')].map((o) => [o.value, o.textContent?.trim()]),
      }));
    const avisoDePermisos = () => el().querySelector('.permisos');

    /**
     * Elige una página y responde lo que pida la pestaña abierta: sus publicaciones en Contenido, o
     * su resumen en Resumen (historia 4). Una sola cosa cada vez.
     */
    async function elegirPagina(
      paginaId = PAG_UNO,
      extra: Partial<PublicacionesPagina> = {},
      extraResumen: Partial<ResumenPagina> = {},
    ) {
      elegir(`fb:${paginaId}`);
      const base = `/api/admin/redes/paginas/${paginaId}`;
      const publicaciones = http.match((r) => r.url === `${base}/publicaciones`);
      const resumenes = http.match((r) => r.url === `${base}/resumen`);
      expect(publicaciones.length + resumenes.length).toBe(1);
      publicaciones.forEach((p) => p.flush(publicacionesDe(paginaId, extra)));
      resumenes.forEach((p) =>
        p.flush(
          resumenPaginaDe(paginaId, Number(p.request.params.get('dias')) as 30, extraResumen),
        ),
      );
      await asentar();
    }

    it('lee la elección guardada: ig: o fb:, y solo dígitos (la 006) es Instagram', () => {
      expect(leerEleccion('ig:123')).toEqual({ red: 'ig', id: '123' });
      expect(leerEleccion('fb:456')).toEqual({ red: 'fb', id: '456' });
      expect(leerEleccion('789')).toEqual({ red: 'ig', id: '789' });
      expect(leerEleccion('tw:1')).toBeNull();
      expect(leerEleccion('fb:')).toBeNull();
      expect(leerEleccion(null)).toBeNull();
      expect([0, 1, 2].map((i) => separador(i, 3))).toEqual([', ', ' y ', '']);
    });

    it('un solo selector con dos grupos, «Instagram» y «Facebook» (FR-017)', async () => {
      await montar(ESTADO, CUENTAS, PAGINAS);
      pedidoDeResumen().flush(resumen(UNO, 30));
      await asentar();
      expect(el().querySelector('label[for="redes-cuenta"]')?.textContent?.trim()).toBe(
        'Cuenta de Instagram o página de Facebook',
      );
      expect(grupos()).toEqual([
        {
          grupo: 'Instagram',
          opciones: [
            [`ig:${UNO}`, '@cuenta.prueba.uno · 2,360 seg.'],
            [`ig:${DOS}`, '@cuenta.prueba.dos · 74 seg.'],
          ],
        },
        {
          grupo: 'Facebook',
          opciones: [
            [`fb:${PAG_UNO}`, 'Página de prueba uno'],
            [`fb:${PAG_DOS}`, 'Página de prueba dos · sin estadísticas'],
          ],
        },
      ]);
      expect(selector().value).toBe(`ig:${UNO}`);
    });

    it('elegir una página la recuerda como fb:{id}, pide sus publicaciones y enseña su Contenido, la más nueva arriba (FR-018, FR-035)', async () => {
      localStorage.setItem(CLAVE_PESTANA, 'contenido');
      await montar(ESTADO, CUENTAS, PAGINAS);
      pedidoDeResumen().flush(resumen(UNO, 30, { publicaciones: PUBLICACIONES }));
      await asentar();

      await elegirPagina();
      expect(localStorage.getItem(CLAVE_CUENTA)).toBe(`fb:${PAG_UNO}`);
      expect(el().querySelector('h1')?.textContent).toBe('Página de prueba uno');
      expect(texto()).toContain('Página de Facebook');
      expect(el().querySelector('app-contenido-redes')).toBeNull();
      const filas = [...el().querySelectorAll('app-contenido-pagina tbody tr')];
      expect(filas.map((tr) => tr.querySelector('.abrir')?.textContent?.trim())).toEqual([
        'Una foto de la página',
        'Un evento',
      ]);
      expect(el().querySelector('app-contenido-pagina h2')?.textContent?.trim()).toBe(
        'Publicaciones más recientes',
      );
      expect(texto()).toContain('Periodo 10/09/2026 – 10/10/2026 · datos de Meta del 10/10/2026');
      expect(texto()).not.toContain('comparado con');
    });

    it('el orden de Contenido se recuerda por red: «Más alcance» en Instagram no cambia el de las páginas (dueño, 13/10)', async () => {
      // Dos de Instagram cuyo orden por fecha y por alcance no coincide.
      const DE_DOS: Publicacion[] = [
        {
          id: 'dos-1',
          tipo: 'POST',
          texto: 'Vieja con alcance',
          publicadaEn: '2026-09-02T12:00:00Z',
          alcance: 900,
        },
        {
          id: 'dos-2',
          tipo: 'REEL',
          texto: 'Nueva',
          publicadaEn: '2026-10-09T12:00:00Z',
          alcance: 100,
        },
      ];
      const textos = (sel: string) =>
        [...el().querySelectorAll(`${sel} tbody .abrir`)].map((b) => b.textContent?.trim());
      const pulsar = (texto: string) =>
        [...el().querySelectorAll<HTMLButtonElement>('.orden button')]
          .find((b) => b.textContent?.trim() === texto)!
          .click();

      localStorage.setItem(CLAVE_PESTANA, 'contenido');
      await montar(ESTADO, CUENTAS, PAGINAS);
      pedidoDeResumen().flush(resumen(UNO, 30, { publicaciones: DE_DOS }));
      await asentar();
      expect(textos('app-contenido-redes')).toEqual(['Nueva', 'Vieja con alcance']);
      pulsar('Más alcance');
      await asentar();
      expect(textos('app-contenido-redes')).toEqual(['Vieja con alcance', 'Nueva']);
      expect(localStorage.getItem(CLAVE_ORDEN_INSTAGRAM)).toBe('cifra');

      // La página sigue por fecha; su «Más espectadores» va aparte.
      await elegirPagina();
      expect(textos('app-contenido-pagina')).toEqual(['Una foto de la página', 'Un evento']);
      pulsar('Más espectadores');
      await asentar();
      expect(textos('app-contenido-pagina')).toEqual(['Un evento', 'Una foto de la página']);
      expect(localStorage.getItem(CLAVE_ORDEN_FACEBOOK)).toBe('cifra');
      pulsar('Más recientes');
      await asentar();
      expect(localStorage.getItem(CLAVE_ORDEN_FACEBOOK)).toBe('fecha');

      // De vuelta en Instagram, con su «Más alcance» recordado.
      elegir(`ig:${DOS}`);
      pedidoDeResumen().flush(resumen(DOS, 30, { publicaciones: DE_DOS }));
      await asentar();
      expect(el().querySelector('app-contenido-redes h2')?.textContent?.trim()).toBe(
        'Publicaciones con más alcance',
      );
      expect(textos('app-contenido-redes')).toEqual(['Vieja con alcance', 'Nueva']);
    });

    it('con la página elegida, el periodo solo cambia la marca, sin pedir nada a Meta', async () => {
      localStorage.setItem(CLAVE_PESTANA, 'contenido');
      await montar(ESTADO, CUENTAS, PAGINAS);
      pedidoDeResumen().flush(resumen(UNO, 30));
      await asentar();
      await elegirPagina();
      const marcadas = () => el().querySelectorAll('app-contenido-pagina tbody .punto').length;
      expect(marcadas()).toBe(1);

      [...el().querySelectorAll<HTMLButtonElement>('.periodos button')][0].click();
      await asentar();
      expect(localStorage.getItem(CLAVE_DIAS)).toBe('7');
      expect(texto()).toContain('Periodo 03/10/2026 – 10/10/2026');
      expect(marcadas()).toBe(1);
      http.expectNone((r) => r.url.includes('/resumen') || r.url.includes('/publicaciones'));
    });

    it('al volver, se abre la página guardada y el selector la enseña, aunque sus opciones lleguen después', async () => {
      localStorage.setItem(CLAVE_CUENTA, `fb:${PAG_DOS}`);
      f = TestBed.createComponent(RedesPage);
      f.detectChanges();
      http.expectOne((r) => r.url === '/api/admin/redes/estado').flush(ESTADO);
      http.expectOne((r) => r.url === '/api/admin/redes/cuentas').flush(CUENTAS);
      await asentar();
      // Instagram ya está en el selector; la página espera a la lista de páginas.
      http.expectNone((r) => r.url.endsWith('/resumen'));
      pedidoDePaginas().flush(PAGINAS);
      await asentar();
      // Con Resumen abierta, se pide el resumen de la página y no sus publicaciones.
      http.expectNone((r) => r.url.endsWith('/publicaciones'));
      pedidoDeResumenPagina(PAG_DOS).flush(resumenPaginaDe(PAG_DOS, 30));
      await asentar();

      expect(el().querySelector('h1')?.textContent).toBe('Página de prueba dos');
      expect(selector().value).toBe(`fb:${PAG_DOS}`);
      expect(selector().selectedIndex).toBe(3);
      expect(selector().options[selector().selectedIndex].selected).toBe(true);
    });

    it('una página guardada que la clave ya no lee abre la cuenta de Instagram por defecto', async () => {
      localStorage.setItem(CLAVE_CUENTA, `fb:${PAG_DOS}`);
      await montar(ESTADO, CUENTAS, { ...PAGINAS, paginas: [PAGINAS.paginas[0]] });
      const pedido = pedidoDeResumen();
      expect(pedido.request.url).toContain(UNO);
      pedido.flush(resumen(UNO, 30));
      await asentar();
      expect(selector().value).toBe(`ig:${UNO}`);
    });

    describe('el Resumen de una página (T047)', () => {
      const resumenVisto = () => el().querySelector('app-resumen-pagina');
      const periodo = (dias: number) =>
        [...el().querySelectorAll<HTMLButtonElement>('.periodos button')].find(
          (b) => b.textContent?.trim() === `${dias} días`,
        )!;

      async function abrirPaginaEnResumen(extraResumen: Partial<ResumenPagina> = {}) {
        await montar(ESTADO, CUENTAS, PAGINAS);
        pedidoDeResumen().flush(resumen(UNO, 30));
        await asentar();
        await elegirPagina(PAG_UNO, {}, extraResumen);
      }

      it('con una página, Resumen pide su resumen con el periodo y lo enseña, con la línea del periodo y los seguidores (sustituye el estado vacío)', async () => {
        await montar(ESTADO, CUENTAS, PAGINAS);
        pedidoDeResumen().flush(resumen(UNO, 30));
        await asentar();
        elegir(`fb:${PAG_UNO}`);
        const pedido = pedidoDeResumenPagina(PAG_UNO);
        expect(pedido.request.method).toBe('GET');
        expect(pedido.request.params.get('dias')).toBe('30');
        expect(pedido.request.params.has('actualizar')).toBe(false);
        http.expectNone((r) => r.url.endsWith('/publicaciones'));
        pedido.flush(resumenPaginaDe(PAG_UNO, 30));
        await asentar();

        expect(resumenVisto()).not.toBeNull();
        expect(el().querySelector('app-resumen-redes')).toBeNull();
        expect(el().querySelector('app-estado-vacio')).toBeNull();
        expect(texto()).not.toContain('todavía no está');
        expect(texto()).toContain('Página de Facebook · 2,360 seguidores');
        expect(texto()).toContain(
          'Periodo 06/10/2026 – 13/10/2026 · comparado con los 30 días anteriores · datos de Meta del 13/10/2026',
        );
        expect(texto()).toContain('No disponible para este periodo');
      });

      it('cambiar el periodo en Resumen pide el de la página con los días nuevos', async () => {
        await abrirPaginaEnResumen();
        periodo(7).click();
        await asentar();
        const pedido = pedidoDeResumenPagina(PAG_UNO);
        expect(pedido.request.params.get('dias')).toBe('7');
        pedido.flush(resumenPaginaDe(PAG_UNO, 7));
        await asentar();
        expect(localStorage.getItem(CLAVE_DIAS)).toBe('7');
        expect(texto()).toContain('comparado con los 7 días anteriores');
        expect(texto()).not.toContain('No disponible para este periodo');
      });

      it('cada pestaña pide lo suyo una vez: Contenido sus publicaciones, y Resumen, si cambió el periodo', async () => {
        await abrirPaginaEnResumen();
        pestanas()[1].click();
        await asentar();
        pedidoDePublicaciones(PAG_UNO).flush(publicacionesDe(PAG_UNO));
        await asentar();
        expect(el().querySelector('app-contenido-pagina')).not.toBeNull();

        // Volver a Resumen no lo pide otra vez.
        pestanas()[0].click();
        await asentar();
        http.expectNone((r) => r.url.includes('/paginas/'));
        expect(resumenVisto()).not.toBeNull();

        // En Contenido el periodo no pide nada; al volver a Resumen, sí, con los días nuevos.
        pestanas()[1].click();
        await asentar();
        periodo(14).click();
        await asentar();
        http.expectNone((r) => r.url.includes('/paginas/'));
        pestanas()[0].click();
        await asentar();
        const pedido = pedidoDeResumenPagina(PAG_UNO);
        expect(pedido.request.params.get('dias')).toBe('14');
        pedido.flush(resumenPaginaDe(PAG_UNO, 14));
        await asentar();
      });

      it('«Actualizar» en Resumen vuelve a pedir el de la página a Meta y dice a qué hora se leyó (escenario 7)', async () => {
        await abrirPaginaEnResumen();
        const boton = [...el().querySelectorAll<HTMLButtonElement>('.controles > button')].find(
          (b) => b.textContent?.includes('Actualizar'),
        )!;
        boton.click();
        await asentar();
        pedidoDePaginas().flush(PAGINAS);
        http.expectOne((r) => r.url === '/api/admin/redes/estado').flush(ESTADO);
        http.expectOne((r) => r.url === '/api/admin/redes/cuentas').flush(CUENTAS);
        await asentar();
        const pedido = pedidoDeResumenPagina(PAG_UNO);
        expect(pedido.request.params.get('actualizar')).toBe('true');
        pedido.flush(resumenPaginaDe(PAG_UNO, 30, { generadoEn: '2026-10-13T16:45:00Z' }));
        await asentar();
        expect(texto()).toContain('datos de Meta del 13/10/2026, 11:45');
      });

      it('la copia guardada del resumen se avisa con su fecha y su motivo (escenario 4)', async () => {
        await abrirPaginaEnResumen({ copia: true, copiaMotivo: 'Meta no respondió.' });
        const avisos = [...el().querySelectorAll('.aviso-cabecera')].map((a) =>
          a.textContent?.trim(),
        );
        expect(avisos[0]).toContain('Se muestra la última copia guardada, del 13/10/2026');
        expect(avisos[0]).toContain('Meta no respondió.');
      });

      it('sin copia, el fallo de Meta es un error claro y no se inventa ninguna cifra (escenario 4)', async () => {
        await montar(ESTADO, CUENTAS, PAGINAS);
        pedidoDeResumen().flush(resumen(UNO, 30));
        await asentar();
        elegir(`fb:${PAG_UNO}`);
        pedidoDeResumenPagina(PAG_UNO).flush(
          { codigo: 'META_NO_DISPONIBLE' },
          { status: 502, statusText: 'Meta no respondió' },
        );
        await asentar();
        expect(el().querySelector('[role="alert"]')?.textContent).toContain(
          'Meta no respondió y no hay una copia guardada para enseñar.',
        );
        expect(resumenVisto()).toBeNull();
        expect(texto()).toContain('No hay datos de esta página para enseñar.');
      });

      it('sin la tarea «Estadísticas»: lo dice, no enseña cifras y lleva a Contenido con el foco en su pestaña (escenario 3)', async () => {
        await montar(ESTADO, CUENTAS, PAGINAS);
        pedidoDeResumen().flush(resumen(UNO, 30));
        await asentar();
        await elegirPagina(
          PAG_DOS,
          {},
          {
            indicadores: {},
            avisos: ['SIN_PERMISO_ESTADISTICAS'],
          },
        );
        expect(el().querySelector('app-resumen-pagina .indicadores')).toBeNull();
        expect(el().querySelector('app-resumen-pagina .aviso')?.textContent).toContain(
          'no tiene la tarea «Estadísticas» (ANALYZE)',
        );
        expect(texto()).toContain('Periodo 06/10/2026 – 13/10/2026 · datos de Meta del');
        expect(texto()).not.toContain('comparado con');
        el().querySelector<HTMLButtonElement>('app-resumen-pagina .sin-permiso button')!.click();
        await asentar();
        pedidoDePublicaciones(PAG_DOS).flush(publicacionesDe(PAG_DOS));
        await asentar();
        expect(pestanas()[1].getAttribute('aria-selected')).toBe('true');
        expect(document.activeElement).toBe(pestanas()[1]);
        expect(el().querySelector('app-contenido-pagina')).not.toBeNull();
      });
    });

    it('volver a una cuenta de Instagram pide su resumen y quita lo de la página', async () => {
      await montar(ESTADO, CUENTAS, PAGINAS);
      pedidoDeResumen().flush(resumen(UNO, 30));
      await asentar();
      await elegirPagina();
      elegir(`ig:${DOS}`);
      pedidoDeResumen().flush(resumen(DOS, 30));
      await asentar();
      expect(el().querySelector('h1')?.textContent).toBe('@cuenta.prueba.dos');
      expect(el().querySelector('app-resumen-redes')).not.toBeNull();
      expect(localStorage.getItem(CLAVE_CUENTA)).toBe(`ig:${DOS}`);
    });

    it('sin permisos de Facebook: dice cuáles por su nombre y qué hace el dueño, e Instagram sigue (FR-020)', async () => {
      await montar(
        {
          ...ESTADO,
          permisos: ['pages_show_list', 'instagram_basic'],
          faltanFacebook: ['read_insights'],
        },
        CUENTAS,
        {
          paginas: [],
          faltanFacebook: ['pages_read_engagement', 'read_insights', 'pages_read_user_content'],
          copia: false,
        },
      );
      pedidoDeResumen().flush(resumen(UNO, 30));
      await asentar();

      const aviso = avisoDePermisos()!;
      expect(aviso.getAttribute('role')).toBe('status');
      expect([...aviso.querySelectorAll('code')].map((c) => c.textContent)).toEqual([
        'read_insights',
        'pages_read_engagement',
        'pages_read_user_content',
      ]);
      const dicho = aviso.textContent?.replace(/\s+/g, ' ').trim();
      expect(dicho).toContain(
        'Faltan permisos de Facebook en la clave de Meta: read_insights, pages_read_engagement y pages_read_user_content. Sin ellos no se pueden ver las páginas de Facebook. Instagram sigue funcionando igual.',
      );
      expect(dicho).toContain(
        'el dueño añade esos permisos a la app «Renaser Command Center» en Meta, genera una clave nueva del usuario del sistema con ellos y la pone en el servidor.',
      );
      // Instagram, igual: su cuenta, su resumen y ningún grupo de Facebook.
      expect(el().querySelector('h1')?.textContent).toBe('@cuenta.prueba.uno');
      expect(grupos().map((g) => g.grupo)).toEqual(['Instagram']);
      expect(el().querySelector('[role="alert"]')).toBeNull();
    });

    it('con todos los permisos no hay aviso de permisos', async () => {
      await montar(ESTADO, CUENTAS, PAGINAS);
      pedidoDeResumen().flush(resumen(UNO, 30));
      await asentar();
      expect(avisoDePermisos()).toBeNull();
    });

    it('si las páginas fallan, Instagram no se entera y un aviso lo dice', async () => {
      f = TestBed.createComponent(RedesPage);
      f.detectChanges();
      pedidoDePaginas().flush(
        { codigo: 'META_NO_DISPONIBLE' },
        { status: 502, statusText: 'Meta no respondió' },
      );
      http.expectOne((r) => r.url === '/api/admin/redes/estado').flush(ESTADO);
      http.expectOne((r) => r.url === '/api/admin/redes/cuentas').flush(CUENTAS);
      await asentar();
      pedidoDeResumen().flush(resumen(UNO, 30));
      await asentar();

      expect(el().querySelector('h1')?.textContent).toBe('@cuenta.prueba.uno');
      expect(el().querySelector('app-resumen-redes')).not.toBeNull();
      const avisos = [...el().querySelectorAll('.aviso-cabecera')].map((a) =>
        a.textContent?.trim(),
      );
      expect(avisos).toEqual([
        'Las páginas de Facebook no se pudieron leer. Meta no respondió y no hay una copia guardada para enseñar. Instagram funciona igual.',
      ]);
      expect(el().querySelector('[role="alert"]')).toBeNull();
      expect(grupos().map((g) => g.grupo)).toEqual(['Instagram']);
    });

    it('la copia guardada de las publicaciones de una página se avisa con su fecha y su motivo', async () => {
      localStorage.setItem(CLAVE_PESTANA, 'contenido');
      await montar(ESTADO, CUENTAS, PAGINAS);
      pedidoDeResumen().flush(resumen(UNO, 30));
      await asentar();
      await elegirPagina(PAG_UNO, { copia: true, copiaMotivo: 'Meta no respondió.' });
      const avisos = [...el().querySelectorAll('.aviso-cabecera')].map((a) =>
        a.textContent?.trim(),
      );
      expect(avisos[0]).toContain('Se muestra la última copia guardada, del 10/10/2026');
      expect(avisos[0]).toContain('Meta no respondió.');
    });

    it('una página sin la tarea «Estadísticas» enseña sus publicaciones sin cifras y dice por qué', async () => {
      localStorage.setItem(CLAVE_PESTANA, 'contenido');
      await montar(ESTADO, CUENTAS, PAGINAS);
      pedidoDeResumen().flush(resumen(UNO, 30));
      await asentar();
      await elegirPagina(PAG_DOS);
      expect(texto()).toContain('Página de Facebook · sin permiso de estadísticas');
      expect(el().querySelector('app-contenido-pagina .aviso')?.textContent).toContain(
        'Meta no da las cifras de esta página',
      );
      expect(el().querySelectorAll('app-contenido-pagina thead th')).toHaveLength(1);

      // Resumen pide el de la página, que llega con su aviso y sin cifras (T047).
      pestanas()[0].click();
      await asentar();
      pedidoDeResumenPagina(PAG_DOS).flush(
        resumenPaginaDe(PAG_DOS, 30, { indicadores: {}, avisos: ['SIN_PERMISO_ESTADISTICAS'] }),
      );
      await asentar();
      expect(el().querySelector('app-resumen-pagina .aviso')?.textContent).toContain(
        'Meta no da las estadísticas de esta página',
      );
      expect(el().querySelector('app-resumen-pagina .indicadores')).toBeNull();
    });

    describe('la ficha de Facebook en Contenido (T040)', () => {
      const pedidoDeFicha = (id: string): TestRequest =>
        http.expectOne((r) => r.url === `/api/admin/redes/paginas/${PAG_UNO}/publicaciones/${id}`);
      const fila = (id: string) => el().querySelector<HTMLButtonElement>('#' + idFila(id))!;
      const panel = () => el().querySelector('app-ficha-publicacion');
      const FOTO = `${PAG_UNO}_1`;
      const EVENTO = `${PAG_UNO}_2`;

      function fichaFb(id: string): FichaFacebook {
        return {
          red: 'FACEBOOK',
          id,
          paginaId: PAG_UNO,
          paginaNombre: 'Página de prueba uno',
          tipo: id === FOTO ? 'FOTO' : 'EVENTO',
          enlace: `https://www.facebook.com/${id}`,
          compartida: false,
          medios: [],
          resumen: {},
          publico: {},
          interacciones: {},
          reproduccion: null,
          avisos: [],
          generadoEn: '2026-10-13T15:00:00Z',
          copia: false,
        };
      }

      async function abrirPagina() {
        localStorage.setItem(CLAVE_PESTANA, 'contenido');
        await montar(ESTADO, CUENTAS, PAGINAS);
        pedidoDeResumen().flush(resumen(UNO, 30, { publicaciones: PUBLICACIONES }));
        await asentar();
        await elegirPagina();
        expect(panel()).toBeNull();
      }

      async function tocar(id: string) {
        fila(id).click();
        f.detectChanges();
        pedidoDeFicha(id).flush(fichaFb(id));
        await asentar();
      }

      it('tocar una fila de la página abre su ficha de Facebook al lado, con la lista compacta e intacta', async () => {
        await abrirPagina();
        const filas = [...el().querySelectorAll('app-contenido-pagina tbody tr')];
        await tocar(FOTO);

        expect(panel()).not.toBeNull();
        expect(el().querySelector('app-ficha-facebook')).not.toBeNull();
        expect(el().querySelector('.contenido')?.classList).toContain('con-ficha');
        expect(el().querySelector('app-contenido-pagina table')?.classList).toContain('compacta');
        expect(fila(FOTO).getAttribute('aria-current')).toBe('true');
        expect(el().querySelector('aside h2')?.textContent?.trim()).toBe(
          'Foto de Página de prueba uno',
        );
        expect(document.activeElement).toBe(el().querySelector('aside h2'));
        expect([...el().querySelectorAll('app-contenido-pagina tbody tr')]).toEqual(filas);
        expect(el().querySelector('aside a')?.getAttribute('href')).toBe(
          `https://www.facebook.com/${FOTO}`,
        );
      });

      it('tocar otra fila la cambia; Escape o «Cerrar» la cierran y el foco vuelve a la fila', async () => {
        await abrirPagina();
        await tocar(FOTO);
        const aside = el().querySelector('aside');
        await tocar(EVENTO);
        expect(el().querySelector('aside')).toBe(aside);
        expect(el().querySelector('aside h2')?.textContent?.trim()).toBe(
          'Evento de Página de prueba uno',
        );
        expect(fila(FOTO).getAttribute('aria-current')).toBeNull();

        el()
          .querySelector('aside h2')!
          .dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
        f.detectChanges();
        expect(panel()).toBeNull();
        expect(el().querySelector('app-contenido-pagina table')?.classList).not.toContain(
          'compacta',
        );
        expect(document.activeElement).toBe(fila(EVENTO));

        await tocar(FOTO);
        [...el().querySelectorAll('aside button')]
          .find((b) => b.textContent?.trim() === 'Cerrar')!
          .dispatchEvent(new MouseEvent('click', { bubbles: true }));
        f.detectChanges();
        expect(panel()).toBeNull();
        expect(document.activeElement).toBe(fila(FOTO));
      });

      it('cambiar a una cuenta de Instagram cierra la ficha de la página', async () => {
        await abrirPagina();
        await tocar(FOTO);
        elegir(`ig:${UNO}`);
        f.detectChanges();
        expect(panel()).toBeNull();
        pedidoDeResumen().flush(resumen(UNO, 30, { publicaciones: PUBLICACIONES }));
        await asentar();
        expect(panel()).toBeNull();
        expect(el().querySelector('.contenido')?.classList).not.toContain('con-ficha');
      });
    });
  });
});
