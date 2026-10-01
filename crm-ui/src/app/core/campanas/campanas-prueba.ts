import { Campana, VarianteDetalle } from './campanas-api';

/** Datos de prueba de los specs de campañas (no los usa la aplicación). */
export function varianteDePrueba(cambios: Partial<VarianteDetalle> = {}): VarianteDetalle {
  return {
    id: 'v1',
    campanaId: 'c1',
    nombre: 'Hero negro',
    codigo: '7k2m9qxa',
    estado: 'ACTIVA',
    etiqueta: 'Lista para aprobar',
    versionVigente: 1,
    versionAprobada: null,
    hallazgosAbiertos: 0,
    saludoWa: null,
    endpointRegistro: 'https://crm.renaser.pe/api/intake',
    versiones: [{ numero: 1, bytes: 900_000, sha256: 'a'.repeat(64), subidoPor: 'mili', subidoEn: '2026-09-30T15:00:00Z' }],
    revision: { estado: 'SIN_HALLAZGOS', version: 1, motor: 'DETERMINISTA+IA', error: null, hallazgos: [] },
    opciones: ['Miércoles 16', 'Jueves 17'],
    mapeo: [
      { etiqueta: 'Miércoles 16', diaEventoId: 'd16', confirmado: true, confianza: 1 },
      { etiqueta: 'Jueves 17', diaEventoId: 'd17', confirmado: true, confianza: 1 },
    ],
    diasEvento: [
      { id: 'd16', fecha: '2026-09-16', inicio: '19:00' },
      { id: 'd17', fecha: '2026-09-17', inicio: '19:00' },
    ],
    ...cambios,
  };
}

export function campanaDePrueba(cambios: Partial<Campana> = {}): Campana {
  return {
    id: 'c1',
    eventoId: 'e1',
    diaEventoId: 'd16',
    dias: [
      {
        id: 'd16', fecha: '2026-09-16', inicio: '19:00', fin: '22:00', inscritos: 3,
        sede: 'Hotel Libertador', direccion: 'Calle Bolívar 105', mapsUrl: 'https://maps.app.goo.gl/abc',
      },
    ],
    nombre: 'Riqueza · Mié 16',
    codigo: 'q8w7e6r5',
    estado: 'ACTIVA',
    rutaActiva: false,
    rutaRespuestas: 0,
    inscripcionWhatsappDelEvento: true,
    saludoWa: null,
    variantes: [
      {
        id: 'v1', nombre: 'Hero negro', codigo: '7k2m9qxa', estado: 'ACTIVA', etiqueta: 'Con hallazgos',
        versionVigente: 2, versionAprobada: null, hallazgosAbiertos: 2, saludoWa: null,
      },
    ],
    ...cambios,
  };
}
