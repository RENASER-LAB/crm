import { provideHttpClient } from '@angular/common/http';
import { GruposApi } from '../../core/grupos/grupos-api';
import { gruposFalsos } from '../../core/grupos/grupos-prueba';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it } from 'vitest';
import { Preparacion } from '../../core/campanas/campanas-api';
import { campanaDePrueba, varianteDePrueba } from '../../core/campanas/campanas-prueba';
import { AltaEvento } from '../eventos/alta-evento';
import { Aprobar } from './aprobar';
import { CampanaForm } from './campana-form';
import { ConversacionBot } from './conversacion-bot/conversacion-bot';
import { EnlaceWhatsApp } from './enlace-whatsapp';
import { ListaPublicar } from './lista-publicar';
import { VarianteDetallePage } from './variante-detalle';

/**
 * Lenguaje llano (specs/011, escenario 2.4, FR-014, T037): ninguna pantalla del alta y la publicación muestra
 * términos técnicos. La extensión «.html» de un archivo no cuenta (es el nombre del archivo, no una palabra).
 */
const PROHIBIDAS = /\b(variantes?|slug|rutas?|identificador|feed|cors|html|mapeo|recorridos?|nodos?|versión vigente|json|payload|endpoint)\b/i;

function prohibidas(texto: string): string[] {
  return (texto.replace(/\.html?\b/gi, '').match(new RegExp(PROHIBIDAS.source, 'gi')) ?? []).map((x) => x.toLowerCase());
}

