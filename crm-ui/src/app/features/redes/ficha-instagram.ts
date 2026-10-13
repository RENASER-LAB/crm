import { ChangeDetectionStrategy, Component, computed, input } from '@angular/core';
import {
  ContextoMotivo,
  Unidad,
  textoAvisoFicha,
  textoDeCifra,
  textoNoDisponible,
} from '../../core/redes/ficha';
import { Cifra, Desglose, FichaInstagram } from '../../core/redes/redes-api';
import { miles } from '../../shared/numeros';
import { VistaPreviaPublicacion } from './vista-previa-publicacion';

/** Una cifra lista para pintar: su valor o su «No disponible», y la de la promoción (FR-015). */
export interface FilaCifra {
  clave: string;
  etiqueta: string;
  texto: string;
  disponible: boolean;
  /** «1,500 con la promoción», si Meta da un total con la promoción distinto del orgánico. */
  promocion?: string;
}

const INSTAGRAM: ContextoMotivo = { red: 'INSTAGRAM', ambito: 'publicacion' };

const esNumero = (v: number | null | undefined): v is number => v != null && Number.isFinite(v);

/**
 * Una cifra de la ficha como fila. Lo que Meta no dio nunca sale como 0 (FR-005). El contexto dice
 * la red, para el texto de «No disponible» (la ficha de Facebook pasa el suyo).
 */
export function filaDeCifra(
  clave: string,
  etiqueta: string,
  cifra: Cifra | null | undefined,
  unidad: Unidad = 'numero',
  contexto: ContextoMotivo = INSTAGRAM,
): FilaCifra {
  const disponible = esNumero(cifra?.valor);
  const fila: FilaCifra = {
    clave,
    etiqueta,
    texto: textoDeCifra(cifra, unidad, contexto),
    disponible,
  };
  if (disponible && esNumero(cifra?.conPromocion) && cifra.conPromocion !== cifra.valor)
    fila.promocion = `${miles(cifra.conPromocion)} con la promoción`;
  return fila;
}

/** Los tipos de `profile_activity` (breakdown `action_type`), en palabras de la spec (FR-013). */
const ACCIONES: Record<string, string> = {
  bio_link_clicked: 'Tocar el enlace de la bio',
  call: 'Llamar',
  email: 'Escribir un correo',
  direction: 'Pedir cómo llegar',
  text: 'Mandar un mensaje',
  other: 'Otras',
};

export function nombreDeAccion(clave: string): string {
  return ACCIONES[clave.toLowerCase()] ?? clave;
}

/** Las acciones en el perfil: sus partes, o el motivo, o que Meta no dio ninguna. */
export function accionesDelPerfil(d: Desglose | null | undefined): {
  filas: { clave: string; etiqueta: string; texto: string }[];
  nota: string | null;
} {
  const partes = d?.partes ?? [];
  if (partes.length)
    return {
      filas: partes.map((p) => ({
        clave: p.clave,
        etiqueta: nombreDeAccion(p.clave),
        texto: miles(p.valor),
      })),
      nota: null,
    };
  if (d?.motivo)
    return { filas: [], nota: textoNoDisponible(d.motivo, { ...INSTAGRAM, detalle: d.detalle }) };
  return { filas: [], nota: d ? 'Meta no registró ninguna acción en el perfil.' : '—' };
}

let siguiente = 0;

/**
 * La ficha de una publicación de Instagram (specs/008, historia 1; FR-011 a FR-016), como la de
 * Meta Business Suite hasta donde la API lo da: resumen, interacciones, perfil, la reproducción en
 * los reels y la vista previa. Cada cifra en una lista `<dl>`, con su valor o su motivo.
 */
