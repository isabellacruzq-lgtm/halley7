package halley7.informes;
import java.util.*;import java.nio.file.*;import java.nio.charset.StandardCharsets;
public class Pruebas {
 static void exigir(boolean b){if(!b)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  exigir(Informe.escapar("<script>&").equals("&lt;script&gt;&amp;"));
  byte[] b="original".getBytes(StandardCharsets.UTF_8);exigir(Informe.contenido(b,Informe.hash(b)).equals("original"));
  exigir(Informe.contenido(b,"incorrecto").startsWith("ALTERACIÓN"));
  String h=Informe.html(List.of(new Informe.Seccion("Sin datos",List.of("ID"),List.of())));exigir(h.contains("Sin registros disponibles"));
  exigir(Informe.html(List.of(new Informe.Seccion("Prueba",List.of("Dato"),List.of(List.of("<script>"))))).contains("&lt;script&gt;"));
  if(args.length>0&&args[0].equals("mysql")){Path p=MenuInformes.generar();exigir(Files.readString(p).contains("Línea de tiempo"));System.out.println("Prueba JDBC: "+p);}
  if(args.length>0&&args[0].equals("ejemplo"))Files.writeString(Path.of("ejemplo/informe.html"),Informe.html(List.of(new Informe.Seccion("Ejemplo de formato sin conexión a MySQL",List.of("Dato"),List.of()),new Informe.Seccion("Línea de tiempo",List.of("Evento"),List.of()),new Informe.Seccion("Problemas de fuentes",List.of("Problema"),List.of()),new Informe.Seccion("Consultas y respuestas",List.of("Consulta"),List.of()),new Informe.Seccion("Correcciones y versiones",List.of("Versión"),List.of()))));
  System.out.println("5 pruebas locales aprobadas");
 }
}
