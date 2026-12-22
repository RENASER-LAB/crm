import { Location } from '@angular/common';
import { AparienciaStore } from '../../core/apariencia/apariencia';
import { HttpRequest, provideHttpClient } from '@angular/common/http';
import { HttpTestingController, TestRequest, provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { convertToParamMap, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { AtencionPendiente } from '../../core/conversaciones/atencion-pendiente';
import type { ConversacionBandejaApi, MensajeBandeja } from '../../core/conversaciones/bandeja-api';
import { PaseApi, PaseHumano } from '../../core/conversaciones/pase-api';
import { BandejaConversaciones, ESPERA_BUSQUEDA_MS, mezclar } from './bandeja';
import { ConversacionAbierta } from './conversacion-abierta';
import { CLAVE_NUMERO, TODOS } from './cuentas';
import { EnvioConversacion } from './envio';

export const ID = (n: number) => `0192a000-0000-7000-8000-${String(n).padStart(12, '0')}`;
const minutosAtras = (m: number) => new Date(Date.now() - m * 60_000).toISOString();
const enHoras = (h: number) => new Date(Date.now() + h * 3_600_000).toISOString();

export function conversacion(extra: Partial<ConversacionBandejaApi> = {}): ConversacionBandejaApi {
  return {
    conversation_id: ID(1), interlocutor: '51999888777', state: 'PENDIENTE_HUMANO', revision: 3, pending: true,
    window_until: enHoras(20), last_activity: minutosAtras(20.5), operador_id: null, responsable: null,
    contacto: { id: 'k1', nombre: 'Rosa Quispe' }, ...extra,
  };
}

export function mensaje(sequence: number, extra: Partial<MensajeBandeja> = {}): MensajeBandeja {
  return {
    message_id: ID(100 + sequence), sequence, direction: 'ENTRANTE', content: { type: 'text', text: { body: `mensaje ${sequence}` } },
    occurred_at: minutosAtras(30 - sequence), source: 'WHATSAPP', execution: null, delivery: null, ...extra,
  };
}

let paseDePrueba: PaseHumano | null = null;

describe('Los chats de Conversaciones (specs 011 y 052)', () => {
  let f: ComponentFixture<BandejaConversaciones>;
  let http: HttpTestingController;
  const consultar = vi.fn();
  const total = signal(2);
  const esperan = signal<ConversacionBandejaApi[]>([]);

  const el = () => f.nativeElement as HTMLElement;
  const texto = (selector: string) => el().querySelector(selector)?.textContent?.replace(/\s+/g, ' ').trim() ?? null;
  const paso = async () => {
    TestBed.tick();
    await new Promise((r) => setTimeout(r, 0));
    f.detectChanges();
  };
  /** Espera a que salga un pedido que cumpla `pred` y lo devuelve (exactamente uno). */
  async function pedido(pred: (r: HttpRequest<unknown>) => boolean): Promise<TestRequest> {
    for (let i = 0; i < 30; i++) {
      const r = http.match(pred);
      if (r.length === 1) return r[0];
      if (r.length > 1) throw new Error(`${r.length} pedidos iguales`);
      await new Promise((res) => setTimeout(res, 0));
    }
    throw new Error('No salió el pedido esperado');
  }
  /** La lista, sin contar los pedidos de un solo chat: esos preguntan cuánto hay pendiente en cada cuenta. */
  const lista = (r: HttpRequest<unknown>) => r.url === '/api/bandeja/conversaciones' && r.params.get('limit') !== '1';
  const conteo = (r: HttpRequest<unknown>) => r.url === '/api/bandeja/conversaciones' && r.params.get('limit') === '1' && !r.params.has('cuenta');
  const deCuenta = (cuenta: string) => (r: HttpRequest<unknown>) => lista(r) && r.params.get('cuenta') === cuenta;
  const marcas = (id = ID(1)) => (r: HttpRequest<unknown>) => r.url === `/api/bandeja/conversaciones/${id}/marcas`;
  const boton = (texto: string, dentro: ParentNode = el()) => [...dentro.querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.replace(/\s+/g, ' ').trim().startsWith(texto))!;
  const pulsar = (b: HTMLElement) => {
    b.click();
    f.detectChanges();
  };
  /** Los menús se abren en una capa aparte, fuera del componente. */
  const abrirMenu = (menu: string) => {
    pulsar(el().querySelector<HTMLButtonElement>(`[aria-label="${menu}"]`)!);
    return [...document.querySelectorAll<HTMLElement>('[role="menuitem"]')];
  };
  const delMenu = (menu: string, opcion: string) => pulsar(abrirMenu(menu).find((b) => b.textContent?.includes(opcion))!);
  const hilo = (id = ID(1)) => (r: HttpRequest<unknown>) => r.url === `/api/bandeja/conversaciones/${id}/mensajes` && r.method === 'GET';

  /** `numeros`: los WhatsApp de la empresa. Sin ninguno (o con uno) se entra directo a sus chats. */
  async function montar(query: Record<string, string> = {}, numeros: unknown[] | 'falla' = [], redes: unknown[] = []): Promise<void> {
    f = TestBed.createComponent(BandejaConversaciones);
    f.componentRef.setInput('consulta', convertToParamMap(query));
    f.detectChanges();
    const deNumeros = await pedido((r) => r.url === '/api/admin/numeros-whatsapp');
    if (numeros === 'falla') deNumeros.flush({}, { status: 503, statusText: 'x' });
    else deNumeros.flush(numeros);
    (await pedido((r) => r.url === '/api/bandeja/cuentas-de-redes')).flush({ items: redes });
    await paso();
  }

  async function abrirPrimera(mensajes: MensajeBandeja[] = [mensaje(5), mensaje(6)], cursor: string | null = null): Promise<void> {
    el().querySelector<HTMLButtonElement>('.cv-fila')!.click();
    f.detectChanges();
    (await pedido(hilo())).flush({ items: mensajes, next_cursor: cursor });
    await paso();
  }

  beforeEach(() => {
    consultar.mockClear();
    total.set(2);
    esperan.set([]);
    sessionStorage.clear();
    localStorage.removeItem(CLAVE_NUMERO);
    paseDePrueba = null;
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: PaseApi, useValue: { leer: vi.fn(async () => paseDePrueba) } },
        { provide: AtencionPendiente, useValue: { total, items: esperan, sinConexion: signal(false), listo: signal(true), consultar } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    f?.destroy();
    vi.unstubAllGlobals();
    // Cuánto hay pendiente en cada cuenta se pregunta aparte: solo lo miran los tests que hablan de eso.
    http.match(conteo).forEach((r) => !r.cancelled && r.flush({ items: [] }));
    // El puntaje del coach (spec 043) lo pide la ficha; estos tests no lo usan.
    http.match((r) => r.url.endsWith('/scorecard')).forEach((r) => r.flush({}, { status: 404, statusText: 'sin calificar' }));
    http.verify();
  });

  it('con un solo número, las de una red dicen de cuál son, se filtran por red, dicen de dónde vinieron y, con la ventana cerrada, no ofrecen escribir (spec 014)', async () => {
    const deInstagram = {
      ...conversacion({ conversation_id: ID(2), interlocutor: 'ig-77', contacto: null, state: 'TOMADA', responsable: 'CONSOLA', window_until: enHoras(-3) }),
      canal: 'instagram',
      red: 'INSTAGRAM',
      origen: { red: 'INSTAGRAM', usuario: 'renaser', publicacionExterna: 'm1', reglaId: 'r1' },
    } as ConversacionBandejaApi;
    await montar();
    (await pedido(lista)).flush({ items: [conversacion(), deInstagram], next_cursor: null });
    await paso();

    const filas = [...el().querySelectorAll('.cv-fila')];
    expect(filas.length).toBe(2);
    expect(filas[0].querySelector('.de')).toBeNull();
    expect(filas[1].querySelector('.de')?.textContent).toContain('Instagram');
    expect(filas[1].querySelector('.de')?.getAttribute('title')).toBe('Instagram @renaser');

    // Lo filtra el servidor (el CRM lo pasa al bot), no solo lo ya cargado.
    delMenu('Más filtros', 'Instagram');
    const soloIg = await pedido((r) => lista(r) && r.params.get('red') === 'INSTAGRAM');
    soloIg.flush({
      items: [
        {
          ...conversacion({ conversation_id: ID(2), interlocutor: 'instagram:77', contacto: null, state: 'TOMADA', responsable: 'CONSOLA', window_until: enHoras(-3) }),
          canal: 'instagram',
          red: 'INSTAGRAM',
          usuario: 'rosa_ig',
          cuenta_usuario: 'escuela_renaser',
        } as ConversacionBandejaApi,
      ],
      next_cursor: null,
    });
    await paso();
    expect(texto('button.aparte')).toContain('Instagram');
    expect(el().querySelectorAll('.cv-fila').length).toBe(1);
    // El título es la persona (@usuario en Instagram); la etiqueta, la cuenta nuestra.
    expect(el().querySelector('.cv-fila-titulo')!.textContent).toContain('@rosa_ig');
    expect(el().querySelector('.cv-fila .de')?.getAttribute('title')).toBe('Instagram @escuela_renaser');

    // La flecha vuelve a todos; con otra red vacía, dice de cuál no hay.
    pulsar(el().querySelector<HTMLButtonElement>('button.aparte')!);
    (await pedido((r) => lista(r) && !r.params.has('red'))).flush({ items: [conversacion(), deInstagram], next_cursor: null });
    await paso();
    delMenu('Más filtros', 'Facebook');
    (await pedido((r) => lista(r) && r.params.get('red') === 'FACEBOOK')).flush({ items: [], next_cursor: null });
    await paso();
    expect(texto('.desplaza .nota')).toBe('Todavía no hay chats de Facebook.');
    pulsar(el().querySelector<HTMLButtonElement>('button.aparte')!);
    (await pedido((r) => lista(r) && !r.params.has('red'))).flush({ items: [conversacion(), deInstagram], next_cursor: null });
    await paso();

    // abrir la de Instagram
    el().querySelectorAll<HTMLButtonElement>('.cv-fila')[1].click();
    f.detectChanges();
    (await pedido(hilo(ID(2)))).flush({ items: [mensaje(1)], next_cursor: null });
    await paso();
    pulsar(el().querySelector<HTMLButtonElement>('app-cabecera-chat .quien')!);
    (await pedido((r) => r.url === '/api/admin/redes/automatizaciones/reglas')).flush([
      { id: 'r1', activa: true, version: 1, revision: 1, alcance: 'PUBLICACION', disparador: 'PALABRA_EN_COMENTARIO', publicacionTitulo: 'Reel del 12/10', palabras: ['catálogo'], acciones: [] },
    ]);
    await paso();
    const vino = el().querySelector('.vino-de')!;
    expect(vino.textContent).toContain('Vino de un comentario');
    expect(vino.textContent).toContain('@renaser');
    expect(vino.textContent).toContain('Reel del 12/10');
    expect(vino.textContent).toContain('«catálogo»');
    expect(el().querySelector('app-responder .cerrada')?.textContent).toContain('Instagram no permite escribirle');
    expect(el().querySelector('app-responder textarea')).toBeNull();
  });

  it('con varias cuentas de una red se elige cuál, filtra en el servidor y el vacío dice el porqué', async () => {
    await montar({}, [], [
      { id: ID(51), red: 'FACEBOOK', usuario: 'escuela_renaser' },
      { id: ID(52), red: 'INSTAGRAM', usuario: 'escuela_renaser' },
      { id: ID(53), red: 'INSTAGRAM', usuario: 'kelin.merma' },
    ]);
    (await pedido(lista)).flush({ items: [conversacion()], next_cursor: null });
    await paso();
    pulsar(boton('Por responder'));
    await paso();
    (await pedido((r) => lista(r) && r.params.get('pending') === 'true')).flush({ items: [conversacion()], next_cursor: null });
    await paso();
    const opciones = abrirMenu('Más filtros').map((o) => o.textContent!.trim());
    // Con una sola cuenta de Facebook no hay que distinguirla.
    expect(opciones).toEqual(expect.arrayContaining(['Instagram', 'Instagram @escuela_renaser', 'Instagram @kelin.merma', 'Facebook']));
    expect(opciones).not.toContain('Facebook @escuela_renaser');

    pulsar([...document.querySelectorAll<HTMLElement>('[role="menuitem"]')].find((o) => o.textContent!.trim() === 'Instagram')!);
    (await pedido((r) => lista(r) && r.params.get('red') === 'INSTAGRAM' && r.params.get('pending') === 'true' && !r.params.has('cuenta'))).flush({ items: [], next_cursor: null });
    await paso();
    // Los dos filtros a la vez se dicen: uno que no se ve escondería chats.
    expect(texto('button.aparte')).toContain('Por responder · Instagram');
    expect(texto('.desplaza .nota')).toBe('No hay chats de Instagram en esta vista. Prueba con «Todos».');

    pulsar(el().querySelector<HTMLButtonElement>('button.aparte')!);
    (await pedido((r) => lista(r) && !r.params.has('red') && !r.params.has('pending'))).flush({ items: [conversacion()], next_cursor: null });
    await paso();
    delMenu('Más filtros', '@kelin.merma');
    (await pedido((r) => deCuenta(ID(53))(r) && r.params.get('red') === 'INSTAGRAM')).flush({ items: [], next_cursor: null });
    await paso();
    expect(texto('.desplaza .nota')).toBe('Todavía no hay chats de @kelin.merma.');
  });

  it('en las de redes muestra el nombre público o el @usuario, y en la importada sin mensajes en vivo no dice que responda el bot', async () => {
    await montar();
    const deRed = (n: number, extra: Partial<ConversacionBandejaApi>) =>
      ({
        ...conversacion({ conversation_id: ID(n), interlocutor: `messenger:${n}`, contacto: null, state: 'AUTOMATICA', pending: false, window_until: enHoras(23.7) }),
        canal: 'messenger',
        ...extra,
      }) as ConversacionBandejaApi;
    (await pedido(lista)).flush({
      items: [
        deRed(11, { nombre: 'Rosa Quispe', importada: true }),
        deRed(12, { canal: 'instagram', usuario: 'kelin.merma', importada: true }),
        deRed(13, { canal: 'instagram' }),
        deRed(14, { nombre: 'Luz Peña', importada: false }),
      ],
      next_cursor: null,
    });
    await paso();
    const nombres = [...el().querySelectorAll('.cv-fila-titulo')].map((x) => x.textContent!.trim());
    expect(nombres).toEqual(['Rosa Quispe', '@kelin.merma', 'Persona de Instagram', 'Luz Peña']); // sin nombre ni usuario: el genérico

    const filas = el().querySelectorAll<HTMLButtonElement>('.cv-fila');
    pulsar(filas[0]);
    (await pedido(hilo(ID(11)))).flush({ items: [mensaje(1)], next_cursor: null });
    await paso();
    expect(texto('app-turno-chat')).toContain('Aquí no responde el bot');
    pulsar(filas[3]);
    (await pedido(hilo(ID(14)))).flush({ items: [mensaje(1)], next_cursor: null });
    await paso();
    expect(texto('app-turno-chat')).toContain('Responde el bot'); // con mensajes en vivo sí la atiende el bot
  });

  it('abre en «Todos» y cada fila dice en dos renglones quién es, cuándo, lo último que se dijo y si te toca', async () => {
    await montar();
    const req = await pedido(lista);
    expect(req.request.params.has('pending')).toBe(false);
    expect(req.request.params.get('archivadas')).toBe('false');
    expect(req.request.params.get('limit')).toBe('30');
    req.flush({
      items: [
        conversacion({ no_leidos: 2, fijada: true, ultimo_mensaje: mensaje(9, { content: { type: 'text', body: '¿Me ayudan?' } }) }),
        conversacion({ conversation_id: ID(2), interlocutor: '51999888776', state: 'TOMADA', pending: false, responsable: 'OTRA_PERSONA', contacto: null }),
        conversacion({
          conversation_id: ID(3), state: 'AUTOMATICA', pending: false, contacto: { id: 'k3', nombre: 'Luis' },
          ultimo_mensaje: mensaje(9, { direction: 'SALIENTE', source: 'RESPUESTA', content: { type: 'text', body: 'Empieza a las 9' } }),
        }),
        conversacion({
          conversation_id: ID(4), state: 'TOMADA', responsable: 'CONSOLA', pending: false,
          ultimo_mensaje: mensaje(9, { direction: 'SALIENTE', source: 'MANUAL', execution: 'ACEPTADO', delivery: 'read', content: { type: 'text', body: 'Va' } }),
        }),
      ],
      next_cursor: null,
    });
    await paso();

    expect(texto('h1')).toBe('Chats');
    const filas = [...el().querySelectorAll('.cv-fila')];
    const textos = filas.map((x) => x.textContent!.replace(/\s+/g, ' '));
    expect(filas.slice(0, 2).map((x) => x.querySelector('.cv-fila-titulo')?.textContent?.trim())).toEqual(['Rosa Quispe', '+51 999 888 776']);
    for (const x of filas) expect(x.querySelectorAll('.linea')).toHaveLength(2);
    expect(textos[0]).toContain('¿Me ayudan?');
    expect(textos[0]).toContain('Por responder');
    expect(textos[0]).toContain('Fijado');
    expect(filas[0].querySelector('.globo')?.textContent).toContain('2');
    expect(textos[1]).toContain('Responde otra persona');
    expect(textos[2]).toContain('Bot: Empieza a las 9');
    expect(textos[3]).toContain('Leído: Va');
    // Lo normal no lleva etiqueta: «Por responder» solo está donde le toca a ella.
    expect(el().querySelectorAll('.cv-fila .por-responder')).toHaveLength(1);
    // El filtro lleva el mismo contador que el menú.
    expect(boton('Por responder').textContent).toContain('2');
  });

  it('cada vista pide lo suyo y «Postulantes», en «Más», viaja también en «Cargar más»', async () => {
    await montar();
    (await pedido(lista)).flush({ items: [], next_cursor: null });
    await paso();
    expect(el().querySelector('.nota')?.textContent).toContain('Todavía no hay chats');

    pulsar(boton('No leídos'));
    await paso();
    const sinLeer = await pedido(lista);
    expect(sinLeer.request.params.get('noLeidas')).toBe('true');
    sinLeer.flush({ items: [], next_cursor: null });

    delMenu('Más filtros', 'Postulantes');
    await paso();
    const postulantes = await pedido(lista);
    expect(postulantes.request.params.get('postulantes')).toBe('solo');
    postulantes.flush({ items: [conversacion({ state: 'AUTOMATICA', pending: false })], next_cursor: 'cursor-2' });
    await paso();
    expect(texto('button.aparte')).toContain('Postulantes');

    pulsar(el().querySelector<HTMLButtonElement>('.cargar-mas')!);
    const mas = await pedido(lista);
    expect(mas.request.params.get('postulantes')).toBe('solo');
    expect(mas.request.params.get('cursor')).toBe('cursor-2');
    mas.flush({ items: [conversacion({ conversation_id: ID(3), state: 'AUTOMATICA', pending: false })], next_cursor: null });
    await paso();
    expect(el().querySelectorAll('.cv-fila')).toHaveLength(2);
    expect(el().querySelector('.cargar-mas')).toBeNull();
  });

  it('buscar espera a que se termine de escribir, busca en todos los chats y enseña dónde aparece', async () => {
    await montar();
    (await pedido(lista)).flush({ items: [], next_cursor: null });
    const campo = el().querySelector<HTMLInputElement>('input[type="search"]')!;
    for (const q of ['vou', 'voucher']) {
      campo.value = q;
      campo.dispatchEvent(new Event('input'));
    }
    await paso();
    http.expectNone(lista);
    await new Promise((r) => setTimeout(r, ESPERA_BUSQUEDA_MS + 20));
    await paso();
    const req = await pedido(lista);
    expect(req.request.params.get('search')).toBe('voucher');
    expect(req.request.params.get('postulantes')).toBe('todos');
    expect(req.request.params.has('archivadas')).toBe(false);
    req.flush({ items: [conversacion({ archivada: true, coincidencia: '…te mandé el voucher ayer' })], next_cursor: null });
    await paso();
    const fila = el().querySelector('.cv-fila')!;
    expect(fila.textContent).toContain('te mandé el voucher ayer');
    expect(fila.textContent).toContain('Archivado');
  });

  it('«Archivados» sale arriba de la lista solo si hay, abre los archivados y la flecha vuelve', async () => {
    await montar();
    (await pedido(lista)).flush({ items: [conversacion()], next_cursor: null, archivadas_total: 4 });
    await paso();
    pulsar(el().querySelector<HTMLButtonElement>('button.archivados')!);
    await paso();
    const req = await pedido(lista);
    expect(req.request.params.get('archivadas')).toBe('true');
    req.flush({ items: [], next_cursor: null, archivadas_total: 4 });
    await paso();
    expect(el().querySelector('.nota')?.textContent).toContain('No hay chats archivados');
    expect(texto('button.aparte')).toContain('Archivados');
    pulsar(el().querySelector<HTMLButtonElement>('button.aparte')!);
    await paso();
    (await pedido((r) => lista(r) && r.params.get('archivadas') === 'false')).flush({ items: [], next_cursor: null, archivadas_total: 0 });
    await paso();
    expect(el().querySelector('button.archivados')).toBeNull();
  });

  it('abrir un chat marca dónde empieza lo no leído y lo da por leído hasta lo que se vio', async () => {
    await montar();
    (await pedido(lista)).flush({ items: [conversacion({ no_leidos: 2 })], next_cursor: null });
    await paso();
    await abrirPrimera([mensaje(4), mensaje(5), mensaje(6)]);
    const req = await pedido(marcas());
    expect(req.request.body).toEqual({ leida: true, hasta: 6 });
    expect(el().querySelector('.cv-fila .globo')).toBeNull();
    const renglones = [...el().querySelectorAll('.cv-mensajes > li')].map((x) => x.textContent!.replace(/\s+/g, ' ').trim());
    const i = renglones.indexOf('2 mensajes no leídos');
    expect(renglones[i + 1]).toContain('mensaje 5');
    req.flush({ conversation_id: ID(1), no_leidos: 0, marcada_no_leida: false, archivada: false, fijada: false });
    (await pedido(lista)).flush({ items: [conversacion({ no_leidos: 0 })], next_cursor: null });
    await paso();
    http.expectNone(marcas());
  });

  it('fijar y archivar salen del menú de la fila, se ven al instante y, si fallan, se deshacen', async () => {
    await montar();
    (await pedido(lista)).flush({ items: [conversacion()], next_cursor: null });
    await paso();
    delMenu('Opciones de Rosa Quispe', 'Fijar arriba');
    expect(el().querySelector('.cv-fila')?.textContent).toContain('Fijado');
    const req = await pedido(marcas());
    expect(req.request.method).toBe('PATCH');
    expect(req.request.body).toEqual({ fijada: true });
    req.flush({}, { status: 503, statusText: 'x' });
    await paso();
    expect(el().querySelector('.cv-fila')?.textContent).not.toContain('Fijado');
    expect(el().querySelector('.nota.mala')?.textContent).toContain('El bot no responde');

    delMenu('Opciones de Rosa Quispe', 'Archivar');
    const archivar = await pedido(marcas());
    expect(archivar.request.body).toEqual({ archivada: true });
    archivar.flush({});
    (await pedido(lista)).flush({ items: [], next_cursor: null, archivadas_total: 1 });
    await paso();
    expect(el().querySelectorAll('.cv-fila')).toHaveLength(0);
  });

  it('marcar como no leído el chat abierto lo cierra: si no, se volvería a leer solo', async () => {
    await montar();
    (await pedido(lista)).flush({ items: [conversacion()], next_cursor: null });
    await paso();
    await abrirPrimera();
    delMenu('Opciones del chat', 'Marcar como no leído');
    const req = await pedido(marcas());
    expect(req.request.body).toEqual({ leida: false });
    expect(el().querySelector('app-cabecera-chat')).toBeNull();
    expect(el().querySelector('.cv-fila .globo')?.textContent).toContain('Marcado como no leído');
    req.flush({});
    (await pedido(lista)).flush({ items: [conversacion({ marcada_no_leida: true })], next_cursor: null });
    await paso();
  });

  it('lo importado de Meta se marca «importado», dice que escribió la cuenta y no muestra estado de envío', async () => {
    await montar();
    (await pedido(lista)).flush({ items: [conversacion()], next_cursor: null });
    await paso();
    await abrirPrimera([
      mensaje(1, { content: { type: 'text', body: 'Hola, ¿tienen el catálogo?', importado: true, de: 'PERSONA' } }),
      mensaje(2, { direction: 'SALIENTE', source: 'WHATSAPP', content: { type: 'text', body: 'Claro, te lo enviamos', importado: true, de: 'CUENTA' } }),
      mensaje(3, { content: { type: 'text', text: { body: 'Gracias, ahora en vivo' } } }),
    ], 'antes');

    const burbujas = [...el().querySelectorAll('.cv-mensajes .cv-burbuja')];
    expect(burbujas.map((b) => b.querySelector('.autor, .sr-only')?.textContent?.trim())).toEqual(['La persona:', 'La cuenta', 'La persona:']);
    expect(burbujas.map((b) => !!b.querySelector('.importado'))).toEqual([true, true, false]);
    expect(burbujas[1].querySelector('.importado')?.textContent).toBe('importado');
    expect(burbujas[1].querySelector('.entrega')).toBeNull();
    expect(burbujas[0].querySelector('.cv-texto')?.textContent).toBe('Hola, ¿tienen el catálogo?');
  });

  it('un archivo entrante se ve en el hilo con la URL del CRM, su leyenda debajo; el saliente no pinta archivo (spec 048)', async () => {
    await montar();
    (await pedido(lista)).flush({ items: [conversacion()], next_cursor: null });
    await paso();
    await abrirPrimera([
      mensaje(1, { content: { type: 'image', image: { id: 'x', caption: 'Mi voucher' } } }),
      mensaje(2, { direction: 'SALIENTE', source: 'MANUAL', content: { type: 'image', image: { id: 'y' } } }),
    ]);
    const burbujas = [...el().querySelectorAll('.cv-mensajes .cv-burbuja')];
    expect(burbujas[0].querySelector('img.miniatura')?.getAttribute('src')).toBe(`/api/bandeja/conversaciones/${ID(1)}/mensajes/${ID(101)}/medio`);
    expect(burbujas[0].querySelector('.cv-texto')?.textContent).toContain('Mi voucher');
    expect(burbujas[1].querySelector('img')).toBeNull();
  });

  it('al abrir una conversación enseña quién escribió, el estado de cada envío y los enlaces a la ficha', async () => {
    await montar();
    (await pedido(lista)).flush({ items: [conversacion()], next_cursor: null });
    await paso();
    await abrirPrimera([
      mensaje(5, { content: { type: 'text', text: { body: 'Quiero hablar con alguien' } } }),
      mensaje(6, { direction: 'SALIENTE', source: 'RESPUESTA', content: { type: 'text', body: 'Te paso con el equipo' }, execution: 'ACEPTADO', delivery: 'read' }),
      mensaje(7, { direction: 'SALIENTE', source: 'MANUAL', content: { type: 'text', body: 'Hola Rosa' }, execution: 'INCIERTO' }),
    ], 'antes');

    const burbujas = [...el().querySelectorAll('.cv-mensajes .cv-burbuja')];
    expect(burbujas.map((b) => b.querySelector('.autor, .sr-only')?.textContent?.trim())).toEqual(['La persona:', 'Bot', 'El equipo:']);
    expect(burbujas[0].querySelector('.entrega')).toBeNull();
    expect(burbujas[1].querySelector('.entrega')?.textContent?.replace(/\s+/g, ' ').trim()).toBe('Leído');
    expect(burbujas[2].querySelector('.entrega')?.textContent).toContain('Sin confirmar');
    expect(el().querySelector('.cv-fila.activa')).not.toBeNull();
    // Cada vez que cambia quien habla, su burbuja lleva la cola.
    expect(burbujas.map((b) => b.classList.contains('primera'))).toEqual([true, true, true]);

    pulsar(el().querySelector<HTMLButtonElement>('app-cabecera-chat .quien')!);
    const enlaces = [...el().querySelectorAll<HTMLAnchorElement>('app-ficha-chat a')];
    expect(enlaces.map((a) => a.textContent?.trim())).toEqual(['Ver en Contactos', 'Programar seguimiento']);
    expect(enlaces[0].getAttribute('href')).toBe('/contactos/k1');
    expect(enlaces[1].getAttribute('href')).toBe(`/contactos/k1?seguimiento=nuevo&conversacion=${ID(1)}`);
    expect(texto('app-ficha-chat dl')).toContain('Te toca responder');
    // Escape la cierra.
    el().querySelector('app-ficha-chat')!.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    f.detectChanges();
    expect(el().querySelector('app-ficha-chat')).toBeNull();

    // «Ver mensajes anteriores» pide la página de antes y la pone arriba.
    el().querySelector<HTMLButtonElement>('.anteriores button')!.click();
    f.detectChanges();
    const anteriores = await pedido(hilo());
    expect(anteriores.request.params.get('cursor')).toBe('antes');
    anteriores.flush({ items: [mensaje(3), mensaje(4)], next_cursor: null });
    await paso();
    expect([...el().querySelectorAll('.cv-mensajes .cv-texto')].map((p) => p.textContent)).toEqual([
      'mensaje 3', 'mensaje 4', 'Quiero hablar con alguien', 'Te paso con el equipo', 'Hola Rosa',
    ]);
    expect(el().querySelector('.anteriores')).toBeNull();
  });

  it('avisa si la tiene otra persona, sin hablar de la ventana', async () => {
    await montar();
    (await pedido(lista)).flush({
      items: [conversacion({ state: 'TOMADA', pending: false, responsable: 'OTRA_PERSONA', window_until: minutosAtras(60), contacto: null })],
      next_cursor: null,
    });
    await paso();
    await abrirPrimera();
    expect(el().querySelector('app-responder .cerrada')?.textContent).toContain('Lo tiene otra persona');
    expect(el().querySelector('app-responder')?.textContent).not.toContain('plantilla');
    expect(el().querySelector('app-responder textarea')).toBeNull();
    expect(texto('app-turno-chat')).toBe(''); // no se dice dos veces
    pulsar(el().querySelector<HTMLButtonElement>('app-cabecera-chat .quien')!);
    expect(el().querySelector('app-ficha-chat')?.textContent).toContain('No está en Contactos');
  });

  it('con ?id= abre esa conversación aunque no esté en la lista: la busca en el bot', async () => {
    await montar({ id: ID(9) });
    (await pedido((r) => lista(r) && r.params.get('limit') === '30')).flush({ items: [], next_cursor: null });
    (await pedido((r) => lista(r) && r.params.get('limit') === '100' && r.params.get('pending') === 'true')).flush({ items: [] });
    (await pedido((r) => lista(r) && r.params.get('state') === 'TOMADA')).flush({
      items: [conversacion({ conversation_id: ID(9), state: 'TOMADA', pending: false, responsable: 'CONSOLA' })],
    });
    (await pedido(hilo(ID(9)))).flush({ items: [mensaje(1)], next_cursor: null });
    await paso();
    expect(el().querySelector('.cv-hilo-titulo')?.textContent).toContain('Rosa Quispe');
  });

  it('si el bot no responde lo dice en llano, sin cerrar nada', async () => {
    await montar();
    (await pedido(lista)).flush({ code: 'bandeja_no_disponible', message: 'timeout 3000ms' }, { status: 503, statusText: 'No disponible' });
    await paso();
    const aviso = el().querySelector('.nota.mala')!.textContent!;
    expect(aviso).toContain('El bot no responde');
    expect(aviso).not.toContain('timeout');
  });

  it('los mensajes nuevos no mueven el hilo mientras se escribe: aparece «1 mensaje nuevo»', async () => {
    await montar();
    (await pedido(lista)).flush({ items: [conversacion()], next_cursor: null });
    await paso();
    await abrirPrimera();
    f.debugElement.injector.get(ConversacionAbierta).escribir('Hola, ya te');

    // Alguien está leyendo más arriba.
    const caja = el().querySelector<HTMLElement>('.hilo')!;
    Object.defineProperties(caja, { scrollHeight: { value: 2000 }, clientHeight: { value: 500 } });
    caja.scrollTop = 1500;
    caja.dispatchEvent(new Event('scroll'));
    caja.scrollTop = 800;
    caja.dispatchEvent(new Event('scroll'));
    const sondeo = (f.componentInstance as unknown as { sondear(): Promise<void> }).sondear();
    (await pedido(lista)).flush({ items: [conversacion({ revision: 4, no_leidos: 1 })], next_cursor: null });
    (await pedido(hilo())).flush({ items: [mensaje(5), mensaje(6), mensaje(7)], next_cursor: null });
    await sondeo;
    await paso();

    const nuevos = el().querySelector<HTMLButtonElement>('button.nuevos')!;
    expect(nuevos.textContent).toContain('1 mensaje nuevo');
    // Todavía no lo vio: no queda leído para el equipo hasta que baja.
    http.expectNone(marcas());
    nuevos.click();
    f.detectChanges();
    const leido = await pedido(marcas());
    expect(leido.request.body).toEqual({ leida: true, hasta: 7 });
    leido.flush({});
    await paso();
    http.match(lista).forEach((r) => r.flush({ items: [conversacion({ revision: 4 })], next_cursor: null }));
    expect(el().querySelector('button.nuevos')).toBeNull();
  });

  describe('un WhatsApp por número', () => {
    const NUMEROS = [
      { id: 'r1', nombre: 'Renaser', numeroVisible: '51900000001', principal: true, estado: 'ACTIVO' },
      { id: 'k1', nombre: 'Kelin Merma', numeroVisible: '51969485100', principal: false, estado: 'ACTIVO' },
    ];
    const INSTAGRAM = { id: 'ig1', red: 'INSTAGRAM', usuario: 'renaser.pe' };
    const deRenaser = (extra: Partial<ConversacionBandejaApi> = {}) => conversacion({ cuentaId: 'r1', numeroVisible: '51900000001', ...extra });
    const deKelin = (extra: Partial<ConversacionBandejaApi> = {}) =>
      conversacion({ conversation_id: ID(2), interlocutor: '51911222333', cuentaId: 'k1', numeroVisible: '51969485100', contacto: { id: 'k2', nombre: 'Luis' }, ...extra });
    const cuentas = () => [...el().querySelectorAll<HTMLButtonElement>('app-cuentas-chat .cuenta')];
    const cuenta = (nombre: string) => cuentas().find((b) => b.textContent!.includes(nombre))!;
    const elegida = () => el().querySelector('app-cuentas-chat [aria-current="true"]')?.textContent?.replace(/\s+/g, ' ').trim() ?? null;
    /** Buscar a la misma persona en los demás WhatsApp: se pide al abrir un chat. */
    const mismaPersona = (r: HttpRequest<unknown>) => lista(r) && r.params.has('search');
    const enCelular = (si: boolean) => vi.stubGlobal('matchMedia', (consulta: string) => ({
      matches: si && /max-width|pointer: coarse/.test(consulta), addEventListener: () => undefined, removeEventListener: () => undefined,
    }));

    it('con uno solo se entra directo a sus chats: sin paso previo, sin columna y sin decir de cuál son', async () => {
      await montar({}, [NUMEROS[0]]);
      (await pedido(lista)).flush({ items: [deRenaser()], next_cursor: null });
      await paso();
      expect(el().querySelector('app-cuentas-chat')).toBeNull();
      expect(texto('h1')).toBe('Chats');
      expect(el().querySelector('.barra')!.hasAttribute('data-cuenta')).toBe(false);
      expect(texto('.cv-fila')).not.toContain('Renaser');
      expect(texto('.cv-fila')).not.toContain('900 000 001');
      await abrirPrimera();
      expect(texto('app-cabecera-chat')).not.toContain('Renaser');
      http.expectNone(mismaPersona);
      // Sin la columna, la salida al resto del CRM está en la cabecera.
      expect(el().querySelector('.barra [aria-label="Menú del CRM"]')).not.toBeNull();
    });

    it('con varios se abre uno y todo es de ese: su nombre, su número y su color arriba, y ninguna etiqueta en los chats', async () => {
      await montar({}, NUMEROS);
      const suya = await pedido(lista);
      // La primera vez, el principal.
      expect(suya.request.params.get('cuenta')).toBe('r1');
      suya.flush({
        items: [deRenaser()], next_cursor: null,
        no_leidas_por_cuenta: [{ cuentaId: 'k1', no_leidas: 3, esperan: 1 }, { cuentaId: 'r1', no_leidas: 0, esperan: 2 }],
      });
      await paso();

      const textos = cuentas().map((b) => b.textContent!.replace(/\s+/g, ' ').trim());
      expect(textos).toHaveLength(3);
      expect(textos[0]).toContain('Renaser');
      expect(textos[0]).toContain('+51 900 000 001');
      expect(textos[0]).toContain('2 por responder');
      expect(textos[1]).toContain('Kelin Merma');
      expect(textos[1]).toContain('+51 969 485 100');
      expect(textos[1]).toContain('1 por responder');
      expect(textos[1]).toContain('3');
      // «Todos juntos» es una opción más, la última.
      expect(textos[2]).toContain('Todos juntos');
      expect(elegida()).toContain('Renaser');
      expect(texto('.barra .titulo')).toBe('Renaser+51 900 000 001');
      expect(el().querySelector('.barra')!.getAttribute('data-cuenta')).toBe('1');
      expect(el().querySelector('.cv-fila .de')).toBeNull();
      expect(boton('Por responder').textContent).toContain('2');

      await abrirPrimera();
      (await pedido(mismaPersona)).flush({ items: [] });
      expect(texto('app-cabecera-chat')).not.toContain('Renaser');
      expect(texto('app-responder')).not.toContain('Renaser');
      // En la ficha sí se puede consultar.
      pulsar(el().querySelector<HTMLButtonElement>('app-cabecera-chat .quien')!);
      expect(texto('app-ficha-chat dl')).toContain('Te escribe aRenaser+51 900 000 001');
    });

    it('cambiar de WhatsApp es un clic: sus chats, desde el principio, y se recuerda para la próxima vez', async () => {
      await montar({ vista: 'no-leidos', numero: 'r1' }, NUMEROS);
      const antes = await pedido(deCuenta('r1'));
      expect(antes.request.params.get('noLeidas')).toBe('true');
      antes.flush({ items: [deRenaser()], next_cursor: null });
      await paso();
      pulsar(cuenta('Kelin Merma'));
      expect(el().querySelectorAll('.cv-fila')).toHaveLength(0); // lo del otro no se queda a la vista ni un momento
      const ahora = await pedido(deCuenta('k1'));
      expect(ahora.request.params.has('red')).toBe(false);
      expect(ahora.request.params.has('noLeidas')).toBe(false);
      ahora.flush({ items: [deKelin()], next_cursor: null, no_leidas_por_cuenta: [{ cuentaId: 'k1', no_leidas: 3, esperan: 1 }] });
      await paso();
      expect(texto('h1')).toBe('Kelin Merma');
      expect(boton('Todos', el().querySelector('.chips')!).getAttribute('aria-pressed')).toBe('true');
      expect(boton('Por responder').textContent).toContain('1');
      expect(localStorage.getItem(CLAVE_NUMERO)).toBe('k1');
      f.destroy();

      await montar({}, NUMEROS);
      (await pedido(deCuenta('k1'))).flush({ items: [], next_cursor: null });
      await paso();
      expect(elegida()).toContain('Kelin Merma');
    });

    it('«Todos juntos» los mezcla y ahí, y solo ahí, cada chat dice de qué WhatsApp es', async () => {
      await montar({}, NUMEROS);
      (await pedido(deCuenta('r1'))).flush({ items: [], next_cursor: null });
      await paso();
      pulsar(cuenta('Todos juntos'));
      const juntos = await pedido(lista);
      expect(juntos.request.params.has('cuenta')).toBe(false);
      juntos.flush({ items: [deKelin(), deRenaser()], next_cursor: null });
      await paso();
      expect(texto('h1')).toBe('Todos juntos');
      const etiquetas = [...el().querySelectorAll('.cv-fila .de')];
      expect(etiquetas.map((x) => x.textContent!.trim())).toEqual(['Te escribe a Kelin Merma', 'Te escribe a Renaser']);
      expect(etiquetas.map((x) => x.getAttribute('data-cuenta'))).toEqual(['2', '1']);
      el().querySelectorAll<HTMLButtonElement>('.cv-fila')[0].click();
      f.detectChanges();
      (await pedido(hilo(ID(2)))).flush({ items: [mensaje(1)], next_cursor: null });
      (await pedido(mismaPersona)).flush({ items: [] });
      await paso();
      expect(texto('app-cabecera-chat .donde')).toContain('Kelin Merma');
      // Abrir un chat no saca de «Todos juntos».
      expect(elegida()).toContain('Todos juntos');
      http.expectNone(deCuenta('k1'));
    });

    it('Instagram y Facebook son una cuenta más de la columna, y lo que espera ahí se sigue viendo desde un WhatsApp', async () => {
      await montar({}, NUMEROS, [INSTAGRAM]);
      (await pedido(deCuenta('r1'))).flush({ items: [], next_cursor: null, no_leidas_por_cuenta: [{ cuentaId: 'r1', no_leidas: 1, esperan: 0 }] });
      // El bot solo cuenta las cuentas del canal que se le pidió: por las demás se pregunta aparte.
      (await pedido(conteo)).flush({ items: [], no_leidas_por_cuenta: [{ cuentaId: 'r1', no_leidas: 1, esperan: 0 }, { cuentaId: 'ig1', no_leidas: 2, esperan: 1 }] });
      await paso();
      expect(cuentas().map((b) => b.querySelector('.nombre')?.textContent?.trim())).toEqual(['Renaser', 'Kelin Merma', 'Instagram', 'Todos juntos']);
      expect(cuenta('Instagram').textContent).toContain('@renaser.pe');
      expect(cuenta('Instagram').textContent).toContain('1 por responder');
      pulsar(cuenta('Instagram'));
      const ig = await pedido((r) => lista(r) && r.params.get('red') === 'INSTAGRAM');
      expect(ig.request.params.get('cuenta')).toBe('ig1');
      ig.flush({ items: [], next_cursor: null });
      await paso();
      expect(texto('h1')).toBe('Instagram');
      expect(localStorage.getItem(CLAVE_NUMERO)).toBe('instagram:ig1');
      http.match(conteo).forEach((r) => r.flush({ items: [] }));
    });

    it('un enlace a un chat abre su WhatsApp; el que dice qué ver (la campana, Inicio) los enseña todos', async () => {
      localStorage.setItem(CLAVE_NUMERO, 'r1');
      esperan.set([deKelin()]);
      await montar({ pestana: 'bandeja', id: ID(2) }, NUMEROS);
      (await pedido(hilo(ID(2)))).flush({ items: [mensaje(1)], next_cursor: null });
      (await pedido(mismaPersona)).flush({ items: [] });
      (await pedido(deCuenta('k1'))).flush({ items: [deKelin()], next_cursor: null });
      await paso();
      expect(texto('h1')).toBe('Kelin Merma');
      expect(texto('.cv-hilo-titulo')).toBe('Luis');
      http.expectNone(deCuenta('r1'));
      f.destroy();

      await montar({ vista: 'esperan' }, NUMEROS);
      const todos = await pedido(lista);
      expect(todos.request.params.get('pending')).toBe('true');
      expect(todos.request.params.has('cuenta')).toBe(false);
      todos.flush({ items: [], next_cursor: null });
      await paso();
      expect(elegida()).toContain('Todos juntos');
    });

    it('si alguien empieza a esperar en otro WhatsApp se avisa una vez, y «Ver» abre su chat en el suyo', async () => {
      total.set(1);
      esperan.set([deRenaser()]);
      await montar({ numero: 'r1' }, NUMEROS);
      (await pedido(deCuenta('r1'))).flush({ items: [deRenaser()], next_cursor: null });
      await paso();
      const aviso = () => el().querySelector('app-aviso-cuenta')!;
      // Los que ya esperaban al entrar están en la columna: no suenan. Tampoco uno nuevo del que se está viendo.
      esperan.set([deRenaser({ conversation_id: ID(7) }), deRenaser()]);
      total.set(2);
      await paso();
      expect(aviso().classList).not.toContain('visible');

      esperan.set([deKelin(), deRenaser({ conversation_id: ID(7) }), deRenaser()]);
      total.set(3);
      await paso();
      expect(aviso().classList).toContain('visible');
      expect(aviso().textContent!.replace(/\s+/g, ' ')).toContain('Luis te espera en Kelin Merma');

      pulsar(boton('Ver', aviso()));
      (await pedido(hilo(ID(2)))).flush({ items: [mensaje(1)], next_cursor: null });
      (await pedido(mismaPersona)).flush({ items: [] });
      (await pedido(deCuenta('k1'))).flush({ items: [deKelin()], next_cursor: null });
      await paso();
      expect(aviso().classList).not.toContain('visible');
      expect(texto('h1')).toBe('Kelin Merma');
      expect(texto('.cv-hilo-titulo')).toBe('Luis');
    });

    it('sin ningún chat abierto, al lado se ve a quién hay que responder, sea del WhatsApp que sea', async () => {
      total.set(2);
      esperan.set([deRenaser({ last_activity: minutosAtras(5.5) }), deKelin({ last_activity: minutosAtras(20.5) })]);
      await montar({}, NUMEROS);
      (await pedido(deCuenta('r1'))).flush({ items: [], next_cursor: null });
      await paso();
      expect(texto('app-sin-chat h2')).toBe('Te toca responder a 2 personas');
      const personas = [...el().querySelectorAll<HTMLButtonElement>('app-sin-chat li button')];
      // Primero, quien más espera.
      expect(personas.map((p) => p.querySelector('.datos')!.textContent!.replace(/\s+/g, ' ').trim())).toEqual([
        'LuisKelin Merma espera hace 20 min', 'Rosa QuispeRenaser espera hace 5 min',
      ]);
      pulsar(personas[0]);
      (await pedido(hilo(ID(2)))).flush({ items: [mensaje(1)], next_cursor: null });
      (await pedido(mismaPersona)).flush({ items: [] });
      (await pedido(deCuenta('k1'))).flush({ items: [deKelin()], next_cursor: null });
      await paso();
      expect(texto('h1')).toBe('Kelin Merma');
    });

    it('recupera el teléfono principal al entrar en otro, sin reemplazar sus chats', async () => {
      await montar({ numero: 'k1' }, [{ ...NUMEROS[0], numeroVisible: null }, NUMEROS[1]]);
      (await pedido(deCuenta('k1'))).flush({ items: [conversacion({ cuentaId: 'k1' })] });
      await paso();
      (await pedido((r) => r.url === '/api/bandeja/conversaciones' && r.params.get('cuenta') === 'r1' && r.params.get('limit') === '1'))
        .flush({ items: [conversacion({ cuentaId: 'r1', numeroVisible: '51900000001' })] });
      await paso();
      expect(cuenta('Renaser').textContent).toContain('+51 900 000 001');
      expect(elegida()).toContain('Kelin Merma');
      expect(el().querySelectorAll('.cv-fila')).toHaveLength(1);
    });

    it('la ficha lleva al otro chat del mismo teléfono sin mezclar mensajes ni borradores, y se pasa a su WhatsApp', async () => {
      const primero = conversacion({ cuentaId: 'r1' });
      const segundo = conversacion({ conversation_id: ID(2), cuentaId: 'k1' });
      await montar({ numero: 'r1' }, NUMEROS);
      (await pedido(lista)).flush({ items: [primero] });
      await paso();
      await abrirPrimera();
      const busqueda = await pedido((r) => lista(r) && r.params.get('search') === primero.interlocutor);
      expect(busqueda.request.params.has('cuenta')).toBe(false);
      busqueda.flush({ items: [
        primero, { ...segundo, conversation_id: ID(3), interlocutor: '51900000777' },
        { ...segundo, conversation_id: ID(4), canal: 'instagram' }, segundo,
      ] });
      await paso();
      const abierta = f.debugElement.injector.get(ConversacionAbierta);
      abierta.escribir('Solo para Renaser');
      pulsar(el().querySelector<HTMLButtonElement>('app-cabecera-chat .quien')!);
      const otros = el().querySelectorAll<HTMLButtonElement>('app-ficha-chat .otro');
      expect([...otros].map((b) => b.textContent!.trim())).toEqual(['Kelin Merma']);
      pulsar(otros[0]);
      expect(abierta.borrador()).toBe('');
      expect(abierta.mensajes()).toEqual([]);
      (await pedido(hilo(ID(2)))).flush({ items: [mensaje(20)] });
      (await pedido(deCuenta('k1'))).flush({ items: [segundo] });
      await paso();
      expect(texto('h1')).toBe('Kelin Merma');
      expect(texto('app-ficha-chat dl')).toContain('Te escribe aKelin Merma');
      expect(el().querySelector('.cv-mensajes')?.textContent).toContain('mensaje 20');
      expect(abierta.borradores()[ID(1)]).toBe('Solo para Renaser');
      // Con un mensaje saliendo no se cambia de WhatsApp: se dice por qué.
      abierta.envioEnCurso.set(true);
      pulsar(cuenta('Renaser'));
      expect(abierta.conversacion()?.conversation_id).toBe(ID(2));
      expect(texto('.chat .aviso')).toContain('Espera a que termine el envío');
      expect(localStorage.getItem(CLAVE_NUMERO)).toBe('k1');
      abierta.envioEnCurso.set(false);
      pulsar(cuenta('Renaser'));
      expect(abierta.conversacion()).toBeNull();
      (await pedido(deCuenta('r1'))).flush({ items: [primero] });
      await paso();
      expect(texto('.cv-fila')).toContain('Borrador: Solo para Renaser');
    });

    it('lo que se contesta desde el celular se marca en su burbuja, y la franja dice hasta cuándo espera el bot', async () => {
      await montar({ numero: 'k1' }, NUMEROS);
      (await pedido(deCuenta('k1'))).flush({
        items: [deKelin({ conversation_id: ID(1), state: 'AUTOMATICA', pending: false, celular_hasta: enHoras(11) })],
        next_cursor: null,
      });
      await paso();
      await abrirPrimera([
        mensaje(5),
        mensaje(6, { direction: 'SALIENTE', source: 'VIVO', content: { type: 'text', text: { body: 'Hola, soy Kelin' }, eco: true } }),
        mensaje(7, { direction: 'SALIENTE', source: 'BOT', content: { type: 'text', body: 'Respuesta del bot' } }),
      ]);
      (await pedido(mismaPersona)).flush({ items: [] });
      const burbujas = [...el().querySelectorAll('.cv-mensajes .cv-burbuja')];
      expect(burbujas[1].querySelector('.autor')?.textContent?.trim()).toBe('Desde el celular');
      expect(burbujas[1].textContent).toContain('Hola, soy Kelin');
      expect(burbujas[0].textContent).not.toContain('Desde el celular');
      expect(burbujas[2].textContent).not.toContain('Desde el celular');
      expect(texto('app-turno-chat')).toMatch(/Responden desde el celular ?El bot espera hasta las \d\d:\d\d/);
      expect(boton('Que siga el bot')).toBeTruthy();
    });

    it('buscar dentro de uno lo dice y ofrece buscar en todos, sin cambiar cuál se recuerda', async () => {
      localStorage.setItem(CLAVE_NUMERO, 'k1');
      await montar({ numero: 'k1', q: 'diego' }, NUMEROS);
      (await pedido(deCuenta('k1'))).flush({ items: [], next_cursor: null });
      await paso();
      expect(el().querySelector('input[type="search"]')!.getAttribute('placeholder')).toBe('Buscar en Kelin Merma');
      expect(texto('.desplaza .nota')).toBe('Ningún chat de Kelin Merma dice eso.');
      pulsar(boton('Buscar «diego» en todos'));
      const enTodos = await pedido((r) => lista(r) && !r.params.has('cuenta'));
      expect(enTodos.request.params.get('search')).toBe('diego');
      enTodos.flush({ items: [deRenaser()], next_cursor: null });
      await paso();
      expect(el().querySelectorAll('.cv-fila').length).toBe(1);
      expect(localStorage.getItem(CLAVE_NUMERO)).toBe('k1');
    });

    it('si el de la última vez ya no está, abre el principal', async () => {
      localStorage.setItem(CLAVE_NUMERO, 'borrado');
      f = TestBed.createComponent(BandejaConversaciones);
      f.componentRef.setInput('consulta', convertToParamMap({}));
      f.detectChanges();
      (await pedido(deCuenta('borrado'))).flush({ items: [], next_cursor: null });
      (await pedido((r) => r.url === '/api/admin/numeros-whatsapp')).flush(NUMEROS);
      (await pedido((r) => r.url === '/api/bandeja/cuentas-de-redes')).flush({ items: [] });
      (await pedido(deCuenta('r1'))).flush({ items: [deRenaser()], next_cursor: null });
      await paso();
      expect(elegida()).toContain('Renaser');
      expect(el().querySelectorAll('.cv-fila').length).toBe(1);
    });

    it('si no se pudo saber qué números hay, van todos los chats en una lista', async () => {
      localStorage.setItem(CLAVE_NUMERO, 'k1');
      f = TestBed.createComponent(BandejaConversaciones);
      f.componentRef.setInput('consulta', convertToParamMap({}));
      f.detectChanges();
      (await pedido(deCuenta('k1'))).flush({ items: [], next_cursor: null });
      (await pedido((r) => r.url === '/api/admin/numeros-whatsapp')).flush({}, { status: 503, statusText: 'x' });
      (await pedido((r) => r.url === '/api/bandeja/cuentas-de-redes')).flush({ items: [] });
      const todos = await pedido(lista);
      expect(todos.request.params.has('cuenta')).toBe(false);
      todos.flush({ items: [conversacion()], next_cursor: null });
      await paso();
      expect(el().querySelector('app-cuentas-chat')).toBeNull();
      expect(el().querySelectorAll('.cv-fila').length).toBe(1);
      expect(localStorage.getItem(CLAVE_NUMERO)).toBe('k1'); // era un fallo pasajero: no se olvida
    });

    describe('en el celular, una pantalla a la vez', () => {
      let location: Location;
      const pantalla = () => texto('[role="heading"][aria-level="1"], h1');

      beforeEach(() => {
        enCelular(true);
        location = TestBed.inject(Location);
        location.go('/conversaciones');
      });

      it('primero los WhatsApp, después sus chats y después el chat; «atrás» lo recorre al revés', async () => {
        await montar({}, NUMEROS);
        expect(pantalla()).toBe('Tus WhatsApp');
        expect(el().querySelector('.lista')).toBeNull();
        http.expectNone(lista);
        (await pedido(conteo)).flush({ items: [], no_leidas_por_cuenta: [{ cuentaId: 'k1', no_leidas: 3, esperan: 1 }] });
        await paso();
        expect(cuenta('Kelin Merma').textContent).toContain('1 por responder');

        pulsar(cuenta('Kelin Merma'));
        (await pedido(deCuenta('k1'))).flush({ items: [deKelin({ conversation_id: ID(1) })], next_cursor: null });
        await paso();
        expect(pantalla()).toBe('Kelin Merma');
        expect(el().querySelector('app-cuentas-chat')).toBeNull();
        expect(location.path()).toBe('/conversaciones?numero=k1');

        await abrirPrimera();
        (await pedido(mismaPersona)).flush({ items: [] });
        await paso();
        expect(location.path()).toBe(`/conversaciones?numero=k1&id=${ID(1)}`);
        // Aquí no se ve la lista: la cabecera dice de qué WhatsApp es, y lleva su color.
        expect(texto('app-cabecera-chat .donde')).toContain('Kelin Merma');
        expect(el().querySelector('app-cabecera-chat')!.getAttribute('data-cuenta')).toBe('2');

        location.back();
        await paso();
        expect(el().querySelector('app-cabecera-chat')).toBeNull();
        expect(pantalla()).toBe('Kelin Merma');
        location.back();
        await paso();
        expect(pantalla()).toBe('Tus WhatsApp');
        http.match(conteo).forEach((r) => r.flush({ items: [] }));
      });

      it('las flechas de la pantalla hacen lo mismo que «atrás»', async () => {
        await montar({}, NUMEROS);
        http.match(conteo).forEach((r) => r.flush({ items: [] }));
        pulsar(cuenta('Kelin Merma'));
        (await pedido(deCuenta('k1'))).flush({ items: [deKelin({ conversation_id: ID(1) })], next_cursor: null });
        await paso();
        await abrirPrimera();
        (await pedido(mismaPersona)).flush({ items: [] });
        await paso();
        const ir = vi.spyOn(location, 'historyGo');
        pulsar(el().querySelector<HTMLButtonElement>('[aria-label="Volver a los chats"]')!);
        await paso();
        expect(pantalla()).toBe('Kelin Merma');
        pulsar(el().querySelector<HTMLButtonElement>('[aria-label="Volver a tus WhatsApp"]')!);
        await paso();
        expect(pantalla()).toBe('Tus WhatsApp');
        expect(ir.mock.calls).toEqual([[-1], [-1]]);
        http.match(conteo).forEach((r) => r.flush({ items: [] }));
      });

      it('se recuerda el último, y quien espera en otro se dice en una sola línea que lleva hasta él', async () => {
        localStorage.setItem(CLAVE_NUMERO, 'r1');
        await montar({}, NUMEROS);
        (await pedido(deCuenta('r1'))).flush({
          items: [deRenaser()], next_cursor: null,
          no_leidas_por_cuenta: [{ cuentaId: 'k1', no_leidas: 3, esperan: 2 }, { cuentaId: 'r1', no_leidas: 0, esperan: 1 }],
        });
        await paso();
        expect(pantalla()).toBe('Renaser');
        const linea = el().querySelector<HTMLButtonElement>('button.en-otras')!;
        expect(linea.textContent!.replace(/\s+/g, ' ').trim()).toBe('2 por responder en Kelin Merma');
        pulsar(linea);
        const urgente = await pedido(deCuenta('k1'));
        expect(urgente.request.params.get('pending')).toBe('true');
        urgente.flush({ items: [deKelin()], next_cursor: null, no_leidas_por_cuenta: [{ cuentaId: 'k1', no_leidas: 3, esperan: 2 }] });
        await paso();
        expect(pantalla()).toBe('Kelin Merma');
        expect(el().querySelector('button.en-otras')).toBeNull();
      });

      it('de un aviso se pasa al otro WhatsApp, y «atrás» deja en los chats de ese', async () => {
        total.set(1);
        esperan.set([deRenaser()]);
        localStorage.setItem(CLAVE_NUMERO, 'r1');
        await montar({}, NUMEROS);
        (await pedido(deCuenta('r1'))).flush({ items: [deRenaser()], next_cursor: null });
        await paso();
        await abrirPrimera();
        (await pedido(mismaPersona)).flush({ items: [] });
        esperan.set([deKelin(), deRenaser()]);
        total.set(2);
        await paso();
        pulsar(boton('Ver', el().querySelector('app-aviso-cuenta')!));
        (await pedido(hilo(ID(2)))).flush({ items: [mensaje(1)], next_cursor: null });
        (await pedido(mismaPersona)).flush({ items: [] });
        (await pedido(deCuenta('k1'))).flush({ items: [deKelin()], next_cursor: null });
        await paso();
        expect(texto('app-cabecera-chat .donde')).toContain('Kelin Merma');
        location.back();
        await paso();
        expect(pantalla()).toBe('Kelin Merma');
        expect(el().querySelector('app-cabecera-chat')).toBeNull();
      });

      it('con uno solo no hay pantalla previa y la flecha sale al CRM', async () => {
        await montar({}, [NUMEROS[0]]);
        (await pedido(lista)).flush({ items: [deRenaser()], next_cursor: null });
        await paso();
        expect(pantalla()).toBe('Chats');
        expect(el().querySelector('.barra a[aria-label="Volver al CRM"]')?.getAttribute('href')).toBe('/inicio');
      });
    });
  });

  it('el pase a humano (spec 042): la franja dice que te toca y por qué, con el resumen a un toque; la ficha dice cuánto espera', async () => {
    paseDePrueba = {
      motivo: 'captura_pago', motivo_texto: null, resumen: ['Línea uno', 'Línea dos', 'Línea tres'],
      abierto_en: minutosAtras(4), estado: 'ABIERTO', alertas: [],
    };
    await montar();
    (await pedido(lista)).flush({ items: [conversacion({ pase: { motivo: 'captura_pago' } }), conversacion({ conversation_id: ID(2), pase: null })], next_cursor: null });
    await paso();
    await abrirPrimera();
    await paso();
    expect(texto('app-turno-chat p')).toBe('Te toca responder Mandó una captura de pago.');
    expect(el().querySelector('app-turno-chat .resumen')).toBeNull();
    pulsar(boton('Ver resumen'));
    expect([...el().querySelectorAll('app-turno-chat .resumen li')].map((x) => x.textContent)).toEqual(['Línea uno', 'Línea dos', 'Línea tres']);
    // No es un mensaje: entre las burbujas no sale nada.
    expect(el().querySelector('.cv-mensajes')?.textContent).not.toContain('captura de pago');

    pulsar(el().querySelector<HTMLButtonElement>('app-cabecera-chat .quien')!);
    await paso();
    expect(el().querySelectorAll('app-pase-humano .resumen li')).toHaveLength(3);
    expect(el().querySelector('app-pase-humano')?.textContent).toContain('Espera hace 4 min');
  });

  it('un mensaje del equipo que no salió se puede reintentar; uno del bot, no', async () => {
    await montar();
    (await pedido(lista)).flush({ items: [conversacion({ state: 'TOMADA', responsable: 'CONSOLA', pending: false })], next_cursor: null });
    await paso();
    const fallo = { direction: 'SALIENTE', execution: 'ACEPTADO', delivery: 'failed' } as const;
    await abrirPrimera([mensaje(5, { ...fallo, source: 'BOT' }), mensaje(6, { ...fallo, source: 'MANUAL' })]);
    const botones = [...el().querySelectorAll<HTMLButtonElement>('.reintentar')];
    expect(botones).toHaveLength(1);
    expect(botones[0].closest('li')!.textContent).toContain('mensaje 6');
    const mandar = vi.spyOn(f.debugElement.injector.get(EnvioConversacion), 'mandar').mockResolvedValue();
    pulsar(botones[0]);
    expect(mandar).toHaveBeenCalledWith({ type: 'text', body: 'mensaje 6' }, 'mensaje 6');
    // Una segunda pulsación, con el primero todavía saliendo, no manda otro.
    f.debugElement.injector.get(EnvioConversacion).cola.set([{ contenido: { type: 'text', body: 'mensaje 6' }, texto: 'mensaje 6', desde: 6, estado: 'enviando' }]);
    botones[0].click();
    expect(mandar).toHaveBeenCalledOnce();
    // Con el reintento ya en el hilo, no se ofrece otra vez.
    f.debugElement.injector.get(ConversacionAbierta).mensajes.update((m) => [...m, mensaje(7, { direction: 'SALIENTE', source: 'MANUAL', execution: 'ACEPTADO', content: { type: 'text', text: { body: 'mensaje 6' } } })]);
    f.detectChanges();
    expect(el().querySelector('.reintentar')).toBeNull();
  });

  it('el aviso de un envío sin confirmar se quita en cuanto se verifica', async () => {
    await montar();
    (await pedido(lista)).flush({ items: [conversacion(), conversacion({ conversation_id: ID(2) })], next_cursor: null });
    await paso();
    await abrirPrimera();
    const abierta = f.debugElement.injector.get(ConversacionAbierta);
    abierta.envioIncierto.set({} as never);
    f.detectChanges();
    pulsar(el().querySelectorAll<HTMLButtonElement>('.cv-fila')[1]);
    expect(el().querySelector('p.bloqueo')?.textContent).toContain('No sabemos si salió lo último');
    abierta.envioIncierto.set(null);
    await paso();
    expect(el().querySelector('p.bloqueo')).toBeNull();
  });

  it('un cambio del que no se supo si se hizo se dice una sola vez, en la franja y con su botón', async () => {
    await montar();
    (await pedido(lista)).flush({ items: [conversacion({ state: 'AUTOMATICA', pending: false })], next_cursor: null });
    await paso();
    await abrirPrimera();
    delMenu('Opciones del chat', 'Pausar el bot aquí');
    (await pedido((r) => r.url.endsWith('/atencion'))).flush(null, { status: 0, statusText: 'Unknown Error' });
    await paso();
    expect(texto('app-turno-chat')).toContain('No sabemos si se hizo');
    expect(boton('Verificar')).toBeTruthy();
    expect(el().querySelector('.tira')).toBeNull();
  });

  describe('el hilo', () => {
    /** jsdom no mide nada: se le dice cuánto ocupa cada cosa. */
    async function conHilo(noLeidos: number, marcaEn = 0) {
      await montar();
      (await pedido(lista)).flush({ items: [conversacion({ no_leidos: noLeidos })], next_cursor: null });
      await paso();
      pulsar(el().querySelector<HTMLButtonElement>('.cv-fila')!);
      const caja = el().querySelector<HTMLElement>('.hilo')!;
      const medidas = { alto: 2000 };
      Object.defineProperties(caja, { scrollHeight: { get: () => medidas.alto }, clientHeight: { value: 500 } });
      (await pedido(hilo())).flush({ items: [mensaje(5), mensaje(6)], next_cursor: null });
      await paso();
      (await pedido(marcas())).flush({});
      await paso();
      http.match(lista).forEach((r) => r.flush({ items: [conversacion()], next_cursor: null }));
      const marca = el().querySelector<HTMLElement>('.sin-leer')!;
      marca.getBoundingClientRect = () => ({ top: marcaEn - caja.scrollTop }) as DOMRect;
      const hiloDe = f.componentInstance as unknown as { alFondo: boolean; irAlNoLeido(): void };
      return { caja, medidas, hiloDe };
    }

    it('abre en el primer mensaje no leído; si lo que falta leer cabe, abajo del todo', async () => {
      const { caja, hiloDe } = await conHilo(2, 900);
      hiloDe.irAlNoLeido();
      expect(caja.scrollTop).toBe(888);
      expect(hiloDe.alFondo).toBe(false);
      f.destroy();
      const corto = await conHilo(1, 1900);
      corto.hiloDe.irAlNoLeido();
      expect(corto.hiloDe.alFondo).toBe(true);
    });

    it('una foto que termina de cargar no lo suelta de abajo; subir, sí', async () => {
      const { caja, medidas, hiloDe } = await conHilo(1, 1900);
      caja.scrollTop = 1500;
      caja.dispatchEvent(new Event('scroll'));
      medidas.alto = 2113;
      caja.dispatchEvent(new Event('scroll'));
      expect(hiloDe.alFondo).toBe(true);
      caja.scrollTop = 1300;
      caja.dispatchEvent(new Event('scroll'));
      expect(hiloDe.alFondo).toBe(false);
    });
  });

  it('las opciones de un mensaje dejan copiar su texto', async () => {
    const copiado = vi.fn(() => Promise.resolve());
    vi.stubGlobal('navigator', { ...navigator, clipboard: { writeText: copiado } });
    await montar();
    (await pedido(lista)).flush({ items: [conversacion()], next_cursor: null });
    await paso();
    await abrirPrimera();
    const primero = el().querySelector('.cv-mensajes .cv-texto')!.textContent;
    delMenu('Opciones del mensaje', 'Copiar');
    await paso();
    expect(copiado).toHaveBeenCalledWith(primero);
    expect(el().querySelector('.chat .aviso')?.textContent).toBe('Mensaje copiado.');
  });

  it('el menú cambia entre claro y oscuro', async () => {
    const apariencia = TestBed.inject(AparienciaStore);
    apariencia.actualizar({ tema: 'claro' });
    await montar();
    (await pedido(lista)).flush({ items: [], next_cursor: null });
    await paso();
    delMenu('Más opciones', 'Modo oscuro');
    expect(apariencia.apariencia().tema).toBe('oscuro');
    await paso();
    delMenu('Más opciones', 'Modo claro');
    expect(apariencia.apariencia().tema).toBe('claro');
  });

  it('la flecha de una vista de «Más» vuelve a «Todos»', async () => {
    await montar({ pestana: 'bandeja', vista: 'postulantes' });
    (await pedido(lista)).flush({ items: [], next_cursor: null });
    await paso();
    expect(el().querySelector('.chips')).toBeNull();
    pulsar(el().querySelector<HTMLButtonElement>('button.aparte')!);
    const todos = await pedido(lista);
    expect(todos.request.params.has('postulantes')).toBe(false);
    todos.flush({ items: [], next_cursor: null });
    await paso();
    expect(el().querySelector('button.aparte')).toBeNull();
    expect(boton('Todos').getAttribute('aria-pressed')).toBe('true');
  });

  it('«Marcar resuelto» pide confirmación dentro de la página, nunca con el navegador', async () => {
    const confirmar = vi.spyOn(window, 'confirm');
    await montar();
    (await pedido(lista)).flush({ items: [conversacion({ state: 'TOMADA', responsable: 'CONSOLA', pending: false })], next_cursor: null });
    await paso();
    await abrirPrimera();
    delMenu('Opciones del chat', 'Marcar resuelto');
    const atencion = (r: HttpRequest<unknown>) => r.url.endsWith('/atencion');
    http.expectNone(atencion);
    pulsar(boton('Sí, resuelto'));
    const req = await pedido(atencion);
    expect(req.request.body).toEqual({ expected_revision: 3, action: 'CERRAR' });
    req.flush({ conversation_id: ID(1), state: 'CERRADA', revision: 4 });
    await paso();
    http.match(lista).forEach((r) => r.flush({ items: [], next_cursor: null }));
    http.match(hilo()).forEach((r) => r.flush({ items: [], next_cursor: null }));
    expect(texto('app-turno-chat')).toContain('Chat resuelto');
    expect(confirmar).not.toHaveBeenCalled();
    confirmar.mockRestore();
  });

  it('la flecha de volver cierra el chat y deja la lista', async () => {
    await montar();
    (await pedido(lista)).flush({ items: [conversacion()], next_cursor: null });
    await paso();
    await abrirPrimera();
    expect((f.nativeElement as HTMLElement).classList).toContain('con-chat');
    pulsar(el().querySelector<HTMLButtonElement>('.volver')!);
    await paso();
    expect((f.nativeElement as HTMLElement).classList).not.toContain('con-chat');
    expect(el().querySelector('app-cabecera-chat')).toBeNull();
  });
});

describe('mezclar la lista que llega con la que ya se ve', () => {
  const c = (n: number, minutos: number, extra: Partial<ConversacionBandejaApi> = {}) => conversacion({ conversation_id: ID(n), last_activity: minutosAtras(minutos), ...extra });
  const ids = (l: ConversacionBandejaApi[]) => l.map((x) => Number(x.conversation_id.slice(-3)));

  it('conserva lo de «Cargar más» y quita lo que ya no es de la vista', () => {
    const viejos = [c(1, 1), c(2, 2), c(3, 30), c(4, 40)];
    const r = mezclar([c(5, 0), c(1, 1), c(6, 10)], viejos, null, true);
    expect(ids(r.lista)).toEqual([5, 1, 6, 3, 4]); // el 2 iba dentro de la página y no vino
    expect(r.deAbajo).toBe(true);
  });

  it('una sola página: lo que no vino ya no está, salvo el chat abierto, que se queda en su sitio', () => {
    const viejos = [c(1, 1), c(2, 2), c(3, 3)];
    expect(ids(mezclar([c(1, 1), c(3, 3)], viejos, null, false).lista)).toEqual([1, 3]);
    expect(ids(mezclar([c(1, 1), c(3, 3)], viejos, ID(2), false).lista)).toEqual([1, 2, 3]);
  });

  it('un chat que sube no aparece dos veces y las fijadas no cuentan como «más abajo»', () => {
    const viejos = [c(9, 500, { fijada: true }), c(1, 1), c(2, 60)];
    expect(ids(mezclar([c(2, 0), c(1, 1)], viejos, null, true).lista)).toEqual([2, 1]);
  });
});
