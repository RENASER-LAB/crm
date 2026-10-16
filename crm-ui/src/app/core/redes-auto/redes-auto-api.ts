import { HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Api } from '../api/api';
import { apiAdminRedesAutomatizacionesCuentasGet } from '../api/fn/operations/api-admin-redes-automatizaciones-cuentas-get';
import { apiAdminRedesAutomatizacionesContactosContactoDeshacerUnionPost } from '../api/fn/operations/api-admin-redes-automatizaciones-contactos-contacto-deshacer-union-post';
import { apiAdminRedesAutomatizacionesCuentasIdLimitesPut } from '../api/fn/operations/api-admin-redes-automatizaciones-cuentas-id-limites-put';
import { apiAdminRedesAutomatizacionesCuentasIdImportarConversacionesPost } from '../api/fn/operations/api-admin-redes-automatizaciones-cuentas-id-importar-conversaciones-post';
import { apiAdminRedesAutomatizacionesCuentasIdDesconectarPost } from '../api/fn/operations/api-admin-redes-automatizaciones-cuentas-id-desconectar-post';
import { apiAdminRedesAutomatizacionesCuentasIdPausarPost } from '../api/fn/operations/api-admin-redes-automatizaciones-cuentas-id-pausar-post';
import { apiAdminRedesAutomatizacionesCuentasIdReanudarPost } from '../api/fn/operations/api-admin-redes-automatizaciones-cuentas-id-reanudar-post';
import { apiAdminRedesAutomatizacionesCuentasIdSaludGet } from '../api/fn/operations/api-admin-redes-automatizaciones-cuentas-id-salud-get';
import { apiAdminRedesAutomatizacionesCuentasPost } from '../api/fn/operations/api-admin-redes-automatizaciones-cuentas-post';
import { apiAdminRedesAutomatizacionesCuentasOpcionesPost } from '../api/fn/operations/api-admin-redes-automatizaciones-cuentas-opciones-post';
import { apiAdminRedesAutomatizacionesEmbudoGet } from '../api/fn/operations/api-admin-redes-automatizaciones-embudo-get';
import { apiAdminRedesAutomatizacionesInteraccionesGet } from '../api/fn/operations/api-admin-redes-automatizaciones-interacciones-get';
import { apiAdminRedesAutomatizacionesPublicacionesGet } from '../api/fn/operations/api-admin-redes-automatizaciones-publicaciones-get';
import { apiAdminRedesAutomatizacionesPuenteGet } from '../api/fn/operations/api-admin-redes-automatizaciones-puente-get';
import { apiAdminRedesAutomatizacionesReglasGet } from '../api/fn/operations/api-admin-redes-automatizaciones-reglas-get';
import { apiAdminRedesAutomatizacionesReglasIdActivarPost } from '../api/fn/operations/api-admin-redes-automatizaciones-reglas-id-activar-post';
import { apiAdminRedesAutomatizacionesReglasIdDelete } from '../api/fn/operations/api-admin-redes-automatizaciones-reglas-id-delete';
import { apiAdminRedesAutomatizacionesReglasIdDesactivarPost } from '../api/fn/operations/api-admin-redes-automatizaciones-reglas-id-desactivar-post';
import { apiAdminRedesAutomatizacionesReglasIdPut } from '../api/fn/operations/api-admin-redes-automatizaciones-reglas-id-put';
import { apiAdminRedesAutomatizacionesReglasPost } from '../api/fn/operations/api-admin-redes-automatizaciones-reglas-post';
import { apiAdminRedesAutomatizacionesReglasSimularPost } from '../api/fn/operations/api-admin-redes-automatizaciones-reglas-simular-post';
import { apiAdminRedesAutomatizacionesCuentasIdPropositoPut } from '../api/fn/operations/api-admin-redes-automatizaciones-cuentas-id-proposito-put';
import type { RedCuenta } from '../api/models/red-cuenta';
import type { RedOfrece } from '../api/models/red-ofrece';
import type { RedCuentaNueva } from '../api/models/red-cuenta-nueva';
import type { RedCuentaSalud } from '../api/models/red-cuenta-salud';
import type { RedEmbudo } from '../api/models/red-embudo';
import type { RedInteraccion } from '../api/models/red-interaccion';
import type { RedLimites } from '../api/models/red-limites';
import type { RedLimitesEntrada } from '../api/models/red-limites-entrada';
import type { RedRegla } from '../api/models/red-regla';
import type { RedReglaEntrada } from '../api/models/red-regla-entrada';
import { nuevoId } from '../../shared/id';
import {
  CuentaAuto,
  Cupo,
  Decision,
  Embudo,
  EstadoToken,
  FiltroInteracciones,
  Interaccion,
  OpcionesConexion,
  Publicacion,
  Puente,
  RedAuto,
  RedConectable,
  ResultadoImportacion,
  OfreceCampana,
  PropositoCuenta,
  PropositoEntrada,
  Regla,
  ReglaNueva,
  SaludCuenta,
  SimulacionCompleta,
  TipoEvento,
  TipoProposito,
} from './tipos';

