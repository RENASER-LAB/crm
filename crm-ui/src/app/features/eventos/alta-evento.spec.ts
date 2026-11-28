import { provideHttpClient } from '@angular/common/http';
import { GruposApi } from '../../core/grupos/grupos-api';
import { gruposFalsos } from '../../core/grupos/grupos-prueba';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, Router, convertToParamMap, provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { campanaDePrueba } from '../../core/campanas/campanas-prueba';
import { formularioVacio } from '../campanas/campana-form';
import {
  AltaEvento,
  borradorNuevo,
  cuerpoAlta,
  erroresEvento,
  erroresEventoDelServidor,
  eventoVacio,
  leerBorrador,
} from './alta-evento';

const MANANA = (() => {
  const d = new Date(Date.now() + 5 * 86_400_000);
  return d.toISOString().slice(0, 10);
})();

function escribir(input: Element | null, valor: string): void {
  const i = input as HTMLInputElement;
  i.value = valor;
  i.dispatchEvent(new Event('input'));
}

describe('Alta · reglas', () => {
  it('un evento nuevo pide nombre y quién lo dirige; uno que ya existe, solo quién lo dirige si no lo tiene', () => {
    const vacio = erroresEvento(eventoVacio(), null);
    expect(vacio.nombre).toBe('Escribe el nombre del evento.');
    expect(vacio.quienDirige).toContain('Escribe quién dirige');
    expect(erroresEvento(eventoVacio(), { quienDirige: 'Ana' }).quienDirige).toBeNull();
    expect(erroresEvento(eventoVacio(), { quienDirige: null }).quienDirige).toContain('una vez');
    expect(erroresEvento({ ...eventoVacio(), nombre: 'Al', quienDirige: 'Ana' }, null).nombre).toContain('de 3 a 120');
    expect(erroresEvento({ ...eventoVacio(), nombre: 'Alquimia', quienDirige: 'Ana', direccionRegistro: 'Con Espacios' }, null)
      .direccionRegistro).toContain('minúsculas');
  });

  it('el cuerpo de un evento nuevo lleva el evento; el de uno existente, solo su id', () => {
    const b = borradorNuevo();
    b.evento = { ...eventoVacio(), nombre: ' Alquimia ', quienDirige: 'Ana Torres' };
    b.campana = { ...formularioVacio(), ciudad: 'Arequipa', sede: 'Hotel Libertador', fechas: [{ ...formularioVacio().fechas[0], fecha: MANANA }] };
    const nuevo = cuerpoAlta(b);
    expect(nuevo.evento).toEqual({ nombre: 'Alquimia', programa: null, quienDirige: 'Ana Torres', quienDirigeRol: null, slug: null });
    expect(nuevo.campana.ciudad).toBe('Arequipa');
    expect(nuevo.campana.acceso).toBe('GRATIS');
    expect(nuevo.campana.cupos).toBeNull();
    expect(nuevo.prepararConIA).toBe(true);

    const existente = cuerpoAlta({ ...b, eventoId: 'e1', evento: eventoVacio() });
    expect(existente.eventoId).toBe('e1');
    expect(existente.evento).toBeUndefined();
  });

  it('los errores del servidor van a su campo', () => {
    expect(erroresEventoDelServidor({ 'evento.nombre': 'Escribe el nombre.', 'evento.slug': 'Ya existe.', 'campana.ciudad': 'x' }))
      .toEqual({ nombre: 'Escribe el nombre.', direccionRegistro: 'Ya existe.' });
  });
});

