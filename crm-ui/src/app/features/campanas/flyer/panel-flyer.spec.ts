import { LiveAnnouncer } from '@angular/cdk/a11y';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import type { FlyerVista, VersionFlyer } from '../../../core/api/models';
import { campanaDePrueba } from '../../../core/campanas/campanas-prueba';
import { SettingsStore } from '../../../core/settings/settings-store';
import { EXPORTAR_PNG, GUARDAR_ARCHIVO } from './descarga';
import { EditorMaquetacion } from './editor-maquetacion';
import { SinLetras } from './exportar-png';
import { MEDIR_IMAGEN } from './foto-flyer';
import { PanelFlyer } from './panel-flyer';
import { contenidoParaPlantilla, disenoParaPlantilla, marcaParaPlantilla } from './para-plantilla';

const C = 'c1';
const BASE = `/api/admin/campanas/${C}/flyer`;
const CONTENIDO = {
  antetitulo: 'SESIÓN PRIVADA',
  titular: 'Resuelves lo de todos',
  titularAcento: 'y lo tuyo espera',
  bajada: 'Una tarde para mirar tus prioridades con calma.',
  puntos: ['Tus prioridades, claras'],
  accion: 'RESERVA TU LUGAR',
  notaMargen: 'Lo que nadie te pregunta',
};
const DATOS = [
  { etiqueta: 'FECHA', valor: 'sábado 17 de octubre' },
  { etiqueta: 'HORA', valor: '5:00 p. m.' },
  { etiqueta: 'SEDE', valor: 'Auditorio Umacollo' },
];
const V1: VersionFlyer = {
  id: 'v1',
  numero: 1,
  angulo: 'ESPEJO',
  contenido: CONTENIDO,
  hallazgos: [],
  bloqueada: false,
};
const V2: VersionFlyer = {
  id: 'v2',
  numero: 2,
  angulo: 'CASO',
  contenido: { ...CONTENIDO, titular: 'Cambiar sí es posible' },
  hallazgos: [],
  bloqueada: false,
  sinCaso: true,
  titularSobra: 1,
};

function vista(cambios: Partial<FlyerVista> = {}): FlyerVista {
  return {
    campanaId: C,
    archivada: false,
    marca: { nombre: 'RENASER', firma: null },
    nombrePonente: 'Ana Torres',
    datos: DATOS,
    faltan: [],
    versiones: [{ id: 'v1', numero: 1, angulo: 'ESPEJO', origen: 'IA', enUso: true }],
    versionEnUso: V1,
    costo: { conocido: 0.008548, moneda: 'USD', usosSinCosto: 1 },
    ...cambios,
  } as FlyerVista;
}

