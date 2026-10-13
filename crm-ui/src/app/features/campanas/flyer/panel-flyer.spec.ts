import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import type { FlyerVista, VersionFlyer } from '../../../core/api/models';
import { campanaDePrueba } from '../../../core/campanas/campanas-prueba';
import { SettingsStore } from '../../../core/settings/settings-store';
import { EXPORTAR_PNG, GUARDAR_ARCHIVO } from './descarga';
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
  /** Un botón de la pantalla, fuera del historial (ese tiene su propio «Poner en uso»). */
  const boton = (etiqueta: string) =>
    [...el().querySelectorAll('button')].find(
      (b) => !b.closest('app-historial-flyer') && b.textContent?.trim().startsWith(etiqueta),
    );
  /** La fila de la vN del historial y uno de sus botones. */
  const fila = (n: number) =>
    [...el().querySelectorAll<HTMLElement>('app-historial-flyer li')].find((li) =>
      li.textContent?.trim().startsWith(`v${n} ·`),
    )!;
  const enHistorial = (n: number, etiqueta: string) =>
    [...fila(n).querySelectorAll('button')].find((b) => b.textContent?.trim() === etiqueta);
  const asentar = async () => {
    await new Promise((r) => setTimeout(r));
    f.detectChanges();
  };

  beforeEach(() => {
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
    // El chat bajo la versión abierta carga su conversación al aparecer (T066): vacía, si la prueba no la atendió.
    http.match(`${BASE}/chat`).forEach((r) => r.flush([]));
    http.verify();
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

  it('compone la versión en uso en vertical, con las filas del servidor y sin la sede bajo la marca', async () => {
    await pintar(vista());
    const svg = el().querySelector('.lienzo svg');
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
    const svg = el().querySelector('.lienzo svg')!;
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
    expect(boton('Descargar PNG')?.disabled).toBe(false);
  });

  it('el costo dice lo conocido y cuántos usos no tienen costo, nunca «0»', async () => {
    await pintar(vista());
    expect(el().querySelector('.costo')?.textContent).toContain(
      'Costo de IA: US$ 0.0085, más 1 uso con costo desconocido',
    );
  });

  it('generar pide las cuatro con un idPeticion, enseña la primera nueva y ofrece ponerla en uso (T056, T069)', async () => {
    await pintar(vista());
    expect(texto()).toContain('Salen cuatro versiones a la vez');
    expect(
      Array.from(el().querySelectorAll('.angulos strong')).map((s) => s.textContent?.trim()),
    ).toEqual([
      'El espejo · editorial',
      'Lo que recupera · dorado',
      'El caso · claro',
      'El espejo · retrato',
    ]);
    expect(el().querySelector('input[name="angulo"]')).toBeNull();
    boton('Generar cuatro versiones')!.click();
    f.detectChanges();
    expect(boton('Generando')?.disabled).toBe(true);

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
    boton('Generar')!.click();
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

    // T041: el aviso trae su propio «Escribir a mano», que abre el editor vacío (FR-016).
    const enElAviso = el().querySelector<HTMLButtonElement>('[role="alert"] + .acciones button')!;
    expect(enElAviso.textContent?.trim()).toBe('Escribir a mano');
    enElAviso.click();
    f.detectChanges();
    expect(el().querySelector('#t-editor')?.textContent).toContain('Escribir a mano');
    expect(el().querySelector('[role="alert"]')).toBeNull();
  });

  it('si falta alguna de las cuatro, enseña la que quedó en uso y avisa de cuál faltó, con «Escribir a mano» (T056)', async () => {
    await pintar(vista({ versionEnUso: null, versiones: [] }));
    boton('Generar cuatro versiones')!.click();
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
    expect(el().querySelector('#t-version')?.textContent).toContain('v2 · El caso');
    expect(el().querySelector('[role="alert"]')?.textContent).toContain(
      'No salió «Lo que recupera · dorado»: la IA tardó demasiado en responder.',
    );
    const acciones = Array.from(el().querySelectorAll('[role="alert"] + .acciones button')).map(
      (b) => b.textContent?.trim(),
    );
    expect(acciones).toEqual(['Reintentar la que faltó', 'Escribir a mano']);
    expect(el().querySelectorAll('app-miniaturas-flyer .miniatura')).toHaveLength(2);
  });

  it('«Reintentar la que faltó» repite la petición con el mismo idPeticion y abre la que salió (T060, R18)', async () => {
    await pintar(vista({ versionEnUso: null, versiones: [] }));
    boton('Generar cuatro versiones')!.click();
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

    boton('Reintentar la que faltó')!.click();
    const reintento = http.expectOne(`${BASE}/generaciones`);
    expect(reintento.request.body).toEqual({ idPeticion: id });
    const V3: VersionFlyer = { ...V1, id: 'v3', numero: 3, angulo: 'RECUPERA', diseno: 'DORADO' };
    reintento.flush(
      { versiones: [V1, V3, V2], fallidas: [], titularRepetido: false },
      { status: 201, statusText: 'Created' },
    );
    await asentar();
    http
      .expectOne(BASE)
      .flush(vista({ versionEnUso: V1, versiones: [{ id: 'v3' }, { id: 'v2' }, { id: 'v1' }] }));
    await asentar();
    expect(el().querySelector('#t-version')?.textContent).toContain('v3 · Lo que recupera');
    expect(el().querySelector('[role="alert"]')).toBeNull();
    expect(boton('Reintentar la que faltó')).toBeUndefined();
    const minis = Array.from(el().querySelectorAll('app-miniaturas-flyer .miniatura'));
    expect(minis.map((m) => m.querySelector('strong')?.textContent?.trim())).toEqual([
      'v1 · El espejo',
      'v3 · Lo que recupera',
      'v2 · El caso',
    ]);
    expect(minis[0].textContent).toContain('En uso');
    expect(minis[1].textContent).toContain('dorado');
    expect(minis[1].getAttribute('aria-pressed')).toBe('true');
    expect(minis[1].querySelector('svg')?.outerHTML).toContain('Playfair Display');

    // Tocar una miniatura la abre grande, como «Abrir» en el historial.
    (minis[2] as HTMLButtonElement).click();
    http.expectOne(`${BASE}/versiones/v2`).flush(V2);
    await asentar();
    expect(el().querySelector('#t-version')?.textContent).toContain('v2 · El caso');
  });

  it('escribir desde cero compone en el diseño del ángulo elegido; corregir, en el de la base (T060)', async () => {
    await pintar(vista());
    boton('Escribir a mano')!.click();
    f.detectChanges();
    const previa = () => el().querySelector('.previa .lienzo svg')?.outerHTML ?? '';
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

  it('el chat va bajo la versión abierta; un cambio abre la versión nueva, recarga y avisa si quedó en uso (T066)', async () => {
    await pintar(vista());
    http.expectOne(`${BASE}/chat`).flush([]);
    await asentar();
    expect(el().querySelector('#t-chat')?.textContent).toContain('Pedir cambios al agente');
    expect(texto()).toContain('Sobre la v1 · El espejo');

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
  });

  it('con el agente caído, «Corregir a mano» abre el editor sobre la versión abierta (T066)', async () => {
    await pintar(vista());
    http.expectOne(`${BASE}/chat`).flush([]);
    await asentar();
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
    f.detectChanges();
    expect(el().querySelector('#t-editor')).not.toBeNull();
    expect(el().querySelector<HTMLInputElement>('[name="titular"]')?.value).toBe(
      'Resuelves lo de todos',
    );
  });

  it('si dos titulares salieron iguales, lo avisa (FR-009)', async () => {
    await pintar(vista());
    boton('Generar cuatro versiones')!.click();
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

  it('una versión con un hallazgo no se pone en uso; descartarlo pide un motivo y lo firma con el nombre de Ajustes', async () => {
    TestBed.inject(SettingsStore).staffUsuario.set('Ana Torres');
    const conHallazgo: VersionFlyer = {
      ...V2,
      sinCaso: false,
      titularSobra: null,
      bloqueada: true,
      hallazgos: [
        { id: 'h1', tipo: 'HORA_DISTINTA', campo: 'pie', fragmento: '7 pm', estado: 'ABIERTO' },
      ],
    };
    await pintar(vista({ versionEnUso: null, versiones: [{ id: 'v2' }] }));
    // Se enseña la versión que acaba de llegar con su hallazgo, como tras generar.
    f.componentInstance['mostrada'].set(conHallazgo);
    f.detectChanges();
    expect(texto()).toContain('La v2 tiene un hallazgo');
    expect(texto()).toContain('La hora no coincide con la del evento');
    expect(texto()).toContain('En el pie: «7 pm»');
    expect(boton('Poner en uso')).toBeUndefined();

    boton('Descartar')!.click();
    f.detectChanges();
    const motivo = el().querySelector('textarea')!;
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
      ...conHallazgo,
      bloqueada: false,
      hallazgos: [
        {
          ...conHallazgo.hallazgos![0],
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
    expect(boton('Poner en uso')).toBeDefined();
  });

  it('una campaña archivada se ve, con su aviso, y no deja generar', async () => {
    await pintar(vista({ archivada: true }));
    expect(texto()).toContain('Campaña archivada');
    expect(boton('Generar')).toBeUndefined();
    expect(el().querySelector('.lienzo svg')).not.toBeNull();
  });

  it('sin versiones dice que todavía no hay; con versiones pero ninguna en uso, que ninguna lo está', async () => {
    await pintar(vista({ versionEnUso: null }));
    expect(texto()).toContain('Ninguna versión está en uso: abre una del historial');
    expect(el().querySelector('.lienzo')).toBeNull();
  });

  it('una campaña que no existe lo dice', async () => {
    f = TestBed.createComponent(PanelFlyer);
    f.detectChanges();
    http.expectOne(BASE).flush({}, { status: 404, statusText: 'No existe' });
    http.expectOne(`/api/admin/campanas/${C}`).flush({}, { status: 404, statusText: 'No existe' });
    await asentar();
    expect(el().querySelector('[role="alert"]')?.textContent).toContain('Esta campaña no existe.');
  });

  // ---- T039: el historial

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

  it('el historial abre cualquier versión arriba, sin IA, y lleva el foco a su título', async () => {
    await pintar(vista({ versiones: DOS }));
    expect(fila(1).getAttribute('aria-current')).toBe('true');

    enHistorial(2, 'Abrir')!.click();
    http.expectOne({ method: 'GET', url: `${BASE}/versiones/v2` }).flush(V2);
    await asentar();
    expect(texto()).toContain('v2 · El caso');
    expect(texto()).toContain('No está en uso');
    const leido = Array.from(el().querySelectorAll('.lienzo svg text'))
      .map((t) => t.textContent)
      .join(' ');
    expect(leido).toContain('CAMBIAR SÍ ES POSIBLE');
    expect(fila(2).getAttribute('aria-current')).toBe('true');
    expect(document.activeElement?.id).toBe('t-version');
  });

  it('poner en uso desde el historial la enseña arriba, en uso', async () => {
    await pintar(vista({ versiones: DOS }));
    enHistorial(2, 'Poner en uso')!.click();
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
    expect(el().querySelector('.cabecera .estado')?.textContent).toContain('En uso');
    expect(enHistorial(2, 'Poner en uso')).toBeUndefined();
  });

  it('marcar «no sirve» la versión en uso la saca de uso y lo dice arriba', async () => {
    await pintar(vista());
    enHistorial(1, 'No sirve')!.click();
    f.detectChanges();
    expect(fila(1).textContent).toContain('sale de uso');
    enHistorial(1, 'Marcar «no sirve» y sacarla de uso')!.click();
    const req = http.expectOne({ method: 'PUT', url: `${BASE}/versiones/v1/valoracion` });
    expect(req.request.body).toEqual({ veredicto: 'NO_SIRVE', motivo: null });
    req.flush({ ...V1, veredicto: 'NO_SIRVE' });
    await asentar();
    http.expectOne(BASE).flush(
      vista({
        versionEnUso: null,
        versiones: [{ ...vista().versiones![0], enUso: false, veredicto: 'NO_SIRVE' }],
      }),
    );
    await asentar();
    expect(texto()).toContain('v1 · El espejo');
    expect(texto()).toContain('No está en uso');
    expect(texto()).toContain('Marcada «no sirve»: no se puede poner en uso.');
    expect(boton('Poner en uso')).toBeUndefined();
    expect(enHistorial(1, 'Poner en uso')!.disabled).toBe(true);
  });

  it('un 409 al poner en uso desde el historial recarga y abre la versión con sus hallazgos nuevos', async () => {
    await pintar(vista({ versiones: DOS }));
    enHistorial(2, 'Poner en uso')!.click();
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
    expect(fila(2).querySelector('[role="alert"]')?.textContent).toContain(
      'La v2 tiene hallazgos abiertos',
    );
    expect(enHistorial(2, 'Poner en uso')!.disabled).toBe(true);
  });

  // ---- T041: el editor a mano

  const enEditor = (nombre: string) =>
    el().querySelector<HTMLInputElement>(`app-editor-contenido [name="${nombre}"]`)!;
  const escribirEn = (nombre: string, valor: string) => {
    enEditor(nombre).value = valor;
    enEditor(nombre).dispatchEvent(new Event('input'));
    f.detectChanges();
  };
  const textoDelLienzo = () =>
    Array.from(el().querySelectorAll('.lienzo svg text'))
      .map((t) => t.textContent)
      .join(' ')
      .replace(/\s+/g, ' ');
  const V3: VersionFlyer = {
    ...V1,
    id: 'v3',
    numero: 3,
    origen: 'PERSONA',
    versionBaseId: 'v1',
    contenido: { ...CONTENIDO, titular: 'Vuelve a decidir' },
  };

  it('«Escribir a mano» abre el editor vacío con la vista previa en vivo, y deja lo demás en pausa', async () => {
    await pintar(vista());
    boton('Escribir a mano')!.click();
    await asentar();
    expect(el().querySelector('#t-editor')?.textContent).toContain('Escribir a mano');
    expect(document.activeElement?.id).toBe('t-editor');
    expect(el().querySelector('section[aria-labelledby="t-generar"]')?.hasAttribute('inert')).toBe(
      true,
    );
    expect(
      el().querySelector('section[aria-labelledby="t-historial"]')?.hasAttribute('inert'),
    ).toBe(true);
    expect(boton('Descargar PNG')).toBeUndefined();

    escribirEn('titular', 'Vuelve a decidir');
    expect(textoDelLienzo()).toContain('VUELVE A DECIDIR');
    expect(textoDelLienzo()).not.toContain('RESUELVES LO DE TODOS');
    boton('Historia')!.click();
    f.detectChanges();
    expect(el().querySelector('.lienzo svg')?.getAttribute('height')).toBe('1920');

    boton('Cancelar')!.click();
    f.detectChanges();
    boton('Descartar lo escrito')!.click();
    await asentar();
    expect(el().querySelector('#t-editor')).toBeNull();
    expect(texto()).toContain('v1 · El espejo');
    expect(textoDelLienzo()).toContain('RESUELVES LO DE TODOS');
    expect(el().querySelector('section[aria-labelledby="t-generar"]')?.hasAttribute('inert')).toBe(
      false,
    );
  });

  it('corregir la versión en uso: guardar enseña la nueva y dice que pasó a estar en uso', async () => {
    await pintar(vista());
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
  });

  it('si la corrección sale con hallazgos, la anterior sigue en uso y lo dice', async () => {
    await pintar(vista());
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
    expect(el().querySelector('[role="status"].aviso')?.textContent).toContain(
      'La v1 sigue en uso hasta que la v3 quede sin hallazgos.',
    );
    expect(boton('Descargar PNG')?.disabled).toBe(true);
  });

  it('una campaña archivada no ofrece corregir ni escribir a mano', async () => {
    await pintar(vista({ archivada: true }));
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

  it('cambia de formato sin pedir nada: la vista previa toma las medidas de cada uno', async () => {
    await pintar(vista());
    boton('Historia')!.click();
    f.detectChanges();
    expect(el().querySelector('.lienzo svg')?.getAttribute('height')).toBe('1920');
    expect(boton('Historia')?.getAttribute('aria-pressed')).toBe('true');
    boton('Cuadrado')!.click();
    f.detectChanges();
    expect(el().querySelector('.lienzo svg')?.getAttribute('height')).toBe('1080');
  });

  it('descargar compone el PNG, registra la descarga y solo con el 204 guarda el archivo', async () => {
    await pintar(vista());
    boton('Historia')!.click();
    f.detectChanges();
    boton('Descargar PNG')!.click();
    await servirDescargas(['HISTORIA']);
    await asentar();
    http.expectOne(BASE).flush(vista());
    await asentar();
    expect(exportados).toHaveLength(1);
    expect(exportados[0]).toContain('height="1920"');
    expect(guardados).toEqual(['flyer-sabado-v1-historia.png']);
  });

  it('«Descargar los tres» baja vertical, cuadrado e historia, cada uno con su registro', async () => {
    await pintar(vista());
    boton('Descargar los tres')!.click();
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
    boton('Descargar PNG')!.click();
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
    expect(texto()).toContain('hallazgos abiertos');
    expect(texto()).toContain('Una fecha que no es del evento');
    expect(boton('Descargar PNG')?.disabled).toBe(true);
  });

  it('si las letras no cargan, no registra ni descarga y lo dice', async () => {
    exportar = async () => {
      throw new SinLetras('La tipografía del flyer no terminó de cargar: no se descarga.');
    };
    await pintar(vista());
    boton('Descargar PNG')!.click();
    await asentar();
    expect(guardados).toEqual([]);
    expect(el().querySelector('[role="alert"]')?.textContent).toContain(
      'La tipografía del flyer no terminó de cargar',
    );
  });

  it('con días que no caben no se puede descargar, y dice por qué', async () => {
    await pintar(vista({ diasNoCaben: true }));
    expect(boton('Descargar PNG')?.disabled).toBe(true);
    expect(texto()).toContain(
      'Los días anunciados no caben en el flyer: limítalos abajo para poder descargar.',
    );
  });

  it('avisa si los datos cambiaron desde la última descarga y si la campaña ya pasó', async () => {
    await pintar(vista({ datosCambiados: true, campanaPasada: true }));
    expect(texto()).toContain('Los datos de la campaña cambiaron desde la última descarga');
    expect(texto()).toContain('Todos los días que anuncia el flyer ya pasaron.');
  });

  it('con foto, la vista previa la lleva con su encuadre', async () => {
    await pintar(vista({ foto: { tipo: 'image/jpeg', foco: 'DERECHA', bytes: 1000 } }));
    http.expectOne(`${BASE}/foto`).flush(new Blob(['jpeg'], { type: 'image/jpeg' }));
    // El blob pasa a `data:` con un FileReader, que necesita unas vueltas, como el del fondo.
    for (let i = 0; i < 4; i++) {
      await asentar();
    }
    const imagen = el().querySelector('.lienzo svg image');
    expect(imagen?.getAttribute('href')).toMatch(/^data:image\/jpeg;base64,/);
    expect(imagen?.getAttribute('preserveAspectRatio')).toBe('xMaxYMid slice');
  });

  // ---- T044: el fondo

  it('sin foto, el fondo entra en la vista previa, centrado', async () => {
    await pintar(vista({ foto: null, fondo: { escena: 'Una sala con luz de tarde' } }));
    http.expectOne(`${BASE}/fondo`).flush(new Blob(['png'], { type: 'image/png' }));
    // El blob pasa a `data:` con un FileReader, que necesita unas vueltas.
    for (let i = 0; i < 4; i++) {
      await asentar();
    }
    const imagen = el().querySelector('.lienzo svg image');
    expect(imagen?.getAttribute('href')).toMatch(/^data:image\/png;base64,/);
    expect(imagen?.getAttribute('preserveAspectRatio')).toBe('xMidYMid slice');
    expect(texto()).toContain('Foto, fondo, días y ponente');
  });

  it('con foto y fondo, manda la foto: el fondo ni se pide (FR-021)', async () => {
    await pintar(
      vista({
        foto: { tipo: 'image/jpeg', foco: 'IZQUIERDA', bytes: 1000 },
        fondo: { escena: 'Una sala con luz de tarde' },
        fondosDisponibles: true,
      }),
    );
    http.expectOne(`${BASE}/foto`).flush(new Blob(['jpeg'], { type: 'image/jpeg' }));
    await asentar();
    await asentar();
    http.expectNone(`${BASE}/fondo`);
    expect(el().querySelector('.lienzo svg image')?.getAttribute('href')).toMatch(
      /^data:image\/jpeg;base64,/,
    );
    expect(texto()).toContain('Hay foto: el flyer usa la foto');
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
