import fs from 'node:fs';
import path from 'node:path';
import { execFileSync, spawnSync } from 'node:child_process';
import sharp from 'sharp';
import type { Brief } from '@rn/contratos';

export interface Medio {
  /** Nombre neutro dentro de medios/ (kelin-1.webp, grupal-3.webp, video-1.mp4). */
  nombre: string;
  tipo: 'imagen' | 'video';
  grupo: 'ponente' | 'grupal' | 'ia' | 'video';
  ponente?: string;
  ancho?: number;
  alto?: number;
  orientacion?: 'vertical' | 'horizontal' | 'cuadrada';
  /** Solo videos: el póster, también en medios/. */
  poster?: string;
  /** Solo las fotos creadas al estilo del molde (fotos-molde.ts): qué imagen del molde reemplazan. */
  molde?: {
    indice: number; rol: 'portada' | 'quien_dirige' | 'testimonio' | 'galeria' | 'grupo' | 'otra'; seccion: number | null; transparente: boolean;
    /** Solo las de fondo transparente: bordes de la foto a los que llega la persona (abajo es el busto; arriba, la cabeza cortada). */
    toca?: ('arriba' | 'abajo')[];
  };
}

const orientacion = (w = 0, h = 0): Medio['orientacion'] => (Math.abs(w - h) / Math.max(w, h, 1) < 0.08 ? 'cuadrada' : h > w ? 'vertical' : 'horizontal');

export const hayFfmpeg = () => spawnSync('ffmpeg', ['-version'], { stdio: 'ignore' }).status === 0;

async function imagen(origen: string, destino: string) {
  // sharp no copia EXIF/GPS salvo que se pida (withMetadata); .rotate() aplica la orientación antes de soltarlo.
  const info = await sharp(origen).rotate().resize({ width: 2000, height: 2000, fit: 'inside', withoutEnlargement: true }).webp({ quality: 82 }).toFile(destino);
  return { ancho: info.width, alto: info.height };
}

function video(origen: string, destino: string, poster: string) {
  const dur = Number(execFileSync('ffprobe', ['-v', 'error', '-show_entries', 'format=duration', '-of', 'csv=p=0', origen]).toString().trim()) || 30;
  // Menos de 8 MB: bitrate según la duración, con techo de 2,5 Mb/s.
  const kbps = Math.max(300, Math.min(2500, Math.floor((7.6 * 8 * 1024) / dur)));
  execFileSync('ffmpeg', ['-y', '-v', 'error', '-i', origen, '-vf', "scale=-2:'min(720,ih)'", '-c:v', 'libx264', '-preset', 'veryfast',
    '-b:v', `${kbps}k`, '-maxrate', `${kbps}k`, '-bufsize', `${kbps * 2}k`, '-an', '-movflags', '+faststart', '-map_metadata', '-1', destino]);
  execFileSync('ffmpeg', ['-y', '-v', 'error', '-ss', String(Math.min(1, dur / 2)), '-i', destino, '-frames:v', '1', '-q:v', '3', poster]);
  const s = execFileSync('ffprobe', ['-v', 'error', '-select_streams', 'v:0', '-show_entries', 'stream=width,height', '-of', 'csv=p=0', destino]).toString().trim().split(',').map(Number);
  return { ancho: s[0], alto: s[1] };
}

/**
 * Copia los medios del brief a medios/ del evento con nombres neutros.
 * `base`: carpeta contra la que se resuelven las rutas relativas del brief.
 */
export async function prepararMedios(brief: Brief, carpetaMedios: string, base: string, avisos: string[]): Promise<Medio[]> {
  fs.mkdirSync(carpetaMedios, { recursive: true });
  const abs = (f: string) => (path.isAbsolute(f) ? f : path.resolve(base, f));
  const lista: Medio[] = [];
  const una = async (origen: string, nombre: string, grupo: Medio['grupo'], ponente?: string) => {
    if (!fs.existsSync(abs(origen))) { avisos.push(`No encontramos el archivo ${path.basename(origen)}: se omitió.`); return; }
    try {
      const { ancho, alto } = await imagen(abs(origen), path.join(carpetaMedios, nombre));
      lista.push({ nombre, tipo: 'imagen', grupo, ponente, ancho, alto, orientacion: orientacion(ancho, alto) });
    } catch { avisos.push(`El archivo ${path.basename(origen)} no es una imagen válida: se omitió.`); }
  };
  for (const [ponente, fotos] of Object.entries(brief.medios.ponentes)) {
    let i = 0; for (const f of fotos) await una(f, `${ponente}-${++i}.webp`, 'ponente', ponente);
  }
  let g = 0; for (const f of brief.medios.grupales) await una(f, `grupal-${++g}.webp`, 'grupal');
  let a = 0; for (const f of brief.medios.ia) await una(f, `ia-${++a}.webp`, 'ia');
  if (brief.medios.videos.length) {
    if (!hayFfmpeg()) avisos.push('No está ffmpeg en esta máquina: los videos propios no se incluyeron.');
    else {
      let v = 0;
      for (const f of brief.medios.videos) {
        if (!fs.existsSync(abs(f))) { avisos.push(`No encontramos el video ${path.basename(f)}: se omitió.`); continue; }
        const nombre = `video-${++v}.mp4`, poster = `video-${v}-poster.jpg`;
        try {
          const { ancho, alto } = video(abs(f), path.join(carpetaMedios, nombre), path.join(carpetaMedios, poster));
          lista.push({ nombre, tipo: 'video', grupo: 'video', ancho, alto, orientacion: orientacion(ancho, alto), poster });
        } catch { avisos.push(`No pudimos convertir el video ${path.basename(f)}: se omitió.`); }
      }
    }
  }
  return lista;
}
