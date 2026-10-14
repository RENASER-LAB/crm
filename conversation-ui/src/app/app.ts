import { CommonModule } from '@angular/common';
import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, effect, inject, OnDestroy, OnInit, signal } from '@angular/core';
import { FormsModule } from '@angular/forms';
import { Title } from '@angular/platform-browser';
import { Api } from './api';
import { calcularAvisos, tituloPestana } from './conversaciones/avisos';
import { newId } from './id';
import { ConocimientoPanel } from './conocimiento/conocimiento';
import { MetricasPanel } from './metricas/metricas';
import { canSend, deliveryLabel, errorMessage, hasScope, messageBody, stateLabels } from './presentation';
import { SeguimientoPanel } from './seguimiento/seguimiento';
import { Account, Attention, AttentionAction, Conversation, ManualRequest, Message, Session } from './types';

export type Vista = 'conversaciones' | 'seguimiento' | 'conocimiento' | 'metricas';

@Component({
  selector: 'renaser-app',
  imports: [CommonModule, FormsModule, SeguimientoPanel, ConocimientoPanel, MetricasPanel],
  templateUrl: './app.html',
  styleUrl: './app.css',
})
export class App implements OnInit, OnDestroy {
  private readonly api = inject(Api);
  readonly session = signal<Session | null>(null);
  readonly starting = signal(true);
  readonly busy = signal(false);
  readonly listLoading = signal(false);
  readonly historyLoading = signal(false);
  readonly accounts = signal<Account[]>([]);
  readonly accountId = signal('');
  readonly conversations = signal<Conversation[]>([]);
  readonly nextCursor = signal<string | null>(null);
  readonly selected = signal<Conversation | null>(null);
  readonly messages = signal<Message[]>([]);
  readonly historyCursor = signal<string | null>(null);
  readonly attention = signal<Attention | null>(null);
  readonly error = signal('');
  readonly notice = signal('');
  readonly now = signal(Date.now());
  readonly draft = signal('');
  readonly uncertainManual = signal<ManualRequest | null>(null);
  readonly uncertainCommand = signal<{ conversation: Conversation; action: AttentionAction; key: string } | null>(null);
  readonly activeAccount = computed(() => this.accounts().find((account) => account.account_id === this.accountId()) ?? null);
  readonly mine = computed(() => !!this.session() && this.selected()?.operador_id === this.session()?.operador_id);
  readonly windowOpen = computed(() => !!this.selected()?.window_until && Date.parse(this.selected()!.window_until!) > this.now());
  readonly allowedSend = computed(() => !this.busy() && !this.uncertainCommand() && canSend(this.session(), this.attention(), this.draft(), this.now())
    && this.attention()?.revision === this.selected()?.revision);
  readonly canAssign = computed(() => this.session()?.scopes.includes('chat:assign') ?? false);
  readonly canTake = computed(() => this.canAssign() && !!this.selected()
    && (!this.selected()?.operador_id || this.mine() || this.selected()?.state === 'AUTOMATICA'));
  readonly needsHuman = computed(() => this.conversations().filter((conversation) => conversation.pending).length);
  readonly avisos = computed(() => calcularAvisos(this.conversations(), this.now()));
  /** Vista activa; Conversaciones es la inicial y conserva los selectores de Maestro. */
  readonly vista = signal<Vista>('conversaciones');
  /** Paneles ya abiertos: siguen vivos para no perder un reintento pendiente al cambiar de vista. */
  readonly abiertas = signal<ReadonlySet<Vista>>(new Set());
  readonly followupOrigin = signal<Conversation | null>(null);
  readonly canReadFollowups = computed(() => hasScope(this.session(), 'followup:read'));
  readonly canWriteFollowups = computed(() => hasScope(this.session(), 'followup:write'));
  readonly canPublish = computed(() => hasScope(this.session(), 'knowledge:publish'));
  readonly canReadMetrics = computed(() => hasScope(this.session(), 'metrics:read'));
  readonly showNav = computed(() => this.canReadFollowups() || this.canPublish() || this.canReadMetrics());
  private readonly title = inject(Title);
  private readonly tituloPendientes = effect(() => this.title.setTitle(tituloPestana(this.session() ? this.avisos().pendientes : 0)));
  readonly stateLabels = stateLabels;
  readonly body = messageBody;
  readonly delivery = deliveryLabel;
  loginName = '';
  password = '';
  search = '';
  state = '';
  pending = false;
  /** Filtro «Postulantes»: solo las conversaciones de postulantes de EX. */
  postulantes = false;
  private listRequest = 0;
  private historyRequest = 0;
  private poll: ReturnType<typeof setInterval> | undefined;
  private clock: ReturnType<typeof setInterval> | undefined;