describe('Lenguaje llano en el alta y la publicación', () => {
  let http: HttpTestingController;

  beforeEach(() => {
    localStorage.clear();
    TestBed.configureTestingModule({
      providers: [
        { provide: GruposApi, useValue: gruposFalsos() },
        provideHttpClient(),
        provideHttpClientTesting(),
        provideRouter([]),
        {
          provide: ActivatedRoute,
          useValue: {
            snapshot: { queryParamMap: convertToParamMap({}), paramMap: convertToParamMap({ id: 'v1' }) },
            paramMap: of(convertToParamMap({ id: 'v1' })),
          },
        },
      ],
    });
    http = TestBed.inject(HttpTestingController);
  });

  afterEach(() => {
    // El alta pide la lista de números de WhatsApp (spec 025); aquí no importa.
    http.match('/api/admin/numeros-whatsapp').forEach((r) => r.flush([]));
    http.verify({ ignoreCancelled: true });
  });

  async function asentar(f: { detectChanges(): void; whenStable(): Promise<unknown> }) {
    await f.whenStable();
    f.detectChanges();
  }

  it('el alta en una pantalla, con todas sus filas «Cambiar» abiertas', async () => {
    const f = TestBed.createComponent(AltaEvento);
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    el.querySelectorAll<HTMLButtonElement>('button.cambiar').forEach((b) => b.click());
    f.detectChanges();
    // «Copiar de una campaña anterior» pide las campañas de los últimos eventos.
    http.expectOne('/api/admin/eventos').flush([]);
    await asentar(f);
    el.querySelector<HTMLButtonElement>('button.crear')!.click();
    f.detectChanges();
    expect(prohibidas(el.textContent ?? '')).toEqual([]);
  });

  it('el formulario de una campaña al editarla', () => {
    const f = TestBed.createComponent(CampanaForm);
    f.componentRef.setInput('conQuienDirige', true);
    f.detectChanges();
    expect(prohibidas((f.nativeElement as HTMLElement).textContent ?? '')).toEqual([]);
  });

  it('la lista para publicar, con piezas en cada estado', async () => {
    const f = TestBed.createComponent(ListaPublicar);
    f.componentRef.setInput('campana', campanaDePrueba());
    f.detectChanges();
    const p: Preparacion = {
      campanaId: 'c1', lista: false, publicada: false,
      piezas: [
        { clave: 'landing:v1', titulo: 'Landing 1', estado: 'PENDIENTE', motivo: 'Revisada y sin problemas: apruébala.', accion: 'APROBAR' },
        { clave: 'landing:v2', titulo: 'Landing 2', estado: 'FALLIDO', motivo: 'El diseñador de landings no está encendido.', accion: 'REINTENTAR',
          borrador: { id: 'b1', tipo: 'LANDING', estado: 'FALLIDO' } },
        { clave: 'flyer', titulo: 'Flyer', estado: 'EN_CURSO', motivo: 'Escribiendo los textos del flyer', accion: 'ESPERAR',
          borrador: { id: 'b2', tipo: 'FLYER', estado: 'PREPARANDO', etapa: 'Escribiendo los textos del flyer' } },
        { clave: 'enlace', titulo: 'Enlace de WhatsApp y QR', estado: 'LISTO' },
        { clave: 'evento', titulo: 'Evento publicado e inscripción por WhatsApp', estado: 'PENDIENTE', motivo: 'Se publica al pulsar «Aprobar y publicar».' },
        { clave: 'bot', titulo: 'El bot reconoce el evento', estado: 'PENDIENTE', motivo: 'El bot lo reconoce cuando el evento esté publicado.' },
      ],
    };
    http.expectOne('/api/admin/campanas/c1/preparacion').flush(p);
    http.expectOne('/api/admin/campanas/c1/recorrido/validacion').flush({ lista: true, faltas: [], conConversacionPropia: false });
    await asentar(f);
    const el = f.nativeElement as HTMLElement;
    [...el.querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.includes('Ver enlace y QR'))!.click();
    f.detectChanges();
    expect(prohibidas(el.textContent ?? '')).toEqual([]);
    TestBed.resetTestingModule();
  });

  it('el enlace de WhatsApp con su QR', () => {
    const f = TestBed.createComponent(EnlaceWhatsApp);
    f.componentRef.setInput('codigo', '7k2m9qxa');
    f.componentRef.setInput('nombre', 'Riqueza');
    f.detectChanges();
    expect(prohibidas((f.nativeElement as HTMLElement).textContent ?? '')).toEqual([]);
  });

  it('aprobar una landing, antes y después', () => {
    const antes = TestBed.createComponent(Aprobar);
    antes.componentRef.setInput('variante', varianteDePrueba());
    antes.componentRef.setInput('diaCampana', 'd16');
    antes.detectChanges();
    expect(prohibidas((antes.nativeElement as HTMLElement).textContent ?? '')).toEqual([]);

    const despues = TestBed.createComponent(Aprobar);
    despues.componentRef.setInput('variante', varianteDePrueba({ versionAprobada: 1, opciones: [], mapeo: [] }));
    despues.componentRef.setInput('diaCampana', 'd16');
    despues.detectChanges();
    expect(prohibidas((despues.nativeElement as HTMLElement).textContent ?? '')).toEqual([]);
  });

  it('el detalle de una landing', async () => {
    const f = TestBed.createComponent(VarianteDetallePage);
    f.detectChanges();
    http.expectOne('/api/admin/variantes/v1').flush(varianteDePrueba());
    await Promise.resolve();
    http.expectOne('/api/admin/campanas/c1').flush(campanaDePrueba());
    await f.whenStable();
    http.expectOne('/api/admin/eventos').flush([]);
    http.expectOne('/api/admin/eventos/e1/campanas').flush([campanaDePrueba()]);
    await asentar(f);
    http.expectOne('/api/admin/variantes/v1/versiones/1/vista-previa').flush('<html><body></body></html>');
    await asentar(f);
    expect(prohibidas((f.nativeElement as HTMLElement).textContent ?? '')).toEqual([]);
  });

  it('la conversación del bot, vacía, con pasos, en pago, con historial y con la confirmación abierta', async () => {
    const def = (tipo: 'GRATUITO' | 'PAGADO') => ({
      tipo, inicio: 'a',
      pasos: [
        { id: 'a', titulo: 'Bienvenida', estado: 'INTERES' as const, mensaje: { texto: 'Hola {{evento}}' },
          opciones: [{ id: 'o1', texto: 'Inscribirme', accion: { tipo: 'INSCRIBIR' as const } }, { id: 'o2', texto: 'Más', accion: { tipo: 'IR_A_PASO' as const, paso: 'b' } },
            { id: 'o3', texto: 'Hora', accion: { tipo: 'DATO_EVENTO' as const, campo: 'hora' as const } }] },
        { id: 'b', titulo: 'Pagar', estado: 'CHECKOUT' as const, mensaje: { plantilla: 'recordatorio_pago' }, opciones: [] },
      ],
    });
    const textoDe = async (flujo: object, antes?: (el: HTMLElement) => void) => {
      const f = TestBed.createComponent(ConversacionBot);
      f.componentRef.setInput('campana', campanaDePrueba());
      f.detectChanges();
      http.expectOne('/api/admin/campanas/c1/recorrido/flujo').flush(flujo);
      await asentar(f);
      antes?.(f.nativeElement as HTMLElement);
      f.detectChanges();
      return (f.nativeElement as HTMLElement).textContent ?? '';
    };
    const base = { campanaId: 'c1', borradorRevision: 1, conteoPorEstado: [{ estado: 'CHECKOUT', total: 2, abiertos: 1 }], versionVigente: 1,
      avisos: [{ campo: 'mensaje', paso: 'a', mensaje: 'Revisa el mensaje.' }],
      versiones: [{ numero: 1, vigente: true, aprobadaEn: '2026-10-15T15:00:00Z', aprobadaPor: 'Ana', huella: 'h', motivo: 'Primera' }] };
    expect(prohibidas(await textoDe({ ...base, borrador: null, tipo: null, versionVigente: null, versiones: [], conteoPorEstado: [] }))).toEqual([]);
    expect(prohibidas(await textoDe({ ...base, borrador: def('GRATUITO'), tipo: 'GRATUITO' }))).toEqual([]);
    expect(prohibidas(await textoDe({ ...base, borrador: def('PAGADO'), tipo: 'PAGADO' }, (el) => {
      el.querySelector<HTMLButtonElement>('.ver-wa')!.click();
      [...el.querySelectorAll<HTMLButtonElement>('button')].find((b) => b.textContent?.trim() === 'Que el bot responda como siempre')!.click();
    }))).toEqual([]);
  });

  it('la regla reconoce lo prohibido y deja pasar la extensión de un archivo', () => {
    expect(prohibidas('Sube el HTML de la variante')).toEqual(['html', 'variante']);
    expect(prohibidas('Sube el archivo landing.html')).toEqual([]);
    expect(prohibidas('Este recorrido usa la versión vigente en un nodo')).toEqual(['recorrido', 'versión vigente', 'nodo']);
  });
});
