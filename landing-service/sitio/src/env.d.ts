/// <reference types="astro/client" />
declare const __RN_EVENTO__: string;

declare namespace App {
  interface Locals {
    rn: import('./lib/contexto').Contexto;
  }
}

interface ImportMetaEnv {
  readonly PUBLIC_PIXEL_MODO?: string;
  readonly PUBLIC_REGISTRO_URL?: string;
}