export * from './tipos';

/** Un fallo ya en palabras de la consola. Nunca se enseña el `message` del servidor: puede traer detalles internos. */
export class FalloRedesAuto extends Error {
  constructor(
    readonly status: number,
    readonly codigo: string | null,
    mensaje: string,
  ) {
    super(mensaje);
    this.name = 'FalloRedesAuto';
  }
}

export function mensajeDeFallo(status: number, codigo: string | null = null): string {
  if (codigo === 'capacidad_ausente') return 'Esta red no permite esa acción, así que la regla no se puede activar.';
  switch (status) {
    case 0:
      return 'No hay conexión. Revisa el internet de este equipo y vuelve a intentarlo.';
    case 400:
    case 422:
      return 'Hay algo en el formulario que el sistema no aceptó. Revisa los campos marcados.';
    case 401:
      return 'Tu sesión venció. Vuelve a entrar a la consola.';
    case 404:
      return 'Ya no existe. Puede que otra persona lo haya quitado.';
    case 409:
      return 'Otra persona cambió esto mientras tanto. Ya lo actualizamos: revisa y vuelve a intentarlo.';
    case 502:
    case 503:
    case 504:
      return 'El servicio de redes no responde ahora mismo. Vuelve a intentarlo en un momento.';
    default:
      return 'No se pudo completar. Vuelve a intentarlo.';
  }
}

export function falloDe(error: unknown): FalloRedesAuto {
  if (error instanceof FalloRedesAuto) return error;
  if (!(error instanceof HttpErrorResponse)) return new FalloRedesAuto(0, null, mensajeDeFallo(0));
  const cuerpo: unknown = error.error;
  const codigo =
    cuerpo && typeof cuerpo === 'object' && 'code' in cuerpo && typeof cuerpo.code === 'string' ? cuerpo.code : null;
  return new FalloRedesAuto(error.status, codigo, mensajeDeFallo(error.status, codigo));
}

// ------------------------------------------------------------------ del contrato generado a lo que pinta la consola

const minusculas = <T extends string>(s: T): RedAuto => s.toLowerCase() as RedAuto;
const mayusculas = (r: RedAuto) => r.toUpperCase() as 'INSTAGRAM' | 'FACEBOOK' | 'TIKTOK';
const DIAS_AVISO_TOKEN = 10;

export function cuentaDe(c: RedCuenta): CuentaAuto {
  return {
    id: c.id,
    red: minusculas(c.red),
    usuario: c.usuario,
    estado: c.estado,
    vence_en: c.venceEn ?? null,
    limites: c.limites,
    motivo: c.motivoEstado ?? null,
    proposito: c.proposito ? propositoDe(c.proposito) : undefined,
  };
}