describe('AltaEvento', () => {
  let http: HttpTestingController;
  let consulta: Record<string, string>;

  beforeEach(() => {
    localStorage.clear();
    consulta = {};
    TestBed.configureTestingModule({
      providers: [
        { provide: GruposApi, useValue: gruposFalsos() },
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: ActivatedRoute, useValue: { snapshot: { get queryParamMap() { return convertToParamMap(consulta); } } } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    // El selector «Números que lo atienden» pide la lista al abrirse; los tests que no la usan la dejan vacía.
    http.match('/api/admin/numeros-whatsapp').forEach((r) => r.flush([]));
    // Lo mismo con la lista de marcas del selector «Marca» (spec 029, fase 2).
    http.match('/api/admin/marcas').forEach((r) => r.flush([]));
    // El alta ofrece «Empezar desde un playbook» y pide el catálogo al abrirse (spec 039).
    http.match('/api/admin/playbooks').forEach((r) => r.flush([]));
    http.verify();
    localStorage.clear();
  });

  async function asentar(f: { detectChanges(): void }) {
    await new Promise((r) => setTimeout(r));
    f.detectChanges();
  }

  function pintar() {
    const f = TestBed.createComponent(AltaEvento);
    f.detectChanges();
    return { f, el: f.nativeElement as HTMLElement };
  }

  function llenar(f: { detectChanges(): void }, el: HTMLElement): void {
    escribir(el.querySelector('input[placeholder^="Ej.: Alquimia"]'), 'Alquimia para crear riqueza');
    escribir(el.querySelector('input[placeholder="Ej.: Ana Torres"]'), 'Ana Torres');
    const form = el.querySelector('app-campana-form')!;
    escribir(form.querySelector('input[type=date]'), MANANA);
    escribir(form.querySelector('input[placeholder="Ej.: Arequipa"]'), 'Arequipa');
    escribir(form.querySelector('input[placeholder="Ej.: Hotel Libertador"]'), 'Hotel Libertador');
    f.detectChanges();
  }

  function crear(el: HTMLElement): HTMLButtonElement {
    return el.querySelector<HTMLButtonElement>('button.crear')!;
  }

  it('crea evento, campaña y landing en un paso y lleva a su lista para publicar', async () => {
    const { f, el } = pintar();
    const navegar = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    llenar(f, el);
    // Lo demás ya viene resuelto y a la vista.
    expect(el.textContent).toContain('sin límite');
    expect(el.textContent).toContain('Gratis');
    expect(el.textContent).toContain('Facilitador');
    expect(el.textContent).toContain('Arequipa · ');

    crear(el).click();
    f.detectChanges();
    expect(crear(el).textContent?.trim()).toBe('Creando…');
    expect(crear(el).disabled).toBe(true);

    const req = http.expectOne({ method: 'POST', url: '/api/admin/altas' });
    const clave = req.request.headers.get('Idempotency-Key');
    expect(clave).toMatch(/^[0-9a-f-]{36}$/);
    expect(req.request.body.evento).toEqual({ nombre: 'Alquimia para crear riqueza', programa: null, quienDirige: 'Ana Torres', quienDirigeRol: null, slug: null });
    expect(req.request.body.campana).toMatchObject({ ciudad: 'Arequipa', sede: 'Hotel Libertador', nombre: null,
      dias: [{ fecha: MANANA, inicio: '18:00', fin: '21:00' }] });
    req.flush({ eventoId: 'e9', campanaId: 'c9', varianteId: 'v9', borradores: [] }, { status: 201, statusText: 'Created' });
    await asentar(f);
    expect(navegar).toHaveBeenCalledWith(['/eventos', 'e9', 'campanas'], { queryParams: { campana: 'c9' } });
    expect(leerBorrador()).toBeNull();
  });

  it('sin lo esencial no envía nada y dice junto a cada campo qué falta', async () => {
    const { f, el } = pintar();
    crear(el).click();
    f.detectChanges();
    http.expectNone('/api/admin/altas');
    const errores = [...el.querySelectorAll('.error-campo')].map((e) => e.textContent?.trim());
    expect(errores).toContain('Escribe el nombre del evento.');
    expect(errores).toContain('Escribe la ciudad donde es.');
    expect(errores).toContain('Elige la fecha.');
    expect(el.textContent).toContain('Revisa los campos marcados en rojo.');
  });

  it('un error del servidor se pone junto a su campo sin borrar lo escrito', async () => {
    const { f, el } = pintar();
    llenar(f, el);
    crear(el).click();
    http.expectOne('/api/admin/altas').flush(
      { detail: 'Revisa los 2 campos marcados', campos: { 'campana.mapsUrl': 'Ese enlace no es de Google Maps.', 'campana.dias.0.fecha': 'Esa fecha ya pasó.' } },
      { status: 422, statusText: 'Unprocessable' },
    );
    await asentar(f);
    const errores = [...el.querySelectorAll('.error-campo')].map((e) => e.textContent?.trim());
    expect(errores).toContain('Ese enlace no es de Google Maps.');
    expect(errores).toContain('Esa fecha ya pasó.');
    expect(el.querySelector<HTMLInputElement>('input[placeholder^="Ej.: Alquimia"]')!.value).toBe('Alquimia para crear riqueza');
  });

  it('si se cae la conexión, lo escrito y la clave quedan: el reintento no duplica', async () => {
    const { f, el } = pintar();
    llenar(f, el);
    crear(el).click();
    const primera = http.expectOne('/api/admin/altas');
    const clave = primera.request.headers.get('Idempotency-Key');
    primera.flush(null, { status: 0, statusText: 'Unknown Error' });
    await asentar(f);
    expect(el.textContent).toContain('no se duplica');
    expect(leerBorrador()?.clave).toBe(clave);

    // Vuelve a la pantalla (o la recarga): sigue lo escrito con la misma clave.
    const otra = pintar();
    expect(otra.el.textContent).toContain('Seguimos con lo que dejaste escrito');
    expect(otra.el.querySelector<HTMLInputElement>('input[placeholder^="Ej.: Alquimia"]')!.value).toBe('Alquimia para crear riqueza');
    crear(otra.el).click();
    expect(http.expectOne('/api/admin/altas').request.headers.get('Idempotency-Key')).toBe(clave);
  });

  it('con un evento existente no pide nombre ni quién dirige y copia de una campaña anterior todo menos las fechas', async () => {
    consulta = { evento: 'e1', copiar: 'c1' };
    const { f, el } = pintar();
    http.expectOne('/api/admin/eventos/e1').flush({ id: 'e1', nombre: 'RENASER WEEK', quienDirige: 'Ana Torres', dias: [] });
    http.expectOne('/api/admin/campanas/c1').flush(campanaDePrueba({ ciudad: 'Arequipa', cupos: 40, acceso: 'PAGO', precio: 150,
      enlacePago: 'https://pay.hotmart.com/x', comoLlegar: 'Puerta lateral' }));
    await asentar(f);
    expect(el.textContent).toContain('Nueva campaña');
    expect(el.querySelector('input[placeholder^="Ej.: Alquimia"]')).toBeNull();
    const form = el.querySelector('app-campana-form')!;
    expect(form.querySelector<HTMLInputElement>('input[placeholder="Ej.: Hotel Libertador"]')!.value).toBe('Hotel Libertador');
    expect(form.querySelector<HTMLInputElement>('input[type=date]')!.value).toBe('');
    expect(el.textContent).toContain('40 personas');
    expect(el.textContent).toContain('De pago · S/ 150');

    escribir(form.querySelector('input[type=date]'), MANANA);
    f.detectChanges();
    crear(el).click();
    const req = http.expectOne('/api/admin/altas');
    expect(req.request.body.eventoId).toBe('e1');
    expect(req.request.body.copiarDe).toBe('c1');
    expect(req.request.body.evento).toBeUndefined();
    expect(req.request.body.campana).toMatchObject({ cupos: 40, acceso: 'PAGO', precio: 150, comoLlegar: 'Puerta lateral' });
    req.flush({ eventoId: 'e1', campanaId: 'c2', varianteId: 'v2' }, { status: 201, statusText: 'Created' });
    await asentar(f);
  });
  it('un evento nuevo trae marcado el número principal y manda numeros en el alta (spec 025)', async () => {
    const { f, el } = pintar();
    http.expectOne('/api/admin/numeros-whatsapp').flush([
      { id: 'k1', nombre: 'Kelin Merma', numeroVisible: '51969485100', principal: false, estado: 'ACTIVO' },
      { id: 'r1', nombre: 'Renaser', numeroVisible: '51900000001', principal: true, estado: 'ACTIVO' },
    ]);
    await asentar(f);
    const casillas = [...el.querySelectorAll<HTMLInputElement>('app-selector-numeros input[type=checkbox]')];
    expect(casillas.map((c) => c.checked)).toEqual([false, true]);
    // Marca también a Kelin: el orden es el de las marcas.
    casillas[0].click();
    f.detectChanges();
    llenar(f, el);
    crear(el).click();
    const req = http.expectOne('/api/admin/altas');
    expect(req.request.body.evento.numeros).toEqual(['r1', 'k1']);
    req.flush({ eventoId: 'e9', campanaId: 'c9', varianteId: 'v9', borradores: [] }, { status: 201, statusText: 'Created' });
    await asentar(f);
  });

  it('pide la marca: viene la de ?marca=, propone sus números y manda marcaId en el alta (spec 029)', async () => {
    consulta = { marca: 'm2' };
    const { f, el } = pintar();
    http.expectOne('/api/admin/numeros-whatsapp').flush([
      { id: 'r1', nombre: 'Renaser', numeroVisible: '51900000001', principal: true, estado: 'ACTIVO' },
      { id: 'k1', nombre: 'Escuela', numeroVisible: '51911111111', principal: false, estado: 'ACTIVO' },
    ]);
    http.expectOne('/api/admin/marcas').flush([
      { id: 'm1', nombre: 'Paraíso Renaser', slug: 'paraiso-renaser', iniciales: 'PR', color: '#0f766e', archivada: false, cuentas: 0 },
      { id: 'm2', nombre: 'Escuela Renaser', slug: 'escuela-renaser', iniciales: 'ER', color: '#1d4ed8', archivada: false, cuentas: 1 },
      { id: 'm3', nombre: 'Vieja', slug: 'vieja', iniciales: 'V', color: '#000000', archivada: true, cuentas: 0 },
    ]);
    await asentar(f);
    http.expectOne('/api/admin/eventos/numeros-propuestos?marcaId=m2').flush([{ cuentaId: 'k1', nombre: 'Escuela', numeroVisible: '51911111111' }]);
    await asentar(f);

    const marca = el.querySelector<HTMLSelectElement>('#evento-marca')!;
    expect([...marca.options].map((o) => o.textContent?.trim())).toEqual(['Paraíso Renaser', 'Escuela Renaser']);
    expect(marca.value).toBe('m2');
    const casillas = [...el.querySelectorAll<HTMLInputElement>('app-selector-numeros input[type=checkbox]')];
    expect(casillas.map((c) => c.checked)).toEqual([false, true]);
    llenar(f, el);
    crear(el).click();
    const req = http.expectOne('/api/admin/altas');
    expect(req.request.body.evento.marcaId).toBe('m2');
    expect(req.request.body.evento.numeros).toEqual(['k1']);
    req.flush({ eventoId: 'e9', campanaId: 'c9', varianteId: 'v9', borradores: [] }, { status: 201, statusText: 'Created' });
    await asentar(f);
  });

  it('sin ningún número marcado no se crea y lo dice', async () => {
    const { f, el } = pintar();
    http.expectOne('/api/admin/numeros-whatsapp').flush([
      { id: 'r1', nombre: 'Renaser', numeroVisible: '51900000001', principal: true, estado: 'ACTIVO' },
    ]);
    await asentar(f);
    el.querySelector<HTMLInputElement>('app-selector-numeros input[type=checkbox]')!.click();
    f.detectChanges();
    llenar(f, el);
    crear(el).click();
    f.detectChanges();
    http.expectNone('/api/admin/altas');
    expect(el.textContent).toContain('Elige al menos un número de WhatsApp');
  });
});

describe('AltaEvento · empezar desde un playbook (spec 039)', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        { provide: GruposApi, useValue: gruposFalsos() },
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        { provide: ActivatedRoute, useValue: { snapshot: { get queryParamMap() { return convertToParamMap({}); } } } },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    http.match('/api/admin/numeros-whatsapp').forEach((r) => r.flush([]));
    http.match('/api/admin/marcas').forEach((r) => r.flush([]));
    http.verify();
    localStorage.clear();
  });

  const catalogo = [
    { tipo: 'EVENTO_GRATUITO', nombre: 'Evento gratuito', disponible: true, modeloId: 'm1', variables: ['fecha', 'lugar'] },
    { tipo: 'EVENTO_PAGADO', nombre: 'Evento de pago', disponible: true, modeloId: 'm2', variables: ['fecha', 'lugar', 'precio'] },
    { tipo: 'RETIRO', nombre: 'Retiro', disponible: false, modeloId: null, variables: [] },
    { tipo: 'CITA_UNO_A_UNO', nombre: 'Cita uno a uno', disponible: false, modeloId: null, variables: [] },
  ];

  async function abrir() {
    const f = TestBed.createComponent(AltaEvento);
    f.detectChanges();
    http.expectOne('/api/admin/playbooks').flush(catalogo);
    await new Promise((r) => setTimeout(r));
    f.detectChanges();
    return { f, el: f.nativeElement as HTMLElement };
  }

  it('lista los que tienen contenido como tarjetas y los demás en una línea, sin poder elegirlos', async () => {
    const { el } = await abrir();
    const tarjetas = [...el.querySelectorAll<HTMLButtonElement>('button[data-playbook]')];
    expect(tarjetas.map((t) => t.textContent?.trim())).toEqual(['Evento gratuito', 'Evento de pago']);
    const aparte = el.querySelector('[data-sin-contenido]')!;
    expect(aparte.textContent).toContain('Sin contenido todavía: Retiro, Cita uno a uno');
    expect(aparte.querySelector('button, a')).toBeNull();
  });

  it('elegir uno llena las condiciones del modelo, dice qué falta y el alta manda copiarDe del modelo', async () => {
    const { f, el } = await abrir();
    el.querySelector<HTMLButtonElement>('button[data-playbook=EVENTO_PAGADO]')!.click();
    http.expectOne('/api/admin/campanas/m2').flush(campanaDePrueba({ id: 'm2', ciudad: 'Lima', acceso: 'PAGO', precio: 150, modoCobro: 'CRM', cupos: 40 }));
    await new Promise((r) => setTimeout(r));
    f.detectChanges();
    expect(el.textContent).toContain('Evento de pago');
    expect(el.textContent).toContain('Faltan: la fecha.');
    expect(el.textContent).toContain('De pago · S/ 150');
    expect(leerBorrador()).toMatchObject({ copiarDe: 'm2', playbook: { tipo: 'EVENTO_PAGADO', modeloId: 'm2' } });

    escribir(el.querySelector('app-campana-form input[type=date]'), MANANA);
    f.detectChanges();
    expect(el.textContent).toContain('No se programa nada hasta que publiques');
    expect(el.querySelector('.faltan')?.textContent).not.toContain('Faltan');

    expect(cuerpoAlta(leerBorrador()!).copiarDe).toBe('m2');
  });

  it('quitar suelta el modelo y deja lo escrito', async () => {
    const { f, el } = await abrir();
    el.querySelector<HTMLButtonElement>('button[data-playbook=EVENTO_GRATUITO]')!.click();
    http.expectOne('/api/admin/campanas/m1').flush(campanaDePrueba({ id: 'm1', ciudad: 'Lima' }));
    await new Promise((r) => setTimeout(r));
    f.detectChanges();
    el.querySelector<HTMLButtonElement>('.elegido button')!.click();
    f.detectChanges();
    expect(leerBorrador()).toMatchObject({ copiarDe: null, playbook: null });
    expect(el.querySelector('button[data-playbook]')).not.toBeNull();
  });
});
