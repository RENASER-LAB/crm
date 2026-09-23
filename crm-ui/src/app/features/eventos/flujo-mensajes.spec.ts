import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { MENSAJERIA_POR_DEFECTO, Mensajeria, PasoSecuencia } from '../../core/eventos/gestion-eventos';
import {
  FlujoMensajes,
  PLANTILLAS_POR_DEFECTO,
  conMomento,
  conRecordatorio,
  contadorDe,
  nodosDeFlujo,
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
      'El evento · ',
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

  it('en solo lectura no hay «+» ni se emite nada', () => {
    const f = TestBed.createComponent(FlujoMensajes);
    f.componentRef.setInput('mensajeria', M);
    f.componentRef.setInput('soloLectura', true);
    f.detectChanges();
    expect((f.nativeElement as HTMLElement).querySelector('button.mas')).toBeNull();
  });
});

describe('Flujo de mensajes · vista previa', () => {
  const datos = { nombre: 'Alto Rendimiento', sede: 'Arequipa', primerDia: { fecha: '2026-09-24', inicio: '17:00', fin: '21:00' } };

  it('rellena {{1}}..{{4}} del recordatorio con los datos del evento', () => {
    const recordatorio = nodosDeFlujo(M).find((n) => n.tipo === 'recordatorio' && n.minutos === 120)!;
    const v = vistaPrevia(recordatorio, datos)!;
    expect(v.texto).toBe('Hola María, te recordamos que Alto Rendimiento comienza en 2 horas.\nLa cita es en Arequipa. Te esperamos.');
    expect(v.texto).not.toMatch(/\{\{\d\}\}/);
  });

  it('la confirmación lleva la fecha como la escribe la agenda y sus botones', () => {
    const v = vistaPrevia(nodosDeFlujo(M)[1], datos)!;
    expect(v.texto).toContain('Alto Rendimiento del Jueves 24 de setiembre a las 17:00');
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
