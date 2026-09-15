-- V3__p2_feedback.sql — P2.
-- El flow `feedback_evento` (contracts/templates.md) trae calificación + dos textos y no había
-- dónde guardarlos: V1 no lleva tabla de feedback y V1 no se edita. Esta es la migración de P2.
create table feedback (
    id           uuid primary key,
    asistente_id uuid not null,
    evento_id    uuid not null,
    calificacion integer,
    bien         text,
    mejorar      text,
    recibido_en  timestamp with time zone not null,
    constraint fk_feedback_asistente foreign key (asistente_id) references asistente (id),
    constraint fk_feedback_evento foreign key (evento_id) references evento (id),
    constraint uq_feedback_asistente unique (asistente_id)
);

create index ix_feedback_evento on feedback (evento_id);