export function propositoDe(p: NonNullable<RedCuenta['proposito']>): PropositoCuenta {
  return {
    tipo: p.tipo as TipoProposito,
    campana_id: p.campanaId ?? null,
    campana_nombre: p.campanaNombre ?? null,
    texto: p.texto ?? null,
    boton: p.boton ?? null,
    guia: p.guia ?? null,
    preguntas: (p.preguntas ?? []).map((q) => ({ pregunta: q.pregunta, respuesta: q.respuesta })),
    valido: p.valido,
    motivo: p.motivo ?? null,
  };
}

function ofreceDe(o: RedOfrece | null | undefined): OfreceCampana | null {
  return o ? { codigo: o.codigo, nombre: o.nombre ?? null, origen: o.origen } : null;
}

function cupoDe(tope: number | undefined, usados: number | undefined): Cupo | undefined {
  return tope == null ? undefined : { usados: usados ?? 0, tope };
}

function estadoDeTokenApi(s: RedCuentaSalud, ahora: number): EstadoToken | undefined {
  if (s.tokenValido === false) return 'INVALIDO';
  if (s.tokenVenceEn) {
    const faltan = Date.parse(s.tokenVenceEn) - ahora;
    if (faltan <= 0) return 'VENCIDO';
    if (faltan < DIAS_AVISO_TOKEN * 86_400_000) return 'POR_VENCER';
  }
  return s.tokenValido === true ? 'OK' : undefined;
}

export function saludDe(s: RedCuentaSalud, ahora = Date.now()): SaludCuenta {
  const cupo: RedLimites = s.cupo ?? {};
  const usado: RedLimites = s.cupoUsado ?? {};
  return {
    cuenta_id: s.cuentaId,
    token: { estado: estadoDeTokenApi(s, ahora) as EstadoToken, vence_en: s.tokenVenceEn ?? null },
    webhook: s.webhookSuscrito == null ? undefined : { suscrito: s.webhookSuscrito, ultimo_evento_en: s.ultimoEventoEn ?? null },
    cola: s.cola == null ? undefined : { pendientes: s.cola },
    cupo: {
      privada: cupoDe(cupo.privada_h, usado.privada_h),
      dm: cupoDe(cupo.dm_h, usado.dm_h),
      publica: cupoDe(cupo.publica_h, usado.publica_h),
      reanuda_en: s.reanudaEn ?? null,
    },
    ultimo_error: s.ultimoError ? { texto: s.ultimoError, en: s.ultimoErrorEn ?? null } : null,
    latido_en: s.latidoPorteroEn ?? null,
    historial: s.historial ? { estado: s.historial.estado, en: s.historial.en ?? null, conversaciones: s.historial.conversaciones, mensajes: s.historial.mensajes, aviso: s.historial.aviso ?? null } : null,
    desactualizada: s.fuente === 'CRM',
  };
}

/** La regla del contrato (acciones sueltas, palabras al nivel de arriba) → la que edita el formulario. */
export function reglaDe(r: RedRegla): Regla {
  const dm = r.acciones.find((a) => a.tipo === 'ENVIAR_DM');
  const boton = r.acciones.find((a) => a.tipo === 'PASAR_A_WHATSAPP');
  const acciones: Regla['acciones'] = [];
  for (const a of r.acciones) {
    if (a.tipo === 'RESPONDER_PUBLICO') acciones.push({ tipo: 'RESPONDER_PUBLICO' });
    else if (a.tipo === 'ENVIAR_DM') acciones.push({ tipo: 'ENVIAR_DM', texto: dm?.texto ?? '', boton: boton ? { titulo: boton.texto ?? '', destino: 'WHATSAPP' } : null });
    else if (a.tipo === 'ETIQUETAR') acciones.push({ tipo: 'ETIQUETAR' });
    else if (a.tipo === 'DERIVAR_HUMANO') acciones.push({ tipo: 'DERIVAR_HUMANO' });
  }
  return {
    id: r.id,
    cuenta_id: r.cuentaId ?? null,
    alcance: r.alcance,
    publicacion_externa: r.publicacionExterna ?? null,
    publicacion_titulo: r.publicacionTitulo ?? null,
    disparador: r.disparador,
    parametros: { palabras: r.palabras ?? [], modo: r.modo ?? 'PALABRA_EXACTA', excluir: r.excluir ?? [] },
    acciones,
    prioridad: r.prioridad ?? 100,
    campana_id: r.campanaId ?? null,
    campana_nombre: r.campanaNombre ?? null,
    campana_modo: r.campanaModo ?? (r.campanaId ? 'EXPLICITA' : 'NINGUNA'),
    etiqueta: r.etiqueta ?? null,
    variaciones: r.variaciones ?? [],
    activa: r.activa,
  };
}

