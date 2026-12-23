import { signal } from '@angular/core';
import { abrirWebm, armarOgg, canalesDeOgg } from './ogg';

/** Por qué no se pudo grabar. */
export type FalloAlGrabar = 'permiso' | 'sin-microfono' | 'ocupado' | 'no-se-puede';

export interface NotaGrabada {
  readonly contenido: Blob;
  readonly tipo: string;
  /** OGG con Opus de un canal: WhatsApp la enseña como nota de voz. Si no, es un audio cualquiera. */
  readonly voz: boolean;
  readonly segundos: number;
}

/** Con esto caben unos 3 minutos y medio en 512 KB, hasta donde WhatsApp enseña el botón de escuchar de una nota de voz. */
const BITS = 20_000;
/** Al llegar se pausa sola: nadie graba tanto a propósito. */
export const MAX_SEGUNDOS = 15 * 60;
const MUESTREO_MS = 100;
/** Lo que se sabe grabar, de lo que WhatsApp enseña mejor a lo que solo acepta como audio (iPhone antiguos). */
const FORMATOS = ['audio/ogg;codecs=opus', 'audio/webm;codecs=opus', 'audio/mp4;codecs=mp4a.40.2', 'audio/mp4'];

/** Una grabación con el micrófono (spec 053). Se usa una vez: al terminar o cancelar suelta el micrófono. */
export class Grabadora {
  readonly estado = signal<'pidiendo' | 'grabando' | 'pausa' | 'fin'>('pidiendo');
  readonly segundos = signal(0);
  /** El volumen de cada décima de segundo, de 0 a 1. */
  readonly niveles = signal<readonly number[]>([]);

  private microfono: MediaStream | null = null;
  private audio: AudioContext | null = null;
  private grabador: MediaRecorder | null = null;
  private medidor: ReturnType<typeof setInterval> | undefined;
  private partes: Blob[] = [];
  private acumulado = 0;
  private desde = 0;

  static sePuede(): boolean {
    return !!navigator.mediaDevices?.getUserMedia && typeof MediaRecorder !== 'undefined' && FORMATOS.some((f) => MediaRecorder.isTypeSupported(f));
  }

  /** Pide el micrófono y empieza. Devuelve por qué no se pudo, o nulo. Si se canceló mientras se pedía, no graba nada. */
  async empezar(): Promise<FalloAlGrabar | null> {
    if (!Grabadora.sePuede()) return this.fallar('no-se-puede');
    let entrada: MediaStream;
    try {
      entrada = await navigator.mediaDevices.getUserMedia({ audio: { channelCount: 1, echoCancellation: true, noiseSuppression: true, autoGainControl: true } });
    } catch (e) {
      const nombre = (e as { name?: string }).name;
      return this.fallar(nombre === 'NotAllowedError' || nombre === 'SecurityError' ? 'permiso' : nombre === 'NotFoundError' || nombre === 'OverconstrainedError' ? 'sin-microfono' : 'ocupado');
    }
    this.microfono = entrada;
    if (this.estado() === 'fin') {
      this.soltar();
      return null;
    }
    try {
      // Pase lo que pase con el micrófono, sale un solo canal: es lo que pide una nota de voz.
      const audio = (this.audio = new AudioContext());
      void audio.resume();
      const fuente = audio.createMediaStreamSource(entrada);
      const salida = new MediaStreamAudioDestinationNode(audio, { channelCount: 1, channelCountMode: 'explicit' });
      const oido = audio.createAnalyser();
      // Lo bastante para oír todo lo que pasa entre una medida y la siguiente.
      oido.fftSize = 8192;
      fuente.connect(salida);
      fuente.connect(oido);
      const formato = FORMATOS.find((f) => MediaRecorder.isTypeSupported(f))!;
      const grabador = (this.grabador = new MediaRecorder(salida.stream, { mimeType: formato, audioBitsPerSecond: formato.includes('mp4') ? 48_000 : BITS }));
      grabador.ondataavailable = (e) => e.data.size && this.partes.push(e.data);
      // Se desconectó el micrófono: lo grabado hasta ahí se conserva.
      entrada.getAudioTracks()[0]?.addEventListener('ended', () => this.pausar());
      grabador.start(1000);
      this.desde = performance.now();
      this.estado.set('grabando');
      const onda = new Float32Array(Math.min(oido.fftSize, Math.round((audio.sampleRate * MUESTREO_MS) / 1000)));
      this.medidor = setInterval(() => this.medir(oido, onda), MUESTREO_MS);
      return null;
    } catch {
      return this.fallar('no-se-puede');
    }
  }