describe('PanelFlyer', () => {
  let http: HttpTestingController;
  let f: ComponentFixture<PanelFlyer>;
  /** Los PNG que «salieron» y los archivos que «se guardaron». */
  let exportados: string[];
  let guardados: string[];
  let exportar: (svg: string) => Promise<Blob>;
  const el = () => f.nativeElement as HTMLElement;
  const texto = () => el().textContent ?? '';
  /** Un botón de la pantalla por cómo empieza su texto: el primero, en el orden de la página. */
  const boton = (etiqueta: string) =>
    [...el().querySelectorAll('button')].find((b) => b.textContent?.trim().startsWith(etiqueta));
  /** El SVG grande, el del lienzo: Diseños y la tira tienen los suyos, en pequeño. */
  const svgDelLienzo = () => el().querySelector('app-lienzo-flyer .lienzo svg');
  const textoDelLienzo = () =>
    Array.from(el().querySelectorAll('app-lienzo-flyer .lienzo svg text'))
      .map((t) => t.textContent)
      .join(' ')
      .replace(/\s+/g, ' ');
  /** La miniatura de la vN en la tira. */
  const mini = (n: number) =>
    [...el().querySelectorAll<HTMLButtonElement>('app-tira-versiones .miniatura')].find((m) =>
      m.querySelector('strong')?.textContent?.trim().startsWith(`v${n} ·`),
    )!;
  /** Abre una pestaña de la izquierda con el ratón, como la persona. */
  const pestana = async (nombre: string) => {
    [...el().querySelectorAll<HTMLElement>('[role="tab"]')]
      .find((t) => t.textContent?.trim() === nombre)!
      .click();
    await asentar();
  };
  /** El desplegable del formato, en la barra de arriba. */
  const selectFormato = () =>
    el().querySelector<HTMLSelectElement>('app-barra-flyer .formato select')!;
  /** Elige un formato en la barra de arriba, como la persona. */
  const formato = (nombre: string) => {
    const select = selectFormato();
    select.value = [...select.options].find((o) => o.textContent?.includes(nombre))!.value;
    select.dispatchEvent(new Event('change'));
    f.detectChanges();
  };
  /** «Descargar» de la barra: el formato que se ve. */
  const descargar = () => el().querySelector<HTMLButtonElement>('app-barra-flyer button.bajar')!;
  /** «Generar» de la tira, ya confirmado: son cuatro llamadas a la IA (FR-106). */
  const generar = () => {
    boton('Generar')!.click();
    f.detectChanges();
    boton('Generar las cuatro')!.click();
    f.detectChanges();
  };
  const asentar = async () => {
    await new Promise((r) => setTimeout(r));
    f.detectChanges();
  };

  beforeEach(() => {
    // La pestaña se recuerda en la sesión: cada prueba empieza en Diseños.
    sessionStorage.clear();
    exportados = [];
    guardados = [];
    exportar = async (svg) => {
      exportados.push(svg);
      return new Blob(['png'], { type: 'image/png' });
    };
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        {
          provide: ActivatedRoute,
          useValue: { snapshot: { paramMap: convertToParamMap({ id: C }) } },
        },
        { provide: EXPORTAR_PNG, useValue: (svg: string) => exportar(svg) },
        { provide: GUARDAR_ARCHIVO, useValue: (_: Blob, nombre: string) => guardados.push(nombre) },
        { provide: MEDIR_IMAGEN, useValue: async () => ({ ancho: 2000, alto: 3000 }) },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    // El chat de la pestaña Chat carga su conversación al nacer (T066): vacía, si la prueba no la atendió.
    http.match(`${BASE}/chat`).forEach((r) => r.flush([]));
    http.verify();
    sessionStorage.clear();
  });

  async function pintar(respuesta: FlyerVista) {
    f = TestBed.createComponent(PanelFlyer);
    f.detectChanges();
    http.expectOne(BASE).flush(respuesta);
    http
      .expectOne(`/api/admin/campanas/${C}`)
      .flush(campanaDePrueba({ id: C, eventoId: 'e1', nombre: 'Sábado' }));
    await asentar();
  }

  it('una sola vista: barra arriba, pestañas a la izquierda, lienzo al centro y tira abajo (FR-101)', async () => {
    await pintar(vista());
    const zonas = [...el().querySelector('.pantalla')!.children].map((z) =>
      z.tagName.toLowerCase(),
    );
    // El orden del DOM es el de tabulación: barra, pestañas, lienzo y tira.
    expect(zonas).toEqual(['header', 'app-pestanas-flyer', 'app-lienzo-flyer', 'div']);
    expect(el().querySelector('header app-barra-flyer .campana')?.textContent).toBe('Sábado');
    expect([...el().querySelectorAll('[role="tab"]')].map((t) => t.textContent?.trim())).toEqual([
      'Diseños',
      'Texto',
      'Foto',
      'Datos',
      'Chat',
    ]);
    expect(el().querySelector('.abajo app-tira-versiones')).not.toBeNull();
    // Diseños se abre la primera vez, con los cuatro diseños de la versión abierta.
    expect(el().querySelectorAll('app-disenos-flyer .miniatura')).toHaveLength(4);
  });

  it('compone la versión en uso en vertical, con las filas del servidor y sin la sede bajo la marca', async () => {
    await pintar(vista());
    const svg = svgDelLienzo();
    expect(svg?.getAttribute('width')).toBe('1080');
    expect(svg?.getAttribute('height')).toBe('1350');
    const leido = Array.from(svg!.querySelectorAll('text')).map((t) => t.textContent ?? '');
    const unido = leido.join(' ').replace(/\s+/g, ' ');
    expect(unido).toContain('RESUELVES LO DE TODOS');
    expect(leido).toContain('sábado 17 de octubre');
    expect(leido).toContain('ANA TORRES');
    expect(leido.filter((t) => /auditorio umacollo/i.test(t))).toHaveLength(1);
    expect(texto()).toContain('v1 · El espejo');
    expect(texto()).toContain('En uso');
    expect(boton('Poner en uso')).toBeUndefined();
    expect(el().querySelector('a.volver')?.getAttribute('href')).toBe('/eventos/e1/campanas');
  });

  it('compone cada versión en su diseño, con el programa y los datos del dorado (T059)', async () => {
    const dorada: VersionFlyer = {
      ...V1,
      id: 'v3',
      numero: 3,
      angulo: 'RECUPERA',
      diseno: 'DORADO',
    };
    await pintar(
      vista({
        versionEnUso: dorada,
        programa: 'Sistema de alto rendimiento',
        rolPonente: 'Arquitecta de empresarios',
        cupos: 30,
        modalidad: 'PRESENCIAL',
      }),
    );
    const svg = svgDelLienzo()!;
    const unido = Array.from(svg.querySelectorAll('text'))
      .map((t) => t.textContent ?? '')
      .join(' ');
    expect(svg.outerHTML).toContain('Playfair Display');
    expect(unido).toContain('SISTEMA DE ALTO');
    expect(unido).toContain('30 CUPOS');
    expect(unido).toContain('AUDITORIO UMACOLLO · PRESENCIAL');
    expect(unido).toContain('ARQUITECTA DE EMPRESARIOS');
    expect(texto()).not.toContain('El nombre del evento es largo');
  });

  it('si el nombre del evento no cabe en el diseño, avisa y deja descargar (R14)', async () => {
    await pintar(
      vista({
        versionEnUso: { ...V1, diseno: 'CLARO' },
        programa:
          'Programa intensivo de alto rendimiento para empresarias, emprendedores y creadores de contenido',
      }),
    );
    expect(texto()).toContain('El nombre del evento es largo para el diseño claro');
    expect(descargar().disabled).toBe(false);
  });

  it('el costo dice lo conocido y cuántos usos no tienen costo, nunca «0»', async () => {
    await pintar(vista());
    expect(el().querySelector('app-barra-flyer .costo')?.textContent).toContain(
      'Costo de IA: US$ 0.0085, más 1 uso con costo desconocido',
    );
  });

  it('qué versión se abre: la que está en uso; si no hay, la última; y tras generar, la primera nueva (US1)', async () => {
    // Sin versión en uso, la de número más alto, aunque el resumen venga desordenado.
    await pintar(
      vista({
        versionEnUso: null,
        versiones: [
          { id: 'v1', numero: 1, angulo: 'ESPEJO' },
          { id: 'v2', numero: 2, angulo: 'CASO' },
        ],
      }),
    );
    http.expectOne({ method: 'GET', url: `${BASE}/versiones/v2` }).flush(V2);
    await asentar();
    expect(el().querySelector('#t-version')?.textContent).toContain('v2 · El caso');
    expect(mini(2).getAttribute('aria-current')).toBe('true');

    // Tras generar, la primera de las nuevas, aunque la que quedó en uso sea otra.
    const V3: VersionFlyer = { ...V1, id: 'v3', numero: 3, angulo: 'RECUPERA', diseno: 'DORADO' };
    const V4: VersionFlyer = { ...V2, id: 'v4', numero: 4 };
    generar();
    http
      .expectOne(`${BASE}/generaciones`)
      .flush(
        { versiones: [V3, V4], fallidas: [], titularRepetido: false },
        { status: 201, statusText: 'Created' },
      );
    await asentar();
    http.expectOne(BASE).flush(
      vista({
        versionEnUso: V4,
        versiones: [
          { id: 'v4', numero: 4, enUso: true },
          { id: 'v3', numero: 3 },
          { id: 'v2', numero: 2 },
          { id: 'v1', numero: 1 },
        ],
      }),
    );
    await asentar();
    expect(el().querySelector('#t-version')?.textContent).toContain('v3 · Lo que recupera');
    expect(mini(3).getAttribute('aria-current')).toBe('true');
  });

  it('generar pide las cuatro con un idPeticion, enseña la primera nueva y ofrece ponerla en uso (T056, T069)', async () => {
    await pintar(vista());
    boton('Generar')!.click();
    f.detectChanges();
    // Antes de empezar dice que son cuatro llamadas a la IA, con cada ángulo y su diseño (FR-106).
    expect(el().querySelector('app-tira-versiones .confirmar')?.textContent).toContain(
      'El espejo · editorial, Lo que recupera · dorado, El caso · claro y El espejo · retrato',
    );
    http.expectNone(`${BASE}/generaciones`);
    boton('Generar las cuatro')!.click();
    f.detectChanges();
    expect(boton('Generando')?.getAttribute('aria-disabled')).toBe('true');

    const req = http.expectOne({ method: 'POST', url: `${BASE}/generaciones` });
    expect(req.request.body).toEqual({ idPeticion: expect.any(String) });
    req.flush(
      { versiones: [V2], fallidas: [], titularRepetido: false },
      { status: 201, statusText: 'Created' },
    );
    await asentar();
    http.expectOne(BASE).flush(vista({ versiones: [{ id: 'v2' }, { id: 'v1' }] }));
    await asentar();

    expect(texto()).toContain('v2 · El caso');
    expect(texto()).toContain('No está en uso');
    expect(texto()).toContain('«El caso» no encontró un caso verificable');
    expect(texto()).toContain('Al titular le sobra 1 palabra');

    boton('Poner en uso')!.click();
    const enUso = http.expectOne({ method: 'PUT', url: `${BASE}/en-uso` });
    expect(enUso.request.body).toEqual({ versionId: 'v2' });
    enUso.flush(vista({ versionEnUso: V2 }));
    await asentar();
    expect(texto()).toContain('En uso');
    expect(boton('Poner en uso')).toBeUndefined();
  });

  it('si la IA no está, lo dice con su motivo y ofrece escribirlo a mano; nada falla en silencio', async () => {
    await pintar(vista());
    generar();
    http
      .expectOne(`${BASE}/generaciones`)
      .flush(
        { detail: 'La IA no está disponible ahora: tiempo_agotado', motivo: 'tiempo_agotado' },
        { status: 503, statusText: 'No disponible' },
      );
    await asentar();
    expect(el().querySelector('[role="alert"]')?.textContent).toContain(
      'la IA tardó demasiado en responder',
    );
    expect(el().querySelector('[role="alert"]')?.textContent).toContain('escríbelo a mano');
    expect(boton('Generar')?.disabled).toBe(false);

    // T041: el aviso trae su propio «Escribir a mano», que abre el editor vacío en Texto (FR-016).
    const enElAviso = el().querySelector<HTMLButtonElement>('[role="alert"] + .acciones button')!;
    expect(enElAviso.textContent?.trim()).toBe('Escribir a mano');
    enElAviso.click();
    await asentar();
    expect(el().querySelector('[role="tab"][aria-selected="true"]')?.textContent?.trim()).toBe(
      'Texto',
    );
    expect(el().querySelector('#t-editor')?.textContent).toContain('Escribir a mano');
    expect(el().querySelector('[role="alert"]')).toBeNull();
  });

  it('si falta alguna de las cuatro, abre la primera que salió y avisa de cuál faltó, con «Escribir a mano» (T056)', async () => {
    await pintar(vista({ versionEnUso: null, versiones: [] }));
    generar();
    http.expectOne(`${BASE}/generaciones`).flush(
      {
        versiones: [V1, V2],
        fallidas: [{ angulo: 'RECUPERA', diseno: 'DORADO', motivo: 'tiempo_agotado' }],
        titularRepetido: false,
      },
      { status: 201, statusText: 'Created' },
    );
    await asentar();
    http
      .expectOne(BASE)
      .flush(vista({ versionEnUso: V2, versiones: [{ id: 'v2' }, { id: 'v1' }] }));
    await asentar();
    expect(el().querySelector('#t-version')?.textContent).toContain('v1 · El espejo');
    expect(el().querySelector('[role="alert"]')?.textContent).toContain(
      'No salió «Lo que recupera · dorado»: la IA tardó demasiado en responder.',
    );
    const acciones = Array.from(el().querySelectorAll('[role="alert"] + .acciones button')).map(
      (b) => b.textContent?.trim(),
    );
    expect(acciones).toEqual(['Reintentar la que faltó', 'Escribir a mano']);
    expect(el().querySelectorAll('app-tira-versiones .miniatura')).toHaveLength(2);
  });

  it('«Reintentar la que faltó» repite la petición con el mismo idPeticion y abre la que salió (T060, R18)', async () => {
    await pintar(vista({ versionEnUso: null, versiones: [] }));
    generar();
    const primera = http.expectOne(`${BASE}/generaciones`);
    const id = primera.request.body.idPeticion;
    primera.flush(
      {
        versiones: [V1, V2],
        fallidas: [{ angulo: 'RECUPERA', diseno: 'DORADO', motivo: 'tiempo_agotado' }],
        titularRepetido: false,
      },
      { status: 201, statusText: 'Created' },
    );
    await asentar();
    http
      .expectOne(BASE)
      .flush(vista({ versionEnUso: V1, versiones: [{ id: 'v2' }, { id: 'v1' }] }));
    await asentar();

    // Reintentar repite la misma petición: no vuelve a preguntar.
    boton('Reintentar la que faltó')!.click();
    const reintento = http.expectOne(`${BASE}/generaciones`);
    expect(reintento.request.body).toEqual({ idPeticion: id });
    const V3: VersionFlyer = { ...V1, id: 'v3', numero: 3, angulo: 'RECUPERA', diseno: 'DORADO' };
    reintento.flush(
      { versiones: [V1, V3, V2], fallidas: [], titularRepetido: false },
      { status: 201, statusText: 'Created' },
    );
    await asentar();
    http.expectOne(BASE).flush(
      vista({
        versionEnUso: V1,
        versiones: [
          { id: 'v3', numero: 3, angulo: 'RECUPERA', diseno: 'DORADO' },
          { id: 'v2', numero: 2, angulo: 'CASO' },
          { id: 'v1', numero: 1, angulo: 'ESPEJO', enUso: true },
        ],
      }),
    );
    await asentar();
    expect(el().querySelector('#t-version')?.textContent).toContain('v3 · Lo que recupera');
    expect(el().querySelector('[role="alert"]')).toBeNull();
    expect(boton('Reintentar la que faltó')).toBeUndefined();
    const minis = Array.from(el().querySelectorAll('app-tira-versiones .miniatura'));
    expect(minis.map((m) => m.querySelector('strong')?.textContent?.trim())).toEqual([
      'v3 · Lo que recupera',
      'v2 · El caso',
      'v1 · El espejo',
    ]);
    expect(minis[2].textContent).toContain('En uso');
    expect(minis[0].textContent).toContain('dorado');
    expect(minis[0].getAttribute('aria-current')).toBe('true');
    expect(minis[0].querySelector('svg')?.outerHTML).toContain('Playfair Display');

    // Tocar una miniatura la abre grande en el lienzo.
    (minis[1] as HTMLButtonElement).click();
    http.expectOne(`${BASE}/versiones/v2`).flush(V2);
    await asentar();
    expect(el().querySelector('#t-version')?.textContent).toContain('v2 · El caso');
  });

  it('escribir desde cero compone en el diseño del ángulo elegido; corregir, en el de la base (T060)', async () => {
    await pintar(vista());
    await pestana('Texto');
    boton('Escribir a mano')!.click();
    await asentar();
    const previa = () => svgDelLienzo()?.outerHTML ?? '';
    expect(previa()).not.toContain('Playfair Display');
    const select = el().querySelector<HTMLSelectElement>('#f-angulo')!;
    select.value = 'RECUPERA';
    select.dispatchEvent(new Event('change'));
    f.detectChanges();
    expect(previa()).toContain('dorado-oro');
    select.value = 'CASO';
    select.dispatchEvent(new Event('change'));
    f.detectChanges();
    expect(previa()).toContain('claro-velo');
  });

  it('el chat va en su pestaña, sobre la versión abierta; un cambio abre la versión nueva, recarga y avisa si quedó en uso (T066)', async () => {
    await pintar(vista());
    http.expectOne(`${BASE}/chat`).flush([]);
    await pestana('Chat');
    expect(el().querySelector('#t-chat')?.textContent).toContain('Pedir cambios al agente');
    expect(texto()).toContain('¿Qué quieres cambiar de la v1?');

    const campo = el().querySelector<HTMLTextAreaElement>('textarea[name="mensaje"]')!;
    campo.value = 'Haz el titular más corto';
    campo.dispatchEvent(new Event('input'));
    f.detectChanges();
    boton('Pedir el cambio')!.click();
    const V5: VersionFlyer = { ...V1, id: 'v5', numero: 5, desdeChat: true };
    http
      .expectOne({ method: 'POST', url: `${BASE}/chat` })
      .flush({ mensajes: [], version: V5, enUso: true }, { status: 201, statusText: 'Created' });
    await asentar();
    http
      .expectOne(BASE)
      .flush(vista({ versionEnUso: V5, versiones: [{ id: 'v5' }, { id: 'v1' }] }));
    await asentar();

    expect(el().querySelector('#t-version')?.textContent).toContain('v5 · El espejo');
    expect(texto()).toContain('La v5 pasó a estar en uso en lugar de la v1.');
    expect(document.activeElement?.id).toBe('t-version');
  });

  it('con el agente caído, «Corregir a mano» del chat abre Texto con la versión abierta (T066)', async () => {
    await pintar(vista());
    http.expectOne(`${BASE}/chat`).flush([]);
    await pestana('Chat');
    const campo = el().querySelector<HTMLTextAreaElement>('textarea[name="mensaje"]')!;
    campo.value = 'Más corto';
    campo.dispatchEvent(new Event('input'));
    f.detectChanges();
    boton('Pedir el cambio')!.click();
    http
      .expectOne(`${BASE}/chat`)
      .flush({ motivo: 'tiempo_agotado' }, { status: 503, statusText: 'No disponible' });
    await asentar();
    boton('Corregir a mano')!.click();
    await asentar();
    expect(el().querySelector('[role="tab"][aria-selected="true"]')?.textContent?.trim()).toBe(
      'Texto',
    );
    expect(el().querySelector('#t-editor')).not.toBeNull();
    expect(el().querySelector<HTMLInputElement>('[name="titular"]')?.value).toBe(
      'Resuelves lo de todos',
    );
  });

  it('si dos titulares salieron iguales, lo avisa (FR-009)', async () => {
    await pintar(vista());
    generar();
    http
      .expectOne(`${BASE}/generaciones`)
      .flush(
        { versiones: [V2], fallidas: [], titularRepetido: true },
        { status: 201, statusText: 'Created' },
      );
    await asentar();
    http.expectOne(BASE).flush(vista({ versiones: [{ id: 'v2' }, { id: 'v1' }] }));
    await asentar();
    expect(el().querySelector('[role="alert"]')?.textContent).toContain(
      'Dos de las versiones salieron con el mismo titular',
    );
  });

  it('si a la campaña le falta un dato, lo dice y no deja generar', async () => {
    await pintar(vista({ faltan: ['SEDE'], versionEnUso: null, versiones: [] }));
    expect(texto()).toContain('Para generar falta la sede en la campaña.');
    expect(boton('Generar')?.disabled).toBe(true);
    expect(texto()).toContain('Todavía no hay versiones.');
  });

  const CON_HALLAZGO: VersionFlyer = {
    ...V2,
    sinCaso: false,
    titularSobra: null,
    bloqueada: true,
    hallazgos: [
      { id: 'h1', tipo: 'HORA_DISTINTA', campo: 'pie', fragmento: '7 pm', estado: 'ABIERTO' },
    ],
  };

  it('una versión con un hallazgo no se pone en uso; descartarlo pide un motivo y lo firma con el nombre de Ajustes', async () => {
    TestBed.inject(SettingsStore).staffUsuario.set('Ana Torres');
    // Sin versión en uso se abre la última: llega con su hallazgo.
    await pintar(vista({ versionEnUso: null, versiones: [{ id: 'v2', numero: 2 }] }));
    http.expectOne(`${BASE}/versiones/v2`).flush(CON_HALLAZGO);
    await asentar();
    expect(texto()).toContain('La v2 tiene un hallazgo');
    expect(texto()).toContain('La hora no coincide con la del evento');
    expect(texto()).toContain('En el pie: «7 pm»');
    expect(boton('Poner en uso')?.disabled).toBe(true);
    expect(descargar().disabled).toBe(true);

    boton('Descartar')!.click();
    f.detectChanges();
    const motivo = el().querySelector<HTMLTextAreaElement>('app-lienzo-flyer .descarte textarea')!;
    motivo.value = 'Es';
    motivo.dispatchEvent(new Event('input'));
    f.detectChanges();
    expect(boton('Descartar con este motivo')?.disabled).toBe(true);
    motivo.value = 'Es la hora de apertura de puertas';
    motivo.dispatchEvent(new Event('input'));
    f.detectChanges();
    boton('Descartar con este motivo')!.click();

    const req = http.expectOne({ method: 'POST', url: `${BASE}/hallazgos/h1/descarte` });
    expect(req.request.body).toEqual({
      motivo: 'Es la hora de apertura de puertas',
      actor: 'Ana Torres',
    });
    req.flush({
      ...CON_HALLAZGO,
      bloqueada: false,
      hallazgos: [
        {
          ...CON_HALLAZGO.hallazgos![0],
          estado: 'DESCARTADO',
          descartadoPor: 'Ana Torres',
          motivoDescarte: 'Es la hora de apertura de puertas',
        },
      ],
    });
    await asentar();
    http.expectOne(BASE).flush(vista({ versionEnUso: null, versiones: [{ id: 'v2' }] }));
    await asentar();
    expect(texto()).toContain('1 hallazgo descartado');
    expect(boton('Poner en uso')?.disabled).toBe(false);
  });

  it('«Corregir a mano» de los hallazgos abre la pestaña Texto con esa versión', async () => {
    await pintar(vista({ versionEnUso: null, versiones: [{ id: 'v2', numero: 2 }] }));
    http.expectOne(`${BASE}/versiones/v2`).flush(CON_HALLAZGO);
    await asentar();
    expect(el().querySelector('[role="tab"][aria-selected="true"]')?.textContent?.trim()).toBe(
      'Diseños',
    );
    boton('Corregir a mano')!.click();
    await asentar();
    expect(el().querySelector('[role="tab"][aria-selected="true"]')?.textContent?.trim()).toBe(
      'Texto',
    );
    expect(el().querySelector('#t-editor')?.textContent).toContain('Corregir la v2');
    expect(el().querySelector<HTMLInputElement>('[name="titular"]')?.value).toBe(
      'Cambiar sí es posible',
    );
    expect(document.activeElement?.id).toBe('t-editor');
  });

  it('una campaña archivada se ve, con su aviso, y no deja generar', async () => {
    await pintar(vista({ archivada: true }));
    expect(texto()).toContain('Archivada: se ve y se descarga, no se cambia');
    expect(boton('Generar')).toBeUndefined();
    expect(svgDelLienzo()).not.toBeNull();
    expect(descargar().disabled).toBe(false);
  });

  it('sin versiones dice que todavía no hay; si la última no se puede traer, que ninguna está en uso', async () => {
    await pintar(vista({ versionEnUso: null, versiones: [] }));
    expect(el().querySelector('app-lienzo-flyer')?.textContent).toContain(
      'Todavía no hay versiones.',
    );
    expect(el().querySelector('app-lienzo-flyer .lienzo')).toBeNull();
    expect(descargar().disabled).toBe(true);
    f.destroy();

    await pintar(vista({ versionEnUso: null }));
    http.expectOne(`${BASE}/versiones/v1`).flush({}, { status: 500, statusText: 'Error' });
    await asentar();
    expect(texto()).toContain('Ninguna versión está en uso: abre una de la tira');
    expect(el().querySelector('app-lienzo-flyer .lienzo')).toBeNull();
    expect(texto()).toContain('Abre una versión de la tira.');
  });

  it('una campaña que no existe lo dice', async () => {
    f = TestBed.createComponent(PanelFlyer);
    f.detectChanges();
    http.expectOne(BASE).flush({}, { status: 404, statusText: 'No existe' });
    http.expectOne(`/api/admin/campanas/${C}`).flush({}, { status: 404, statusText: 'No existe' });
    await asentar();
    expect(el().querySelector('[role="alert"]')?.textContent).toContain('Esta campaña no existe.');
  });

  // ---- T039 en la pantalla nueva: la tira abre, el lienzo pone en uso y recupera una descartada

  const DOS = [
    {
      id: 'v2',
      numero: 2,
      angulo: 'CASO' as const,
      origen: 'IA' as const,
      titular: 'Cambiar sí es posible',
      enUso: false,
    },
    { id: 'v1', numero: 1, angulo: 'ESPEJO' as const, origen: 'IA' as const, enUso: true },
  ];

  /** Abre la v2 desde la tira. */
  async function abrirV2(version: VersionFlyer = V2) {
    mini(2).click();
    http.expectOne({ method: 'GET', url: `${BASE}/versiones/v2` }).flush(version);
    await asentar();
  }

  it('la tira abre cualquier versión en el lienzo, sin IA, y lleva el foco a su título', async () => {
    await pintar(vista({ versiones: DOS }));
    expect(mini(1).getAttribute('aria-current')).toBe('true');

    await abrirV2();
    expect(texto()).toContain('v2 · El caso');
    expect(texto()).toContain('No está en uso');
    expect(textoDelLienzo()).toContain('CAMBIAR SÍ ES POSIBLE');
    expect(mini(2).getAttribute('aria-current')).toBe('true');
    expect(mini(1).getAttribute('aria-current')).toBeNull();
    expect(document.activeElement?.id).toBe('t-version');
  });

  it('si la versión no se puede abrir, lo dice junto a la tira', async () => {
    await pintar(vista({ versiones: DOS }));
    mini(2).click();
    http.expectOne(`${BASE}/versiones/v2`).flush({}, { status: 500, statusText: 'Error' });
    await asentar();
    expect(el().querySelector('.abajo [role="alert"]')?.textContent).toContain(
      'No se pudo abrir la versión',
    );
    expect(el().querySelector('#t-version')?.textContent).toContain('v1 · El espejo');
  });

  it('poner en uso desde el lienzo la marca en uso, también en la tira', async () => {
    await pintar(vista({ versiones: DOS }));
    await abrirV2();
    boton('Poner en uso')!.click();
    const req = http.expectOne({ method: 'PUT', url: `${BASE}/en-uso` });
    expect(req.request.body).toEqual({ versionId: 'v2' });
    req.flush(
      vista({
        versionEnUso: V2,
        versiones: [
          { ...DOS[0], enUso: true },
          { ...DOS[1], enUso: false },
        ],
      }),
    );
    await asentar();
    expect(texto()).toContain('v2 · El caso');
    expect(el().querySelector('app-lienzo-flyer .estado[data-tono="ok"]')?.textContent).toContain(
      'En uso',
    );
    expect(boton('Poner en uso')).toBeUndefined();
    expect(mini(2).textContent).toContain('En uso');
    expect(mini(1).textContent).not.toContain('En uso');
  });

  it('el lienzo no pide la valoración: sin «Sirve» ni «No sirve», tampoco en la tira (FR-129)', async () => {
    await pintar(
      vista({
        versiones: [
          { ...DOS[0], veredicto: 'NO_SIRVE' },
          { ...DOS[1], veredicto: 'SIRVE' },
        ],
      }),
    );
    expect(boton('Sirve')).toBeUndefined();
    expect(boton('No sirve')).toBeUndefined();
    expect(mini(1).textContent).not.toMatch(/sirve/i);
    expect(mini(2).textContent).not.toMatch(/sirve/i);
  });

  it('«Recuperarla» vuelve a marcar «sirve» una versión descartada y recarga; si falla, lo dice en el lienzo', async () => {
    await pintar(vista({ versiones: [{ ...DOS[0], veredicto: 'NO_SIRVE' }, DOS[1]] }));
    await abrirV2({ ...V2, veredicto: 'NO_SIRVE' });
    expect(el().querySelector('app-lienzo-flyer .descartada')?.textContent).toContain(
      'Esta versión se descartó antes: no se puede poner en uso.',
    );
    expect(boton('Poner en uso')).toBeUndefined();

    boton('Recuperarla')!.click();
    const fallo = http.expectOne({ method: 'PUT', url: `${BASE}/versiones/v2/valoracion` });
    expect(fallo.request.body).toEqual({ veredicto: 'SIRVE', motivo: null });
    f.detectChanges();
    expect(boton('Recuperando…')?.getAttribute('aria-disabled')).toBe('true');
    fallo.flush({}, { status: 500, statusText: 'Error' });
    await asentar();
    expect(el().querySelector('app-lienzo-flyer .version [role="alert"]')?.textContent).toContain(
      'No se pudo guardar la valoración',
    );
    // El aviso de la versión no se mezcla con el de «Generar».
    expect(el().querySelector('app-tira-versiones [role="alert"]')).toBeNull();
    expect(boton('Recuperarla')?.getAttribute('aria-disabled')).toBeNull();

    boton('Recuperarla')!.click();
    http
      .expectOne({ method: 'PUT', url: `${BASE}/versiones/v2/valoracion` })
      .flush({ ...V2, veredicto: 'SIRVE' });
    await asentar();
    http.expectOne(BASE).flush(vista({ versiones: [{ ...DOS[0], veredicto: 'SIRVE' }, DOS[1]] }));
    await asentar();
    expect(el().querySelector('app-lienzo-flyer [role="alert"]')).toBeNull();
    expect(el().querySelector('app-lienzo-flyer .descartada')).toBeNull();
    expect(boton('Recuperarla')).toBeUndefined();
    expect(boton('Poner en uso')?.disabled).toBe(false);
  });

  it('un 409 al poner en uso recarga y abre la versión con sus hallazgos nuevos', async () => {
    await pintar(vista({ versiones: DOS }));
    await abrirV2();
    boton('Poner en uso')!.click();
    http
      .expectOne({ method: 'PUT', url: `${BASE}/en-uso` })
      .flush(
        { detail: 'La v2 tiene hallazgos abiertos: corrígela o descarta los hallazgos' },
        { status: 409, statusText: 'Conflict' },
      );
    await asentar();
    http.expectOne(BASE).flush(vista({ versiones: [{ ...DOS[0], bloqueada: true }, DOS[1]] }));
    await asentar();
    http.expectOne(`${BASE}/versiones/v2`).flush({
      ...V2,
      bloqueada: true,
      hallazgos: [
        {
          id: 'h9',
          tipo: 'FECHA_FUERA_DEL_EVENTO',
          campo: 'pie',
          fragmento: 'domingo 27',
          estado: 'ABIERTO',
        },
      ],
    });
    await asentar();
    expect(texto()).toContain('La v2 tiene un hallazgo');
    expect(el().querySelector('app-lienzo-flyer .version [role="alert"]')?.textContent).toContain(
      'La v2 tiene hallazgos abiertos',
    );
    expect(boton('Poner en uso')!.disabled).toBe(true);
    expect(mini(2).textContent).toContain('Con hallazgos');
  });

  // ---- T009: Diseños

  it('elegir otro diseño abre la versión nueva en el lienzo y la tira la recibe (FR-108)', async () => {
    await pintar(vista());
    const claro = [
      ...el().querySelectorAll<HTMLButtonElement>('app-disenos-flyer .miniatura'),
    ].find((b) => b.textContent?.includes('Claro'))!;
    claro.click();
    const req = http.expectOne({ method: 'POST', url: `${BASE}/versiones/v1/diseno` });
    expect(req.request.body.diseno).toBe('CLARO');
    const V6: VersionFlyer = { ...V1, id: 'v6', numero: 6, diseno: 'CLARO', origen: 'PERSONA' };
    req.flush(V6, { status: 201, statusText: 'Created' });
    await asentar();
    http.expectOne(BASE).flush(
      vista({
        versionEnUso: V6,
        versiones: [
          { id: 'v6', numero: 6, angulo: 'ESPEJO', diseno: 'CLARO', enUso: true },
          { id: 'v1', numero: 1, angulo: 'ESPEJO' },
        ],
      }),
    );
    await asentar();
    expect(el().querySelector('#t-version')?.textContent).toContain('v6 · El espejo · claro');
    expect(svgDelLienzo()?.outerHTML).toContain('claro-velo');
    expect(mini(6).getAttribute('aria-current')).toBe('true');
    expect(document.activeElement?.id).toBe('t-version');
  });

  // ---- T041: el editor a mano, en la pestaña Texto

  const enEditor = (nombre: string) =>
    el().querySelector<HTMLInputElement>(`app-editor-contenido [name="${nombre}"]`)!;
  const escribirEn = (nombre: string, valor: string) => {
    enEditor(nombre).value = valor;
    enEditor(nombre).dispatchEvent(new Event('input'));
    f.detectChanges();
  };
  const V3: VersionFlyer = {
    ...V1,
    id: 'v3',
    numero: 3,
    origen: 'PERSONA',
    versionBaseId: 'v1',
    contenido: { ...CONTENIDO, titular: 'Vuelve a decidir' },
  };

  it('«Escribir a mano» abre el editor vacío, el lienzo pinta el borrador y lo demás queda en pausa', async () => {
    await pintar(vista());
    await pestana('Texto');
    boton('Escribir a mano')!.click();
    await asentar();
    expect(el().querySelector('#t-editor')?.textContent).toContain('Escribir a mano');
    expect(document.activeElement?.id).toBe('t-editor');
    expect(el().querySelector('.abajo')?.hasAttribute('inert')).toBe(true);
    expect(descargar().disabled).toBe(true);
    expect(el().querySelector('app-barra-flyer .motivo')?.textContent).toContain(
      'Mientras se escribe, el lienzo enseña el borrador',
    );
    // Mientras se escribe, el lienzo no ofrece acciones sobre la versión: solo pinta el borrador.
    expect(el().querySelector('#t-version')).toBeNull();

    escribirEn('titular', 'Vuelve a decidir');
    expect(textoDelLienzo()).toContain('VUELVE A DECIDIR');
    expect(textoDelLienzo()).not.toContain('RESUELVES LO DE TODOS');
    formato('Historia');
    expect(svgDelLienzo()?.getAttribute('height')).toBe('1920');

    boton('Cancelar')!.click();
    f.detectChanges();
    boton('Descartar lo escrito')!.click();
    await asentar();
    expect(el().querySelector('#t-editor')).toBeNull();
    expect(texto()).toContain('v1 · El espejo');
    expect(textoDelLienzo()).toContain('RESUELVES LO DE TODOS');
    expect(el().querySelector('.abajo')?.hasAttribute('inert')).toBe(false);
    expect(descargar().disabled).toBe(false);
    expect(document.activeElement?.id).toBe('t-version');
  });

  it('corregir la versión en uso: guardar enseña la nueva y dice que pasó a estar en uso', async () => {
    await pintar(vista());
    await pestana('Texto');
    boton('Corregir a mano')!.click();
    await asentar();
    expect(el().querySelector('#t-editor')?.textContent).toContain('Corregir la v1');
    expect(texto()).toContain('Se guarda como versión nueva: la v1 no cambia.');
    expect(enEditor('titular').value).toBe('Resuelves lo de todos');

    escribirEn('titular', 'Vuelve a decidir');
    boton('Guardar como versión nueva')!.click();
    const req = http.expectOne({ method: 'POST', url: `${BASE}/versiones/manual` });
    expect(req.request.body.versionBaseId).toBe('v1');
    expect(req.request.body.contenido.titular).toBe('Vuelve a decidir');
    req.flush(V3, { status: 201, statusText: 'Created' });
    await asentar();
    http.expectOne(BASE).flush(
      vista({
        versionEnUso: V3,
        versiones: [
          { id: 'v3', numero: 3, angulo: 'ESPEJO', origen: 'PERSONA', enUso: true },
          { id: 'v1', numero: 1, angulo: 'ESPEJO', origen: 'IA', enUso: false },
        ],
      }),
    );
    await asentar();
    expect(el().querySelector('#t-version')?.textContent).toContain('v3 · El espejo');
    expect(el().querySelector('[role="status"].ok')?.textContent).toContain(
      'La corrección pasó a estar en uso en lugar de la v1.',
    );
    expect(textoDelLienzo()).toContain('VUELVE A DECIDIR');
    expect(el().querySelector('#t-editor')).toBeNull();
  });

  it('si la corrección sale con hallazgos, la anterior sigue en uso y lo dice', async () => {
    await pintar(vista());
    await pestana('Texto');
    boton('Corregir a mano')!.click();
    await asentar();
    escribirEn('pie', 'Te esperamos el domingo 27');
    boton('Guardar como versión nueva')!.click();
    http.expectOne(`${BASE}/versiones/manual`).flush(
      {
        ...V3,
        bloqueada: true,
        hallazgos: [
          {
            id: 'h3',
            tipo: 'FECHA_FUERA_DEL_EVENTO',
            campo: 'pie',
            fragmento: 'domingo 27',
            estado: 'ABIERTO',
          },
        ],
      },
      { status: 201, statusText: 'Created' },
    );
    await asentar();
    http.expectOne(BASE).flush(vista());
    await asentar();
    expect(texto()).toContain('La v3 tiene un hallazgo');
    expect(el().querySelector('app-lienzo-flyer .version .caja.aviso')?.textContent).toContain(
      'La v1 sigue en uso hasta que la v3 quede sin hallazgos.',
    );
    expect(descargar().disabled).toBe(true);
  });

  it('una campaña archivada no ofrece corregir ni escribir a mano', async () => {
    await pintar(vista({ archivada: true }));
    await pestana('Texto');
    expect(texto()).toContain('Campaña archivada: su flyer se puede ver y descargar');
    expect(boton('Corregir a mano')).toBeUndefined();
    expect(boton('Escribir a mano')).toBeUndefined();
  });

  // ---- T036: formatos, descarga, avisos y foto

  /** Responde el registro de cada formato con 204, o con un 409 de hallazgos nuevos. */
  async function servirDescargas(formatos: string[], estado = 204) {
    for (const formato of formatos) {
      await asentar();
      const req = http.expectOne({ method: 'POST', url: `${BASE}/descargas` });
      expect(req.request.body).toEqual({
        idPeticion: expect.any(String),
        versionId: 'v1',
        formato,
      });
      if (estado === 204) {
        req.flush(null, { status: 204, statusText: 'No Content' });
      } else {
        req.flush(
          {
            detail:
              'La v1 tiene hallazgos abiertos, 1 de ellos nuevos al revisarla con los días de hoy',
          },
          { status: estado, statusText: 'Conflict' },
        );
        return;
      }
    }
  }

  it('cambia de formato arriba sin pedir nada: el lienzo toma las medidas de cada uno', async () => {
    await pintar(vista());
    formato('Historia');
    expect(svgDelLienzo()?.getAttribute('height')).toBe('1920');
    expect(selectFormato().value).toBe('historia');
    expect(selectFormato().selectedOptions[0]?.textContent).toContain('Historia');
    formato('Cuadrado');
    expect(svgDelLienzo()?.getAttribute('height')).toBe('1080');
    // La tira y Diseños siguen al formato.
    expect(el().querySelector('app-tira-versiones .lienzo')?.getAttribute('data-formato')).toBe(
      'cuadrado',
    );
    expect(el().querySelector('app-disenos-flyer svg')?.getAttribute('viewBox')).toBe(
      '0 0 1080 1080',
    );
  });

  it('descargar compone el PNG, registra la descarga y solo con el 204 guarda el archivo', async () => {
    await pintar(vista());
    formato('Historia');
    expect(descargar().textContent?.trim()).toBe('Descargar');
    descargar().click();
    await servirDescargas(['HISTORIA']);
    await asentar();
    http.expectOne(BASE).flush(vista());
    await asentar();
    expect(exportados).toHaveLength(1);
    expect(exportados[0]).toContain('height="1920"');
    expect(guardados).toEqual(['flyer-sabado-v1-historia.png']);
    // Con la maquetación del diseño no hay avisos: nada que recordar (T029).
    expect(el().querySelector('app-barra-flyer .recordatorio')).toBeNull();
  });

  it('mientras descarga, «Descargar» de la barra lo dice y no deja pedir otra; el lienzo no tiene el suyo', async () => {
    await pintar(vista());
    expect(el().querySelector('app-lienzo-flyer button.descargar')).toBeNull();
    formato('Historia');
    descargar().click();
    f.detectChanges();
    expect(descargar().textContent?.trim()).toBe('Descargando…');
    // aria-disabled: el foco se queda en el botón mientras dura (T035).
    expect(descargar().getAttribute('aria-disabled')).toBe('true');
    await servirDescargas(['HISTORIA']);
    await asentar();
    http.expectOne(BASE).flush(vista());
    await asentar();
    expect(exportados).toHaveLength(1);
    expect(guardados).toEqual(['flyer-sabado-v1-historia.png']);
    expect(descargar().textContent?.trim()).toBe('Descargar');
    expect(descargar().getAttribute('aria-disabled')).toBeNull();
    expect(descargar().disabled).toBe(false);
  });

  it('«Los tres formatos» baja vertical, cuadrado e historia, cada uno con su registro', async () => {
    await pintar(vista());
    el()
      .querySelector<HTMLButtonElement>('app-barra-flyer button[aria-label="Otros formatos"]')!
      .click();
    f.detectChanges();
    boton('Los tres formatos')!.click();
    await servirDescargas(['VERTICAL', 'CUADRADO', 'HISTORIA']);
    await asentar();
    http.expectOne(BASE).flush(vista());
    await asentar();
    expect(guardados).toEqual([
      'flyer-sabado-v1-vertical.png',
      'flyer-sabado-v1-cuadrado.png',
      'flyer-sabado-v1-historia.png',
    ]);
  });

  it('un 409 al registrar no guarda nada, lo dice y recarga la versión con sus hallazgos nuevos', async () => {
    await pintar(vista());
    descargar().click();
    await servirDescargas(['VERTICAL'], 409);
    await asentar();
    http.expectOne(BASE).flush(vista());
    await asentar();
    http.expectOne(`${BASE}/versiones/v1`).flush({
      ...V1,
      bloqueada: true,
      hallazgos: [
        {
          id: 'h9',
          tipo: 'FECHA_FUERA_DEL_EVENTO',
          campo: 'pie',
          fragmento: 'domingo 18',
          estado: 'ABIERTO',
        },
      ],
    });
    await asentar();
    expect(guardados).toEqual([]);
    expect(el().querySelector('.arriba [role="alert"]')?.textContent).toContain(
      'No se pudo descargar el flyer',
    );
    expect(el().querySelector('app-barra-flyer .motivo')?.textContent).toContain(
      'Con hallazgos abiertos no se descarga',
    );
    expect(texto()).toContain('Una fecha que no es del evento');
    expect(descargar().disabled).toBe(true);
  });

  it('si las letras no cargan, no registra ni descarga y lo dice', async () => {
    exportar = async () => {
      throw new SinLetras('La tipografía del flyer no terminó de cargar: no se descarga.');
    };
    await pintar(vista());
    descargar().click();
    await asentar();
    expect(guardados).toEqual([]);
    expect(el().querySelector('[role="alert"]')?.textContent).toContain(
      'La tipografía del flyer no terminó de cargar',
    );
  });

  it('con días que no caben no se puede descargar, y dice por qué', async () => {
    await pintar(vista({ diasNoCaben: true }));
    expect(descargar().disabled).toBe(true);
    const motivo = el().querySelector('app-barra-flyer .motivo')!;
    expect(motivo.textContent).toContain(
      'Los días anunciados no caben en el flyer: limítalos en la pestaña Datos para poder descargar.',
    );
    expect(descargar().getAttribute('aria-describedby')).toBe(motivo.id);
  });

  it('avisa si los datos cambiaron desde la última descarga y si la campaña ya pasó', async () => {
    await pintar(vista({ datosCambiados: true, campanaPasada: true }));
    expect(texto()).toContain('Los datos de la campaña cambiaron desde la última descarga');
    expect(texto()).toContain('Todos los días que anuncia el flyer ya pasaron.');
  });

  it('con foto, el lienzo la lleva con su encuadre, aunque la pestaña Foto no se haya abierto', async () => {
    await pintar(vista({ foto: { tipo: 'image/jpeg', foco: 'DERECHA', bytes: 1000 } }));
    http.expectOne(`${BASE}/foto`).flush(new Blob(['jpeg'], { type: 'image/jpeg' }));
    // El blob pasa a `data:` con un FileReader, que necesita unas vueltas, como el del fondo.
    for (let i = 0; i < 4; i++) {
      await asentar();
    }
    const imagen = svgDelLienzo()?.querySelector('image');
    expect(imagen?.getAttribute('href')).toMatch(/^data:image\/jpeg;base64,/);
    expect(imagen?.getAttribute('preserveAspectRatio')).toBe('xMaxYMid slice');
  });

  // ---- T044: el fondo

  it('sin foto, el fondo entra en el lienzo, centrado, y se ve en la pestaña Foto', async () => {
    await pintar(vista({ foto: null, fondo: { escena: 'Una sala con luz de tarde' } }));
    http.expectOne(`${BASE}/fondo`).flush(new Blob(['png'], { type: 'image/png' }));
    // El blob pasa a `data:` con un FileReader, que necesita unas vueltas.
    for (let i = 0; i < 4; i++) {
      await asentar();
    }
    const imagen = svgDelLienzo()?.querySelector('image');
    expect(imagen?.getAttribute('href')).toMatch(/^data:image\/png;base64,/);
    expect(imagen?.getAttribute('preserveAspectRatio')).toBe('xMidYMid slice');
    await pestana('Foto');
    expect(el().querySelector('[role="tabpanel"]:not([inert]) app-fondo-flyer')).not.toBeNull();
    expect(el().querySelector('[role="tabpanel"]:not([inert]) app-foto-flyer')).not.toBeNull();
  });

  // ---- specs/005, T043: la foto subida o la imagen con IA (FR-130)

  /** Con foto y fondo: los dos se piden (el fondo, para su miniatura) y pasan a `data:`. */
  const conLasDos = async (cambios: Partial<FlyerVista> = {}) => {
    await pintar(
      vista({
        foto: { tipo: 'image/jpeg', foco: 'IZQUIERDA', bytes: 1000 },
        fondo: { escena: 'Una sala con luz de tarde' },
        fondosDisponibles: true,
        ...cambios,
      }),
    );
    http.expectOne(`${BASE}/foto`).flush(new Blob(['jpeg'], { type: 'image/jpeg' }));
    http.expectOne(`${BASE}/fondo`).flush(new Blob(['png'], { type: 'image/png' }));
    for (let i = 0; i < 4; i++) {
      await asentar();
    }
  };
  const imagenDelLienzo = () => svgDelLienzo()?.querySelector('image');
  const radioImagen = (valor: string) =>
    el().querySelector<HTMLInputElement>(`app-imagen-flyer input[type="radio"][value="${valor}"]`);

  it('con foto y fondo sin elección guardada, manda la foto (la regla de antes)', async () => {
    await conLasDos();
    expect(imagenDelLienzo()?.getAttribute('href')).toMatch(/^data:image\/jpeg;base64,/);
    expect(imagenDelLienzo()?.getAttribute('preserveAspectRatio')).toBe('xMinYMid slice');
    await pestana('Foto');
    expect(texto()).not.toContain('Hay foto: el flyer usa la foto');
    expect(radioImagen('FOTO')?.checked).toBe(true);
  });

  it('con la imagen con IA elegida, el lienzo lleva el fondo, centrado, aunque haya foto', async () => {
    await conLasDos({ imagen: 'FONDO' });
    expect(imagenDelLienzo()?.getAttribute('href')).toMatch(/^data:image\/png;base64,/);
    expect(imagenDelLienzo()?.getAttribute('preserveAspectRatio')).toBe('xMidYMid slice');
    await pestana('Foto');
    expect(radioImagen('FONDO')?.checked).toBe(true);
  });

  it('«El flyer usa» va arriba de la pestaña Foto, con las dos miniaturas; elegir cambia el lienzo', async () => {
    await conLasDos({ imagen: 'FOTO', programa: 'Sistema' });
    await pestana('Foto');
    const panel = el().querySelector('[role="tabpanel"]:not([inert])')!;
    const piezas = [...panel.querySelectorAll('app-imagen-flyer, app-foto-flyer, app-fondo-flyer')];
    expect(piezas.map((p) => p.tagName.toLowerCase())).toEqual([
      'app-imagen-flyer',
      'app-foto-flyer',
      'app-fondo-flyer',
    ]);
    expect(panel.querySelector('app-imagen-flyer legend')?.textContent?.trim()).toBe(
      'El flyer usa:',
    );
    const minis = [...panel.querySelectorAll('app-imagen-flyer img')].map((i) =>
      i.getAttribute('src'),
    );
    expect(minis[0]).toMatch(/^data:image\/jpeg/);
    expect(minis[1]).toMatch(/^data:image\/png/);
    // La escena del fondo nace con el nombre del evento.
    expect(panel.querySelector<HTMLTextAreaElement>('#f-escena')?.value).toMatch(
      /^Para el evento «Sistema»: /,
    );

    radioImagen('FONDO')!.click();
    f.detectChanges();
    const req = http.expectOne({ method: 'PUT', url: `${BASE}/imagen` });
    expect(req.request.body).toEqual(expect.objectContaining({ imagen: 'FONDO' }));
    req.flush(
      vista({
        foto: { tipo: 'image/jpeg', foco: 'IZQUIERDA', bytes: 1000 },
        fondo: { escena: 'Una sala con luz de tarde' },
        fondosDisponibles: true,
        imagen: 'FONDO',
      }),
    );
    for (let i = 0; i < 3; i++) {
      await asentar();
    }
    expect(imagenDelLienzo()?.getAttribute('href')).toMatch(/^data:image\/png;base64,/);
    expect(radioImagen('FONDO')?.checked).toBe(true);
  });

  it('en una campaña archivada «El flyer usa» solo se ve', async () => {
    await conLasDos({ archivada: true, imagen: 'FONDO' });
    await pestana('Foto');
    expect(el().querySelector<HTMLFieldSetElement>('app-imagen-flyer fieldset')?.disabled).toBe(
      true,
    );
    expect(radioImagen('FONDO')?.checked).toBe(true);
  });

  // ---- T029: la maquetación en la pantalla

  const PUT_MAQ = (version: string, formato: string) =>
    `${BASE}/versiones/${version}/maquetaciones/${formato}`;
  const editor = () => f.componentInstance.editorMaquetacion;
  const titularDelLienzo = () => svgDelLienzo()?.querySelector(':scope > g[data-bloque="titular"]');
  const estadoGuardado = () => el().querySelector('app-barra-flyer .guardado')?.textContent?.trim();
  /** La v1 con el titular movido en el vertical (revisión 2); cuadrado e historia, sin fila. */
  const V1_MOVIDA: VersionFlyer = {
    ...V1,
    maquetaciones: [
      { formato: 'VERTICAL', revision: 2, bloques: { titular: { x: 40, y: 600 } }, fondo: null },
    ],
  };

  it('la pantalla provee su editor de maquetación, público para el canDeactivate, y le abre la versión y el formato', async () => {
    await pintar(vista());
    expect(editor()).toBeInstanceOf(EditorMaquetacion);
    // Uno por pantalla: no es el de la raíz.
    expect(editor()).not.toBe(TestBed.inject(EditorMaquetacion, null, { optional: true }));
    expect(editor().versionId()).toBe('v1');
    expect(editor().formato()).toBe('vertical');
    formato('Historia');
    expect(editor().formato()).toBe('historia');
  });

  it('el lienzo compone con la maquetación de la versión abierta en cada formato', async () => {
    await pintar(vista({ versionEnUso: V1_MOVIDA }));
    expect(titularDelLienzo()?.getAttribute('transform')).toMatch(
      /^translate\(40 600\) scale\(1\)/,
    );
    // El texto no cambia: solo su sitio.
    expect(textoDelLienzo()).toContain('RESUELVES LO DE TODOS');
    // El cuadrado no tiene fila: la del diseño (FR-112).
    formato('Cuadrado');
    expect(titularDelLienzo()).not.toBeNull();
    expect(titularDelLienzo()?.getAttribute('transform')).toBeNull();
  });

  it('una versión nueva del texto llega con la maquetación copiada por el servidor: solo se carga (FR-118)', async () => {
    await pintar(vista());
    await pestana('Texto');
    boton('Corregir a mano')!.click();
    await asentar();
    escribirEn('titular', 'Vuelve a decidir');
    boton('Guardar como versión nueva')!.click();
    http.expectOne({ method: 'POST', url: `${BASE}/versiones/manual` }).flush(
      {
        ...V3,
        maquetaciones: [
          { formato: 'VERTICAL', revision: 1, bloques: { titular: { escala: 1.2 } }, fondo: null },
        ],
      },
      { status: 201, statusText: 'Created' },
    );
    await asentar();
    http.expectOne(BASE).flush(vista());
    await asentar();
    expect(editor().versionId()).toBe('v3');
    expect(editor().maquetacion()).toEqual({ bloques: { titular: { escala: 1.2 } }, fondo: null });
    expect(titularDelLienzo()?.getAttribute('transform')).toContain('scale(1.2)');
    // Nadie guardó nada: la copia ya la hizo el servidor.
    http.expectNone({ method: 'PUT' });
  });

  it('la barra dice si está guardado y deshace y rehace los cambios de la maquetación (FR-113, FR-114)', async () => {
    await pintar(vista());
    expect(estadoGuardado()).toBe('Guardado');
    expect(boton('Deshacer')?.getAttribute('aria-disabled')).toBe('true');

    editor().ajustar('titular', { x: 40, y: 600 });
    f.detectChanges();
    expect(estadoGuardado()).toBe('Guardando…');
    expect(titularDelLienzo()?.getAttribute('transform')).toMatch(/^translate\(40 600\)/);
    boton('Deshacer')!.click();
    f.detectChanges();
    expect(titularDelLienzo()?.getAttribute('transform')).toBeNull();
    expect(boton('Rehacer')?.getAttribute('aria-disabled')).toBeNull();
    boton('Rehacer')!.click();
    f.detectChanges();
    expect(titularDelLienzo()?.getAttribute('transform')).toMatch(/^translate\(40 600\)/);

    void editor().vaciar();
    const put = http.expectOne({ method: 'PUT', url: PUT_MAQ('v1', 'VERTICAL') });
    expect(put.request.body).toEqual(
      expect.objectContaining({ revision: 0, bloques: { titular: { x: 40, y: 600 } } }),
    );
    put.flush({ formato: 'VERTICAL', revision: 1, bloques: put.request.body.bloques });
    await asentar();
    expect(estadoGuardado()).toBe('Guardado');
  });

  it('sin red queda «Sin guardar» con «Reintentar», que repite el guardado', async () => {
    await pintar(vista());
    editor().ajustar('titular', { x: 40 });
    void editor().vaciar();
    http
      .expectOne(PUT_MAQ('v1', 'VERTICAL'))
      .error(new ProgressEvent('error'), { status: 0, statusText: 'Unknown Error' });
    await asentar();
    expect(estadoGuardado()).toBe('Sin guardar');
    expect(el().querySelector('.arriba .aviso-maquetacion')?.textContent).toContain(
      'No hay conexión con el CRM',
    );
    boton('Reintentar')!.click();
    http
      .expectOne(PUT_MAQ('v1', 'VERTICAL'))
      .flush({ formato: 'VERTICAL', revision: 1, bloques: { titular: { x: 40 } } });
    await asentar();
    expect(estadoGuardado()).toBe('Guardado');
    expect(el().querySelector('.arriba .aviso-maquetacion')).toBeNull();
  });

  it('el conflicto con otra persona se resuelve en la pantalla: «Cargar la suya» o «Quedarme con la mía»', async () => {
    await pintar(vista());
    const choque = async () => {
      void editor().vaciar();
      http.expectOne(PUT_MAQ('v1', 'VERTICAL')).flush(
        {
          title: 'La maquetación cambió',
          actual: {
            formato: 'VERTICAL',
            revision: 4,
            bloques: { bajada: { y: 900 } },
            fondo: null,
            actualizadoPor: 'Ana Torres',
          },
        },
        { status: 409, statusText: 'Conflict' },
      );
      await asentar();
    };

    editor().ajustar('titular', { x: 40 });
    await choque();
    const caja = el().querySelector('.arriba .conflicto')!;
    expect(caja.getAttribute('role')).toBe('alert');
    expect(caja.textContent).toContain('Ana Torres guardó otra maquetación de este formato');
    expect(estadoGuardado()).toBe('Otra persona la cambió');
    boton('Cargar la suya')!.click();
    f.detectChanges();
    expect(el().querySelector('.arriba .conflicto')).toBeNull();
    expect(editor().maquetacion().bloques).toEqual({ bajada: { y: 900 } });
    expect(estadoGuardado()).toBe('Guardado');

    // Otra vez, y ahora se queda con la suya propia: reenvía sobre la revisión de la otra persona.
    editor().ajustar('titular', { x: 80 });
    void editor().vaciar();
    http.expectOne(PUT_MAQ('v1', 'VERTICAL')).flush(
      {
        actual: { formato: 'VERTICAL', revision: 6, bloques: {}, fondo: null },
      },
      { status: 409, statusText: 'Conflict' },
    );
    await asentar();
    boton('Quedarme con la mía')!.click();
    const reenvio = http.expectOne(PUT_MAQ('v1', 'VERTICAL'));
    expect(reenvio.request.body.revision).toBe(6);
    expect(reenvio.request.body.bloques).toEqual({ bajada: { y: 900 }, titular: { x: 80 } });
    reenvio.flush({ formato: 'VERTICAL', revision: 7, bloques: reenvio.request.body.bloques });
    await asentar();
    expect(el().querySelector('.arriba .conflicto')).toBeNull();
    expect(estadoGuardado()).toBe('Guardado');
  });

  it('salir con la maquetación sin guardar: si el guardado falla, pregunta en la pantalla, con el foco en quedarse', async () => {
    await pintar(vista());
    editor().ajustar('titular', { x: 40 });
    const salida = editor().salir();
    http
      .expectOne(PUT_MAQ('v1', 'VERTICAL'))
      .flush({ detail: 'No' }, { status: 500, statusText: 'Error' });
    await asentar();
    await asentar();
    const pregunta = el().querySelector('.arriba [role="alertdialog"]')!;
    expect(pregunta.textContent).toContain('La maquetación no se pudo guardar.');
    expect(document.activeElement?.textContent?.trim()).toBe('Quedarme y seguir');
    boton('Salir sin guardar')!.click();
    expect(await salida).toBe(true);
    f.detectChanges();
    expect(el().querySelector('[role="alertdialog"]')).toBeNull();

    // Y si se queda, no sale.
    const otra = editor().salir();
    http
      .expectOne(PUT_MAQ('v1', 'VERTICAL'))
      .flush({ detail: 'No' }, { status: 500, statusText: 'Error' });
    await asentar();
    await asentar();
    boton('Quedarme y seguir')!.click();
    expect(await otra).toBe(false);
  });

  // ---- T035: teclado, foco y anuncios de punta a punta

  /** Lo que se anuncia con el LiveAnnouncer, en orden. */
  const espiarAnuncios = () => {
    const anuncios: string[] = [];
    vi.spyOn(TestBed.inject(LiveAnnouncer), 'announce').mockImplementation(async (m) => {
      anuncios.push(String(m));
    });
    return anuncios;
  };
  /** Ctrl + una tecla sobre un elemento, como la persona. */
  const ctrl = (en: Element, key: string, extra: KeyboardEventInit = {}) => {
    const ev = new KeyboardEvent('keydown', {
      key,
      ctrlKey: true,
      bubbles: true,
      cancelable: true,
      ...extra,
    });
    en.dispatchEvent(ev);
    f.detectChanges();
    return ev;
  };

  it('Ctrl+Z y Ctrl+Y (o Ctrl+Mayús+Z) deshacen y rehacen en toda la pantalla y se anuncian; en un campo de texto, no (T035)', async () => {
    const anuncios = espiarAnuncios();
    await pintar(vista());
    editor().ajustar('titular', { x: 40, y: 600 });
    f.detectChanges();
    const deshacer = boton('Deshacer')!;
    deshacer.focus();
    expect(ctrl(deshacer, 'z').defaultPrevented).toBe(true);
    expect(editor().maquetacion().bloques).toEqual({});
    expect(anuncios.at(-1)).toBe('Se deshizo el último cambio.');
    // Era el último paso: «Deshacer» queda con aria-disabled y el foco no se va.
    expect(deshacer.getAttribute('aria-disabled')).toBe('true');
    expect(document.activeElement).toBe(deshacer);

    ctrl(deshacer, 'y');
    expect(editor().maquetacion().bloques).toEqual({ titular: { x: 40, y: 600 } });
    expect(anuncios.at(-1)).toBe('Se rehízo el cambio.');
    ctrl(deshacer, 'z');
    ctrl(deshacer, 'Z', { shiftKey: true });
    expect(editor().maquetacion().bloques).toEqual({ titular: { x: 40, y: 600 } });

    // Con el ratón, los botones de la barra también lo dicen.
    boton('Deshacer')!.click();
    f.detectChanges();
    expect(editor().maquetacion().bloques).toEqual({});
    expect(anuncios.at(-1)).toBe('Se deshizo el último cambio.');
    boton('Rehacer')!.click();
    f.detectChanges();
    expect(anuncios.at(-1)).toBe('Se rehízo el cambio.');

    // En un campo donde se escribe, Ctrl+Z es el del navegador: no toca la maquetación.
    await pestana('Chat');
    const area = el().querySelector('app-chat-flyer textarea')!;
    expect(ctrl(area, 'z').defaultPrevented).toBe(false);
    expect(editor().maquetacion().bloques).toEqual({ titular: { x: 40, y: 600 } });
  });

  it('mientras se escribe en Texto no hay maquetación que deshacer: Ctrl+Z no la toca (T035)', async () => {
    await pintar(vista());
    editor().ajustar('titular', { x: 40 });
    await pestana('Texto');
    boton('Corregir a mano')!.click();
    await asentar();
    const titulo = el().querySelector('#t-editor')!;
    expect(ctrl(titulo, 'z').defaultPrevented).toBe(false);
    expect(editor().maquetacion().bloques).toEqual({ titular: { x: 40 } });
    http.match({ method: 'PUT' }).forEach((r) => r.flush({ revision: 1 }));
  });

  it('el conflicto y la pregunta al salir se van sin perder el foco: va al título de la versión (T035)', async () => {
    await pintar(vista());
    editor().ajustar('titular', { x: 40 });
    void editor().vaciar();
    http
      .expectOne(PUT_MAQ('v1', 'VERTICAL'))
      .flush(
        { actual: { formato: 'VERTICAL', revision: 4, bloques: {}, fondo: null } },
        { status: 409, statusText: 'Conflict' },
      );
    await asentar();
    boton('Cargar la suya')!.focus();
    boton('Cargar la suya')!.click();
    await asentar();
    expect(el().querySelector('.arriba .conflicto')).toBeNull();
    expect(document.activeElement?.id).toBe('t-version');

    editor().ajustar('titular', { x: 80 });
    const salida = editor().salir();
    http
      .expectOne(PUT_MAQ('v1', 'VERTICAL'))
      .flush({ detail: 'No' }, { status: 500, statusText: 'Error' });
    await asentar();
    await asentar();
    expect(document.activeElement?.textContent?.trim()).toBe('Quedarme y seguir');
    boton('Quedarme y seguir')!.click();
    expect(await salida).toBe(false);
    await asentar();
    expect(el().querySelector('[role="alertdialog"]')).toBeNull();
    expect(document.activeElement?.id).toBe('t-version');
    http.match({ method: 'PUT' }).forEach((r) => r.flush({ revision: 5 }));
  });

  it('cancelar el editor sin ninguna versión deja el foco en la pestaña Texto, no en la página (T035)', async () => {
    await pintar(vista({ versionEnUso: null, versiones: [] }));
    await pestana('Texto');
    boton('Escribir a mano')!.focus();
    boton('Escribir a mano')!.click();
    await asentar();
    expect(document.activeElement?.id).toBe('t-editor');
    boton('Cancelar')!.click();
    await asentar();
    expect(el().querySelector('#t-editor')).toBeNull();
    const enTexto = el().querySelector('[role="tabpanel"]:not([inert]) .herramienta')!;
    expect(enTexto.contains(document.activeElement)).toBe(true);
    expect(document.activeElement?.textContent?.trim()).toBe('Escribir a mano');
  });

  it('«Abrir la pestaña Foto» lleva el foco a «El flyer usa», dentro de la pestaña (T035)', async () => {
    await pintar(
      vista({ foto: { tipo: 'image/png', bytes: 10, foco: 'CENTRO' } } as Partial<FlyerVista>),
    );
    http.match(`${BASE}/foto`).forEach((r) => r.flush(new Blob(['x'], { type: 'image/png' })));
    (f.componentInstance as unknown as { irA(d: string): void }).irA('foto');
    await asentar();
    const panel = el().querySelector('[role="tabpanel"]:not([inert])')!;
    expect(el().querySelector('[role="tab"][aria-selected="true"]')?.textContent?.trim()).toBe(
      'Foto',
    );
    expect(panel.contains(document.activeElement)).toBe(true);
    expect((document.activeElement as HTMLInputElement).name).toBe('imagen-flyer');
  });

  it('descargar guarda antes lo pendiente y baja el PNG con la maquetación, igual que el lienzo (FR-122)', async () => {
    await pintar(vista());
    editor().ajustar('titular', { x: 40, y: 600 });
    f.detectChanges();
    const lienzo = svgDelLienzo()!.querySelector(':scope > g[data-bloque="titular"]')!.outerHTML;
    descargar().click();
    // Primero el guardado; la descarga espera.
    http.expectNone(`${BASE}/descargas`);
    const put = http.expectOne(PUT_MAQ('v1', 'VERTICAL'));
    put.flush({ formato: 'VERTICAL', revision: 1, bloques: put.request.body.bloques });
    await servirDescargas(['VERTICAL']);
    await asentar();
    http.expectOne(BASE).flush(vista());
    await asentar();
    expect(exportados).toHaveLength(1);
    expect(exportados[0]).toContain(lienzo);
    expect(guardados).toEqual(['flyer-sabado-v1-vertical.png']);
  });

  it('si la maquetación no se puede guardar, no descarga y dice por qué', async () => {
    await pintar(vista());
    editor().ajustar('titular', { x: 40 });
    descargar().click();
    http
      .expectOne(PUT_MAQ('v1', 'VERTICAL'))
      .error(new ProgressEvent('error'), { status: 0, statusText: 'Unknown Error' });
    await asentar();
    await asentar();
    expect(exportados).toEqual([]);
    http.expectNone(`${BASE}/descargas`);
    expect(el().querySelector('.arriba [role="alert"]')?.textContent).toContain(
      'La maquetación todavía no está guardada',
    );
  });

  it('con avisos de maquetación, se ven junto al lienzo y «Descargar» recuerda que sale tal como se ve, sin preguntar', async () => {
    await pintar(
      vista({
        versionEnUso: {
          ...V1,
          maquetaciones: [
            {
              formato: 'VERTICAL',
              revision: 1,
              bloques: { titular: { x: 2000, y: 600 } },
              fondo: null,
            },
          ],
        },
      }),
    );
    expect(el().querySelector('app-lienzo-flyer .avisos-maq')?.textContent).toContain(
      'Fuera del lienzo',
    );
    expect(descargar().disabled).toBe(false);
    el()
      .querySelector<HTMLButtonElement>('app-barra-flyer button[aria-label="Otros formatos"]')!
      .click();
    f.detectChanges();
    boton('Los tres formatos')!.click();
    f.detectChanges();
    await asentar();
    expect(el().querySelector('app-barra-flyer .recordatorio')?.textContent?.trim()).toBe(
      'Sale tal como se ve, con avisos de maquetación en vertical (1).',
    );
    await servirDescargas(['VERTICAL', 'CUADRADO', 'HISTORIA']);
    await asentar();
    http.expectOne(BASE).flush(vista());
    await asentar();
    expect(guardados).toHaveLength(3);
    expect(el().querySelector('[role="alertdialog"]')).toBeNull();
  });

  it('al abrir, avisa si la maquetación cambió después de descargar, junto a los datos cambiados (FR-123)', async () => {
    await pintar(
      vista({ datosCambiados: true, versionEnUso: { ...V1, maquetacionCambiada: ['HISTORIA'] } }),
    );
    expect(texto()).toContain('Los datos de la campaña cambiaron desde la última descarga');
    expect(texto()).toContain(
      'La maquetación del formato historia cambió desde la última descarga',
    );
    formato('Historia');
    descargar().click();
    await servirDescargas(['HISTORIA']);
    await asentar();
    http.expectOne(BASE).flush(vista());
    await asentar();
    expect(texto()).not.toContain('La maquetación del formato historia cambió');
  });

  it('cambiar la maquetación de la versión en uso avisa que hay que volver a descargarla; sigue en uso', async () => {
    await pintar(vista());
    expect(texto()).not.toContain('Cambiaste la maquetación de la versión en uso');
    editor().ajustar('titular', { x: 40 });
    f.detectChanges();
    const aviso = el().querySelector('app-lienzo-flyer .en-uso-cambiada');
    expect(aviso?.textContent).toContain(
      'Cambiaste la maquetación de la versión en uso. Sigue en uso; si ya la compartiste, descárgala otra vez.',
    );
    expect(aviso?.getAttribute('role')).toBe('status');
    expect(el().querySelector('app-lienzo-flyer .estado[data-tono="ok"]')?.textContent).toBe(
      'En uso',
    );

    descargar().click();
    const put = http.expectOne(PUT_MAQ('v1', 'VERTICAL'));
    put.flush({ formato: 'VERTICAL', revision: 1, bloques: put.request.body.bloques });
    await servirDescargas(['VERTICAL']);
    await asentar();
    http.expectOne(BASE).flush(vista());
    await asentar();
    expect(el().querySelector('app-lienzo-flyer .en-uso-cambiada')).toBeNull();
  });

  it('la tira pinta cada miniatura con su maquetación, y la abierta con la que se ve ahora', async () => {
    await pintar(
      vista({
        versiones: [
          {
            id: 'v2',
            numero: 2,
            angulo: 'CASO',
            contenido: V2.contenido,
            maquetaciones: [
              {
                formato: 'VERTICAL',
                revision: 1,
                bloques: { titular: { escala: 0.8 } },
                fondo: null,
              },
            ],
          },
          { id: 'v1', numero: 1, angulo: 'ESPEJO', enUso: true },
        ],
      }),
    );
    const titularDe = (n: number) =>
      mini(n).querySelector('svg > g[data-bloque="titular"]')?.getAttribute('transform');
    expect(titularDe(2)).toContain('scale(0.8)');
    expect(titularDe(1)).toBeNull();
    editor().ajustar('titular', { x: 40, y: 600 });
    f.detectChanges();
    expect(titularDe(1)).toMatch(/^translate\(40 600\)/);
  });

  it('una campaña archivada no ofrece deshacer ni dice nada del guardado: la maquetación solo se ve', async () => {
    await pintar(vista({ archivada: true, versionEnUso: V1_MOVIDA }));
    expect(el().querySelector('app-barra-flyer .guardado')).toBeNull();
    expect(boton('Deshacer')).toBeUndefined();
    expect(editor().editable()).toBe(false);
    expect(titularDelLienzo()?.getAttribute('transform')).toMatch(/^translate\(40 600\)/);
  });

  // ---- T032: escribir en el lienzo

  it('colores y letra del titular y el fondo: en el lienzo y en el PNG, solo en su formato (FR-115, FR-122)', async () => {
    await pintar(vista());
    expect(titularDelLienzo()?.outerHTML).not.toContain('Playfair Display');
    expect(svgDelLienzo()!.outerHTML).not.toContain('#fbf1e4');
    // Una mitad de cada color, otra letra y otro fondo, como desde la barra del bloque.
    editor().ajustar('titular', { colores: ['#ff0000', '#00aa00'] });
    editor().ajustar('titular', { letra: 'PLAYFAIR' });
    editor().cambiarFondo('#fbf1e4');
    f.detectChanges();
    const titular = titularDelLienzo()!;
    expect(titular.outerHTML).toContain('Playfair Display');
    expect(titular.querySelector('[fill="#ff0000"]')).not.toBeNull();
    expect(titular.querySelector('[fill="#00aa00"]')).not.toBeNull();
    expect(svgDelLienzo()!.outerHTML).toContain('#fbf1e4');
    const enElLienzo = titular.outerHTML;

    descargar().click();
    const put = http.expectOne(PUT_MAQ('v1', 'VERTICAL'));
    expect(put.request.body).toMatchObject({
      bloques: { titular: { colores: ['#ff0000', '#00aa00'], letra: 'PLAYFAIR' } },
      fondo: '#fbf1e4',
    });
    put.flush({ formato: 'VERTICAL', revision: 1, bloques: put.request.body.bloques });
    await servirDescargas(['VERTICAL']);
    await asentar();
    http.expectOne(BASE).flush(vista());
    await asentar();
    // El PNG sale del mismo SVG que el lienzo: la letra y los colores cambiados van dentro.
    expect(exportados).toHaveLength(1);
    expect(exportados[0]).toContain(enElLienzo);
    expect(exportados[0]).toContain('#fbf1e4');

    // Los otros formatos no cambian (FR-112).
    formato('Cuadrado');
    expect(editor().maquetacion()).toEqual({ bloques: {}, fondo: null });
    expect(titularDelLienzo()?.outerHTML).not.toContain('Playfair Display');
    expect(titularDelLienzo()?.querySelector('[fill="#ff0000"]')).toBeNull();
    expect(svgDelLienzo()!.outerHTML).not.toContain('#fbf1e4');
  });

  it('un texto que casi no se distingue de lo que tiene detrás avisa de contraste, sin bloquear la descarga', async () => {
    await pintar(vista());
    expect(el().querySelector('app-lienzo-flyer .avisos-maq')).toBeNull();
    // Casi negro sobre el negro del editorial.
    editor().ajustar('titular', { colores: ['#151515', '#151515'] });
    f.detectChanges();
    const avisos = el().querySelector('app-lienzo-flyer .avisos-maq')!.textContent;
    expect(avisos).toContain('Puede leerse mal.');
    expect(avisos).toContain('El texto del titular se distingue poco');
    expect(descargar().disabled).toBe(false);

    // Restablecer los colores lo quita; un fondo claro bajo el texto claro lo trae en otros bloques.
    editor().ajustar('titular', { colores: undefined });
    editor().cambiarFondo('#f3f7f1');
    f.detectChanges();
    const conFondo = el().querySelector('app-lienzo-flyer .avisos-maq')!.textContent;
    expect(conFondo).toContain('El texto del titular se distingue poco');
    expect(conFondo).toContain('El texto de la bajada se distingue poco');
    editor().cambiarFondo(null);
    f.detectChanges();
    expect(el().querySelector('app-lienzo-flyer .avisos-maq')).toBeNull();
  });

  describe('escribir en el lienzo (T032)', () => {
    beforeEach(() => {
      // Desde 1024 px se monta la capa de edición del lienzo.
      Object.defineProperty(document.defaultView!, 'matchMedia', {
        configurable: true,
        value: (consulta: string) => ({
          matches: consulta === '(min-width: 64rem)',
          media: consulta,
          addEventListener: () => undefined,
          removeEventListener: () => undefined,
        }),
      });
    });

    afterEach(() => {
      delete (document.defaultView as unknown as Record<string, unknown>)['matchMedia'];
    });

    const rectDe = (id: string) =>
      el().querySelector<SVGRectElement>(`app-lienzo-flyer rect.bloque[data-id="${id}"]`)!;
    const campo = (nombre: string) =>
      el().querySelector<HTMLInputElement>(`app-lienzo-flyer form.escribir [name="${nombre}"]`)!;
    const escribirEnLienzo = (nombre: string, valor: string) => {
      campo(nombre).value = valor;
      campo(nombre).dispatchEvent(new Event('input'));
      f.detectChanges();
    };
    const intro = (en: Element) => {
      en.dispatchEvent(
        new KeyboardEvent('keydown', { key: 'Enter', bubbles: true, cancelable: true }),
      );
      f.detectChanges();
    };
    const V3_COPIADA: VersionFlyer = {
      ...V1,
      id: 'v3',
      numero: 3,
      origen: 'PERSONA',
      versionBaseId: 'v1',
      contenido: { ...CONTENIDO, titular: 'Vuelve a decidir', titularAcento: 'lo que es tuyo' },
      maquetaciones: [
        { formato: 'VERTICAL', revision: 1, bloques: { titular: { escala: 1.2 } }, fondo: null },
      ],
    };

    it('Intro sobre el titular abre el campo; Intro crea una sola versión con las dos mitades, firmada, y abre la nueva con la maquetación que copió el servidor', async () => {
      TestBed.inject(SettingsStore).staffUsuario.set('Ana Torres');
      await pintar(vista({ versionEnUso: { ...V1, fotoIdeal: 'Una mujer en la ventana' } }));
      rectDe('titular').focus();
      intro(rectDe('titular'));
      await asentar();
      expect(campo('titular').value).toBe('Resuelves lo de todos');

      escribirEnLienzo('titular', 'Vuelve a decidir');
      escribirEnLienzo('titularAcento', 'lo que es tuyo');
      intro(campo('titularAcento'));
      await asentar();
      const req = http.expectOne({ method: 'POST', url: `${BASE}/versiones/manual` });
      expect(req.request.body).toEqual({
        idPeticion: expect.any(String),
        angulo: 'ESPEJO',
        contenido: {
          ...CONTENIDO,
          titular: 'Vuelve a decidir',
          titularAcento: 'lo que es tuyo',
          pregunta: null,
          etiquetas: null,
          pie: null,
        },
        versionBaseId: 'v1',
        fotoIdeal: 'Una mujer en la ventana',
        actor: 'Ana Torres',
      });
      req.flush(V3_COPIADA, { status: 201, statusText: 'Created' });
      await asentar();
      http.expectOne(BASE).flush(
        vista({
          versionEnUso: V3_COPIADA,
          versiones: [
            { id: 'v3', numero: 3, angulo: 'ESPEJO', origen: 'PERSONA', enUso: true },
            { id: 'v1', numero: 1, angulo: 'ESPEJO', origen: 'IA', enUso: false },
          ],
        }),
      );
      await asentar();
      // Se abre la nueva, con la maquetación que ya copió el servidor: nadie la guarda de nuevo.
      expect(el().querySelector('#t-version')?.textContent).toContain('v3 · El espejo');
      expect(editor().versionId()).toBe('v3');
      expect(editor().maquetacion()).toEqual({
        bloques: { titular: { escala: 1.2 } },
        fondo: null,
      });
      expect(titularDelLienzo()?.getAttribute('transform')).toContain('scale(1.2)');
      http.expectNone({ method: 'PUT' });
      expect(el().querySelector('app-lienzo-flyer form.escribir')).toBeNull();
      expect(el().querySelector('[role="status"].ok')?.textContent).toContain(
        'La corrección pasó a estar en uso en lugar de la v1.',
      );
    });

    it('con la maquetación sin guardar, la guarda antes de crear la versión, para que la copia la lleve', async () => {
      await pintar(vista());
      editor().ajustar('titular', { x: 40, y: 600 });
      f.detectChanges();
      rectDe('bajada').focus();
      intro(rectDe('bajada'));
      await asentar();
      escribirEnLienzo('bajada', 'Una tarde para decidir con calma.');
      intro(campo('bajada'));
      await asentar();
      // Primero la maquetación; la versión, después.
      http.expectNone({ method: 'POST', url: `${BASE}/versiones/manual` });
      const put = http.expectOne({ method: 'PUT', url: PUT_MAQ('v1', 'VERTICAL') });
      put.flush({ formato: 'VERTICAL', revision: 1, bloques: put.request.body.bloques });
      await asentar();
      const req = http.expectOne({ method: 'POST', url: `${BASE}/versiones/manual` });
      expect(req.request.body.contenido.bajada).toBe('Una tarde para decidir con calma.');
      expect(req.request.body.contenido.titular).toBe('Resuelves lo de todos');
      req.flush({ ...V3_COPIADA, maquetaciones: [] }, { status: 201, statusText: 'Created' });
      await asentar();
      http.expectOne(BASE).flush(vista());
      await asentar();
      expect(editor().versionId()).toBe('v3');
    });

    it('si el servidor no lo acepta, el campo sigue abierto con la falla en su texto y no se abre nada', async () => {
      await pintar(vista());
      rectDe('titular').focus();
      intro(rectDe('titular'));
      await asentar();
      escribirEnLienzo('titular', 'Un taller de dos horas');
      intro(campo('titular'));
      await asentar();
      http
        .expectOne({ method: 'POST', url: `${BASE}/versiones/manual` })
        .flush(
          { fallas: [{ campo: 'titular', mensaje: 'El titular habla del formato del evento.' }] },
          { status: 422, statusText: 'Unprocessable Entity' },
        );
      await asentar();
      const form = el().querySelector('app-lienzo-flyer form.escribir')!;
      expect(form.textContent).toContain('El titular habla del formato del evento.');
      expect(form.querySelector('[role="alert"]')?.textContent).toContain(
        'No se guardó: hay que corregir lo marcado.',
      );
      expect(editor().versionId()).toBe('v1');
    });

    it('un bloque que no es contenido no se escribe: su aviso abre la pestaña Datos, con el foco dentro', async () => {
      await pintar(vista());
      rectDe('marca').focus();
      intro(rectDe('marca'));
      await asentar();
      expect(el().querySelector('app-lienzo-flyer form.escribir')).toBeNull();
      boton('Abrir la pestaña Datos')!.click();
      await asentar();
      const elegida = el().querySelector<HTMLElement>('[role="tab"][aria-selected="true"]');
      expect(elegida?.textContent?.trim()).toBe('Datos');
      // El foco va al primer control de la pestaña, no se queda en su nombre (T035).
      const panel = el().querySelector('[role="tabpanel"]:not([inert])')!;
      expect(panel.contains(document.activeElement)).toBe(true);
      expect(document.activeElement?.tagName).toBe('SUMMARY');
      expect(document.activeElement?.textContent).toContain('Días que anuncia el flyer');
      http.expectNone({ method: 'POST' });
    });
  });
});

