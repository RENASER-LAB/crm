import { provideHttpClient } from '@angular/common/http';
import { GruposApi } from '../../core/grupos/grupos-api';
import { gruposFalsos } from '../../core/grupos/grupos-prueba';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { afterEach, beforeEach, describe, expect, it, vi } from 'vitest';
import { Preparacion } from '../../core/campanas/campanas-api';
import { PIXELES, campanaDePrueba, generadorDePrueba, medicionDePrueba, pasosDePrueba, varianteDePrueba } from '../../core/campanas/campanas-prueba';
import { AltaEvento } from '../eventos/alta-evento';
import { Aprobar } from './aprobar';
import { CampanaForm } from './campana-form';
import { ConversacionBot } from './conversacion-bot/conversacion-bot';
import { EnlaceWhatsApp } from './enlace-whatsapp';
import { ListaPublicar } from './lista-publicar';
import { VarianteDetallePage } from './variante-detalle';
import { EmbudoCampanaVista } from './embudo-campana';
import { MedicionLanding } from './medicion-landing';
import { PaginaFinal } from './pagina-final';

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
    // El selector «Marca» del alta y las cuentas de la lista para publicar (spec 029, fase 2).
    http.match('/api/admin/marcas').forEach((r) => r.flush([]));
    // «Empezar desde un playbook» del alta (spec 039).
    http.match('/api/admin/playbooks').forEach((r) => r.flush([]));
    http.match('/api/admin/cuentas-meta').forEach((r) => r.flush({ cuentas: [], permisosFaltantes: [] }));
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

  it('la página final, sin aprobar, aprobada con y sin la medición guardada', () => {
    for (const v of [
      varianteDePrueba(),
      varianteDePrueba({ versionVigente: 2, versionAprobada: 1 }),
      varianteDePrueba({ versionAprobada: 1, medicion: medicionDePrueba({ configurada: false }) }),
      varianteDePrueba({ versionAprobada: 1, medicion: medicionDePrueba() }),
    ]) {
      const f = TestBed.createComponent(PaginaFinal);
      f.componentRef.setInput('variante', v);
      f.componentRef.setInput('diaCampana', 'd16');
      f.detectChanges();
      expect(prohibidas((f.nativeElement as HTMLElement).textContent ?? '')).toEqual([]);
    }
  });

  it('el detalle de una landing', async () => {
    const f = TestBed.createComponent(VarianteDetallePage);
    f.detectChanges();
    http.expectOne('/api/admin/variantes/v1').flush(varianteDePrueba());
    await Promise.resolve();
    http.expectOne('/api/admin/campanas/c1').flush(campanaDePrueba());
    http.expectOne('/api/admin/variantes/v1/pasos').flush(null, { status: 404, statusText: 'Not Found' });
    await vi.waitFor(() => {
      const [r] = http.match('/api/admin/eventos');
      if (!r) throw new Error('Todavía no se pidieron los eventos');
      r.flush([]);
    });
    http.expectOne('/api/admin/eventos/e1/campanas').flush([campanaDePrueba()]);
    await asentar(f);
    http.expectOne('/api/admin/variantes/v1/versiones/1/vista-previa').flush('<html><body></body></html>');
    await asentar(f);
    expect(prohibidas((f.nativeElement as HTMLElement).textContent ?? '')).toEqual([]);
  });

  it('el detalle de una landing por pasos, en cada uno de los seis', async () => {
    const f = TestBed.createComponent(VarianteDetallePage);
    f.detectChanges();
    http.expectOne('/api/admin/variantes/v1').flush(varianteDePrueba({ medicion: medicionDePrueba() }));
    await Promise.resolve();
    http.expectOne('/api/admin/campanas/c1').flush(campanaDePrueba());
    http.expectOne('/api/admin/variantes/v1/pasos').flush(pasosDePrueba(5));
    await vi.waitFor(() => {
      const [r] = http.match('/api/admin/eventos');
      if (!r) throw new Error('Todavía no se pidieron los eventos');
      r.flush([]);
    });
    http.expectOne('/api/admin/eventos/e1/campanas').flush([campanaDePrueba()]);
    await asentar(f);
    const el = f.nativeElement as HTMLElement;
    for (const n of [1, 2, 3, 4, 5, 6]) {
      el.querySelectorAll<HTMLButtonElement>('app-pasos-landing .escritorio button')[n - 1].click();
      await asentar(f);
      http.match('/api/admin/meta/pixeles').forEach((r) => r.flush(PIXELES));
      http.match(() => true).forEach((r) => r.flush(r.request.responseType === 'text' ? '<html></html>' : {}));
      await asentar(f);
      expect(prohibidas(el.textContent ?? '')).toEqual([]);
    }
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

  it('la medición en Meta y en el CRM (specs/025), en todos sus estados', async () => {
    const textoDe = async (medicion: ReturnType<typeof medicionDePrueba>) => {
      const f = TestBed.createComponent(MedicionLanding);
      f.componentRef.setInput('variante', varianteDePrueba({ medicion }));
      f.detectChanges();
      if (medicion.tipo === 'SUBIDA') http.expectOne('/api/admin/meta/pixeles').flush(PIXELES);
      await asentar(f);
      return (f.nativeElement as HTMLElement).textContent ?? '';
    };
    const m = medicionDePrueba();
    expect(prohibidas(await textoDe(m))).toEqual([]);
    expect(prohibidas(await textoDe({ ...m, publicada: { ...m.publicada!, pixeles: ['1556298582507183'] } }))).toEqual([]);
    expect(prohibidas(await textoDe(medicionDePrueba({ pixelDelHtml: false, pixelesDelHtml: [], pixelId: null, configurada: false,
      publicada: null })))).toEqual([]);
    expect(prohibidas(await textoDe(generadorDePrueba('real')))).toEqual([]);
    expect(prohibidas(await textoDe(generadorDePrueba('prueba')))).toEqual([]);
    expect(prohibidas(await textoDe(generadorDePrueba(null)))).toEqual([]);
  });

  it('los resultados con lo que registró Meta, en cada estado (el título «Recorrido en la landing» lo fija la spec)', async () => {
    const etapas = [{ evento: 'Etapa_X_Entro', nombre: 'Entró', orden: 1, disparador: 'entro', personas: 40, meta: 31 },
      { evento: 'Etapa_X_Toco_WhatsApp', nombre: 'Tocó WhatsApp', orden: 2, disparador: 'clic:whatsapp', personas: 9, meta: null }];
    for (const estado of ['OK', 'SIN_TOKEN', 'SIN_ACCESO', 'NO_RESPONDE', 'SIN_LEER', 'SIN_PIXEL']) {
      const f = TestBed.createComponent(EmbudoCampanaVista);
      f.componentRef.setInput('campanaId', 'c1');
      f.detectChanges();
      http.expectOne('/api/admin/campanas/c1/embudo').flush({ total: { registros: 5, pidioEntrada: 3, confirmados: 2, asistieron: 1 },
        porVariante: [], bot: { entradas: 0, inscritosPorChat: 0 } });
      http.expectOne('/api/admin/campanas/c1/recorrido').flush({
        visitas: 40, etapas,
        meta: { estado, pixelNombre: 'Pixel de Alto Rendimiento', actualizadoEn: '2026-10-20T19:30:00Z', desde: '2026-10-13T19:30:00Z',
          proximaLectura: '2026-10-20T20:00:00Z', cadaMinutos: 30, pixeles: [{ id: '778440021931735', estado }] },
        porVariante: [
          { varianteId: 'va', nombre: 'Landing 1', versionAprobada: 1, visitas: 40, etapas, porVersion: [], meta: { tipo: 'SUBIDA', estado } },
          { varianteId: 'vb', nombre: 'Landing 2', versionAprobada: 1, visitas: 0, etapas: [], porVersion: [], meta: { tipo: 'GENERADOR', estado: 'PRUEBA' } },
          { varianteId: 'vc', nombre: 'Landing 3', versionAprobada: 1, visitas: 0, etapas: [], porVersion: [], meta: { tipo: 'GENERADOR', estado: 'ANTES' } },
        ],
      });
      await new Promise((r) => setTimeout(r));
      await asentar(f);
      const texto = ((f.nativeElement as HTMLElement).textContent ?? '').replace('Recorrido en la landing', '');
      expect(prohibidas(texto), estado).toEqual([]);
    }
  });

  it('los resultados sin visitas en el CRM y con lo que registró Meta (QA F-03)', async () => {
    const etapas = [{ evento: 'Etapa_X_Entro', nombre: 'Entró', orden: 1, disparador: 'entro', personas: 0, meta: 3, sinVisitas: true }];
    const f = TestBed.createComponent(EmbudoCampanaVista);
    f.componentRef.setInput('campanaId', 'c1');
    f.detectChanges();
    http.expectOne('/api/admin/campanas/c1/embudo').flush({ total: { registros: 0, pidioEntrada: 0, confirmados: 0, asistieron: 0 },
      porVariante: [], bot: { entradas: 0, inscritosPorChat: 0 } });
    http.expectOne('/api/admin/campanas/c1/recorrido').flush({
      visitas: 0, etapas,
      meta: { estado: 'OK', pixelNombre: 'Pixel de Alto Rendimiento', actualizadoEn: '2026-10-20T19:30:00Z', desde: '2026-10-13T19:30:00Z',
        proximaLectura: '2026-10-20T20:00:00Z', cadaMinutos: 30, pixeles: [{ id: '778440021931735', estado: 'OK' }] },
      porVariante: [{ varianteId: 'va', nombre: 'Landing 1', versionAprobada: 1, visitas: 0, etapas, porVersion: [],
        meta: { tipo: 'SUBIDA', estado: 'OK' } }],
    });
    await new Promise((r) => setTimeout(r));
    await asentar(f);
    const texto = ((f.nativeElement as HTMLElement).textContent ?? '').replace('Recorrido en la landing', '');
    expect(texto).toContain('Meta sí registró estas etapas');
    expect(prohibidas(texto)).toEqual([]);
  });

  it('la regla reconoce lo prohibido y deja pasar la extensión de un archivo', () => {
    expect(prohibidas('Sube el HTML de la variante')).toEqual(['html', 'variante']);
    expect(prohibidas('Sube el archivo landing.html')).toEqual([]);
    expect(prohibidas('Este recorrido usa la versión vigente en un nodo')).toEqual(['recorrido', 'versión vigente', 'nodo']);
  });
});
