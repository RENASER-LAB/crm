import { CommonModule } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, effect, inject, input, output, signal, untracked } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { newId } from '../id';
import { hasScope, isUncertain } from '../presentation';
import { Account, Conversation, Followup, FollowupChange, NewFollowup, Session } from '../types';
import { SeguimientoApi } from './seguimiento-api';
import {
  actionLabels, availableActions, buildChange, followupError, followupLabels, FollowupAction, futureInstant,
  isOverdue, responsableLabel, toLocalInput,
} from './reglas';

interface PendingChange { taskId: string; body: FollowupChange; key: string; action: FollowupAction }
interface PendingCreate { body: NewFollowup; key: string }

@Component({
  selector: 'renaser-seguimiento',
  imports: [CommonModule, FormsModule],
  templateUrl: './seguimiento.html',
})
export class SeguimientoPanel {
  private readonly api = inject(SeguimientoApi);
  readonly session = input.required<Session>();
  readonly accounts = input<Account[]>([]);
  readonly accountId = input('');
  readonly conversations = input<Conversation[]>([]);
  /** Conversación desde la que se pidió crear el seguimiento. */
  readonly origin = input<Conversation | null>(null);
  readonly accountChange = output<string>();
  readonly expired = output<void>();
  readonly openConversation = output<string>();

  readonly tasks = signal<Followup[]>([]);
  readonly nextCursor = signal<string | null>(null);
  readonly loading = signal(false);
  readonly busy = signal(false);
  readonly error = signal('');
  readonly notice = signal('');
  readonly now = signal(Date.now());
  readonly onlyOpen = signal(true);
  readonly pendingChange = signal<PendingChange | null>(null);
  readonly pendingCreate = signal<PendingCreate | null>(null);
  readonly rescheduling = signal<string | null>(null);
  readonly canWrite = computed(() => hasScope(this.session(), 'followup:write'));
  readonly phones = computed(() => new Map(this.conversations().map((c) => [c.conversation_id, c.interlocutor])));
  readonly visible = computed(() => this.onlyOpen() ? this.tasks().filter((t) => t.estado === 'PENDIENTE' || t.estado === 'ASIGNADA') : this.tasks());
  readonly overdue = computed(() => this.tasks().filter((t) => isOverdue(t, this.now())).length);
  readonly locked = computed(() => this.busy() || !!this.pendingChange() || !!this.pendingCreate());
  readonly labels = followupLabels;
  readonly actionLabels = actionLabels;
  readonly isOverdue = isOverdue;
  newConversation = '';
  newDue = '';
  newNote = '';
  assignToMe = true;
  rescheduleValue = '';
  private request = 0;

  private readonly reload = effect(() => {
    const accountId = this.accountId();
    untracked(() => {
      this.tasks.set([]);
      this.nextCursor.set(null);
      this.pendingChange.set(null);
      this.pendingCreate.set(null);
      if (accountId) void this.load();
    });
  });
  private readonly preset = effect(() => {
    const conversation = this.origin();
    if (conversation) untracked(() => { this.newConversation = conversation.conversation_id; });
  });

  async load(append = false): Promise<void> {
    const accountId = this.accountId();
    if (!accountId || (append && !this.nextCursor())) return;
    const request = ++this.request;
    this.loading.set(true);
    this.now.set(Date.now());
    try {
      const page = await this.api.list(accountId, append ? this.nextCursor()! : undefined);
      if (request !== this.request || accountId !== this.accountId()) return;
      this.tasks.set(append ? merge(this.tasks(), page.items) : page.items);
      this.nextCursor.set(page.next_cursor);
    } catch (error) {
      if (request === this.request) this.fail(error);
    } finally {
      if (request === this.request) this.loading.set(false);
    }
  }

