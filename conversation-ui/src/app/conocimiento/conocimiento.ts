import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, input, OnInit, output, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { errorCode, errorMessage, isUncertain } from '../presentation';
import { Account, IntegrationEnvelope, KnowledgeType, Session } from '../types';
import { ConocimientoApi } from './conocimiento-api';
import { buildEnvelope, describeResult, emptyKnowledgeForm, KnowledgeForm, knowledgeProblems, ResultView } from './sobre';

export function publishError(error: unknown): string {
  switch (errorCode(error)) {
    case 'aprobacion_ajena': return 'La aprobación debe estar a nombre de tu propio usuario.';
    case 'fuera_de_ambito': return 'Tu usuario no puede publicar conocimiento en ese ámbito.';
    case 'idempotencia_conflicto': return 'Esta publicación ya se registró con otro contenido. Prepara una nueva antes de enviar.';
    case 'publicacion_invalida': return 'El servicio no aceptó la publicación: revisa la vigencia, el tipo y la revisión.';
    case 'clave_invalida': return 'La solicitud llegó incompleta. Prepara la publicación otra vez.';
    default: return errorMessage(error);
  }
}

@Component({
  selector: 'renaser-conocimiento',
  imports: [FormsModule],
  templateUrl: './conocimiento.html',
})
export class ConocimientoPanel implements OnInit {
  private readonly api = inject(ConocimientoApi);
  readonly session = input.required<Session>();
  readonly accounts = input<Account[]>([]);
  /** Usuario con el que se ingresó en esta pestaña; sólo vive en memoria. */
  readonly login = input('');
  readonly expired = output<void>();

  readonly ambitos = computed(() => [...new Set(this.accounts().map((account) => account.ambito))]);
  readonly busy = signal(false);
  readonly problems = signal<string[]>([]);
  readonly error = signal('');
  readonly result = signal<(ResultView & { eventId: string; externalEntity: string }) | null>(null);
  /** Sobre enviado sin respuesta: se reenvía idéntico (misma Idempotency-Key = event_id). */
  readonly pending = signal<IntegrationEnvelope | null>(null);
  readonly types: { value: KnowledgeType; label: string }[] = [
    { value: 'FAQ', label: 'Pregunta frecuente' }, { value: 'EVENTO', label: 'Evento' }, { value: 'CAMPANA', label: 'Campaña' },
  ];
  form: KnowledgeForm = emptyKnowledgeForm();
  approved = false;

  ngOnInit(): void {
    this.form = emptyKnowledgeForm(this.ambitos()[0] ?? '', this.login());
  }

  async publish(): Promise<void> {
    if (this.busy()) return;
    let envelope = this.pending();
    if (!envelope) {
      const problems = knowledgeProblems(this.form, Date.now());
      if (!this.approved) problems.push('Confirma que revisaste y apruebas el contenido.');
      this.problems.set(problems);
      if (problems.length) return;
      envelope = await buildEnvelope(this.form, Date.now());
    }
    this.busy.set(true);
    this.error.set('');
    this.result.set(null);
    try {
      const result = await this.api.publish(envelope, this.session().csrf_token);
      this.pending.set(null);
      this.approved = false;
      this.result.set({ ...describeResult(result), eventId: result.event_id, externalEntity: envelope.payload.external_entity });
    } catch (error) {
      this.pending.set(isUncertain(error) ? envelope : null);
      this.error.set(isUncertain(error)
        ? 'No sabemos si la publicación llegó. «Verificar publicación» reenvía exactamente la misma, sin crear otra revisión.'
        : publishError(error));
      if (error instanceof HttpErrorResponse && error.status === 401) this.expired.emit();
    } finally {
      this.busy.set(false);
    }
  }

  /** Deja el formulario listo para corregir con una revisión nueva de la misma entrada. */
  nextRevision(): void {
    this.form = { ...this.form, revision: (this.form.revision ?? 0) + 1 };
    this.result.set(null);
  }

  reset(): void {
    if (this.pending()) return;
    this.form = emptyKnowledgeForm(this.form.ambito, this.form.approvedBy);
    this.approved = false;
    this.problems.set([]);
    this.error.set('');
    this.result.set(null);
  }
}
