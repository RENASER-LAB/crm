import { describe, expect, it } from 'vitest';
import { ConversationList } from './conversation-list';

/**
 * Lo que la vista decide por su cuenta sobre un mensaje.
 *
 * La traducción de estados ya NO vive aquí: se hace en el backend, en un único sitio. Antes
 * había un mapa local que hablaba de `ENCOLADO`, `ENTREGADO` y `LEIDO`, palabras que el backend
 * nunca escribió —los estados reales son los del webhook de Meta— así que ninguna coincidía y
 * todas caían al `toLowerCase()` de respaldo. Estas pruebas cubren lo que queda: distinguir un
 * envío que no salió y leer los parámetros guardados.
 */
describe('ConversationList · lo que decide la vista', () => {
  class Vista extends ConversationList {
    public esFallido(m: unknown): boolean {
      return this.fallido(m as never);
    }

    public verParametros(params: string): string {
      return this.parametros(params);
    }
  }

  const vista = () => Object.create(Vista.prototype) as Vista;

  const mensaje = (direccion: string, estado: string | null) => ({ direccion, estado });

  describe('un envío que no salió se marca como tal', () => {
    it.each(['FAILED', 'RECHAZADO', 'SUPRIMIDO'])('%s es fallido', (estado) => {
      expect(vista().esFallido(mensaje('SALIENTE', estado))).toBe(true);
    });

    it.each(['ACEPTADO', 'SENT', 'DELIVERED', 'READ', 'DIFERIDO', null])(
      '%s no lo es',
      (estado) => {
        expect(vista().esFallido(mensaje('SALIENTE', estado))).toBe(false);
      },
    );

    it('un entrante nunca es un envío fallido, diga lo que diga su estado', () => {
      expect(vista().esFallido(mensaje('ENTRANTE', 'FAILED'))).toBe(false);
    });
  });

  describe('parámetros de la plantilla', () => {
    it('une los valores con los que se mandó', () => {
      expect(vista().verParametros('["Ana Quispe","Dirige tu Vida"]')).toBe(
        'Ana Quispe · Dirige tu Vida',
      );
    });

    it('si no es JSON se enseña crudo, sin romper la conversación', () => {
      expect(vista().verParametros('no es json')).toBe('no es json');
    });

    it('un JSON que no es una lista tampoco se inventa un formato', () => {
      expect(vista().verParametros('{"a":1}')).toBe('{"a":1}');
    });
  });
});
