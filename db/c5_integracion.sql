USE halley7;

CREATE TABLE IF NOT EXISTS c5_enlace (
    id_consulta BIGINT PRIMARY KEY,
    id_custodia VARCHAR(36) NOT NULL UNIQUE,
    id_original VARCHAR(36) NOT NULL UNIQUE,
    FOREIGN KEY(id_consulta) REFERENCES c4_consulta(id_consulta),
    FOREIGN KEY(id_custodia) REFERENCES c5_consulta(id),
    FOREIGN KEY(id_original) REFERENCES c5_evidencia(id)
) ENGINE=InnoDB;

SHOW TABLES LIKE 'c5_%';