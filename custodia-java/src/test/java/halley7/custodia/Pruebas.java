package halley7.custodia;
import java.nio.charset.StandardCharsets;
import java.sql.DriverManager;
public class Pruebas {
 static byte[] b(String s){return s.getBytes(StandardCharsets.UTF_8);}
 static void comprobar(boolean ok){if(!ok)throw new AssertionError();}
 public static void main(String[] args)throws Exception{
  comprobar(Integridad.hash(b("abc")).equals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"));
  comprobar(!Integridad.verificar(b("abd"),Integridad.hash(b("abc"))));
  try{Integridad.exigir(b("alterado"),Integridad.hash(b("original")));throw new AssertionError();}catch(IllegalStateException esperado){}
  System.out.println("3 pruebas de integridad aprobadas");
  if(args.length==0)return;
  Custodia c=new Custodia(()->DriverManager.getConnection(System.getenv("C5_URL"),System.getenv("C5_USER"),System.getenv("C5_PASSWORD")));
  String original=c.original(b("temperatura=18"),"agencia A");
  String v1=c.version(c.consultar(original).contenido(),b("motor-demo-v1"));
  Custodia.Motor demo=(e,m,q)->e; // Doble de prueba, no es Prolog.
  String consulta=c.ejecutar(v1,"investigador A",b("temperatura?"),demo);
  String correccion=c.corregir(original,b("temperatura=19"),"agencia B","calibracion");
  comprobar(new String(c.consultar(original).contenido(),StandardCharsets.UTF_8).equals("temperatura=18"));
  comprobar(c.correcciones(original).size()==1);
  comprobar(new String(c.consultar(correccion).contenido(),StandardCharsets.UTF_8).equals("temperatura=19"));
  String v2=c.version(c.consultar(correccion).contenido(),b("motor-demo-v1"));
  comprobar(!v1.equals(v2));comprobar(c.reconstruir(consulta,demo).identica());
  System.out.println("5 comprobaciones JDBC aprobadas; consulta historica: "+consulta);
 }
}
