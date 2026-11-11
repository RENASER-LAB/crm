import { Campana, ClavePaso, Medicion, Pasos, PixelesMeta, VarianteDetalle } from './campanas-api';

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

// ------------------------------------------------------------------ medición (specs/025)

export const PIXELES: PixelesMeta = {
  estado: 'OK',
  pixeles: [
    { id: '778440021931735', nombre: 'Pixel de Alto Rendimiento' },
    { id: '1556298582507183', nombre: 'Pixel de Alquimia y Experience' },
  ],
};

const disparadores = [
  { valor: 'entro', etiqueta: 'Al entrar a la página', disponible: true },
  { valor: 'bajo:25', etiqueta: 'Al bajar un cuarto de la página', disponible: true },
  { valor: 'bajo:50', etiqueta: 'Al bajar a la mitad', disponible: true },
  { valor: 'bajo:75', etiqueta: 'Al bajar tres cuartos', disponible: true },
  { valor: 'bajo:100', etiqueta: 'Al llegar al final', disponible: true },
  { valor: 'seccion:inicio', etiqueta: 'Al ver «Reserva tu lugar gratis»', disponible: true },
  { valor: 'clic:registro', etiqueta: 'Al tocar un botón que lleva al formulario', disponible: true },
  { valor: 'clic:whatsapp', etiqueta: 'Al tocar WhatsApp', disponible: true },
  { valor: 'clic:pago', etiqueta: 'Al tocar pagar', disponible: false, motivo: 'Esta página no tiene enlace de pago: elige otro momento.' },
  { valor: 'formulario', etiqueta: 'Al empezar a llenar el formulario', disponible: true },
  { valor: 'registro', etiqueta: 'Al inscribirse (lo confirma el CRM)', disponible: true },
];

/** La medición de una landing subida, con el Pixel en su página y cinco etapas guardadas (la de la maqueta). */
export function medicionDePrueba(cambios: Partial<Medicion> = {}): Medicion {
  const e = (orden: number, nombre: string, disparador: string, clave: string, conDatos = true) =>
    ({ nombre, disparador, orden, evento: `Etapa_Mujeres_Imperios_${clave}`, conDatos });
  return {
    tipo: 'SUBIDA', configurada: true, pixelesDelHtml: ['778440021931735'], eventosEstandar: ['PageView'],
    pixelId: '778440021931735', pixelDelHtml: true, pixelNombre: 'Pixel de Alto Rendimiento', prefijo: 'Mujeres_Imperios',
    etapas: [e(1, 'Entró', 'entro', 'Entro'), e(2, 'Bajó a la mitad', 'bajo:50', 'Bajo_A_La_Mitad'),
      e(3, 'Empezó formulario', 'formulario', 'Empezo_Formulario'), e(4, 'Se registró', 'registro', 'Se_Registro'),
      e(5, 'Tocó WhatsApp', 'clic:whatsapp', 'Toco_WhatsApp')],
    disparadores, secciones: [{ id: 'inicio', titulo: 'Reserva tu lugar gratis' }],
    enlaces: { whatsapp: 1, pago: 0, registro: 1 },
    publicada: { dominio: 'renaser.systeme.io', ruta: '/mujeres-que-crean-imperios', pixeles: ['778440021931735'], ultimaVisita: new Date(Date.now() - 3 * 60_000).toISOString() },
    revision: 2, version: 1, generador: null,
    ...cambios,
  };
}

export function generadorDePrueba(modo: 'real' | 'prueba' | null): Medicion {
  const etapas = ['Entró', 'Vio ponentes', 'Vio precios', 'Empezó formulario', 'Se registró', 'Tocó pagar']
    .map((nombre, i) => ({ nombre, disparador: 'entro', orden: i + 1, evento: `Etapa_Crea_Reino_${nombre.normalize('NFD').replace(/[̀-ͯ]/g, '').replace(/ /g, '_')}` }));
  return {
    tipo: 'GENERADOR', configurada: modo !== null, pixelesDelHtml: [], eventosEstandar: [],
    pixelId: modo ? '778440021931735' : null, pixelDelHtml: false, pixelNombre: 'Pixel de Alto Rendimiento',
    prefijo: modo ? 'Crea_Reino' : null, etapas: modo ? etapas : [], disparadores: [], secciones: [], publicada: null,
    version: 1, generador: modo ? { pixelId: '778440021931735', modo, prefijo: 'Crea_Reino', etapas } : null,
  };
}

const CLAVES_PASO: ClavePaso[] = ['PAGINA', 'REVISION', 'MEDICION', 'DIRECCION', 'APROBAR', 'COMPROBAR'];
const NOTAS_HECHO = ['Código pegado', 'Todo coincide', 'Landings Renaser · 4 etapas', 'Dominio habilitado', 'Aprobada', 'Publicada'];

/**
 * Los seis pasos de una landing de Systeme.io que va en el paso `actual` (spec 033): los anteriores hechos, los
 * siguientes bloqueados. Con `actual` 7 están todos hechos.
 */
export function pasosDePrueba(actual: number, cambios: Partial<Pasos> = {}): Pasos {
  const titulos = ['Página', 'Revisión', 'Medición', 'Dirección', 'Aprobar', 'Comprobar'];
  return {
    varianteId: 'v1',
    origen: 'SUBIDA',
    estado: actual <= 5 ? 'PREPARANDO' : actual === 6 ? 'APROBADA' : 'PUBLICADA',
    etiqueta: actual <= 5 ? `Paso ${actual} de 6` : actual === 6 ? 'Aprobada · falta comprobar' : 'Publicada',
    pasoActual: Math.min(actual, 6),
    pasos: titulos.map((titulo, i) => {
      const n = i + 1;
      const estado = n < actual ? 'HECHO' : n === actual ? 'ACTUAL' : 'BLOQUEADO';
      return {
        n,
        clave: CLAVES_PASO[i],
        titulo,
        estado,
        nota: estado === 'HECHO' ? NOTAS_HECHO[i] : estado === 'ACTUAL' ? 'Toca ahora' : `Después del paso ${n - 1}`,
      };
    }),
    direccion: actual > 4
      ? { modo: 'OTRA_WEB', direccion: 'https://renaser.systeme.io/arequipa-ig', dominio: 'renaser.systeme.io', habilitado: true, link: null }
      : { modo: null, direccion: null, dominio: null, habilitado: null, link: null },
    comprobaciones: [
      { clave: 'ABRIO', ok: actual > 6, titulo: 'Se abrió en renaser.systeme.io', detalle: actual > 6 ? 'Visto hace 1 min' : 'Falta: abrir la página desde aquí' },
      { clave: 'META', ok: actual > 6, titulo: 'Meta recibió «Entró» con Landings Renaser', detalle: actual > 6 ? 'Lo marcó una persona' : 'Falta: míralo en Meta' },
      { clave: 'PRUEBA', ok: actual > 6, titulo: 'Una inscripción de prueba llegó al CRM', detalle: actual > 6 ? 'No cuenta en los números' : 'Falta: una inscripción de prueba · Llena el formulario de la página que abriste' },
    ],
    publicadaAntes: false,
    publicadaEn: actual > 6 ? '2026-11-11T15:00:00Z' : null,
    aprobadaEn: actual > 5 ? '2026-11-11T14:00:00Z' : null,
    ...cambios,
  };
}
