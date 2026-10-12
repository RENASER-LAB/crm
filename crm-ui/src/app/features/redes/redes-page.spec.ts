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
  FichaInstagram,
  Publicacion,
  ResumenCuenta,
} from '../../core/redes/redes-api';
import { idFila } from './contenido-redes';
import { CLAVE_CUENTA, CLAVE_DIAS, CLAVE_PESTANA, RedesPage } from './redes-page';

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

const CLAVES = [CLAVE_PESTANA, CLAVE_CUENTA, CLAVE_DIAS];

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
  const pedidoDeResumen = (): TestRequest => http.expectOne((r) => r.url.endsWith('/resumen'));

  /** Monta la página y responde el estado y las cuentas; el resumen queda a cargo de cada prueba. */
  async function montar(estado: EstadoRedes = ESTADO, cuentas: Cuentas = CUENTAS) {
    f = TestBed.createComponent(RedesPage);
    f.detectChanges();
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
    // la primera: el valor se fijaba antes de que existieran las opciones).
    const selector = el().querySelector<HTMLSelectElement>('#redes-cuenta')!;
    expect(selector.selectedIndex).toBe(1);
    expect(selector.value).toBe(DOS);
  });

  it('cambiar el periodo o la cuenta pide el resumen otra vez y lo recuerda', async () => {
    await abrir();
    [...el().querySelectorAll<HTMLButtonElement>('.periodos button')][0].click();
    const porPeriodo = pedidoDeResumen();
    expect(porPeriodo.request.params.get('dias')).toBe('7');
    porPeriodo.flush(resumen(UNO, 7));
    await asentar();
    expect(localStorage.getItem(CLAVE_DIAS)).toBe('7');

    const select = el().querySelector('select')!;
    select.value = DOS;
    select.dispatchEvent(new Event('change'));
    const porCuenta = pedidoDeResumen();
    expect(porCuenta.request.url).toContain(DOS);
    porCuenta.flush(resumen(DOS, 7));
    await asentar();
    expect(localStorage.getItem(CLAVE_CUENTA)).toBe(DOS);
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
    expect(estado.request.params.get('actualizar')).toBe('true');
    expect(cuentas.request.params.get('actualizar')).toBe('true');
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
    await asentar();

    const alertas = [...el().querySelectorAll('[role="alert"]')].map((a) => a.textContent?.trim());
    expect(alertas[0]).toContain('La clave de Meta no es válida');
    expect(alertas[1]).toContain('venció o no es válida');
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
    const select = el().querySelector('select')!;
    select.value = DOS;
    select.dispatchEvent(new Event('change'));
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
      const select = el().querySelector('select')!;
      select.value = DOS;
      select.dispatchEvent(new Event('change'));
      f.detectChanges();
      expect(panel()).toBeNull();
      pedidoDeResumen().flush(resumen(DOS, 30));
      await asentar();
    });
  });
});