  actions(task: Followup): FollowupAction[] {
    return availableActions(task, this.session().operador_id, this.canWrite());
  }
  phone(task: Followup): string {
    const phone = this.phones().get(task.conversation_id);
    return phone ? `+${phone}` : 'Conversación fuera de la lista cargada';
  }
  responsable(task: Followup): string {
    return responsableLabel(task, this.session().operador_id);
  }

  startReschedule(task: Followup): void {
    this.rescheduling.set(task.id);
    this.rescheduleValue = toLocalInput(task.vencimiento);
  }

  async act(task: Followup, action: FollowupAction): Promise<void> {
    if (action === 'REPROGRAMAR' && this.rescheduling() !== task.id) {
      this.startReschedule(task);
      return;
    }
    const previous = this.pendingChange();
    if (this.busy() || this.pendingCreate() || (previous && (previous.taskId !== task.id || previous.action !== action))) return;
    let attempt = previous;
    if (!attempt) {
      let due: string | undefined;
      if (action === 'REPROGRAMAR') {
        const instant = futureInstant(this.rescheduleValue, Date.now());
        if (!instant) {
          this.error.set('Elige un vencimiento futuro.');
          return;
        }
        due = instant;
      }
      attempt = { taskId: task.id, action, key: newId(), body: buildChange(task, action, this.session().operador_id, due) };
    }
    this.busy.set(true);
    this.error.set('');
    this.notice.set('');
    try {
      const updated = await this.api.change(attempt.taskId, attempt.body, this.session().csrf_token, attempt.key);
      this.pendingChange.set(null);
      this.rescheduling.set(null);
      this.tasks.update((tasks) => tasks.map((t) => t.id === updated.id ? updated : t));
      this.notice.set(`Seguimiento actualizado: ${followupLabels[updated.estado].toLowerCase()}.`);
    } catch (error) {
      this.pendingChange.set(isUncertain(error) ? attempt : null);
      this.fail(error);
      if (error instanceof HttpErrorResponse && error.status === 409) await this.load();
    } finally {
      this.busy.set(false);
    }
  }

  async create(): Promise<void> {
    const previous = this.pendingCreate();
    if (this.busy() || this.pendingChange() || !this.canWrite()) return;
    let attempt = previous;
    if (!attempt) {
      const due = futureInstant(this.newDue, Date.now());
      const note = this.newNote.trim();
      if (!this.newConversation || !due || !note) {
        this.error.set('Elige la conversación, un vencimiento futuro y describe qué hay que hacer.');
        return;
      }
      attempt = { key: newId(), body: { source_operation_id: newId(), conversation_id: this.newConversation,
        responsable: this.assignToMe ? this.session().operador_id : null, vencimiento: due, evidencia: note } };
    }
    this.busy.set(true);
    this.error.set('');
    this.notice.set('');
    try {
      const created = await this.api.create(attempt.body, this.session().csrf_token, attempt.key);
      this.pendingCreate.set(null);
      this.tasks.update((tasks) => merge(tasks, [created]).sort(byDue));
      this.newNote = '';
      this.newDue = '';
      this.notice.set('Seguimiento creado.');
    } catch (error) {
      this.pendingCreate.set(isUncertain(error) ? attempt : null);
      this.fail(error);
    } finally {
      this.busy.set(false);
    }
  }

  private fail(error: unknown): void {
    this.error.set(isUncertain(error)
      ? 'No sabemos si el cambio llegó. «Verificar» repite la misma solicitud sin duplicarla.'
      : followupError(error));
    if (error instanceof HttpErrorResponse && error.status === 401) this.expired.emit();
  }
}

function merge(existing: Followup[], incoming: Followup[]): Followup[] {
  const map = new Map(existing.map((task) => [task.id, task]));
  for (const task of incoming) map.set(task.id, task);
  return [...map.values()];
}

function byDue(a: Followup, b: Followup): number {
  return Date.parse(a.vencimiento) - Date.parse(b.vencimiento) || a.id.localeCompare(b.id);
}