  private medir(oido: AnalyserNode, onda: Float32Array<ArrayBuffer>): void {
    if (this.estado() !== 'grabando') return;
    this.segundos.set(this.transcurrido());
    oido.getFloatTimeDomainData(onda);
    const volumen = Math.sqrt(onda.reduce((n, x) => n + x * x, 0) / onda.length);
    this.niveles.update((n) => [...n, Math.min(1, volumen * 4)]);
    if (this.segundos() >= MAX_SEGUNDOS) this.pausar();
  }

  private transcurrido(): number {
    return this.acumulado + (this.desde ? (performance.now() - this.desde) / 1000 : 0);
  }

  pausar(): void {
    if (this.estado() !== 'grabando') return;
    this.acumulado = this.transcurrido();
    this.desde = 0;
    this.segundos.set(this.acumulado);
    this.grabador?.pause();
    this.estado.set('pausa');
  }

  /** Falso si ya no se puede: se llegó al máximo o se desconectó el micrófono. */
  puedeSeguir(): boolean {
    return this.segundos() < MAX_SEGUNDOS && this.microfono?.getAudioTracks()[0]?.readyState === 'live';
  }

  seguir(): void {
    if (this.estado() !== 'pausa' || !this.puedeSeguir()) return;
    this.desde = performance.now();
    this.grabador?.resume();
    this.estado.set('grabando');
  }

  /** Lo grabado hasta ahora, para escucharlo en pausa. */
  async escuchar(): Promise<Blob> {
    const g = this.grabador;
    if (g && g.state !== 'inactive') {
      await new Promise<void>((listo) => {
        g.addEventListener('dataavailable', () => listo(), { once: true });
        g.requestData();
      });
    }
    return new Blob(this.partes, { type: g?.mimeType });
  }

  /** Cierra la grabación. Nulo si no quedó nada que mandar. */
  async terminar(): Promise<NotaGrabada | null> {
    const g = this.grabador;
    if (!g || this.estado() === 'fin') return null;
    const segundos = this.transcurrido();
    this.estado.set('fin');
    clearInterval(this.medidor);
    if (g.state !== 'inactive') {
      await new Promise<void>((listo) => {
        g.addEventListener('stop', () => listo(), { once: true });
        g.stop();
      });
    }
    const crudo = new Blob(this.partes, { type: g.mimeType });
    this.soltar();
    if (!crudo.size) return null;
    return { ...(await paraWhatsApp(crudo)), segundos: Math.max(1, Math.floor(segundos)) };
  }

  /** Se borró, o se salió del chat: no queda nada y el micrófono se apaga. */
  cancelar(): void {
    this.estado.set('fin');
    const g = this.grabador;
    if (g && g.state !== 'inactive') {
      g.ondataavailable = null;
      g.stop();
    }
    this.soltar();
  }

  private fallar(por: FalloAlGrabar): FalloAlGrabar {
    this.estado.set('fin');
    this.soltar();
    return por;
  }

  private soltar(): void {
    clearInterval(this.medidor);
    this.microfono?.getTracks().forEach((t) => t.stop());
    this.microfono = null;
    void this.audio?.close().catch(() => undefined);
    this.audio = null;
    this.partes = [];
  }
}

async function paraWhatsApp(crudo: Blob): Promise<{ contenido: Blob; tipo: string; voz: boolean }> {
  if (crudo.type.includes('mp4')) return { contenido: crudo, tipo: 'audio/mp4', voz: false };
  const b = new Uint8Array(await crudo.arrayBuffer());
  const ogg = crudo.type.includes('ogg') ? new Blob([b], { type: 'audio/ogg' }) : armarOgg(abrirWebm(b));
  const canales = canalesDeOgg(new Uint8Array(await ogg.slice(0, 512).arrayBuffer()));
  return { contenido: ogg, tipo: 'audio/ogg', voz: canales === 1 };
}
