/* Forma del bloque `flujos` de la definición del recorrido (spec 039, R4). Escrita a mano según el plan; se reemplaza por la generada. */

export type DisparadorFlujo = 'FRASE_ENTRADA' | 'INSCRIPCION_CONFIRMADA' | 'PAGO_CONFIRMADO';

export interface PasoEsperar {
  tipo: 'ESPERAR';
  /** De 15 a 10 080. */
  minutos: number;
}

export interface PasoEnviarTexto {
  tipo: 'ENVIAR_TEXTO';
  /** De 1 a 3 textos; el bot alterna. */
  variantes: Array<string>;
}

export interface PasoEnviarPlantilla {
  tipo: 'ENVIAR_PLANTILLA';
  plantilla: string;
}

export interface PasoEnviarPaso {
  tipo: 'ENVIAR_PASO';
  /** id de un paso del recorrido. */
  paso: string;
}

export interface PasoEnviarBienvenida {
  tipo: 'ENVIAR_BIENVENIDA';
}

export interface PasoMarcarEtapa {
  tipo: 'MARCAR_ETAPA';
  etapa: string;
}

/** Lo que un flujo hace; también cabe dentro de una rama de una condición. */
export type AccionFlujo = PasoEsperar | PasoEnviarTexto | PasoEnviarPlantilla | PasoEnviarPaso | PasoEnviarBienvenida | PasoMarcarEtapa;

export interface PasoCondicion {
  tipo: 'CONDICION';
  condicion: 'RESPONDIO';
  /** Si la persona escribió después de que el flujo empezó. Sin otra condición adentro. */
  si: Array<AccionFlujo>;
  no: Array<AccionFlujo>;
}

export type PasoFlujo = AccionFlujo | PasoCondicion;

export interface RecorridoFlujo {
  id: string;
  /** Hasta 60 caracteres. */
  nombre: string;
  /** Falso por defecto: un flujo nace apagado. */
  activo: boolean;
  disparador: { tipo: DisparadorFlujo };
  /** Máximo 10, contando los de las ramas. */
  pasos: Array<PasoFlujo>;
}
