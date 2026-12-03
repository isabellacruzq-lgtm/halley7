package halley7.informes;
import java.sql.*;import java.nio.file.*;import java.util.Scanner;
public final class MenuInformes {
 public static Path generar() throws Exception {
  String url=System.getenv("C5_URL"),user=System.getenv("C5_USER"),pass=System.getenv("C5_PASSWORD");
  if(url==null||user==null||pass==null)throw new IllegalStateException("Configura C5_URL, C5_USER y C5_PASSWORD");
  try(Connection c=DriverManager.getConnection(url,user,pass)){
   c.setTransactionIsolation(Connection.TRANSACTION_REPEATABLE_READ);c.setReadOnly(true);c.setAutoCommit(false);
   Path p=new Informe().generar(c,Path.of("salidas","informe-"+java.util.UUID.randomUUID()+".html"));c.commit();return p;
  }
 }
 public static void main(String[] args)throws Exception{try(Scanner sc=new Scanner(System.in)){while(true){System.out.println("1. Generar informe\n0. Salir");if(!sc.hasNextLine())return;switch(sc.nextLine().trim()){case "0":return;case "1":try{System.out.println(generar());}catch(Exception e){System.err.println("No se pudo generar: "+e.getMessage());}break;default:System.out.println("Opción inválida");}}}}
}