describe('para la plantilla', () => {
  it('pasa los nombres del servidor a los de la plantilla, con las filas de datos', () => {
    const c = contenidoParaPlantilla(CONTENIDO, DATOS);
    expect(c.titular_acento).toBe('y lo tuyo espera');
    expect(c.nota_margen).toBe('Lo que nadie te pregunta');
    expect(c.pregunta).toBeNull();
    expect(c.datos).toEqual(DATOS);
    expect(contenidoParaPlantilla(CONTENIDO, undefined).datos).toEqual([]);
  });

  it('la marca lleva el nombre, la firma, el ponente, el programa y los datos de FR-039, nunca la sede', () => {
    expect(
      marcaParaPlantilla(
        vista({ programa: 'Sistema', rolPonente: 'Coach', cupos: 30, modalidad: 'VIRTUAL' }),
      ),
    ).toEqual({
      nombre: 'RENASER',
      firma: null,
      lugar: null,
      ponente: 'Ana Torres',
      programa: 'Sistema',
      rol: 'Coach',
      cupos: 30,
      modalidad: 'VIRTUAL',
    });
    expect(marcaParaPlantilla({} as FlyerVista)).toEqual({
      nombre: 'RENASER',
      firma: null,
      lugar: null,
      ponente: null,
      programa: null,
      rol: null,
      cupos: null,
      modalidad: null,
    });
  });

  it('el diseño de cada versión; las de antes de la ampliación, editorial (T059)', () => {
    expect(disenoParaPlantilla('RETRATO')).toBe('retrato');
    expect(disenoParaPlantilla('DORADO')).toBe('dorado');
    expect(disenoParaPlantilla(undefined)).toBe('editorial');
    expect(disenoParaPlantilla(null)).toBe('editorial');
  });
});
