import {
  DetalleCuenta,
  DetalleFormato,
  EstadoLectura,
  Explicacion,
  FilaCuenta,
  Medida,
  Publicacion,
  Tablero,
} from '../../core/analisis-contenido/modelos';

/** Datos de ejemplo para las pruebas de las pantallas de análisis de contenido (spec 050). */
export const medida = (valor: number | null, muestra = 10, muestraChica = false): Medida => ({
  valor,
  muestra,
  muestraChica,
});

export const lectura = (extra: Partial<EstadoLectura> = {}): EstadoLectura => ({
  enCurso: false,
  ultimaCompleta: '2026-12-14T11:00:00Z',
  fallos: [],
  ...extra,
});

export function fila(extra: Partial<FilaCuenta> = {}): FilaCuenta {
  return {
    red: 'INSTAGRAM',
    cuentaId: '17841400000000001',
    nombre: '@cuenta_uno',
    marca: { id: 'm1', nombre: 'Renaser' },
    seguidores: 12400,
    publicaciones: 64,
    interesVideo: medida(3.1),
    interesFlyer: medida(2),
    alcanceVideo: medida(900),
    alcanceFlyer: medida(150),
    diasSinPublicar: 2,
    ...extra,
  };
}

export function tablero(extra: Partial<Tablero> = {}): Tablero {
  return {
    dias: 365,
    lectura: lectura(),
    cuentas: [
      fila(),
      fila({ cuentaId: '2', nombre: '@cuenta_dos', seguidores: 3250, publicaciones: 41, interesVideo: medida(2.2), interesFlyer: medida(2.6), alcanceVideo: medida(410), alcanceFlyer: medida(190), diasSinPublicar: 12, marca: { id: 'm2', nombre: 'Escuela' } }),
      fila({ cuentaId: '3', nombre: '@cuenta_tres', seguidores: 86, publicaciones: 9, interesVideo: medida(null, 0), interesFlyer: medida(1.4, 4, true), alcanceVideo: medida(null, 0), alcanceFlyer: medida(38, 4, true), diasSinPublicar: 44, marca: null }),
      fila({ red: 'FACEBOOK', cuentaId: 'p1', nombre: 'Página uno', seguidores: 8900, publicaciones: 52, interesVideo: medida(1.2), interesFlyer: medida(0.8), alcanceVideo: medida(640), alcanceFlyer: medida(210), diasSinPublicar: 1 }),
    ],
    ...extra,
  };
}

export function publicacion(extra: Partial<Publicacion> = {}): Publicacion {
  return {
    id: 'p-1',
    formato: 'FLYER',
    tipo: 'CARRUSEL',
    publicadaEn: '2026-11-12T15:00:00Z',
    primeraLinea: '5 señales de que necesitas un descanso',
    enlace: 'https://www.instagram.com/p/X/',
    imagen: 'https://scontent.cdninstagram.com/a.jpg',
    interes: 5,
    vecesLoNormal: 2.5,
    alcance: 200,
    vistas: 260,
    guardados: 6,
    compartidos: 3,
    comentarios: 1,
    multiploVistas: null,
    salida3s: null,
    segundosVistos: null,
    reciente: false,
    pocaGente: false,
    yaNoEsta: false,
    ...extra,
  };
}

export function reel(extra: Partial<Publicacion> = {}): Publicacion {
  return publicacion({
    id: 'r-1',
    formato: 'VIDEO',
    tipo: 'REEL',
    primeraLinea: 'Tres señales de ansiedad',
    multiploVistas: 2,
    salida3s: 45,
    segundosVistos: 5.2,
    ...extra,
  });
}

export function detalleFormato(extra: Partial<DetalleFormato> = {}): DetalleFormato {
  const mejores = [
    publicacion(),
    publicacion({ id: 'p-2', primeraLinea: 'Lo que nadie dice de la ansiedad', interes: 4, vecesLoNormal: 2, alcance: 450, guardados: 10, compartidos: 6, comentarios: 2 }),
    publicacion({ id: 'p-3', tipo: 'IMAGEN', primeraLinea: '3 preguntas antes de renunciar', interes: 3, vecesLoNormal: 1.5, alcance: 400 }),
  ];
  const peores = [
    publicacion({ id: 'p-4', tipo: 'IMAGEN', primeraLinea: 'Últimos cupos para el taller', interes: 0.8, vecesLoNormal: 0.4, alcance: 250, guardados: 2, compartidos: 0, comentarios: 0 }),
    publicacion({ id: 'p-5', tipo: 'IMAGEN', primeraLinea: '¡Feliz día del psicólogo!', interes: 0.7, vecesLoNormal: 0.35, alcance: 300 }),
    publicacion({ id: 'p-6', tipo: 'IMAGEN', primeraLinea: 'Inscríbete hoy', interes: 0.4, vecesLoNormal: 0.2, alcance: 500 }),
  ];
  return {
    formato: 'FLYER',
    publicaciones: 36,
    interes: medida(2, 36),
    alcance: medida(150, 36),
    mejores,
    peores,
    todas: [...mejores, ...peores, publicacion({ id: 'p-7', primeraLinea: 'Sin cifra', interes: null, vecesLoNormal: null, alcance: null })],
    sePuedeExplicar: true,
    ...extra,
  };
}

export function detalle(extra: Partial<DetalleCuenta> = {}): DetalleCuenta {
  const reels = [reel(), reel({ id: 'r-2', primeraLinea: 'Un reel flojo', interes: 0.5, vecesLoNormal: 0.2, salida3s: 80, multiploVistas: 0.4 })];
  return {
    dias: 365,
    lectura: lectura(),
    cuenta: fila(),
    vecesVideoSobreFlyer: 6,
    formatos: [
      detalleFormato({ formato: 'VIDEO', publicaciones: 28, interes: medida(3.1, 28), alcance: medida(900, 28), mejores: [reels[0]], peores: [reels[1]], todas: reels }),
      detalleFormato(),
    ],
    ritmo: { porSemana: 1.2, huecoMasLargoDias: 19, diasSinPublicar: 2, diaConMas: null },
    evolucion: [
      { mes: '2026-09', reels: 4, medianaVistas: 800 },
      { mes: '2026-10', reels: 0, medianaVistas: null },
      { mes: '2026-11', reels: 6, medianaVistas: 1100 },
    ],
    ...extra,
  };
}

export function explicacion(extra: Partial<Explicacion> = {}): Explicacion {
  return {
    id: 'e1',
    formato: 'FLYER',
    dias: 365,
    estado: 'LISTA',
    motivo: null,
    generadaEn: '2026-12-14T14:30:00Z',
    publicaciones: 6,
    imagenesVistas: 6,
    mejores: [{ texto: 'Enseñan algo que la persona puede guardar.', publicacionIds: ['p-1'] }],
    peores: [{ texto: 'Solo piden inscribirse o saludan por una fecha.', publicacionIds: ['p-6', 'p-5'] }],
    acciones: [
      { texto: 'Anunciar el taller con una lista útil y la inscripción al final.', publicacionIds: ['p-1'] },
      { texto: 'Usar carrusel para los temas que enseñan.', publicacionIds: [] },
    ],
    suposiciones: ['El texto grande de la portada ayudaría a que se detengan. Las cifras no lo prueban.'],
    ...extra,
  };
}