  async ngOnInit(): Promise<void> {
    this.clock = setInterval(() => this.now.set(Date.now()), 1000);
    try {
      this.session.set(await this.api.session());
      await this.loadAccounts();
    } catch (error) {
      if (!(error instanceof HttpErrorResponse && error.status === 401)) this.error.set(errorMessage(error));
    } finally {
      this.starting.set(false);
    }
    this.poll = setInterval(() => {
      if (this.session() && !this.busy() && !document.hidden) {
        void this.loadConversations(false, true);
        if (this.selected()) void this.loadMessages(false, false, true);
      }
    }, 5000);
  }
  ngOnDestroy(): void {
    clearInterval(this.poll);
    clearInterval(this.clock);
  }
  async login(): Promise<void> {
    if (this.busy() || !this.loginName.trim() || !this.password) return;
    this.busy.set(true);
    this.error.set('');
    try {
      this.session.set(await this.api.login(this.loginName.trim(), this.password));
      this.password = '';
      await this.loadAccounts();
    } catch (error) {
      this.handleError(error);
    } finally {
      this.busy.set(false);
    }
  }
  async logout(): Promise<void> {
    const session = this.session();
    if (!session || this.busy()) return;
    this.busy.set(true);
    try {
      await this.api.logout(session.csrf_token);
      this.clearSession();
    } catch (error) {
      this.handleError(error);
    } finally {
      this.busy.set(false);
    }
  }
  show(vista: Vista): void {
    if (vista === 'seguimiento' && !this.canReadFollowups()) return;
    if (vista === 'conocimiento' && !this.canPublish()) return;
    if (vista === 'metricas' && !this.canReadMetrics()) return;
    if (vista !== 'conversaciones') this.abiertas.update((open) => new Set([...open, vista]));
    this.vista.set(vista);
  }
  /** Desde el detalle: abre Seguimiento con esta conversación ya elegida. */
  followUp(conversation: Conversation): void {
    this.followupOrigin.set({ ...conversation });
    this.show('seguimiento');
  }
  /** Desde Seguimiento: vuelve a la bandeja con la conversación abierta si está en la lista. */
  openConversation(conversationId: string): void {
    this.vista.set('conversaciones');
    const conversation = this.conversations().find((item) => item.conversation_id === conversationId);
    if (conversation && this.selected()?.conversation_id !== conversationId) this.select(conversation);
  }
  sessionExpired(): void {
    this.error.set(errorMessage(new HttpErrorResponse({ status: 401 })));
    this.clearSession();
  }
  async loadAccounts(): Promise<void> {
    const response = await this.api.accounts();
    this.accounts.set(response.items);
    this.accountId.set(response.items[0]?.account_id ?? '');
    if (this.accountId()) await this.loadConversations();
  }
  changeAccount(value: string): void {
    this.accountId.set(value);
    this.selected.set(null);
    this.attention.set(null);
    this.messages.set([]);
    this.draft.set('');
    this.uncertainManual.set(null);
    this.uncertainCommand.set(null);
    void this.loadConversations();
  }
  async loadConversations(append = false, quiet = false): Promise<void> {
    if (!this.accountId() || (append && !this.nextCursor())) return;
    const request = ++this.listRequest;
    const accountId = this.accountId();
    if (!quiet) this.listLoading.set(true);
    try {
      const response = await this.api.conversations(accountId, { search: this.search, state: this.state, pending: this.pending, postulantes: this.postulantes }, append ? this.nextCursor()! : undefined);
      if (request !== this.listRequest || accountId !== this.accountId()) return;
      this.conversations.set(append ? this.mergeConversations(this.conversations(), response.items) : response.items);
      this.nextCursor.set(response.next_cursor);
      const selected = response.items.find((conversation) => conversation.conversation_id === this.selected()?.conversation_id);
      if (selected) {
        if (selected.revision !== this.selected()?.revision) this.attention.set(null);
        this.selected.set(selected);
      }
    } catch (error) {
      if (request === this.listRequest) this.handleError(error);
    } finally {
      if (request === this.listRequest) this.listLoading.set(false);
    }
  }
  select(conversation: Conversation): void {
    if (this.busy() || this.uncertainManual() || this.uncertainCommand()) return;
    this.selected.set(conversation);
    this.attention.set(null);
    this.messages.set([]);
    this.historyCursor.set(null);
    this.draft.set('');
    this.error.set('');
    this.notice.set('');
    void this.loadMessages(false, true);
  }
  async loadMessages(older = false, replace = false, quiet = false): Promise<void> {
    const conversationId = this.selected()?.conversation_id;
    if (!conversationId || (older && !this.historyCursor())) return;
    const request = ++this.historyRequest;
    if (!quiet) this.historyLoading.set(true);
    try {
      const response = await this.api.messages(conversationId, older ? this.historyCursor()! : undefined);
      if (request !== this.historyRequest || conversationId !== this.selected()?.conversation_id) return;
      const byId = new Map<string, Message>((replace ? [] : this.messages()).map((message) => [message.message_id, message]));
      for (const message of response.items) byId.set(message.message_id, message);
      this.messages.set([...byId.values()].sort((a, b) => a.sequence - b.sequence));
      if (older || replace) this.historyCursor.set(response.next_cursor);
    } catch (error) {
      if (request === this.historyRequest) this.handleError(error);
    } finally {
      if (request === this.historyRequest) this.historyLoading.set(false);
    }
  }
  async command(action: AttentionAction): Promise<void> {
    const selected = this.selected();
    const session = this.session();
    if (!selected || !session || this.busy() || this.uncertainManual()) return;
    const previous = this.uncertainCommand();
    if (previous && previous.action !== action) return;
    const attempt = previous ?? { conversation: { ...selected }, action, key: newId() };
    this.busy.set(true);
    this.error.set('');
    this.notice.set('');
    try {
      const response = await this.api.attention(attempt.conversation, attempt.action, session.csrf_token, attempt.key);
      this.uncertainCommand.set(null);
      this.attention.set(response);
      this.selected.update((conversation) => conversation ? { ...conversation, state: response.state, revision: response.revision,
        operador_id: response.operador_id, pending: response.state === 'PENDIENTE_HUMANO', window_until: response.window_until ?? conversation.window_until } : null);
      this.notice.set(response.state === 'PENDIENTE_HUMANO'
        ? 'La toma está pendiente de resolver un envío en curso o incierto. Aún no puedes responder.'
        : action === 'TOMAR' ? 'La conversación está a tu cargo.' : action === 'DEVOLVER' ? 'La conversación volvió al bot.' : 'Conversación cerrada.');
      await this.loadConversations(false, true);
      await this.loadMessages(false, false, true);
    } catch (error) {
      if (this.isUncertain(error)) this.uncertainCommand.set(attempt);
      else this.uncertainCommand.set(null);
      this.handleError(error);
      if (error instanceof HttpErrorResponse && error.status === 409) await this.loadConversations(false, true);
    } finally {
      this.busy.set(false);
    }
  }
  async send(): Promise<void> {
    const session = this.session();
    const selected = this.selected();
    const attention = this.attention();
    const previous = this.uncertainManual();
    if (!session || !selected || this.busy() || (!previous && !this.allowedSend())) return;
    if (!previous && (!attention?.subject_ref || !attention.authorization_ref || !attention.window_until)) return;
    const request: ManualRequest = previous ?? {
      request_id: newId(), account_id: selected.account_id, origin: 'MANUAL',
      subject_ref: attention!.subject_ref!, content: { type: 'text', body: this.draft().trim() },
      authorization_ref: attention!.authorization_ref!, valid_until: attention!.window_until!,
      correlation_id: newId(), conversation_id: selected.conversation_id, expected_revision: attention!.revision,
    };
    this.busy.set(true);
    this.error.set('');
    this.notice.set('');
    try {
      const result = await this.api.send(request, session.csrf_token);
      this.uncertainManual.set(null);
      this.attention.set(null);
      if (result.execution === 'RECHAZADO') this.error.set(`Envío rechazado${result.reason ? ': ' + result.reason : '.'}`);
      else {
        this.draft.set('');
        this.notice.set(result.execution === 'INCIERTO'
          ? 'El canal no confirmó el resultado. Este envío necesita revisión y no se reenviará automáticamente.'
          : `Mensaje registrado: ${deliveryLabel(result.delivery ?? result.execution)}.`);
      }
      await this.loadConversations(false, true);
      await this.loadMessages(false, false, true);
    } catch (error) {
      if (this.isUncertain(error)) {
        this.uncertainManual.set(request);
        this.notice.set('La respuesta al envío se perdió. «Verificar envío» consultará la misma solicitud, sin crear otro mensaje.');
      } else this.uncertainManual.set(null);
      this.handleError(error);
      if (error instanceof HttpErrorResponse && error.status === 409) {
        this.attention.set(null);
        await this.loadConversations(false, true);
      }
    } finally {
      this.busy.set(false);
    }
  }
  private mergeConversations(existing: Conversation[], incoming: Conversation[]): Conversation[] {
    const map = new Map(existing.map((conversation) => [conversation.conversation_id, conversation]));
    for (const conversation of incoming) map.set(conversation.conversation_id, conversation);
    return [...map.values()];
  }
  private handleError(error: unknown): void {
    this.error.set(errorMessage(error));
    if (error instanceof HttpErrorResponse && error.status === 401) this.clearSession();
  }
  private isUncertain(error: unknown): boolean {
    return error instanceof HttpErrorResponse && (error.status === 0 || error.status >= 500);
  }
  private clearSession(): void {
    this.session.set(null);
    this.vista.set('conversaciones');
    this.abiertas.set(new Set());
    this.followupOrigin.set(null);
    this.accounts.set([]);
    this.conversations.set([]);
    this.selected.set(null);
    this.attention.set(null);
    this.messages.set([]);
    this.draft.set('');
    this.uncertainCommand.set(null);
    this.uncertainManual.set(null);
    this.notice.set('');
  }
}
