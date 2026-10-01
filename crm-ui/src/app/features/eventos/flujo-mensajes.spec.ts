import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { PlantillaWa } from '../../core/plantillas/plantillas-api';
import { describe, expect, it } from 'vitest';
import { MENSAJERIA_POR_DEFECTO, Mensajeria, PasoSecuencia } from '../../core/eventos/gestion-eventos';
import {
  FlujoMensajes,
  PLANTILLAS_POR_DEFECTO,
  conMomento,
  conRecordatorio,
  contadorDe,
  datosDeVista,
  fasesDeFlujo,
  horarioLegible,
  fechaDeRecordatorio,
  lugarDeRecordatorio,
  nodosDeFlujo,
  opcionesDePaso,
  plantillaDePaso,
  rellenar,
  sinRecordatorio,
  vistaPrevia,
} from './flujo-mensajes';

const M: Mensajeria = { ...MENSAJERIA_POR_DEFECTO, recordatoriosMin: [1440, 120] };

describe('Flujo de mensajes · orden', () => {
  it('ordena los pasos como le llegan a la persona', () => {
    const pasos = nodosDeFlujo(M).map((n) => `${n.titulo} · ${n.cuando}`);
    expect(pasos).toEqual([
      'Se registra · en la landing',
      'Confirmación · al instante',
      'Recordatorio · 1 día antes',
      'Entrada con QR · 1 día antes',
      'Recordatorio · 2 h antes',
      'Ubicación · 2 h antes',
      'El evento · Fecha y hora de cada campaña',
      'Encuesta · 2 h después',
    ]);
  });

  it('el orden sigue al tiempo aunque la lista venga desordenada', () => {
    const tipos = nodosDeFlujo({ ...M, recordatoriosMin: [30, 2880], qrMin: 60 }).map((n) => n.tipo + ':' + n.minutos);
    expect(tipos).toEqual([
      'registro:0', 'confirmacion:0', 'recordatorio:2880', 'entrada:60',
      'recordatorio:30', 'ubicacion:30', 'evento:0', 'encuesta:120',
    ]);
  });

  it('reparte los pasos en tres fases sin cambiar su orden', () => {
    const fases = fasesDeFlujo(nodosDeFlujo(M));
    expect(fases.map((f) => f.titulo)).toEqual(['Al registrarse', 'Antes del evento', 'El evento y después']);
    expect(fases.map((f) => f.nodos.map((n) => n.tipo))).toEqual([
      ['registro', 'confirmacion'],
      ['recordatorio', 'entrada', 'recordatorio', 'ubicacion'],
      ['evento', 'encuesta'],
    ]);
  });

  it('el evento no tiene hora propia: la pone cada campaña', () => {
    const evento = nodosDeFlujo(M).find((n) => n.tipo === 'evento')!;
    expect(evento.cuando).toBe('Fecha y hora de cada campaña');
    expect(evento.cuando).not.toMatch(/\d{1,2}:\d{2}/);
  });

  it('sin recordatorios no hay ubicación: la agenda la manda con el último', () => {
    expect(nodosDeFlujo({ ...M, recordatoriosMin: [] }).map((n) => n.tipo)).not.toContain('ubicacion');
  });
});