/** Lo que edita el formulario → el cuerpo del contrato. El botón «Ir a WhatsApp» es la acción `PASAR_A_WHATSAPP`. */
export function entradaDe(r: ReglaNueva): RedReglaEntrada {
  const acciones: RedReglaEntrada['acciones'] = [];
  for (const a of r.acciones) {
    if (a.tipo === 'RESPONDER_PUBLICO') acciones.push({ tipo: 'RESPONDER_PUBLICO' });
    else if (a.tipo === 'ENVIAR_DM') {
      acciones.push({ tipo: 'ENVIAR_DM', texto: a.texto });
      if (a.boton?.titulo) acciones.push({ tipo: 'PASAR_A_WHATSAPP', texto: a.boton.titulo });
    } else if (a.tipo === 'ETIQUETAR') acciones.push({ tipo: 'ETIQUETAR', etiqueta: r.etiqueta ?? null });
    else if (a.tipo === 'DERIVAR_HUMANO') acciones.push({ tipo: 'DERIVAR_HUMANO' });
  }
  return {
    acciones,
    alcance: r.alcance,
    campanaId: r.campana_modo === 'CUENTA' || r.campana_modo === 'NINGUNA' ? null : (r.campana_id ?? null),
    campanaModo: r.campana_modo ?? (r.campana_id ? 'EXPLICITA' : 'NINGUNA'),
    cuentaId: r.cuenta_id ?? null,
    disparador: r.disparador,
    etiqueta: r.etiqueta ?? null,
    excluir: r.parametros.excluir,
    modo: r.parametros.modo,
    palabras: r.parametros.palabras,
    prioridad: r.prioridad,
    publicacionExterna: r.publicacion_externa ?? null,
    publicacionTitulo: r.publicacion_titulo ?? null,
    variaciones: r.variaciones,
  };
}

export function interaccionDe(i: RedInteraccion): Interaccion {
  return {
    id: i.id,
    ocurrio_en: i.ocurrioEn,
    cuenta_id: i.cuentaId,
    tipo: i.tipo,
    texto: i.texto ?? null,
    publicacion_externa: i.publicacionExterna ?? null,
    publicacion_titulo: i.publicacionTitulo ?? null,
    usuario: i.usuario ?? null,
    regla_id: i.reglaId ?? null,
    resultado: i.resultado,
    motivo: i.motivo ?? null,
    pierna_publica: i.piernaPublica ?? undefined,
    pierna_privada: i.piernaPrivada ?? undefined,
  };
}

export function embudoDe(e: RedEmbudo): Embudo {
  const publicaciones = (e.publicaciones ?? []).map((p) => ({
    id: p.publicacionExterna,
    titulo: p.titulo ?? null,
    etapas: p.etapas.map((x) => ({ etapa: x.etapa, personas: x.personas })),
  }));
  const suma = new Map<string, number>();
  for (const p of publicaciones) for (const x of p.etapas) suma.set(x.etapa, (suma.get(x.etapa) ?? 0) + (x.personas ?? 0));
  const etapas = publicaciones.length ? [...suma].map(([etapa, personas]) => ({ etapa, personas })) : [];
  return { etapas, publicaciones };
}