@Component({
  selector: 'app-ficha-instagram',
  changeDetection: ChangeDetectionStrategy.OnPush,
  imports: [VistaPreviaPublicacion],
  template: `
    @if (avisos().length) {
      <ul class="avisos-ficha">
        @for (a of avisos(); track a) {
          <li>{{ a }}</li>
        }
      </ul>
    }

    <section [attr.aria-labelledby]="uid + '-resumen'">
      <h3 [id]="uid + '-resumen'">Resumen</h3>
      <dl class="mosaico">
        @for (c of resumen(); track c.clave) {
          <div class="dato" [class.nd]="!c.disponible" [attr.data-clave]="c.clave">
            <dt>{{ c.etiqueta }}</dt>
            <dd>
              <span class="valor">{{ c.texto }}</span>
              @if (c.promocion) {
                {{ ' ' }}<span class="promo">sin promoción · {{ c.promocion }}</span>
              }
            </dd>
          </div>
        }
      </dl>
    </section>

    <section [attr.aria-labelledby]="uid + '-interacciones'">
      <h3 [id]="uid + '-interacciones'">Interacciones</h3>
      <dl class="filas">
        @for (c of interacciones(); track c.clave) {
          <div class="dato" [class.nd]="!c.disponible" [attr.data-clave]="c.clave">
            <dt>{{ c.etiqueta }}</dt>
            <dd>
              <span class="valor">{{ c.texto }}</span>
              @if (c.promocion) {
                {{ ' ' }}<span class="promo">sin promoción · {{ c.promocion }}</span>
              }
            </dd>
          </div>
        }
      </dl>
    </section>

    <section [attr.aria-labelledby]="uid + '-perfil'">
      <h3 [id]="uid + '-perfil'">Perfil</h3>
      <dl class="filas">
        <div class="dato" [class.nd]="!visitas().disponible" data-clave="visitas">
          <dt>{{ visitas().etiqueta }}</dt>
          <dd>
            <span class="valor">{{ visitas().texto }}</span>
          </dd>
        </div>
      </dl>
      <h4 [id]="uid + '-acciones'">Lo que hicieron en el perfil después de verla</h4>
      @if (acciones().filas.length) {
        <dl class="filas" [attr.aria-labelledby]="uid + '-acciones'">
          @for (a of acciones().filas; track a.clave) {
            <div class="dato">
              <dt>{{ a.etiqueta }}</dt>
              <dd>
                <span class="valor">{{ a.texto }}</span>
              </dd>
            </div>
          }
        </dl>
      } @else {
        <p class="nota-acciones">{{ acciones().nota }}</p>
      }
    </section>

    @if (reproduccion(); as filas) {
      <section [attr.aria-labelledby]="uid + '-reproduccion'">
        <h3 [id]="uid + '-reproduccion'">Reproducción</h3>
        <dl class="filas">
          @for (c of filas; track c.clave) {
            <div class="dato" [class.nd]="!c.disponible" [attr.data-clave]="c.clave">
              <dt>{{ c.etiqueta }}</dt>
              <dd>
                <span class="valor">{{ c.texto }}</span>
              </dd>
            </div>
          }
        </dl>
      </section>
    }

    <app-vista-previa-publicacion
      red="INSTAGRAM"
      [medios]="ficha().medios"
      [texto]="ficha().texto"
      [enlace]="ficha().enlace"
    />

    <p class="fuera">
      Meta no da, por publicación de Instagram, la evolución de las cifras en el tiempo, la
      comparación con tus publicaciones típicas ni el público por edad, sexo y país.
    </p>
  `,
  styles: `
    :host {
      display: grid;
      gap: var(--e-5);
    }
    h3 {
      margin: 0 0 var(--e-2);
      font-size: var(--fs-base);
      font-weight: 600;
    }
    h4 {
      margin: var(--e-3) 0 var(--e-1);
      font-size: var(--fs-sm);
      font-weight: 600;
      color: var(--texto-sec);
    }
    dl {
      margin: 0;
    }
    dt {
      font-size: var(--fs-sm);
      color: var(--texto-sec);
    }
    dd {
      margin: 0;
    }
    .valor {
      font-weight: 650;
      font-variant-numeric: tabular-nums;
      overflow-wrap: anywhere;
    }
    .nd .valor {
      font-weight: 500;
      font-size: var(--fs-sm);
      color: var(--texto-sec);
    }
    .promo {
      display: block;
      font-size: var(--fs-xs);
      color: var(--texto-sec);
    }
    .mosaico {
      display: grid;
      grid-template-columns: repeat(2, minmax(0, 1fr));
      gap: var(--e-2);
    }
    .mosaico .dato {
      display: flex;
      flex-direction: column;
      gap: var(--e-1);
      padding: var(--e-3);
      border: 1px solid var(--borde);
      border-radius: var(--r-md);
      background: var(--superficie-2);
    }
    .mosaico .valor {
      font-size: var(--fs-lg);
      line-height: 1.2;
    }
    .mosaico .nd .valor {
      font-size: var(--fs-sm);
      line-height: 1.4;
    }
    .filas .dato {
      display: flex;
      justify-content: space-between;
      align-items: baseline;
      gap: var(--e-3);
      padding: var(--e-2) 0;
      border-bottom: 1px solid var(--borde);
    }
    .filas .dato:last-child {
      border-bottom: 0;
    }
    .filas dt {
      font-size: var(--fs-base);
      color: var(--texto);
    }
    .filas dd {
      text-align: right;
      max-width: 60%;
    }
    .avisos-ficha {
      margin: 0;
      padding: var(--e-3) var(--e-4);
      list-style: none;
      display: grid;
      gap: var(--e-2);
      border-left: 4px solid var(--info-texto);
      border-radius: var(--r-sm);
      background: var(--info-fondo);
      /* El texto con el color de lectura: 7:1 sobre el velo en los dos temas. */
      color: var(--texto);
      font-size: var(--fs-sm);
    }
    .nota-acciones {
      margin: 0;
      font-size: var(--fs-sm);
      color: var(--texto-sec);
    }
    .fuera {
      margin: 0;
      font-size: var(--fs-sm);
      color: var(--texto-sec);
    }
  `,
})
export class FichaInstagramVista {
  readonly ficha = input.required<FichaInstagram>();

