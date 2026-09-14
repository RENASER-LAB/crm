import { Injectable } from '@angular/core';
import { verifyAsync } from '@noble/ed25519';
import { Bytes, TicketLeido, desdeBase64Url } from './ticket';

/**
 * Cabecera SPKI de una clave pública Ed25519: 12 bytes fijos seguidos de los
 * 32 bytes crudos. Java entrega la clave en este formato; `@noble` espera los
 * 32 crudos.
 */
const CABECERA_SPKI = Uint8Array.from([
  0x30, 0x2a, 0x30, 0x05, 0x06, 0x03, 0x2b, 0x65, 0x70, 0x03, 0x21, 0x00,
]);

/**
 * Verifica la firma del ticket **en el dispositivo**, sin red.
 *
 * El contrato dice solo "publicKey: base64" y no fija si son los 32 bytes
 * crudos o el SPKI DER de 44. Se aceptan los dos y se detecta por longitud:
 * es la diferencia entre que el escáner funcione el día del evento o no.
 * Pedido abierto a P2 para fijarlo en contracts/ticket-format.md.
 */
@Injectable({ providedIn: 'root' })
export class VerificadorTicket {
  /** Se importa una vez; verificar es lo que se repite en cada escaneo. */
  private claveWebCrypto?: CryptoKey | null;
  private claveCruda?: Bytes;

  async cargarClave(publicKeyBase64: string): Promise<void> {
    this.claveCruda = this.aBytesCrudos(publicKeyBase64);
    this.claveWebCrypto = await this.importarWebCrypto(this.claveCruda);
  }

  get tieneClave(): boolean {
    return this.claveCruda !== undefined;
  }

  /** `false` ante firma inválida, clave ausente o cualquier error. */
  async verificar(ticket: TicketLeido): Promise<boolean> {
    if (!this.claveCruda) return false;

    try {
      if (this.claveWebCrypto) {
        return await crypto.subtle.verify(
          { name: 'Ed25519' },
          this.claveWebCrypto,
          ticket.firma,
          ticket.payload,
        );
      }
      // Navegador sin Ed25519 nativo: se verifica en JS.
      return await verifyAsync(ticket.firma, ticket.payload, this.claveCruda);
    } catch {
      return false;
    }
  }

  /** Acepta los 32 bytes crudos o el SPKI DER de 44, y devuelve los crudos. */
  private aBytesCrudos(publicKeyBase64: string): Bytes {
    const bytes = desdeBase64Url(publicKeyBase64);

    if (bytes.length === 32) return bytes;

    if (bytes.length === 44 && CABECERA_SPKI.every((b, i) => bytes[i] === b)) {
      return bytes.slice(12);
    }

    throw new Error(
      `Clave pública Ed25519 de ${bytes.length} bytes: se esperaban 32 (crudos) o 44 (SPKI).`,
    );
  }

  /** `null` si este navegador no trae Ed25519; entonces se usa @noble. */
  private async importarWebCrypto(crudos: Bytes): Promise<CryptoKey | null> {
    try {
      return await crypto.subtle.importKey('raw', crudos, { name: 'Ed25519' }, false, ['verify']);
    } catch {
      return null;
    }
  }
}