/**
 * Cliente de la consola para las automatizaciones de redes: `/api/admin/redes/automatizaciones`
 * (spec 014, contracts/redes-feed-y-crm.md). La consola habla con el CRM, nunca con el portero. Usa el cliente
 * generado de `core/api` y lo traduce a los tipos de `tipos.ts`, que son los que piensa la pantalla.
 */
@Injectable({ providedIn: 'root' })
export class RedesAutoApi {
  private readonly api = inject(Api);

  private pedir<T>(promesa: Promise<T>): Promise<T> {
    return promesa.catch((e) => {
      throw falloDe(e);
    });
  }

  // ---------------------------------------------------------------- cuentas
  async cuentas(): Promise<CuentaAuto[]> {
    const lista = (await this.pedir(this.api.invoke(apiAdminRedesAutomatizacionesCuentasGet, {})) ?? []).map(cuentaDe);
    // Lo que solo sabe el portero: a qué hora vuelve una cuenta que descansa y cómo salió la última importación de
    // conversaciones (su aviso, si falló). Si no responde, la fila se muestra sin eso.
    await Promise.all(
      lista
        .filter((c) => c.estado !== 'REQUIERE_RECONEXION')
        .map(async (c) => {
          try {
            const s = await this.salud(c.id);
            if (c.estado === 'LIMITADA') c.reanuda_en = s.cupo?.reanuda_en ?? null;
            c.historial = s.historial ?? null;
          } catch {
            /* sin eso */
          }
        }),
    );
    return lista;
  }

  /**
   * Paso 1 de conectar (Instagram y Facebook, igual): las Páginas o cuentas de Instagram que ve el token. Sin
   * `credencial`, el CRM usa el token que ya tiene el servidor (nunca viaja aquí); con ella, el pegado. Si algo
   * impide listar, `aviso` lo dice en llano y `cuentas` viene vacía.
   */
  opcionesDeConexion(red: RedConectable, credencial?: string): Promise<OpcionesConexion> {
    const cuerpo = { red: mayusculas(red) as 'INSTAGRAM' | 'FACEBOOK', ...(credencial ? { credencial } : {}) };
    return this.pedir(this.api.invoke(apiAdminRedesAutomatizacionesCuentasOpcionesPost, { body: cuerpo })).then((o) => ({
      tokenDelServidor: o.tokenDelServidor,
      usaTokenDelServidor: o.usaTokenDelServidor,
      aviso: o.aviso ?? null,
      cuentas: o.cuentas.map((c) => ({ idExterno: c.idExterno, usuario: c.usuario, pagina: c.pagina, conectada: c.conectada })),
    }));
  }

  /**
   * Paso 2: conecta la cuenta elegida de la lista. El CRM guarda cifrado el token de su Página y suscribe la app; el
   * usuario y el número salen de la lista, no se escriben.
   */
  conectarCuenta(red: RedConectable, idExterno: string, credencial?: string, clave = nuevoId()): Promise<CuentaAuto> {
    const body: RedCuentaNueva = { red: mayusculas(red) as 'INSTAGRAM' | 'FACEBOOK', idExterno, ...(credencial ? { credencial } : {}) };
    return this.pedir(this.api.invoke(apiAdminRedesAutomatizacionesCuentasPost, { 'Idempotency-Key': clave, body })).then(cuentaDe);
  }

  pausar(id: string): Promise<CuentaAuto> {
    return this.pedir(this.api.invoke(apiAdminRedesAutomatizacionesCuentasIdPausarPost, { id })).then(cuentaDe);
  }

  reanudar(id: string): Promise<CuentaAuto> {
    return this.pedir(this.api.invoke(apiAdminRedesAutomatizacionesCuentasIdReanudarPost, { id })).then(cuentaDe);
  }

  /** Cambia los límites por hora de la cuenta. El CRM no deja pasar el techo de Meta (422). */
  cambiarLimites(id: string, limites: RedLimitesEntrada): Promise<CuentaAuto> {
    return this.pedir(this.api.invoke(apiAdminRedesAutomatizacionesCuentasIdLimitesPut, { id, body: limites })).then(cuentaDe);
  }