  protected readonly uid = `ficha-ig-${++siguiente}`;

  protected readonly avisos = computed(() =>
    (this.ficha().avisos ?? []).map(textoAvisoFicha).filter((t): t is string => !!t),
  );

  protected readonly resumen = computed<FilaCifra[]>(() => {
    const r = this.ficha().resumen ?? {};
    return [
      filaDeCifra('visualizaciones', 'Visualizaciones', r.visualizaciones),
      filaDeCifra('alcance', 'Alcance (cuentas)', r.alcance),
      filaDeCifra('interacciones', 'Interacciones', r.interacciones),
      filaDeCifra('toquesEnlaceBio', 'Toques en el enlace de la bio', r.toquesEnlaceBio),
      filaDeCifra('seguidores', 'Seguidores ganados', r.seguidores),
      filaDeCifra('vistasEnFacebook', 'Visualizaciones en Facebook', r.vistasEnFacebook),
    ];
  });

  protected readonly interacciones = computed<FilaCifra[]>(() => {
    const i = this.ficha().interacciones ?? {};
    return [
      filaDeCifra('meGusta', 'Me gusta', i.meGusta),
      filaDeCifra('comentarios', 'Comentarios', i.comentarios),
      filaDeCifra('compartidos', 'Veces que se compartió', i.compartidos),
      filaDeCifra('guardados', 'Veces que se guardó', i.guardados),
      filaDeCifra('reposts', 'Reposts', i.reposts),
    ];
  });

  protected readonly visitas = computed(() =>
    filaDeCifra('visitas', 'Visitas al perfil', this.ficha().perfil?.visitas),
  );

  protected readonly acciones = computed(() => accionesDelPerfil(this.ficha().perfil?.acciones));

  /** Solo en reels: el servidor la manda nula en los demás. */
  protected readonly reproduccion = computed<FilaCifra[] | null>(() => {
    const r = this.ficha().reproduccion;
    if (!r) return null;
    return [
      filaDeCifra('tiempoMedio', 'Tiempo medio de visualización', r.tiempoMedio, 'tiempo'),
      filaDeCifra('tiempoTotal', 'Tiempo total reproducido', r.tiempoTotal, 'tiempo'),
      filaDeCifra(
        'saltadoEn3s',
        'Lo saltaron en los 3 primeros segundos',
        r.saltadoEn3s,
        'porcentaje',
      ),
    ];
  });
}
