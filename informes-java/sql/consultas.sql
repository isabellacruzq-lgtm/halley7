USE halley7;
SELECT id,original_id,autor,motivo,creado,sha FROM c5_evidencia ORDER BY creado,id;
SELECT id,sha,motor_sha,creado FROM c5_version ORDER BY creado,id;
SELECT c.id,c.investigador,c.version_id,CONVERT(c.pregunta USING utf8mb4),CONVERT(c.respuesta USING utf8mb4),c.creado FROM c5_consulta c JOIN c5_version v ON v.id=c.version_id ORDER BY c.creado,c.id;
-- Las consultas JSON y comprobaciones de integridad se ejecutan en Informe.java.