  /** Deshace la unión de una ficha de red a otra del mismo teléfono. No se había borrado nada. */
  deshacerUnion(contacto: string): Promise<void> {
    return this.pedir(this.api.invoke(apiAdminRedesAutomatizacionesContactosContactoDeshacerUnionPost, { contacto }));
  }

  /**
   * «Traer conversaciones recientes»: el CRM le pide al portero leer de Meta los mensajes directos recientes y dejarlos
   * en la Bandeja como historia. Solo lectura: sirve con la cuenta apagada. Siempre responde con un `estado` y, si hace
   * falta, un `aviso` en lenguaje simple.
   */
  importarConversaciones(id: string): Promise<ResultadoImportacion> {
    return this.pedir(this.api.invoke(apiAdminRedesAutomatizacionesCuentasIdImportarConversacionesPost, { id })).then((r) => ({
      estado: r.estado,
      conversaciones: r.conversaciones,
      mensajesNuevos: r.mensajesNuevos,
      mensajesRepetidos: r.mensajesRepetidos,
      aviso: r.aviso ?? null,
    }));
  }

  /** «¿Qué hace esta cuenta?»: ninguno, evento (con su campaña), solo enlace, una persona o una guía propia. */
  cambiarProposito(id: string, e: PropositoEntrada): Promise<CuentaAuto> {
    const body = {
      tipo: e.tipo,
      campanaId: e.campana_id ?? null,
      texto: e.texto ?? null,
      boton: e.boton ?? null,
      guia: e.guia ?? null,
      preguntas: e.preguntas ?? [],
    };
    return this.pedir(this.api.invoke(apiAdminRedesAutomatizacionesCuentasIdPropositoPut, { id, body })).then(cuentaDe);
  }

  desconectar(id: string): Promise<void> {
    return this.pedir(this.api.invoke(apiAdminRedesAutomatizacionesCuentasIdDesconectarPost, { id }));
  }

  salud(id: string): Promise<SaludCuenta> {
    return this.pedir(this.api.invoke(apiAdminRedesAutomatizacionesCuentasIdSaludGet, { id })).then((s) => saludDe(s));
  }

  // ---------------------------------------------------------------- reglas
  reglas(): Promise<Regla[]> {
    return this.pedir(this.api.invoke(apiAdminRedesAutomatizacionesReglasGet, {})).then((r) => (r ?? []).map(reglaDe));
  }

  crearRegla(cuerpo: ReglaNueva, clave = nuevoId()): Promise<Regla> {
    return this.pedir(this.api.invoke(apiAdminRedesAutomatizacionesReglasPost, { 'Idempotency-Key': clave, body: entradaDe(cuerpo) })).then(reglaDe);
  }

  cambiarRegla(id: string, cuerpo: ReglaNueva): Promise<Regla> {
    return this.pedir(this.api.invoke(apiAdminRedesAutomatizacionesReglasIdPut, { id, body: entradaDe(cuerpo) })).then(reglaDe);
  }

  borrarRegla(id: string): Promise<void> {
    return this.pedir(this.api.invoke(apiAdminRedesAutomatizacionesReglasIdDelete, { id }));
  }

  activarRegla(id: string, activa: boolean): Promise<Regla> {
    const fn = activa ? apiAdminRedesAutomatizacionesReglasIdActivarPost : apiAdminRedesAutomatizacionesReglasIdDesactivarPost;
    return this.pedir(this.api.invoke(fn, { id })).then(reglaDe);
  }

