import { describe, expect, it } from 'vitest';
import {
  avisoMenosDe48Horas,
  fechaDePublicacion,
  menosDe48Horas,
  textoAvisoFicha,
  textoDeCifra,
  textoNoDisponible,
  tiempoLegible,
} from './ficha';
import { Motivo } from './redes-api';

/** El formato de la ficha de una publicación (specs/008, T016). */
describe('formato de la ficha', () => {
  describe('«No disponible» por motivo (data-model)', () => {
    it('cada motivo tiene su texto', () => {
      const textos: Record<Motivo, string> = {
        TIPO: 'No disponible para este tipo',
        RED: 'No disponible en Facebook',
        ANTIGUEDAD: 'Meta ya no guarda sus estadísticas',
        PERMISO: 'Falta un permiso',
        MINIMO_PERSONAS: 'Meta solo lo da desde 100 personas',
        FALLO_META: 'Meta no la dio',
        COMPARTIDA: 'Meta no da cifras de publicaciones compartidas',
        PERIODO: 'No disponible para este periodo',
        SIN_DATO: 'Meta no da este dato para esta publicación',
        SIN_CONFIRMAR: 'No disponible por ahora',
      };
      for (const [motivo, texto] of Object.entries(textos)) {
        expect(textoNoDisponible(motivo as Motivo)).toBe(texto);
      }
    });

    it('la red y el ámbito cambian el texto donde toca', () => {
      expect(textoNoDisponible('RED', { red: 'INSTAGRAM' })).toBe('No disponible en Instagram');
      expect(textoNoDisponible('SIN_DATO', { ambito: 'pagina' })).toBe(
        'Meta no da este dato para esta página',
      );
    });

    it('el detalle del servidor va entre paréntesis; uno en blanco no', () => {
      expect(textoNoDisponible('FALLO_META', { detalle: 'límite de uso' })).toBe(
        'Meta no la dio (límite de uso)',
      );
      expect(textoNoDisponible('PERMISO', { detalle: 'estadísticas de la página' })).toBe(
        'Falta un permiso (estadísticas de la página)',
      );
      expect(textoNoDisponible('TIPO', { detalle: '  ' })).toBe('No disponible para este tipo');
    });
  });

  describe('lo que pinta una cifra', () => {
    it('un valor, con su unidad; el 0 que Meta dio es 0', () => {
      expect(textoDeCifra({ valor: 12480 })).toBe('12,480');
      expect(textoDeCifra({ valor: 0 })).toBe('0');
      expect(textoDeCifra({ valor: 7350 }, 'tiempo')).toBe('7.4 s');
      expect(textoDeCifra({ valor: 83.3 }, 'porcentaje')).toBe('83.3%');
    });

    it('sin valor, el motivo con su detalle: nunca un 0', () => {
      expect(textoDeCifra({ motivo: 'TIPO' })).toBe('No disponible para este tipo');
      expect(textoDeCifra({ motivo: 'FALLO_META', detalle: 'Meta no respondió' })).toBe(
        'Meta no la dio (Meta no respondió)',
      );
      expect(textoDeCifra({ motivo: 'SIN_DATO' }, 'numero', { ambito: 'pagina' })).toBe(
        'Meta no da este dato para esta página',
      );
    });

    it('una cifra que falta del todo es «—»', () => {
      expect(textoDeCifra(undefined)).toBe('—');
      expect(textoDeCifra(null, 'tiempo')).toBe('—');
      expect(textoDeCifra({})).toBe('—');
    });
  });

  describe('tiempos de Meta (milisegundos) en segundos o minutos', () => {
    it('por debajo de 10 s, con un decimal', () => {
      expect(tiempoLegible(0)).toBe('0 s');
      expect(tiempoLegible(7350)).toBe('7.4 s');
      expect(tiempoLegible(9000)).toBe('9 s');
    });

    it('segundos enteros hasta el minuto, y el redondeo no deja «60 s»', () => {
      expect(tiempoLegible(9960)).toBe('10 s');
      expect(tiempoLegible(12_400)).toBe('12 s');
      expect(tiempoLegible(59_600)).toBe('1 min');
    });

    it('minutos con sus segundos, y horas con sus minutos', () => {
      expect(tiempoLegible(200_000)).toBe('3 min 20 s');
      expect(tiempoLegible(180_000)).toBe('3 min');
      expect(tiempoLegible(7_500_000)).toBe('2 h 5 min');
      expect(tiempoLegible(3_600_000)).toBe('1 h');
      expect(tiempoLegible(4_500_000_000)).toBe('1,250 h');
    });

    it('sin tiempo, o con uno que no lo es, «—»', () => {
      expect(tiempoLegible(null)).toBe('—');
      expect(tiempoLegible(undefined)).toBe('—');
      expect(tiempoLegible(Number.NaN)).toBe('—');
      expect(tiempoLegible(-5)).toBe('—');
    });
  });

  describe('el aviso de menos de 48 horas (FR-008)', () => {
    const ahora = new Date('2026-10-12T15:00:00Z');

    it('antes de 48 horas avisa; desde las 48 no', () => {
      expect(menosDe48Horas('2026-10-11T15:00:00Z', ahora)).toBe(true);
      expect(menosDe48Horas('2026-10-10T15:00:01Z', ahora)).toBe(true);
      expect(menosDe48Horas('2026-10-10T15:00:00Z', ahora)).toBe(false);
      expect(menosDe48Horas('2026-09-01T15:00:00Z', ahora)).toBe(false);
    });

    it('una fecha del futuro cuenta como reciente; sin fecha, sin aviso', () => {
      expect(menosDe48Horas('2026-10-12T16:00:00Z', ahora)).toBe(true);
      expect(menosDe48Horas(null, ahora)).toBe(false);
      expect(menosDe48Horas('no es una fecha', ahora)).toBe(false);
    });

    it('el texto del aviso, o nulo', () => {
      expect(avisoMenosDe48Horas('2026-10-12T10:00:00Z', ahora)).toContain('hasta 48 horas');
      expect(avisoMenosDe48Horas('2026-10-01T10:00:00Z', ahora)).toBeNull();
    });
  });

  describe('la fecha y hora de publicación, en Lima', () => {
    it('con el mes en letras y la hora de Lima, no la de UTC', () => {
      // 12:30 UTC son las 7:30 de la mañana en Lima (UTC−5).
      expect(fechaDePublicacion('2026-10-01T12:30:00Z')).toMatch(
        /^1 de octubre de 2026(,| a las) 7:30\s?a\.\s?m\.$/,
      );
      // 04:30 UTC del 11 es todavía el 10 en Lima.
      expect(fechaDePublicacion('2026-10-11T04:30:00Z')).toMatch(/^10 de octubre de 2026/);
    });

    it('sin fecha, «—»', () => {
      expect(fechaDePublicacion(null)).toBe('—');
      expect(fechaDePublicacion('nada')).toBe('—');
    });
  });

  describe('los avisos de la ficha (T023)', () => {
    it('cada aviso tiene su línea; uno desconocido no se pinta', () => {
      expect(textoAvisoFicha('ANTIGUA_SIN_ESTADISTICAS')).toContain(
        'Meta ya no guarda las estadísticas',
      );
      expect(textoAvisoFicha('ME_GUSTA_OCULTOS')).toContain('ocultó los me gusta');
      expect(textoAvisoFicha('IMAGEN_NO_DISPONIBLE')).toContain('no da la imagen');
      expect(textoAvisoFicha('COMPARTIDA')).toContain('compartida de otra página');
      expect(textoAvisoFicha('SIN_PERMISO_ESTADISTICAS')).toContain('permiso de estadísticas');
      expect(textoAvisoFicha('REEL_SIN_PERMISO_DE_GESTION')).toContain('solo lectura');
      expect(textoAvisoFicha('OTRO' as never)).toBeNull();
    });
  });
});