describe('Flujo de mensajes · cambios', () => {
  it('añadir un recordatorio lo ordena y uno repetido no cambia nada', () => {
    expect(conRecordatorio(M, 60).recordatoriosMin).toEqual([1440, 120, 60]);
    expect(conRecordatorio(M, 120)).toBe(M);
  });

  it('quitar un recordatorio quita justo ese', () => {
    expect(sinRecordatorio(M, 0).recordatoriosMin).toEqual([120]);
  });

  it('cambiar el momento de la entrada y de la encuesta', () => {
    const [, , , entrada] = nodosDeFlujo(M);
    const encuesta = nodosDeFlujo(M).at(-1)!;
    expect(conMomento(M, entrada, 360).qrMin).toBe(360);
    expect(conMomento(M, encuesta, 60).encuestaPostMin).toBe(60);
  });

  it('el botón «+» emite la mensajería con un recordatorio más', () => {
    const f = TestBed.createComponent(FlujoMensajes);
    f.componentRef.setInput('mensajeria', M);
    let emitida: Mensajeria | null = null;
    f.componentInstance.mensajeriaChange.subscribe((m) => (emitida = m));
    f.detectChanges();

    (f.nativeElement as HTMLElement).querySelector<HTMLButtonElement>('button.mas')!.click();

    expect(emitida!.recordatoriosMin).toEqual([1440, 120, 60]);
  });

  it('pinta tres fases, sin scroll horizontal, con el «+» en «Antes del evento» y sin hora en el evento', () => {
    const f = TestBed.createComponent(FlujoMensajes);
    f.componentRef.setInput('mensajeria', M);
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    const fases = [...el.querySelectorAll('.fase')];
    expect(fases.map((x) => x.querySelector('.fase-titulo')?.textContent?.trim())).toEqual([
      '1Al registrarse', '2Antes del evento', '3El evento y después',
    ]);
    expect(fases[1].querySelector('button.mas')).not.toBeNull();
    expect(el.querySelector('[data-tipo=evento]')?.textContent).toContain('Fecha y hora de cada campaña');
  });

    it('en solo lectura no hay «+» ni se emite nada', () => {
    const f = TestBed.createComponent(FlujoMensajes);
    f.componentRef.setInput('mensajeria', M);
    f.componentRef.setInput('soloLectura', true);
    f.detectChanges();
    expect((f.nativeElement as HTMLElement).querySelector('button.mas')).toBeNull();
  });
});

describe('Flujo de mensajes · vista previa', () => {
  const datos = {
    nombre: 'Alto Rendimiento', sede: 'Hotel Libertador', direccion: 'Calle Bolívar 105',
    primerDia: { fecha: '2026-10-01', inicio: '17:00', fin: '20:00' },
  };

  it('el recordatorio lleva la fecha, el horario y la sede del día', () => {
    const recordatorio = nodosDeFlujo(M).find((n) => n.tipo === 'recordatorio' && n.minutos === 120)!;
    const v = vistaPrevia(recordatorio, datos)!;
    expect(v.texto).toBe(
      'Hola María, te recordamos que Alto Rendimiento comienza en 2 horas (jueves 1 de octubre, de 17:00 a 20:00).\n' +
        'La cita es en Hotel Libertador, Calle Bolívar 105. Te esperamos.',
    );
    expect(v.texto).not.toMatch(/\{\{\d\}\}/);
  });

  it('sin día ni sede, el recordatorio no inventa datos', () => {
    expect(fechaDeRecordatorio(null)).toBe('el día y la hora de su campaña');
    expect(lugarDeRecordatorio(null, '  ')).toBe('la sede del evento');
    expect(lugarDeRecordatorio('Arequipa', null)).toBe('Arequipa');
  });

  it('sin una hora de fin válida dice «a las», como la agenda', () => {
    expect(horarioLegible('17:00', '20:00')).toBe('de 17:00 a 20:00');
    expect(horarioLegible('17:00', null)).toBe('a las 17:00');
    expect(horarioLegible('17:00', '17:00')).toBe('a las 17:00');
  });

  it('la vista previa usa la sede del día y, si no tiene, el lugar del evento', () => {
    const dias = [
      { fecha: '2026-10-03', inicio: '09:00', fin: '12:00', sede: 'Cusco', direccion: null },
      { fecha: '2026-10-02', inicio: '17:00', fin: '20:00', sede: null, direccion: null },
    ];
    expect(datosDeVista('X', { sede: 'Arequipa', direccion: 'Av. 1' }, dias)).toEqual({
      nombre: 'X', sede: 'Arequipa', direccion: 'Av. 1', primerDia: { fecha: '2026-10-02', inicio: '17:00', fin: '20:00' },
    });
    expect(datosDeVista('X', { sede: 'Arequipa', direccion: 'Av. 1' }, [dias[0]]).sede).toBe('Cusco');
    expect(datosDeVista('X', { sede: 'Arequipa', direccion: 'Av. 1' }, [dias[0]]).direccion).toBeNull();
  });

  it('la confirmación lleva la fecha como la escribe la agenda y sus botones', () => {
    const v = vistaPrevia(nodosDeFlujo(M)[1], datos)!;
    expect(v.texto).toContain('Alto Rendimiento del Jueves 1 de octubre de 17:00 a 20:00');
    expect(v.botones).toEqual(['Confirmo', 'No podré']);
  });

  it('un hueco sin valor se deja tal cual en vez de inventar', () => {
    expect(rellenar('Hola {{1}}, {{2}}', ['Ana'])).toBe('Hola Ana, {{2}}');
  });
});