  /** Prueba sin enviar nada: la regla (guardada o borrador) contra un comentario o mensaje de ejemplo. */
  simular(regla: ReglaNueva | { id: string }, evento: { tipo: TipoEvento; texto: string; publicacion?: string }): Promise<Decision[]> {
    const e = { tipo: evento.tipo === 'comentario' ? ('COMENTARIO' as const) : ('DM' as const), texto: evento.texto, publicacionExterna: evento.publicacion ?? null };
    const body = 'id' in regla ? { evento: e, reglaId: regla.id } : { evento: e, regla: entradaDe(regla) };
    return this.pedir(this.api.invoke(apiAdminRedesAutomatizacionesReglasSimularPost, { body })).then((r) => r?.decisiones ?? []);
  }

  /** Lo mismo que `simular`, con lo que ofrecería cada cuenta y qué pasa con un mensaje directo sin regla. */
  simularCompleto(regla: ReglaNueva | { id: string }, evento: { tipo: TipoEvento; texto: string; publicacion?: string }): Promise<SimulacionCompleta> {
    const e = { tipo: evento.tipo === 'comentario' ? ('COMENTARIO' as const) : ('DM' as const), texto: evento.texto, publicacionExterna: evento.publicacion ?? null };
    const body = 'id' in regla ? { evento: e, reglaId: regla.id } : { evento: e, regla: entradaDe(regla) };
    return this.pedir(this.api.invoke(apiAdminRedesAutomatizacionesReglasSimularPost, { body })).then((r) => ({
      decisiones: r?.decisiones ?? [],
      por_cuenta: (r?.porCuenta ?? []).map((c) => ({ cuenta_id: c.cuentaId, usuario: c.usuario, red: c.red ?? '', proposito: c.propositoTipo as TipoProposito, ofrece: ofreceDe(c.ofrece), aviso: c.aviso ?? null })),
      mensaje_directo: (r?.mensajeDirecto ?? []).map((c) => ({ cuenta_id: c.cuentaId, usuario: c.usuario, red: c.red ?? '', proposito: c.propositoTipo as TipoProposito, que_hace: c.queHace, ofrece: ofreceDe(c.ofrece) })),
    }));
  }

  publicaciones(cuenta: string): Promise<Publicacion[]> {
    return this.pedir(this.api.invoke(apiAdminRedesAutomatizacionesPublicacionesGet, { cuenta })).then((r) =>
      (r ?? []).map((p) => ({ id: p.id, titulo: p.titulo?.trim() || 'Publicación sin título', publicada_en: p.publicadoEn ?? null })),
    );
  }

  // ---------------------------------------------------------------- registro, embudo y puente
  interacciones(f: FiltroInteracciones): Promise<Interaccion[]> {
    const params: Record<string, unknown> = {};
    if (f.cuenta) params['cuenta'] = f.cuenta;
    if (f.publicacion) params['publicacion'] = f.publicacion;
    if (f.q?.trim()) params['q'] = f.q.trim();
    if (f.resultado) params['resultado'] = f.resultado;
    return this.pedir(this.api.invoke(apiAdminRedesAutomatizacionesInteraccionesGet, params)).then((r) => (r ?? []).map(interaccionDe));
  }

  embudo(cuenta: string | null, publicacion: string | null, desde: string, hasta: string): Promise<Embudo> {
    const params: Record<string, string> = { desde, hasta };
    if (cuenta) params['cuenta'] = cuenta;
    if (publicacion) params['publicacion'] = publicacion;
    return this.pedir(this.api.invoke(apiAdminRedesAutomatizacionesEmbudoGet, params)).then(embudoDe);
  }

  puente(campana: string, red: RedAuto | string): Promise<Puente> {
    const r = red.toUpperCase();
    const params: { campana: string; red?: 'INSTAGRAM' | 'FACEBOOK' | 'TIKTOK' } = { campana };
    if (r === 'INSTAGRAM' || r === 'FACEBOOK' || r === 'TIKTOK') params.red = r;
    return this.pedir(this.api.invoke(apiAdminRedesAutomatizacionesPuenteGet, params)).then((p) => ({ enlace: p.enlace, qr_png: p.qrPng, entradas: p.entradas ?? null }));
  }
}
