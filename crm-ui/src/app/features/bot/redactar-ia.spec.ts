import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ComponentFixture, TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { MenuBot } from '../../core/bot/respuestas-bot';
import { BotPage } from './bot-page';

const MENU: MenuBot = {
  saludo: '¡Hola{nombre}!',
  opciones: [{ titulo: '📍 Ubicación', accion: 'UBICACION', destino: null }],
  porDefecto: true,
};

const REDACTADA = {
  titulo: 'Precio del evento',
  disparadores: ['cuanto cuesta', 'precio', 'hay descuento'],
  texto: '¡Hola! 👋 La entrada cuesta [COMPLETAR precio] y se paga el día del evento.',
  botones: [{ titulo: '📍 Ubicación', accion: 'UBICACION' }],
};

/** «✨ Redactar con IA» en /bot: llena el formulario, no guarda nada y marca lo que falta. */
describe('BotPage · Redactar con IA', () => {
  let http: HttpTestingController;
  let f: ComponentFixture<BotPage>;

  const el = () => f.nativeElement as HTMLElement;
  const texto = () => el().textContent ?? '';
  const boton = (etiqueta: string) =>
    [...el().querySelectorAll('button')].find((b) => b.textContent?.trim() === etiqueta)!;
  const escribir = (campo: HTMLInputElement | HTMLTextAreaElement, valor: string) => {
    campo.value = valor;
    campo.dispatchEvent(new Event('input'));
  };
  const listo = async () => {
    await new Promise((r) => setTimeout(r, 0));
    await f.whenStable();
    f.detectChanges();
  };

  beforeEach(async () => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])],
    });
    http = TestBed.inject(HttpTestingController);
    f = TestBed.createComponent(BotPage);
    f.detectChanges();
    http.expectOne('/api/admin/bot/estado').flush({ activo: true, cambiadoPor: null, cambiadoEn: null });
    http.expectOne('/api/admin/bot/menu').flush(MENU);
    http.expectOne('/api/admin/bot/respuestas').flush([]);
    await listo();
    http.expectOne('/api/admin/eventos').flush([]);
    await listo();
    boton('+ Nueva respuesta').click();
    f.detectChanges();
  });

  afterEach(() => http.verify());

  async function redactar(): Promise<void> {
    escribir(el().querySelector<HTMLInputElement>('#ia-descripcion')!, 'el precio y que se paga el día del evento');
    f.detectChanges();
    boton('Redactar').click();
    f.detectChanges();
    const req = http.expectOne({ method: 'POST', url: '/api/admin/bot/redactar' });
    expect(req.request.body).toEqual({
      descripcion: 'el precio y que se paga el día del evento', eventoId: null, tono: null,
    });
    req.flush(REDACTADA);
    await listo();
  }

  it('el borrador llena título, palabras, mensaje y botones, y no se guarda solo', async () => {
    await redactar();

    const editor = el().querySelector('.editor')!;
    expect(editor.querySelector<HTMLInputElement>('input')!.value).toBe('Precio del evento');
    expect([...editor.querySelectorAll('.chip')].map((c) => c.textContent?.replace('✕', '').trim())).toEqual([
      'cuanto cuesta', 'precio', 'hay descuento',
    ]);
    expect(editor.querySelector('textarea')!.value).toContain('[COMPLETAR precio]');
    expect(editor.querySelector<HTMLInputElement>('.boton-fila input')!.value).toBe('📍 Ubicación');
    expect(texto()).toContain('Todavía no se guardó nada');
    http.expectNone((r) => r.url === '/api/admin/bot/respuestas' && r.method !== 'GET');
  });

  it('resalta los [COMPLETAR …] y no deja guardar hasta llenarlos', async () => {
    await redactar();
    expect(el().querySelector('.por-completar mark')!.textContent).toBe('[COMPLETAR precio]');

    boton('Crear respuesta').click();
    f.detectChanges();
    expect(texto()).toContain('Completa los datos marcados antes de guardar');
    http.expectNone({ method: 'POST', url: '/api/admin/bot/respuestas' });

    const mensaje = el().querySelector<HTMLTextAreaElement>('.editor textarea')!;
    escribir(mensaje, mensaje.value.replace('[COMPLETAR precio]', 'S/ 50'));
    f.detectChanges();
    expect(el().querySelector('.por-completar')).toBeNull();

    boton('Crear respuesta').click();
    const req = http.expectOne({ method: 'POST', url: '/api/admin/bot/respuestas' });
    expect(req.request.body.texto).toContain('S/ 50');
    expect(req.request.body.botones).toEqual([{ titulo: '📍 Ubicación', accion: 'UBICACION', destino: null }]);
    req.flush({ id: 'r9', ...req.request.body, orden: 0 });
    await listo();
  });

  it('si la IA no está disponible lo dice y el formulario queda como estaba', async () => {
    escribir(el().querySelector<HTMLInputElement>('#ia-descripcion')!, 'horario del evento');
    f.detectChanges();
    boton('Redactar').click();
    http.expectOne('/api/admin/bot/redactar').flush(
      { detail: 'La IA no está disponible en este momento.' },
      { status: 503, statusText: 'Service Unavailable' },
    );
    await listo();

    expect(el().querySelector('app-redactar-ia [role=alert]')!.textContent).toContain('La IA no está disponible');
    expect(el().querySelector<HTMLInputElement>('.editor input')!.value).toBe('');
  });
});
