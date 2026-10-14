import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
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
  const seguimientos = { listar: vi.fn(), crear: vi.fn(), cambiar: vi.fn(), conversacionDe: vi.fn() };

  beforeEach(() => {
    vi.resetAllMocks();
    seguimientos.listar.mockResolvedValue({ items: [], next_cursor: null });
    seguimientos.conversacionDe.mockResolvedValue({ conversation_id: 'bot-c1', interlocutor: '51911000001', state: 'AUTOMATICA', revision: 1 });
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]),
        { provide: SeguimientosApi, useValue: seguimientos }],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => http.verify());

  async function pintar(entradas: Record<string, string> = {}) {
    const f = TestBed.createComponent(ContactoFichaPage);
    f.componentRef.setInput('id', 'k1');
    for (const [k, v] of Object.entries(entradas)) f.componentRef.setInput(k, v);
    f.detectChanges();
    http.expectOne('/api/admin/contactos/k1').flush(FICHA);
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

  it('muestra el seguimiento de la persona, buscado por su contacto y su teléfono', async () => {
    seguimientos.listar.mockResolvedValue({
      items: [{ id: 't1', source_operation_id: 's', conversation_id: 'bot-c1', responsable: null,
        vencimiento: '2020-01-01T10:00:00Z', evidencia: 'Llamarla por la beca', estado: 'PENDIENTE', revision: 1 }],
      next_cursor: null,
    });
    const { f, el } = await pintar();
    await f.whenStable();
    f.detectChanges();
    expect(seguimientos.listar).toHaveBeenCalledWith(expect.objectContaining({ contacto: 'k1', abiertos: true }));
    expect(seguimientos.conversacionDe).toHaveBeenCalledWith('+51911000001');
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
    expect(seguimientos.conversacionDe).not.toHaveBeenCalled();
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
});
