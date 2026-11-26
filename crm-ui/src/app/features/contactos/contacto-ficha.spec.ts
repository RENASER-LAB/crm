import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { ClientesApi } from '../../core/clientes/clientes-api';
import { PersonaApi } from '../../core/clientes/persona-api';
import { MarcasApi } from '../../core/marcas/marcas';
import { RecorridosApi } from '../../core/recorridos/recorridos-api';
import { SeguimientosApi } from '../../core/seguimientos/seguimientos-api';
import { ContactoFichaPage } from './contacto-ficha';

const FICHA = {
  id: 'k1',
  telefono: '+51911000001',
  telefonoEnmascarado: '+51 9** *** 001',
  nombre: 'Rosa Díaz',
  nombres: ['Rosa Díaz', 'Rosita'],
  email: 'rosa@x.pe',
  canalOrigen: 'LANDING',
  baja: false,
  bajaDesde: null,
  consentimientos: [{ evento: 'Dirige tu Vida', aceptado: true, textoVersion: 'v1', canalOrigen: 'LANDING', otorgadoEn: '2026-09-20T15:00:00Z', revocadoEn: null }],
  inscripciones: [
    {
      asistenteId: 'a1', eventoId: 'e1', evento: 'Dirige tu Vida', estado: 'CONFIRMADO', etapa: 'CONFIRMADO', motivo: null,
      manual: false, inscritoEn: '2026-09-20T15:00:00Z', dias: ['2026-09-26'],
      tickets: [{ id: 't1', dia: '2026-09-26', estado: 'USADO', emitidoEn: '2026-09-20T15:00:00Z', escaneadoEn: '2026-09-26T14:00:00Z' }],
    },
  ],
  interes: [
    { eventoId: 'e2', evento: 'Alto Rendimiento', temperatura: 'TIBIO', origen: 'MENU', etapa: 'INTERESADO', motivo: null, manual: false,
      primerContacto: '2026-09-21T15:00:00Z', ultimoContacto: '2026-09-22T15:00:00Z', convertidoEn: null },
  ],
  conversacion: { id: 'c1', ventanaAbierta: true, ultimoEntranteEn: '2026-09-24T15:00:00Z', ultimaActividad: '2026-09-24T15:00:00Z' },
  ultimosMensajes: [{ id: 'm1', direccion: 'ENTRANTE', texto: '¿puedo llevar a mi hija?', estado: null, creadoEn: '2026-09-24T15:00:00Z' }],
  etiquetas: ['vip'],
  notas: [{ id: 'n1', texto: 'Viene con su hija', autor: 'Mili', creadoEn: '2026-09-24T15:05:00Z' }],
  atribuciones: [
    { evento: 'RENASER WEEK', campanaId: 'c1', campana: 'Riqueza · Mié 16', varianteId: 'v1', variante: 'Verde', version: 2,
      canal: 'LANDING', utm: { utm_source: 'meta', utm_campaign: 'riqueza', utm_content: null }, primera: true,
      desdeArchivada: false, creadoEn: '2026-09-20T15:00:00Z' },
  ],
  linea: [
    { tipo: 'ESCANEO', cuando: '2026-09-26T14:00:00Z', titulo: 'Entró a Dirige tu Vida', detalle: 'Escaneó su QR' },
    { tipo: 'INSCRIPCION', cuando: '2026-09-20T15:00:00Z', titulo: 'Se inscribió en Dirige tu Vida', detalle: null },
  ],
};

