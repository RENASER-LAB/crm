export type AttentionState = 'AUTOMATICA' | 'PENDIENTE_HUMANO' | 'TOMADA' | 'CERRADA';
export type AttentionAction = 'TOMAR' | 'DEVOLVER' | 'CERRAR';
export interface Session {
  csrf_token: string;
  expires_at: string;
  operador_id: string;
  scopes: string[];
}
export interface Account {
  account_id: string;
  ambito: string;
  proveedor: string;
  cuenta_externa: string;
  phase: string;
  paused: boolean;
  revision: number;
}
export interface Page<T> {
  items: T[];
  next_cursor: string | null;
}
export interface Conversation {
  conversation_id: string;
  account_id: string;
  state: AttentionState;
  revision: number;
  pending: boolean;
  window_until: string | null;
  interlocutor: string;
  operador_id: string | null;
  last_activity: string | null;
}
export interface Subject {
  account_id: string;
  interlocutor: string;
  conversation_id: string;
  message_id: string;
  provider_message_id: string;
  occurred_at: string;
  evidence_hash: string;
}
export interface Authorization { id: string; revision: number }
export interface Attention {
  conversation_id: string;
  state: AttentionState;
  revision: number;
  operador_id: string | null;
  subject_ref?: Subject | null;
  authorization_ref?: Authorization | null;
  window_until?: string | null;
}
export interface Message {
  message_id: string;
  sequence: number;
  direction: 'ENTRANTE' | 'SALIENTE';
  content: Record<string, unknown>;
  occurred_at: string;
  source: string;
  execution: string | null;
  delivery: string | null;
}
export interface ManualRequest {
  request_id: string;
  account_id: string;
  origin: 'MANUAL';
  subject_ref: Subject;
  content: { type: 'text'; body: string };
  authorization_ref: Authorization;
  valid_until: string;
  correlation_id: string;
  conversation_id: string;
  expected_revision: number;
}
export interface SendResult {
  envio_id: string;
  execution: 'PENDIENTE' | 'DESPACHANDO' | 'ACEPTADO' | 'RECHAZADO' | 'INCIERTO';
  delivery: 'sent' | 'delivered' | 'read' | 'failed' | null;
  provider_id: string | null;
  reason: string | null;
  revision: number;
}
export type FollowupState = 'PENDIENTE' | 'ASIGNADA' | 'RESUELTA' | 'CANCELADA';
export interface NewFollowup {
  source_operation_id: string;
  conversation_id: string;
  responsable: string | null;
  vencimiento: string;
  evidencia: string;
}
export interface Followup extends NewFollowup {
  id: string;
  revision: number;
  estado: FollowupState;
}
export interface FollowupChange {
  expected_revision: number;
  responsable: string | null;
  estado: FollowupState;
  vencimiento: string;
}
export type KnowledgeType = 'FAQ' | 'EVENTO' | 'CAMPANA';
export interface Knowledge {
  type: KnowledgeType;
  palabras: string[];
  respuesta: string;
  facts: Record<string, string>;
}
export interface Publication {
  source: string;
  external_entity: string;
  revision: number;
  published_at: string;
  valid_until: string | null;
  retired: boolean;
  content: Knowledge;
  approved_by: string;
}
export interface IntegrationEnvelope {
  schema_version: 1;
  event_id: string;
  type: string;
  origin: string;
  occurred_at: string;
  ambito: string;
  entity_type: string;
  entity_id: string;
  entity_version: number;
  correlation_id: string;
  payload: Publication;
  payload_hash: string;
}
export interface ApplyResult {
  event_id: string;
  estado: 'APLICADO' | 'RECHAZADO' | 'CONFLICTO' | 'INTERVENCION';
  revision: number;
  reason: string | null;
}
export interface Budget { resource: string; currency: string; limit: number; used: number; percent: number; stopped: boolean; alerts: unknown }
export interface Metrics {
  account_id?: string | null;
  period_from?: string | null;
  period_to?: string | null;
  as_of: string;
  conversations?: number;
  captured: number;
  confirmed_conversions: number;
  confirmed_operations?: Record<string, number>;
  pending: number;
  pending_detail?: { human: number; business_operations: number; capture_sync: number; media: number } | null;
  derived_to_human?: number;
  failed_sends?: number;
  uncertain_sends?: number;
  latency?: { samples: number; p50_ms: number | null; p95_ms: number | null } | null;
  known_cost: number;
  unknown_cost_executions: number;
  /** null cuando alguna ejecución no tiene costo conocido: nunca se muestra como 0. */
  total_cost?: number | null;
  executions_by_model?: Record<string, number>;
  budgets?: Budget[];
}
