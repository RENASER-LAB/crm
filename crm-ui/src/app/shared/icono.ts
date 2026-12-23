import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';

/**
 * Iconos de la consola: SVG en línea, un solo trazo (1.75) y esquinas redondas.
 * Sin fuente de iconos ni librería: son pocos, pesan nada y se tiñen con `currentColor`.
 * Siempre decorativos (`aria-hidden`): el texto de al lado es el que se lee.
 */

const c = (cx: number, cy: number, r: number) =>
  `M${cx - r} ${cy}a${r} ${r} 0 1 0 ${2 * r} 0a${r} ${r} 0 1 0 ${-2 * r} 0`;

const TRAZOS = {
  inicio: ['M4 10.5 12 4l8 6.5V19a1.5 1.5 0 0 1-1.5 1.5H15v-6H9v6H5.5A1.5 1.5 0 0 1 4 19z'],
  conversaciones: [
    'M5.5 4.5h13A1.5 1.5 0 0 1 20 6v9.5a1.5 1.5 0 0 1-1.5 1.5H11l-4.5 3.5V17h-1A1.5 1.5 0 0 1 4 15.5V6a1.5 1.5 0 0 1 1.5-1.5z',
    'M8 9h8M8 12.5h5',
  ],
  asistentes: [
    c(9, 8, 3.2),
    'M3.5 19.5c.6-3.2 2.9-5 5.5-5s4.9 1.8 5.5 5',
    c(16.5, 9, 2.4),
    'M16 14.6c2.3-.2 4 1.3 4.5 4.4',
  ],
  contactos: [
    'M6.5 3.5h11A1.5 1.5 0 0 1 19 5v14a1.5 1.5 0 0 1-1.5 1.5h-11A1.5 1.5 0 0 1 5 19V5a1.5 1.5 0 0 1 1.5-1.5z',
    c(12, 10, 2.5),
    'M8.5 16.5c.5-2 1.9-3 3.5-3s3 1 3.5 3',
    'M3.5 7.5H5M3.5 12H5M3.5 16.5H5',
  ],
  oportunidades: ['M4.5 4.5h4v15h-4zM10 4.5h4v10h-4zM15.5 4.5h4v6h-4z'],
  interesados: [
    'M12 3.5c.6 3 4.5 5 4.5 9.8a4.5 4.5 0 0 1-9 0c0-2.4 1.4-3.6 2-5 .8 1.2 1.3 2 2.2 2.2.3-2.2.1-4.6.3-7z',
  ],
  eventos: [
    'M5.5 5.5h13a1.5 1.5 0 0 1 1.5 1.5v11.5a1.5 1.5 0 0 1-1.5 1.5h-13A1.5 1.5 0 0 1 4 18.5V7a1.5 1.5 0 0 1 1.5-1.5z',
    'M4 10h16M8.5 3.5v4M15.5 3.5v4',
  ],
  escaner: [
    'M4 8.5V5.5A1.5 1.5 0 0 1 5.5 4h3M15.5 4h3A1.5 1.5 0 0 1 20 5.5v3M20 15.5v3a1.5 1.5 0 0 1-1.5 1.5h-3M8.5 20h-3A1.5 1.5 0 0 1 4 18.5v-3',
    'M4 12h16',
  ],
  bot: [
    'M8 8.5h8a3 3 0 0 1 3 3v5a3 3 0 0 1-3 3H8a3 3 0 0 1-3-3v-5a3 3 0 0 1 3-3z',
    'M12 4.5v4',
    'M9.5 13.5v.5M14.5 13.5v.5',
    'M10 17h4',
  ],
  plantillas: [
    'M6.5 3.5h7l4.5 4.5v11a1.5 1.5 0 0 1-1.5 1.5h-10A1.5 1.5 0 0 1 5 19V5a1.5 1.5 0 0 1 1.5-1.5z',
    'M13.5 3.5V8H18',
    'M8.5 12.5h7M8.5 16h4',
  ],
  pagos: ['M3.5 6.5h17v11h-17z', 'M3.5 10.5h17', 'M7 14.5h3'],
  kpis: ['M4 19.5h16', 'M5 15.5 9.5 11l3.5 3 6-6.5', 'M15 7.5h4v4'],
  metricas: ['M5.5 20v-8M10.5 20V5M15.5 20v-6M20 20V9', 'M3.5 20h17'],
  ajustes: ['M4 7h8.5M17.5 7H20M4 17h2.5M11.5 17H20', c(15, 7, 2.3), c(9, 17, 2.3)],
  salir: [
    'M14 4.5h3.5A1.5 1.5 0 0 1 19 6v12a1.5 1.5 0 0 1-1.5 1.5H14',
    'M9.5 16 5.5 12l4-4M5.5 12H15',
  ],
  mas: [c(6, 12, 0.6), c(12, 12, 0.6), c(18, 12, 0.6)],
  colapsar: [
    'M5.5 4.5h13A1.5 1.5 0 0 1 20 6v12a1.5 1.5 0 0 1-1.5 1.5h-13A1.5 1.5 0 0 1 4 18V6a1.5 1.5 0 0 1 1.5-1.5z',
    'M9.5 4.5v15',
    'M15.5 9.5 13 12l2.5 2.5',
  ],
  enlace: [
    'M10 14a3.5 3.5 0 0 0 5 0l3-3a3.5 3.5 0 0 0-5-5l-1 1',
    'M14 10a3.5 3.5 0 0 0-5 0l-3 3a3.5 3.5 0 0 0 5 5l1-1',
  ],
  flecha: ['M5 12h14M13.5 6.5 19 12l-5.5 5.5'],
  lugar: ['M12 20.5s-6.5-5.6-6.5-10.5a6.5 6.5 0 0 1 13 0c0 4.9-6.5 10.5-6.5 10.5z', c(12, 10, 2.3)],
  reloj: [c(12, 12, 8.5), 'M12 7.5V12l3 2'],
  cerrar: ['M6.5 6.5l11 11M17.5 6.5l-11 11'],

  // ---- Rediseño del panel (specs/004) ----
  buscar: [c(10.5, 10.5, 6), 'M15 15l5 5'],
  campana: ['M6 16.5V11a6 6 0 0 1 12 0v5.5l1.5 2h-15z', 'M10 20.5a2 2 0 0 0 4 0'],
  /** El chevrón de los ítems del menú con submenú. */
  desplegar: ['M10 7l5 5-5 5'],
  /** El botón de la barra superior que pliega y despliega el lateral. */
  menu: ['M4 7h16M4 12h16M4 17h16'],
  descargar: ['M12 4.5v11', 'M7.5 11 12 15.5 16.5 11', 'M5 19.5h14'],
  llamadas: [
    'M6.5 4.5h2.2l1.3 3.5-1.6 1.2a10 10 0 0 0 4.4 4.4l1.2-1.6 3.5 1.3v2.2a1.5 1.5 0 0 1-1.6 1.5A14 14 0 0 1 5 6.1a1.5 1.5 0 0 1 1.5-1.6z',
  ],
  tickets: [
    'M4 7.5A1.5 1.5 0 0 1 5.5 6h13A1.5 1.5 0 0 1 20 7.5v2a2.5 2.5 0 0 0 0 5v2a1.5 1.5 0 0 1-1.5 1.5h-13A1.5 1.5 0 0 1 4 16.5v-2a2.5 2.5 0 0 0 0-5z',
    'M14.5 8v1.5M14.5 11.25v1.5M14.5 14.5V16',
  ],
  /** Redes sociales: el megáfono de las capturas. */
  redes: [
    'M4.5 10v4a1 1 0 0 0 1 1H8l7 4.5v-15L8 9H5.5a1 1 0 0 0-1 1z',
    'M18 9.5a3.5 3.5 0 0 1 0 5',
    'M9 15l1 4.5',
  ],
  equipo: [
    c(12, 8, 3),
    'M6.5 19.5c.6-3 2.8-4.8 5.5-4.8s4.9 1.8 5.5 4.8',
    c(5.5, 10, 2),
    'M2.5 17.5c.3-1.8 1.5-2.9 3-3.1',
    c(18.5, 10, 2),
    'M21.5 17.5c-.3-1.8-1.5-2.9-3-3.1',
  ],
  /** Base de conocimiento: un libro abierto. */
  conocimiento: [
    'M12 6.5C10 5 7.5 4.5 4.5 5v13c3-.5 5.5 0 7.5 1.5 2-1.5 4.5-2 7.5-1.5V5c-3-.5-5.5 0-7.5 1.5z',
    'M12 6.5v13',
  ],

  // Canales: glifos propios de un trazo, no los logotipos. Su color sale de shared/canales.ts.
  whatsapp: [
    'M4.5 19.5l1.1-3.5A8 8 0 1 1 8.4 18.5z',
    'M9.2 8.8c.2-.6.8-.7 1.1-.2l.6 1.2c.2.4 0 .7-.3 1 .5 1 1.4 1.9 2.4 2.4.3-.3.6-.5 1-.3l1.2.6c.5.3.4.9-.2 1.1-2.9 1-6.8-2.9-5.8-5.8z',
  ],
  facebook: [c(12, 12, 8.5), 'M14.5 8.5h-1.2a1.8 1.8 0 0 0-1.8 1.8v10.2', 'M9.5 13h5'],
  instagram: [
    'M7.5 4h9A3.5 3.5 0 0 1 20 7.5v9a3.5 3.5 0 0 1-3.5 3.5h-9A3.5 3.5 0 0 1 4 16.5v-9A3.5 3.5 0 0 1 7.5 4z',
    c(12, 12, 3.5),
    c(16.6, 7.4, 0.4),
  ],
  tiktok: ['M13.5 4v10.5a3.5 3.5 0 1 1-3.5-3.5', 'M13.5 4c.4 2.4 2 4 4.5 4.3'],

  // ---- Editor del flyer (specs/005) ----
  /** Diseños: cuatro maquetas. */
  /** Landings: una ventana del navegador con una página. */
  landings: [
    'M4.5 4.5h15A1.5 1.5 0 0 1 21 6v12a1.5 1.5 0 0 1-1.5 1.5h-15A1.5 1.5 0 0 1 3 18V6a1.5 1.5 0 0 1 1.5-1.5z',
    'M3 8.5h18M6 6.5h.5M8.5 6.5h.5M7 12.5h10M7 15.5h6',
  ],
  disenos: ['M4.5 4.5h6v6h-6zM13.5 4.5h6v6h-6zM4.5 13.5h6v6h-6zM13.5 13.5h6v6h-6z'],
  /** Texto: una T. */
  texto: ['M5.5 6.5V5h13v1.5', 'M12 5v14', 'M9.5 19h5'],
  /** Foto: un marco con montaña y sol. */
  imagen: [
    'M5.5 4.5h13A1.5 1.5 0 0 1 20 6v12a1.5 1.5 0 0 1-1.5 1.5h-13A1.5 1.5 0 0 1 4 18V6a1.5 1.5 0 0 1 1.5-1.5z',
    'M4 16l4.5-4.5 3.5 3.5 2.5-2.5L20 18',
    c(15.5, 8.5, 1.5),
  ],
  /** Generar con IA: destellos. */
  chispas: [
    'M12 4.5l1.6 4.4 4.4 1.6-4.4 1.6L12 16.5l-1.6-4.4L6 10.5l4.4-1.6z',
    'M18 15.5l.7 1.8 1.8.7-1.8.7-.7 1.8-.7-1.8-1.8-.7 1.8-.7z',
  ],

  // ---- Conversaciones como WhatsApp (spec 052) ----
  opciones: [c(12, 5.5, 0.9), c(12, 12, 0.9), c(12, 18.5, 0.9)],
  volver: ['M14.5 5.5 8 12l6.5 6.5'],
  enviar: ['M4.5 12 20 4.5 15 20l-3.5-6.5z', 'M11.5 13.5 20 4.5'],
  rayo: ['M13 3.5 5.5 13.5H11l-1 7 7.5-10H12z'],
  candado: ['M7 10.5h10a1.5 1.5 0 0 1 1.5 1.5v6.5A1.5 1.5 0 0 1 17 20H7a1.5 1.5 0 0 1-1.5-1.5V12A1.5 1.5 0 0 1 7 10.5z', 'M8.5 10.5V8a3.5 3.5 0 0 1 7 0v2.5'],
  archivar: ['M4 5h16v4H4z', 'M5.5 9v8.5A1.5 1.5 0 0 0 7 19h10a1.5 1.5 0 0 0 1.5-1.5V9', 'M10 12.5h4'],
  fijar: ['M9 4h6M10 4v5.5L7.5 13h9L14 9.5V4', 'M12 13v7'],
  visto: ['M6 12.5l4 4 8-9'],
  'visto-doble': ['M2 12.7l4.7 4.6L16 6.7', 'M10.7 16l1.3 1.3 9.3-10.6'],
  chat: ['M4 5h16v11H9l-5 4z'],
  luna: ['M19.5 14.2A8 8 0 0 1 9.8 4.5a8 8 0 1 0 9.7 9.7z'],
  sol: [c(12, 12, 4), 'M12 3v2M12 19v2M3 12h2M19 12h2M5.6 5.6 7 7M17 17l1.4 1.4M18.4 5.6 17 7M7 17l-1.4 1.4'],
  agregar: ['M12 5v14M5 12h14'],
  copiar: ['M9 9h10v10.5H9z', 'M15 9V4.5H5V15h4'],
  filtros: ['M4 7h16M7 12h10M10 17h4'],
  persona: [c(12, 8, 3.5), 'M5 19.5c.8-3.6 3.6-5.5 7-5.5s6.2 1.9 7 5.5'],
  /** El bot en pausa: dos barras en un círculo. */
  silencio: [c(12, 12, 8.5), 'M10 9.2v5.6M14 9.2v5.6'],
  /** Volver, en los chats: la flecha con asta de las apps. */
  atras: ['M19.5 12H5', 'M11.5 5.5 5 12l6.5 6.5'],
  /** El selector de emojis y sus categorías. */
  emoji: [c(12, 12, 8.5), 'M9 9.7v.6M15 9.7v.6', 'M8 14c1.9 2.7 6.1 2.7 8 0'],
  teclado: ['M4.5 6.5h15A1.5 1.5 0 0 1 21 8v8a1.5 1.5 0 0 1-1.5 1.5h-15A1.5 1.5 0 0 1 3 16V8a1.5 1.5 0 0 1 1.5-1.5z', 'M6.8 10h.4M10.3 10h.4M13.8 10h.4M17 10h.4M8.5 14h7'],
  retroceso: ['M8.5 5.5h11A1.5 1.5 0 0 1 21 7v10a1.5 1.5 0 0 1-1.5 1.5h-11L3 12z', 'M11.5 9.5l5 5M16.5 9.5l-5 5'],
  hoja: ['M5 19C4 10.5 10 5 19.5 4.5 20 14 14 20 5 19z', 'M5 19 14 10'],
  taza: ['M5 9.5h11.5V14a5 5 0 0 1-5 5H10a5 5 0 0 1-5-5z', 'M16.5 11H18a2.3 2.3 0 0 1 0 4.5h-1.7', 'M9 6.5V4.5M12.5 6.5V4.5'],
  pelota: [c(12, 12, 8.5), 'M3.5 12h17M12 3.5v17', 'M6 6c3.3 3.3 3.3 8.7 0 12M18 6c-3.3 3.3-3.3 8.7 0 12'],
  auto: ['M4.5 16.5v-4.5l2-5h11l2 5v4.5z', 'M4.5 12h15', 'M7 16.5v2M17 16.5v2M7.5 14.3h.5M16 14.3h.5'],
  foco: ['M9.3 16.5c0-2-2.8-3.2-2.8-6.7a5.5 5.5 0 0 1 11 0c0 3.5-2.8 4.7-2.8 6.7z', 'M10 19.5h4'],
  corazon: ['M12 19.5C7 16 4 13 4 9.3c0-4.7 6.2-5.8 8-1.5 1.8-4.3 8-3.2 8 1.5 0 3.7-3 6.7-8 10.2z'],
  bandera: ['M6 20.5V4.5', 'M6 5c4-1.8 7 1.8 12 0v8.5c-5 1.8-8-1.8-12 0'],
  /** Archivos y notas de voz en el chat (spec 053). */
  microfono: ['M12 3.5a3 3 0 0 1 3 3v5a3 3 0 0 1-6 0v-5a3 3 0 0 1 3-3z', 'M6 11a6 6 0 0 0 12 0', 'M12 17v3.5'],
  camara: ['M8.5 6.5 10 4.5h4l1.5 2H18A1.5 1.5 0 0 1 19.5 8v9.5A1.5 1.5 0 0 1 18 19H6a1.5 1.5 0 0 1-1.5-1.5V8A1.5 1.5 0 0 1 6 6.5z', c(12, 12.5, 3.3)],
  papelera: ['M5 7h14', 'M9.5 7V5A1 1 0 0 1 10.5 4h3a1 1 0 0 1 1 1v2', 'M6.5 7l.8 11.6a1.5 1.5 0 0 0 1.5 1.4h6.4a1.5 1.5 0 0 0 1.5-1.4L17.5 7', 'M10.2 10.5v6M13.8 10.5v6'],
  pausa: ['M9 6v12M15 6v12'],
  documento: ['M7 3.5h6.5L18 8v11a1.5 1.5 0 0 1-1.5 1.5h-9A1.5 1.5 0 0 1 6 19V4.5a1 1 0 0 1 1-1z', 'M13.5 3.5V8H18'],
  /** Un audio que no es una nota de voz. */
  musica: ['M9 17.5V6l10-2v11.5', c(6.7, 17.5, 2.3), c(16.7, 15.5, 2.3)],
  /** Un WhatsApp de la empresa: el celular donde llegaría. */
  celular: ['M8.5 3h7A1.5 1.5 0 0 1 17 4.5v15a1.5 1.5 0 0 1-1.5 1.5h-7A1.5 1.5 0 0 1 7 19.5v-15A1.5 1.5 0 0 1 8.5 3z', 'M10.7 18h2.6'],
} as const;

export type NombreIcono = keyof typeof TRAZOS;

@Component({
  selector: 'app-icono',
  changeDetection: ChangeDetectionStrategy.OnPush,
  template: `
    <svg
      viewBox="0 0 24 24"
      fill="none"
      stroke="currentColor"
      stroke-width="1.75"
      stroke-linecap="round"
      stroke-linejoin="round"
      aria-hidden="true"
      focusable="false"
    >
      @for (d of trazos(); track $index) {
        <path [attr.d]="d" />
      }
    </svg>
  `,
  styles: `
    :host {
      display: inline-flex;
      flex: none;
      width: 1.25rem;
      height: 1.25rem;
    }
    svg {
      width: 100%;
      height: 100%;
    }
  `,
})
export class Icono {
  readonly nombre = input.required<NombreIcono>();
  protected readonly trazos = computed(() => TRAZOS[this.nombre()]);
}
