-- =====================================================================
-- C4 — Consultas simultáneas, versiones de evidencia y alertas
-- Script ADICIONAL: no modifica ni elimina ninguna tabla de database.sql.
-- Se puede ejecutar varias veces (usa IF NOT EXISTS).
--
-- Cómo ejecutarlo (después de database.sql):
--   mysql -u root -p halley7 < db/c4_concurrencia.sql
--
-- ¿Por qué tablas nuevas y no las existentes (consulta, respuesta, alerta)?
--   * respuesta.id_version apunta a version_linea_tiempo, que a su vez exige
--     filas reales de evidencia_original con su cadena de hashes (eso es C5).
--     C4 trabaja con "fotos" (snapshots) del JSON de Haskell, no con esa cadena.
--   * alerta.id_evidencia_nueva es obligatorio y apunta a evidencia_original.
--   * consulta/respuesta no tienen estado (EN_CURSO, ERROR...) y respuesta
--     está protegida por triggers que impiden actualizar filas.
--   Sí se reutiliza la tabla existente `investigador`.
-- =====================================================================

USE halley7;

-- Cada "foto" del archivo de evidencia que Haskell produce (salida.json).
-- El número sube de 1 en 1 cada vez que llega evidencia nueva.
CREATE TABLE IF NOT EXISTS c4_version_evidencia (
    numero_version INT          NOT NULL,
    ruta_archivo   VARCHAR(500) NOT NULL,
    hash_sha256    CHAR(64)     NOT NULL,   -- huella del contenido exacto de la foto
    fecha_creacion TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    PRIMARY KEY (numero_version),
    CONSTRAINT ck_c4_version_hash CHECK (CHAR_LENGTH(hash_sha256) = 64)
) ENGINE=InnoDB;

-- Una pregunta hecha por un investigador, con su estado y su respuesta.
CREATE TABLE IF NOT EXISTS c4_consulta (
    id_consulta     BIGINT       NOT NULL AUTO_INCREMENT,
    id_investigador INT          NOT NULL,
    pregunta_json   TEXT         NOT NULL,   -- la pregunta tal como se envió a Prolog
    estado          ENUM('PENDIENTE','EN_CURSO','COMPLETADA','ERROR') NOT NULL DEFAULT 'PENDIENTE',
    numero_version  INT          NOT NULL,   -- versión de evidencia con la que se respondió
    respuesta_json  TEXT         NULL,       -- respuesta exacta de Prolog
    estado_respuesta VARCHAR(20) NULL,       -- verdadero / falso / desconocido
    mensaje_error   VARCHAR(500) NULL,
    alertas_activas BOOLEAN      NOT NULL DEFAULT FALSE,
    fecha_solicitud TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    fecha_fin       TIMESTAMP(3) NULL,
    PRIMARY KEY (id_consulta),
    KEY ix_c4_consulta_investigador (id_investigador),
    KEY ix_c4_consulta_alertas (alertas_activas, estado),
    CONSTRAINT fk_c4_consulta_investigador FOREIGN KEY (id_investigador) REFERENCES investigador (id_investigador),
    CONSTRAINT fk_c4_consulta_version      FOREIGN KEY (numero_version)  REFERENCES c4_version_evidencia (numero_version)
) ENGINE=InnoDB;

-- Aviso para un investigador: la respuesta a una pregunta suya cambió
-- porque llegó una versión nueva de la evidencia.
-- UNIQUE (id_consulta, version_nueva): la propia base impide alertas duplicadas.
CREATE TABLE IF NOT EXISTS c4_alerta (
    id_alerta            BIGINT       NOT NULL AUTO_INCREMENT,
    id_consulta          BIGINT       NOT NULL,
    id_investigador      INT          NOT NULL,
    version_anterior     INT          NOT NULL,
    version_nueva        INT          NOT NULL,
    mensaje              VARCHAR(300) NOT NULL,
    respuesta_nueva_json TEXT         NOT NULL,   -- sirve de punto de comparación para la siguiente reevaluación
    estado               ENUM('PENDIENTE','ENTREGADA') NOT NULL DEFAULT 'PENDIENTE',
    fecha_creacion       TIMESTAMP(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    fecha_entrega        TIMESTAMP(3) NULL,
    PRIMARY KEY (id_alerta),
    UNIQUE KEY uq_c4_alerta (id_consulta, version_nueva),
    KEY ix_c4_alerta_investigador (id_investigador, estado),
    CONSTRAINT fk_c4_alerta_consulta      FOREIGN KEY (id_consulta)     REFERENCES c4_consulta (id_consulta),
    CONSTRAINT fk_c4_alerta_investigador  FOREIGN KEY (id_investigador) REFERENCES investigador (id_investigador),
    CONSTRAINT fk_c4_alerta_version       FOREIGN KEY (version_nueva)   REFERENCES c4_version_evidencia (numero_version)
) ENGINE=InnoDB;

-- Si usas el usuario limitado halley7_app (db/usuario_app.sql), concédele
-- permisos sobre las tablas de C4 (descomenta estas líneas):
-- GRANT SELECT, INSERT, UPDATE ON halley7.c4_version_evidencia TO 'halley7_app'@'localhost';
-- GRANT SELECT, INSERT, UPDATE ON halley7.c4_consulta          TO 'halley7_app'@'localhost';
-- GRANT SELECT, INSERT, UPDATE ON halley7.c4_alerta            TO 'halley7_app'@'localhost';
-- FLUSH PRIVILEGES;