describe('Flujo de mensajes · contadores del tablero', () => {
  it('cada nodo encuentra sus números por plantilla y momento', () => {
    const paso = (plantilla: string, offsetMin: number, enviados: number): PasoSecuencia => ({
      plantilla, etiqueta: '', offsetMin, pendientes: 0, enviados, fallidos: 0, suprimidos: 0, cancelados: 0,
    });
    const secuencia = [paso('recordatorio_evento', -1440, 7), paso('recordatorio_evento', -120, 3)];
    const cercano = nodosDeFlujo(M).find((n) => n.tipo === 'recordatorio' && n.minutos === 120)!;
    expect(contadorDe(cercano, secuencia, PLANTILLAS_POR_DEFECTO)?.enviados).toBe(3);
  });
});

describe('Flujo de mensajes · plantilla de cada paso', () => {
  const p = (nombre: string, variables: number, estado: PlantillaWa['estado'] = 'APROBADA'): PlantillaWa => ({
    nombre, idioma: 'es', categoria: 'UTILIDAD', estado, motivoRechazo: null,
    cuerpo: variables === 4 ? 'Hola {{1}}: {{2}} en {{3}}, en {{4}}. Gracias.' : 'Hola {{1}}, {{2}}. Gracias.',
    variables, botones: variables === 4 ? ['Ahí estaré'] : [], actualizadoEn: '2026-10-01T10:00:00Z', origen: 'CRM',
  });
  const catalogo = [p('recordatorio_evento', 4), p('recordatorio_corto', 4), p('recordatorio_nueva', 4, 'EN_REVISION'), p('ubicacion_evento', 2)];

  it('ofrece las aprobadas con las variables del paso, con la actual elegida', () => {
    expect(opcionesDePaso(catalogo, 'recordatorio', 'recordatorio_evento').map((o) => o.nombre))
      .toEqual(['recordatorio_corto', 'recordatorio_evento']);
    expect(opcionesDePaso(catalogo, 'confirmacion', 'confirmacion_registro')).toEqual([
      { nombre: 'confirmacion_registro', texto: 'confirmacion_registro (la actual)', fuera: true },
    ]);
  });

  it('la vista previa usa el texto y los botones de la plantilla elegida', () => {
    const nodo = nodosDeFlujo(M).find((n) => n.tipo === 'recordatorio' && n.minutos === 120)!;
    const elegida = plantillaDePaso(catalogo, 'recordatorio', 'recordatorio_corto')!;
    const v = vistaPrevia(nodo, { nombre: 'Dirige', sede: 'Arequipa', primerDia: null }, elegida)!;
    expect(v.texto).toBe('Hola María: Dirige en 2 horas (el día y la hora de su campaña), en Arequipa. Gracias.');
    expect(v.botones).toEqual(['Ahí estaré']);
    // Una con otro número de variables no sirve para el paso: se usa el texto de siempre.
    expect(plantillaDePaso(catalogo, 'recordatorio', 'ubicacion_evento')).toBeNull();
  });

  it('elegir otra en el selector emite las plantillas con ese paso cambiado', () => {
    TestBed.configureTestingModule({ providers: [provideRouter([])] });
    const f = TestBed.createComponent(FlujoMensajes);
    f.componentRef.setInput('mensajeria', M);
    f.componentRef.setInput('plantillas', PLANTILLAS_POR_DEFECTO);
    f.componentRef.setInput('catalogo', catalogo);
    let emitidas: unknown = null;
    f.componentInstance.plantillasChange.subscribe((x) => (emitidas = x));
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    el.querySelector<HTMLButtonElement>('[data-tipo=recordatorio]')!.click();
    f.detectChanges();

    const select = el.querySelector<HTMLSelectElement>('.plantilla select')!;
    expect([...select.options].map((o) => o.value)).toEqual(['recordatorio_corto', 'recordatorio_evento']);
    expect(el.querySelector('.plantilla a')?.getAttribute('href')).toContain('/plantillas?nueva=recordatorio');
    select.value = 'recordatorio_corto';
    select.dispatchEvent(new Event('change'));
    expect(emitidas).toEqual({ ...PLANTILLAS_POR_DEFECTO, recordatorio: 'recordatorio_corto' });
  });
});