describe('ContactoFichaPage', () => {
  let http: HttpTestingController;
  /** El seguimiento habla con el bot por el proxy: aquí se simula para ver solo la ficha. */
  const seguimientos = { listar: vi.fn(), crear: vi.fn(), cambiar: vi.fn() };
  const recorridos = { deContacto: vi.fn(), decisiones: vi.fn() };
  /** Lo de la spec 040 (cliente, citas, historial) tiene sus propias pruebas: aquí se simula vacío. */
  const clientes = { deLaPersona: vi.fn() };
  const persona = { citas: vi.fn(), historial: vi.fn() };
  const marcas = { listar: vi.fn() };

  beforeEach(() => {
    vi.resetAllMocks();
    seguimientos.listar.mockResolvedValue({ items: [], next_cursor: null, conversation_id: 'bot-c1' });
    recorridos.deContacto.mockResolvedValue([]);
    recorridos.decisiones.mockResolvedValue({ items: [], next_cursor: null });
    clientes.deLaPersona.mockResolvedValue([]);
    persona.citas.mockResolvedValue([]);
    persona.historial.mockResolvedValue({ items: [], siguiente: null });
    marcas.listar.mockResolvedValue([]);
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]),
        { provide: SeguimientosApi, useValue: seguimientos },
        { provide: RecorridosApi, useValue: recorridos },
        { provide: ClientesApi, useValue: clientes },
        { provide: PersonaApi, useValue: persona },
        { provide: MarcasApi, useValue: marcas }],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  async function pintar(entradas: Record<string, string> = {}, ficha: typeof FICHA = FICHA) {
    const f = TestBed.createComponent(ContactoFichaPage);
    f.componentRef.setInput('id', 'k1');
    for (const [k, v] of Object.entries(entradas)) f.componentRef.setInput(k, v);
    f.detectChanges();
    http.expectOne('/api/admin/contactos/k1').flush(ficha);
    http.expectOne('/api/admin/contactos/etiquetas').flush([{ etiqueta: 'vip', personas: 3 }, { etiqueta: 'beca', personas: 1 }]);
    await f.whenStable();
    f.detectChanges();
    return { f, el: f.nativeElement as HTMLElement };
  }

  it('junta en una pantalla eventos, entradas, interés, mensajes, historia, etiquetas, notas y consentimiento', async () => {
    const { el } = await pintar();
    const texto = el.textContent ?? '';
    expect(texto).toContain('Rosa Díaz');
    expect(texto).toContain('+51911000001');
    expect(texto).toContain('llegó por la página de inscripción');
    expect(texto).toContain('También se presentó como Rosita');
    expect(texto).toContain('Usado en la puerta');
    expect(texto).toContain('Alto Rendimiento');
    expect(texto).toContain('¿puedo llevar a mi hija?');
    expect(texto).toContain('Entró a Dirige tu Vida');
    expect(texto).toContain('#vip');
    expect(texto).toContain('Viene con su hija');
    expect(texto).toContain('Aceptó (v1)');
    // Origen: campaña, variante, versión, canal y UTM (las vacías no salen).
    expect(texto).toContain('Riqueza · Mié 16');
    expect(texto).toContain('v2');
    expect(texto).toContain('Por la landing');
    expect(texto).toContain('utm_source: meta');
    expect(texto).not.toContain('utm_content');
    expect(el.querySelector('a[href="/variantes/v1"]')?.textContent).toContain('Verde');
    expect(el.querySelector('a[href="/conversaciones?id=c1"]')?.textContent).toContain('Abrir conversación');
    expect(el.querySelector('a[href="/asistentes/a1"]')).not.toBeNull();
    // Solo sugiere etiquetas que todavía no tiene.
    expect([...el.querySelectorAll('#etiquetas-ficha option')].map((o) => o.getAttribute('value'))).toEqual(['beca']);
  });

  it('con `vip` la ficha lleva la insignia «VIP» junto al nombre; sin él (o en gratuito) no', async () => {
    const con = await pintar({}, { ...FICHA, vip: true } as typeof FICHA);
    expect(con.el.querySelector('h1 .insignia-vip')?.textContent?.trim()).toBe('VIP');
  });

  it('sin `vip` la ficha no lleva la insignia', async () => {
    const sin = await pintar();
    expect(sin.el.querySelector('.insignia-vip')).toBeNull();
  });

  it('muestra de qué redes vino, y una ficha unida a otra se puede separar sin borrar nada', async () => {
    const { f, el } = await pintar({}, {
      ...FICHA,
      contactosRed: [
        { id: 'r1', red: 'INSTAGRAM', usuario: 'rosa_ig', cuenta: 'renaser', campana: 'Octubre', vinculadoEn: '2026-10-15T15:00:00Z' },
        { id: 'r2', red: 'FACEBOOK', usuario: null, cuenta: 'Renaser', campana: 'Feria', unidaA: 'r1', unidaEn: '2026-10-15T16:00:00Z' },
      ],
    } as typeof FICHA);
    const texto = (el.textContent ?? '').replace(/\s+/g, ' ');
    expect(texto).toContain('De las redes');
    expect(texto).toContain('Instagram · @rosa_ig');
    expect(texto).toContain('Octubre');
    expect(texto).toContain('Unida a otra ficha de red');
    expect(texto).toContain('Deshacerla no borra nada');
    // Solo la unida ofrece deshacer.
    expect(el.querySelectorAll('button.deshacer').length).toBe(1);

    el.querySelector<HTMLButtonElement>('button.deshacer')!.click();
    const post = http.expectOne('/api/admin/redes/automatizaciones/contactos/r2/deshacer-union');
    expect(post.request.method).toBe('POST');
    post.flush(null, { status: 204, statusText: 'No Content' });
    await new Promise((r) => setTimeout(r, 0));
    TestBed.tick();
    http.expectOne('/api/admin/contactos/k1').flush(FICHA);
    await f.whenStable();
  });

  it('añadir una etiqueta la manda limpia y pinta la lista que devuelve el servidor', async () => {
    const { f, el } = await pintar();
    const input = el.querySelector<HTMLInputElement>('input[aria-label="Nueva etiqueta"]')!;
    input.value = '  Pregunta  por BECA ';
    input.dispatchEvent(new Event('input'));
    f.detectChanges();
    el.querySelector<HTMLFormElement>('form.en-linea')!.dispatchEvent(new Event('submit'));

    const post = http.expectOne('/api/admin/contactos/k1/etiquetas');
    expect(post.request.method).toBe('POST');
    expect(post.request.body).toEqual({ etiqueta: 'pregunta por beca' });
    post.flush({ etiquetas: ['pregunta por beca', 'vip'] });
    // Sin whenStable aquí: esperaría a la recarga de sugerencias que justamente hay que contestar.
    await new Promise((r) => setTimeout(r, 0));
    TestBed.tick();
    http.expectOne('/api/admin/contactos/etiquetas').flush([]);
    await f.whenStable();
    f.detectChanges();
    expect(el.textContent).toContain('#pregunta por beca');
  });

  it('guardar una nota la firma con el nombre de Ajustes y recarga la ficha', async () => {
    localStorage.setItem('crm.staffUsuario', 'Mili');
    const { f, el } = await pintar();
    const area = el.querySelector<HTMLTextAreaElement>('textarea')!;
    area.value = 'Llamar el jueves';
    area.dispatchEvent(new Event('input'));
    f.detectChanges();
    el.querySelector<HTMLFormElement>('form.nota-nueva')!.dispatchEvent(new Event('submit'));

    const post = http.expectOne('/api/admin/contactos/k1/notas');
    expect(post.request.body).toEqual({ texto: 'Llamar el jueves', autor: 'Mili' });
    post.flush({ id: 'n2', texto: 'Llamar el jueves', autor: 'Mili', creadoEn: '2026-09-24T16:00:00Z' });
    await new Promise((r) => setTimeout(r, 0));
    TestBed.tick();
    http.expectOne('/api/admin/contactos/k1').flush(FICHA);
    localStorage.removeItem('crm.staffUsuario');
  });

  it('muestra el seguimiento de la persona, buscado por su contacto', async () => {
    seguimientos.listar.mockResolvedValue({
      items: [{ id: 't1', source_operation_id: 's', conversation_id: 'bot-c1', responsable: null,
        vencimiento: '2020-01-01T10:00:00Z', evidencia: 'Llamarla por la beca', estado: 'PENDIENTE', revision: 1 }],
      next_cursor: null,
      conversation_id: 'bot-c1',
    });
    const { f, el } = await pintar();
    await f.whenStable();
    f.detectChanges();
    expect(seguimientos.listar).toHaveBeenCalledWith(expect.objectContaining({ contacto: 'k1', abiertos: true }));
    const lateral = el.querySelector('aside.lateral')!;
    expect(lateral.firstElementChild?.tagName.toLowerCase()).toBe('app-seguimientos-persona');
    expect(lateral.textContent).toContain('Llamarla por la beca');
    expect(lateral.textContent).toContain('1 vencido');
    expect(lateral.textContent).toContain('Programar seguimiento');
  });

  it('con ?seguimiento=nuevo&conversacion= abre el alta con esa conversación', async () => {
    const { f, el } = await pintar({ seguimiento: 'nuevo', conversacion: 'bot-c9' });
    await f.whenStable();
    f.detectChanges();
    const alta = el.querySelector('form[aria-label="Programar seguimiento"]');
    expect(alta).not.toBeNull();
    const area = alta!.querySelector('textarea')!;
    area.value = 'Confirmar si viene';
    area.dispatchEvent(new Event('input'));
    seguimientos.crear.mockResolvedValue({ id: 't9', source_operation_id: 'o', conversation_id: 'bot-c9', responsable: 'CONSOLA',
      vencimiento: '2099-01-01T14:00:00Z', evidencia: 'Confirmar si viene', estado: 'ASIGNADA', revision: 1 });
    alta!.dispatchEvent(new Event('submit'));
    await f.whenStable();
    expect(seguimientos.crear.mock.calls[0]![0]).toMatchObject({ conversation_id: 'bot-c9', evidencia: 'Confirmar si viene' });
  });

  it('una persona que no existe se dice claro', async () => {
    const f = TestBed.createComponent(ContactoFichaPage);
    f.componentRef.setInput('id', 'nadie');
    f.detectChanges();
    http.expectOne('/api/admin/contactos/nadie').flush(null, { status: 404, statusText: 'Not Found' });
    http.expectOne('/api/admin/contactos/etiquetas').flush([]);
    await f.whenStable();
    f.detectChanges();
    expect((f.nativeElement as HTMLElement).textContent).toContain('No encontramos a esa persona');
  });
  it('«Conversaciones por campaña» dice en qué punto está en cada una, sin afirmar un pago que no se confirmó', async () => {
    recorridos.deContacto.mockResolvedValue([
      { campanaId: 'c1', campana: 'Riqueza · Mié 16', version: 2, paso: 'pagar', estadoCanonico: 'CHECKOUT', abierto: true },
      { campanaId: 'c2', campana: 'Taller Arequipa', version: 1, paso: 'fin', estadoCanonico: 'PAGO_CONFIRMADO', abierto: false, motivoCierre: 'CAMBIO_DE_CAMPANA' },
    ]);
    const { el } = await pintar();
    const texto = el.textContent?.replace(/\s+/g, ' ') ?? '';
    expect(recorridos.deContacto).toHaveBeenCalledWith('k1');
    expect(texto).toContain('Conversaciones por campaña');
    expect(texto).toContain('Hizo clic en pagar, sin pago aún');
    expect(texto).toContain('Pagó · confirmado por Hotmart');
    expect(texto).toContain('Conversación abierta');
    expect(texto).toContain('Entró por otra campaña');
    expect(texto).not.toMatch(/recorrido|nodo/i);
  });

  it('«Mensajes que no se enviaron» dice el motivo en llano y esconde lo que sí salió', async () => {
    recorridos.decisiones.mockResolvedValue({
      items: [
        { id: 'd1', decision: 'SUPRIMIDO', clase: 'COMERCIAL', motivo: 'calendario_tope_persona', en: '2026-10-15T15:00:00Z' },
        { id: 'd2', decision: 'REPROGRAMADO', clase: 'TRANSACCIONAL', motivo: 'calendario_fuera_de_horario', en: '2026-10-15T23:00:00Z', retry_after: '2026-10-16T13:00:00Z' },
        { id: 'd3', decision: 'PERMITIDO', clase: 'COMERCIAL', motivo: null, en: '2026-10-14T15:00:00Z' },
      ],
      next_cursor: null,
    });
    const { el } = await pintar();
    const texto = el.textContent?.replace(/\s+/g, ' ') ?? '';
    expect(recorridos.decisiones).toHaveBeenCalledWith('k1');
    expect(texto).toContain('Mensajes que no se enviaron');
    expect(texto).toContain('Ya había recibido el máximo de invitaciones.');
    expect(texto).toContain('Se enviará más tarde');
    expect(texto).toContain('Era fuera del horario de contacto.');
    expect(texto.match(/No se envió/g)).toHaveLength(1);
  });

  it('si el bot no contesta, lo dice en su tarjeta y el resto de la ficha sigue', async () => {
    recorridos.decisiones.mockRejectedValue(new Error('x'));
    const { el } = await pintar();
    expect(el.textContent).toContain('Rosa Díaz');
    expect(el.textContent).toContain('No se pudo cargar lo que el calendario retuvo.');
  });
});
