package halley7.informes;
import java.sql.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;
import java.security.MessageDigest;

public final class Informe {
 public record Seccion(String titulo,List<String> columnas,List<List<String>> filas) {}
 public static String escapar(String s){return s==null?"—":s.replace("&","&amp;").replace("<","&lt;").replace(">","&gt;").replace("\"","&quot;").replace("'","&#39;");}
 static String hash(byte[] b)throws Exception{return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(b));}
 static String contenido(byte[] b,String esperado)throws Exception{
  if(b==null)return "No disponible";
  if(!hash(b).equalsIgnoreCase(esperado))return "ALTERACIÓN DETECTADA: contenido no mostrado";
  String s=new String(b,StandardCharsets.UTF_8);
  return Arrays.equals(s.getBytes(StandardCharsets.UTF_8),b)?s:"Base64: "+Base64.getEncoder().encodeToString(b);
 }
 public static String html(List<Seccion> secciones){
  StringBuilder h=new StringBuilder("<!doctype html><html lang='es'><meta charset='UTF-8'><title>Halley-7 | Informe</title><style>body{font:15px system-ui;margin:32px;color:#222}h1,h2{color:#50368a}table{border-collapse:collapse;width:100%;table-layout:fixed}td,th{border:1px solid #ccc;padding:8px;text-align:left;vertical-align:top;overflow-wrap:anywhere;white-space:pre-wrap}th{background:#eee9f7}@media print{body{margin:0}tr{break-inside:avoid}}</style><h1>Halley-7 — Informe del caso</h1><p>Generado UTC: "+Instant.now()+"</p><p>Los datos de prueba existentes en la base también pueden aparecer; no se certifica su autenticidad.</p>");
  for(Seccion s:secciones){h.append("<h2>").append(escapar(s.titulo())).append("</h2>");if(s.filas().isEmpty()){h.append("<p>Sin registros disponibles.</p>");continue;}h.append("<table><thead><tr>");for(String c:s.columnas())h.append("<th>").append(escapar(c)).append("</th>");h.append("</tr></thead><tbody>");for(var fila:s.filas()){h.append("<tr>");for(String v:fila)h.append("<td>").append(escapar(v)).append("</td>");h.append("</tr>");}h.append("</tbody></table>");}return h.append("</html>").toString();
 }
 static Seccion leer(Connection c,String titulo,String sql,String... columnas)throws SQLException{
  List<List<String>> filas=new ArrayList<>();try(var p=c.prepareStatement(sql);var r=p.executeQuery()){while(r.next()){List<String> f=new ArrayList<>();for(int i=1;i<=columnas.length;i++)f.add(r.getString(i));filas.add(f);}}return new Seccion(titulo,List.of(columnas),filas);
 }
 public Path generar(Connection c,Path destino)throws Exception{
  List<Seccion> s=new ArrayList<>();
  try(var p=c.prepareStatement("SELECT id, evidencia, sha, motor, motor_sha, creado FROM c5_version ORDER BY creado,id");var r=p.executeQuery()){
   List<List<String>> filas=new ArrayList<>();while(r.next())filas.add(List.of(r.getString(1),contenido(r.getBytes(2),r.getString(3)),r.getString(3),contenido(r.getBytes(4),r.getString(5)),r.getString(5),r.getString(6)));s.add(new Seccion("Versiones y material para reconstrucción",List.of("Versión","Evidencia congelada","SHA evidencia","Motor guardado","SHA motor","Fecha"),filas));}
  // MySQL 8: extraer únicamente JSON válido y con hash coincidente, sin reinterpretar datos.
  String json="CASE WHEN SHA2(evidencia,256)=sha AND JSON_VALID(CONVERT(evidencia USING utf8mb4)) THEN CONVERT(evidencia USING utf8mb4) ELSE '{}' END";
  s.add(leer(c,"Información general registrada","SELECT id, JSON_UNQUOTE(JSON_EXTRACT("+json+",'$.fecha_caso')), JSON_UNQUOTE(JSON_EXTRACT("+json+",'$.zona_horaria')), JSON_EXTRACT("+json+",'$.resumen') FROM c5_version ORDER BY creado,id","Versión","Fecha del caso","Zona","Resumen"));
  s.add(leer(c,"Línea de tiempo reconstruida por versión","SELECT v.id,j.desde,j.evento FROM c5_version v JOIN JSON_TABLE("+json+", '$.linea_tiempo[*]' COLUMNS(desde VARCHAR(80) PATH '$.desde', evento JSON PATH '$')) j ON TRUE ORDER BY v.creado,v.id,j.desde,JSON_UNQUOTE(JSON_EXTRACT(j.evento,'$.id'))","Versión","Desde","Evento completo"));
  s.add(leer(c,"Problemas de fuentes: corruptos, duplicados y contradictorios","SELECT v.id,j.problema FROM c5_version v JOIN JSON_TABLE("+json+", '$.problemas[*]' COLUMNS(problema JSON PATH '$')) j ON TRUE ORDER BY v.creado,v.id","Versión","Problema registrado"));
  try(var p=c.prepareStatement("SELECT id,original_id,contenido,sha,autor,motivo,creado FROM c5_evidencia ORDER BY creado,id");var r=p.executeQuery()){
   List<List<String>> originales=new ArrayList<>(),correcciones=new ArrayList<>();while(r.next()){String original=r.getString(2);(original==null?originales:correcciones).add(Arrays.asList(r.getString(1),original,contenido(r.getBytes(3),r.getString(4)),r.getString(4),r.getString(5),r.getString(6),r.getString(7)));}var cols=List.of("ID","Original","Contenido","SHA-256","Autor","Motivo","Fecha");s.add(new Seccion("Originales",cols,originales));s.add(new Seccion("Correcciones",cols,correcciones));}
  try(var p=c.prepareStatement("SELECT id,version_id,investigador,pregunta,respuesta,pregunta_sha,respuesta_sha,creado FROM c5_consulta ORDER BY creado,id");var r=p.executeQuery()){
   List<List<String>> filas=new ArrayList<>();while(r.next())filas.add(List.of(r.getString(1),r.getString(2),r.getString(3),contenido(r.getBytes(4),r.getString(6)),contenido(r.getBytes(5),r.getString(7)),r.getString(6),r.getString(7),r.getString(8)));s.add(new Seccion("Preguntas, respuestas y evidencia de respaldo incluida en la respuesta",List.of("Consulta","Versión","Investigador","Pregunta","Respuesta completa (incluye evidencia si fue guardada)","SHA pregunta","SHA respuesta","Fecha"),filas));}
  Path salida=destino.toAbsolutePath();Files.createDirectories(salida.getParent());Files.writeString(salida,html(s),StandardCharsets.UTF_8);return salida;
 }
}
