-- =============================================================================
-- INFRAESTRUCTURA COMPARTIDA - Registro de publicacion de eventos de Spring Modulith.
--
-- NO ES UNA TABLA DE P1. La trae spring-modulith-starter-jpa, que esta en el pom.xml
-- comun de la hora 0. Con spring.jpa.hibernate.ddl-auto=validate, sin esta tabla la
-- aplicacion NO ARRANCA, asi que P1 la crea aqui para desbloquear. Esta en su propio
-- archivo, y no dentro de V2__p1_canal_y_agenda.sql, para que se vea que no es nuestra.
--
-- PARA P2: si prefieres que viva en V1__schema.sql, muevela y borra este archivo.
-- Por eso usa IF NOT EXISTS: mientras tanto, las dos migraciones pueden convivir.
--
-- serialized_event va como `text` y no como el varchar(255) que genera Hibernate por
-- defecto: un evento con una lista de dias y un payload de Flow se pasa de 255 caracteres
-- y se truncaria. PostgreSQL reporta `text` como varchar al driver, asi que la validacion
-- de Hibernate sigue pasando.
-- =============================================================================

CREATE TABLE IF NOT EXISTS event_publication (
    id                      uuid PRIMARY KEY,
    listener_id             varchar(255) NOT NULL,
    event_type              varchar(255) NOT NULL,
    serialized_event        text         NOT NULL,
    publication_date        timestamptz  NOT NULL,
    completion_date         timestamptz,
    last_resubmission_date  timestamptz,
    completion_attempts     integer      NOT NULL DEFAULT 0,
    status                  varchar(255),
    CONSTRAINT event_publication_status_check CHECK (status IN
        ('PUBLISHED','PROCESSING','COMPLETED','FAILED','RESUBMITTED'))
);

-- El registro se consulta por publicaciones incompletas; sin indice, crece y se arrastra.
CREATE INDEX IF NOT EXISTS event_publication_incompletas_ix
    ON event_publication (publication_date)
    WHERE completion_date IS NULL;

CREATE INDEX IF NOT EXISTS event_publication_listener_ix
    ON event_publication (listener_id, publication_date);
