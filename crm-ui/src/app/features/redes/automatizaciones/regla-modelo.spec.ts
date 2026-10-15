import { describe, expect, it } from 'vitest';
import { CuentaAuto, Regla } from '../../../core/redes-auto/tipos';
import {
  FORMULARIO_VACIO,
  FormularioRegla,
  aCuerpo,
  aFormulario,
  dondeAplica,
  listaDesde,
  resumenDeReglaDisparo,
  validar,
  variacionesDesde,
  vistaPrevia,
} from './regla-modelo';

const BUENO: FormularioRegla = {
  ...FORMULARIO_VACIO,
  cuenta: 'c1',
  publicacion: 'm1',
  publicacionTitulo: 'Reel del 12/10',
  palabras: 'Catálogo, PRECIO, catalogo',
  excluir: 'no quiero',
  variaciones: 'Te escribimos por privado\nRevisa tus mensajes',
  mensaje: 'Hola, aquí tienes el catálogo',
  botonTitulo: 'Ir a WhatsApp',
  campana: 'camp-1',
  etiqueta: 'reel-catalogo',
};

describe('regla-modelo', () => {
  it('separa palabras por comas y renglones, sin repetir aunque cambien tildes o mayúsculas', () => {
    expect(listaDesde('Catálogo, PRECIO;\ncatalogo ,  info  extra')).toEqual(['Catálogo', 'PRECIO', 'info extra']);
    expect(listaDesde('  ,, ')).toEqual([]);
  });

  it('las respuestas públicas van una por renglón y pueden llevar comas', () => {
    expect(variacionesDesde('Hola, te escribimos\n\nHola, te escribimos\n  Revisa tu bandeja ')).toEqual([
      'Hola, te escribimos',
      'Revisa tu bandeja',
    ]);
  });

  it('un formulario completo se puede guardar', () => {
    expect(validar(BUENO)).toEqual({});
  });

  it('pide en llano lo que falta', () => {
    const e = validar({ ...FORMULARIO_VACIO });
    expect(e.cuenta).toContain('Elige la cuenta');
    expect(e.palabras).toContain('al menos una palabra');
    expect(e.variaciones).toContain('respuesta pública');
    expect(e.mensaje).toContain('mensaje privado');
  });

  it('no deja pasar más de diez respuestas, botones largos ni enlaces sin https', () => {
    const once = Array.from({ length: 11 }, (_, i) => `Respuesta ${i}`).join('\n');
    expect(validar({ ...BUENO, variaciones: once }).variaciones).toContain('máximo 10');
    expect(validar({ ...BUENO, botonTitulo: 'Un botón con un título demasiado largo' }).botonTitulo).toContain('20');
    expect(validar({ ...BUENO, botonDestino: 'URL', botonUrl: 'http://x.pe' }).botonUrl).toContain('https://');
    expect(validar({ ...BUENO, botonDestino: 'URL', botonUrl: 'https://x.pe/a' }).botonUrl).toBeUndefined();
  });

  it('exige hacer algo: responder en público o mandar mensaje', () => {
    const e = validar({ ...BUENO, responderEnPublico: false, mandarMensaje: false });
    expect(e.acciones).toContain('Elige al menos una cosa');
  });

  it('avisa si la cuenta no tiene la capacidad que la regla necesita', () => {
    const cuenta: CuentaAuto = { id: 'c1', red: 'instagram', usuario: 'renaser', estado: 'ACTIVA', capacidades: { respuesta_publica: false } };
    expect(validar(BUENO, [cuenta]).variaciones).toContain('no permite responder en público');
  });

  it('arma el cuerpo del contrato y vuelve al mismo formulario', () => {
    const cuerpo = aCuerpo(BUENO, 50);
    expect(cuerpo).toMatchObject({
      cuenta_id: 'c1',
      alcance: 'PUBLICACION',
      publicacion_externa: 'm1',
      disparador: 'PALABRA_EN_COMENTARIO',
      parametros: { palabras: ['Catálogo', 'PRECIO'], modo: 'PALABRA_EXACTA', excluir: ['no quiero'] },
      prioridad: 50,
      campana_id: 'camp-1',
      etiqueta: 'reel-catalogo',
      variaciones: ['Te escribimos por privado', 'Revisa tus mensajes'],
      activa: true,
    });
    expect(cuerpo.acciones.map((a) => a.tipo)).toEqual(['RESPONDER_PUBLICO', 'ENVIAR_DM', 'ETIQUETAR']);
    const dm = cuerpo.acciones[1];
    expect(dm.tipo === 'ENVIAR_DM' && dm.boton).toEqual({ titulo: 'Ir a WhatsApp', destino: 'WHATSAPP', url: null });

    const regla: Regla = { ...cuerpo, id: 'r1', campana_nombre: 'Octubre' };
    const vuelta = aFormulario(regla);
    expect(vuelta.palabras).toBe('Catálogo, PRECIO');
    expect(vuelta.mensaje).toBe('Hola, aquí tienes el catálogo');
    expect(vuelta.botonTitulo).toBe('Ir a WhatsApp');
    expect(vuelta.responderEnPublico).toBe(true);
  });

  it('«próximo reel» y «todas» no mandan publicación', () => {
    const c = aCuerpo({ ...BUENO, alcance: 'PROXIMO' });
    expect(c.alcance).toBe('PROXIMO');
    expect(c.publicacion_externa).toBeNull();
  });

  it('sin respuesta pública no manda variaciones', () => {
    expect(aCuerpo({ ...BUENO, responderEnPublico: false }).variaciones).toEqual([]);
  });

  it('dice dónde aplica y qué dispara en palabras', () => {
    expect(dondeAplica({ alcance: 'PROXIMO', publicacion_titulo: null })).toBe('El próximo reel que publique');
    expect(dondeAplica({ alcance: 'PUBLICACION', publicacion_titulo: 'Reel del 12/10' })).toBe('Reel del 12/10');
    expect(resumenDeReglaDisparo({ disparador: 'PALABRA_EN_COMENTARIO', parametros: { palabras: ['catálogo', 'precio'], modo: 'CONTIENE', excluir: [] } })).toBe('«catálogo», «precio»');
  });

  it('la vista previa usa la primera palabra y la primera respuesta', () => {
    const v = vistaPrevia(BUENO);
    expect(v.comentario).toBe('CATÁLOGO');
    expect(v.respuestaPublica).toBe('Te escribimos por privado');
    expect(v.mensajePrivado).toContain('catálogo');
    expect(v.boton).toBe('Ir a WhatsApp');
  });
});
